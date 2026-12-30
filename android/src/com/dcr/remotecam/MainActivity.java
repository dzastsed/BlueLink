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
            ui.post(() -> { filmBtn.setEnabled(true); photoBtn.setEnabled(true); });
            long t0 = System.currentTimeMillis(); int n = 0;
            while (running) {
                BipClient.Result r = c.monitoringImage(false);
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
            running = false; wantShot = wantRecStart = wantRecStop = false;
            ui.post(() -> {
                connectBtn.setText("Connect"); connectBtn.setEnabled(true); spinner.setEnabled(true);
                filmBtn.setText("● Start filming"); filmBtn.setEnabled(false); photoBtn.setEnabled(false);
            });
        }
    }

    private String finishRecording(Mp4Recorder rec) {
        return rec.finish() ? "Saved video: Movies/DCR-Remote/" + rec.name : "Filming stopped (too few frames for a video).";
    }

    // ---- photos ----
    private String stamp() { return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()); }

    private void saveJpeg(String name, byte[] data) throws IOException {
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
        cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DCR-Remote");
        cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (u == null) throw new IOException("cannot create image file");
        try (OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
        cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0);
        getContentResolver().update(u, cv, null, null);
    }

    private String takePhoto(BipClient c, byte[] frame) {
        String base = "DCR_" + stamp();
        String msg;
        try { saveJpeg(base + "_preview.jpg", frame); msg = "Photo saved: Pictures/DCR-Remote/" + base + "_preview.jpg (preview size)"; }
        catch (IOException e) { return "Could not save photo: " + e.getMessage(); }
        try {   // also store on the camcorder's Memory Stick and pull it back full-size
            BipClient.Result r = c.monitoringImage(true);
            String h = BipClient.handleString(r.headers.get(0x30));
            if (!h.isEmpty()) {
                try { saveJpeg(base + "_full.jpg", c.getImage(h, "640*480")); msg = "Photo saved: Pictures/DCR-Remote/" + base + "_full.jpg"; }
                catch (IOException e) { msg += " | camcorder stored it (handle " + h + "), download failed: " + e.getMessage(); }
            } else msg += " | camcorder stored it";
        } catch (IOException e) { msg += " | camcorder store failed: " + e.getMessage(); }
        return msg;
    }
}
