package com.smarthome.launcher;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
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
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Smart Home launcher: a light, private home screen for Android TV.
 *
 * Rows: Inputs (HDMI/AV/Live TV), Apps (reorderable, hideable), Quick settings.
 * Long-press OK (or the Menu key) on an app for: move, hide, app info, uninstall.
 * Animations run only on focus changes and once on first open, so the idle screen costs nothing.
 * Plain framework views (no AndroidX) to keep RAM low on a 512 MB TV.
 */
public class MainActivity extends Activity {

    // Sizes in dp
    private static final int APP_W = 216, APP_H = 122, SMALL_W = 176, SMALL_H = 100, GAP = 9;
    // Palette
    private static final int TEXT = 0xFFF2F4FA, MUTED = 0xFF98A2BD, ACCENT = 0xFF8EA6FF, GOOD = 0xFF6FDC8C,
            CARD = 0xFF182037, PILL = 0x1FFFFFFF;

    private static final String LIVE_TV_PKG = "com.droidlogic.android.tv";
    private static final String TV_SETTINGS = "com.android.tv.settings";

    private SharedPreferences prefs;
    private PackageManager pm;
    private ScrollView scroll;
    private LinearLayout inputsRow, quickRow;
    private GridLayout appsGrid;
    private TextView greeting, netText, ramText, inputsTitle, freeRamSub;
    private ImageView netIcon;
    private View ramFill;
    private boolean showHidden = false;
    private boolean entranceDone = false;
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

