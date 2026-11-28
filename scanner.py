#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""scanner.py - Descubrimiento de dispositivos Bluetooth (solo stdlib).

Fuente principal : 'adb shell dumpsys bluetooth_manager'
Fuente de respaldo: 'termux-bluetooth-scan'
Si ninguna esta disponible se devuelve una lista vacia sin romper.
"""

import json
import re
import subprocess

MAC_RE = re.compile(r"\b([0-9A-Fa-f]{2}(?::[0-9A-Fa-f]{2}){5})\b")


def normalize_mac(mac):
    """Normaliza a AA:BB:CC:DD:EE:FF (mayusculas). Vacio si no es valido."""
    hexdigits = re.sub(r"[^0-9A-Fa-f]", "", mac or "").upper()
    if len(hexdigits) != 12:
        return ""
    return ":".join(hexdigits[i:i + 2] for i in range(0, 12, 2))


def _run(cmd, timeout=15):
    """Ejecuta un comando y devuelve stdout. Nunca lanza excepcion."""
    try:
        res = subprocess.run(
            cmd, capture_output=True, text=True, timeout=timeout
        )
        return res.stdout or ""
    except (FileNotFoundError, subprocess.SubprocessError, OSError):
        return ""


def _own_adapter_mac(dumpsys_text=""):
    """Intenta obtener el MAC del propio adaptador para no marcarlo intruso."""
    out = _run(["adb", "shell", "settings", "get", "secure", "bluetooth_address"])
    m = MAC_RE.search(out)
    if m:
        return normalize_mac(m.group(1))
    m = re.search(r"mAddress[=:\s]+([0-9A-Fa-f:]{17})", dumpsys_text)
    if m:
        return normalize_mac(m.group(1))
    return ""


def _parse_dumpsys(text):
    """Extrae dispositivos (MAC + nombre) del volcado de dumpsys."""
    devices = {}
    own = _own_adapter_mac(text)
    lines = text.splitlines()

    # Seccion de interes: dispositivos enlazados/conectados.
    section_re = re.compile(
        r"(bonded devices|connected|device list|devices:)", re.IGNORECASE
    )
    name_re = re.compile(r'name[=:]\s*"?([^"\n]+)"?', re.IGNORECASE)

    for idx, line in enumerate(lines):
        m = MAC_RE.search(line)
        if not m:
            continue
        mac = normalize_mac(m.group(1))
        if not mac or mac == own:
            continue
        name = line[m.end():].strip(" :\t\"'")
        if not name:
            for nxt in lines[idx + 1:idx + 3]:
                nm = name_re.search(nxt)
                if nm:
                    name = nm.group(1).strip().strip('"').strip()
                    break
        if mac not in devices:
            devices[mac] = {"mac": mac, "name": name or ""}

    # Si el parseo por seccion no dio nada, se acepta cualquier MAC vista
    # (excluyendo el propio adaptador). Evita falsos negativos.
    return list(devices.values())


def scan_adb():
    """Escaneo via ADB usando dumpsys bluetooth_manager."""
    out = _run(["adb", "shell", "dumpsys", "bluetooth_manager"], timeout=20)
    if not out:
        return []
    return _parse_dumpsys(out)


def _parse_termux(text):
    """Parsea la salida de termux-bluetooth-scan (JSON o texto plano)."""
    devices = {}
    stripped = text.strip()
    if stripped.startswith("{") or stripped.startswith("["):
        try:
            data = json.loads(stripped)
            items = data if isinstance(data, list) else data.get("devices", [])
            for it in items:
                if not isinstance(it, dict):
                    continue
                raw = it.get("address") or it.get("mac")
                mac = normalize_mac(raw) if raw else ""
                if mac:
                    devices[mac] = {"mac": mac, "name": it.get("name", "") or ""}
            if devices:
                return list(devices.values())
        except (json.JSONDecodeError, ValueError):
            pass

    for line in text.splitlines():
        m = MAC_RE.search(line)
        if not m:
            continue
        mac = normalize_mac(m.group(1))
        if not mac:
            continue
        name = line[m.end():].strip(" :\t\"'")
        if mac not in devices:
            devices[mac] = {"mac": mac, "name": name}
    return list(devices.values())


def scan_termux():
    """Escaneo de respaldo via el helper de Termux (si esta instalado)."""
    out = _run(["termux-bluetooth-scan"], timeout=25)
    if not out:
        return []
    return _parse_termux(out)


def scan_devices():
    """Devuelve lista de {'mac': str, 'name': str}. ADB primero, Termux luego."""
    devices = scan_adb()
    if devices:
        return devices
    return scan_termux()
