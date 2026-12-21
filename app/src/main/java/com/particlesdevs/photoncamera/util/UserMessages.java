package com.particlesdevs.photoncamera.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

/** Single path for on-screen messages: every toast is also logged and repeats are collapsed. */
public final class UserMessages {
    public static final String TAG = "PhotonUserMsg";
    static final long REPEAT_WINDOW_MS = 6000;

    private static String lastText;
    private static long lastShownMs = Long.MIN_VALUE;
    private static Toast current;
    private static java.lang.ref.WeakReference<NoticeBanner> banner;
    private static Object finalizing;
    private static final String FINALIZING = "Finalizing video, keep the app open…";

    /** The foreground camera activity registers its banner; without one messages fall back to Toasts. */
    public static void setBanner(NoticeBanner b) {
        banner = b == null ? null : new java.lang.ref.WeakReference<>(b);
        if (b != null && finalizing != null) b.progress(FINALIZING, true);
    }

    /** A fast stop should never flash a warning. Completion removes only this take's notice. */
    public static void videoFinalizing(Object ticket, boolean active) {
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> {
            if (active) {
                finalizing = ticket;
                main.postDelayed(() -> {
                    NoticeBanner b = banner == null ? null : banner.get();
                    if (b != null && finalizing == ticket) b.progress(FINALIZING, true);
                }, 300);
            } else if (finalizing == ticket) {
                finalizing = null;
                NoticeBanner b = banner == null ? null : banner.get();
                if (b != null) b.progress(FINALIZING, false);
            }
        });
    }

    private UserMessages() {}

    /** Pure policy: an identical message inside the window is suppressed. */
    static boolean shouldShow(String text, String lastText, long lastShownMs, long nowMs) {
        return lastText == null || !lastText.equals(text) || nowMs - lastShownMs >= REPEAT_WINDOW_MS;
    }

    public static void show(Context context, CharSequence text, int duration) {
        if (context == null || text == null) return;
        String msg = text.toString();
        Log.w(TAG, msg);
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        new Handler(Looper.getMainLooper()).post(() -> {
            NoticeBanner b = banner == null ? null : banner.get();
            if (b != null) {
                b.post(msg, true);
                return;
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (!shouldShow(msg, lastText, lastShownMs, now)) return;
            lastText = msg;
            lastShownMs = now;
            if (current != null) current.cancel();
            current = Toast.makeText(app, msg, duration);
            current.show();
        });
    }

    /** Neutral, auto-dismissing note for automatic setting adjustments; never styled as an error. */
    public static void info(CharSequence text) {
        if (text == null) return;
        String msg = text.toString();
        Log.i(TAG, msg);
        new Handler(Looper.getMainLooper()).post(() -> {
            NoticeBanner b = banner == null ? null : banner.get();
            if (b != null) b.postInfo(msg);
        });
    }

    /** Clears stale banners, e.g. once a recording has actually started. */
    public static void clearBanner() {
        new Handler(Looper.getMainLooper()).post(() -> {
            NoticeBanner b = banner == null ? null : banner.get();
            if (b != null) b.dismissAll();
        });
    }

    /** Forgets the last message so tests are not affected by repeats from earlier tests. */
    public static void resetRepeatWindow() {
        lastText = null;
        lastShownMs = Long.MIN_VALUE;
        current = null;
    }

    public static void show(Context context, int stringRes, int duration) {
        if (context != null) show(context, context.getString(stringRes), duration);
    }
}
