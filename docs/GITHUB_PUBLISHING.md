# Publishing this on GitHub - research notes and checklist

## 1. Is it new? (searched Dec 2026)
No open-source **BIP Remote Camera client** turned up. Nearest things found:
- BlueZ `obexd` got client-side BIP patches from Collabora in 2024 (image transfer; no sign of Remote Camera):
  <https://patchwork.kernel.org/project/bluetooth/cover/20240916132813.165731-1-frederic.danis@collabora.com/mbox>
- Zephyr RTOS has a BIP API incl. the Remote Camera service UUID, but as a *server* callback set:
  <https://docs.zephyrproject.org/latest/doxygen/html/group__bt__bip.html>
- Generic OBEX libraries (not BIP): <https://github.com/nccgroup/nOBEX>, <https://pypi.python.org/pypi/PyOBEX/0.10>
- Sony's own Remote Camera app for CLIÉ handhelds (the original client; Palm OS, discontinued) - manuals at
  <https://sonyclie.org/manuals/TG50/CLIE_application_manual/33_rcm/rcm_00100.html>
That gap is a good reason to publish; the unknown pan/tilt/zoom/tape commands are an obvious "help wanted".

## 2. Do NOT commit these (already in `.gitignore`)
| What | Why |
|---|---|
| The Sony PDFs | copyrighted manuals |
| `local/icon_source.png` and icons derived from it | it is an illustration from Sony's manual; the repo ships a neutral placeholder in `assets/` instead. If you want that icon in a public repo, get Sony's permission or draw your own |
| `local/debug.keystore`, any `.jks` | signing keys |
| `captures/`, `settings.json` | your photos/videos and device address |
| `release/` | binaries belong in a GitHub Release, not in git history |

## 3. Licence decisions
- Own code: MIT is set in `LICENSE` (put your name in it) - Apache-2.0 is the alternative if you want an explicit patent grant.
- **ffmpeg:** the ffmpeg that `imageio-ffmpeg` bundles is a **GPLv3** build. The *personal* exe contains it; the *public* exe does
  not (`BLUELINK_PUBLIC=1`). Upload only the public builds, or accept GPL obligations. See `NOTICE.md`.
- PyInstaller: GPL with a bootloader exception that allows distributing built exes under any licence (check current text).

## 4. Trademarks and wording
Naming a product you interoperate with is generally fine as *nominative use* if you use only what's needed to identify it,
don't imply endorsement and say it's unofficial (see e.g. <https://opensource.fb.com/legal/trademark>,
<https://opensource.google.com/docs/casebook/trademarks>). So:
- repo name: **BlueLink** (a function-style name; nothing Sony-branded in the title);
- description: "Unofficial Bluetooth BIP Remote Camera client for the Sony DCR-PC300 Handycam (Windows + Android)";
- keep the disclaimer from the README; don't use Sony logos.
(General guidance, not legal advice; none of the sources addressed Sony specifically.)

## 5. Release steps
1. `python tools/make_icons.py` (placeholder), then `BLUELINK_PUBLIC=1 desktop/build_exe.sh` and a **release-signed** APK:
   `keytool -genkeypair -v -keystore my-release.jks -alias release -keyalg RSA -keysize 2048 -validity 10000`
   (keep the key private and backed up - losing it blocks future updates), then
   `KEYSTORE=my-release.jks KS_PASS=... KEY_ALIAS=release android/build.sh`.
2. Checksums: `sha256sum release/*public* > release/SHA256SUMS.txt`.
3. Create the repo, push the source (`git init`, `git add .`, check `git status` shows no `local/`, `release/`, PDFs).
4. Tag and attach binaries to a **Release** (GitHub docs:
   <https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository>):
   `gh release create v1.0 release/BlueLink-public.exe release/BlueLink-public.apk release/SHA256SUMS.txt --title "v1.0" --notes "Unofficial client; see README for status and known limits."`
5. Expect Windows SmartScreen / antivirus warnings for an unsigned PyInstaller exe - say so in the release notes and
   publish the checksums. Android will warn about installing from outside the Play Store.
6. Repo topics: `bluetooth`, `obex`, `bip`, `handycam`, `sony`, `camcorder`, `remote-camera`, `windows`, `android`, `reverse-engineering`.
7. Add real screenshots to the README (the ones from testing show your room/phone status bar - crop or retake them).

## 6. Honest status to put in the README
Works: connect, live view, filming, preview photos. Unverified: full-size photo download. Unknown: zoom, pan/tilt, tape
record commands. One tested camcorder.
