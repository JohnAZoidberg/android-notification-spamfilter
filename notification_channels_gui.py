#!/usr/bin/env python3
"""Browse Android notification channels in a read-only desktop window."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import os
import re
import subprocess
import tkinter as tk
from tkinter import ttk

from list_notification_channels import IMPORTANCE, load_apps


def channel_state(app, channel):
    cfg = channel["settings"]
    importance = int(cfg.get("mImportance", -1000))
    group = app["groups"].get(cfg.get("mGroup", "").strip("'"))
    return importance, group, enabled_label(importance, group, app["app_settings"])


def display_apps(apps, show_empty=False, hide_disabled=False):
    visible = []
    for app in apps:
        channels = app["channels"]
        if hide_disabled:
            channels = [ch for ch in channels if not channel_state(app, ch)[2].startswith("No")]
        if show_empty or channels:
            visible.append({**app, "channels": channels})
    return visible


def enabled_label(importance, group, app_settings):
    if importance == 0:
        return "No"
    if group and group["settings"].get("mBlocked") == "true":
        return "No (group off)"
    if re.search(r"(?:^|\s)importance=(?:NONE|0)(?:\s|$)", app_settings):
        return "No (app off)"
    return "Yes" if importance > 0 else "Unknown"


class Viewer:
    def __init__(self, root, args):
        self.root, self.args = root, args
        self.apps, self.details = [], {}
        self.pool = ThreadPoolExecutor(max_workers=1)
        root.title("Android notification channels")
        root.geometry("820x560")
        root.minsize(540, 380)
        root.columnconfigure(0, weight=1)
        root.rowconfigure(1, weight=1)
        toolbar = ttk.Frame(root, padding=8)
        toolbar.grid(sticky="ew")
        self.refresh_button = ttk.Button(toolbar, text="Refresh", command=self.refresh)
        self.refresh_button.pack(side="left")
        self.show_empty = tk.BooleanVar(value=False)
        ttk.Checkbutton(toolbar, text="Show apps with no channels",
                        variable=self.show_empty, command=self.populate).pack(side="left", padx=12)
        self.hide_disabled = tk.BooleanVar(value=False)
        ttk.Checkbutton(toolbar, text="Hide disabled channels",
                        variable=self.hide_disabled, command=self.populate).pack(side="left")
        self.count = ttk.Label(toolbar)
        self.count.pack(side="right")

        frame = ttk.Frame(root, padding=(8, 0, 8, 0))
        frame.grid(sticky="nsew")
        frame.columnconfigure(0, weight=1)
        frame.rowconfigure(0, weight=1)
        self.tree = ttk.Treeview(frame, columns=("enabled", "importance", "id"), selectmode="browse")
        self.tree.heading("#0", text="App package / Channel")
        self.tree.heading("enabled", text="Enabled")
        self.tree.heading("importance", text="Importance")
        self.tree.heading("id", text="Channel ID")
        self.tree.column("#0", width=340, minwidth=200)
        self.tree.column("enabled", width=115, minwidth=75, stretch=False)
        self.tree.column("importance", width=90, minwidth=70, stretch=False)
        self.tree.column("id", width=220, minwidth=110)
        self.tree.tag_configure("off", foreground="#777777")
        self.tree.grid(sticky="nsew")
        scroll = ttk.Scrollbar(frame, orient="vertical", command=self.tree.yview)
        scroll.grid(row=0, column=1, sticky="ns")
        self.tree.configure(yscrollcommand=scroll.set)
        self.tree.bind("<<TreeviewSelect>>", self.show_details)

        detail_frame = ttk.LabelFrame(root, text="Settings", padding=4)
        detail_frame.grid(sticky="ew", padx=8, pady=8)
        self.detail = tk.Text(detail_frame, height=6, wrap="word", state="disabled")
        self.detail.pack(side="left", fill="both", expand=True)
        detail_scroll = ttk.Scrollbar(detail_frame, command=self.detail.yview)
        detail_scroll.pack(side="right", fill="y")
        self.detail.configure(yscrollcommand=detail_scroll.set)
        self.status = ttk.Label(root, padding=(8, 0, 8, 8), wraplength=520)
        self.status.grid(sticky="ew")
        root.protocol("WM_DELETE_WINDOW", self.close)
        self.populate()
        self.refresh()

    def close(self):
        self.pool.shutdown(wait=False, cancel_futures=True)
        self.root.destroy()

    def refresh(self):
        self.refresh_button.state(["disabled"])
        self.status.configure(text="Reading notification settings…")
        future = self.pool.submit(load_apps, self.args.adb, self.args.serial, self.args.dump)
        self.root.after(75, self.finish_refresh, future)

    def finish_refresh(self, future):
        if not future.done():
            self.root.after(75, self.finish_refresh, future)
            return
        self.refresh_button.state(["!disabled"])
        try:
            apps = future.result()
            if not apps:
                raise ValueError("No app settings found in the Android notification dump.")
        except (OSError, subprocess.SubprocessError, ValueError) as exc:
            self.status.configure(text=f"Could not refresh. Check ADB and the phone connection. {exc}")
            return
        self.apps = apps
        self.populate()
        self.status.configure(text="Read-only. Expand an app to see its channels.")

    def populate(self):
        opened = {iid for iid in self.tree.get_children() if self.tree.item(iid, "open")}
        selected = self.tree.selection()
        self.tree.delete(*self.tree.get_children())
        self.details.clear()
        apps = display_apps(self.apps, self.show_empty.get(), self.hide_disabled.get())
        self.count.configure(text=f"{len(apps)} of {len(self.apps)} app entries")
        for app in apps:
            iid = f'{app["package"]}:{app["uid"]}'
            channels = app["channels"]
            self.tree.insert("", "end", iid=iid, text=app["package"],
                             values=("", "", f"{len(channels)} channels"), open=iid in opened)
            self.details[iid] = f'UID: {app["uid"]}\nApp settings: {app["app_settings"] or "Not reported"}'
            for index, channel in enumerate(channels):
                key = f"{iid}:{channel['id']}:{index}"
                cfg = channel["settings"]
                imp, group, enabled = channel_state(app, channel)
                status = IMPORTANCE.get(imp, "unknown").title()
                self.tree.insert(iid, "end", iid=key, text=channel["name"],
                                 values=(enabled, status, channel["id"]),
                                 tags=("off",) if enabled.startswith("No") else ())
                rows = [f'{channel["name"]} [{channel["id"]}]', f"Enabled: {enabled}",
                        f"Importance: {status} ({imp})"]
                if group:
                    rows.append(f'Group: {group["name"]}')
                rows.extend(f"{k[1:]}: {v}" for k, v in cfg.items() if k != "mImportance")
                self.details[key] = "\n".join(rows)
        if selected and self.tree.exists(selected[0]):
            self.tree.selection_set(selected[0])
        self.show_details()

    def show_details(self, _event=None):
        selected = self.tree.selection()
        value = self.details.get(selected[0], "") if selected else "Select an app or channel."
        self.detail.configure(state="normal")
        self.detail.delete("1.0", "end")
        self.detail.insert("1.0", value)
        self.detail.configure(state="disabled")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    default_adb = os.path.expanduser("~/Android/Sdk/platform-tools/adb")
    parser.add_argument("--adb", default=os.environ.get("ADB", default_adb if os.path.isfile(default_adb) else "adb"))
    parser.add_argument("--serial", help="select an ADB device")
    parser.add_argument("--dump", help="open a saved dumpsys notification file")
    args = parser.parse_args()
    root = tk.Tk()
    Viewer(root, args)
    root.mainloop()


if __name__ == "__main__":
    main()
