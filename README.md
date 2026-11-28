# CieloAzul - Monitor defensivo de Bluetooth para Termux (Android)

Herramienta CLI de seguridad defensiva que vigila los dispositivos Bluetooth
conectados al propio terminal y responde ante dispositivos no autorizados.

## Instalación

```bash
chmod +x install.sh
./install.sh
```

Esto crea el comando `cieloazul` en `$PREFIX/bin/cieloazul`.

## Uso

```bash
cieloazul --setup     # Configurar lista blanca interactiva
cieloazul --guard     # Vigilancia continua (muestreo cada 0.5 s)
cieloazul --history   # Historial de intrusiones detectadas
```

## Reglas del proyecto

- Solo librerías estándar de Python 3 (`asyncio`, `subprocess`, `json`, `re`, `os`, `pathlib`, `datetime`).
- Sin `pkg install` / `apt install` / `pip install` ni peticiones `curl` a internet.
- Configuración y logs exclusivamente en `~/.config/cieloazul/`.
- La copia privada (`~/cieloazul_privado/`) contiene `EXPLICACION_TECNICA.md`.
