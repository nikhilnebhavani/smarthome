package com.smarthome.launcher;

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
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Smart Home launcher: a light, private home screen for Android TV.
 *
 * Rows: Inputs (HDMI/AV/Live TV), Apps (reorderable, hideable), System shortcuts.
 * Long-press OK (or the Menu key) on an app for: move, hide, app info, uninstall.
 * Plain framework views only (no AndroidX) to keep RAM use low on a 512 MB TV.
 */
public class MainActivity extends Activity {

    private static final int TILE_W = 200, TILE_H = 112, SMALL_W = 170, SMALL_H = 96, GAP = 10;
    private static final String LIVE_TV_PKG = "com.droidlogic.android.tv";
    private static final String TV_SETTINGS = "com.android.tv.settings";

    private SharedPreferences prefs;
    private PackageManager pm;
    private ScrollView scroll;
    private LinearLayout inputsRow, systemRow;
    private GridLayout appsGrid;
    private TextView netText, ramText, inputsTitle;
    private boolean showHidden = false;
    private final List<App> allApps = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private BroadcastReceiver pkgReceiver;
    private ConnectivityManager.NetworkCallback netCallback;

    // Named classes and lambdas only: this d8 version crashes on anonymous inner classes.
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
        buildSystemRow();
        registerPackageReceiver();
        registerNetwork();
        focusFirstApp();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(ramTick);
        handler.post(ramTick);
        loadInputs();
        updateNet();
        View f = getCurrentFocus();
        if (f == null || !f.isAttachedToWindow()) focusFirstApp();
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
        col.setPadding(dp(56), dp(28), dp(56), dp(48));
        col.setClipChildren(false);
        col.setClipToPadding(false);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));

        // Header: clock + date on the left, network + RAM on the right.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(GAP), 0, dp(GAP), 0);

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        style(time, 44, Color.WHITE, true);
        TextClock date = new TextClock(this);
        date.setFormat12Hour("EEEE, d MMMM");
        date.setFormat24Hour("EEEE, d MMMM");
        style(date, 16, 0xFFB0B8C8, false);
        clockCol.addView(time);
        clockCol.addView(date);
        header.addView(clockCol, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout status = new LinearLayout(this);
        status.setOrientation(LinearLayout.VERTICAL);
        status.setGravity(Gravity.END);
        netText = new TextView(this);
        style(netText, 16, Color.WHITE, false);
        ramText = new TextView(this);
        style(ramText, 14, 0xFFB0B8C8, false);
        status.addView(netText);
        status.addView(ramText);
        header.addView(status);
        col.addView(header);

        inputsTitle = section(col, "Inputs");
        inputsRow = row(col);

        section(col, "Apps");
        appsGrid = new GridLayout(this);
        appsGrid.setClipChildren(false);
        appsGrid.setClipToPadding(false);
        int avail = getResources().getDisplayMetrics().widthPixels - dp(112);
        appsGrid.setColumnCount(Math.max(3, avail / (dp(TILE_W) + dp(GAP * 2))));
        col.addView(appsGrid);

        section(col, "System");
        systemRow = row(col);
        return scroll;
    }

    private TextView section(LinearLayout parent, String text) {
        TextView tv = new TextView(this);
        style(tv, 18, 0xFF9FB4FF, true);
        tv.setText(text);
        tv.setPadding(dp(GAP), dp(22), 0, dp(4));
        parent.addView(tv);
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
        return r;
    }

    /** A focusable card. Banner apps show the banner with the name underneath; others show icon + text. */
    private View tile(int wDp, int hDp, Drawable banner, Drawable icon, String title, String sub,
                      View.OnClickListener click, View.OnLongClickListener longClick) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setClipChildren(false);
        wrap.setClipToPadding(false);
        wrap.setPadding(dp(GAP), dp(GAP), dp(GAP), dp(GAP));

        FrameLayout card = new FrameLayout(this);
        card.setBackgroundResource(R.drawable.tile);
        card.setFocusable(true);
        card.setClickable(true);
        card.setPadding(dp(5), dp(5), dp(5), dp(5));

        if (banner != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(banner);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            card.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        } else {
            LinearLayout inner = new LinearLayout(this);
            inner.setOrientation(LinearLayout.VERTICAL);
            inner.setGravity(Gravity.CENTER);
            if (icon != null) {
                ImageView iv = new ImageView(this);
                iv.setImageDrawable(icon);
                inner.addView(iv, new LinearLayout.LayoutParams(dp(44), dp(44)));
            }
            TextView t = new TextView(this);
            style(t, 16, Color.WHITE, true);
            t.setText(title);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(dp(8), dp(4), dp(8), 0);
            inner.addView(t);
            if (sub != null) {
                TextView s = new TextView(this);
                style(s, 12, 0xFF7CE38B, false);
                s.setText(sub);
                s.setGravity(Gravity.CENTER);
                inner.addView(s);
            }
            card.addView(inner, new FrameLayout.LayoutParams(-1, -1));
        }

        card.setOnClickListener(click);
        if (longClick != null) card.setOnLongClickListener(longClick);
        card.setOnFocusChangeListener((v, focused) -> {
            float s = focused ? 1.08f : 1f;
            v.animate().scaleX(s).scaleY(s).setDuration(120).start();
            v.setElevation(focused ? dp(8) : 0);
        });
        wrap.addView(card, new LinearLayout.LayoutParams(dp(wDp), dp(hDp)));

        if (banner != null) {
            TextView label = new TextView(this);
            style(label, 13, 0xFFD0D6E2, false);
            label.setText(title);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(dp(4), dp(6), dp(4), 0);
            wrap.addView(label, new LinearLayout.LayoutParams(dp(wDp), -2));
        }
        wrap.setTag(card);
        return wrap;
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
            if (banner == null) a.icon = ri.loadIcon(pm);
            map.put(a.pkg, a);
        }
    }

    private void renderApps(String focusPkg) {
        appsGrid.removeAllViews();
        Set<String> hidden = prefs.getStringSet("hidden", Collections.emptySet());
        View toFocus = null;
        for (App a : allApps) {
            boolean isHidden = hidden.contains(a.pkg);
            if (isHidden && !showHidden) continue;
            View t = tile(TILE_W, TILE_H, a.banner, a.icon, a.label, isHidden ? "hidden" : null,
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
                            buildSystemRow();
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
                        liveAdded = true;
                    }
                    String sub = null;
                    try {
                        if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED
                                && info.isPassthroughInput()) sub = "● connected";
                    } catch (Exception ignored) { }
                    final Intent target = intent;
                    inputsRow.addView(tile(SMALL_W, SMALL_H, null, null, label, sub, v -> start(target), null));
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

    // ---------------------------------------------------------------- system row

    private void buildSystemRow() {
        systemRow.removeAllViews();
        systemRow.addView(tile(SMALL_W, SMALL_H, null, getDrawable(android.R.drawable.ic_menu_rotate),
                "Free up RAM", null, v -> freeRam(), null));
        sys("Settings", android.R.drawable.ic_menu_preferences,
                component(TV_SETTINGS, ".MainSettings"), new Intent(Settings.ACTION_SETTINGS));
        sys("Network", 0,
                component(TV_SETTINGS, ".connectivity.NetworkActivity"), new Intent(Settings.ACTION_WIFI_SETTINGS));
        sys("Picture & Sound", 0,
                component(TV_SETTINGS, ".device.displaysound.DisplaySoundActivity"), new Intent(Settings.ACTION_DISPLAY_SETTINGS));
        sys("Manage Apps", android.R.drawable.ic_menu_manage,
                component(TV_SETTINGS, ".device.apps.AppsActivity"), new Intent(Settings.ACTION_APPLICATION_SETTINGS));
        Intent files = pm.getLaunchIntentForPackage("com.stellamore.filemanager");
        if (files != null) sys("Files", 0, files, files);

        int hiddenCount = prefs.getStringSet("hidden", Collections.emptySet()).size();
        if (hiddenCount > 0 || showHidden) {
            String t = showHidden ? "Hide hidden apps" : "Show hidden (" + hiddenCount + ")";
            systemRow.addView(tile(SMALL_W, SMALL_H, null, null, t, null, v -> {
                showHidden = !showHidden;
                renderApps(null);
                buildSystemRow();
                focusFirstApp();
            }, null));
        }
    }

    private void sys(String title, int iconRes, Intent primary, Intent fallback) {
        Drawable icon = iconRes != 0 ? getDrawable(iconRes) : null;
        systemRow.addView(tile(SMALL_W, SMALL_H, null, icon, title, null, v -> {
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
        String s;
        if (c == null) s = "○ Offline";
        else if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) s = "● Ethernet";
        else if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) s = "● Wi-Fi";
        else s = "● Online";
        netText.setText(s);
    }

    private void updateRam() {
        ActivityManager am = getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        ramText.setText("Free RAM " + availMb(am) + " / " + (mi.totalMem >> 20) + " MB");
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

    private void style(TextView tv, int sp, int color, boolean bold) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
