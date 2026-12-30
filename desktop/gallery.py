"""Gallery window: browse photos and videos saved in the 'captures' folder."""
import os, subprocess, sys, tkinter as tk
from tkinter import messagebox
from PIL import Image, ImageDraw, ImageTk

THUMB = (200, 150)
NOWIN = 0x08000000 if os.name == "nt" else 0

def _items(base):
    out = []
    pdir = os.path.join(base, "photos")
    if os.path.isdir(pdir):
        for f in os.listdir(pdir):
            if f.lower().endswith((".jpg", ".jpeg")): out.append((os.path.join(pdir, f), False))
    if os.path.isdir(base):
        for f in os.listdir(base):
            if f.lower().endswith(".mp4"): out.append((os.path.join(base, f), True))
    out.sort(key=lambda it: os.path.getmtime(it[0]), reverse=True)
    return out

def _video_thumb(base, path):
    cache = os.path.join(base, ".thumbs"); os.makedirs(cache, exist_ok=True)
    t = os.path.join(cache, os.path.basename(path) + ".jpg")
    if not os.path.exists(t):
        from ffmpeg_util import ffmpeg_exe
        subprocess.run([ffmpeg_exe(), "-y", "-loglevel", "error", "-ss", "0.3", "-i", path,
                        "-frames:v", "1", "-vf", "scale=%d:-1" % THUMB[0], t], creationflags=NOWIN, capture_output=True)
    return t

def _thumb_image(base, path, video):
    src = _video_thumb(base, path) if video else path
    im = Image.open(src).convert("RGB"); im.thumbnail(THUMB, Image.LANCZOS)
    if video:  # play triangle overlay
        d = ImageDraw.Draw(im, "RGBA"); w, h = im.size
        d.ellipse((w//2-22, h//2-22, w//2+22, h//2+22), fill=(0, 0, 0, 150))
        d.polygon([(w//2-8, h//2-12), (w//2-8, h//2+12), (w//2+14, h//2)], fill=(255, 255, 255, 230))
    return im

def open_path(p):
    if os.name == "nt": os.startfile(p)
    else: subprocess.Popen(["xdg-open", p])

def reveal(p):
    if os.name == "nt": subprocess.Popen(["explorer", "/select,", os.path.normpath(p)])
    else: open_path(os.path.dirname(p))

class Gallery:
    def __init__(self, parent, base):
        self.base = base
        self.win = tk.Toplevel(parent); self.win.title("Gallery"); self.win.geometry("900x640")
        bar = tk.Frame(self.win); bar.pack(fill="x", padx=6, pady=4)
        tk.Button(bar, text="Refresh", command=self.load).pack(side="left")
        tk.Button(bar, text="Open folder", command=lambda: (os.makedirs(base, exist_ok=True), open_path(base))).pack(side="left", padx=4)
        self.filter = tk.StringVar(value="all")
        for t, v in (("All", "all"), ("Photos", "photo"), ("Videos", "video")):
            tk.Radiobutton(bar, text=t, value=v, variable=self.filter, indicatoron=False, padx=8, command=self.load).pack(side="left", padx=1)
        self.info = tk.Label(bar, text=""); self.info.pack(side="right")
        frame = tk.Frame(self.win); frame.pack(fill="both", expand=True)
        sb = tk.Scrollbar(frame); sb.pack(side="right", fill="y")
        self.text = tk.Text(frame, state="disabled", cursor="arrow", yscrollcommand=sb.set, wrap="char", bd=0, padx=6, pady=6, spacing1=6)
        self.text.pack(side="left", fill="both", expand=True); sb.config(command=self.text.yview)
        self.refs = []; self.gen = 0
        self.load()

    def load(self):
        self.gen += 1; gen = self.gen
        self.text.config(state="normal"); self.text.delete("1.0", "end"); self.text.config(state="disabled"); self.refs = []
        want = self.filter.get()
        items = [it for it in _items(self.base) if want == "all" or (want == "video") == it[1]]
        self.info.config(text="%d item(s)" % len(items))
        if not items:
            self.text.config(state="normal"); self.text.insert("end", "Nothing here yet - take a photo or film something."); self.text.config(state="disabled"); return
        self._add(items, 0, gen)

    def _add(self, items, i, gen):
        if gen != self.gen or i >= len(items): return
        path, video = items[i]
        try:
            ph = ImageTk.PhotoImage(_thumb_image(self.base, path, video)); self.refs.append(ph)
            cell = tk.Frame(self.text, padx=3, pady=3)
            lbl = tk.Label(cell, image=ph, cursor="hand2"); lbl.pack()
            cap = tk.Label(cell, text=os.path.basename(path), font=("Segoe UI", 7), fg="#666", width=30); cap.pack()
            for w in (lbl, cap):
                w.bind("<Button-1>", lambda e, p=path, v=video: self.open_item(p, v))
                w.bind("<Button-3>", lambda e, p=path, v=video: self.menu(e, p, v))
            self.text.config(state="normal"); self.text.window_create("end", window=cell); self.text.config(state="disabled")
        except Exception:
            pass
        self.win.after(1, self._add, items, i + 1, gen)

    def menu(self, e, path, video):
        m = tk.Menu(self.win, tearoff=0)
        m.add_command(label="Open", command=lambda: self.open_item(path, video))
        m.add_command(label="Show in folder", command=lambda: reveal(path))
        m.add_separator(); m.add_command(label="Delete", command=lambda: self.delete(path))
        m.tk_popup(e.x_root, e.y_root)

    def delete(self, path, then=None):
        if messagebox.askyesno("Delete", "Delete %s?\nThis cannot be undone." % os.path.basename(path), parent=self.win):
            try: os.remove(path)
            except OSError as ex: messagebox.showerror("Delete", str(ex), parent=self.win); return
            if then: then()
            self.load()

    def open_item(self, path, video):
        if video: open_path(path); return
        v = tk.Toplevel(self.win); v.title(os.path.basename(path))
        im = Image.open(path).convert("RGB")
        k = min(900 / im.width, 640 / im.height); k = max(k, 1) if im.width < 400 else k
        big = ImageTk.PhotoImage(im.resize((int(im.width * k), int(im.height * k)), Image.LANCZOS)); v.big = big
        tk.Label(v, image=big).pack()
        b = tk.Frame(v); b.pack(pady=4)
        tk.Button(b, text="Open in default app", command=lambda: open_path(path)).pack(side="left", padx=4)
        tk.Button(b, text="Show in folder", command=lambda: reveal(path)).pack(side="left", padx=4)
        tk.Button(b, text="Delete", command=lambda: self.delete(path, v.destroy)).pack(side="left", padx=4)

def open_gallery(parent, base):
    return Gallery(parent, base)
