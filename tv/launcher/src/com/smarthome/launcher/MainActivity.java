package com.smarthome.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Nebhavani's TV home screen ("Direction B · Minimal").
 *
 * One screen, no scrolling: clock header, Most used (sorted by real usage), Inputs,
 * an "All apps" entry (full grid with move/hide/uninstall), and Quick settings.
 * Monochrome UI; app logos keep their colours and the focused app glows in its own colour.
 * Animations run only on focus changes and once on first open. Plain framework views (no
 * AndroidX) to keep RAM low on a 512 MB TV.
 */
public class MainActivity extends Activity {

    // Sizes in dp (the TV renders at 1280x720, density 1)
    private static final int SIDE = 40, CARD_W = 182, APP_H = 104, INPUT_H = 88, QUICK_H = 96;
    private static final int GLOW = 6, MOST_USED = 5, ALL_COLS = 6;
    // Palette: black & white only (app logos keep their own colours)
    private static final int TEXT = 0xFFF5F5F5, MUTED = 0xFF9A9A9A, CARD = 0xFF151515, CARD_LIT = 0xFF242424,
            PILL = 0x1FFFFFFF;

    private static final String LIVE_TV_PKG = "com.droidlogic.android.tv";
    private static final String TV_SETTINGS = "com.android.tv.settings";
    /** Preferred order for apps that have not been used yet. Matched as substrings of the package. */
    private static final String[] FAVOURITES = {"youtube", "netflix", "amazonvideo", "hotstar", "xstream",
            "smarttube", "videomanager"};
    /** System helpers that never belong in "Most used" (they still show in All apps). */
    private static final String[] NOT_FAVOURITE = {"com.android.inputmethod", "com.droidlogic", "com.example.",
            "de.szalkowski", "com.android.tv.settings", "com.android.settings", "com.stellamore", "zeasn",
            "com.android.documentsui", "com.android.quicksearchbox", "com.aurora.store"};

    /** Parts of the TV system that are reached elsewhere (Quick settings, Inputs) or not meant to be
     *  opened. Hidden from Most used and All apps; All apps has a "System apps" toggle to show them. */
    private static final String[] SYSTEM_APPS = {"com.android.inputmethod", "com.droidlogic", "com.example.",
            "com.android.tv.settings", "com.android.settings", "com.stellamore", "de.szalkowski", "zeasn",
            "com.android.documentsui", "com.android.quicksearchbox"};

    private boolean showSystem = false;
    private SharedPreferences prefs;
    private PackageManager pm;
    private FrameLayout root;
    private LinearLayout home, mostRow, inputsRow, quickRow;
    private TextView greeting, netText, ramText, inputsTitle;
    private ImageView netIcon;
    private View allAppsButton;
    private FrameLayout allAppsPage;
    private GridLayout allGrid;
    private boolean showHidden = false, entranceDone = false;
    private final List<View> sections = new ArrayList<>();
    private final List<App> allApps = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver pkgReceiver;
    private ConnectivityManager.NetworkCallback netCallback;

    // Named classes and lambdas only: this d8 version crashes on anonymous inner classes from javac 21.
    private final Runnable ramTick = this::tickRam;

    private void tickRam() {
        updateRam();
        handler.postDelayed(ramTick, 5000);
    }

