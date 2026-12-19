package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;
import com.particlesdevs.photoncamera.settings.FocusSettings;

/** The single drawer of the track box: redrawn every vsync from a smoothed model, never cleared between tracker updates. */
public class TrackBoxView extends View {
    public static final int NONE = 0, ACQUIRING = 1, LOCKED = 2, LOST = 3, SEARCHING = 4, AREA = 5;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TrackBoxModel model = new TrackBoxModel();
    private final RectF box = new RectF();
    private final DashPathEffect dash = new DashPathEffect(new float[]{18f, 12f}, 0f);
    private int state = NONE;
    private String area;
    private final Paint areaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int TAP_PENDING = 6;
    private long tapAt;
    private float tapX, tapY;

    /** Local finder coordinates, available even before this previously GONE view is laid out. */
    public void beginTap(float x, float y) {
        model.reset();
        tapAt = SystemClock.uptimeMillis();
        tapX = x;
        tapY = y;
        state = TAP_PENDING;
        setVisibility(VISIBLE);
        invalidate();
    }
    // Self-measurement for rig runs: per 2 s, vsyncs where the box was drawn vs tracker updates that left it hidden.
    private int drawnFrames, hiddenUpdates, shownUpdates;
    private long statsAtMs;

    private void note(boolean drawn, boolean updateHidden, boolean updateShown) {
        if (drawn) drawnFrames++;
        if (updateHidden) hiddenUpdates++;
        if (updateShown) shownUpdates++;
        long now = SystemClock.uptimeMillis();
        if (statsAtMs == 0) statsAtMs = now;
        if (now - statsAtMs >= 2000) {
            Log.i("TrackBoxStats", "drawn=" + drawnFrames + " updatesShown=" + shownUpdates
                    + " updatesHidden=" + hiddenUpdates + " state=" + state);
            drawnFrames = hiddenUpdates = shownUpdates = 0;
            statsAtMs = now;
        }
    }

    public TrackBoxView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStyle(Paint.Style.STROKE);
        areaPaint.setStyle(Paint.Style.STROKE);
        areaPaint.setStrokeCap(Paint.Cap.SQUARE);
        paint.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setClickable(false);
    }

    /** This view spans the visible finder, unlike the full-screen GL surface behind it. */
    private float areaX, areaY;
    public void showArea(String policy, float x, float y) {
        if (FocusSettings.divisor(policy) == 0) { update(NONE, null); return; }
        if (state == AREA && policy.equals(area) && areaX == x && areaY == y) return;
        areaX = x;
        areaY = y;
        model.reset();
        state = AREA;
        area = policy;
        setVisibility(VISIBLE);
        invalidate();
    }

    /** Rect is in window coordinates; null rect with LOST/ACQUIRING keeps the last box (held, then faded). UI thread only. */
    public void update(int newState, float[] windowRect) {
        if (state == AREA && windowRect == null) newState = NONE;
        if (newState == NONE) {
            state = NONE;
            model.reset();
            setVisibility(GONE);
            note(false, true, false);
            return;
        }
        note(false, false, true);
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
        if (state == TAP_PENDING) {
            long elapsed = SystemClock.uptimeMillis() - tapAt;
            if (elapsed >= 4500) { update(NONE, null); return; }
            float dp = getResources().getDisplayMetrics().density;
            float side = Math.min(getWidth(), getHeight()) * .14f;
            float margin = side / 2 + 2*dp;
            float x = Math.max(margin, Math.min(getWidth() - margin, tapX));
            float y = Math.max(margin, Math.min(getHeight() - margin, tapY));
            for (int pass = 0; pass < 2; pass++) {
                areaPaint.setStrokeWidth((pass == 0 ? 3.5f : 2f) * dp);
                areaPaint.setColor(pass == 0 ? 0xFF141414 : (elapsed / 300) % 2 == 0 ? 0xFFFFD54F : 0xFFFF5252);
                FocusMarks.corners(canvas, areaPaint, x, y, side, side, 14*dp);
            }
            postInvalidateDelayed(300 - elapsed % 300);
            return;
        }
        if (state == AREA) {
            float dp = getResources().getDisplayMetrics().density;
            int divisor = FocusSettings.divisor(area);
            for (int pass = 0; pass < 2; pass++) {
                areaPaint.setStrokeWidth((pass == 0 ? 2.8f : 1.5f) * dp);
                areaPaint.setColor(pass == 0 ? 0xFF141414 : 0xFFFFFFFF);
                FocusMarks.area(canvas, areaPaint, area, getWidth() * areaX, getHeight() * areaY,
                        getWidth() / (float) divisor, getHeight() * FocusSettings.heightFraction(area), 16 * dp);
            }
            return;
        }
        boolean live = model.step(SystemClock.uptimeMillis());
        if (!live) {
            state = NONE;
            setVisibility(GONE);
            return;
        }
        box.set(model.rect[0], model.rect[1], model.rect[2], model.rect[3]);
        if (!box.isEmpty()) {
            // Foreground stays fully opaque: a held (missing) target turns amber instead of fading.
            boolean held = model.alpha < 1f;
            paint.setColor(state == ACQUIRING || state == AREA ? 0xFFFFFFFF
                    : state == SEARCHING || held ? 0xFFFFD54F : 0xFF00E676);
            paint.setPathEffect(state == ACQUIRING || state == SEARCHING ? dash : null);
            float r = Math.min(box.width(), box.height()) / 8f;
            canvas.drawRoundRect(box, r, r, paint);
            note(true, false, false);
        }
        postInvalidateOnAnimation();
    }
}
