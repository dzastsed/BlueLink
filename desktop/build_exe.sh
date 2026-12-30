#!/usr/bin/env bash
# Builds the Windows exe with PyInstaller.
#
#   ./build_exe.sh             personal build: ../local/ icon + bundled ffmpeg (GPL build, for your own use)
#   DCR_PUBLIC=1 ./build_exe.sh    public build: placeholder icon, NO bundled ffmpeg (uses ffmpeg from PATH if installed)
#
# Needs: pip install -r requirements.txt pyinstaller   (+ imageio-ffmpeg for the personal build). Output: ../release/
set -euo pipefail
cd "$(dirname "$0")"
ROOT=".."
VARIANT=public; [ -z "${DCR_PUBLIC:-}" ] && [ -f "$ROOT/local/icon.ico" ] && VARIANT=personal
if [ "$VARIANT" = personal ]; then ICO="$ROOT/local/icon.ico"; PNG="$ROOT/local/icon.png"; EXTRA="--collect-all imageio_ffmpeg"
else ICO="$ROOT/assets/icon.ico"; PNG="$ROOT/assets/icon.png"; EXTRA="--exclude-module imageio_ffmpeg"; fi
mkdir -p "$ROOT/release" "$ROOT/.build"
python -m PyInstaller --noconfirm --onefile --windowed --name "DCR-PC300-Remote-$VARIANT" \
    --icon "$ICO" --add-data "$PNG;." $EXTRA \
    --collect-submodules winrt --hidden-import winrt.windows.foundation --hidden-import winrt.windows.foundation.collections \
    --distpath "$ROOT/release" --workpath "$ROOT/.build/work" --specpath "$ROOT/.build" viewer.py
ls -la "$ROOT/release/DCR-PC300-Remote-$VARIANT.exe"
