package com.dcr.remotecam;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private BluetoothAdapter adapter;
    private final List<BluetoothDevice> devices = new ArrayList<>();
    private Spinner spinner;
    private ImageView image;
    private TextView status;
    private Button connectBtn, filmBtn, photoBtn;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private volatile boolean running, wantShot, wantRecStart, wantRecStop;
    private Thread worker;
    private final java.util.concurrent.ConcurrentLinkedQueue<Integer> keys = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.List<android.view.View> ptzViews = new java.util.ArrayList<>();
    // Fixed key codes (the camcorder ignores the speed part of the code, see docs/PROTOCOL.md)
    static final int ZOOM_T = 0x84, ZOOM_W = 0x8C, ZOOM_STOP = 0x88, PAN_L = 0x94, PAN_R = 0x9C, PAN_STOP = 0x98,
                     TILT_U = 0xA4, TILT_D = 0xAC, TILT_STOP = 0xA8, CENTRE = 0xB0, TAPE = 0x10;
    private View arrowRow, joystickRow;
    private CheckBox confirmTape;
    private void applyJoystick(boolean on) {
        arrowRow.setVisibility(on ? View.GONE : View.VISIBLE);
        joystickRow.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    /** A button that sends go() when pressed and stop when released (zoom/pan/tilt keep moving until stopped). */
    @SuppressLint("ClickableViewAccessibility")
    private Button holdButton(String t, int go, int stop) {
        Button b = smallButton(t); b.setEnabled(false); ptzViews.add(b);
        b.setOnTouchListener((v, e) -> {
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_DOWN) { keys.add(go); v.setPressed(true); return true; }
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) { keys.add(stop); v.setPressed(false); return true; }
            return true;
        });
        return b;
    }
    private SharedPreferences prefs;

    private Button smallButton(String t) {
        Button b = new Button(this); b.setText(t); b.setAllCaps(false); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setPadding(dp(14), 0, dp(14), 0); return b;
    }
    private LinearLayout.LayoutParams smallParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(44)); p.leftMargin = dp(6); return p;
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("dcr", MODE_PRIVATE);
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(10), dp(14), dp(14));

        TextView label = new TextView(this);
        label.setText("Camcorder (paired devices)");
        label.setTextSize(13);
        label.setAlpha(0.7f);
        root.addView(label, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        spinner = new Spinner(this);
        row1.addView(spinner, new LinearLayout.LayoutParams(0, dp(52), 1f));
        Button refresh = smallButton("Refresh");
        refresh.setOnClickListener(v -> { if (hasBtPermission()) refreshDevices(true); else ensurePermission(); });
        row1.addView(refresh, smallParams());
        Button pair = smallButton("Pair");
        pair.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        row1.addView(pair, smallParams());
        root.addView(row1, new LinearLayout.LayoutParams(-1, -2));

        connectBtn = new Button(this);
        connectBtn.setText("Connect");
        connectBtn.setOnClickListener(v -> toggleConnect());
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, dp(52));
        cp.topMargin = dp(6);
        root.addView(connectBtn, cp);

        image = new ImageView(this);
        image.setBackgroundColor(Color.BLACK);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(-1, 0, 1f);
        ip.topMargin = dp(10); ip.bottomMargin = dp(10);
        root.addView(image, ip);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        filmBtn = new Button(this); filmBtn.setText("\u25CF Start filming"); filmBtn.setEnabled(false);
        filmBtn.setOnClickListener(v -> { if (filmBtn.getText().toString().startsWith("\u25A0")) wantRecStop = true; else wantRecStart = true; });
        photoBtn = new Button(this); photoBtn.setText("Take photo"); photoBtn.setEnabled(false);
        photoBtn.setOnClickListener(v -> wantShot = true);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(0, dp(52), 1f); fp.rightMargin = dp(6);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(0, dp(52), 1f); pp.leftMargin = dp(6);
        row2.addView(filmBtn, fp); row2.addView(photoBtn, pp);
        root.addView(row2, new LinearLayout.LayoutParams(-1, -2));

        // camcorder controls: zoom, pan/tilt (arrows or joystick), centre, tape (Sony key codes, see docs/PROTOCOL.md)
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        LinearLayout ptzRow = new LinearLayout(this); ptzRow.setOrientation(LinearLayout.HORIZONTAL);
        ptzRow.addView(holdButton("W", ZOOM_W, ZOOM_STOP), bp);
        ptzRow.addView(holdButton("T", ZOOM_T, ZOOM_STOP), bp);
        LinearLayout arrows = new LinearLayout(this); arrows.setOrientation(LinearLayout.HORIZONTAL);
        arrows.addView(holdButton("\u25C4", PAN_L, PAN_STOP), bp);
        arrows.addView(holdButton("\u25B2", TILT_U, TILT_STOP), bp);
        arrows.addView(holdButton("\u25BC", TILT_D, TILT_STOP), bp);
        arrows.addView(holdButton("\u25BA", PAN_R, PAN_STOP), bp);
        arrowRow = arrows;
        ptzRow.addView(arrows, new LinearLayout.LayoutParams(0, -2, 4f));
        Button centre = smallButton("\u25CF"); centre.setEnabled(false); ptzViews.add(centre);
        centre.setOnClickListener(v -> keys.add(CENTRE)); ptzRow.addView(centre, bp);
        root.addView(ptzRow, new LinearLayout.LayoutParams(-1, -2));

        Joystick stick = new Joystick(this);
        stick.setOnDir((dx, dy) -> {
            if (!running) return;
            if (dx != stick.lastDx) keys.add(dx == 0 ? PAN_STOP : (dx < 0 ? PAN_L : PAN_R));
            if (dy != stick.lastDy) keys.add(dy == 0 ? TILT_STOP : (dy < 0 ? TILT_U : TILT_D));
        });
        LinearLayout joyBoxRow = new LinearLayout(this); joyBoxRow.setOrientation(LinearLayout.HORIZONTAL);
        joyBoxRow.setGravity(Gravity.CENTER); joyBoxRow.setVisibility(View.GONE);
        joyBoxRow.addView(stick, new LinearLayout.LayoutParams(dp(140), dp(140)));
        Button resetPt = smallButton("Reset P/T"); resetPt.setEnabled(false); ptzViews.add(resetPt);
        resetPt.setOnClickListener(v -> keys.add(CENTRE));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, dp(46)); rp.leftMargin = dp(14);
        joyBoxRow.addView(resetPt, rp);
        joystickRow = joyBoxRow;
        LinearLayout.LayoutParams jp = new LinearLayout.LayoutParams(-1, -2); jp.topMargin = dp(4);
        root.addView(joyBoxRow, jp);

        LinearLayout optRow = new LinearLayout(this); optRow.setOrientation(LinearLayout.HORIZONTAL);
        optRow.setGravity(Gravity.CENTER_VERTICAL);
        CheckBox joyBox = new CheckBox(this); joyBox.setText("Joystick");
        joyBox.setChecked(prefs.getBoolean("joystick", false));
        joyBox.setOnCheckedChangeListener((v, on) -> { prefs.edit().putBoolean("joystick", on).apply(); applyJoystick(on); });
        optRow.addView(joyBox, new LinearLayout.LayoutParams(0, -2, 1f));
        confirmTape = new CheckBox(this); confirmTape.setText("Ask before tape REC");
        confirmTape.setChecked(prefs.getBoolean("confirm_tape", true));
        confirmTape.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean("confirm_tape", on).apply());
        optRow.addView(confirmTape, new LinearLayout.LayoutParams(0, -2, 1f));
        Button tape = smallButton("Tape REC/STOP"); tape.setEnabled(false); ptzViews.add(tape);
        tape.setOnClickListener(v -> {
            if (!confirmTape.isChecked()) { keys.add(TAPE); return; }
            new android.app.AlertDialog.Builder(this).setTitle("Tape")
                .setMessage("Start or stop tape recording on the camcorder?")
                .setPositiveButton("Yes", (d, w) -> keys.add(TAPE)).setNegativeButton("Cancel", null).show();
        });
        optRow.addView(tape, smallParams());
        root.addView(optRow, new LinearLayout.LayoutParams(-1, -2));
        applyJoystick(joyBox.isChecked());

        Button galleryBtn = new Button(this); galleryBtn.setText("Gallery");
        galleryBtn.setOnClickListener(v -> startActivity(new Intent(this, GalleryActivity.class)));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, dp(48)); gp.topMargin = dp(6);
        root.addView(galleryBtn, gp);

        status = new TextView(this);
        status.setTextSize(13);
        status.setMinLines(3);
        status.setText("Pair your camcorder in Bluetooth settings, put it in remote camera mode, then press Connect.");
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.topMargin = dp(8);
        root.addView(status, sp);

        setContentView(root);

        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < devices.size()) prefs.edit().putString("addr", devices.get(pos).getAddress()).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        ensurePermission();
    }

    @Override protected void onResume() { super.onResume(); if (!running && hasBtPermission()) refreshDevices(); }

    private boolean hasBtPermission() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }
    private void ensurePermission() {
        if (!hasBtPermission()) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
        else refreshDevices();
    }
    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (hasBtPermission()) refreshDevices(); else say("Bluetooth permission is required to find your camcorder.");
    }

    @SuppressLint("MissingPermission")
    private void refreshDevices() { refreshDevices(false); }

    @SuppressLint("MissingPermission")
    private void refreshDevices(boolean announce) {
        if (adapter == null) { say("This phone has no Bluetooth."); return; }
        if (!adapter.isEnabled()) { say("Turn Bluetooth on, then reopen the app."); return; }
        devices.clear(); devices.addAll(adapter.getBondedDevices());
        Collections.sort(devices, (a, c) -> {
            int ra = rank(a), rc = rank(c);
            return ra != rc ? ra - rc : String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(c.getName()));
        });
        List<String> names = new ArrayList<>();
        for (BluetoothDevice d : devices) {
            int same = 0;
            for (BluetoothDevice o : devices) if (String.valueOf(o.getName()).equals(String.valueOf(d.getName()))) same++;
            names.add(same > 1 ? d.getName() + " [" + d.getAddress() + "]" : String.valueOf(d.getName()));
        }
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, names) {
            @Override public View getView(int pos, View cv, android.view.ViewGroup parent) {
                TextView t = (TextView) super.getView(pos, cv, parent);
                t.setTextSize(15); t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                return t;
            }
        };
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(ad);
        String last = prefs.getString("addr", null);
        for (int i = 0; i < devices.size(); i++) if (devices.get(i).getAddress().equals(last)) spinner.setSelection(i);
        if (devices.isEmpty()) say("No paired devices. Tap Pair… and pair your camcorder (passkey is usually 0000).");
    }

    @SuppressLint("MissingPermission")
    private static int rank(BluetoothDevice d) {
        String n = String.valueOf(d.getName()).toUpperCase(Locale.ROOT);
        return (n.contains("SONY") || n.contains("DCR") || n.contains("HDR") || n.contains("CAM")) ? 0 : 1;
    }

    private void say(String m) { ui.post(() -> status.setText(m)); }

    // ---- connection ----
    private void toggleConnect() {
        if (running) { running = false; connectBtn.setEnabled(false); say("Disconnecting..."); return; }
        int i = spinner.getSelectedItemPosition();
        if (i < 0 || i >= devices.size()) { say("Select a paired camcorder first."); return; }
        final BluetoothDevice dev = devices.get(i);
        running = true; connectBtn.setText("Disconnect"); spinner.setEnabled(false);
        say("Connecting...");
        worker = new Thread(() -> loop(dev), "bip-worker");
        worker.start();
    }

    private void loop(BluetoothDevice dev) {
        BipClient c = null; Mp4Recorder rec = null;
        try {
            c = BipClient.open(dev);
            ui.post(() -> { filmBtn.setEnabled(true); photoBtn.setEnabled(true); for (View v : ptzViews) v.setEnabled(true); });
            try { c.monitoringCtl(0x11, 0x01, null); c.monitoringCtl(0x11, 0x02, new byte[]{0x10, (byte) 0x80, (byte) 0x90, (byte) 0xA0}); }
            catch (Exception ignore) { }   // handshake; harmless if a camcorder ignores it
            long t0 = System.currentTimeMillis(); int n = 0;
            while (running) {
                Integer key = keys.poll();
                BipClient.Result r = key != null ? c.monitoringCtl(0x10, key, null) : c.monitoringImage(false);
                final Bitmap bmp = BitmapFactory.decodeByteArray(r.body, 0, r.body.length);
                if (bmp == null) continue;
                n++;
                if (wantRecStart) {
                    wantRecStart = false;
                    if (rec == null) {
                        try { rec = new Mp4Recorder(this, bmp.getWidth() * 4, bmp.getHeight() * 4); ui.post(() -> filmBtn.setText("■ Stop filming")); }
                        catch (Exception e) { say("Cannot start filming: " + e.getMessage()); }
                    }
                }
                if (rec != null) rec.draw(bmp);
                if (wantRecStop) {
                    wantRecStop = false;
                    if (rec != null) { say(finishRecording(rec)); rec = null; ui.post(() -> filmBtn.setText("● Start filming")); }
                }
                String msg = String.format(Locale.US, "%.1f fps", n * 1000.0 / Math.max(1, System.currentTimeMillis() - t0));
                if (rec != null) msg = "REC " + rec.frameCount() + " frames | " + msg;
                if (wantShot) { wantShot = false; msg = takePhoto(c, r.body); }
                final String m = msg;
                ui.post(() -> { image.setImageBitmap(bmp); status.setText(m); });
            }
        } catch (Exception e) {
            say("Error: " + e.getMessage());
        } finally {
            if (rec != null) say(finishRecording(rec));
            if (c != null) c.close();
            running = false; wantShot = wantRecStart = wantRecStop = false; keys.clear();
            ui.post(() -> {
                for (View v : ptzViews) v.setEnabled(false);
                connectBtn.setText("Connect"); connectBtn.setEnabled(true); spinner.setEnabled(true);
                filmBtn.setText("● Start filming"); filmBtn.setEnabled(false); photoBtn.setEnabled(false);
            });
        }
    }

    private String finishRecording(Mp4Recorder rec) {
        return rec.finish() ? "Saved video: Movies/BlueLink/" + rec.name : "Filming stopped (too few frames for a video).";
    }

    // ---- photos ----
    private String stamp() { return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()); }

    private void saveJpeg(String name, byte[] data) throws IOException {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/BlueLink");
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (u == null) throw new IOException("cannot create image file");
        try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
        cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0);
        getContentResolver().update(u, cv, null, null);
    }

    private String takePhoto(BipClient c, byte[] frame) {
        String base = "BlueLink_" + stamp();
        String msg;
        try { saveJpeg(base + "_preview.jpg", frame); msg = "Photo saved: Pictures/BlueLink/" + base + "_preview.jpg (preview size)"; }
        catch (IOException e) { return "Could not save photo: " + e.getMessage(); }
        try {   // also store on the camcorder's Memory Stick and pull it back full-size
            BipClient.Result r = c.monitoringImage(true);
            String h = BipClient.handleString(r.headers.get(0x30));
            if (!h.isEmpty()) {
                try { saveJpeg(base + "_full.jpg", c.getImage(h, "640*480")); msg = "Photo saved: Pictures/BlueLink/" + base + "_full.jpg"; }
                catch (IOException e) { msg += " | camcorder stored it (handle " + h + "), download failed: " + e.getMessage(); }
            } else msg += " | camcorder stored it";
        } catch (IOException e) { msg += " | camcorder store failed: " + e.getMessage(); }
        return msg;
    }

    /** Round on-screen stick: reports -1/0/+1 per axis (x: left/right, y: up/down) when the direction changes. */
    static class Joystick extends View {
        interface Dir { void on(int dx, int dy); }
        private Dir cb; int lastDx, lastDy; private float kx, ky;
        private final android.graphics.Paint ring = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint knob = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        Joystick(android.content.Context c) {
            super(c);
            ring.setStyle(android.graphics.Paint.Style.STROKE); ring.setStrokeWidth(4); ring.setColor(0x88888888);
            knob.setColor(0xCC3D8BFF);
        }
        void setOnDir(Dir d) { cb = d; }
        @Override protected void onDraw(android.graphics.Canvas c) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 4;
            c.drawCircle(cx, cy, r, ring);
            c.drawCircle(cx + kx, cy + ky, r * 0.28f, knob);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = Math.min(cx, cy) - 4;
            int a = e.getActionMasked();
            if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL) {
                kx = ky = 0; push(0, 0); invalidate(); return true;
            }
            float x = e.getX() - cx, y = e.getY() - cy, d = (float) Math.hypot(x, y), lim = r * 0.72f;
            if (d > lim) { x *= lim / d; y *= lim / d; }
            kx = x; ky = y;
            float dead = r * 0.30f;
            push(x < -dead ? -1 : x > dead ? 1 : 0, y < -dead ? -1 : y > dead ? 1 : 0);
            invalidate(); return true;
        }
        private void push(int dx, int dy) {
            if (cb != null && (dx != lastDx || dy != lastDy)) cb.on(dx, dy);
            lastDx = dx; lastDy = dy;
        }
    }
}
