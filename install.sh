#!/data/data/com.termux/files/usr/bin/bash
# BlueSky installer for Termux.
# Creates the 'bluesky' command in $PREFIX/bin/bluesky
set -e

SRC_DIR="$(cd "$(dirname "$0")" && pwd)"
PREFIX_DIR="${PREFIX:-/data/data/com.termux/files/usr}"
TARGET="$PREFIX_DIR/bin/bluesky"

mkdir -p "$PREFIX_DIR/bin"

cat > "$TARGET" <<WRAPPER
#!/data/data/com.termux/files/usr/bin/bash
exec python3 "$SRC_DIR/bluesky.py" "\$@"
WRAPPER

chmod +x "$TARGET"
echo "[OK] BlueSky installed at $TARGET"
echo "    Run: bluesky --help"