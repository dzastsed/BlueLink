# BlueLink

**Bluetooth remote camera for the Sony DCR-PC300 (unofficial)**

BlueLink gives you live view, filming, photos and remote control (zoom, pan/tilt, tape record) of a Sony **DCR-PC300** Handycam over **Bluetooth**, on **Windows** and **Android**.

The camcorder has a *Remote Camera* mode (Bluetooth Basic Imaging Profile) that was meant for Sony CLIÉ PDAs. Windows has
no BIP support and no modern app talks to it, so this project implements the client side itself (OBEX over RFCOMM).
Protocol notes: [docs/PROTOCOL.md](docs/PROTOCOL.md).

> Unofficial, reverse-engineered, no warranty. Not affiliated with or endorsed by Sony. Tested only on one DCR-PC300.

## Screenshot
Android app, live view from the camcorder (the picture is the camcorder's own view, here a Mini-DV tape):

<img src="docs/images/android-live-view.jpg" alt="Android app showing the live view from a DCR-PC300" width="320">


**For comparison** - the camcorder's own screen at the same moment, showing "Remote camera active":

<img src="docs/images/comparison.jpg" alt="DCR-PC300 screen showing Remote camera active" width="320">


## Demo
Zoom, pan/tilt and re-centre from the Android app, with the arrow buttons (left) and with the optional joystick (right).
Full quality: [regular.mp4](docs/images/regular.mp4), [joystick.mp4](docs/images/joystick.mp4).

<table><tr>
<td align="center"><img src="docs/images/regular.gif" alt="BlueLink with arrow buttons: zoom and pan/tilt" width="240"><br>Arrow buttons</td>
<td align="center"><img src="docs/images/joystick.gif" alt="BlueLink with the joystick: pan/tilt and reset" width="240"><br>Joystick mode</td>
</tr></table>

## Features
| | Windows (`desktop/`) | Android (`android/`) |
|---|---|---|
| Pick any paired camcorder, remembers last one | yes | yes |
| Refresh / pair list | yes | yes |
| Live view (~5-10 fps, 160x120 preview) | yes | yes |
| Filming -> MP4 | frames saved live, stitched to MP4 when you stop | encoded straight to H.264 MP4 |
| Photos | saved on the PC; also asks the camcorder to store a still | saved to the phone; same |
| Gallery (thumbnails, open, delete) | yes | yes |
| Zoom (W/T), pan/tilt (arrows or optional joystick), re-centre | yes | yes |
| Tape REC / STOP (optional confirmation) | yes | yes |
| Dark / light theme | - | follows the system |

**Verified on hardware:** connection, live view, filming, preview-size photos, zoom, pan/tilt (left, up), centre and tape
record/stop (both platforms).
**Not verified:** full-size (640x480) photo download from the Memory Stick (needs a Memory Stick); pan right and tilt down
(assumed to be the mirror of left/up). The control commands are a Sony extension that was reverse engineered from
the original CLIE client, see [docs/PROTOCOL.md](docs/PROTOCOL.md).

## Quick start
1. On the camcorder: Menu > **Remote camera** (it shows "standby"). Pair it with your PC/phone first (when phone/PC asks for passkey, enter 0000, and then camera will ask for passkey, enter the same 0000 again).
2. **Windows:** run `BlueLink.exe` from the Releases page, choose the camcorder, **Connect**.
   ffmpeg (for stitching filmed frames into MP4) is bundled in the exe; when running from source, install `imageio-ffmpeg`
   or [ffmpeg](https://ffmpeg.org/) on your `PATH` (without it, frames are kept and you get a message).
3. **Android:** install `BlueLink.apk` (allow installs from unknown sources), choose the camcorder, **Connect**.

Always **Disconnect** before closing - if a client dies abruptly the camcorder may refuse new connections until you toggle
its Bluetooth.

## Run / build from source
```text
desktop/   Python 3.9+, Windows 10/11   ->  pip install -r desktop/requirements.txt ; python desktop/viewer.py
android/   plain Java, Android SDK + JDK 17+, no Gradle  ->  android/build.sh
tools/     make_icons.py generates the placeholder icons
assets/    placeholder app icon (replace with your own)
docs/      protocol notes
```
Build the exe: `pip install pyinstaller` then `desktop/build_exe.sh` (Git Bash). Output goes to `release/`.
Release APKs should be signed with **your own** key: `KEYSTORE=... KS_PASS=... KEY_ALIAS=... android/build.sh`.

## Layout
```text
desktop/bip.py       OBEX/BIP client (sockets)        android/src/.../BipClient.java   same protocol in Java
desktop/btscan.py    device list + SDP channel lookup  android/src/.../MainActivity.java, GalleryActivity.java, Mp4Recorder.java
desktop/viewer.py    GUI, recording, MP4              android/res/                      icon resources
desktop/gallery.py   gallery window                   desktop/keylab.py  hand-test panel for every key code
```

## Licence
MIT for this project's code (see [LICENSE](LICENSE)); third-party notes in [NOTICE.md](NOTICE.md).
