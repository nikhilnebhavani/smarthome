package com.smarthome.tvbridge;

import android.accessibilityservice.AccessibilityService;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * TV Bridge. Android keeps enabled accessibility services running, so this is a cheap way
 * to have an always-available remote server. It receives window-change, focus and scroll events
 * (see res/xml/accessibility.xml): used to find text boxes, to switch the firmware's mouse mode
 * off, and to draw a focus frame in phone apps (Netflix) that draw no highlight of their own.
 */
public class BridgeService extends AccessibilityService implements WebServer.Handler {

    static final int PORT = 8080;
    private static final long PIN_TTL_MS = 120_000;
    private static final String LIVE_TV_PKG = "com.droidlogic.android.tv";

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Single thread keeps key presses and typed text in order. */
    private final ExecutorService input = Executors.newSingleThreadExecutor();
    private final Instrumentation inst = new Instrumentation();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, byte[]> iconCache = Collections.synchronizedMap(new HashMap<>());

    private WebServer server;
    private SharedPreferences prefs;
    private byte[] pageCache;

    private String pin;
    private long pinExpires;
    private int pinTries;
    private View overlay;

    // ------------------------------------------------------------ lifecycle

    @Override
    protected void onServiceConnected() {
        prefs = getSharedPreferences("bridge", MODE_PRIVATE);
        server = new WebServer(PORT, this);
        server.start();
        // After an update or restart the app in front sends no window event: look it up once.
        main.postDelayed(() -> {
            try {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                if (root != null && root.getPackageName() != null && foreground.isEmpty()) {
                    foreground = root.getPackageName().toString();
                    startWatching();
                    refreshFrame();
                }
            } catch (Exception ignored) { }
        }, 1500);
    }

    // ------------------------------------------------------------ mouse mode auto-off

    /**
     * The firmware turns on its "mouse mode" (sys.keymouse.state=mouse) when Netflix's phone app
     * opens, but often leaves it on afterwards: the arrows then move a pointer and nothing is
     * highlighted. When one of these remote-friendly apps comes to the front in mouse mode,
     * we press the firmware's own toggle key (what the blue button sends) to go back to keys.
     */
    private static final int KEYCODE_KEYMOUSE_SWITCH = 483;
    /** Apps the firmware forces into mouse mode (hard-coded in Task.resumeTopActivityInnerLocked). */
    private static boolean forcesMouse(String pkg) {
        return pkg.startsWith("com.netflix") || pkg.startsWith("com.android.chrome");
    }
    /** Windows that only pop over the app (keyboard, our PIN overlay): they don't change the foreground app. */
    private static boolean isOverlay(String pkg) {
        return pkg.contains("inputmethod") || pkg.equals("com.smarthome.tvbridge") || pkg.equals("android")
                || pkg.equals("com.android.systemui") || pkg.equals("com.example.virtualkey");
    }

