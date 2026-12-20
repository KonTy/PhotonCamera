package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.widget.OverScroller;

import java.util.function.IntConsumer;

/** Notched dial: ticks scroll under a fixed centre marker, flings, and settles on a valid stop. */
public final class TickDialView extends View {
    private static final long HAPTIC_MIN_INTERVAL_MS = 35;
    private final Paint minor = new Paint(Paint.ANTI_ALIAS_FLAG), major = new Paint(Paint.ANTI_ALIAS_FLAG),
            marker = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OverScroller scroller;
    private final float tick;
    private DialScale scale = DialScale.of(0, 0, 0);
    private boolean vertical, dragging, hapticsOn = true;
    private float offset; // px along the scroll axis; index * tick
    private float lastTouch;
    private int lastIndex = -1;
    private long lastHaptic;
    private final DialHaptics haptics = new DialHaptics(getContext());
    private VelocityTracker velocity;
    private IntConsumer onIndex;
    private Runnable onTouchStart;

    public TickDialView(Context c) {
        super(c);
        float dp = c.getResources().getDisplayMetrics().density;
        tick = 12 * dp;
        scroller = new OverScroller(c);
        minor.setColor(0xFFB0B0B0);
        minor.setStrokeWidth(1.5f * dp);
        major.setColor(0xFFFFFFFF);
        major.setStrokeWidth(2f * dp);
        marker.setColor(0xFFFFD54F);
        marker.setStrokeWidth(3f * dp);
        marker.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setVertical(boolean vertical) { this.vertical = vertical; invalidate(); }

    public void setHapticsEnabled(boolean on) { hapticsOn = on; }

    public void setOnIndexChanged(IntConsumer l) { onIndex = l; }

    public void setScale(DialScale s) { cancelMotion(); scale = s; }

    /** A fling belongs only to the binding that started it. */
    void cancelMotion() {
        scroller.forceFinished(true);
        dragging = false;
        if (velocity != null) velocity.recycle();
        velocity = null;
    }

    @Override protected void onDetachedFromWindow() {
        cancelMotion();
        super.onDetachedFromWindow();
    }

    /** Moves to a stop without notifying (used to mirror state from the binding). */
    public void setIndex(int index) {
        if (dragging || !scroller.isFinished()) return;
        lastIndex = scale.clamp(index);
        offset = lastIndex * tick;
        invalidate();
    }

    public int index() { return scale.clamp(Math.round(offset / tick)); }

    private void moveTo(float newOffset) {
        offset = Math.max(0, Math.min((scale.size() - 1) * tick, newOffset));
        int i = index();
        if (i != lastIndex) {
            lastIndex = i;
            long now = SystemClock.uptimeMillis();
            if (DialScale.shouldTick(hapticsOn, now, lastHaptic, HAPTIC_MIN_INTERVAL_MS)) {
                lastHaptic = now;
                haptics.tick();
            }
            if (onIndex != null) onIndex.accept(i);
        }
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        float pos = vertical ? e.getY() : e.getX();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                cancelMotion();
                dragging = true;
                lastTouch = pos;
                velocity = VelocityTracker.obtain();
                velocity.addMovement(e);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!dragging) return false;
                velocity.addMovement(e);
                // Content follows the finger: dragging toward the start raises the value.
                moveTo(offset - (pos - lastTouch));
                lastTouch = pos;
                return true;
            case MotionEvent.ACTION_CANCEL:
                cancelMotion();
                return true;
            case MotionEvent.ACTION_UP:
                if (!dragging) return false;
                dragging = false;
                velocity.addMovement(e);
                velocity.computeCurrentVelocity(1000);
                float v = vertical ? velocity.getYVelocity() : velocity.getXVelocity();
                velocity.recycle();
                velocity = null;
                scroller.fling(Math.round(offset), 0, Math.round(-v), 0, 0,
                        Math.round((scale.size() - 1) * tick), 0, 0);
                // Land on the stop the fling would end on.
                int target = scale.clamp(Math.round(scroller.getFinalX() / tick));
                scroller.forceFinished(true);
                scroller.startScroll(Math.round(offset), 0, Math.round(target * tick - offset), 0, 220);
                postInvalidateOnAnimation();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            moveTo(scroller.getCurrX());
            postInvalidateOnAnimation();
        }
    }

    @Override protected void onDraw(Canvas c) {
        float len = vertical ? getHeight() : getWidth();
        float cross = vertical ? getWidth() : getHeight();
        float mid = len / 2f;
        int from = Math.max(0, (int) Math.floor((offset - mid) / tick));
        int to = Math.min(scale.size() - 1, (int) Math.ceil((offset + mid) / tick));
        for (int i = from; i <= to; i++) {
            float p = mid + i * tick - offset;
            boolean big = scale.isMajor(i);
            float h = cross * (big ? 0.5f : 0.3f);
            float a = (cross - h) / 2f;
            Paint paint = big ? major : minor;
            // Both touch axes increase in screen coordinates. Mirror neither one.
            if (vertical) c.drawLine(a, p, a + h, p, paint);
            else c.drawLine(p, a, p, a + h, paint);
        }
        float m = cross * 0.3f;
        if (vertical) c.drawLine(m / 2f, mid, cross - m / 2f, mid, marker);
        else c.drawLine(mid, m / 2f, mid, cross - m / 2f, marker);
    }
}
