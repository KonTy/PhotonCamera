package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** Box that follows the tracked subject: dashed white while acquiring, solid yellow when focus is locked. */
public class TrackBoxView extends View {
    public static final int NONE = 0, ACQUIRING = 1, LOCKED = 2, LOST = 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private int state = NONE;
    private static final long LOST_SHOW_MS = 700;

    public TrackBoxView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        setVisibility(GONE);
        setClickable(false);
    }

    /** Rect is in window coordinates; state is one of the constants above. Safe on the UI thread only. */
    public void update(int newState, float[] windowRect) {
        removeCallbacks(hide);
        if (newState == NONE || windowRect == null) {
            if (newState == LOST && state != NONE && state != LOST) {
                state = LOST;
                postDelayed(hide, LOST_SHOW_MS);
                invalidate();
                return;
            }
            hide.run();
            return;
        }
        int[] o = new int[2];
        getLocationInWindow(o);
        RectF next = new RectF(windowRect[0] - o[0], windowRect[1] - o[1], windowRect[2] - o[0], windowRect[3] - o[1]);
        if (newState == state && next.equals(box) && getVisibility() == VISIBLE) return;
        box.set(next);
        state = newState;
        setVisibility(VISIBLE);
        invalidate();
    }

    private final Runnable hide = () -> {
        state = NONE;
        setVisibility(GONE);
    };

    int state() { return state; }

    @Override protected void onDraw(Canvas canvas) {
        if (state == NONE || box.isEmpty()) return;
        paint.setColor(state == LOCKED ? 0xFFFFD600 : state == LOST ? 0xFFFF5252 : 0xFFFFFFFF);
        paint.setPathEffect(state == LOCKED ? null : new DashPathEffect(new float[]{18f, 12f}, 0f));
        float r = Math.min(box.width(), box.height()) / 8f;
        canvas.drawRoundRect(box, r, r, paint);
    }
}
