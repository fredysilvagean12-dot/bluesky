#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""CieloAzul - Monitor defensivo de dispositivos Bluetooth para Termux (Android).

Herramienta CLI de seguridad defensiva que vigila los dispositivos Bluetooth
que estan conectados en el propio terminal y responde ante dispositivos que no
estan en la lista blanca configurada.

Modulos:
    scanner.py   : escaneo via 'adb shell dumpsys bluetooth_manager'
                  con respaldo en 'termux-bluetooth-scan'.
    defender.py  : alertas via 'termux-notification' y desconexion selectiva via ADB.
    oui_lookup.py: diccionario OUI offline para identificacion de marcas.

Modo de uso:
    cieloazul --setup     Configurar lista blanca de dispositivos confiables.
    cieloazul --guard     Vigilancia continua (muestreo cada 0.5 segundos).
    cieloazul --history   Mostrar historial de intrusiones detectadas.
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

CONFIG_DIR = Path.home() / ".config" / "cieloazul"
WHITELIST_PATH = CONFIG_DIR / "whitelist.json"
LOG_PATH = CONFIG_DIR / "intruders.log"

GUARD_INTERVAL = 0.5  # segundos entre muestreas


def ensure_config_dir():
    try:
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    except OSError:
        pass


def load_whitelist():
    """Carga la lista blanca de dispositivos confiables."""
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
    """Persiste la lista blanca (exclusivamente en ~/.config/cieloazul/)."""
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
    """Configura la lista blanca interactiva de dispositivos confiables."""
    ensure_config_dir()
    whitelist = load_whitelist()
    print("[*] Escaneando dispositivos Bluetooth disponibles...")
    found = scanner.scan_devices()
    if found:
        print(f"[*] Detectados {len(found)} dispositivo(s).")
        for dev in found:
            mac = dev.get("mac", "")
            name = dev.get("name") or "(sin nombre)"
            brand = oui_lookup.lookup(mac)
            if mac in whitelist:
                print(f"    [ya en lista] {mac} {name} ({brand})")
                continue
            answer = input(f"  ¿Autorizar {mac} {name} ({brand})? [s/N]: ").strip().lower()
            if answer in ("s", "si", "sí", "y", "yes"):
                whitelist[mac] = {
                    "name": name,
                    "brand": brand,
                    "added": datetime.now().isoformat(timespec="seconds"),
                }
    else:
        print("[!] No se detectaron dispositivos (ADB y termux-bluetooth-scan no respondieron).")
        print("    Puedes autorizar manualmente un dispositivo por su MAC.")

    while True:
        mac_input = input("Agregar MAC manualmente (vacio para terminar): ").strip()
        if not mac_input:
            break
        mac = oui_lookup.normalize_mac(mac_input)
        if not _is_valid_mac(mac_input):
            print("  [!] Formato de MAC invalido. Ejemplo: AA:BB:CC:DD:EE:FF")
            continue
        name = input("  Nombre (opcional): ").strip() or "(manual)"
        whitelist[mac] = {
            "name": name,
            "brand": oui_lookup.lookup(mac),
            "added": datetime.now().isoformat(timespec="seconds"),
        }
        print(f"  [+] {mac} agregado a la lista blanca.")

    save_whitelist(whitelist)
    print(f"[OK] Lista blanca guardada en {WHITELIST_PATH}")


async def _guard_loop():
    loop = asyncio.get_running_loop()
    known = {}
    last_mtime = _whitelist_mtime()
    whitelist = load_whitelist()
    if not whitelist:
        print("[!] Lista blanca vacia. Ejecuta primero: cieloazul --setup")
        print("    Continuando con vigilancia sobre todo lo desconocido.")

    print(f"[*] Vigilancia activa (muestreo cada {GUARD_INTERVAL} s). Ctrl+C para salir.")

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
            name = dev.get("name") or "(sin nombre)"
            brand = oui_lookup.lookup(mac)
            now = datetime.now()
            last_alert = known.get(mac)
            if last_alert and (now - last_alert).total_seconds() < 60:
                continue
            known[mac] = now
            defender.handle_intruder(mac, name, brand, LOG_PATH)
            print(f"[!] INTRUSO: {mac} {name} ({brand})")

        await asyncio.sleep(GUARD_INTERVAL)


def cmd_guard():
    """Inicia la vigilancia continua via asyncio con intervalo de 0.5 s."""
    import subprocess as _sp
    if _sp.run(["sh", "-c", "command -v adb >/dev/null 2>&1"], capture_output=True).returncode != 0:
        print("[!] 'adb' no esta disponible en PATH. La vigilancia no sera efectiva.")
    print("[*] Modo vigilancia iniciado.")
    try:
        asyncio.run(_guard_loop())
    except KeyboardInterrupt:
        print("\n[*] Vigilancia detenida.")


def cmd_history():
    """Muestra el historial de intrusiones detectadas."""
    if not LOG_PATH.exists():
        print("[*] Sin historial de intrusiones todavia.")
        return
    print(f"[*] Historial de intrusiones ({LOG_PATH}):\n")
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
            state = "desconectado" if rec.get("disconnected") else "alerta"
            print(f"  {ts}  {mac}  {name}  [{brand}]  -> {state}")


def main(argv):
    if len(argv) < 2 or argv[1] in ("-h", "--help", "help"):
        print(__doc__)
        print("Opciones: --setup | --guard | --history")
        return 0
    cmd = argv[1]
    if cmd == "--setup":
        cmd_setup()
    elif cmd == "--guard":
        cmd_guard()
    elif cmd == "--history":
        cmd_history()
    else:
        print(f"[!] Opcion desconocida: {cmd}")
        print("    Usa: cieloazul --setup | --guard | --history")
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
