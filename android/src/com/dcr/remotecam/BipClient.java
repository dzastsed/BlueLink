package com.dcr.remotecam;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Timer;
import java.util.TimerTask;
import java.util.UUID;

/** Minimal Bluetooth BIP "Remote Camera" client (OBEX over RFCOMM). Same protocol as the desktop app. */
public class BipClient implements Closeable {
    static final UUID IMAGING_RESPONDER = UUID.fromString("0000111B-0000-1000-8000-00805F9B34FB");
    static final UUID REMOTE_CAMERA = UUID.fromString("947E7420-4608-11D5-841A-0002A5325B4E");
    static final long REQUEST_TIMEOUT_MS = 15000;

    public static class Result {
        public byte[] body = new byte[0];
        public Map<Integer, byte[]> headers = new HashMap<>();
    }

    private BluetoothSocket sock;
    private DataInputStream in;
    private OutputStream out;
    private byte[] connectionId;
    private final Timer watchdog = new Timer("bip-watchdog", true);

    private BipClient() {}

    @SuppressLint("MissingPermission")
    public static BipClient open(BluetoothDevice dev) throws IOException {
        BipClient c = new BipClient();
        c.connectSocket(dev);
        try {
            c.obexConnect();
        } catch (IOException e) {
            c.close();
            throw e;
        }
        return c;
    }

    @SuppressLint("MissingPermission")
    private void connectSocket(BluetoothDevice dev) throws IOException {
        IOException last = null;
        // 1) SDP lookup of the imaging service (preferred: works for any camcorder)
        try {
            sock = dev.createRfcommSocketToServiceRecord(IMAGING_RESPONDER);
            sock.connect();
        } catch (IOException e1) {
            last = e1; closeQuietly();
            // 2) same, insecure link
            try {
                sock = dev.createInsecureRfcommSocketToServiceRecord(IMAGING_RESPONDER);
                sock.connect();
            } catch (IOException e2) {
                last = e2; closeQuietly();
                // 3) last resort: RFCOMM channel 1 (what the DCR-PC300 uses)
                try {
                    Method m = dev.getClass().getMethod("createRfcommSocket", int.class);
                    sock = (BluetoothSocket) m.invoke(dev, 1);
                    sock.connect();
                } catch (Exception e3) {
                    closeQuietly();
                    throw new IOException("Could not connect (is the camcorder in remote camera mode?): " + last.getMessage());
                }
            }
        }
        in = new DataInputStream(sock.getInputStream());
        out = sock.getOutputStream();
    }

