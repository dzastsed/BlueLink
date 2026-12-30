# DCR-PC300 Bluetooth "Remote Camera" - what was found out

Everything here was learned by talking to one Sony DCR-PC300 (Handycam, 2003). Items marked **verified** were observed on
the real camcorder; **unverified** items are implemented from memory of the Bluetooth Basic Imaging Profile (BIP) spec and
may need adjusting.

## Transport
- The camcorder (in *Remote Camera* mode, which shows "Remote camera standby") advertises SDP service class `0x111B`
  (BIP **Imaging Responder**). **verified**
- It is an OBEX server on an RFCOMM channel (channel **1** on this unit; read it from SDP, don't hard-code). **verified**
- Pairing: normal Bluetooth pairing. The manual says a passkey (alphanumeric) is entered on both sides within 30 s.

## OBEX session
| Step | Bytes / values | Result |
|---|---|---|
| Connect `0x80`, version 1.0, max packet `0x2000`, **Target** header `0x46` = `947E7420-4608-11D5-841A-0002A5325B4E` (BIP *Remote Camera*) | | `0xA0` OK + **Connection ID** header `0xCB` (4 bytes) + Who. **verified** |
| Connect with Imaging Responder `8E61F95D-...`, Image Push `E33D9545-...`, Image Pull `8EE9B3D0-...`, Auto Archive `940126C0-...`, Remote Display `94C7CD20-...`, or no Target | | `0xD3` Service Unavailable. **verified** (UUID values recalled from the spec) |
| Disconnect `0x81 0x00 0x03` | | always send it - see "Gotchas" |

## Requests (all `GET`, final bit: opcode `0x83`, with the Connection ID header first)
| Request | Type header (`0x42`, NUL-terminated) | Other headers | Result |
|---|---|---|---|
| Live view frame | `x-bt/img-monitoring` | App-params `0x4C` = `0A 01 <store>` (tag 0x0A "StoreFlag", 1 byte) | **verified**: a small **JPEG** (~160x120, 3-4 KB) in Body/End-of-Body. About 5 fps with one frame per request (10 fps measured when only recording to disk). Response also carries an empty Image-Handle (`0x30`). |
| Take a still on the camcorder | same, `store = 1` | | camcorder stores it on the Memory Stick and (per spec) returns its Image-Handle. Without a Memory Stick: `0xC0` Bad Request. **verified (error case only)** |
| Download stored image | `x-bt/img-img` | Image-Handle `0x30` (UTF-16BE), Image-Descriptor `0x71` (`<image-descriptor version="1.0"><image encoding="JPEG" pixel="640*480"/></image-descriptor>`) | implemented, **unverified** (no Memory Stick available) |
| Capabilities | `x-bt/img-capabilities` | | camcorder **ignores** it (no reply) |
| Extra App-params tags `0x00`-`0x2F` on the live-view request | | | all rejected with `0xC0` |

## What the manual says it can do, but this project does *not* implement
From the Japanese "Bluetooth function" manual (pp. 11-14): from a BIP client the camcorder can record to **tape**
(start/stop), take **640x480 stills** to the Memory Stick, **zoom**, and **pan/tilt** (a digital crop window; the
`PAN/TILT` on/off switch lives on the camcorder under Remote Camera > Settings; digital zoom and macro are disabled while
it is on). The manual leaves the wire format to the client software (Sony's own "Remote Camera" application for CLIÉ
Palm OS handhelds implements it). **The commands for those functions are not known**; capturing what the CLIÉ app sends
would reveal them.

Camcorder-side limits from the manual: remote mode lasts at most 3 hours; it ends after 5 minutes without a connection;
it cannot be entered during tape recording, Memory Stick recording, memory-mix or USB streaming; the camcorder's own
warnings (e.g. "no Memory Stick") are drawn into the preview unless "Camera info display" is switched off.

## Gotchas
- Only one client at a time. A client that dies without sending OBEX Disconnect can leave the camcorder refusing new
  connections until Bluetooth is toggled off/on on the camcorder.
- Windows' built-in Bluetooth stack has no BIP, so this talks to RFCOMM directly (Python `socket.AF_BLUETOOTH` /
  WinRT for service discovery). On Android the imaging service is found by UUID (`createRfcommSocketToServiceRecord`).

## Probe results (desktop/probe.py, DCR-PC300)

- GetMonitoringImage with store=0 works. The reply carries ConnectionID and an empty Image-Handle (0x30) header.
- Rejected with 0xC0: monitoring without AppParams, monitoring with an added Image-Descriptor, extra AppParam tags
  0x30-0x5F/0x80/0xFF next to a valid store flag, and GET of img-status/-display/-listing/-properties/-thm/-archive/-print.
- So zoom/pan/tilt/REC are not reachable through any GET variant tried so far.
- PUT with empty body (img-img/-thm/-display/-status/-monitoring): no reply (timeout); the camcorder then dropped the
  link and stopped accepting connections. Avoid PUT without a real BIP image body; toggle camcorder Bluetooth to recover.
- SETPATH was not tested (the camcorder was already unreachable after the repeated probe run).
- SETPATH (root, flags 2, no name): no reply, then the camcorder hung again and refused connections.
  Both PUT and SETPATH hang the PC300 instead of returning a rejection. Do not send them; recover by resetting
  the camcorder's Bluetooth or power-cycling it.

## Sony vendor OBEX header 0x7F (VERIFIED on the DCR-PC300)

