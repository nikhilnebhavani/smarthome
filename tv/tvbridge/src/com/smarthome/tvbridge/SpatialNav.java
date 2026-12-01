package com.smarthome.tvbridge;

import android.graphics.Rect;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Arrow-key navigation for phone apps that can't be used with a remote (Netflix's phone app marks
 * Play, Search, tabs etc. as not focusable). We list every clickable item on screen and pick the
 * nearest one in the pressed direction, like a TV browser's "spatial navigation". Pure helpers;
 * no Android state of their own.
 */
final class SpatialNav {

    private SpatialNav() { }

    /** One clickable item on screen. */
    static final class Target {
        final AccessibilityNodeInfo node;
        final Rect r;
        /** The outermost scrolling list it's in (the page), and the innermost sideways one (its row). */
        AccessibilityNodeInfo page, row;
        Rect pageR, rowR;
        Target(AccessibilityNodeInfo node, Rect r) { this.node = node; this.r = r; }
    }

    /**
     * Clickable, enabled, visible items, preferring the innermost: a clickable box that holds other
     * clickable items (e.g. Netflix's big banner holding Play and My List) is left out.
     */
    static List<Target> targets(AccessibilityNodeInfo root, int screenW, int screenH) {
        List<Target> out = new ArrayList<>();
        if (root != null) collect(root, out, screenW, screenH, 0, null, null, null, null);
        return out;
    }

    /** Returns true if this subtree contains a target. */
    private static boolean collect(AccessibilityNodeInfo n, List<Target> out, int w, int h, int depth,
                                   AccessibilityNodeInfo page, Rect pageR, AccessibilityNodeInfo row, Rect rowR) {
        if (n == null || depth > 40 || !n.isVisibleToUser()) return false;
        // Walking down from the root is reliable; walking up with getParent() isn't on this TV.
        if (n.isScrollable()) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            if (page == null) { page = n; pageR = b; }
            if (b.width() > b.height() && n != page) { row = n; rowR = b; }
        }
        boolean childHas = false;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null && collect(c, out, w, h, depth + 1, page, pageR, row, rowR)) childHas = true;
        }
        if (childHas || !n.isClickable() || !n.isEnabled()) return childHas;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() < 6 || r.height() < 6) return false;
        // A clickable that fills the whole screen is a background (e.g. the video surface); keep it
        // only as a last resort (it's what OK taps when the player controls are hidden).
        Target t = new Target(n, r);
        t.page = page; t.pageR = pageR; t.row = row; t.rowR = rowR;
        out.add(t);
        return true;
    }

    static boolean isFullScreen(Rect r, int w, int h) {
        return r.width() >= w * 0.95f && r.height() >= h * 0.9f;
    }

    /**
     * The item to select first on a new screen: the biggest one (a profile, a poster, the Play
     * button), not a small corner icon; ties go to the top-left one.
     */
    static Target first(List<Target> all, int w, int h) {
        Target best = null;
        long bestArea = -1;
        for (Target t : all) {
            if (isFullScreen(t.r, w, h)) continue;
            long area = (long) t.r.width() * t.r.height();
            boolean better = area > bestArea * 1.05
                    || (area >= bestArea * 0.95 && (t.r.top < best.r.top - 4
                        || (Math.abs(t.r.top - best.r.top) <= 4 && t.r.left < best.r.left)));
            if (best == null || better) { best = t; bestArea = Math.max(bestArea, area); }
        }
        return best;
    }

    /** The target nearest to {@code from} in the direction of {@code key}, or null. */
    static Target next(List<Target> all, Rect from, int key, int w, int h) {
        Target best = null;
        long bestScore = Long.MAX_VALUE;
        for (Target t : all) {
            Rect c = t.r;
            if (c.equals(from) || isFullScreen(c, w, h)) continue;
            int major, minor;
            boolean beam;
            switch (key) {
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    if (c.centerY() <= from.centerY() + 2 || c.top < from.top + 4) continue;
                    major = Math.max(0, c.top - from.bottom);
                    minor = Math.abs(c.centerX() - from.centerX());
                    beam = c.right > from.left && c.left < from.right;
                    break;
                case KeyEvent.KEYCODE_DPAD_UP:
                    if (c.centerY() >= from.centerY() - 2 || c.bottom > from.bottom - 4) continue;
                    major = Math.max(0, from.top - c.bottom);
                    minor = Math.abs(c.centerX() - from.centerX());
                    beam = c.right > from.left && c.left < from.right;
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    if (c.centerX() <= from.centerX() + 2 || c.left < from.left + 4) continue;
                    major = Math.max(0, c.left - from.right);
                    minor = Math.abs(c.centerY() - from.centerY());
                    beam = c.bottom > from.top && c.top < from.bottom;
                    break;
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (c.centerX() >= from.centerX() - 2 || c.right > from.right - 4) continue;
                    major = Math.max(0, from.left - c.right);
                    minor = Math.abs(c.centerY() - from.centerY());
                    beam = c.bottom > from.top && c.top < from.bottom;
                    break;
                default:
                    return null;
            }
            // Same rule of thumb as Android's FocusFinder: distance along the arrow counts far more
            // than sideways distance, and items in line with the current one win.
            long score = 13L * major * major + (long) minor * minor + (beam ? 0 : 1_000_000L);
            if (score < bestScore) { bestScore = score; best = t; }
        }
        return best;
    }

    /** The list to scroll for this arrow: the page for Up/Down, the item's row for Left/Right. */
    static AccessibilityNodeInfo scroller(Target t, int key) {
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        return vertical ? t.page : t.row;
    }

    private static Rect listRect(Target t, int key) {
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        return vertical ? t.pageR : t.rowR;
    }

    /** {@code t} is in the same list (page or row, by direction) as {@code cur}. */
    static boolean sameList(Target t, Target cur, int key) {
        AccessibilityNodeInfo a = scroller(t, key), b = scroller(cur, key);
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        Rect ra = listRect(t, key), rb = listRect(cur, key);
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        // Rows get recycled while scrolling; for the page, same box = same list.
        return vertical && ra != null && ra.equals(rb);
    }

    /** The list still has room to scroll that way (it offers the scroll action). */
    static boolean canScroll(AccessibilityNodeInfo list, boolean forward) {
        AccessibilityNodeInfo.AccessibilityAction want = forward
                ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
                : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;
        for (AccessibilityNodeInfo.AccessibilityAction a : list.getActionList()) if (a.getId() == want.getId()) return true;
        return false;
    }

    static boolean forward(int key) {
        return key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }
}