    /** True only while the user has asked for the pointer (phone "Pointer" button or the blue key). */
    private volatile boolean pointerWanted;
    private volatile String foreground = "";
    private volatile long lastWindowAt, weToggledAt;
    /** When the remote's blue key (the firmware's pointer toggle) was last really pressed. */
    private volatile long blueAt;
    private final ExecutorService watcher = Executors.newSingleThreadExecutor();
    private volatile boolean watching;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        int type = event.getEventType();
        if (type == AccessibilityEvent.TYPE_VIEW_FOCUSED || type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
            CharSequence ep = event.getPackageName();
            if (ep != null && navApp(ep.toString()) && !navBusy.get()) refreshFrame();
            return;
        }
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cs = event.getPackageName();
        if (cs == null) return;
        String pkg = cs.toString();
        // The pointer's own window and our overlay appear *because of* a switch, so they must not count
        // as the window change that explains it. The keyboard does count: the firmware flips the mode
        // when it opens and closes.
        if (pkg.equals("com.example.virtualkey") || pkg.equals("com.smarthome.tvbridge")) return;
        lastWindowAt = SystemClock.uptimeMillis();
        if (isOverlay(pkg)) { startWatching(); return; }
        boolean appChanged = !pkg.equals(foreground);
        foreground = pkg;
        if (appChanged) pointerWanted = false;   // a new app always starts with normal arrow keys
        startWatching();
        refreshFrame();
    }

    // ------------------------------------------------------------ arrow keys in phone apps

    /**
     * Netflix's phone app can't be driven by a remote: it draws no highlight and most buttons (Play,
     * Search, tabs) can't take focus at all. While it is in front and the pointer is off, we take
     * the arrow and OK keys: arrows move our own white frame to the nearest clickable item in that
     * direction (scrolling rows/the page at the edge), OK clicks the framed item. Other keys (Back,
     * Home, volume, blue) pass through untouched.
     */
    private static boolean navApp(String pkg) { return pkg.startsWith("com.netflix"); }

    private FocusFrame frame;
    /** Firmware mouse mode as last seen by the watcher (no frame while the pointer is on). */
    private volatile boolean mouseOn;
    /** Our selection, in screen coordinates; null = nothing selected yet. */
    private volatile Rect navRect;
    private final ExecutorService nav = Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean navBusy = new java.util.concurrent.atomic.AtomicBoolean();
    /** A key we re-send to the app ourselves: let it through once. */
    private volatile int passKey;
    private volatile long passUntil;
    private final Runnable frameTick = this::frameTick;

    private boolean navActive() {
        if (!navApp(foreground) || mouseOn) return false;
        try {   // on-screen keyboard open (search box): leave the keys to it
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows())
                if (w.getType() == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) return false;
        } catch (Exception ignored) { }
        return true;
    }

    private static boolean isNavKey(int k) {
        return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN || k == KeyEvent.KEYCODE_DPAD_LEFT
                || k == KeyEvent.KEYCODE_DPAD_RIGHT || k == KeyEvent.KEYCODE_DPAD_CENTER
                || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_PROG_BLUE) {
            // The remote's blue key = pointer on/off. The firmware's own blue -> toggle mapping doesn't
            // fire reliably, so we do the toggle (the firmware's key 483) and remember it's the user's wish.
            blueAt = SystemClock.uptimeMillis();
            if (e.getAction() == KeyEvent.ACTION_UP) {
                new Thread(() -> {
                    try { togglePointer(); } catch (Exception ex) { android.util.Log.w("TVBridge", "blue", ex); }
                    startWatching();
                }).start();
            }
            return true;
        }
        if (k == KEYCODE_KEYMOUSE_SWITCH) {   // a remote that sends the toggle directly
            blueAt = SystemClock.uptimeMillis();
            if (e.getAction() == KeyEvent.ACTION_UP) startWatching();
            return false;
        }
        boolean arrow = k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN
                || k == KeyEvent.KEYCODE_DPAD_LEFT || k == KeyEvent.KEYCODE_DPAD_RIGHT;
        boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER
                || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
        if (!arrow && !ok) return false;
        if (k == passKey && SystemClock.uptimeMillis() < passUntil) {
            if (e.getAction() == KeyEvent.ACTION_UP) passKey = 0;
            return false;
        }
        if (!navActive()) return false;
        if (e.getAction() == KeyEvent.ACTION_DOWN && !(e.getRepeatCount() > 0 && navBusy.get())) {
            navBusy.set(true);
            nav.submit(() -> {
                try { navKey(k); } catch (Exception ex) { android.util.Log.w("TVBridge", "nav", ex); }
                finally { navBusy.set(false); }
            });
        }
        return true;
    }

    private int screenW() { return getResources().getDisplayMetrics().widthPixels; }
    private int screenH() { return getResources().getDisplayMetrics().heightPixels; }

    private List<SpatialNav.Target> navTargets() {
        return navTargets(false);
    }

    /** {@code fresh}: drop Android's cached copy of the screen first (positions go stale after a scroll). */
    private List<SpatialNav.Target> navTargets(boolean fresh) {
        if (fresh && Build.VERSION.SDK_INT >= 33) { try { clearCache(); } catch (Exception ignored) { } }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || root.getPackageName() == null || !navApp(root.getPackageName().toString()))
            return Collections.emptyList();
        return SpatialNav.targets(root, screenW(), screenH());
    }

    /** The target at our selection: same box, else the one nearest to it. */
    private SpatialNav.Target current(List<SpatialNav.Target> all) {
        Rect sel = navRect;
        if (sel == null) return null;
        SpatialNav.Target best = null;
        long bd = Long.MAX_VALUE;
        for (SpatialNav.Target t : all) {
            if (SpatialNav.isFullScreen(t.r, screenW(), screenH())) continue;
            long dx = t.r.centerX() - sel.centerX(), dy = t.r.centerY() - sel.centerY();
            long d = dx * dx + dy * dy;
            if (d < bd) { bd = d; best = t; }
        }
        return best;
    }

    private void select(SpatialNav.Target t) {
        navRect = t == null ? null : new Rect(t.r);
        Rect r = navRect;
        main.post(() -> {
            if (frame == null) frame = new FocusFrame(this);
            if (r == null || !navApp(foreground) || mouseOn) frame.hide(); else frame.moveTo(r);
        });
    }

    /** Part of the item is cut off at the screen edge (or hidden under Netflix's bottom bar). */
    private boolean clipped(SpatialNav.Target t, Rect from, int key) {
        int w = screenW(), h = screenH();
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_DOWN:  return t.r.bottom > h - 70 || t.r.height() < from.height() * 0.6f;
            case KeyEvent.KEYCODE_DPAD_UP:    return t.r.top < 100 || t.r.height() < from.height() * 0.6f;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return t.r.right >= w - 2 || t.r.width() < from.width() * 0.6f;
            case KeyEvent.KEYCODE_DPAD_LEFT:  return t.r.left <= 2 || t.r.width() < from.width() * 0.6f;
        }
        return false;
    }

    private volatile long lastNavKeyAt;

    private void navKey(int k) {
        lastNavKeyAt = SystemClock.uptimeMillis();
        List<SpatialNav.Target> all = navTargets(true);
        int w = screenW(), h = screenH();
        SpatialNav.Target cur = current(all);
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            SpatialNav.Target t = cur;
            if (t == null) for (SpatialNav.Target x : all) if (SpatialNav.isFullScreen(x.r, w, h)) t = x;  // player: show controls
            if (t == null || !t.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { pass(k); return; }
            navRect = null;   // the screen usually changes: pick again once it has settled
            main.post(() -> { if (frame != null) frame.hide(); });
            revalidateLater(900);
            return;
        }
        if (cur == null) { select(SpatialNav.first(all, w, h)); return; }
        SpatialNav.Target nx = SpatialNav.next(all, cur.r, k, w, h);
        boolean fwd = SpatialNav.forward(k);
        // The list the current item lives in, for this direction (the page for Up/Down, its row for
        // Left/Right), and whether it can still scroll that way.
        // From a fixed bar (Netflix's top/bottom bars) into the page: scroll the target's page.
        SpatialNav.Target base = cur.page == null && nx != null && nx.page != null ? nx : cur;
        AccessibilityNodeInfo sc = SpatialNav.scroller(base, k);
        boolean canScroll = sc != null && SpatialNav.canScroll(sc, fwd);
        boolean inList = nx != null && sc != null && SpatialNav.sameList(nx, base, k);
        android.util.Log.d("TVBridge", "key " + k + " cur=" + cur.r + " next=" + (nx == null ? null : nx.r)
                + " list=" + (sc != null) + " canScroll=" + canScroll + " inList=" + inList
                + " page=" + cur.pageR + " row=" + cur.rowR + " nxPage=" + (nx == null ? null : nx.pageR));
        // Move straight there when it's a fully shown item of the same list, or when the list has
        // nothing more that way (only then jump to fixed bars such as Netflix's bottom tabs).
        if (nx != null && (!canScroll || (inList && !clipped(nx, cur.r, k)))) { select(nx); return; }
        if (!canScroll) return;   // edge of the screen, nothing to scroll
        if (inList) {
            // Ask the app to bring that item fully into view (a small, smooth scroll).
            Rect before = new Rect(nx.r);
            nx.node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.getId());
            SystemClock.sleep(350);
            Rect after = new Rect();
            if (nx.node.refresh()) nx.node.getBoundsInScreen(after);
            boolean grew = after.height() > before.height() + 8 || after.width() > before.width() + 8;
            if (!after.isEmpty() && (grew || !clipped(new SpatialNav.Target(nx.node, after), cur.r, k))) {
                select(new SpatialNav.Target(nx.node, after));
                return;
            }
            // Up: Netflix's list runs under its see-through top bar, so the row above may already be
            // "fully shown" as far as the list knows. Take it rather than jumping a whole page.
            if (k == KeyEvent.KEYCODE_DPAD_UP && !after.isEmpty() && after.height() > 40) {
                select(new SpatialNav.Target(nx.node, after));
                return;
            }
        }
        // Otherwise scroll the list a step and pick again from where the current item moved to,
        // preferring items of the same list.
        sc.performAction(fwd ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        // Wait for the scroll animation to finish, then work out how far the list moved, using the
        // current item or, if it scrolled off screen, the item we were heading to.
        List<SpatialNav.Target> beforeScroll = all;
        Rect from = settledAfterScroll(cur, nx, k);
        all = navTargets(true);
        // Netflix reuses poster tiles while scrolling, so the tile we followed may now show another
        // title. Measure the real distance moved from poster titles instead, when we can.
        Integer moved = SpatialNav.distanceMoved(beforeScroll, all, k);
        if (moved != null) {
            from = new Rect(cur.r);
            if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) from.offset(0, moved);
            else from.offset(moved, 0);
        }
        android.util.Log.d("TVBridge", "scrolled; moved=" + moved + " from=" + from);
        List<SpatialNav.Target> same = new ArrayList<>(), shown = new ArrayList<>();
        for (SpatialNav.Target t : all) {
            if (!SpatialNav.sameList(t, base, k)) continue;
            same.add(t);
            if (!clipped(t, from, k)) shown.add(t);   // not half-hidden under the top/bottom bars
        }
        SpatialNav.Target again = SpatialNav.next(shown, from, k, w, h);
        if (again == null) again = SpatialNav.next(same, from, k, w, h);
        if (again == null) again = SpatialNav.next(all, from, k, w, h);
        if (again != null) select(again);
        else { navRect = from; select(current(all)); }
    }

    /**
     * Where the current item is after a scroll (possibly off screen). Waits up to ~1.2 s for the
     * animation to stop. Bounds of an item partly off screen are cut at the edge, so the side
     * facing away from the scroll is used to measure the distance moved.
     */
    private Rect settledAfterScroll(SpatialNav.Target cur, SpatialNav.Target nx, int k) {
        Rect now = new Rect(), prev = new Rect();
        SpatialNav.Target probe = cur;
        for (int i = 0; i < 8; i++) {
            SystemClock.sleep(150);
            now.setEmpty();
            if (cur.node.refresh()) cur.node.getBoundsInScreen(now);
            probe = cur;
            if (now.isEmpty() && nx != null) {
                if (nx.node.refresh()) nx.node.getBoundsInScreen(now);
                probe = nx;
            }
            if (i > 0 && now.equals(prev)) break;
            prev.set(now);
        }
        if (now.isEmpty()) return new Rect(cur.r);
        if (probe == cur && now.height() >= cur.r.height() - 2 && now.width() >= cur.r.width() - 2) return now;
        int dx = 0, dy = 0;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:    dy = now.bottom - probe.r.bottom; break;   // list moved down
            case KeyEvent.KEYCODE_DPAD_DOWN:  dy = now.top - probe.r.top; break;         // list moved up
            case KeyEvent.KEYCODE_DPAD_LEFT:  dx = now.right - probe.r.right; break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: dx = now.left - probe.r.left; break;
        }
        Rect r = new Rect(cur.r);
        r.offset(dx, dy);
        return r;
    }

    /**
     * Scrolls the page by a slow one-finger drag of {@code dy} pixels (positive = content moves up),
     * ending with a short hold so the list doesn't fling. Blocks until done; false if not possible.
     */
    /** Re-send a key to the app (we had nothing to do with it). */
    private void pass(int k) {
        passKey = k;
        passUntil = SystemClock.uptimeMillis() + 1500;
        input.submit(() -> injectKey(k, false));
    }

    private void refreshFrame() { revalidateLater(250); }

    private void revalidateLater(long ms) {
        main.removeCallbacks(frameTick);
        main.postDelayed(frameTick, ms);
    }

    /** Keep the frame on a real item: after screen changes and every 1.5 s while Netflix is in front. */
    private void frameTick() {
        main.removeCallbacks(frameTick);
        if (!navApp(foreground) || mouseOn) {
            if (frame != null) frame.hide();
            return;
        }
        if (!navBusy.get()) {
            nav.submit(() -> {
                if (navBusy.get()) return;
                List<SpatialNav.Target> all = navTargets();
                // Shortly after a new screen (and before any key press) the page is still filling in:
                // keep choosing the best start item rather than sticking to an early one.
                long t0 = SystemClock.uptimeMillis();
                boolean fresh = lastWindowAt > lastNavKeyAt && t0 - lastWindowAt < 6000;
                SpatialNav.Target t = navRect == null || fresh ? SpatialNav.first(all, screenW(), screenH()) : current(all);
                select(t);
            });
        }
        main.postDelayed(frameTick, 1500);
    }

    private void setMouseOn(boolean on) {
        if (mouseOn == on) return;
        mouseOn = on;
        refreshFrame();
    }

    /**
     * Polls the firmware's mouse state once a second while an app that the firmware forces into
     * mouse mode is in front, and a few times after any app change. The firmware's own switches
     * happen right after a window change; a switch with no window change nearby is the user
     * pressing the blue key, and is respected.
     */
    private void startWatching() {
        if (watching) return;
        watching = true;
        watcher.submit(() -> {
            String last = getProp("sys.keymouse.state");
            setMouseOn("mouse".equals(last));
            int quietPolls = 0;
            try {
                while (quietPolls < 4 || forcesMouse(foreground)) {
                    SystemClock.sleep(quietPolls == 0 ? 400 : 1000);
                    String now = getProp("sys.keymouse.state");
                    long t = SystemClock.uptimeMillis();
                    boolean byUs = t - weToggledAt < 2500;
                    boolean byUser = t - blueAt < 3000;
                    if (!now.equals(last) && !byUs) {
                        // The state changed and we didn't do it. Only a real blue-key press counts as
                        // the user's wish; any other switch to mouse is the firmware (e.g. Netflix opening).
                        if (byUser) pointerWanted = "mouse".equals(now);
                        else if ("key".equals(now)) pointerWanted = false;
                    }
                    if ("mouse".equals(now) && !pointerWanted && !byUs && !byUser) {
                        weToggledAt = t;
                        input.submit(() -> injectKey(KEYCODE_KEYMOUSE_SWITCH, false));
                        now = "key";
                    }
                    setMouseOn("mouse".equals(now));
                    last = now;
                    quietPolls = SystemClock.uptimeMillis() - lastWindowAt > 3000 ? quietPolls + 1 : 0;
                }
            } finally {
                watching = false;
            }
        });
    }

    /** Phone "Pointer" button: toggles the firmware's mouse mode and remembers that the user wants it. */
    private JSONObject togglePointer() throws Exception {
        boolean on = !"mouse".equals(getProp("sys.keymouse.state"));
        pointerWanted = on;
        weToggledAt = SystemClock.uptimeMillis();
        boolean done = input.submit(() -> injectKey(KEYCODE_KEYMOUSE_SWITCH, false)).get(4, TimeUnit.SECONDS);
        if (!done) return new JSONObject().put("ok", false).put("error", "TV did not accept the key");
        SystemClock.sleep(300);
        boolean now = "mouse".equals(getProp("sys.keymouse.state"));
        setMouseOn(now);
        return new JSONObject().put("ok", true).put("pointer", now);
    }

    private static String getProp(String name) {
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"/system/bin/getprop", name});
            try (InputStream in = p.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[64];
                for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                return out.toString("UTF-8").trim();
            } finally {
                p.destroy();
            }
        } catch (Exception e) {
            return "";
        }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        if (server != null) server.stop();
        input.shutdownNow();
        watcher.shutdownNow();
        nav.shutdownNow();
        main.post(this::hideOverlayNow);
        main.post(() -> {
            main.removeCallbacks(frameTick);
            if (frame != null) frame.remove();
        });
        super.onDestroy();
    }

    // ------------------------------------------------------------ routing

    @Override
    public WebServer.Response handle(WebServer.Request r) throws Exception {
        String p = r.path;
        boolean post = "POST".equals(r.method);

        if (!post && (p.equals("/") || p.equals("/index.html"))) {
            if (pageCache == null) pageCache = asset("index.html");
            return new WebServer.Response(200, "text/html; charset=utf-8", pageCache);
        }
        if (!post && p.equals("/manifest.webmanifest")) return new WebServer.Response(200, "application/manifest+json", asset("manifest.webmanifest"));
        if (!post && p.equals("/icon.png")) return new WebServer.Response(200, "image/png", asset("icon.png"));
        if (!post && p.equals("/brand.png")) return new WebServer.Response(200, "image/png", asset("brand.png"));
        if (!post && p.equals("/bg.jpg")) return new WebServer.Response(200, "image/jpeg", asset("bg.jpg"));

        if (post && p.equals("/api/pair/start")) { startPairing(); return ok(); }
        if (post && p.equals("/api/pair")) return pair(r.json().optString("pin"));
        if (!authorized(r)) return WebServer.Response.json(401, WebServer.err("not paired"));

        switch (p) {
            case "/api/status": return WebServer.Response.json(200, status());
            case "/api/key": {
                JSONObject b = r.json();
                int code = b.optInt("code", -1);
                if (code <= 0 || code > 400) return WebServer.Response.json(400, WebServer.err("bad key"));
                boolean longPress = b.optBoolean("long");
                // Reply only after the key has really been pressed on the TV, so the phone's
                // "Sent" tick means it happened (not just that the request arrived).
                long t0 = SystemClock.uptimeMillis();
                if (!longPress && isNavKey(code) && navActive()) {
                    // Keys we inject don't pass through onKeyEvent, so steer Netflix here directly.
                    nav.submit(() -> navKey(code)).get(4, TimeUnit.SECONDS);
                    return WebServer.Response.json(200, new JSONObject().put("ok", true).put("ms", SystemClock.uptimeMillis() - t0));
                }
                Future<Boolean> f = input.submit(() -> injectKey(code, longPress));
                boolean done = f.get(4, TimeUnit.SECONDS);
                if (!done) return WebServer.Response.json(500, WebServer.err("TV did not accept the key"));
                return WebServer.Response.json(200, new JSONObject().put("ok", true).put("ms", SystemClock.uptimeMillis() - t0));
            }
            case "/api/text": {
                JSONObject b = r.json();
                String text = b.optString("text", "");
                boolean enter = b.optBoolean("enter");
                Future<String> f = input.submit(() -> typeText(text, enter));
                String how = f.get(5, TimeUnit.SECONDS);
                if ("unsupported".equals(how)) return WebServer.Response.json(200, new JSONObject().put("ok", false).put("error", "Select a text box on the TV first"));
                return WebServer.Response.json(200, new JSONObject().put("ok", true).put("via", how));
            }
            case "/api/clear": {
                Future<Boolean> f = input.submit(this::clearField);
                return WebServer.Response.json(200, new JSONObject().put("ok", f.get(5, TimeUnit.SECONDS)));
            }
            case "/api/apps": return WebServer.Response.json(200, apps());
            case "/api/icon": {
                byte[] png = iconPng(r.query.get("pkg"));
                return png == null ? WebServer.Response.json(404, WebServer.err("no icon")) : new WebServer.Response(200, "image/png", png);
            }
            case "/api/launch": return launch(r.json().optString("pkg"));
            case "/api/inputs": return WebServer.Response.json(200, inputs());
            case "/api/input": return openInput(r.json().optString("id"));
            case "/api/freeram": return WebServer.Response.json(200, freeRam());
            case "/api/pointer": return WebServer.Response.json(200, togglePointer());
            case "/api/unpair": {
                Set<String> t = new HashSet<>(prefs.getStringSet("tokens", Collections.emptySet()));
                t.remove(token(r));
                prefs.edit().putStringSet("tokens", t).apply();
                return ok();
            }
            default: return WebServer.Response.json(404, WebServer.err("not found"));
        }
    }

    private static WebServer.Response ok() throws Exception {
        return WebServer.Response.json(200, new JSONObject().put("ok", true));
    }

    // ------------------------------------------------------------ pairing

    private static String token(WebServer.Request r) {
        String t = r.headers.get("x-token");
        return t != null ? t : r.query.get("t");
    }

    private boolean authorized(WebServer.Request r) {
        String t = token(r);
        return t != null && !t.isEmpty() && prefs.getStringSet("tokens", Collections.emptySet()).contains(t);
    }

    private synchronized void startPairing() {
        pin = String.format(Locale.ROOT, "%04d", random.nextInt(10000));
        pinExpires = System.currentTimeMillis() + PIN_TTL_MS;
        pinTries = 0;
        final String shown = pin;
        main.post(() -> showOverlay(shown));
        main.postDelayed(() -> { if (System.currentTimeMillis() >= pinExpires) hideOverlayNow(); }, PIN_TTL_MS + 500);
    }

    private synchronized WebServer.Response pair(String given) throws Exception {
        if (pin == null || System.currentTimeMillis() > pinExpires) {
            return WebServer.Response.json(403, WebServer.err("Code expired. Tap Pair again."));
        }
        if (!pin.equals(given)) {
            if (++pinTries >= 5) { pin = null; main.post(this::hideOverlayNow); }
            return WebServer.Response.json(403, WebServer.err("Wrong code"));
        }
        byte[] b = new byte[16];
        random.nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.ROOT, "%02x", x));
        String token = sb.toString();
        Set<String> tokens = new HashSet<>(prefs.getStringSet("tokens", Collections.emptySet()));
        tokens.add(token);
        prefs.edit().putStringSet("tokens", tokens).apply();
        pin = null;
        main.post(this::hideOverlayNow);
        return WebServer.Response.json(200, new JSONObject().put("ok", true).put("token", token));
    }

    /** Big pairing code in the middle of the TV screen (accessibility overlay, no extra permission). */
    private void showOverlay(String code) {
        hideOverlayNow();
        float d = getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        int pad = (int) (32 * d);
        box.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0000000);
        bg.setCornerRadius(20 * d);
        bg.setStroke((int) (2 * d), 0xFFFFFFFF);
        box.setBackground(bg);
        box.addView(label("Phone remote pairing code", 22, 0xFFA6A6A6, false));
        TextView big = label(code, 72, Color.WHITE, true);
        big.setLetterSpacing(0.25f);
        box.addView(big);
        box.addView(label("Enter this code on your phone", 16, 0xFFA6A6A6, false));

        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.CENTER;
        try {
            getSystemService(WindowManager.class).addView(box, lp);
            overlay = box;
        } catch (Exception ignored) { }
    }

    private TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return t;
    }

    private void hideOverlayNow() {
        if (overlay != null) {
            try { getSystemService(WindowManager.class).removeView(overlay); } catch (Exception ignored) { }
            overlay = null;
        }
    }

    // ------------------------------------------------------------ keys & text

    private boolean injectKey(int code, boolean longPress) {
        try {
            if (!longPress) {
                inst.sendKeyDownUpSync(code);
                return true;
            }
            long down = SystemClock.uptimeMillis();
            KeyEvent ev = new KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0);
            inst.sendKeySync(ev);
            SystemClock.sleep(600);
            inst.sendKeySync(KeyEvent.changeTimeRepeat(ev, SystemClock.uptimeMillis(), 1, KeyEvent.FLAG_LONG_PRESS));
            inst.sendKeySync(new KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0));
            return true;
        } catch (Exception e) {
            return false;   // e.g. SecurityException if not signed with the platform key
        }
    }

    /**
     * Puts text into the focused text box. Prefers setting the field directly (works for any
     * language); falls back to typing key presses for apps with custom keyboards (ASCII only).
     */
    /** The focused editable field, searching the active window if Android's quick lookup misses it. */
    private AccessibilityNodeInfo focusedEditable() {
        AccessibilityNodeInfo f = findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (f != null && f.isEditable()) return f;
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        AccessibilityNodeInfo firstEditable = null;
        java.util.ArrayDeque<AccessibilityNodeInfo> queue = new java.util.ArrayDeque<>();
        queue.add(root);
        int visited = 0;
        while (!queue.isEmpty() && visited++ < 600) {
            AccessibilityNodeInfo n = queue.poll();
            if (n.isEditable()) {
                if (n.isFocused()) return n;
                if (firstEditable == null && n.isVisibleToUser()) firstEditable = n;
            }
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) queue.add(c);
            }
        }
        return firstEditable;
    }

    private String typeText(String text, boolean enter) {
        String via = null;
        AccessibilityNodeInfo f = focusedEditable();
        if (f != null && f.isEditable()) {
            CharSequence cur = f.isShowingHintText() ? "" : f.getText();
            String next = (cur == null ? "" : cur.toString()) + text;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, next);
            if (f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                Bundle sel = new Bundle();
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, next.length());
                sel.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, next.length());
                f.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel);
                via = "field";
            }
        }
        if (via == null && !text.isEmpty()) {
            KeyEvent[] events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray());
            if (events == null) return "unsupported";
            try {
                for (KeyEvent e : events) inst.sendKeySync(e);
            } catch (Exception e) {
                return "unsupported";
            }
            via = "keys";
        }
        if (enter) {
            try { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER); } catch (Exception ignored) { }
        }
        return via == null ? "enter" : via;
    }

    private boolean clearField() {
        AccessibilityNodeInfo f = focusedEditable();
        if (f != null && f.isEditable()) {
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "");
            if (f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true;
        }
        try {
            for (int i = 0; i < 40; i++) inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DEL);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ apps & inputs

    private JSONArray apps() throws Exception {
        PackageManager pm = getPackageManager();
        Map<String, String> found = new LinkedHashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = ri.activityInfo.packageName;
                if (!found.containsKey(pkg) && !pkg.equals(getPackageName())) found.put(pkg, String.valueOf(ri.loadLabel(pm)));
            }
        }
        List<Map.Entry<String, String>> list = new ArrayList<>(found.entrySet());
        Collections.sort(list, (a, b) -> a.getValue().compareToIgnoreCase(b.getValue()));
        JSONArray out = new JSONArray();
        for (Map.Entry<String, String> e : list) out.put(new JSONObject().put("pkg", e.getKey()).put("label", e.getValue()));
        return out;
    }

    private byte[] iconPng(String pkg) {
        if (pkg == null) return null;
        byte[] cached = iconCache.get(pkg);
        if (cached != null) return cached;
        try {
            Drawable d = getPackageManager().getApplicationIcon(pkg);
            int size = 96;
            Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, size, size);
            d.draw(c);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            bmp.recycle();
            byte[] png = out.toByteArray();
            iconCache.put(pkg, png);
            return png;
        } catch (Exception e) {
            return null;
        }
    }

    private WebServer.Response launch(String pkg) throws Exception {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return WebServer.Response.json(404, WebServer.err("app not found"));
        return startOnMain(i);
    }

    private WebServer.Response startOnMain(Intent i) throws Exception {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        main.post(() -> {
            try { startActivity(i); } catch (Exception ignored) { }
        });
        return ok();
    }

    private JSONArray inputs() throws Exception {
        JSONArray out = new JSONArray();
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        if (tim == null) return out;
        boolean live = false;
        for (TvInputInfo info : tim.getTvInputList()) {
            if (info.isHidden(this)) continue;
            if (!info.isPassthroughInput()) {
                live = true;
                continue;
            }
            CharSequence custom = info.loadCustomLabel(this);
            String label = String.valueOf(!TextUtils.isEmpty(custom) ? custom : info.loadLabel(this));
            boolean connected = false;
            try { connected = tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED; } catch (Exception ignored) { }
            out.put(new JSONObject().put("id", info.getId()).put("label", label).put("connected", connected));
        }
        if (live && getPackageManager().getLaunchIntentForPackage(LIVE_TV_PKG) != null) {
            out.put(new JSONObject().put("id", "live").put("label", "Live TV").put("connected", true));
        }
        return out;
    }

    private WebServer.Response openInput(String id) throws Exception {
        if ("live".equals(id)) {
            Intent i = getPackageManager().getLaunchIntentForPackage(LIVE_TV_PKG);
            if (i == null) return WebServer.Response.json(404, WebServer.err("no live TV"));
            return startOnMain(i);
        }
        if (id == null || id.isEmpty()) return WebServer.Response.json(400, WebServer.err("bad input"));
        return startOnMain(new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(id)));
    }

    // ------------------------------------------------------------ memory

    private JSONObject status() throws Exception {
        ActivityManager.MemoryInfo mi = memInfo();
        return new JSONObject().put("ok", true)
                .put("freeMb", freeMb()).put("totalMb", mi.totalMem >> 20)
                .put("model", Build.MODEL).put("android", Build.VERSION.RELEASE)
                .put("pointer", "mouse".equals(getProp("sys.keymouse.state")));
    }

    /** Kernel MemAvailable; ActivityManager's availMem counts locked page cache as free. */
    private long freeMb() {
        long kb = MemInfo.availableKb();
        return kb > 0 ? kb >> 10 : memInfo().availMem >> 20;
    }

    private ActivityManager.MemoryInfo memInfo() {
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        getSystemService(ActivityManager.class).getMemoryInfo(mi);
        return mi;
    }

    /** Closes apps that are only cached in the background; Android never kills the visible app this way. */
    private JSONObject freeRam() throws Exception {
        ActivityManager am = getSystemService(ActivityManager.class);
        long before = freeMb();
        for (ApplicationInfo ai : getPackageManager().getInstalledApplications(0)) {
            if (!ai.packageName.equals(getPackageName())) am.killBackgroundProcesses(ai.packageName);
        }
        SystemClock.sleep(1500);
        long after = freeMb();
        return new JSONObject().put("ok", true).put("freedMb", Math.max(0, after - before)).put("freeMb", after);
    }

    // ------------------------------------------------------------ helpers

    private byte[] asset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
