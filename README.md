# BlueSky - Defensive Bluetooth monitor for Termux (Android)

Defensive CLI security tool that watches Bluetooth devices connected to the local terminal and responds to unauthorized devices.

## Installation

```bash
chmod +x install.sh
./install.sh
```

This creates the `bluesky` command in `$PREFIX/bin/bluesky`.

## Usage

```bash
bluesky --setup     # Configure whitelist interactively
bluesky --guard     # Continuous surveillance (sampling every 0.5 s)
bluesky --history   # History of detected intrusions
```

## Project Rules

- Only standard Python 3 libraries (`asyncio`, `subprocess`, `json`, `re`, `os`, `pathlib`, `datetime`).
- No `pkg install` / `apt install` / `pip install` or internet `curl` requests.
- Configuration and logs exclusively in `~/.config/bluesky/`.
- The private copy (`~/bluesky_privado/`) contains `EXPLICACION_TECNICA.md`.