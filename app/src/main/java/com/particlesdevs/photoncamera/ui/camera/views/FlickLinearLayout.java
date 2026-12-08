package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

import java.util.function.IntConsumer;

/** Linear layout that turns a fast drag along one axis into a single flick event; taps pass through to children. */
public class FlickLinearLayout extends LinearLayout {
    private static final float MIN_VELOCITY_DP_S = 700f;
    private final int slop;
    private final float minVelocity;
    /** Landscape screens flick horizontally (-1 left / +1 right), portrait vertically (-1 up / +1 down). */
    private boolean horizontal = true;
    private IntConsumer onFlick;
    private VelocityTracker tracker;
    private float downX, downY;
    private boolean flicking;

    public FlickLinearLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        minVelocity = MIN_VELOCITY_DP_S * context.getResources().getDisplayMetrics().density;
    }

    public void setOnFlick(IntConsumer onFlick) { this.onFlick = onFlick; }

    /** Returns -1/+1 for a flick along the axis, or 0 when too slow or off-axis. */
    static int classify(float vAxis, float vCross, float minVelocity) {
        if (Math.abs(vAxis) < minVelocity || Math.abs(vAxis) < 1.5f * Math.abs(vCross)) return 0;
        return vAxis < 0 ? -1 : 1;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        if (onFlick == null) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() instanceof android.view.View) {
                    android.view.View p = (android.view.View) getParent();
                    horizontal = p.getWidth() > p.getHeight();
                }
                downX = e.getX();
                downY = e.getY();
                flicking = false;
                if (tracker != null) tracker.recycle();
                tracker = VelocityTracker.obtain();
                tracker.addMovement(e);
                break;
            case MotionEvent.ACTION_MOVE:
                if (tracker == null) break;
                tracker.addMovement(e);
                float along = horizontal ? e.getX() - downX : e.getY() - downY;
                float cross = horizontal ? e.getY() - downY : e.getX() - downX;
                if (Math.abs(along) > slop && Math.abs(along) > Math.abs(cross)) {
                    flicking = true;
                    return true;
                }
                break;
            default:
                release();
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!flicking || tracker == null) return onFlick != null;
        tracker.addMovement(e);
        if (e.getActionMasked() == MotionEvent.ACTION_UP) {
            tracker.computeCurrentVelocity(1000);
            float vx = tracker.getXVelocity(), vy = tracker.getYVelocity();
            int dir = horizontal ? classify(vx, vy, minVelocity) : classify(vy, vx, minVelocity);
            if (dir != 0) onFlick.accept(dir);
            release();
        } else if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            release();
        }
        return true;
    }

    private void release() {
        flicking = false;
        if (tracker != null) { tracker.recycle(); tracker = null; }
    }
}
