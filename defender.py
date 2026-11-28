#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""defender.py - Alertas y respuesta defensiva ante intrusos Bluetooth.

- Notifica al usuario con 'termux-notification'.
- Intenta la desconexion selectiva de la MAC intrusa via ADB (best-effort).
- Registra el evento en el log de intrusos.
"""

import json
import subprocess
from datetime import datetime


def _termux_notification(title, content):
    """Envia una notificacion de Termux. Devuelve True si se pudo lanzar."""
    try:
        subprocess.run(
            [
                "termux-notification",
                "--title", title,
                "--content", content,
                "--priority", "high",
                "--id", "cieloazul-intruder",
            ],
            capture_output=True, text=True, timeout=10,
        )
        return True
    except (FileNotFoundError, subprocess.SubprocessError, OSError):
        return False


def send_alert(mac, name, brand):
    """Alerta visible al usuario sobre el dispositivo no autorizado."""
    title = "CieloAzul: intruso Bluetooth"
    content = f"{name} ({mac}) - {brand} detectado y no autorizado"
    return _termux_notification(title, content)


def try_disconnect(mac):
    """Desconexion selectiva best-effort de la MAC via ADB.

    No todos los Android exponen un comando de desconexion directo por MAC.
    Se prueban varias vias conocidas; se devuelve True solo si algun comando
    fue aceptado sin error evidente.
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
    """Agrega una linea JSON al historial de intrusos."""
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
    """Flujo completo de respuesta: alertar, desconectar y registrar."""
    send_alert(mac, name, brand)
    disconnected = try_disconnect(mac)
    log_event(log_path, mac, name, brand, disconnected)
    return disconnected
