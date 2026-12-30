"""Generate app icons.

  python tools/make_icons.py              -> neutral placeholder icon (safe for the public repo)
                                             writes assets/icon.png, assets/icon.ico, android/res/.../ic_launcher_foreground.png
  python tools/make_icons.py --personal   -> builds icons from local/icon_source.png (your own artwork; kept out of git)
                                             writes local/icon.png, local/icon.ico, local/ic_launcher_foreground.png
"""
import os, sys
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__)); ROOT = os.path.dirname(HERE)
PERSONAL = "--personal" in sys.argv

def placeholder(size):
    """Simple camcorder glyph on a transparent canvas."""
    s = size; im = Image.new("RGBA", (s, s), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    u = s / 100.0
    d.rounded_rectangle((18*u, 30*u, 78*u, 70*u), radius=7*u, fill=(90, 100, 115, 255))       # body
    d.rounded_rectangle((60*u, 22*u, 86*u, 36*u), radius=3*u, fill=(70, 80, 95, 255))         # viewfinder
    d.ellipse((6*u, 33*u, 40*u, 67*u), fill=(50, 58, 70, 255))                                 # lens barrel
    d.ellipse((12*u, 39*u, 34*u, 61*u), fill=(120, 190, 235, 255))                             # glass
    d.ellipse((17*u, 43*u, 23*u, 49*u), fill=(220, 240, 255, 255))                             # glint
    d.ellipse((66*u, 40*u, 72*u, 46*u), fill=(220, 70, 70, 255))                               # rec dot
    return im

def from_source():
    src = Image.open(os.path.join(ROOT, "local", "icon_source.png")).convert("RGB")
    px = src.load(); w, h = src.size
    xs = [x for x in range(w) for y in range(0, h, 2) if sum(px[x, y]) < 740]
    ys = [y for y in range(h) for x in range(0, w, 2) if sum(px[x, y]) < 740]
    art = src.crop((max(min(xs) - 6, 0), max(min(ys) - 6, 0), min(max(xs) + 6, w), min(max(ys) + 6, h)))
    def make(size):
        k = size / max(art.size)
        a = art.resize((max(1, round(art.width * k)), max(1, round(art.height * k))), Image.LANCZOS).convert("RGBA")
        a.putdata([(r, g, b, 0 if r > 250 and g > 250 and b > 250 else 255) for r, g, b, _ in a.getdata()])
        c = Image.new("RGBA", (size, size), (0, 0, 0, 0)); c.alpha_composite(a, ((size - a.width) // 2, (size - a.height) // 2)); return c
    return make

draw = from_source() if PERSONAL else placeholder
def on_white(size, ratio):
    bg = Image.new("RGBA", (size, size), (255, 255, 255, 255)); g = draw(round(size * ratio))
    bg.alpha_composite(g, ((size - g.width) // 2, (size - g.height) // 2)); return bg

out_png = os.path.join(ROOT, "local" if PERSONAL else "assets")
os.makedirs(out_png, exist_ok=True)
master = on_white(512, 0.86)
master.save(os.path.join(out_png, "icon.png"))
master.save(os.path.join(out_png, "icon.ico"), sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
# Android adaptive icon foreground: 432px layer, subject inside the 264px safe zone
fg = Image.new("RGBA", (432, 432), (0, 0, 0, 0)); g = draw(round(432 * 0.62)); fg.alpha_composite(g, ((432 - g.width) // 2, (432 - g.height) // 2))
dest = os.path.join(out_png, "ic_launcher_foreground.png") if PERSONAL else os.path.join(ROOT, "android", "res", "mipmap-xxxhdpi", "ic_launcher_foreground.png")
fg.save(dest)
print("wrote icons to", out_png, "and", dest)
