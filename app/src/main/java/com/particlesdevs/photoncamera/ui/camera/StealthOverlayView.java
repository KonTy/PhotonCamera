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

/** Pure black full-screen cover with a dim blinking red dot driven by the real recorder state. */
final class StealthOverlayView extends View {
    private static final int DOT_RED = 0xFF8A0000;
    private static final int WARN = 0xFFFF9000;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final BooleanSupplier recording;
    private final Runnable onExit;
    private final long startMs = SystemClock.elapsedRealtime();
    private final GestureDetector doubleTap;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            invalidate();
            postDelayed(this, 500L);
        }
    };

    StealthOverlayView(Context context, BooleanSupplier recording, Runnable onExit) {
        super(context);
        this.recording = recording;
        this.onExit = onExit;
        setBackgroundColor(Color.BLACK);
        paint.setTextAlign(Paint.Align.CENTER);
        doubleTap = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                StealthOverlayView.this.onExit.run();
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
        float[] pos = StealthDotPlanner.position(StealthDotPlanner.step(elapsed));
        float cx = pos[0] * getWidth();
        float cy = pos[1] * getHeight();
        float r = getResources().getDisplayMetrics().density * 5f;
        StealthDotPlanner.Indicator ind = StealthDotPlanner.indicator(recording.getAsBoolean(), elapsed);
        if (ind == StealthDotPlanner.Indicator.HIDDEN) return;
        if (ind == StealthDotPlanner.Indicator.DOT) {
            paint.setColor(DOT_RED);
            canvas.drawCircle(cx, cy, r, paint);
        } else {
            // Recorder stopped or failed: steady warning, not a blink.
            paint.setColor(WARN);
            canvas.drawCircle(cx, cy, r * 1.6f, paint);
            paint.setTextSize(r * 4f);
            canvas.drawText("Recording stopped - double-tap to exit",
                    getWidth() / 2f, getHeight() / 2f, paint);
        }
    }
}
