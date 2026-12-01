package com.smarthome.tvbridge;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import android.view.WindowManager;

/**
 * A white rounded frame drawn over the item that has the remote's focus.
 *
 * Phone apps (Netflix's phone app on this TV) do move focus with the arrow keys, but draw no
 * highlight, so you can't see what is selected. This full-screen, see-through, untouchable
 * accessibility overlay draws one. All methods must run on the main thread.
 */
final class FocusFrame extends View {

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private final WindowManager wm;
    private boolean attached;

    FocusFrame(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(3 * d);
        ring.setColor(0xFFFFFFFF);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeWidth(7 * d);
        glow.setColor(0x66000000);   // dark edge so the frame shows on white pictures too
        wm = c.getSystemService(WindowManager.class);
    }

    /** Show the frame around {@code r} (screen coordinates), or hide it when {@code r} is null/empty. */
    void moveTo(Rect r) {
        if (r == null || r.width() < 8 || r.height() < 8) { hide(); return; }
        // Not around the whole screen: that's a page container, not a selectable item.
        if (r.width() >= getScreenW() * 0.95f && r.height() >= getScreenH() * 0.9f) { hide(); return; }
        float pad = 3 * getResources().getDisplayMetrics().density;
        box.set(r.left - pad, r.top - pad, r.right + pad, r.bottom + pad);
        if (!attached) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.setTitle("TVBridgeFocusFrame");
            try { wm.addView(this, lp); attached = true; } catch (Exception e) { return; }
        }
        setVisibility(VISIBLE);
        invalidate();
    }

    void hide() {
        if (attached && getVisibility() != GONE) setVisibility(GONE);
    }

    void remove() {
        if (attached) {
            try { wm.removeView(this); } catch (Exception ignored) { }
            attached = false;
        }
    }

    private int getScreenW() { return getResources().getDisplayMetrics().widthPixels; }
    private int getScreenH() { return getResources().getDisplayMetrics().heightPixels; }

    @Override
    protected void onDraw(Canvas c) {
        float rad = 8 * getResources().getDisplayMetrics().density;
        c.drawRoundRect(box, rad, rad, glow);
        c.drawRoundRect(box, rad, rad, ring);
    }
}
