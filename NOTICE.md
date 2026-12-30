# Third-party notices

This project's own code is MIT-licensed (see LICENSE). It uses:

| Component | Used by | License (verify against the version you ship) |
|---|---|---|
| Pillow | desktop | HPND (MIT-style) |
| winrt-* Python projection packages | desktop | MIT |
| PyInstaller | desktop build only | GPL-2.0-or-later **with a bootloader exception** that permits distributing the built exe under any license |
| imageio-ffmpeg + the ffmpeg binary it bundles | desktop, **the released BlueLink.exe** | wrapper: BSD-2-Clause; the bundled ffmpeg build is **GPLv3** (`--enable-gpl --enable-version3 --enable-libx264`) |
| Android SDK / platform `android.jar` | android build only | Android SDK license terms |

The released `BlueLink.exe` bundles that GPLv3 ffmpeg build (used only to stitch frames into MP4 when filming). ffmpeg's
source code and license are available from https://ffmpeg.org/ and https://www.gyan.dev/ffmpeg/builds/ ; ffmpeg runs as a separate
program, BlueLink's own code remains MIT. Building from source without imageio-ffmpeg installed leaves ffmpeg out
(it then uses an ffmpeg on your PATH).

"Sony", "Handycam", "DCR-PC300", "CLIÉ" and "Memory Stick" are trademarks of their owners; "Bluetooth" is a trademark
of Bluetooth SIG, Inc. They are used here only to say what this software works with. This project is not affiliated with
or endorsed by any of them.
