package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.view.PixelCopy;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;

/**
 * Cover over the preview while a mode, lens, fps or resolution switch reconfigures the stream.
 * It shows a small frozen copy of the last frame, scaled up (soft) and dimmed, so the screen never
 * goes black; if the copy fails it falls back to opaque black. The first new frame, or a timeout,
 * removes it.
 */
public final class PreviewBlackout extends View {
    static final long TIMEOUT_MS = 1500L;
    private static final long FADE_OUT_MS = 160L;
    // The first GL draw can precede SurfaceView's window geometry/compositor handoff.
    private static final long SURFACE_SETTLE_MS = 220L;
    private static final long RECALL_TIMEOUT_MS = 12000L;
    private static final int FROZEN_LONG_EDGE = 96;
    private static final int DIM = 0x59000000;
    private static final String TAG = "PreviewBlackout";

    private final PreviewBlackoutState state = new PreviewBlackoutState();
    private final Runnable timeout = this::end;
    private boolean copyShown;
    private boolean holdingRecall;
    private final Runnable copyTimeout = () -> {
        if (state.isActive() && PreviewBlackoutState.copyOverdue(this.beganAt, SystemClock.uptimeMillis(), copyShown)) {
            Log.d(TAG, "copy slow >" + PreviewBlackoutState.COPY_TIMEOUT_MS + "ms, opaque cover");
            showCover();
        }
    };
    private long beganAt;
    private long deadline;
    private GLSurfaceView source;
    private Bitmap frozen;
    private int copyToken;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    public PreviewBlackout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(Color.BLACK);
        setVisibility(INVISIBLE);
    }

    public void setSource(GLSurfaceView view) { source = view; }

    /** Covers the preview before a reconfigure; any thread. */
    public void begin() {
        if (onWrongThread(this::begin)) return;
        if (state.begin()) {
            beganAt = SystemClock.uptimeMillis();
            deadline = 0L;
            animate().cancel();
            // A second transition can start while the first cover is fading. Keep the
            // image rather than copying a surface that may already be tearing down.
            setAlpha(frozen == null ? 0f : 1f);
            setVisibility(VISIBLE);
            if (frozen == null) freezeLastFrame();
            Log.d(TAG, "begin");
        }
        scheduleEnd(TIMEOUT_MS);
    }

    /** Keeps one preview-only cover across both session openings of a saved-mode recall. */
    public void beginSavedModeRecall() {
        if (onWrongThread(this::beginSavedModeRecall)) return;
        holdingRecall = true;
        begin();
        scheduleEnd(RECALL_TIMEOUT_MS);
    }

    public void finishSavedModeRecall() {
        if (onWrongThread(this::finishSavedModeRecall)) return;
        if (!holdingRecall) return;
        holdingRecall = false;
        onFrame();
    }

    /** For live switches that emit no new-stream signal: uncover after a fixed delay. */
    public void endAfter(long ms) {
        if (onWrongThread(() -> endAfter(ms))) return;
        if (state.isActive()) scheduleEnd(ms);
    }

    /** For live switches: replaces any longer safety deadline set by an earlier begin(). */
    public void endIn(long ms) {
        if (onWrongThread(() -> endIn(ms))) return;
        if (!state.isActive()) return;
        deadline = SystemClock.uptimeMillis() + ms;
        removeCallbacks(timeout);
        postDelayed(timeout, ms);
    }

    private void freezeLastFrame() {
        int token = ++copyToken;
        copyShown = false;
        removeCallbacks(copyTimeout);
        GLSurfaceView view = source;
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0 || !view.getHolder().getSurface().isValid()) {
            Log.d(TAG, "copy skipped, opaque cover");
            showCover();
            return;
        }
        postDelayed(copyTimeout, PreviewBlackoutState.COPY_TIMEOUT_MS);
        float scale = FROZEN_LONG_EDGE / (float) Math.max(view.getWidth(), view.getHeight());
        Bitmap target = Bitmap.createBitmap(Math.max(1, Math.round(view.getWidth() * scale)),
                Math.max(1, Math.round(view.getHeight() * scale)), Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(view, target, result -> {
                if (token != copyToken || !state.isActive()) {
                    target.recycle();
                    return;
                }
                Log.d(TAG, "copy result=" + result + " late=" + copyShown);
                if (result == PixelCopy.SUCCESS) {
                    frozen = target;
                    invalidate();
                } else {
                    target.recycle();
                }
                showCover();
            }, new Handler(Looper.getMainLooper()));
        } catch (RuntimeException e) {
            Log.d(TAG, "copy failed " + e);
            target.recycle();
            showCover();
        }
    }

    /** Makes the cover visible; without a frozen frame it is the opaque dark background. */
    private void showCover() {
        copyShown = true;
        removeCallbacks(copyTimeout);
        setAlpha(1f);
    }

    private void releaseFrozen() {
        Bitmap old = frozen;
        frozen = null;
        if (old != null) old.recycle();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Bitmap bitmap = frozen;
        if (bitmap == null || bitmap.isRecycled()) return;
        canvas.drawBitmap(bitmap, null, new android.graphics.Rect(0, 0, getWidth(), getHeight()), paint);
        canvas.drawColor(DIM);
    }

    private void scheduleEnd(long ms) {
        long now = SystemClock.uptimeMillis();
        long next = PreviewBlackoutState.extendDeadline(deadline, now, ms);
        if (next == deadline && deadline > now) return;
        deadline = next;
        removeCallbacks(timeout);
        postDelayed(timeout, next - now);
    }

    /** A new preview frame arrived. */
    public void onFrame() {
        if (onWrongThread(this::onFrame)) return;
        if (!state.isActive() || holdingRecall) return;
        long now = SystemClock.uptimeMillis();
        long wait = Math.max(SURFACE_SETTLE_MS, PreviewBlackoutState.holdRemaining(beganAt, now));
        deadline = now + wait;
        removeCallbacks(timeout);
        postDelayed(timeout, wait);
    }

    /** The preview surface is gone; nothing to cover. */
    public void reset() {
        if (onWrongThread(this::reset)) return;
        holdingRecall = false;
        state.end();
        copyToken++;
        removeCallbacks(timeout);
        removeCallbacks(copyTimeout);
        animate().cancel();
        setVisibility(INVISIBLE);
        releaseFrozen();
    }

    private void end() {
        removeCallbacks(timeout);
        deadline = 0L;
        holdingRecall = false;
        if (!state.end()) return;
        copyToken++;
        Log.d(TAG, "end ms=" + (SystemClock.uptimeMillis() - beganAt));
        animate().cancel();
        animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction(() -> {
            if (!state.isActive()) {
                setVisibility(INVISIBLE);
                releaseFrozen();
            }
        });
    }

    private boolean onWrongThread(Runnable retry) {
        if (Looper.myLooper() == Looper.getMainLooper()) return false;
        post(retry);
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(timeout);
        animate().cancel();
        super.onDetachedFromWindow();
    }
}
