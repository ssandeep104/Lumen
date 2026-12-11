package com.lumen.home;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewTreeObserver;

// Lumen as an app: the Home screen in a window of its own. See HomeScreen for everything else.
public class MainActivity extends Activity {
    HomeScreen screen;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        keepHomeButtonOn(this);
        screen = new HomeScreen(this);
        screen.applyExtras(getIntent());
        setContentView(screen);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        screen.applyExtras(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        HomeService.pausedUntil = 0;
        HomeWatcher.start(this);
        screen.onShown(false);
        // Once this has drawn, the overlay covering Amazon's launcher can step aside. Not sooner, or
        // Amazon's launcher shows through for a moment.
        screen.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                screen.getViewTreeObserver().removeOnPreDrawListener(this);
                screen.postDelayed(HomeService::appShown, 150);
                return true;
            }
        });
    }

    // Self-heal for the Home button. HomeService only runs while it's listed in the enabled
    // accessibility services, and that list can lose it (a reinstall under a new package, or the
    // service being switched off). If WRITE_SECURE_SETTINGS was granted once over adb
    // (scripts/lumen.sh install does it), put HomeService back, keeping any other enabled services.
    // Without that grant this does nothing. Not on Fire OS 6, which uses HomeWatcher instead.
    static void keepHomeButtonOn(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        if (c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) return;
        try {
            android.content.ContentResolver r = c.getContentResolver();
            String me = c.getPackageName();
            String svc = me + "/" + HomeService.class.getName();
            String cur = Settings.Secure.getString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            boolean listed = false;
            StringBuilder keep = new StringBuilder();
            if (cur != null) {
                for (String entry : cur.split(":")) {
                    entry = entry.trim();
                    if (entry.isEmpty() || entry.equals("null")) continue;
                    // Both spellings Android accepts: pkg/pkg.HomeService and pkg/.HomeService.
                    if (entry.equals(svc) || entry.equals(me + "/.HomeService")) { listed = true; svc = entry; }
                    keep.append(keep.length() == 0 ? "" : ":").append(entry);
                }
            }
            if (!listed) {
                Settings.Secure.putString(r, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        keep.length() == 0 ? svc : keep + ":" + svc);
            }
            if (Settings.Secure.getInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                Settings.Secure.putInt(r, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
            }
        } catch (RuntimeException ignored) {
            // Fire OS refused the write: leave the setting as it is.
        }
    }

    // Fire TV starts on Amazon's home screen; this opens Lumen as soon as the TV has booted, or Lumen has updated.
    public static class Boot extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            keepHomeButtonOn(c);
            HomeWatcher.start(c);
            c.startActivity(new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
