"""Live view, filming (frames -> MP4) and photos for Bluetooth BIP "Remote Camera" camcorders.
Output goes to a 'captures' folder next to this program:
  video_<time>/000001.jpg ... + video_<time>.mp4      photos/photo_<time>*.jpg
"""
import queue, io, json, os, subprocess, sys, threading, time, datetime, tkinter as tk
from tkinter import ttk, messagebox
from PIL import Image, ImageTk
import bip, btscan, gallery

SCALE = 4
APPDIR = os.path.dirname(sys.executable) if getattr(sys, "frozen", False) else os.path.dirname(os.path.abspath(__file__))
BASE = os.path.join(APPDIR, "captures")
CONF = os.path.join(APPDIR, "settings.json")
stamp = lambda: datetime.datetime.now().strftime("%Y%m%d_%H%M%S")

def resource(name):
    """Bundled file (PyInstaller) or, when running from source, the first match in local/ or assets/."""
    if getattr(sys, "_MEIPASS", None): return os.path.join(sys._MEIPASS, name)
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for d in ("local", "assets"):
        p = os.path.join(root, d, name)
        if os.path.exists(p): return p
    return os.path.join(root, "assets", name)

def load_conf():
    try: return json.load(open(CONF))
    except Exception: return {}
def save_conf(d):
    try: json.dump(d, open(CONF, "w"))
    except Exception: pass

