#!/usr/bin/env python3
"""Read Android notification channel settings over ADB. Does not change the device."""
import argparse
import json
import os
import re
import subprocess
import sys

IMPORTANCE = {-1000: "unspecified", 0: "off", 1: "min", 2: "low",
              3: "default", 4: "high", 5: "max"}


def fields(line):
    parts = re.split(r", (m[A-Z]\w*)=", line)
    return dict(zip(parts[1::2], parts[2::2]))


def parse(dump, include_deleted=False):
    apps = []
    app = None
    for line in dump.splitlines():
        if match := re.match(r"\s+AppSettings: (\S+) \(([^)]+)\)(.*)", line):
            app = dict(package=match[1], uid=match[2], app_settings=match[3].strip(),
                       groups={}, channels=[])
            apps.append(app)
        elif app is not None and (match := re.match(
                r"\s+NotificationChannel(Group)?\{mId='(.*?)', mName=(.*)\}$", line)):
            kind, ident, rest = match.groups()
            name = re.split(r", m[A-Z]\w*=", rest, maxsplit=1)[0]
            settings = fields(rest)
            item = dict(id=ident, name=name, settings=settings)
            if kind:
                app["groups"][ident] = item
            elif include_deleted or settings.get("mDeleted") != "true":
                app["channels"].append(item)
        elif line and not line[0].isspace():
            app = None
    return sorted(apps, key=lambda a: (a["package"], a["uid"]))


def load_apps(adb="adb", serial=None, dump_path=None, include_deleted=False):
    if dump_path:
        with open(dump_path, encoding="utf-8") as source:
            dump = source.read()
    else:
        device = ["-s", serial] if serial else []
        dump = subprocess.check_output(
            [adb, *device, "shell", "dumpsys", "notification", "--noredact"],
            encoding="utf-8", errors="replace", timeout=30)
    return parse(dump, include_deleted)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("package", nargs="*", help="exact package names (default: all)")
    p.add_argument("--adb", default=os.environ.get("ADB", "adb"))
    p.add_argument("--serial", help="select an ADB device")
    p.add_argument("--dump", help="read a previously saved dumpsys notification file")
    p.add_argument("--json", action="store_true", help="include all parsed settings")
    p.add_argument("--include-deleted", action="store_true")
    args = p.parse_args()
    try:
        apps = load_apps(args.adb, args.serial, args.dump, args.include_deleted)
    except (OSError, subprocess.SubprocessError) as exc:
        p.exit(1, f"{exc}\n")
    if not apps:
        p.exit(1, "No app settings parsed. Check the device or dump format.\n")
    if args.package:
        apps = [app for app in apps if app["package"] in args.package]
        missing = set(args.package) - {app["package"] for app in apps}
        if missing:
            print("No settings found for: " + ", ".join(sorted(missing)), file=sys.stderr)
    if args.json:
        print(json.dumps(apps, indent=2, ensure_ascii=False))
        return
    for app in apps:
        print(f'{app["package"]} (UID {app["uid"]}) {app["app_settings"]}'.rstrip())
        if not app["channels"]:
            print("  No channels reported")
        for ch in app["channels"]:
            cfg = ch["settings"]
            imp = int(cfg.get("mImportance", -1000))
            group_id = cfg.get("mGroup", "").strip("'")
            group = app["groups"].get(group_id)
            status = IMPORTANCE.get(imp, "unknown")
            if cfg.get("mDeleted") == "true":
                status += ", deleted"
            if group and group["settings"].get("mBlocked") == "true":
                status += ", group blocked"
            print(f'  {status} ({imp})  {ch["name"]}  [{ch["id"]}]')
            print("    " + "  ".join(
                f'{label}={cfg[key]}' for label, key in (
                    ("sound", "mSound"), ("vibrate", "mVibrationEnabled"),
                    ("badge", "mShowBadge"), ("bypass DND", "mBypassDnd"),
                    ("lock screen", "mLockscreenVisibility"), ("bubbles", "mAllowBubbles")
                ) if key in cfg) + (f'  group={group["name"]}' if group else ""))


if __name__ == "__main__":
    main()
