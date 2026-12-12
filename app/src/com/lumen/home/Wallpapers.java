package com.lumen.home;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// The wallpaper catalog, one per process, shared by the app and the overlay. In picture-button order:
// your own photo (scripts/lumen.sh wallpaper), then wallpapers from the Supabase Storage bucket,
// and only when neither exists, the bundled fallback in assets/wallpapers/list.tsv.
//
// Remote wallpapers: the bucket's wallpapers/ folder is listed at most every 15 minutes (from
// HomeScreen.onShown). New or changed images (by eTag or updated_at) are downloaded to a temp file
// and renamed into getExternalFilesDir(null)/wallpapers/, ones removed from the bucket are deleted,
// and the last good listing is kept on disk so they still show offline after a reboot. Nothing is
// decoded from the network; HomeScreen decodes only the wallpaper on screen, from the cached file.
//
// Keys: a remote wallpaper's key is its file name without the extension, so a bundled wallpaper of
// the same name is replaced by the remote one and a saved choice carries over.
class Wallpapers {
    static final String SUPABASE = "https://akfjzpygkodeiuziykdk.supabase.co";
    static final String KEY = "sb_publishable_dQhxGv4ZXKdM0Mq51nMi9Q_dqQgNYJ8"; // publishable: safe to ship
    // Keep the existing storage bucket: the separate portal and uploaded photos still use it.
    static final String BUCKET = "fireframe", FOLDER = "wallpapers/";
    static final String LIST_URL = SUPABASE + "/storage/v1/object/list/" + BUCKET;
    static final String FILE_URL = SUPABASE + "/storage/v1/object/public/" + BUCKET + "/" + FOLDER;
    static final long EVERY = 15 * 60 * 1000L;
    static final long MAX_BYTES = 5L * 1024 * 1024;
    // How much of the catalog sits on the TV: at most this many files, and this many bytes. The saved
    // choice is kept first, so it is always inside the cap; the rest fill up whatever is left. The real
    // catalog is 19 files and under 10 MB, and the picker only offers what is on disk, so the caps have
    // to sit above it: they are a guard against a runaway bucket, not a budget to trim the catalog to.
    static final int MAX_FILES = 32;
    static final long MAX_CACHE = 24L * 1024 * 1024;

    static final String CUSTOM = HomeScreen.CUSTOM;
    static final String TAG = HomeScreen.TAG;

    // One remote file: name in the bucket (relative to wallpapers/) and its version.
    static final class Remote {
        final String name, version;
        final long size;
        Remote(String name, String version, long size) { this.name = name; this.version = version; this.size = size; }
    }

    // Main thread only.
    static Map<String, String> bundled;          // key -> caption, from list.tsv
    static Map<String, Remote> listed;            // key -> remote file, last good listing, in name order
    static Map<String, String> cachedVersion;     // file name -> version of the file on disk
    static long checkedAt;
    static volatile boolean busy;

    // ---- The catalog ----

    static void load(Context c) {
        if (bundled != null) return;
        bundled = new LinkedHashMap<>();
        try (BufferedReader list = new BufferedReader(
                new InputStreamReader(c.getAssets().open("wallpapers/list.tsv"), "UTF-8"))) {
            for (String row; (row = list.readLine()) != null; ) {
                int tab = row.indexOf('\t');
                if (tab > 0 && tab < row.length() - 1) bundled.put(row.substring(0, tab), row.substring(tab + 1));
            }
        } catch (Exception e) {
            // A damaged list must still leave a wallpaper available.
        }
        if (bundled.isEmpty()) bundled.put("midnight", "Midnight");
        listed = new LinkedHashMap<>();
        for (Remote r : readListing(c)) listed.put(key(r.name), r);
        cachedVersion = readCached(c);
    }

