package com.lumen.home;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

// Fire TV won't let another app be the home screen, and Amazon's launcher can't be turned off.
// So this service keeps Amazon's home screen out of sight:
//  1. As soon as Amazon's launcher opens (Home, or leaving an app) it shows Lumen as an overlay
//     window. Overlays aren't held back the way app launches are.
//  2. It opens the Lumen app too, which Fire OS holds back for 5 seconds after Home. When the app
//     has drawn, the overlay steps aside. Same screen, so the swap can't be seen.
//  3. An app picked on the overlay in those 5 seconds would be held back too. So Lumen presses
//     that app's tile on Amazon's launcher, hidden behind the overlay: Amazon's launches aren't held.
public class HomeService extends AccessibilityService {
    static final String AMAZON_HOME = "com.amazon.tv.launcher";
    // Amazon's Appstore. On Fire OS 7 its screens are drawn by Amazon's launcher, so it pauses covering.
    static final String APPSTORE = "com.amazon.venezia";
    static final int SHOWN = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_FULLSCREEN;
    static final int HIDDEN = SHOWN | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;

    // Windows that pop up over whatever is in front without replacing it.
    static final java.util.Set<String> IGNORED = new java.util.HashSet<>(java.util.Arrays.asList(
            "android", "com.android.systemui", "com.amazon.tv.ime"));

    // "Amazon home screen" and "Fire TV settings" in Lumen's settings menu pause all this until
    // Home is pressed or another app opens. Settings can pass through Amazon's launcher, so it doesn't count.
    // Leaving settings for Amazon's home screen ends the pause too.
    static long pausedUntil, ignoreHomeUntil;
    static boolean forSettings, settingsShown;
    static HomeService running;

    WindowManager wm;
    WindowManager.LayoutParams lp;
    HomeScreen overlay;
    boolean added, showing, hideWhenMenusClose, destroyed;
    final Runnable hideNow = this::hide;
    // If Lumen's activity never draws, don't leave a full-screen focusable window over the TV.
    final Runnable stuck = () -> {
        if (!showing) return;
        android.util.Log.w("Lumen", "Lumen did not draw after Home; uncovering the screen");
        hide();
    };

