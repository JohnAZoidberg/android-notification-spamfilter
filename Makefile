# Day-to-day build/debug workflow, so nobody has to remember the
# adb/gradle incantations (see README.md for the one-time SDK setup).
#
#   make build        gradle assembleDebug
#   make test         run the unit tests (rule engine + rule store)
#   make flash        build + install + launch on the connected phone
#   make enable       grant NotifBlock notification access via adb
#   make screenshot   grab the phone's screen into /tmp, print the path
#   make log          follow the app's crashes/ANRs/log lines
#   make spam         post a test notification that looks like an ad
#   make shade        list the notifications currently in the shade
#   make pair CODE=123456   one-time wireless-debugging pairing
#   make connect      attach to the phone over Wi-Fi (after pairing once)
#
# adb is taken from PATH with the ~/Android/Sdk install as fallback. With
# several devices attached, pick one with SERIAL=..., e.g.
#   make screenshot SERIAL=192.168.1.185:33237

ANDROID_HOME ?= $(HOME)/Android/Sdk
ADB ?= $(shell command -v adb 2>/dev/null || echo $(ANDROID_HOME)/platform-tools/adb)

# adb target: explicit SERIAL, else whatever single device is attached.
ADB_S = $(ADB) $(if $(SERIAL),-s $(SERIAL))

APP = app.notifblock
SERVICE = $(APP)/$(APP).BlockerService
APK = app/build/outputs/apk/debug/app-debug.apk

.PHONY: help build test flash install run stop enable disable screenshot log crash spam shade connect pair devices

help:
	@sed -n 's/^#   /  /p' Makefile

build:
	./gradlew :app:assembleDebug

test:
	./gradlew :app:testDebugUnitTest

flash: build install run

install:
	$(ADB_S) install -r $(APK)

run:
	$(ADB_S) shell am start -n $(APP)/.MainActivity

stop:
	$(ADB_S) shell am force-stop $(APP)

# Toggle notification-listener access without digging through Settings.
# `cmd notification` is idempotent and only touches our own listener.
enable:
	$(ADB_S) shell cmd notification allow_listener $(SERVICE)

disable:
	$(ADB_S) shell cmd notification disallow_listener $(SERVICE)

# Timestamped so repeated shots during a session don't overwrite each other.
screenshot:
	@out=/tmp/notifblock-$$(date +%H%M%S).png; \
	$(ADB_S) exec-out screencap -p > $$out && echo $$out

# Follow the signals that matter: crashes, ANRs on this app, our own log
# lines. -T 1 starts at "now" rather than replaying the whole buffer.
log:
	$(ADB_S) logcat -T 1 | grep --line-buffered -E \
	  "FATAL EXCEPTION|AndroidRuntime: Caused|Fatal signal|ANR in $(APP)|NotifBlock|notifblock"

# The most recent crash/ANR verdicts, for when the app already died.
crash:
	$(ADB_S) logcat -d -b crash | grep -B2 -A20 "FATAL EXCEPTION" | tail -40 || true
	$(ADB_S) logcat -d | grep -A3 "ANR in $(APP)" | tail -20 || true

# Post a shell notification that looks like an ad, for testing rules
# end-to-end without installing actual adware.
spam:
	$(ADB_S) shell cmd notification post -t "'MEGA SALE 50% off'" NotifBlockTest "'Limited deal, buy now!'"

# What survived in the shade - the verification half of `make spam`. One
# record per notification (pkg/tag/etc.) plus its title and text; --noredact
# is needed because dumpsys hides notification content by default.
shade:
	$(ADB_S) shell dumpsys notification --noredact | \
	  grep -E "NotificationRecord|android\.(title|text)=" | sed 's/^ *//'

# Wireless debugging. Pairing is one-time per machine: enable Developer
# options > Wireless debugging > "Pair device with pairing code" on the
# phone, then `make pair CODE=<the 6 digits>`. From then on `make connect`
# suffices whenever phone and machine share a network - the ports are
# discovered over mDNS, so they may change between sessions without mattering.
connect:
	@if $(ADB) devices | awk 'NR>1 && $$2=="device"' | grep -q .; then \
	  echo "already connected:"; $(ADB) devices | sed 1d; exit 0; \
	fi; \
	port=$$($(ADB) mdns services | awk '/_adb-tls-connect/ {print $$NF}' | head -1); \
	test -n "$$port" || { echo "no phone advertising wireless debugging found (same Wi-Fi? toggle Wireless debugging?)"; exit 1; }; \
	$(ADB) connect $$port

pair:
	@test -n "$(CODE)" || { echo "usage: make pair CODE=123456 (from the phone's pairing dialog)"; exit 1; }
	@port=$$($(ADB) mdns services | awk '/_adb-tls-pairing/ {print $$NF}' | head -1); \
	test -n "$$port" || { echo "no pairing service found - is the pairing dialog open on the phone?"; exit 1; }; \
	$(ADB) pair $$port $(CODE)

devices:
	$(ADB) devices -l
