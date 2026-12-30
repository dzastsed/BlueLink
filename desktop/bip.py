"""Minimal BIP Remote Camera client (OBEX over RFCOMM) for Sony DCR-PC300."""
import socket, struct, uuid, time
ADDR = "08:00:46:34:0F:B3"
CHANNEL = 1
REMOTE_CAMERA = "947E7420-4608-11D5-841A-0002A5325B4E"

class Bip:
    def __init__(self, addr=ADDR, channel=CHANNEL):
        self.s = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
        self.s.settimeout(15)
        self.s.connect((addr, channel))
        self.cid = None
        self.maxlen = 0x2000
        self._connect()

    def _recv_pkt(self):
        def rd(k):
            b = b''
            while len(b) < k:
                c = self.s.recv(k - len(b))
                if not c: raise ConnectionError("camcorder closed the link")
                b += c
            return b
        h = rd(3)
        n = struct.unpack('>H', h[1:3])[0]
        return h[0], rd(n - 3)

    @staticmethod
    def _headers(d):
        out = {}; i = 0
        while i < len(d):
            hid = d[i]; t = hid & 0xC0
            if t in (0x00, 0x40):
                n = struct.unpack('>H', d[i+1:i+3])[0]; out[hid] = d[i+3:i+n]; i += n
            elif t == 0x80: out[hid] = d[i+1:i+2]; i += 2
            else: out[hid] = d[i+1:i+5]; i += 5
        return out

    def _connect(self):
        t = uuid.UUID(REMOTE_CAMERA).bytes
        body = b'\x10\x00\x20\x00' + b'\x46' + struct.pack('>H', 19) + t
        self.s.send(b'\x80' + struct.pack('>H', 3 + len(body)) + body)
        op, d = self._recv_pkt()
        if op != 0xA0: raise RuntimeError("OBEX connect refused: 0x%02x" % op)
        h = self._headers(d[4:])
        self.cid = h.get(0xCB)

    def get(self, typ, appparams=None, extra_hdrs=b''):
        hdr = b''
        if self.cid: hdr += b'\xcb' + self.cid
        tb = typ.encode() + b'\0'
        hdr += b'\x42' + struct.pack('>H', 3 + len(tb)) + tb
        if appparams: hdr += b'\x4c' + struct.pack('>H', 3 + len(appparams)) + appparams
        hdr += extra_hdrs
        self.s.send(b'\x83' + struct.pack('>H', 3 + len(hdr)) + hdr)
        body = b''; extra = {}
        while True:
            op, d = self._recv_pkt()
            h = self._headers(d)
            body += h.get(0x48, b'') + h.get(0x49, b'')
            for k, v in h.items():
                if k not in (0x48, 0x49): extra[k] = v
            if op == 0x90:
                self.s.send(b'\x83\x00\x03')
            elif op == 0xA0: return body, extra
            else: raise RuntimeError("GET failed: 0x%02x %s" % (op, d.hex()))

    def capabilities(self): return self.get("x-bt/img-capabilities")[0]
    def monitoring_image(self, store=False):
        return self.get("x-bt/img-monitoring", bytes([0x0A, 1, 1 if store else 0]))

    def monitoring_ctl(self, cls, code, data=b'', store=False):
        """GetMonitoringImage plus Sony's vendor OBEX header 0x7F = [class, code, data...]
        (byte-sequence header, 2-byte length; from RemoteCam 1.x code). class 0x10 = key event, 0x11 = control."""
        v = bytes([cls, code]) + data
        return self.get("x-bt/img-monitoring", bytes([0x0A, 1, 1 if store else 0]),
                        b'\x7f' + struct.pack('>H', 3 + len(v)) + v)

    @staticmethod
    def handle_str(h):
        return h.decode('utf-16-be', 'ignore').rstrip('\0') if h else ''

    def get_image(self, handle, pixel="640*480"):
        """Fetch a stored image (BIP GetImage). Returns JPEG bytes."""
        hb = handle.encode('utf-16-be') + b'\0\0'
        hh = b'\x30' + struct.pack('>H', 3 + len(hb)) + hb
        desc = ('<image-descriptor version="1.0"><image encoding="JPEG" pixel="%s"/></image-descriptor>' % pixel).encode()
        dh = b'\x71' + struct.pack('>H', 3 + len(desc)) + desc  # 0x71 = Image Descriptor (BIP)
        return self.get("x-bt/img-img", None, hh + dh)[0]

    def close(self):
        try:
            self.s.send(b'\x81\x00\x03'); self.s.recv(64)
        except Exception: pass
        try: self.s.shutdown(socket.SHUT_RDWR)
        except Exception: pass
        self.s.close()

if __name__ == "__main__":
    print("connecting...", flush=True)
    c = Bip()
    try:
        print("connection id:", c.cid.hex() if c.cid else None)
        try: print("capabilities:", flush=True); print(c.capabilities().decode('utf-8', 'replace'), flush=True)
        except Exception as e: print("capabilities error:", e)
        print("requesting frame...", flush=True)
        try:
            img, extra = c.monitoring_image()
            open("frame.jpg", "wb").write(img)
            print("frame bytes:", len(img), img[:4].hex(), {hex(k): v.hex() for k, v in extra.items()})
        except Exception as e: print("monitoring error:", e)
    finally:
        c.close()
