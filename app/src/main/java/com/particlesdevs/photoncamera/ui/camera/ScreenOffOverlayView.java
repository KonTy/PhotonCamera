package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.util.function.BooleanSupplier;

/** Pure black full-screen cover with a blinking pure-red dot (no text) driven by the real recorder state. */
final class ScreenOffOverlayView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final BooleanSupplier recording;
    private final Runnable onExit;
    private long stoppedSinceMs = -1L;
    private final long startMs = SystemClock.elapsedRealtime();
    private final GestureDetector doubleTap;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            invalidate();
            postDelayed(this, 100L);
        }
    };

    ScreenOffOverlayView(Context context, BooleanSupplier recording, Runnable onExit) {
        super(context);
        this.recording = recording;
        this.onExit = onExit;
        setBackgroundColor(Color.BLACK);
        doubleTap = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                ScreenOffOverlayView.this.onExit.run();
                return true;
            }
        });
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(tick);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        return doubleTap.onTouchEvent(event) || true;
    }

    @Override protected void onDraw(Canvas canvas) {
        long elapsed = SystemClock.elapsedRealtime() - startMs;
        boolean rec = recording.getAsBoolean();
        if (rec) stoppedSinceMs = -1L;
        else if (stoppedSinceMs < 0) stoppedSinceMs = elapsed;
        if (!rec && RecordingIndicatorPlanner.shouldAutoExit(elapsed - stoppedSinceMs)) {
            post(onExit);
            return;
        }
        RecordingIndicatorPlanner.Frame f = RecordingIndicatorPlanner.frame(rec, elapsed);
        if (!f.visible) return;
        float[] pos = RecordingIndicatorPlanner.position(RecordingIndicatorPlanner.step(elapsed));
        paint.setColor(f.color);
        canvas.drawCircle(pos[0] * getWidth(), pos[1] * getHeight(),
                getResources().getDisplayMetrics().density * 3.5f * f.radiusScale, paint);
    }
}
