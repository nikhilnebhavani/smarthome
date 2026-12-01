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

    /** Returns the total area of the targets found in this subtree (0 = none). */
    private static long collect(AccessibilityNodeInfo n, List<Target> out, int w, int h, int depth,
                                AccessibilityNodeInfo page, Rect pageR, AccessibilityNodeInfo row, Rect rowR) {
        if (n == null || depth > 40 || !n.isVisibleToUser()) return 0;
        // Walking down from the root is reliable; walking up with getParent() isn't on this TV.
        if (n.isScrollable()) {
            Rect b = new Rect();
            n.getBoundsInScreen(b);
            if (page == null) { page = n; pageR = b; }
            if (b.width() > b.height() && n != page) { row = n; rowR = b; }
        }
        long childArea = 0;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c != null) childArea += collect(c, out, w, h, depth + 1, page, pageR, row, rowR);
        }
        if (!n.isClickable() || !n.isEnabled()) return childArea;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() < 6 || r.height() < 6) return childArea;
        long area = (long) r.width() * r.height();
        // A clickable box holding other clickable items: keep it only if those items cover little of
        // it (a Netflix poster with small (i) and ⋮ buttons), not if it is just a wrapper.
        // Big banners (Netflix's top banner holding Play) stay out, so their buttons are reachable.
        if (childArea > 0 && (childArea * 2 > area || r.width() > w / 2)) return childArea;
        Target t = new Target(n, r);
        t.page = page; t.pageR = pageR; t.row = row; t.rowR = rowR;
        out.add(t);
        return childArea + area;
    }

    static boolean isFullScreen(Rect r, int w, int h) {
        return r.width() >= w * 0.95f && r.height() >= h * 0.9f;
    }

    /**
     * The item to select first on a new screen: the biggest one (a profile, a poster, the Play
     * button), not a small corner icon; ties go to the top-left one.
     */
    static Target first(List<Target> all, int w, int h) {
        // Prefer the scrolling content (posters, Play) over fixed bars (Netflix's bottom tabs).
        boolean anyInPage = false;
        for (Target t : all) if (t.page != null && !isFullScreen(t.r, w, h) && t.r.height() > 24) { anyInPage = true; break; }
        Target best = null;
        long bestArea = -1;
        for (Target t : all) {
            if (isFullScreen(t.r, w, h)) continue;
            if (anyInPage && (t.page == null || t.r.height() <= 24)) continue;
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
            if (from.contains(c)) continue;   // the current poster's own small buttons: move past them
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

    /**
     * How far the list moved between two snapshots (along the arrow's axis), worked out from items
     * whose title (content description) appears exactly once in both and is fully shown both times.
     * Null if no such item exists. Uses the median, so one odd item doesn't matter.
     */
    static Integer distanceMoved(List<Target> before, List<Target> after, int key) {
        boolean vertical = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN;
        java.util.Map<String, Rect> a = unique(before), b = unique(after);
        List<Integer> d = new ArrayList<>();
        for (java.util.Map.Entry<String, Rect> e : a.entrySet()) {
            Rect r2 = b.get(e.getKey());
            Rect r1 = e.getValue();
            if (r2 == null || r1.width() != r2.width() || r1.height() != r2.height()) continue;   // cut off: unreliable
            d.add(vertical ? r2.top - r1.top : r2.left - r1.left);
        }
        if (d.isEmpty()) return null;
        java.util.Collections.sort(d);
        return d.get(d.size() / 2);
    }

    private static java.util.Map<String, Rect> unique(List<Target> list) {
        java.util.Map<String, Rect> m = new java.util.HashMap<>();
        java.util.Set<String> dup = new java.util.HashSet<>();
        for (Target t : list) {
            if (t.page == null) continue;   // fixed bars don't move: only items in the scrolling page count
            CharSequence cd = t.node.getContentDescription();
            if (cd == null || cd.length() < 2) continue;
            String k = cd.toString();
            if (m.containsKey(k)) dup.add(k); else m.put(k, t.r);
        }
        for (String k : dup) m.remove(k);
        return m;
    }

    static boolean forward(int key) {
        return key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_DPAD_RIGHT;
    }
}
