"""Locate an ffmpeg executable: bundled (imageio-ffmpeg) if present, otherwise one on PATH."""
import shutil

def ffmpeg_exe():
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        pass
    p = shutil.which("ffmpeg")
    if p: return p
    raise RuntimeError("ffmpeg not found - install ffmpeg and add it to PATH (frames were kept)")
