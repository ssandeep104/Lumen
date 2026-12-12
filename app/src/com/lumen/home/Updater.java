package com.lumen.home;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// Updates Lumen from this fork's GitHub releases (ssandeep104/Lumen).
// Once a day it looks for a newer release; "Update" in the settings menu downloads its APK and hands
// it to Android's installer, which asks for one OK on the TV. Releases are signed with the same key,
// so the update installs over the top and keeps everything.
public class Updater extends BroadcastReceiver {
    static final String LATEST = "https://api.github.com/repos/ssandeep104/Lumen/releases/latest";
    static final long DAY = 24 * 60 * 60 * 1000L;
    static final long RETRY = 60 * 60 * 1000L;
    static final String TAG = HomeScreen.TAG;
    static boolean checking; // the app and the overlay both ask; one check is enough

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("lumen", Context.MODE_PRIVATE);
    }

    // At most once a day, in the background. Runs found on the main thread if there's a newer release.
    static void check(final Context c, final Runnable found) {
        final SharedPreferences prefs = prefs(c);
        long now = System.currentTimeMillis();
        // A failed check is worth retrying in an hour: phones tether, hotel Wi-Fi comes up late, and a
        // TV that was asleep or offline at boot should not lose its update for the whole day.
        long wait = prefs.getBoolean("update_failed", false) ? RETRY : DAY;
        if (checking || now - prefs.getLong("update_checked", 0) < wait) return;
        checking = true;
        new Thread(() -> {
            boolean failed = true;
            try {
                JSONObject release = new JSONObject(read(LATEST));
                String tag = release.getString("tag_name").replaceFirst("^v", "");
                JSONArray assets = release.getJSONArray("assets");
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.getJSONObject(i);
                    if (!a.getString("name").equals("lumen.apk")) continue;
                    prefs.edit().putString("update_version", tagName(tag))
                            .putInt("update_code", tagCode(tag))
                            .putString("update_url", a.getString("browser_download_url")).apply();
                    failed = false;
                    if (available(c) != null) new Handler(Looper.getMainLooper()).post(found);
                    break;
                }
            } catch (Exception e) {
                Log.w(TAG, "Could not check for an update: " + e); // offline or GitHub is down
            } finally {
                // Stamped either way, so a broken network is retried in an hour and a good check
                // waits a day. Stamping only on success retried the whole day on every visit.
                prefs.edit().putLong("update_checked", now).putBoolean("update_failed", failed).apply();
                checking = false;
            }
        }).start();
    }

    // The newer version found by check, or null.
    static String available(Context c) {
        SharedPreferences p = prefs(c);
        String v = p.getString("update_version", null);
        if (v == null) return null;
        try {
            PackageInfo me = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            // A rebuild published under an unchanged name still updates when its tag carries the
            // versionCode, as in v1.3.4+21. A plain tag compares the names, as before.
            boolean out = newer(v, me.versionName) || (v.equals(me.versionName) && p.getInt("update_code", 0) > me.versionCode);
            return out ? v : null;
        } catch (Exception e) {
            return null;
        }
    }

    static String tagName(String tag) {
        int i = tag.indexOf('+');
        return i < 0 ? tag : tag.substring(0, i).trim();
    }

    static int tagCode(String tag) {
        int i = tag.indexOf('+');
        if (i < 0) return 0;
        try { return Integer.parseInt(tag.substring(i + 1).trim()); } catch (Exception e) { return 0; }
    }

    // Downloads the APK straight into an install session. Runs failed on the main thread if that fails.
    static void install(final Context c, final Runnable failed) {
        final String url = prefs(c).getString("update_url", null);
        new Thread(() -> {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                id = pi.createSession(new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL));
                PackageInstaller.Session s = pi.openSession(id);
                try (InputStream in = open(url); OutputStream out = s.openWrite("lumen.apk", 0, -1)) {
                    byte[] buf = new byte[64 * 1024];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                    s.fsync(out);
                }
                // The installer adds its result to this intent, so it has to be mutable.
                int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0);
                s.commit(PendingIntent.getBroadcast(c, id, new Intent(c, Updater.class), flags).getIntentSender());
                s.close();
            } catch (Exception e) {
                Log.w(TAG, "Could not install the update: " + e);
                if (id >= 0) pi.abandonSession(id);
                new Handler(Looper.getMainLooper()).post(failed);
            }
        }).start();
    }

    // The installer's answer: show its "Install?" prompt, or say why it failed.
    @Override
    public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            Toast.makeText(c, "Lumen couldn't update: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),
                    Toast.LENGTH_LONG).show();
        }
    }

    // "1.10.0" is newer than "1.9.2".
    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = num(x, i) - num(y, i);
            if (d != 0) return d > 0;
        }
        return false;
    }

    static int num(String[] parts, int i) {
        try { return Integer.parseInt(parts[i].replaceAll("\\D.*", "")); } catch (Exception e) { return 0; }
    }

    static InputStream open(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setRequestProperty("User-Agent", "Lumen"); // GitHub's API requires one
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        if (h.getResponseCode() != 200) throw new Exception("HTTP " + h.getResponseCode());
        return h.getInputStream();
    }

    static String read(String url) throws Exception {
        try (InputStream in = open(url)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }
}
