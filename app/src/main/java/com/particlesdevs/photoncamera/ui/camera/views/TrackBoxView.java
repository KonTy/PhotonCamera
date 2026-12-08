package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/** The single drawer of the track box: redrawn every vsync from a smoothed model, never cleared between tracker updates. */
public class TrackBoxView extends View {
    public static final int NONE = 0, ACQUIRING = 1, LOCKED = 2, LOST = 3, SEARCHING = 4;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TrackBoxModel model = new TrackBoxModel();
    private final RectF box = new RectF();
    private int state = NONE;

    public TrackBoxView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setClickable(false);
    }

    /** Rect is in window coordinates; null rect with LOST/ACQUIRING keeps the last box (held, then faded). UI thread only. */
    public void update(int newState, float[] windowRect) {
        if (newState == NONE) {
            state = NONE;
            model.reset();
            setVisibility(GONE);
            return;
        }
        if (windowRect != null) {
            int[] o = new int[2];
            getLocationInWindow(o);
            state = newState;
            model.setTarget(new float[]{windowRect[0] - o[0], windowRect[1] - o[1],
                    windowRect[2] - o[0], windowRect[3] - o[1]}, SystemClock.uptimeMillis());
        }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        postInvalidateOnAnimation();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (state == NONE) return;
        boolean live = model.step(SystemClock.uptimeMillis());
        if (!live) {
            state = NONE;
            setVisibility(GONE);
            return;
        }
        box.set(model.rect[0], model.rect[1], model.rect[2], model.rect[3]);
        if (!box.isEmpty()) {
            paint.setColor(state == ACQUIRING ? 0xFFFFFFFF : state == SEARCHING ? 0xFFFFD54F : 0xFF00E676);
            paint.setAlpha(Math.round(255 * model.alpha));
            paint.setPathEffect(state == ACQUIRING || state == SEARCHING ? new DashPathEffect(new float[]{18f, 12f}, 0f) : null);
            float r = Math.min(box.width(), box.height()) / 8f;
            canvas.drawRoundRect(box, r, r, paint);
        }
        postInvalidateOnAnimation();
    }
}