Found by reverse engineering CLIE RemoteCam 1.0/1.1 and its BIP library. It is a normal OBEX byte-sequence header
(id 0x7F, 2-byte length including the 3 header bytes) added to a GetMonitoringImage request, after the AppParams
(`0A 01 <store>`). Earlier attempts that put 0x7F inside AppParams were rejected with 0xC0; as a header it works.

    GET x-bt/img-monitoring: ConnectionID, Type, AppParams(0A 01 00), 7F <len16> <class> <code> <data...>

The camcorder replies on the same GET (with the normal JPEG frame) with its own 0x7F header: `80 <code> <data...>`.

- Class 0x11 control (verified):
  - `11 01` (no data) -> reply `80 01 00 06 00 01 00 00 00 00 00 00 00 00 00 00 05 40` (status blob; meaning unknown).
  - `11 02 10 80 90 A0` -> reply `80 02 10 41 80 00 90 00 A0 00` (key families with 16-bit masks, all 0 except 0x10 = 0x41;
    meaning is not confirmed yet).
- Class 0x10 key event (NOT yet tried): code is one of 0x10, 0x81-0x87, 0x89-0x8F, 0x91-0x97, 0x99-0x9F,
  0xA1-0xA7, 0xA9-0xAF, 0xB0; release codes 0x88/0x98/0xA8. Within a family the code is 0x80/0x90/0xA0 plus a bit index.
  Which code is zoom, pan/tilt or REC is unknown. They may act on the camcorder (zoom, tape record), so try one at a time.
- Python: `Bip.monitoring_ctl(cls, code, data)`; desktop/keytest.py is outdated (it used the old encoding).

### Key test, family 0x81 (press, 1.5 s, release 0x88; one connection each, after 11 01 and 11 02)

All of 0x81-0x87 and the release 0x88 were acknowledged by the camcorder with `7F 80 <code>` (code echoed) and a frame.
The JPEG size trended from about 3.7 KB to 2.4 KB across the run (the picture changed), so something moved.
What each code did on the camcorder was not recorded yet (to be filled in from observation).

### Verified key codes (class 0x10, observed in live-view filmstrips; setup `11 01` + `11 02 10 80 90 A0` sent first)

- `0x82` = zoom in (T). Zooms continuously until the limit.
- `0x8A` = zoom out (W). From full zoom it reached mid zoom in about 2 s; sending `0x88` then held the framing steady
  (stable for 4 s), so `0x88` stops the move.
- `0x88` = release/stop. Codes 0x81, 0x83-0x87 and 0x89, 0x8B-0x8F were not separated yet (the first sweeps ran from
  an already zoomed state, so they showed little); pan/tilt and REC codes are still open.
- Filmstrip helper: desktop/filmstrip.py <code> [stop|none] [seconds]; images go to local/keyshots/ (git-ignored).
- The camcorder's OSD blinks when a client connects; that is normal.

### Zoom and pan/tilt findings so far (camcorder PAN/TILT setting ON)

- Controlled test: with no test code the zoom holds still after `0x88`, so `0x88` stops zoom. Codes 0x81-0x87 all zoom in
  and 0x89-0x8F zoom out (likely speed 1-7 each). `0x8F`/`0x87` at the limit show no change. The 0x80 family is zoom only.
- Pan/tilt is in the 0x90/0xA0 families (user saw one pan to the left). A rough image-shift measurement while holding
  each code (net px at 160x120, content movement): 0x91 +32,0 | 0x92 +28,0 | 0x93 0,0 | 0x94 0,0 | 0x99 +5,-2 |
  0x9A +36,-2 | 0x9B +9,+21 | 0x9C +43,0. It is noisy (lighting changes, crop limits), so directions are not final.
- Use desktop/keylab.py to test every code by hand and write down what each does.

### Code map confirmed by hand with desktop/keylab.py (observed by hand)

- 0x80 family: zoom (0x81-0x87 T, 0x89-0x8F W, 0x88 stop).
- 0x90 family: pan (0x98 = stop). Direction/speed per code still to be listed.
- 0xA0 family: tilt (0xA8 = stop). Direction/speed per code still to be listed.
- Class 0x11 messages: no visible effect.
- 0x10: tape record start/stop (toggle).
- 0xB0: return pan/tilt to normal (centre), zoom is left alone.

### Final map used by the apps (91 = pan left and A1 = tilt up confirmed by hand)

| Function | Codes (class 0x10) | Stop |
|---|---|---|
| Zoom in (T), speed 1-7 | 0x81-0x87 | 0x88 |
| Zoom out (W), speed 1-7 | 0x89-0x8F | 0x88 |
| Pan left | 0x91-0x97 | 0x98 |
| Pan right (assumed mirror) | 0x99-0x9F | 0x98 |
| Tilt up | 0xA1-0xA7 | 0xA8 |
| Tilt down (assumed mirror) | 0xA9-0xAF | 0xA8 |
| Centre pan/tilt (zoom kept) | 0xB0 | none |
| Tape record start/stop (toggle) | 0x10 | the same code |

Speeds 1-7 per code are assumed from the pattern; pan right and tilt down are the mirrored halves and were not
individually confirmed. The desktop viewer and the Android app send the code on button press and the stop code on release.

Update: the camcorder ignores the speed part of the code, so the apps send one fixed code per direction:
zoom T 0x84 / W 0x8C (stop 0x88), pan left 0x94 / right 0x9C (stop 0x98), tilt up 0xA4 / down 0xAC (stop 0xA8).
