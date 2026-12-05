# NotifBlock

An open-source Android **notification spam filter**: user-defined rules decide
which notifications get dismissed the instant they appear — like an ad blocker,
but for the notification shade.

Everything runs **on-device**: the app has **no INTERNET permission**, so
notification content (which includes private messages and 2FA codes) can never
leave the phone.

<p align="center">
  <img src="screenshots/settings.png" width="270"
       alt="Main screen: listener status, blocked counters, pause toggle, history retention">
  &nbsp;&nbsp;
  <img src="screenshots/rule-editor.png" width="270"
       alt="Rule editor: a Block rule matching notifications whose title contains “sale”">
  &nbsp;&nbsp;
  <img src="screenshots/history.png" width="270"
       alt="History: all notifications logged, with dry-run and blocked matches tagged [Sale spam]">
</p>

## How it works

- A `BlockerService` ([`NotificationListenerService`](https://developer.android.com/reference/android/service/notification/NotificationListenerService))
  sees every notification the moment it's posted and evaluates it against your
  rules. Matches are cancelled; ongoing/non-clearable ones are snoozed for 8h
  instead. Android offers no true pre-intercept hook, so the notification's
  sound may still play — the visual disappears within milliseconds.
- **Rules** combine conditions (title / text / channel / package;
  contains / equals / starts-with / regex; negatable, AND/OR) and can be scoped
  to specific apps. A rule with an app scope and no conditions mutes that app
  entirely. First matching rule wins; reorder rules with the ▲▼ buttons.
- **Dry-run first**: new rules default to log-only mode — they tag matches in
  the history without blocking anything, so you can check for false positives
  before flipping them to Block.
- **History & quarantine**: every notification is logged to a local SQLite
  database (auto-pruned, default 30 days). Blocked ones form a quarantine you
  can review: *Dismiss* confirms spam, *Not spam* offers to edit or disable the
  offending rule, and any entry can seed a new rule via *Create rule from this*.
- Safety guards: call and alarm notifications are never blocked, and if an app
  reposts a cancelled notification more than 3× in a minute, NotifBlock backs
  off for 10 minutes instead of fighting it.

## Usage

1. Build & install (below), open the app.
2. Grant notification access via the button (or `make enable` over adb).
3. Add rules, watch them in dry-run mode in History, then switch them to Block.

## Alternative to installing NotifBlock

If an app puts ads in a separate notification channel, you can turn that
channel off in Android Settings without installing NotifBlock. Use the
read-only desktop scripts to find those channels and verify their settings.
Connect your phone with USB debugging enabled, authorize the computer, and
make sure `adb devices` lists it.

- [Desktop viewer](notification_channels_gui.py) — run
  `python3 notification_channels_gui.py` (requires Tkinter). Expand an app to
  see which channels are enabled. Apps with no channels are hidden unless you
  check **Show apps with no channels**. Check **Hide disabled channels** to
  focus on channels that are still on.
- [Command-line listing](list_notification_channels.py) — run
  `python3 list_notification_channels.py` with `adb` on your PATH, or pass
  `--adb /path/to/adb`. Add a package name to filter the list or `--json` to
  export the channel settings.

The scripts don't change settings or show notification contents. Use the
Android app if you need to filter individual notifications by title or text
while keeping the rest of the channel enabled.

## Building

```sh
./gradlew :app:assembleDebug
# → app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/debug/app-debug.apk
```

Requires the Android SDK (platform 35). Any JDK 17+ works; Gradle
auto-provisions a compiler toolchain if needed.

See the `Makefile` for the day-to-day loop (`make flash`, `make enable`,
`make log`, `make spam` posts a fake ad notification for testing rules
end-to-end).
