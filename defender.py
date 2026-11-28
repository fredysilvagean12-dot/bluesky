#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""defender.py - Defensive alerts and response against Bluetooth intruders.

- Notifies the user via 'termux-notification'.
- Attempts selective disconnection of the intruder MAC via ADB (best-effort).
- Records the event in the intruders log.
"""

import json
import subprocess
from datetime import datetime


def _termux_notification(title, content):
    """Send a Termux notification. Returns True if it could be launched."""
    try:
        subprocess.run(
            [
                "termux-notification",
                "--title", title,
                "--content", content,
                "--priority", "high",
                "--id", "bluesky-intruder",
            ],
            capture_output=True, text=True, timeout=10,
        )
        return True
    except (FileNotFoundError, subprocess.SubprocessError, OSError):
        return False


def send_alert(mac, name, brand):
    """Visible alert to the user about the unauthorized device."""
    title = "BlueSky: Bluetooth intruder detected"
    content = f"{name} ({mac}) - {brand} detected and not authorized"
    return _termux_notification(title, content)


def try_disconnect(mac):
    """Best-effort selective disconnection of the MAC via ADB.

    Not all Android versions expose a direct per-MAC disconnect command.
    Several known avenues are tried; True is returned only if some command
    was accepted without obvious error.
    """
    candidates = [
        ["adb", "shell", "cmd", "bluetooth_manager", "disconnect", mac],
        [
            "adb", "shell", "am", "broadcast", "-a",
            "android.bluetooth.device.action.ACL_DISCONNECT",
            "--es", "android.bluetooth.device.extra.DEVICE", mac,
        ],
    ]
    for cmd in candidates:
        try:
            res = subprocess.run(cmd, capture_output=True, text=True, timeout=10)
        except (FileNotFoundError, subprocess.SubprocessError, OSError):
            continue
        out = ((res.stdout or "") + (res.stderr or "")).lower()
        if res.returncode == 0 and "error" not in out and "exception" not in out:
            return True
    return False


def log_event(log_path, mac, name, brand, disconnected):
    """Append a JSON line to the intruders history."""
    record = {
        "timestamp": datetime.now().isoformat(timespec="seconds"),
        "mac": mac,
        "name": name,
        "brand": brand,
        "disconnected": bool(disconnected),
    }
    try:
        with open(log_path, "a", encoding="utf-8") as fh:
            fh.write(json.dumps(record, ensure_ascii=False) + "\n")
    except OSError:
        pass


def handle_intruder(mac, name, brand, log_path):
    """Full response flow: alert, disconnect and record."""
    send_alert(mac, name, brand)
    disconnected = try_disconnect(mac)
    log_event(log_path, mac, name, brand, disconnected)
    return disconnected
