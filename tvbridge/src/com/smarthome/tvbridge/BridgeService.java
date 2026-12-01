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
 * to have an always-available remote server. It only receives window-change events
 * (see res/xml/accessibility.xml): used to find text boxes and to switch the firmware's
 * mouse mode off when a remote-friendly app comes to the front.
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
    private final ExecutorService watcher = Executors.newSingleThreadExecutor();
    private volatile boolean watching;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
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
            int quietPolls = 0;
            try {
                while (quietPolls < 4 || forcesMouse(foreground)) {
                    SystemClock.sleep(quietPolls == 0 ? 400 : 1000);
                    String now = getProp("sys.keymouse.state");
                    long t = SystemClock.uptimeMillis();
                    boolean byUs = t - weToggledAt < 2500;
                    boolean nearWindow = t - lastWindowAt < 2500;
                    if (!now.equals(last) && !byUs) {
                        // The state changed and we didn't do it.
                        if ("mouse".equals(now) && !nearWindow) pointerWanted = true;   // blue key
                        if ("key".equals(now)) pointerWanted = false;
                    }
                    if ("mouse".equals(now) && !pointerWanted && !byUs) {
                        weToggledAt = t;
                        input.submit(() -> injectKey(KEYCODE_KEYMOUSE_SWITCH, false));
                        now = "key";
                    }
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
        return new JSONObject().put("ok", true).put("pointer", "mouse".equals(getProp("sys.keymouse.state")));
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
        main.post(this::hideOverlayNow);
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