    private static byte[] uuidBytes(UUID u) {
        byte[] b = new byte[16];
        long hi = u.getMostSignificantBits(), lo = u.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) { b[i] = (byte) (hi >>> (56 - 8 * i)); b[8 + i] = (byte) (lo >>> (56 - 8 * i)); }
        return b;
    }

    private static void putShort(ByteArrayOutputStream o, int v) { o.write(v >> 8); o.write(v); }

    private static byte[] packet(int opcode, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(opcode); putShort(o, 3 + body.length); o.write(body, 0, body.length);
        return o.toByteArray();
    }

    private static byte[] header(int id, byte[] data) {   // length-prefixed header (unicode / byte sequence)
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(id); putShort(o, 3 + data.length); o.write(data, 0, data.length);
        return o.toByteArray();
    }

    private static class Pkt { int op; byte[] data; }

    private Pkt readPacket() throws IOException {
        byte[] h = new byte[3];
        in.readFully(h);
        int len = ((h[1] & 0xFF) << 8) | (h[2] & 0xFF);
        Pkt p = new Pkt();
        p.op = h[0] & 0xFF;
        p.data = new byte[Math.max(0, len - 3)];
        in.readFully(p.data);
        return p;
    }

    private static Map<Integer, byte[]> parseHeaders(byte[] d, int start) {
        Map<Integer, byte[]> out = new HashMap<>();
        int i = start;
        while (i < d.length) {
            int id = d[i] & 0xFF, t = id & 0xC0;
            if (t == 0x00 || t == 0x40) {
                if (i + 3 > d.length) break;
                int n = ((d[i + 1] & 0xFF) << 8) | (d[i + 2] & 0xFF);
                if (n < 3 || i + n > d.length) break;
                byte[] v = new byte[n - 3]; System.arraycopy(d, i + 3, v, 0, n - 3);
                // keep body fragments together: append if the header repeats
                byte[] prev = out.get(id);
                out.put(id, prev == null ? v : concat(prev, v));
                i += n;
            } else if (t == 0x80) { out.put(id, new byte[]{d[i + 1]}); i += 2; }
            else { byte[] v = new byte[4]; System.arraycopy(d, i + 1, v, 0, 4); out.put(id, v); i += 5; }
        }
        return out;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length); System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private void obexConnect() throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(0x10); body.write(0x00); body.write(0x20); body.write(0x00);       // OBEX 1.0, flags 0, max packet 0x2000
        byte[] t = header(0x46, uuidBytes(REMOTE_CAMERA));                               // Target = Remote Camera
        body.write(t, 0, t.length);
        guarded(() -> {
            out.write(packet(0x80, body.toByteArray())); out.flush();
            Pkt p = readPacket();
            if (p.op != 0xA0) throw new IOException("Camcorder refused the Remote Camera connection (0x" + Integer.toHexString(p.op) + ")");
            Map<Integer, byte[]> h = parseHeaders(p.data, 4);
            connectionId = h.get(0xCB);
        });
    }

    private interface IoAction { void run() throws IOException; }

    /** Runs a blocking I/O step; closes the socket if the camcorder stops answering. */
    private void guarded(IoAction a) throws IOException {
        TimerTask kill = new TimerTask() { @Override public void run() { closeQuietly(); } };
        watchdog.schedule(kill, REQUEST_TIMEOUT_MS);
        try { a.run(); }
        catch (IOException e) { throw e; }
        finally { kill.cancel(); }
    }

    public Result get(String type, byte[] appParams, byte[] extraHeaders) throws IOException {
        ByteArrayOutputStream hdr = new ByteArrayOutputStream();
        if (connectionId != null) { hdr.write(0xCB); hdr.write(connectionId, 0, 4); }
        byte[] tb = (type + "\0").getBytes(StandardCharsets.US_ASCII);
        byte[] th = header(0x42, tb); hdr.write(th, 0, th.length);
        if (appParams != null) { byte[] ah = header(0x4C, appParams); hdr.write(ah, 0, ah.length); }
        if (extraHeaders != null) hdr.write(extraHeaders, 0, extraHeaders.length);
        final Result res = new Result();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        guarded(() -> {
            out.write(packet(0x83, hdr.toByteArray())); out.flush();
            while (true) {
                Pkt p = readPacket();
                Map<Integer, byte[]> h = parseHeaders(p.data, 0);
                for (Map.Entry<Integer, byte[]> e : h.entrySet()) {
                    int id = e.getKey();
                    if (id == 0x48 || id == 0x49) body.write(e.getValue(), 0, e.getValue().length);
                    else res.headers.put(id, e.getValue());
                }
                if (p.op == 0x90) { out.write(new byte[]{(byte) 0x83, 0x00, 0x03}); out.flush(); }
                else if (p.op == 0xA0) break;
                else throw new IOException("Camcorder rejected the request (0x" + Integer.toHexString(p.op) + ")");
            }
        });
        res.body = body.toByteArray();
        return res;
    }

    /** Live-view frame (JPEG). With store=true the camcorder also stores a still on its Memory Stick. */
    public Result monitoringImage(boolean store) throws IOException {
        return get("x-bt/img-monitoring", new byte[]{0x0A, 1, (byte) (store ? 1 : 0)}, null);
    }

    /** GetMonitoringImage plus Sony's vendor OBEX header 0x7F = [class, code, data...] (see docs/PROTOCOL.md).
     *  class 0x10 = key event (zoom/pan/tilt/tape), 0x11 = control handshake. */
    public Result monitoringCtl(int cls, int code, byte[] data) throws IOException {
        int dl = data == null ? 0 : data.length;
        byte[] h = new byte[3 + 2 + dl];
        h[0] = 0x7F; h[1] = (byte) ((h.length >> 8) & 0xFF); h[2] = (byte) (h.length & 0xFF);
        h[3] = (byte) cls; h[4] = (byte) code;
        if (dl > 0) System.arraycopy(data, 0, h, 5, dl);
        return get("x-bt/img-monitoring", new byte[]{0x0A, 1, 0}, h);
    }

    public static String handleString(byte[] h) {
        if (h == null) return "";
        String s = new String(h, StandardCharsets.UTF_16BE);
        int z = s.indexOf('\0');
        return z >= 0 ? s.substring(0, z) : s;
    }

    /** Download a stored image by handle (full size). */
    public byte[] getImage(String handle, String pixel) throws IOException {
        byte[] hb = (handle + "\0").getBytes(StandardCharsets.UTF_16BE);
        String desc = "<image-descriptor version=\"1.0\"><image encoding=\"JPEG\" pixel=\"" + pixel + "\"/></image-descriptor>";
        ByteArrayOutputStream extra = new ByteArrayOutputStream();
        byte[] a = header(0x30, hb), b = header(0x71, desc.getBytes(StandardCharsets.US_ASCII));
        extra.write(a, 0, a.length); extra.write(b, 0, b.length);
        return get("x-bt/img-img", null, extra.toByteArray()).body;
    }

    private void closeQuietly() {
        try { if (sock != null) sock.close(); } catch (IOException ignored) {}
    }

    @Override public void close() {
        try {
            if (out != null) { out.write(new byte[]{(byte) 0x81, 0x00, 0x03}); out.flush(); }   // OBEX Disconnect
        } catch (IOException ignored) {}
        watchdog.cancel();
        closeQuietly();
    }
}
