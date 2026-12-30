package com.dcr.remotecam;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Encodes live-view frames straight into an H.264 MP4 in Movies/BlueLink (timestamps = real arrival time). */
public class Mp4Recorder {
    private final ContentResolver resolver;
    private final Uri uri;
    private final ParcelFileDescriptor pfd;
    private final MediaCodec enc;
    private final Surface surface;
    private final MediaMuxer muxer;
    private final Thread drain;
    private final Rect dst;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private volatile boolean muxerStarted;
    private int frames;
    public final String name;

    public Mp4Recorder(Context ctx, int w, int h) throws IOException {
        resolver = ctx.getContentResolver();
        name = "BlueLink_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        cv.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/BlueLink");
        cv.put(MediaStore.Video.Media.IS_PENDING, 1);
        uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new IOException("Cannot create video file");
        pfd = resolver.openFileDescriptor(uri, "rw");
        if (pfd == null) throw new IOException("Cannot open video file");
        dst = new Rect(0, 0, w, h);

        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 10);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        surface = enc.createInputSurface();
        enc.start();
        muxer = new MediaMuxer(pfd.getFileDescriptor(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        drain = new Thread(this::drainLoop, "mp4-drain");
        drain.start();
    }

    public int frameCount() { return frames; }

    public void draw(Bitmap bmp) {
        Canvas c = surface.lockCanvas(null);
        try { c.drawBitmap(bmp, null, dst, paint); }
        finally { surface.unlockCanvasAndPost(c); }
        frames++;
    }

    private void drainLoop() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int track = -1; long first = -1;
        try {
            while (true) {
                int i = enc.dequeueOutputBuffer(info, 10_000);
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(enc.getOutputFormat()); muxer.start(); muxerStarted = true;
                } else if (i >= 0) {
                    ByteBuffer buf = enc.getOutputBuffer(i);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                    if (info.size > 0 && muxerStarted && buf != null) {
                        if (first < 0) first = info.presentationTimeUs;
                        info.presentationTimeUs -= first;
                        buf.position(info.offset); buf.limit(info.offset + info.size);
                        muxer.writeSampleData(track, buf, info);
                    }
                    enc.releaseOutputBuffer(i, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                }
            }
        } catch (Exception ignored) {}
    }

    /** Finishes the file and makes it visible in the gallery. Returns true if a video was saved. */
    public boolean finish() {
        boolean ok = false;
        try { enc.signalEndOfInputStream(); } catch (Exception ignored) {}
        try { drain.join(5000); } catch (InterruptedException ignored) {}
        try { enc.stop(); } catch (Exception ignored) {}
        try { enc.release(); } catch (Exception ignored) {}
        try { surface.release(); } catch (Exception ignored) {}
        try { if (muxerStarted) { muxer.stop(); ok = frames > 1; } } catch (Exception ignored) {}
        try { muxer.release(); } catch (Exception ignored) {}
        try { pfd.close(); } catch (IOException ignored) {}
        if (ok) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Video.Media.IS_PENDING, 0);
            resolver.update(uri, cv, null, null);
        } else {
            resolver.delete(uri, null, null);
        }
        return ok;
    }
}
