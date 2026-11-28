#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""oui_lookup.py - Diccionario OUI offline para identificar marcas Bluetooth.

La base OUI usa los primeros 6 dígitos hexadecimales del MAC (el prefijo de
fabricante u OUI). Es un subconjunto curado y facilmente ampliable; no realiza
ninguna peticion de red y no requiere conexion a internet.
"""

import re

# Prefijo OUI (6 digitos hex, sin separadores) -> marca comun.
# Nota: son identificadores de fabricante (OUI), no direcciones MAC completas.
OUI_DB = {
    # Apple
    "001B63": "Apple",
    "001EC2": "Apple",
    "0023DF": "Apple",
    "002500": "Apple",
    "002608": "Apple",
    "003EE1": "Apple",
    # Samsung
    "0012FB": "Samsung",
    "001599": "Samsung",
    "001A8A": "Samsung",
    "001D25": "Samsung",
    "002119": "Samsung",
    "002339": "Samsung",
    # Huawei
    "00E0FC": "Huawei",
    "001882": "Huawei",
    "00259E": "Huawei",
    # Intel
    "001B21": "Intel",
    "001E64": "Intel",
    "00216A": "Intel",
    # Microsoft
    "000D3A": "Microsoft",
    "00125A": "Microsoft",
    "00155D": "Microsoft",
    "0050F2": "Microsoft",
    # Sony
    "0013A9": "Sony",
    "001DBA": "Sony",
    "0019C1": "Sony",
    # Google
    "001A11": "Google",
    "3C5AB4": "Google",
    # LG
    "001C62": "LG",
    "001E75": "LG",
    # Logitech
    "000761": "Logitech",
    "001F20": "Logitech",
    # Chipsets comunes
    "001018": "Broadcom",
    "00037F": "Qualcomm",
}


def normalize_mac(mac):
    """Devuelve un MAC canonico AA:BB:CC:DD:EE:FF o cadena vacia si invalido."""
    hexdigits = re.sub(r"[^0-9A-Fa-f]", "", mac or "").upper()
    if len(hexdigits) != 12:
        return ""
    return ":".join(hexdigits[i:i + 2] for i in range(0, 12, 2))


def lookup(mac):
    """Devuelve la marca asociada al OUI del MAC, o 'Desconocido'."""
    hexdigits = "".join(c for c in (mac or "").upper() if c in "0123456789ABCDEF")
    prefix = hexdigits[:6]
    return OUI_DB.get(prefix, "Desconocido")
