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