    /** Reloads apps when they are installed, removed or updated. */
    private class PackageReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    }

    /** Keeps the network pill current. */
    private class NetCallback extends ConnectivityManager.NetworkCallback {
        @Override public void onAvailable(Network n) { runOnUiThread(MainActivity.this::updateNet); }
        @Override public void onLost(Network n) { runOnUiThread(MainActivity.this::updateNet); }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { runOnUiThread(MainActivity.this::updateNet); }
    }

    static class App {
        String pkg, label;
        ComponentName comp;
        Drawable banner, icon;
        int accent;
        boolean leanback;
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("launcher", MODE_PRIVATE);
        pm = getPackageManager();
        setContentView(buildUi());
        loadApps();
        loadInputs();
        buildQuickRow();
        registerPackageReceiver();
        registerNetwork();
        focusFirst();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ramTick);
        handler.post(ramTick);
        greeting.setText(greetingText());
        renderMostUsed();            // usage may have changed while another app was open
        loadInputs();
        updateNet();
        View f = getCurrentFocus();
        if (f == null || !f.isAttachedToWindow()) focusFirst();
        if (!entranceDone) playEntrance();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(ramTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(netCallback); } catch (Exception ignored) { }
    }

    /** Home pressed while already home: close All apps and go back to the first tile. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeAllApps(false);
        focusFirst();
    }

    @Override
    public void onBackPressed() {
        if (allAppsPage.getVisibility() == View.VISIBLE) closeAllApps(true);
        else focusFirst();   // a launcher never closes
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            View f = getCurrentFocus();
            if (f != null && f.isLongClickable()) {
                f.performLongClick();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------------------------------------------------------- layout

    private View buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundResource(R.drawable.home_bg);

        home = new LinearLayout(this);
        home.setOrientation(LinearLayout.VERTICAL);
        home.setPadding(dp(SIDE), dp(16), dp(SIDE), dp(16));
        home.setClipChildren(false);
        home.setClipToPadding(false);
        root.addView(home, new FrameLayout.LayoutParams(-1, -1));

        home.addView(buildHeader());
        sectionTitle(home, "Most used");
        mostRow = row(home);
        inputsTitle = sectionTitle(home, "Inputs");
        inputsRow = row(home);
        sectionTitle(home, "Quick settings");
        quickRow = panel(home);

        root.addView(buildAllAppsPage(), new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        header.setPadding(dp(GLOW), 0, dp(GLOW), dp(2));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        ImageView brand = new ImageView(this);
        brand.setImageResource(R.drawable.brand);
        brand.setAdjustViewBounds(true);
        left.addView(brand, new LinearLayout.LayoutParams(-2, dp(33)));
        greeting = text("", 30, TEXT, "sans-serif-medium");
        greeting.setPadding(0, dp(2), 0, 0);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        styleText(time, 80, TEXT, "sans-serif-thin");
        time.setIncludeFontPadding(false);
        time.setPadding(0, dp(2), 0, 0);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        styleText(date, 19, TEXT, "sans-serif");
        left.addView(greeting);
        left.addView(time);
        left.addView(date);
        header.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setPadding(0, dp(4), 0, 0);
        LinearLayout net = pill();
        netIcon = new ImageView(this);
        netIcon.setImageTintList(ColorStateList.valueOf(TEXT));
        net.addView(netIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        netText = text("", 16, TEXT, "sans-serif-medium");
        netText.setPadding(dp(10), 0, 0, 0);
        net.addView(netText);
        pills.addView(net);
        LinearLayout ram = pill();
        ImageView ramIcon = new ImageView(this);
        ramIcon.setImageResource(R.drawable.ic_storage);
        ramIcon.setImageTintList(ColorStateList.valueOf(TEXT));
        ram.addView(ramIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        ramText = text("", 16, TEXT, "sans-serif-medium");
        ramText.setPadding(dp(10), 0, 0, 0);
        ram.addView(ramText);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
        rl.setMarginStart(dp(12));
        pills.addView(ram, rl);
        header.addView(pills);
        sections.add(header);
        return header;
    }

    private LinearLayout pill() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(18), dp(10), dp(20), dp(10));
        p.setBackground(rounded(PILL, 24));
        return p;
    }

    private TextView sectionTitle(LinearLayout parent, String t) {
        TextView tv = text(t, 22, TEXT, "sans-serif-medium");
        tv.setPadding(dp(GLOW), dp(12), 0, dp(0));
        parent.addView(tv);
        sections.add(tv);
        return tv;
    }

    /** One long rounded panel; its segments are added by buildQuickRow(). */
    private LinearLayout panel(LinearLayout parent) {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE6141414);
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), 0xFF2C2C2C);
        p.setBackground(bg);
        p.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(QUICK_H));
        lp.setMargins(dp(GLOW), dp(8), dp(GLOW), 0);
        parent.addView(p, lp);
        sections.add(p);
        return p;
    }

    /** A focusable segment of the Quick settings panel; white outline and lift when focused. */
    private void segment(int iconRes, String label, View.OnClickListener click) {
        if (quickRow.getChildCount() > 0) {
            View div = new View(this);
            div.setBackgroundColor(0xFF2E2E2E);
            quickRow.addView(div, new LinearLayout.LayoutParams(dp(1), dp(46)));
        }
        FrameLayout seg = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(0x00000000);
        seg.setBackground(bg);
        seg.setFocusable(true);
        seg.setClickable(true);
        seg.setDefaultFocusHighlightEnabled(false);   // no grey system square behind our outline
        seg.addView(iconContent(iconRes, label, 30, 18), new FrameLayout.LayoutParams(-1, -1));
        seg.setOnClickListener(click);
        seg.setOnFocusChangeListener((v, focused) -> {
            bg.setColor(focused ? 0xFF2A2A2A : 0x00000000);
            bg.setStroke(focused ? dp(3) : 0, Color.WHITE);
            v.animate().scaleX(focused ? 1.04f : 1f).scaleY(focused ? 1.04f : 1f).setDuration(150).start();
        });
        quickRow.addView(seg, new LinearLayout.LayoutParams(0, -1, 1f));
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        sections.add(r);
        return r;
    }

    // ---------------------------------------------------------------- cards

    /**
     * A focusable rounded card inside a holder that leaves room for its glow. On focus the card
     * grows slightly, gets a white outline, and (for apps) a ring and tint in the app's colour.
     */
    private FrameLayout card(int wDp, int hDp, View content, int accent,
                             View.OnClickListener click, View.OnLongClickListener longClick) {
        FrameLayout holder = new FrameLayout(this);
        holder.setClipChildren(false);
        holder.setClipToPadding(false);

        View glow = new View(this);
        GradientDrawable glowBg = new GradientDrawable();
        glowBg.setCornerRadius(dp(22));
        glowBg.setStroke(dp(GLOW), withAlpha(accent != 0 ? accent : Color.WHITE, accent != 0 ? 0.55f : 0.18f));
        glow.setBackground(glowBg);
        glow.setAlpha(0f);
        holder.addView(glow, new FrameLayout.LayoutParams(dp(wDp + GLOW * 2), dp(hDp + GLOW * 2)));

        FrameLayout c = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(CARD);
        bg.setCornerRadius(dp(16));
        c.setBackground(bg);
        c.setForeground(getDrawable(R.drawable.focus_ring));
        c.setClipToOutline(true);
        c.setFocusable(true);
        c.setClickable(true);
        c.setDefaultFocusHighlightEnabled(false);
        c.addView(content, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(wDp), dp(hDp));
        clp.setMargins(dp(GLOW), dp(GLOW), dp(GLOW), dp(GLOW));
        holder.addView(c, clp);

        c.setOnClickListener(click);
        if (longClick != null) c.setOnLongClickListener(longClick);
        final int lit = accent != 0 ? mix(accent, Color.BLACK, 0.72f) : CARD_LIT;
        final DecelerateInterpolator out = new DecelerateInterpolator();
        final OvershootInterpolator in = new OvershootInterpolator(1.3f);
        final ValueAnimator[] running = new ValueAnimator[1];
        c.setOnFocusChangeListener((v, focused) -> {
            float s = focused ? 1.06f : 1f;
            v.animate().scaleX(s).scaleY(s).setInterpolator(focused ? in : out).setDuration(focused ? 220 : 150).start();
            glow.animate().alpha(focused ? 1f : 0f).scaleX(s).scaleY(s).setDuration(focused ? 220 : 150).start();
            if (running[0] != null) running[0].cancel();
            ValueAnimator va = ValueAnimator.ofFloat(focused ? 0f : 1f, focused ? 1f : 0f);
            va.setDuration(focused ? 200 : 150);
            va.addUpdateListener(an -> bg.setColor(mix(CARD, lit, (float) an.getAnimatedValue())));
            va.start();
            running[0] = va;
        });
        holder.setTag(c);
        return holder;
    }

    /** App card content: the app's TV banner, or its icon and name side by side. */
    private View appContent(App a) {
        if (a.banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(a.banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return iv;
        }
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER);
        l.setPadding(dp(12), 0, dp(12), 0);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(a.icon);
        l.addView(iv, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = text(a.label, 17, TEXT, "sans-serif-medium");
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(10), 0, 0, 0);
        l.addView(t, new LinearLayout.LayoutParams(-2, -2));
        return l;
    }

    private View iconContent(int iconRes, String label) {
        return iconContent(iconRes, label, 30, 17);
    }

    /** Icon above a label (inputs, quick settings, All apps tile). */
    private View iconContent(int iconRes, String label, int iconDp, int textSp) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setImageTintList(ColorStateList.valueOf(TEXT));
        l.addView(iv, new LinearLayout.LayoutParams(dp(iconDp), dp(iconDp)));
        TextView t = text(label, textSp, TEXT, "sans-serif");
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(8), dp(8), dp(8), 0);
        l.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return l;
    }

    /** One-time fade-and-rise of each section when the launcher first appears. */
    private void playEntrance() {
        entranceDone = true;
        DecelerateInterpolator ease = new DecelerateInterpolator(2f);
        for (int i = 0; i < sections.size(); i++) {
            View v = sections.get(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(16));
            v.animate().alpha(1f).translationY(0).setStartDelay(45L * i).setDuration(340)
                    .setInterpolator(ease).withLayer().start();
        }
    }

    // ---------------------------------------------------------------- apps

    private void loadApps() {
        Map<String, App> map = new LinkedHashMap<>();
        addQuery(map, Intent.CATEGORY_LEANBACK_LAUNCHER, true); // TV apps first (they have banners)
        addQuery(map, Intent.CATEGORY_LAUNCHER, false);
        map.remove(getPackageName());

        List<String> order = getOrder();
        allApps.clear();
        allApps.addAll(map.values());
        Collections.sort(allApps, (a, b) -> {
            int ia = order.indexOf(a.pkg), ib = order.indexOf(b.pkg);
            if (ia >= 0 && ib >= 0) return ia - ib;
            if (ia >= 0) return -1;
            if (ib >= 0) return 1;
            return a.label.compareToIgnoreCase(b.label);
        });
        renderMostUsed();
        if (allAppsPage != null && allAppsPage.getVisibility() == View.VISIBLE) renderAllApps(null);
    }

    private void addQuery(Map<String, App> map, String category, boolean leanback) {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(category);
        for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
            ActivityInfo ai = ri.activityInfo;
            if (map.containsKey(ai.packageName)) continue;
            App a = new App();
            a.pkg = ai.packageName;
            a.comp = new ComponentName(ai.packageName, ai.name);
            a.label = String.valueOf(ri.loadLabel(pm));
            a.leanback = leanback;
            Drawable banner = ai.loadBanner(pm);
            if (banner == null) banner = ai.applicationInfo.loadBanner(pm);
            if (!hasContent(banner)) banner = null;   // some apps declare an empty/gradient banner
            a.banner = banner;
            if (banner == null) a.icon = ri.loadIcon(pm);
            a.accent = accentFor(banner != null ? banner : a.icon);
            map.put(a.pkg, a);
        }
    }

    /** Most used: real usage (Android usage stats + launches from this home screen), then favourites. */
    private void renderMostUsed() {
        if (mostRow == null) return;
        Set<String> hidden = prefs.getStringSet("hidden", Collections.emptySet());
        Map<String, Long> usage = usageTimes();
        List<App> pick = new ArrayList<>();
        for (App a : allApps) {
            if (!hidden.contains(a.pkg) && !isSystem(a.pkg) && !isHelper(a.pkg)) pick.add(a);
        }
        java.util.Comparator<App> byUse = (a, b) -> {
            long sa = score(a.pkg, usage), sb = score(b.pkg, usage);
            if (sa != sb) return sa > sb ? -1 : 1;
            int fa = favouriteRank(a.pkg), fb = favouriteRank(b.pkg);
            if (fa != fb) return fa - fb;
            return a.label.compareToIgnoreCase(b.label);
        };
        Collections.sort(pick, byUse);
        View focused = getCurrentFocus();
        String focusedPkg = focused != null && mostRow.indexOfChild((View) focused.getParent()) >= 0
                ? (String) ((View) focused.getParent()).getContentDescription() : null;
        mostRow.removeAllViews();
        View refocus = null;
        for (int i = 0; i < Math.min(MOST_USED, pick.size()); i++) {
            App a = pick.get(i);
            FrameLayout h = card(CARD_W, APP_H, appContent(a), a.accent, v -> launch(a), v -> { appMenu(a, false); return true; });
            h.setContentDescription(a.pkg);
            mostRow.addView(h);
            if (a.pkg.equals(focusedPkg)) refocus = (View) h.getTag();
        }
        allAppsButton = card(CARD_W, APP_H, iconContent(R.drawable.ic_apps, "All apps", 38, 19), 0, v -> openAllApps(), null);
        mostRow.addView(allAppsButton);
        if (refocus != null) { final View f = refocus; f.post(f::requestFocus); }
    }

    private long score(String pkg, Map<String, Long> usage) {
        Long fg = usage.get(pkg);
        return (fg == null ? 0 : fg) + prefs.getInt("n_" + pkg, 0) * 120_000L;
    }

    private static int favouriteRank(String pkg) {
        for (int i = 0; i < FAVOURITES.length; i++) if (pkg.toLowerCase().contains(FAVOURITES[i])) return i;
        return FAVOURITES.length;
    }

    private static boolean isSystem(String pkg) {
        for (String p : SYSTEM_APPS) if (pkg.startsWith(p) || pkg.contains(p)) return true;
        return false;
    }

    private static boolean isHelper(String pkg) {
        for (String p : NOT_FAVOURITE) if (pkg.startsWith(p) || pkg.contains(p)) return true;
        return false;
    }

    /** Foreground time per app over the last 30 days (needs the usage-access app-op; empty if not granted). */
    private Map<String, Long> usageTimes() {
        Map<String, Long> out = new HashMap<>();
        try {
            UsageStatsManager usm = getSystemService(UsageStatsManager.class);
            long now = System.currentTimeMillis();
            Map<String, UsageStats> m = usm.queryAndAggregateUsageStats(now - 30L * 24 * 3600 * 1000, now);
            if (m != null) for (Map.Entry<String, UsageStats> e : m.entrySet()) out.put(e.getKey(), e.getValue().getTotalTimeInForeground());
        } catch (Exception ignored) { }
        return out;
    }

    private void launch(App a) {
        prefs.edit().putInt("n_" + a.pkg, prefs.getInt("n_" + a.pkg, 0) + 1).apply();
        Intent i = a.leanback ? pm.getLeanbackLaunchIntentForPackage(a.pkg) : pm.getLaunchIntentForPackage(a.pkg);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).setComponent(a.comp);
        start(i);
    }

    // ---------------------------------------------------------------- all apps page

    private View buildAllAppsPage() {
        allAppsPage = new FrameLayout(this);
        allAppsPage.setBackgroundColor(Color.BLACK);
        allAppsPage.setVisibility(View.GONE);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(SIDE), dp(30), dp(SIDE), dp(40));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.BOTTOM);
        TextView title = text("All apps", 34, TEXT, "sans-serif-light");
        title.setPadding(dp(GLOW), 0, 0, 0);
        TextView hint = text("Hold OK for options  ·  Back to close", 15, MUTED, "sans-serif");
        hint.setPadding(dp(20), 0, 0, dp(6));
        titleRow.addView(title);
        titleRow.addView(hint);
        col.addView(titleRow);
        allGrid = new GridLayout(this);
        allGrid.setColumnCount(ALL_COLS);
        allGrid.setClipChildren(false);
        allGrid.setClipToPadding(false);
        allGrid.setPadding(0, dp(14), 0, 0);
        col.addView(allGrid);
        sv.addView(col);
        allAppsPage.addView(sv, new FrameLayout.LayoutParams(-1, -1));
        return allAppsPage;
    }

    private void openAllApps() {
        renderAllApps(null);
        allAppsPage.setAlpha(0f);
        allAppsPage.setVisibility(View.VISIBLE);
        allAppsPage.animate().alpha(1f).setDuration(180).start();
        home.setFocusable(false);
        setHomeFocusable(false);
        if (allGrid.getChildCount() > 0) {
            View c = (View) allGrid.getChildAt(0).getTag();
            c.post(c::requestFocus);
        }
    }

    private void closeAllApps(boolean animate) {
        if (allAppsPage.getVisibility() != View.VISIBLE) return;
        setHomeFocusable(true);
        if (animate) {
            allAppsPage.animate().alpha(0f).setDuration(150).withEndAction(() -> allAppsPage.setVisibility(View.GONE)).start();
        } else {
            allAppsPage.setVisibility(View.GONE);
        }
        View b = (View) allAppsButton.getTag();
        b.post(b::requestFocus);
    }

    /** Keeps D-pad focus inside the All apps page while it is open. */
    private void setHomeFocusable(boolean on) {
        home.setDescendantFocusability(on ? LinearLayout.FOCUS_AFTER_DESCENDANTS : LinearLayout.FOCUS_BLOCK_DESCENDANTS);
    }

    private void renderAllApps(String focusPkg) {
        allGrid.removeAllViews();
        Set<String> hidden = prefs.getStringSet("hidden", Collections.emptySet());
        View toFocus = null;
        for (App a : allApps) {
            boolean isHidden = hidden.contains(a.pkg);
            if (isHidden && !showHidden) continue;
            if (isSystem(a.pkg) && !showSystem) continue;
            FrameLayout h = card(CARD_W, APP_H, appContent(a), a.accent, v -> launch(a), v -> { appMenu(a, true); return true; });
            if (isHidden) h.setAlpha(0.45f);
            allGrid.addView(h);
            if (a.pkg.equals(focusPkg)) toFocus = (View) h.getTag();
        }
        int hiddenCount = hidden.size();
        if (hiddenCount > 0 || showHidden) {
            String t = showHidden ? "Hide hidden apps" : "Show hidden (" + hiddenCount + ")";
            allGrid.addView(card(CARD_W, APP_H, iconContent(R.drawable.ic_visibility, t), 0, v -> {
                showHidden = !showHidden;
                renderAllApps(null);
                View c = (View) allGrid.getChildAt(0).getTag();
                c.post(c::requestFocus);
            }, null));
        }
        allGrid.addView(card(CARD_W, APP_H, iconContent(R.drawable.ic_settings,
                showSystem ? "Hide system apps" : "System apps"), 0, v -> {
            showSystem = !showSystem;
            renderAllApps(null);
            View c = (View) allGrid.getChildAt(Math.max(0, allGrid.getChildCount() - 1)).getTag();
            c.post(c::requestFocus);
        }, null));
        if (toFocus != null) { final View f = toFocus; f.post(f::requestFocus); }
    }

    private void appMenu(App a, boolean inAllApps) {
        Set<String> hidden = new HashSet<>(prefs.getStringSet("hidden", Collections.emptySet()));
        boolean isHidden = hidden.contains(a.pkg);
        List<String> items = new ArrayList<>();
        if (inAllApps) items.addAll(Arrays.asList("Move to first", "Move left", "Move right"));
        items.addAll(Arrays.asList(isHidden ? "Unhide" : "Hide", "App info", "Uninstall"));
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    switch (items.get(which)) {
                        case "Move to first": move(a, 0); break;
                        case "Move left": move(a, -1); break;
                        case "Move right": move(a, 1); break;
                        case "Hide":
                        case "Unhide":
                            if (isHidden) hidden.remove(a.pkg); else hidden.add(a.pkg);
                            prefs.edit().putStringSet("hidden", hidden).apply();
                            renderMostUsed();
                            if (inAllApps) renderAllApps(isHidden || showHidden ? a.pkg : null);
                            if (!isHidden && !showHidden) focusFirst();
                            break;
                        case "App info":
                            start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
                            break;
                        case "Uninstall":
                            start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                            break;
                    }
                })
                .show();
    }

    /** delta 0 = move to first; -1/+1 = swap with the next visible neighbour (All apps order). */
    private void move(App a, int delta) {
        Set<String> hidden = prefs.getStringSet("hidden", Collections.emptySet());
        int i = allApps.indexOf(a), j;
        if (delta == 0) {
            j = 0;
        } else {
            j = i + delta;
            while (j >= 0 && j < allApps.size() && !showHidden && hidden.contains(allApps.get(j).pkg)) j += delta;
            if (j < 0 || j >= allApps.size()) return;
        }
        allApps.remove(i);
        allApps.add(j, a);
        StringBuilder sb = new StringBuilder();
        for (App x : allApps) {
            if (sb.length() > 0) sb.append(',');
            sb.append(x.pkg);
        }
        prefs.edit().putString("order", sb.toString()).apply();
        renderAllApps(a.pkg);
    }

    private List<String> getOrder() {
        String s = prefs.getString("order", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    // ---------------------------------------------------------------- inputs

    private void loadInputs() {
        if (inputsRow == null) return;
        inputsRow.removeAllViews();
        int count = 0;
        try {
            TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) {
                List<TvInputInfo> list = new ArrayList<>(tim.getTvInputList());
                Collections.sort(list, (x, y) -> rank(x) - rank(y));
                boolean liveAdded = false;
                for (TvInputInfo info : list) {
                    if (info.isHidden(this)) continue;
                    CharSequence custom = info.loadCustomLabel(this);
                    String label = prettyInput(String.valueOf(!TextUtils.isEmpty(custom) ? custom : info.loadLabel(this)));
                    Intent intent;
                    int icon = R.drawable.ic_input;
                    if (info.isPassthroughInput()) {
                        intent = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId()));
                        try {
                            if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) label += " • connected";
                        } catch (Exception ignored) { }
                    } else {
                        // All tuner inputs (ATV/DTV) collapse into one "Live TV" card.
                        if (liveAdded) continue;
                        Intent live = pm.getLaunchIntentForPackage(LIVE_TV_PKG);
                        if (live == null) live = pm.getLeanbackLaunchIntentForPackage(LIVE_TV_PKG);
                        if (live == null) continue;
                        intent = live;
                        label = "Live TV";
                        icon = R.drawable.ic_live_tv;
                        liveAdded = true;
                    }
                    final Intent target = intent;
                    inputsRow.addView(card(CARD_W, INPUT_H, iconContent(icon, label), 0, v -> start(target), null));
                    count++;
                }
            }
        } catch (Exception ignored) { }
        int vis = count > 0 ? View.VISIBLE : View.GONE;
        inputsTitle.setVisibility(vis);
        inputsRow.setVisibility(vis);
    }

    /** "HDMI1" -> "HDMI 1", "AV1" -> "AV". */
    private static String prettyInput(String s) {
        s = s.replaceAll("^HDMI(\\d)", "HDMI $1");
        if (s.matches("AV1?")) s = "AV";
        return s;
    }

    private static int rank(TvInputInfo i) {
        switch (i.getType()) {
            case TvInputInfo.TYPE_HDMI: return 0;
            case TvInputInfo.TYPE_COMPONENT:
            case TvInputInfo.TYPE_COMPOSITE:
            case TvInputInfo.TYPE_SVIDEO: return 1;
            case TvInputInfo.TYPE_TUNER: return 2;
            default: return 3;
        }
    }

    // ---------------------------------------------------------------- quick settings

    private void buildQuickRow() {
        quickRow.removeAllViews();
        segment(R.drawable.ic_broom, "Free up RAM", v -> freeRam());
        quick("Settings", R.drawable.ic_settings, component(TV_SETTINGS, ".MainSettings"), new Intent(Settings.ACTION_SETTINGS));
        quick("Network", R.drawable.ic_wifi, component(TV_SETTINGS, ".connectivity.NetworkActivity"), new Intent(Settings.ACTION_WIFI_SETTINGS));
        quick("Picture & Sound", R.drawable.ic_picture, component(TV_SETTINGS, ".device.displaysound.DisplaySoundActivity"), new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        quick("Manage apps", R.drawable.ic_apps, component(TV_SETTINGS, ".device.apps.AppsActivity"), new Intent(Settings.ACTION_APPLICATION_SETTINGS));
        Intent files = pm.getLaunchIntentForPackage("com.stellamore.filemanager");
        if (files != null) quick("Files", R.drawable.ic_folder, files, files);
    }

    private void quick(String title, int iconRes, Intent primary, Intent fallback) {
        segment(iconRes, title, v -> {
            if (!tryStart(primary)) start(fallback);
        });
    }

    private static Intent component(String pkg, String cls) {
        return new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(pkg, cls.startsWith(".") ? pkg + cls : cls));
    }

    // ---------------------------------------------------------------- status

    private void registerPackageReceiver() {
        pkgReceiver = new PackageReceiver();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addAction(Intent.ACTION_PACKAGE_REPLACED);
        f.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pkgReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(pkgReceiver, f);
    }

    private void registerNetwork() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        netCallback = new NetCallback();
        try { cm.registerDefaultNetworkCallback(netCallback); } catch (Exception ignored) { }
        updateNet();
    }

    private void updateNet() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        Network n = cm.getActiveNetwork();
        NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
        if (c == null) {
            netIcon.setImageResource(R.drawable.ic_offline);
            netText.setText("Offline");
        } else if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
            netIcon.setImageResource(R.drawable.ic_ethernet);
            netText.setText("Ethernet");
        } else {
            netIcon.setImageResource(R.drawable.ic_wifi);
            netText.setText("Wi-Fi");
        }
    }

    private void updateRam() {
        ramText.setText(availMb(getSystemService(ActivityManager.class)) + " MB free");
    }

    /**
     * Free memory in MB from the kernel's MemAvailable (what Linux can actually hand out).
     * ActivityManager's availMem counts locked page cache as free, so it over-reports.
     */
    private static long availMb(ActivityManager am) {
        long kb = MemInfo.availableKb();
        if (kb > 0) return kb >> 10;
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem >> 20;
    }

    /**
     * Closes apps that are only cached in the background. Android never lets this touch
     * the app on screen or system services, so it is safe; apps simply reopen fresh.
     */
    private void freeRam() {
        ActivityManager am = getSystemService(ActivityManager.class);
        notice("Freeing memory…", 4000);
        new Thread(() -> {
            long before = availMb(am);
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (!ai.packageName.equals(getPackageName())) am.killBackgroundProcesses(ai.packageName);
            }
            SystemClock.sleep(1200);
            long after = availMb(am), freed = Math.max(0, after - before);
            // This TV's own power service already closes background apps whenever you switch apps,
            // so there is often little left to free: say so instead of "Freed 0 MB".
            String msg = freed >= 5 ? "Freed " + freed + " MB · " + after + " MB free"
                    : "Already clean · " + after + " MB free";
            handler.post(() -> { notice(msg, 3500); updateRam(); });
        }).start();
    }

    /**
     * A short message at the bottom of the screen. This firmware has no SystemUI, and on Android 14
     * SystemUI is what draws Toasts, so Toasts never appear here.
     */
    private TextView noticeView;
    private final Runnable hideNotice = () -> { if (noticeView != null) noticeView.animate().alpha(0f).setDuration(250); };

    private void notice(String text, long ms) {
        if (noticeView == null) {
            noticeView = new TextView(this);
            noticeView.setTextColor(0xFFFFFFFF);
            noticeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            noticeView.setPadding(dp(22), dp(12), dp(22), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xF0202020);
            bg.setCornerRadius(dp(24));
            bg.setStroke(dp(1), 0x40FFFFFF);
            noticeView.setBackground(bg);
            noticeView.setAlpha(0f);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = dp(8);
            root.addView(noticeView, lp);
        }
        noticeView.setText(text);
        noticeView.bringToFront();
        noticeView.animate().alpha(1f).setDuration(150);
        handler.removeCallbacks(hideNotice);
        handler.postDelayed(hideNotice, ms);
    }

    // ---------------------------------------------------------------- artwork helpers

    /** Draws a drawable small and samples it, returning the pixels (or null if it can't be drawn). */
    private static int[] sample(Drawable d, int w, int h) {
        if (d == null || d.getIntrinsicWidth() == 0 || d.getIntrinsicHeight() == 0) return null;
        try {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            android.graphics.Rect old = d.copyBounds();
            d.setBounds(0, 0, w, h);
            d.draw(c);
            d.setBounds(old);
            int[] px = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            b.recycle();
            return px;
        } catch (Exception e) {
            return null;
        }
    }

    /** False for banners that are missing, transparent, one flat colour, or only a gradient shape. */
    private static boolean hasContent(Drawable d) {
        if (d instanceof GradientDrawable || d instanceof android.graphics.drawable.ColorDrawable
                || d instanceof android.graphics.drawable.ShapeDrawable) return false;
        int[] px = sample(d, 32, 18);
        if (px == null) return false;
        int opaque = 0, min = 255 * 3, max = 0;
        for (int p : px) {
            if (Color.alpha(p) < 40) continue;
            opaque++;
            int sum = Color.red(p) + Color.green(p) + Color.blue(p);
            min = Math.min(min, sum);
            max = Math.max(max, sum);
        }
        return opaque > px.length / 4 && max - min > 30;
    }

    /** The app's most saturated colour, brightened, for its focus glow; 0 if the art is grey. */
    private static int accentFor(Drawable d) {
        int[] px = sample(d, 24, 24);
        if (px == null) return 0;
        float[] hsv = new float[3];
        float bestScore = 0;
        long r = 0, g = 0, bl = 0, n = 0;
        for (int p : px) {
            if (Color.alpha(p) < 160) continue;
            Color.colorToHSV(p, hsv);
            if (hsv[1] < 0.35f || hsv[2] < 0.25f) continue;      // skip greys, whites, near-blacks
            float score = hsv[1] * hsv[2];
            if (score > bestScore * 0.8f) {
                r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++;
                bestScore = Math.max(bestScore, score);
            }
        }
        if (n == 0) return 0;
        int avg = Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
        Color.colorToHSV(avg, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.1f);
        hsv[2] = Math.max(0.75f, hsv[2]);
        return Color.HSVToColor(hsv);
    }

    // ---------------------------------------------------------------- helpers

    private static String greetingText() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 5) return "Good night";
        if (h < 12) return "Good morning";
        if (h < 17) return "Good afternoon";
        if (h < 21) return "Good evening";
        return "Good night";
    }

    private void start(Intent i) {
        if (!tryStart(i)) notice("Can't open this", 2500);
    }

    private boolean tryStart(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void focusFirst() {
        if (mostRow != null && mostRow.getChildCount() > 0) {
            View c = (View) mostRow.getChildAt(0).getTag();
            c.post(c::requestFocus);
        }
    }

    private TextView text(String s, int sp, int color, String family) {
        TextView tv = new TextView(this);
        tv.setText(s);
        styleText(tv, sp, color, family);
        return tv;
    }

    private void styleText(TextView tv, int sp, int color, String family) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create(family, Typeface.NORMAL));
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private static int withAlpha(int c, float a) {
        return (Math.round(a * 255) << 24) | (c & 0x00FFFFFF);
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