    // Amazon's launcher sends this, unguarded, from its own goHome. It can reach us a little before the
    // launcher's window has drawn, so we cover sooner than the accessibility event alone would let us.
    final BroadcastReceiver homePressed = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            // The launcher sends it when Lumen opens Amazon's home screen, too: that isn't Home.
            if (SystemClock.elapsedRealtime() < ignoreHomeUntil) return;
            pausedUntil = 0;
            cover();
        }
    };

    static void pause(boolean settings) {
        long now = SystemClock.elapsedRealtime();
        pausedUntil = now + 10 * 60 * 1000;
        ignoreHomeUntil = now + 2000;
        forSettings = settings;
        settingsShown = false;
        hideOverlay();
    }

    static boolean isSettingsPackage(String p) {
        return p.startsWith("com.amazon.tv.settings") || p.equals("com.android.settings");
    }

    // Apps that show up during a pause without ending it: settings, and the Appstore behind Amazon's launcher.
    static boolean keepsPause(String p) {
        return isSettingsPackage(p) || p.equals(APPSTORE);
    }

    static boolean paused() {
        return SystemClock.elapsedRealtime() < pausedUntil;
    }

    // The Lumen app is in front and drawn: the overlay can go, unless a menu is open on it.
    static void appShown() {
        HomeWatcher.appShown();
        HomeService s = running;
        if (s == null || !s.showing) return;
        s.overlay.removeCallbacks(s.stuck);
        if (s.overlay.layers.isEmpty()) s.hide();
        else s.hideWhenMenusClose = true;
    }

    static void menusClosed() {
        HomeWatcher.menusClosed();
        HomeService s = running;
        if (s != null && s.hideWhenMenusClose) s.hide();
    }

    static void hideOverlay() {
        HomeWatcher.hideOverlay();
        if (running != null) running.hide();
    }

    @Override
    protected void onServiceConnected() {
        running = this;
        destroyed = false;
        // The overlay stays attached so the first Home is instant, but at 1×1 while it is hidden.
        // A second full-size hardware window is another set of 1080p buffers plus its own copy of
        // the wallpaper texture, which is most of the graphics memory once icons are small.
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        overlay = new HomeScreen(this);
        overlay.setVisibility(View.GONE);
        lp = new WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, HIDDEN, PixelFormat.OPAQUE);
        attach();
        registerReceiver(homePressed, new IntentFilter("com.amazon.tv.launcher.HOME_PRESSED"));
    }

    @Override
    public boolean onUnbind(Intent intent) {
        destroyed = true;
        if (overlay != null) overlay.removeCallbacks(stuck);
        unregisterReceiver(homePressed);
        if (added) wm.removeViewImmediate(overlay);
        added = false;
        running = null;
        return super.onUnbind(intent);
    }

    // Can fail if the service is being turned off and on at that moment; show() tries again.
    boolean attach() {
        if (added) return true;
        try {
            wm.addView(overlay, lp);
            added = true;
        } catch (RuntimeException e) {
            added = false;
        }
        return added;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        CharSequence pkg = e.getPackageName();
        if (pkg == null) return;
        String p = pkg.toString();
        if (p.equals(AMAZON_HOME)) {
            // Fire TV's settings screens live in Amazon's launcher: never cover them.
            String cls = String.valueOf(e.getClassName());
            if (cls.contains("Settings")) {
                if (forSettings) settingsShown = true;
                return;
            }
            if (settingsShown && cls.contains("HomeActivity")) pausedUntil = 0; // Back out of settings
            cover();
        } else if (!IGNORED.contains(p) && !p.equals(getPackageName())) {
            // Fire OS 6's settings is a package of its own, not a screen in Amazon's launcher.
            if (forSettings && isSettingsPackage(p)) settingsShown = true;
            if (!keepsPause(p)) pausedUntil = 0; // another app opened
            if (showing) {
                // Let the app have the remote now, but keep covering until it has drawn its first frame.
                setFocusable(false);
                overlay.postDelayed(hideNow, 600);
            }
        }
    }

    // Amazon's home screen opened. Cover it and bring up the Lumen app.
    void cover() {
        if (destroyed || paused()) return;
        show();
        HomeScreen.closeAllForHome();
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    void show() {
        if (destroyed || overlay == null || !attach()) return;
        overlay.removeCallbacks(hideNow);
        boolean appearing = !showing; // Home again: back to the dock, menus closed
        if (appearing) {
            showing = true;
            hideWhenMenusClose = false;
            span(true); // fullscreen before it is visible, so the first frame isn't a dot
            overlay.setVisibility(View.VISIBLE);
        }
        setFocusable(true);
        overlay.onShown(appearing);
        overlay.removeCallbacks(stuck);
        overlay.postDelayed(stuck, 7000);
    }

    void hide() {
        if (overlay == null || !showing || !added) return;
        overlay.removeCallbacks(hideNow);
        overlay.removeCallbacks(stuck);
        showing = false;
        hideWhenMenusClose = false;
        overlay.setVisibility(View.GONE);
        setFocusable(false);
        span(false);
    }

    void span(boolean full) {
        int w = full ? WindowManager.LayoutParams.MATCH_PARENT : 1;
        int h = full ? WindowManager.LayoutParams.MATCH_PARENT : 1;
        if (lp.width == w && lp.height == h) return;
        lp.width = w;
        lp.height = h;
        try {
            if (added) wm.updateViewLayout(overlay, lp);
        } catch (RuntimeException e) {
            // The window is gone, or the window manager refused the change: the overlay keeps its old
            // size or focus until the next show. Rare, so it is worth a line in the log.
            android.util.Log.w("Lumen", "Could not update the overlay's window: " + e);
        }
    }

    void setFocusable(boolean focusable) {
        int flags = focusable ? SHOWN : HIDDEN;
        if (lp.flags == flags) return;
        lp.flags = flags;
        try {
            if (added) wm.updateViewLayout(overlay, lp);
        } catch (RuntimeException e) {
            // The window is gone, or the window manager refused the change: the overlay keeps its old
            // size or focus until the next show. Rare, so it is worth a line in the log.
            android.util.Log.w("Lumen", "Could not update the overlay's window: " + e);
        }
    }

    // Opens an app by pressing its tile on Amazon's launcher, behind the overlay. Amazon's launcher can
    // start apps right away; Lumen can't for 5 seconds after Home. Amazon's window can take a
    // moment to show up, so this tries for about a second before falling back to a normal launch.
    void launchThroughAmazon(final String label, final Runnable otherwise, final int attempt) {
        if (pressAmazonTile(label)) return;
        if (showing && attempt < 6) overlay.postDelayed(() -> launchThroughAmazon(label, otherwise, attempt + 1), 150);
        else otherwise.run();
    }

    boolean pressAmazonTile(String label) {
        if (!showing || label == null) return false;
        for (AccessibilityWindowInfo w : getWindows()) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || !AMAZON_HOME.contentEquals(root.getPackageName())) continue;
            AccessibilityNodeInfo tile = find(root, label.toLowerCase());
            if (tile != null && tile.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    // A clickable node named like the app ("Hulu" matches "Hulu for Fire TV").
    static AccessibilityNodeInfo find(AccessibilityNodeInfo n, String label) {
        CharSequence d = n.getContentDescription();
        if (n.isClickable() && d != null && d.toString().toLowerCase().startsWith(label)) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null) continue;
            AccessibilityNodeInfo hit = find(c, label);
            if (hit != null) return hit;
        }
        return null;
    }

    @Override
    public void onInterrupt() {}
}