    /** Reloads the app grid when apps are installed, removed or updated. */
    private class PackageReceiver extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) { loadApps(); }
    }

    /** Keeps the network indicator current. */
    private class NetCallback extends ConnectivityManager.NetworkCallback {
        @Override public void onAvailable(Network n) { runOnUiThread(MainActivity.this::updateNet); }
        @Override public void onLost(Network n) { runOnUiThread(MainActivity.this::updateNet); }
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) { runOnUiThread(MainActivity.this::updateNet); }
    }

    static class App {
        String pkg, label;
        ComponentName comp;
        Drawable banner, icon;
        int tint;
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
        focusFirstApp();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ramTick);
        handler.post(ramTick);
        greeting.setText(greetingText());
        loadInputs();
        updateNet();
        View f = getCurrentFocus();
        if (f == null || !f.isAttachedToWindow()) focusFirstApp();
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

    /** Home pressed while already home: jump back to the top. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        goTop();
    }

    @Override
    public void onBackPressed() {
        goTop(); // a launcher never closes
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
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundResource(R.drawable.bg);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFocusable(false);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(60), dp(34), dp(60), dp(56));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));

        col.addView(buildHeader());

        inputsTitle = sectionTitle(col, "Inputs");
        inputsRow = row(col);

        sectionTitle(col, "Apps");
        appsGrid = new GridLayout(this);
        appsGrid.setClipChildren(false);
        appsGrid.setClipToPadding(false);
        int avail = getResources().getDisplayMetrics().widthPixels - dp(120);
        appsGrid.setColumnCount(Math.max(3, avail / (dp(APP_W) + dp(GAP * 2))));
        col.addView(appsGrid);
        sections.add(appsGrid);

        sectionTitle(col, "Quick settings");
        quickRow = row(col);
        return scroll;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.TOP);
        header.setPadding(dp(GAP), 0, dp(GAP), dp(6));

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        greeting = text("", 17, MUTED, "sans-serif-medium");
        greeting.setLetterSpacing(0.04f);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        styleText(time, 62, TEXT, "sans-serif-light");
        time.setIncludeFontPadding(false);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        styleText(date, 17, MUTED, "sans-serif");
        left.addView(greeting);
        left.addView(time);
        left.addView(date);
        header.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout pills = new LinearLayout(this);
        pills.setOrientation(LinearLayout.HORIZONTAL);
        pills.setPadding(0, dp(8), 0, 0);

        // Network pill
        LinearLayout net = pill();
        netIcon = new ImageView(this);
        netIcon.setImageTintList(ColorStateList.valueOf(TEXT));
        net.addView(netIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        netText = text("", 14, TEXT, "sans-serif-medium");
        netText.setPadding(dp(8), 0, 0, 0);
        net.addView(netText);
        pills.addView(net);

        // RAM pill with a small usage bar
        LinearLayout ram = pill();
        ImageView ramIcon = new ImageView(this);
        ramIcon.setImageResource(R.drawable.ic_memory);
        ramIcon.setImageTintList(ColorStateList.valueOf(TEXT));
        ram.addView(ramIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));
        FrameLayout track = new FrameLayout(this);
        track.setBackground(rounded(0x33FFFFFF, 3));
        ramFill = new View(this);
        ramFill.setBackground(rounded(ACCENT, 3));
        track.addView(ramFill, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(dp(64), dp(6));
        tl.setMargins(dp(10), 0, dp(10), 0);
        ram.addView(track, tl);
        ramText = text("", 14, TEXT, "sans-serif-medium");
        ram.addView(ramText);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-2, -2);
        rl.setMarginStart(dp(10));
        pills.addView(ram, rl);

        header.addView(pills);
        sections.add(header);
        return header;
    }

    private LinearLayout pill() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(14), dp(9), dp(16), dp(9));
        p.setBackground(rounded(PILL, 20));
        return p;
    }

    private TextView sectionTitle(LinearLayout parent, String t) {
        TextView tv = text(t, 19, 0xE6FFFFFF, "sans-serif-medium");
        tv.setPadding(dp(GAP), dp(26), 0, dp(2));
        parent.addView(tv);
        sections.add(tv);
        return tv;
    }

    private LinearLayout row(LinearLayout parent) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipChildren(false);
        hs.setClipToPadding(false);
        hs.setFocusable(false);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        hs.addView(r);
        parent.addView(hs);
        sections.add(hs);
        return r;
    }

    /**
     * A focusable card with its label underneath. Banner apps fill the card with their banner;
     * others show their icon on a gradient tinted from the icon's own colour.
     */
    private View tile(int wDp, int hDp, Drawable banner, Drawable icon, boolean tintIcon, int bg,
                      String title, String sub, View.OnClickListener click, View.OnLongClickListener longClick) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        wrap.setPadding(dp(GAP), dp(GAP), dp(GAP), dp(GAP));

        FrameLayout card = new FrameLayout(this);
        GradientDrawable cardBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{lighten(bg, 0.10f), bg});
        cardBg.setCornerRadius(dp(16));
        card.setBackground(cardBg);
        card.setForeground(getDrawable(R.drawable.focus_ring));
        card.setClipToOutline(true);
        card.setFocusable(true);
        card.setClickable(true);

        if (banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(banner);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setGravity(Gravity.CENTER);
            if (icon != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(icon);
                if (tintIcon) iv.setImageTintList(ColorStateList.valueOf(TEXT));
                int s = hDp >= APP_H ? 52 : 30;
                inner.addView(iv, new LinearLayout.LayoutParams(dp(s), dp(s)));
            }
            if (sub != null) {
                TextView s = text(sub, 12, GOOD, "sans-serif-medium");
                s.setGravity(Gravity.CENTER);
                s.setPadding(0, dp(6), 0, 0);
                inner.addView(s);
                if (card.getTag() == null) card.setTag(s);
            }
            card.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        }

        TextView label = text(title, 14, TEXT, "sans-serif-medium");
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(4), dp(8), dp(4), 0);
        label.setAlpha(0.62f);

        card.setOnClickListener(click);
        if (longClick != null) card.setOnLongClickListener(longClick);
        final DecelerateInterpolator out = new DecelerateInterpolator();
        final OvershootInterpolator in = new OvershootInterpolator(1.4f);
        card.setOnFocusChangeListener((v, focused) -> {
            float s = focused ? 1.09f : 1f;
            v.animate().scaleX(s).scaleY(s).translationZ(focused ? dp(14) : 0)
                    .setInterpolator(focused ? in : out).setDuration(focused ? 240 : 160).start();
            label.animate().alpha(focused ? 1f : 0.62f).setDuration(160).start();
        });

        wrap.addView(card, new LinearLayout.LayoutParams(dp(wDp), dp(hDp)));
        wrap.addView(label, new LinearLayout.LayoutParams(dp(wDp), -2));
        wrap.setTag(card);
        return wrap;
    }

    /** One-time fade-and-rise of each section when the launcher first appears. */
    private void playEntrance() {
        entranceDone = true;
        DecelerateInterpolator ease = new DecelerateInterpolator(2f);
        for (int i = 0; i < sections.size(); i++) {
            View v = sections.get(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(18));
            v.animate().alpha(1f).translationY(0).setStartDelay(60L * i).setDuration(380)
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
        renderApps(null);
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
            a.banner = banner;
            if (banner == null) {
                a.icon = ri.loadIcon(pm);
                a.tint = tintFor(a.icon);
            } else {
                a.tint = CARD;
            }
            map.put(a.pkg, a);
        }
    }

    /** Average colour of the icon, darkened, so each app's card matches its icon. */
    private static int tintFor(Drawable d) {
        try {
            Bitmap b = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, 12, 12);
            d.draw(c);
            long r = 0, g = 0, bl = 0, n = 0;
            for (int y = 0; y < 12; y++) {
                for (int x = 0; x < 12; x++) {
                    int p = b.getPixel(x, y);
                    if (Color.alpha(p) < 160) continue;
                    int max = Math.max(Color.red(p), Math.max(Color.green(p), Color.blue(p)));
                    int min = Math.min(Color.red(p), Math.min(Color.green(p), Color.blue(p)));
                    if (max - min < 24 && max > 220) continue; // skip white backgrounds
                    r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++;
                }
            }
            b.recycle();
            if (n == 0) return CARD;
            return mix(Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n)), 0xFF0E1326, 0.62f);
        } catch (Exception e) {
            return CARD;
        }
    }

    private void renderApps(String focusPkg) {
        appsGrid.removeAllViews();
        Set<String> hidden = prefs.getStringSet("hidden", Collections.emptySet());
        View toFocus = null;
        for (App a : allApps) {
            boolean isHidden = hidden.contains(a.pkg);
            if (isHidden && !showHidden) continue;
            View t = tile(APP_W, APP_H, a.banner, a.icon, false, a.tint, a.label, isHidden ? "hidden" : null,
                    v -> launch(a), v -> { appMenu(a); return true; });
            if (isHidden) t.setAlpha(0.5f);
            appsGrid.addView(t);
            if (a.pkg.equals(focusPkg)) toFocus = (View) t.getTag();
        }
        if (toFocus != null) {
            final View f = toFocus;
            f.post(f::requestFocus);
        }
    }

    private void launch(App a) {
        Intent i = a.leanback ? pm.getLeanbackLaunchIntentForPackage(a.pkg) : pm.getLaunchIntentForPackage(a.pkg);
        if (i == null) i = new Intent(Intent.ACTION_MAIN).setComponent(a.comp);
        start(i);
    }

    private void appMenu(App a) {
        Set<String> hidden = new HashSet<>(prefs.getStringSet("hidden", Collections.emptySet()));
        boolean isHidden = hidden.contains(a.pkg);
        String[] items = {"Move to first", "Move left", "Move right",
                isHidden ? "Unhide" : "Hide", "App info", "Uninstall"};
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: move(a, 0); break;
                        case 1: move(a, -1); break;
                        case 2: move(a, 1); break;
                        case 3:
                            if (isHidden) hidden.remove(a.pkg); else hidden.add(a.pkg);
                            prefs.edit().putStringSet("hidden", hidden).apply();
                            renderApps(isHidden || showHidden ? a.pkg : null);
                            if (!isHidden && !showHidden) focusFirstApp();
                            buildQuickRow();
                            break;
                        case 4:
                            start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.pkg)));
                            break;
                        case 5:
                            start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                            break;
                    }
                })
                .show();
    }

    /** delta 0 = move to first; -1/+1 = swap with the next visible neighbour. */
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
        renderApps(a.pkg);
    }

    private List<String> getOrder() {
        String s = prefs.getString("order", "");
        return s.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(s.split(",")));
    }

    // ---------------------------------------------------------------- inputs

    private void loadInputs() {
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
                    String label = String.valueOf(!TextUtils.isEmpty(custom) ? custom : info.loadLabel(this));
                    Intent intent;
                    int icon = R.drawable.ic_input;
                    if (info.isPassthroughInput()) {
                        intent = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput(info.getId()));
                    } else {
                        // All tuner inputs (ATV/DTV) collapse into one "Live TV" tile.
                        if (liveAdded) continue;
                        Intent live = pm.getLaunchIntentForPackage(LIVE_TV_PKG);
                        if (live == null) live = pm.getLeanbackLaunchIntentForPackage(LIVE_TV_PKG);
                        if (live == null) continue;
                        intent = live;
                        label = "Live TV";
                        icon = R.drawable.ic_live_tv;
                        liveAdded = true;
                    }
                    String sub = null;
                    try {
                        if (info.isPassthroughInput()
                                && tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) sub = "● connected";
                    } catch (Exception ignored) { }
                    final Intent target = intent;
                    inputsRow.addView(tile(SMALL_W, SMALL_H, null, getDrawable(icon), true, CARD, label, sub, v -> start(target), null));
                    count++;
                }
            }
        } catch (Exception ignored) { }
        int vis = count > 0 ? View.VISIBLE : View.GONE;
        inputsTitle.setVisibility(vis);
        ((View) inputsRow.getParent()).setVisibility(vis);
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
        View ram = tile(SMALL_W, SMALL_H, null, getDrawable(R.drawable.ic_memory), true, 0xFF22305A,
                "Free up RAM", ramSubText(), v -> freeRam(), null);
        freeRamSub = (TextView) ((View) ram.getTag()).getTag();
        quickRow.addView(ram);
        quick("Settings", R.drawable.ic_settings, component(TV_SETTINGS, ".MainSettings"), new Intent(Settings.ACTION_SETTINGS));
        quick("Network", R.drawable.ic_wifi, component(TV_SETTINGS, ".connectivity.NetworkActivity"), new Intent(Settings.ACTION_WIFI_SETTINGS));
        quick("Picture & Sound", R.drawable.ic_picture, component(TV_SETTINGS, ".device.displaysound.DisplaySoundActivity"), new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        quick("Manage apps", R.drawable.ic_apps, component(TV_SETTINGS, ".device.apps.AppsActivity"), new Intent(Settings.ACTION_APPLICATION_SETTINGS));
        Intent files = pm.getLaunchIntentForPackage("com.stellamore.filemanager");
        if (files != null) quick("Files", R.drawable.ic_folder, files, files);

        int hiddenCount = prefs.getStringSet("hidden", Collections.emptySet()).size();
        if (hiddenCount > 0 || showHidden) {
            String t = showHidden ? "Hide hidden apps" : "Hidden apps (" + hiddenCount + ")";
            quickRow.addView(tile(SMALL_W, SMALL_H, null, getDrawable(R.drawable.ic_visibility), true, CARD, t, null, v -> {
                showHidden = !showHidden;
                renderApps(null);
                buildQuickRow();
                focusFirstApp();
            }, null));
        }
    }

    private void quick(String title, int iconRes, Intent primary, Intent fallback) {
        quickRow.addView(tile(SMALL_W, SMALL_H, null, getDrawable(iconRes), true, CARD, title, null, v -> {
            if (!tryStart(primary)) start(fallback);
        }, null));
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
        ActivityManager am = getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long free = availMb(am), total = Math.max(1, mi.totalMem >> 20);
        ramText.setText(free + " MB free");
        float used = 1f - Math.min(1f, free / (float) total);
        int target = Math.round(dp(64) * used);
        ViewGroup.LayoutParams lp = ramFill.getLayoutParams();
        if (lp.width != target) {
            ValueAnimator va = ValueAnimator.ofInt(lp.width, target);
            va.setDuration(400);
            va.addUpdateListener(an -> {
                lp.width = (int) an.getAnimatedValue();
                ramFill.setLayoutParams(lp);
            });
            va.start();
        }
        if (freeRamSub != null) freeRamSub.setText(ramSubText());
    }

    private String ramSubText() {
        return availMb(getSystemService(ActivityManager.class)) + " MB free";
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
        long before = availMb(am);
        for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
            if (!ai.packageName.equals(getPackageName())) am.killBackgroundProcesses(ai.packageName);
        }
        Toast.makeText(this, "Freeing memory…", Toast.LENGTH_SHORT).show();
        handler.postDelayed(() -> {
            long after = availMb(am);
            Toast.makeText(this, "Freed " + Math.max(0, after - before) + " MB · " + after + " MB free now",
                    Toast.LENGTH_LONG).show();
            updateRam();
        }, 1500);
    }

    // ---------------------------------------------------------------- helpers

    private static String greetingText() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 5) return "GOOD NIGHT";
        if (h < 12) return "GOOD MORNING";
        if (h < 17) return "GOOD AFTERNOON";
        if (h < 21) return "GOOD EVENING";
        return "GOOD NIGHT";
    }

    private void start(Intent i) {
        if (!tryStart(i)) Toast.makeText(this, "Can't open this", Toast.LENGTH_SHORT).show();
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

    private void goTop() {
        scroll.smoothScrollTo(0, 0);
        focusFirstApp();
    }

    private void focusFirstApp() {
        if (appsGrid.getChildCount() > 0) {
            View c = (View) appsGrid.getChildAt(0).getTag();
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

    private static int mix(int a, int b, float t) {
        return Color.rgb(
                Math.round(Color.red(a) * (1 - t) + Color.red(b) * t),
                Math.round(Color.green(a) * (1 - t) + Color.green(b) * t),
                Math.round(Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    private static int lighten(int c, float t) {
        return mix(c, Color.WHITE, t);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
