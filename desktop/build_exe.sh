#!/usr/bin/env bash
# Builds BlueLink.exe with PyInstaller.
#
#   ./build_exe.sh
#
# Icon: ../local/icon.ico if present (your own artwork, git-ignored), otherwise the placeholder in ../assets/.
# ffmpeg: bundled via imageio-ffmpeg if installed (GPLv3 build, see NOTICE.md); otherwise ffmpeg on PATH is used at run time.
# Needs: pip install -r requirements.txt pyinstaller   (+ imageio-ffmpeg to bundle ffmpeg). Output: ../release/BlueLink.exe
set -euo pipefail
cd "$(dirname "$0")"
ROOT=".."
if [ -f "$ROOT/local/icon.ico" ]; then ICO="$ROOT/local/icon.ico"; PNG="$ROOT/local/icon.png"; else ICO="$ROOT/assets/icon.ico"; PNG="$ROOT/assets/icon.png"; fi
if python -c "import imageio_ffmpeg" 2>/dev/null; then EXTRA="--collect-all imageio_ffmpeg"; else EXTRA="--exclude-module imageio_ffmpeg"; fi
mkdir -p "$ROOT/release" "$ROOT/.build"
python -m PyInstaller --noconfirm --onefile --windowed --name "BlueLink" \
    --icon "$ICO" --add-data "$PNG;." $EXTRA \
    --collect-submodules winrt --hidden-import winrt.windows.foundation --hidden-import winrt.windows.foundation.collections \
    --distpath "$ROOT/release" --workpath "$ROOT/.build/work" --specpath "$ROOT/.build" viewer.py
ls -la "$ROOT/release/BlueLink.exe"