def make_mp4(folder, fps, delete_frames, report):
    try:
        from ffmpeg_util import ffmpeg_exe
        out = folder + ".mp4"
        cmd = [ffmpeg_exe(), "-y", "-loglevel", "error", "-framerate", "%.3f" % fps,
               "-i", os.path.join(folder, "%06d.jpg"), "-vf", "scale=iw*%d:ih*%d:flags=lanczos" % (SCALE, SCALE),
               "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "20", out]
        r = subprocess.run(cmd, capture_output=True, text=True, creationflags=0x08000000 if os.name == "nt" else 0)
        if r.returncode != 0: raise RuntimeError(r.stderr.strip()[-200:])
        if delete_frames:
            for f in os.listdir(folder):
                if f.endswith(".jpg"): os.remove(os.path.join(folder, f))
            os.rmdir(folder)
        report("Saved video: %s" % out)
    except Exception as e:
        report("MP4 failed (frames kept in %s): %s" % (folder, e))

class App:
    def __init__(self, root):
        self.root = root; root.title("BlueLink")
        try: self.icon = tk.PhotoImage(file=resource("icon.png")); root.iconphoto(True, self.icon)
        except Exception: pass
        self.conf = load_conf(); self.devs = []
        top = tk.Frame(root); top.pack(fill="x", padx=6, pady=4)
        tk.Label(top, text="Camcorder:").pack(side="left")
        self.combo = ttk.Combobox(top, state="readonly", width=38); self.combo.pack(side="left", padx=4)
        self.unpaired = tk.BooleanVar(value=False)
        tk.Checkbutton(top, text="include unpaired", variable=self.unpaired).pack(side="left")
        tk.Button(top, text="Scan", command=self.scan).pack(side="left", padx=2)
        self.conn_btn = tk.Button(top, text="Connect", command=self.toggle_conn); self.conn_btn.pack(side="left", padx=2)
        self.lbl = tk.Label(root, text="Choose your camcorder and press Connect.\n(Camcorder must be in remote camera mode.)", width=48, height=10); self.lbl.pack()
        self.status = tk.Label(root, text="", wraplength=640); self.status.pack()
        bar = tk.Frame(root); bar.pack(pady=4)
        self.rec_btn = tk.Button(bar, text="● Start filming", command=self.toggle_rec, state="disabled"); self.rec_btn.pack(side="left", padx=4)
        self.shot_btn = tk.Button(bar, text="Take photo", command=lambda: setattr(self, "want_shot", True), state="disabled"); self.shot_btn.pack(side="left", padx=4)
        tk.Button(bar, text="Gallery", command=lambda: gallery.open_gallery(self.root, BASE)).pack(side="left", padx=4)
        self.del_frames = tk.BooleanVar(value=False)
        tk.Checkbutton(bar, text="delete frames after MP4", variable=self.del_frames).pack(side="left", padx=8)
        self.ctlq = queue.Queue()
        pt = tk.LabelFrame(root, text="Camcorder controls (zoom, pan/tilt, tape)"); pt.pack(pady=4)
        def hold(btn, go, stop):
            btn.bind("<ButtonPress-1>", lambda e: self.send_key(go)); btn.bind("<ButtonRelease-1>", lambda e: self.send_key(stop))
            return btn
        # fixed key codes (the camcorder ignores the speed part), see docs/PROTOCOL.md
        self.arrows = tk.Frame(pt); self.arrows.pack(side="left", padx=8, pady=4)
        hold(tk.Button(self.arrows, text="\u25B2", width=3), 0xA4, 0xA8).grid(row=0, column=1)
        hold(tk.Button(self.arrows, text="\u25C4", width=3), 0x94, 0x98).grid(row=1, column=0)
        tk.Button(self.arrows, text="\u25CF", width=3, command=lambda: self.send_key(0xB0)).grid(row=1, column=1)
        hold(tk.Button(self.arrows, text="\u25BA", width=3), 0x9C, 0x98).grid(row=1, column=2)
        hold(tk.Button(self.arrows, text="\u25BC", width=3), 0xAC, 0xA8).grid(row=2, column=1)
        self.stickbox = tk.Frame(pt)
        self.stick = tk.Canvas(self.stickbox, width=110, height=110, highlightthickness=0); self.sd = (0, 0)
        self.stick.pack()
        tk.Button(self.stickbox, text="Reset P/T", command=lambda: self.send_key(0xB0)).pack(pady=(2, 0))
        self.stick.create_oval(5, 5, 105, 105, outline="#888", width=2); self.knob = self.stick.create_oval(42, 42, 68, 68, fill="#3d8bff", outline="")
        for ev in ("<ButtonPress-1>", "<B1-Motion>"): self.stick.bind(ev, self.stick_move)
        self.stick.bind("<ButtonRelease-1>", self.stick_release)
        zf = self.zf = tk.Frame(pt); zf.pack(side="left", padx=8)
        hold(tk.Button(zf, text="Zoom T +", width=9), 0x84, 0x88).pack(pady=2)
        hold(tk.Button(zf, text="Zoom W \u2212", width=9), 0x8C, 0x88).pack(pady=2)
        of = tk.Frame(pt); of.pack(side="left", padx=8)
        self.joy_var = tk.BooleanVar(value=self.conf.get("joystick", False))
        tk.Checkbutton(of, text="Joystick", variable=self.joy_var, command=self.apply_joy).pack(anchor="w")
        self.confirm_var = tk.BooleanVar(value=self.conf.get("confirm_tape", True))
        tk.Checkbutton(of, text="Ask before tape REC", variable=self.confirm_var, command=self.save_opts).pack(anchor="w")
        self.tape_btn = tk.Button(of, text="Tape REC/STOP", command=self.tape, state="disabled"); self.tape_btn.pack(pady=2)
        self.apply_joy()
        self.want_shot = False; self.running = False; self.thread = None; self.hold = 0
        self.recording = False; self.rec_dir = None; self.rec_n = 0; self.rec_t0 = 0
        root.protocol("WM_DELETE_WINDOW", self.quit)
        self.scan()

    # ---- camcorder control (Sony vendor header 0x7F, see docs/PROTOCOL.md) ----
    def send_key(self, code):
        if self.running: self.ctlq.put((0x10, code))
    def tape(self):
        if not self.confirm_var.get() or messagebox.askyesno("Tape", "Toggle tape recording on the camcorder (start or stop)?"): self.send_key(0x10)
    def save_opts(self):
        self.conf["joystick"] = self.joy_var.get(); self.conf["confirm_tape"] = self.confirm_var.get(); save_conf(self.conf)
    def apply_joy(self):
        on = self.joy_var.get()
        if on: self.arrows.pack_forget(); self.stickbox.pack(side="left", padx=8, pady=4, before=self.zf)
        else: self.stickbox.pack_forget(); self.arrows.pack(side="left", padx=8, pady=4, before=self.zf)
        self.save_opts()
    def stick_move(self, e):
        x, y = e.x - 55, e.y - 55; d = (x * x + y * y) ** 0.5; lim = 38
        if d > lim: x, y = x * lim / d, y * lim / d
        self.stick.coords(self.knob, 55 + x - 13, 55 + y - 13, 55 + x + 13, 55 + y + 13)
        dead = 17; dx = -1 if x < -dead else 1 if x > dead else 0; dy = -1 if y < -dead else 1 if y > dead else 0
        if (dx, dy) != self.sd:  # on any change send both axes, so a diagonal always sends pan + tilt together
            self.send_key(0x98 if dx == 0 else (0x94 if dx < 0 else 0x9C))
            self.send_key(0xA8 if dy == 0 else (0xA4 if dy < 0 else 0xAC))
        self.sd = (dx, dy)
    def stick_release(self, e):
        self.stick.coords(self.knob, 42, 42, 68, 68)
        if self.sd[0]: self.send_key(0x98)
        if self.sd[1]: self.send_key(0xA8)
        self.sd = (0, 0)

    # ---- device list ----
    def note(self, m): self.status.config(text=m)
    def scan(self):
        self.note("Scanning for Bluetooth devices..."); inc = self.unpaired.get()
        def work():
            try: devs = btscan.list_devices(inc)
            except Exception as e: self.root.after(0, lambda: self.note("Scan failed: %s" % e)); return
            self.root.after(0, lambda: self.fill(devs))
        threading.Thread(target=work, daemon=True).start()
    def fill(self, devs):
        self.devs = devs
        self.combo["values"] = ["%s  [%s]%s" % (d["name"], d["addr"], "" if d["paired"] else "  (not paired)") for d in devs]
        last = self.conf.get("addr"); idx = next((i for i, d in enumerate(devs) if d["addr"] == last), 0)
        if devs: self.combo.current(idx)
        self.note("%d device(s) found." % len(devs) if devs else "No Bluetooth devices found. Pair the camcorder in Windows Bluetooth settings (passkey usually 0000).")

    # ---- connection ----
    def toggle_conn(self):
        if self.running: self.disconnect()
        else: self.connect()
    def connect(self):
        i = self.combo.current()
        if i < 0: self.note("Select a device first."); return
        dev = self.devs[i]; self.dev = dev
        if not dev["paired"]: self.note("Pair this device in Windows Bluetooth settings first."); return
        self.conf["addr"] = dev["addr"]; save_conf(self.conf)
        self.running = True; self.conn_btn.config(text="Disconnect"); self.combo.config(state="disabled")
        self.note("Connecting to %s ..." % dev["name"])
        self.thread = threading.Thread(target=self.loop, daemon=True); self.thread.start()
    def disconnect(self):
        self.running = False; self.conn_btn.config(state="disabled"); self.note("Disconnecting...")
    def ended(self):
        self.stop_rec(); self.running = False
        self.conn_btn.config(text="Connect", state="normal"); self.combo.config(state="readonly")
        self.rec_btn.config(state="disabled"); self.shot_btn.config(state="disabled"); self.tape_btn.config(state="disabled")
    def quit(self):
        self.running = False
        if self.thread: self.thread.join(timeout=3)
        self.stop_rec(); self.root.destroy()

    # ---- filming ----
    def toggle_rec(self):
        if self.recording: self.stop_rec()
        else:
            self.rec_dir = os.path.join(BASE, "video_" + stamp()); os.makedirs(self.rec_dir, exist_ok=True)
            self.rec_n = 0; self.rec_t0 = time.time(); self.recording = True; self.rec_btn.config(text="■ Stop filming")
    def stop_rec(self):
        if not self.recording: return
        self.recording = False; self.rec_btn.config(text="● Start filming")
        n, d, dur = self.rec_n, self.rec_dir, max(time.time() - self.rec_t0, 0.1)
        if n < 2:
            self.note("Filming stopped (too few frames for a video).")
            try:
                for f in os.listdir(d): os.remove(os.path.join(d, f))
                os.rmdir(d)
            except Exception: pass
            return
        self.note("Stitching %d frames into MP4..." % n)
        def rep(m):
            def f(): self.hold = time.time() + 10; self.note(m)
            self.root.after(0, f)
        threading.Thread(target=make_mp4, args=(d, n / dur, self.del_frames.get(), rep), daemon=False).start()

    # ---- display / photos ----
    def show(self, data, msg):
        im = Image.open(io.BytesIO(data)); im = im.resize((im.width * SCALE, im.height * SCALE))
        self.ph = ImageTk.PhotoImage(im); self.lbl.config(image=self.ph, text="", width=im.width, height=im.height)
        if msg and time.time() > self.hold: self.note(msg)
    def photo(self, c, frame):
        os.makedirs(os.path.join(BASE, "photos"), exist_ok=True)
        base = os.path.join(BASE, "photos", "photo_" + stamp())
        open(base + "_preview.jpg", "wb").write(frame)
        msg = "Photo saved: %s_preview.jpg (preview size)" % base
        try:  # also store on the camcorder's Memory Stick and pull it back full-size
            img, extra = c.monitoring_image(store=True)
            h = c.handle_str(extra.get(0x30))
            if h:
                try: open(base + "_full.jpg", "wb").write(c.get_image(h)); msg = "Photo saved: %s_full.jpg" % base
                except Exception as e: msg += " | camcorder stored it (handle %s), download failed: %s" % (h, e)
            else: msg += " | camcorder stored it"
        except Exception as e: msg += " | camcorder store failed: %s" % e
        return msg
    def loop(self):
        c = None; dev = None
        try:
            dev = self.dev
            ch = btscan.find_imaging_channel(dev["id"])
            if ch is None: raise RuntimeError("no BIP imaging service found - is the camcorder in remote camera mode?")
            c = bip.Bip(dev["addr"], ch); n = 0; t0 = time.time()
            self.root.after(0, lambda: (self.rec_btn.config(state="normal"), self.shot_btn.config(state="normal"), self.tape_btn.config(state="normal")))
            try:  # Sony control handshake; harmless if a camcorder ignores it
                c.monitoring_ctl(0x11, 0x01); c.monitoring_ctl(0x11, 0x02, bytes([0x10, 0x80, 0x90, 0xA0]))
            except Exception: pass
            while self.running:
                try: cls, code = self.ctlq.get_nowait(); data, _ = c.monitoring_ctl(cls, code)
                except queue.Empty: data, _ = c.monitoring_image()
                n += 1
                fps = n / (time.time() - t0)
                msg = "%.1f fps" % fps
                if self.recording:
                    self.rec_n += 1
                    open(os.path.join(self.rec_dir, "%06d.jpg" % self.rec_n), "wb").write(data)
                    msg = "REC %d frames | %.1f fps" % (self.rec_n, fps)
                if self.want_shot:
                    self.want_shot = False; msg = self.photo(c, data); self.hold = time.time() + 10
                self.root.after(0, self.show, data, msg)
        except Exception as e:
            self.root.after(0, lambda e=e: self.note("Error: %s" % e))
        finally:
            if c: c.close()
            self.root.after(0, self.ended)

if __name__ == "__main__":
    r = tk.Tk(); App(r); r.mainloop()
