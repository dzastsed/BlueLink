package com.dcr.remotecam;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browse photos (Pictures/BlueLink) and videos (Movies/BlueLink) saved by this app (older DCR-Remote folders are shown too). */
public class GalleryActivity extends Activity {
    private static final int COLS = 3;

    static class Item { Uri uri; String name, mime; boolean video; long added; }

    private final List<Item> items = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final LruCache<Uri, Bitmap> cache = new LruCache<>(120);
    private GridView grid;
    private TextView empty;
    private BaseAdapter adapter;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitle("Gallery");
        if (getActionBar() != null) getActionBar().setDisplayHomeAsUpEnabled(true);

        FrameLayout root = new FrameLayout(this);
        grid = new GridView(this);
        grid.setNumColumns(COLS);
        grid.setHorizontalSpacing(dp(3)); grid.setVerticalSpacing(dp(3));
        grid.setPadding(dp(3), dp(3), dp(3), dp(3)); grid.setClipToPadding(false);
        root.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        empty = new TextView(this);
        empty.setText("Nothing here yet.\nTake a photo or film something first.");
        empty.setGravity(Gravity.CENTER); empty.setAlpha(0.7f); empty.setVisibility(View.GONE);
        root.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int pos, View cv, ViewGroup parent) {
                FrameLayout f;
                if (cv == null) {
                    f = new FrameLayout(GalleryActivity.this);
                    ImageView iv = new ImageView(GalleryActivity.this);
                    iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setBackgroundColor(Color.parseColor("#33808080"));
                    f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                    TextView tag = new TextView(GalleryActivity.this);
                    tag.setText("\u25B6"); tag.setTextColor(Color.WHITE); tag.setTextSize(12);
                    tag.setBackgroundColor(Color.parseColor("#99000000")); tag.setPadding(dp(6), dp(2), dp(6), dp(2));
                    FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                    f.addView(tag, tp);
                    f.setLayoutParams(new AbsListView.LayoutParams(-1, -1));
                    cv = f;
                }
                f = (FrameLayout) cv;
                int size = (grid.getWidth() - dp(3) * (COLS + 1)) / COLS; if (size <= 0) size = dp(110);
                f.setLayoutParams(new AbsListView.LayoutParams(size, size));
                final ImageView iv = (ImageView) f.getChildAt(0);
                final Item it = items.get(pos);
                f.getChildAt(1).setVisibility(it.video ? View.VISIBLE : View.GONE);
                iv.setTag(it.uri);
                Bitmap c = cache.get(it.uri);
                if (c != null) iv.setImageBitmap(c);
                else {
                    iv.setImageDrawable(null);
                    pool.execute(() -> {
                        try {
                            Bitmap t = getContentResolver().loadThumbnail(it.uri, new Size(320, 320), null);
                            cache.put(it.uri, t);
                            ui.post(() -> { if (it.uri.equals(iv.getTag())) iv.setImageBitmap(t); });
                        } catch (Exception ignored) {}
                    });
                }
                return cv;
            }
        };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener((p, v, pos, id) -> open(items.get(pos)));
        grid.setOnItemLongClickListener((p, v, pos, id) -> { confirmDelete(items.get(pos)); return true; });
    }

    @Override protected void onResume() { super.onResume(); load(); }
    @Override protected void onDestroy() { super.onDestroy(); pool.shutdownNow(); }

    @Override public boolean onOptionsItemSelected(MenuItem m) {
        if (m.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(m);
    }

    private void load() {
        new Thread(() -> {
            List<Item> list = new ArrayList<>();
            query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/BlueLink", false, list);
            query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/DCR-Remote", false, list);
            query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/BlueLink", true, list);
            query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/DCR-Remote", true, list);
            Collections.sort(list, (a, c) -> Long.compare(c.added, a.added));
            ui.post(() -> {
                items.clear(); items.addAll(list); adapter.notifyDataSetChanged();
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                setTitle("Gallery (" + items.size() + ")");
            });
        }).start();
    }

    private void query(Uri base, String relPath, boolean video, List<Item> out) {
        String[] proj = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.MIME_TYPE};
        try (Cursor c = getContentResolver().query(base, proj, MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                new String[]{relPath + "%"}, MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c == null) return;
            while (c.moveToNext()) {
                Item it = new Item();
                it.uri = android.content.ContentUris.withAppendedId(base, c.getLong(0));
                it.name = c.getString(1); it.added = c.getLong(2); it.mime = c.getString(3); it.video = video;
                out.add(it);
            }
        } catch (Exception ignored) {}
    }

    private void open(Item it) {
        Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(it.uri, it.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivity(i); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, "No app can open this file.", Toast.LENGTH_SHORT).show(); }
    }

    private void confirmDelete(Item it) {
        new AlertDialog.Builder(this).setTitle("Delete?").setMessage(it.name + "\nThis cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    try {
                        ContentResolver r = getContentResolver();
                        if (r.delete(it.uri, null, null) > 0) { items.remove(it); adapter.notifyDataSetChanged(); setTitle("Gallery (" + items.size() + ")"); empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE); }
                        else Toast.makeText(this, "Could not delete.", Toast.LENGTH_SHORT).show();
                    } catch (SecurityException e) { Toast.makeText(this, "Not allowed to delete this file (it was not created by this app).", Toast.LENGTH_LONG).show(); }
                }).show();
    }
}
