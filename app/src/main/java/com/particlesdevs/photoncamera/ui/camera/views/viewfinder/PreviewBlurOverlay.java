package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.Log;
import android.view.PixelCopy;
import android.view.View;

/**
 * Freezes the last preview frame, blurs it and hides the stream reconfiguration behind it;
 * the first new frame fades it out. The snapshot is a small downscaled copy, which is
 * itself a blur on every API level; API 31+ adds a RenderEffect blur on top.
 */
public final class PreviewBlurOverlay extends View {
    static final long TIMEOUT_MS = 1500L;
    private static final long FADE_IN_MS = 90L;
    private static final long FADE_OUT_MS = 260L;
    private static final int DOWNSCALE = 12;

    private final PreviewBlurState state = new PreviewBlurState();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF dest = new RectF();
    private final Runnable timeout = this::end;
    private Bitmap bitmap;
    private long beganAt;
    private long deadline;

    public PreviewBlurOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        setVisibility(INVISIBLE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRenderEffect(RenderEffect.createBlurEffect(
                    28f, 28f, Shader.TileMode.CLAMP));
        }
    }

    /** Freezes and blurs the preview before a reconfigure; any thread. */
    public void begin(GLPreview source) {
        if (onWrongThread(() -> begin(source))) return;
        int gen = state.begin();
        Log.d("PreviewBlur", "begin gen=" + gen);
        if (gen < 0) {
            // Already blurred: a further reconfigure only extends the same transition.
            if (state.isActive()) scheduleEnd(TIMEOUT_MS);
            return;
        }
        beganAt = android.os.SystemClock.uptimeMillis();
        deadline = 0L;
        int w = source.getWidth();
        int h = source.getHeight();
        if (w <= 0 || h <= 0 || !source.getHolder().getSurface().isValid()) {
            state.end();
            return;
        }
        int[] src = new int[2];
        int[] own = new int[2];
        source.getLocationInWindow(src);
        getLocationInWindow(own);
        dest.set(src[0] - own[0], src[1] - own[1],
                src[0] - own[0] + w, src[1] - own[1] + h);
        Bitmap copy = Bitmap.createBitmap(
                Math.max(1, w / DOWNSCALE), Math.max(1, h / DOWNSCALE),
                Bitmap.Config.ARGB_8888);
        scheduleEnd(TIMEOUT_MS);
        try {
            PixelCopy.request(source, copy, result -> {
                Log.d("PreviewBlur", "snapshot result=" + result);
                if (result == PixelCopy.SUCCESS && state.snapshotReady(gen)) {
                    bitmap = copy;
                    animate().cancel();
                    if (getVisibility() != VISIBLE) setAlpha(0f);
                    setVisibility(VISIBLE);
                    invalidate();
                    animate().alpha(1f).setDuration(FADE_IN_MS);
                } else if (result != PixelCopy.SUCCESS) {
                    end();
                }
            }, getHandler() != null ? getHandler() : new Handler(Looper.getMainLooper()));
        } catch (IllegalArgumentException e) {
            end();
        }
    }

    /** For live switches that emit no new-stream signal: unblur after a fixed delay. */
    public void endAfter(long ms) {
        if (onWrongThread(() -> endAfter(ms))) return;
        scheduleEnd(ms);
    }

    private void scheduleEnd(long ms) {
        long now = android.os.SystemClock.uptimeMillis();
        long next = PreviewBlurState.extendDeadline(deadline, now, ms);
        if (next == deadline && deadline > now) return;
        deadline = next;
        removeCallbacks(timeout);
        postDelayed(timeout, next - now);
    }

    /** A new preview frame arrived: remember it and unblur. */
    public void onFrame() {
        if (onWrongThread(this::onFrame)) return;
        state.frameObserved();
        if (!state.isActive()) return;
        long wait = PreviewBlurState.holdRemaining(beganAt, android.os.SystemClock.uptimeMillis());
        if (wait > 0) {
            // A frame from the old stream: unblur once, after the minimum hold.
            deadline = android.os.SystemClock.uptimeMillis() + wait;
            removeCallbacks(timeout);
            postDelayed(timeout, wait);
        } else {
            end();
        }
    }

    /** The preview surface is gone; there is no frame to freeze until a new one arrives. */
    public void reset() {
        if (onWrongThread(this::reset)) return;
        state.reset();
        hideNow();
    }

    private void end() {
        Log.d("PreviewBlur", "end");
        removeCallbacks(timeout);
        deadline = 0L;
        if (!state.end()) return;
        animate().cancel();
        animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction(() -> {
            if (!state.isActive()) hideNow();
        });
    }

    private void hideNow() {
        removeCallbacks(timeout);
        animate().cancel();
        setVisibility(INVISIBLE);
        bitmap = null;
    }

    private boolean onWrongThread(Runnable retry) {
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        post(retry);
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (bitmap != null) canvas.drawBitmap(bitmap, null, dest, paint);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(timeout);
        animate().cancel();
        super.onDetachedFromWindow();
    }
}
