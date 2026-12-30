"""BlueLink key lab: live view plus a button for every Sony key code, to find out what each one does.

Run:  python keylab.py
- Connect, then click a code button. Each click sends ONE key event (class 0x10) on the next frame request.
- Zoom and pan/tilt keep moving until you send the matching stop code (0x88 / 0x98 / 0xA8). Space = stop all.
- 0x10 and 0xB0 are in a separate red section: they may take a photo or start/stop tape recording.
- Type what a code did in the note box and press Enter; notes are saved to local/keylab_notes.json.
"""
import io, json, os, queue, threading, time
import tkinter as tk
from tkinter import messagebox
from PIL import Image, ImageTk
from bip import Bip

NOTES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "local", "keylab_notes.json")
SETUP = [(0x11, 0x01, b""), (0x11, 0x02, bytes([0x10, 0x80, 0x90, 0xA0]))]
FAMILIES = [  # (title, base, stop code)
    ("0x80 family (zoom: 81-87 = T, 89-8F = W; 88 = stop)", 0x80, 0x88),
    ("0x90 family (pan/tilt?; 98 = stop)", 0x90, 0x98),
    ("0xA0 family (pan/tilt?; A8 = stop)", 0xA0, 0xA8),
]
RISKY = [0x10, 0xB0]


class App:
    def __init__(self, root):
        self.root = root
        root.title("BlueLink key lab")
        self.q = queue.Queue()
        self.stop_flag = threading.Event()
        self.thread = None
        self.notes = {}
        try:
            self.notes = json.load(open(NOTES))
        except Exception:
            pass
        top = tk.Frame(root); top.pack(fill="x", padx=6, pady=4)
        self.btn_conn = tk.Button(top, text="Connect", width=12, command=self.toggle)
        self.btn_conn.pack(side="left")
        self.status = tk.Label(top, text="not connected", anchor="w"); self.status.pack(side="left", padx=8)
        tk.Button(top, text="STOP ALL (space)", bg="#ffd7a8",
                  command=self.stop_all).pack(side="right")
        root.bind("<space>", lambda e: self.stop_all())

        main = tk.Frame(root); main.pack(fill="both", expand=True, padx=6)
        self.view = tk.Label(main, bg="black", width=480, height=360)
        self.view.pack(side="left", anchor="n")
        side = tk.Frame(main); side.pack(side="left", fill="both", expand=True, padx=8)
        for title, base, stop in FAMILIES:
            box = tk.LabelFrame(side, text=title); box.pack(fill="x", pady=3)
            row = tk.Frame(box); row.pack(anchor="w", padx=3, pady=2)
            for i in range(1, 16):
                code = base + i
                is_stop = code == stop
                tk.Button(row, text="%02X" % code, width=3, bg="#cde7ff" if is_stop else None,
                          command=lambda c=code: self.send(c)).pack(side="left", padx=1)
        risky = tk.LabelFrame(side, text="MAY ACT ON TAPE / SHUTTER (asks first)", fg="#b00000")
        risky.pack(fill="x", pady=3)
        for code in RISKY:
            tk.Button(risky, text="%02X" % code, width=4, fg="#b00000",
                      command=lambda c=code: self.send_risky(c)).pack(side="left", padx=3, pady=2)
        ctl = tk.LabelFrame(side, text="control (class 0x11)"); ctl.pack(fill="x", pady=3)
        tk.Button(ctl, text="11 01", command=lambda: self.send_raw(0x11, 0x01, b"")).pack(side="left", padx=3, pady=2)
        tk.Button(ctl, text="11 02", command=lambda: self.send_raw(0x11, 0x02, bytes([0x10, 0x80, 0x90, 0xA0]))).pack(side="left", padx=3)

        nb = tk.Frame(root); nb.pack(fill="x", padx=6, pady=2)
        tk.Label(nb, text="Note for last code:").pack(side="left")
        self.note = tk.Entry(nb); self.note.pack(side="left", fill="x", expand=True, padx=4)
        self.note.bind("<Return>", self.save_note)
        self.last = None
        self.log = tk.Text(root, height=8, state="disabled"); self.log.pack(fill="x", padx=6, pady=4)
        root.protocol("WM_DELETE_WINDOW", self.close)
        self.photo = None
        self.poll()

    # --- UI helpers
    def say(self, s):
        self.log.config(state="normal"); self.log.insert("end", time.strftime("%H:%M:%S ") + s + "\n")
        self.log.see("end"); self.log.config(state="disabled")

    def save_note(self, _e=None):
        if self.last is None: return
        self.notes["%02X" % self.last] = self.note.get()
        os.makedirs(os.path.dirname(NOTES), exist_ok=True)
        json.dump(self.notes, open(NOTES, "w"), indent=1, sort_keys=True)
        self.say("note saved for %02X" % self.last)

    # --- commands
    def send(self, code):
        self.send_raw(0x10, code, b"")
        self.last = code; self.note.delete(0, "end"); self.note.insert(0, self.notes.get("%02X" % code, ""))

    def send_risky(self, code):
        if messagebox.askyesno("May act on tape or shutter",
                               "Code %02X may take a photo or start/stop tape recording. Send it?" % code):
            self.send(code)

    def send_raw(self, cls, code, data):
        if not self.thread: self.say("connect first"); return
        self.q.put((cls, code, data))

    def stop_all(self):
        for c in (0x88, 0x98, 0xA8): self.q.put((0x10, c, b""))

    # --- connection thread
    def toggle(self):
        if self.thread: self.disconnect()
        else:
            self.stop_flag.clear(); self.frames = queue.Queue(maxsize=2); self.logq = queue.Queue()
            self.thread = threading.Thread(target=self.run, daemon=True); self.thread.start()
            self.btn_conn.config(text="Disconnect"); self.status.config(text="connecting...")

    def disconnect(self):
        self.stop_flag.set()
        if self.thread: self.thread.join(timeout=6)
        self.thread = None; self.btn_conn.config(text="Connect"); self.status.config(text="not connected")

    def run(self):
        c = None
        try:
            c = Bip(); c.s.settimeout(6)
            for cls, code, data in SETUP: c.monitoring_ctl(cls, code, data)
            self.logq.put("connected, setup sent")
            while not self.stop_flag.is_set():
                try:
                    cls, code, data = self.q.get_nowait()
                    jpg, ex = c.monitoring_ctl(cls, code, data)
                    self.logq.put("sent %02X %02X -> reply %s" % (cls, code, ex.get(0x7F, b"").hex() or "none"))
                except queue.Empty:
                    jpg, _ = c.monitoring_image()
                try:
                    self.frames.put_nowait(jpg)
                except queue.Full:
                    pass
        except Exception as e:
            self.logq.put("ERROR: %s" % e)
        finally:
            if c: c.close()
            self.logq.put("__closed__")

    def poll(self):
        if self.thread:
            try:
                while True:
                    m = self.logq.get_nowait()
                    if m == "__closed__":
                        self.thread = None; self.btn_conn.config(text="Connect"); self.status.config(text="not connected")
                    else:
                        self.say(m)
                        if m.startswith("connected"): self.status.config(text="connected")
            except queue.Empty:
                pass
            try:
                jpg = self.frames.get_nowait()
                im = Image.open(io.BytesIO(jpg)).convert("RGB").resize((480, 360))
                self.photo = ImageTk.PhotoImage(im); self.view.config(image=self.photo, width=480, height=360)
            except (queue.Empty, Exception):
                pass
        self.root.after(40, self.poll)

    def close(self):
        if self.thread: self.disconnect()
        self.root.destroy()


if __name__ == "__main__":
    root = tk.Tk(); App(root); root.mainloop()