    static File dir(Context c) {
        File base = c.getExternalFilesDir(null);
        if (base == null) return null;
        File d = new File(base, "wallpapers");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File customFile(Context c) {
        File base = c.getExternalFilesDir(null);
        return base == null ? null : new File(base, "wallpaper.jpg");
    }

    static boolean isRemote(Context c, String key) {
        load(c);
        return listed.containsKey(key);
    }

    // A listed remote wallpaper with a copy on disk (if a newer version failed to download, the older
    // copy keeps showing until the next check gets it).
    static boolean ready(Context c, String key) {
        load(c);
        Remote r = listed.get(key);
        File d = dir(c);
        return r != null && d != null && cachedVersion.containsKey(r.name) && new File(d, r.name).exists();
    }

    static List<String> choices(Context c) {
        load(c);
        List<String> out = new ArrayList<>();
        File custom = customFile(c);
        if (custom != null && custom.exists()) out.add(CUSTOM);
        for (String k : listed.keySet()) if (ready(c, k)) out.add(k);
        // The bundled wallpaper is only a fallback: shown when nothing remote is on disk yet.
        if (out.isEmpty()) for (String k : bundled.keySet()) out.add(k);
        return out;
    }

    static String caption(Context c, String key) {
        load(c);
        if (CUSTOM.equals(key)) return "Your photo";
        if (listed.containsKey(key)) return title(key);
        String name = bundled.get(key);
        return name != null ? name : title(key);
    }

    // "blue_hour-2" -> "Blue Hour 2"
    static String title(String base) {
        StringBuilder sb = new StringBuilder();
        boolean start = true;
        for (char ch : base.replace('-', ' ').replace('_', ' ').trim().toCharArray()) {
            if (ch == ' ') {
                if (!start) sb.append(' ');
                start = true;
            } else {
                sb.append(start ? Character.toUpperCase(ch) : Character.toLowerCase(ch));
                start = false;
            }
        }
        return sb.toString().trim();
    }

    static InputStream open(Context c, String key) throws Exception {
        load(c);
        if (CUSTOM.equals(key)) return new FileInputStream(customFile(c));
        if (ready(c, key)) return new FileInputStream(new File(dir(c), listed.get(key).name));
        return c.getAssets().open("wallpapers/" + key + ".jpg");
    }

    static String key(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    static boolean usable(String name) {
        if (name == null || name.isEmpty() || name.length() > 120 || name.startsWith(".")) return false;
        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\t') >= 0 || name.indexOf('\n') >= 0) return false;
        String n = name.toLowerCase(Locale.US);
        if (!(n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp"))) return false;
        return !CUSTOM.equals(key(name));
    }

    // ---- Refresh ----

    // At most every 15 minutes. want: the saved choice, downloaded first if it's waiting.
    static void refresh(final Context c, final String want) {
        load(c);
        long now = System.currentTimeMillis();
        final File d = dir(c);
        if (busy || d == null || now - checkedAt < EVERY) return;
        checkedAt = now;
        busy = true;
        final Map<String, String> had = new HashMap<>(cachedVersion);
        new Thread(() -> {
            List<Remote> got = null;
            Map<String, String> now2 = new HashMap<>(had);
            try {
                got = list();
                // A reachable bucket that answers with nothing (a renamed folder, a changed policy, an
                // empty prefix) must not read as "every wallpaper was deleted": that would wipe the
                // copies on disk and leave a TV with no network showing nothing at all.
                if (got.isEmpty()) throw new Exception("the bucket listed no wallpapers");
                // The saved choice first, then the rest in order.
                List<Remote> order = new ArrayList<>(got);
                for (int i = 0; i < order.size(); i++) if (key(order.get(i).name).equals(want)) { order.add(0, order.remove(i)); break; }
                writeListing(c, got);
                Set<String> keep = new HashSet<>();
                int kept = 0;
                long bytes = 0;
                for (Remote r : order) {
                    File f = new File(d, r.name);
                    boolean have = r.version.equals(had.get(r.name)) && f.exists();
                    long size = have ? f.length() : r.size;
                    if (kept >= MAX_FILES || (kept > 0 && bytes + size > MAX_CACHE)) continue;
                    keep.add(r.name);
                    kept++;
                    bytes += size;
                    if (have) continue;
                    if (download(r, f)) {
                        now2.put(r.name, r.version);
                        writeCached(c, now2);
                    }
                }
                // Removed from the bucket (or too big now): delete. Leftover temp files too.
                File[] files = d.listFiles();
                if (files != null) for (File f : files) {
                    String n = f.getName();
                    if (n.equals(".listing") || n.equals(".cached")) continue;
                    if (!keep.contains(n)) { f.delete(); now2.remove(n); }
                }
                writeCached(c, now2);
            } catch (Exception e) {
                // Offline, Supabase is down, or the answer looked wrong: keep the last good listing
                // and the files on disk, and try again later.
                Log.w(TAG, "Could not refresh the wallpaper list: " + e);
                got = null;
            }
            final List<Remote> list = got;
            final Map<String, String> versions = now2;
            new Handler(Looper.getMainLooper()).post(() -> {
                busy = false;
                if (list == null) return;
                String onScreen = HomeScreen.cachedKey;
                boolean wasReady = onScreen != null && ready(c, onScreen);
                String oldVersion = wasReady ? cachedVersion.get(listed.get(onScreen).name) : null;
                listed = new LinkedHashMap<>();
                for (Remote r : list) if (!listed.containsKey(key(r.name))) listed.put(key(r.name), r);
                cachedVersion = versions;
                // The decoded wallpaper on screen was replaced, arrived, or went away: decode it again.
                boolean nowReady = onScreen != null && ready(c, onScreen);
                String newVersion = nowReady ? cachedVersion.get(listed.get(onScreen).name) : null;
                if (onScreen != null && (wasReady != nowReady || (nowReady && !newVersion.equals(oldVersion)))) {
                    HomeScreen.cachedKey = null;
                    HomeScreen.photoVersion++;
                }
                for (int i = 0; i < HomeScreen.alive.size(); i++) HomeScreen.alive.get(i).wallpapersChanged();
            });
        }).start();
    }

    // POST /storage/v1/object/list/<bucket>: the files in wallpapers/, by name.
    static List<Remote> list() throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(LIST_URL).openConnection();
        h.setRequestMethod("POST");
        h.setDoOutput(true);
        h.setRequestProperty("apikey", KEY);
        h.setRequestProperty("Authorization", "Bearer " + KEY);
        h.setRequestProperty("Content-Type", "application/json");
        h.setRequestProperty("User-Agent", "Lumen");
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        try {
            String body = "{\"prefix\":\"" + FOLDER + "\",\"limit\":1000,\"sortBy\":{\"column\":\"name\",\"order\":\"asc\"}}";
            try (OutputStream out = h.getOutputStream()) { out.write(body.getBytes("UTF-8")); }
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            JSONArray items;
            try (InputStream in = h.getInputStream()) { items = new JSONArray(readAll(in)); }
            List<Remote> out = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject o = items.optJSONObject(i);
                if (o == null || o.isNull("id")) continue; // a folder
                String name = o.optString("name", "");
                if (!usable(name)) continue;
                JSONObject meta = o.optJSONObject("metadata");
                long size = meta == null ? 0 : meta.optLong("size", 0);
                if (size > MAX_BYTES) continue;
                String etag = meta == null ? "" : meta.optString("eTag", "");
                out.add(new Remote(name, etag + "|" + o.optString("updated_at", ""), size));
            }
            return out;
        } finally {
            h.disconnect();
        }
    }

    // GET the public file into a temp file, cap it at 5 MB, check it's a picture, then rename it into place.
    static boolean download(Remote r, File to) {
        File part = new File(to.getParentFile(), "." + to.getName() + ".part");
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(FILE_URL + URLEncoder.encode(r.name, "UTF-8").replace("+", "%20")).openConnection();
            h.setRequestProperty("User-Agent", "Lumen");
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
            try (InputStream in = h.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    total += n;
                    if (total > MAX_BYTES) throw new Exception("over 5 MB");
                    out.write(buf, 0, n);
                }
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true; // reads the header only, from the file
            BitmapFactory.decodeFile(part.getPath(), o);
            if (o.outWidth <= 0 || o.outHeight <= 0) throw new Exception("not a picture");
            if (!move(part, to)) throw new Exception("couldn't save"); // replaces an older copy in one step
            return true;
        } catch (Exception e) {
            part.delete();
            return false;
        } finally {
            if (h != null) h.disconnect();
        }
    }

    // ---- On disk: .listing (the last good listing) and .cached (the version of each file on disk) ----

    static List<Remote> readListing(Context c) {
        List<Remote> out = new ArrayList<>();
        for (String[] row : readRows(c, ".listing")) {
            if (row.length < 3 || !usable(row[0])) continue;
            long size;
            try { size = Long.parseLong(row[2]); } catch (Exception e) { size = 0; }
            out.add(new Remote(row[0], row[1], size));
        }
        return out;
    }

    static Map<String, String> readCached(Context c) {
        Map<String, String> out = new HashMap<>();
        for (String[] row : readRows(c, ".cached")) if (row.length >= 2) out.put(row[0], row[1]);
        return out;
    }

    static void writeListing(Context c, List<Remote> list) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Remote r : list) sb.append(r.name).append('\t').append(r.version).append('\t').append(r.size).append('\n');
        write(c, ".listing", sb.toString());
    }

    static void writeCached(Context c, Map<String, String> versions) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : versions.entrySet()) sb.append(e.getKey()).append('\t').append(e.getValue()).append('\n');
        write(c, ".cached", sb.toString());
    }

    static List<String[]> readRows(Context c, String file) {
        List<String[]> rows = new ArrayList<>();
        File d = dir(c);
        if (d == null) return rows;
        File f = new File(d, file);
        if (!f.exists()) return rows;
        try (InputStream in = new FileInputStream(f)) {
            for (String row : readAll(in).split("\n")) if (!row.isEmpty()) rows.add(row.split("\t", -1));
        } catch (Exception ignored) {
        }
        return rows;
    }

    static void write(Context c, String file, String text) throws Exception {
        File d = dir(c);
        if (d == null) throw new Exception("no storage");
        File f = new File(d, file), part = new File(d, file + ".part");
        try (OutputStream out = new FileOutputStream(part)) { out.write(text.getBytes("UTF-8")); }
        if (!move(part, f)) throw new Exception("couldn't save " + file);
    }

    // renameTo swaps a file in at one step, which is what we want, but it fails on storage that can't
    // rename over an existing name. Fall back to replacing the target and copying, so a finished
    // download is never thrown away over a rename.
    static boolean move(File from, File to) {
        if (from.renameTo(to)) return true;
        if (to.exists() && !to.delete()) return false;
        if (from.renameTo(to)) return true;
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            out.flush();
            from.delete();
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Could not save " + to.getName() + ": " + e);
            to.delete();
            return false;
        }
    }

    static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toString("UTF-8");
    }
}
