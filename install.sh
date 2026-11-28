#!/data/data/com.termux/files/usr/bin/bash
# Instalador de CieloAzul para Termux.
# Crea el comando 'cieloazul' en $PREFIX/bin/cieloazul
set -e

SRC_DIR="$(cd "$(dirname "$0")" && pwd)"
PREFIX_DIR="${PREFIX:-/data/data/com.termux/files/usr}"
TARGET="$PREFIX_DIR/bin/cieloazul"

mkdir -p "$PREFIX_DIR/bin"

cat > "$TARGET" <<WRAPPER
#!/data/data/com.termux/files/usr/bin/bash
exec python3 "$SRC_DIR/cieloazul.py" "\$@"
WRAPPER

chmod +x "$TARGET"
echo "[OK] CieloAzul instalado en $TARGET"
echo "    Ejecuta: cieloazul --help"
