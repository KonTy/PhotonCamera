package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.graphics.Color;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.View;

/**
 * Opaque black cover over the preview while a mode or aspect switch reconfigures the stream.
 * Shown immediately, no snapshot or animation; the first new frame (or a timeout) removes it.
 */
public final class PreviewBlackout extends View {
    static final long TIMEOUT_MS = 1500L;
    private static final long FADE_OUT_MS = 80L;
    private static final String TAG = "PreviewBlackout";

    private final PreviewBlackoutState state = new PreviewBlackoutState();
    private final Runnable timeout = this::end;
    private long beganAt;
    private long deadline;

    public PreviewBlackout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setBackgroundColor(Color.BLACK);
        setVisibility(INVISIBLE);
    }

    /** Covers the preview before a reconfigure; any thread. */
    public void begin() {
        if (onWrongThread(this::begin)) return;
        if (state.begin()) {
            beganAt = SystemClock.uptimeMillis();
            deadline = 0L;
            animate().cancel();
            setAlpha(1f);
            setVisibility(VISIBLE);
            Log.d(TAG, "begin");
        }
        scheduleEnd(TIMEOUT_MS);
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
        if (!state.isActive()) return;
        long wait = PreviewBlackoutState.holdRemaining(beganAt, SystemClock.uptimeMillis());
        if (wait > 0) {
            deadline = SystemClock.uptimeMillis() + wait;
            removeCallbacks(timeout);
            postDelayed(timeout, wait);
        } else {
            end();
        }
    }

    /** The preview surface is gone; nothing to cover. */
    public void reset() {
        if (onWrongThread(this::reset)) return;
        state.end();
        removeCallbacks(timeout);
        animate().cancel();
        setVisibility(INVISIBLE);
    }

    private void end() {
        removeCallbacks(timeout);
        deadline = 0L;
        if (!state.end()) return;
        Log.d(TAG, "end ms=" + (SystemClock.uptimeMillis() - beganAt));
        animate().cancel();
        animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction(() -> {
            if (!state.isActive()) setVisibility(INVISIBLE);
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
