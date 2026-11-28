#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""BlueSky - Defensive Bluetooth device monitor for Termux (Android).

Defensive CLI security tool that watches Bluetooth devices connected on the
local terminal and responds to devices not on the configured whitelist.

Modules:
    scanner.py   : scanning via 'adb shell dumpsys bluetooth_manager'
                  with fallback to 'termux-bluetooth-scan'.
    defender.py  : alerts via 'termux-notification' and selective disconnect via ADB.
    oui_lookup.py: offline OUI dictionary for brand identification.

Usage:
    bluesky --setup     Configure whitelist of trusted devices.
    bluesky --guard     Continuous surveillance (sampling every 0.5 seconds).
    bluesky --history   Show intrusion history detected.
"""

import asyncio
import json
import re
import sys
from datetime import datetime
from pathlib import Path

import defender
import oui_lookup
import scanner

CONFIG_DIR = Path.home() / ".config" / "bluesky"
WHITELIST_PATH = CONFIG_DIR / "whitelist.json"
LOG_PATH = CONFIG_DIR / "intruders.log"

GUARD_INTERVAL = 0.5  # seconds between samples


def ensure_config_dir():
    try:
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    except OSError:
        pass


def load_whitelist():
    """Load the whitelist of trusted devices."""
    if not WHITELIST_PATH.exists():
        return {}
    try:
        with WHITELIST_PATH.open("r", encoding="utf-8") as fh:
            data = json.load(fh)
    except (json.JSONDecodeError, OSError):
        return {}
    if isinstance(data, dict) and isinstance(data.get("devices"), dict):
        return data["devices"]
    if isinstance(data, dict):
        return data
    return {}


def save_whitelist(devices):
    """Persist the whitelist (exclusively under ~/.config/bluesky/)."""
    ensure_config_dir()
    payload = {
        "updated": datetime.now().isoformat(timespec="seconds"),
        "devices": devices,
    }
    try:
        with WHITELIST_PATH.open("w", encoding="utf-8") as fh:
            json.dump(payload, fh, ensure_ascii=False, indent=2)
    except OSError:
        pass


def _whitelist_mtime():
    try:
        return WHITELIST_PATH.stat().st_mtime
    except OSError:
        return None


def _is_valid_mac(mac):
    canonical = oui_lookup.normalize_mac(mac)
    return bool(canonical) and len(canonical) == 17


def cmd_setup():
    """Configure the interactive whitelist of trusted devices."""
    ensure_config_dir()
    whitelist = load_whitelist()
    print("[*] Scanning available Bluetooth devices...")
    found = scanner.scan_devices()
    if found:
        print(f"[*] Detected {len(found)} device(s).")
        for dev in found:
            mac = dev.get("mac", "")
            name = dev.get("name") or "(no name)"
            brand = oui_lookup.lookup(mac)
            if mac in whitelist:
                print(f"    [already listed] {mac} {name} ({brand})")
                continue
            answer = input(f"  Authorize {mac} {name} ({brand})? [y/N]: ").strip().lower()
            if answer in ("y", "yes"):
                whitelist[mac] = {
                    "name": name,
                    "brand": brand,
                    "added": datetime.now().isoformat(timespec="seconds"),
                }
    else:
        print("[!] No devices detected (ADB and termux-bluetooth-scan did not respond).")
        print("    You can authorize a device manually by its MAC.")

    while True:
        mac_input = input("Add MAC manually (empty to finish): ").strip()
        if not mac_input:
            break
        mac = oui_lookup.normalize_mac(mac_input)
        if not _is_valid_mac(mac_input):
            print("  [!] Invalid MAC format. Example: AA:BB:CC:DD:EE:FF")
            continue
        name = input("  Name (optional): ").strip() or "(manual)"
        whitelist[mac] = {
            "name": name,
            "brand": oui_lookup.lookup(mac),
            "added": datetime.now().isoformat(timespec="seconds"),
        }
        print(f"  [+] {mac} added to whitelist.")

    save_whitelist(whitelist)
    print(f"[OK] Whitelist saved at {WHITELIST_PATH}")


async def _guard_loop():
    loop = asyncio.get_running_loop()
    known = {}
    last_mtime = _whitelist_mtime()
    whitelist = load_whitelist()
    if not whitelist:
        print("[!] Whitelist empty. Run first: bluesky --setup")
        print("    Continuing surveillance over everything unknown.")

    print(f"[*] Active surveillance (sampling every {GUARD_INTERVAL} s). Ctrl+C to exit.")

    while True:
        if _whitelist_mtime() != last_mtime:
            whitelist = load_whitelist()
            last_mtime = _whitelist_mtime()

        devices = []
        try:
            devices = await loop.run_in_executor(None, scanner.scan_devices)
        except Exception:
            devices = []

        for dev in devices:
            mac = dev.get("mac", "")
            if mac and mac in whitelist:
                continue
            name = dev.get("name") or "(no name)"
            brand = oui_lookup.lookup(mac)
            now = datetime.now()
            last_alert = known.get(mac)
            if last_alert and (now - last_alert).total_seconds() < 60:
                continue
            known[mac] = now
            defender.handle_intruder(mac, name, brand, LOG_PATH)
            print(f"[!] INTRUDER: {mac} {name} ({brand})")

        await asyncio.sleep(GUARD_INTERVAL)


def cmd_guard():
    """Start continuous surveillance via asyncio with 0.5 s interval."""
    import subprocess as _sp
    if _sp.run(["sh", "-c", "command -v adb >/dev/null 2>&1"], capture_output=True).returncode != 0:
        print("[!] 'adb' is not available in PATH. Surveillance will not be effective.")
    print("[*] Surveillance mode started.")
    try:
        asyncio.run(_guard_loop())
    except KeyboardInterrupt:
        print("\n[*] Surveillance stopped.")


def cmd_history():
    """Show history of detected intrusions."""
    if not LOG_PATH.exists():
        print("[*] No intrusion history yet.")
        return
    print(f"[*] Intrusion history ({LOG_PATH}):\n")
    with LOG_PATH.open("r", encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            try:
                rec = json.loads(line)
            except json.JSONDecodeError:
                print(line)
                continue
            ts = rec.get("timestamp", "?")
            mac = rec.get("mac", "?")
            name = rec.get("name", "?")
            brand = rec.get("brand", "?")
            state = "disconnected" if rec.get("disconnected") else "alert"
            print(f"  {ts}  {mac}  {name}  [{brand}]  -> {state}")


def main(argv):
    if len(argv) < 2 or argv[1] in ("-h", "--help", "help"):
        print(__doc__)
        print("Options: --setup | --guard | --history")
        return 0
    cmd = argv[1]
    if cmd == "--setup":
        cmd_setup()
    elif cmd == "--guard":
        cmd_guard()
    elif cmd == "--history":
        cmd_history()
    else:
        print(f"[!] Unknown option: {cmd}")
        print("    Usage: bluesky --setup | --guard | --history")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
