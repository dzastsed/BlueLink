# Third-party notices

This project's own code is MIT-licensed (see LICENSE). It uses:

| Component | Used by | License (verify against the version you ship) |
|---|---|---|
| Pillow | desktop | HPND (MIT-style) |
| winrt-* Python projection packages | desktop | MIT |
| PyInstaller | desktop build only | GPL-2.0-or-later **with a bootloader exception** that permits distributing the built exe under any license |
| imageio-ffmpeg + the ffmpeg binary it downloads/bundles | desktop, **personal builds only** | wrapper: BSD-2-Clause; the bundled ffmpeg build is **GPLv3** (`--enable-gpl --enable-version3 --enable-libx264`) |
| Android SDK / platform `android.jar` | android build only | Android SDK license terms |

The public desktop build (`DCR_PUBLIC=1 desktop/build_exe.sh`) does not bundle ffmpeg; it calls an ffmpeg
you install yourself. Do not publish the "personal" exe unless you also comply with the GPL for the bundled ffmpeg
(provide corresponding source / license text).

"Sony", "Handycam", "DCR-PC300", "CLIÉ" and "Memory Stick" are trademarks of their owners; "Bluetooth" is a trademark
of Bluetooth SIG, Inc. They are used here only to say what this software works with. This project is not affiliated with
or endorsed by any of them.
