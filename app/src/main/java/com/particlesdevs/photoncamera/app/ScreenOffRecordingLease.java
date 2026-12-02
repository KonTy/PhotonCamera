package com.particlesdevs.photoncamera.app;

import android.app.Activity;
import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.particlesdevs.photoncamera.R;

import java.lang.ref.WeakReference;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

public final class ScreenOffRecordingLease {
    public static final String CHANNEL = "screen_off_recording";
    static final String START = "com.particlesdevs.photoncamera.SCREEN_OFF_RECORDING_START";
    static final String STOP = "com.particlesdevs.photoncamera.SCREEN_OFF_RECORDING_STOP";
    static final String LEASE = "screen_off_recording_lease";
    static final String AUDIO = "screen_off_recording_audio";
    static final String BITRATE = "screen_off_recording_bitrate";
    private static final long CONSENT_TTL_MS = 60_000L;
    private static final long FOREGROUND_PROMOTION_MS = 5_000L;
    private static final Object LOCK = new Object();
    private static final AtomicLong authorization = new AtomicLong();
    private static volatile boolean active;
    private static WeakReference<Activity> consentOwner = new WeakReference<>(null);
    private static boolean consentWithAudio;
    private static long consentAtMs;
    private static long pendingLease;
    private static long pendingBitrateBps;
    private static Runnable foregroundReady;
    private static Runnable foregroundRejected;
    private static Runnable foregroundDeadline;
    private static Handler foregroundHandler;

    private ScreenOffRecordingLease() {}

    public static boolean start(Activity activity) {
        return start(activity, true);
    }

    public static boolean start(Activity activity, boolean withAudio) {
        return start(activity, withAudio, -1, null, null);
    }

    public static boolean start(Activity activity, boolean withAudio, long bitrateBps,
                                Runnable ready, Runnable rejected) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (!(activity instanceof LifecycleOwner)
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.RESUMED)) return false;
        Context context = activity.getApplicationContext();
        if (!canRequest(context, withAudio)) return false;
        if (bitrateBps > 0
                && !ScreenOffRecordingGuard.evaluate(context, bitrateBps).allowed())
            return false;
        if (!notificationsAvailable(context, true)) return false;
        if (!consumeVisibleConsent(activity, withAudio)) return false;
        long lease;
        synchronized (LOCK) {
            if (active) {
                discardVisibleConsent(activity);
                return false;
            }
            lease = authorization.incrementAndGet();
            active = true;
            pendingLease = lease;
            pendingBitrateBps = bitrateBps;
            foregroundReady = ready;
            foregroundRejected = rejected;
            foregroundDeadline = () -> foregroundRejected(lease);
            foregroundHandler = new Handler(Looper.getMainLooper());
            foregroundHandler.postDelayed(
                    foregroundDeadline, FOREGROUND_PROMOTION_MS);
        }
        try {
            Intent intent = new Intent(context, ScreenOffRecordingService.class)
                    .setAction(START).putExtra(LEASE, lease).putExtra(AUDIO, withAudio)
                    .putExtra(BITRATE, bitrateBps);
            ComponentName started;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                started = context.startForegroundService(intent);
            } else {
                started = context.startService(intent);
            }
            if (started != null) return true;
            clearPending(lease);
            invalidate();
            return false;
        } catch (IllegalStateException | SecurityException | NullPointerException error) {
            clearPending(lease);
            invalidate();
            return false;
        }
    }

    public static boolean grantVisibleConsent(Activity activity, boolean withAudio) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (!(activity instanceof LifecycleOwner)
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.RESUMED)) return false;
        synchronized (LOCK) {
            consentOwner = new WeakReference<>(activity);
            consentWithAudio = withAudio;
            consentAtMs = SystemClock.elapsedRealtime();
        }
        return true;
    }

    public static boolean hasVisibleConsent(Activity activity, boolean withAudio) {
        synchronized (LOCK) {
            return consentOwner.get() == activity
                    && consentWithAudio == withAudio
                    && SystemClock.elapsedRealtime() - consentAtMs <= CONSENT_TTL_MS;
        }
    }

    public static void stop(Context context) {
        invalidate();
        cancelVisibleConsent();
        if (context != null) {
            context.getApplicationContext().stopService(
                    new Intent(context, ScreenOffRecordingService.class));
        }
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean canRequest(Context context) {
        return canRequest(context, true);
    }

    public static boolean canRequest(Context context, boolean withAudio) {
        if (context == null
                || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) return false;
        if (withAudio && ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return false;
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        return context.getSystemService(NotificationManager.class) != null
                && NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    public static ScreenOffRecordingGuard.Admission startAdmission(
            Context context, boolean withAudio, long bitrateBps) {
        Objects.requireNonNull(context, "context");
        if (!canRequest(context, withAudio))
            return ScreenOffRecordingGuard.Admission.reject(
                    "screen-off recording permission or notification state is unavailable");
        return ScreenOffRecordingGuard.evaluate(context, bitrateBps);
    }

    public static ScreenOffRecordingGuard.Admission runningAdmission(
            Context context, boolean withAudio, long availableBytes, long bitrateBps) {
        try {
            if (!canRequest(context, withAudio))
                return ScreenOffRecordingGuard.Admission.reject(
                        "screen-off recording permission or notification state is unavailable");
            if (!active)
                return ScreenOffRecordingGuard.Admission.reject(
                        "screen-off recording foreground owner is unavailable");
            return ScreenOffRecordingGuard.evaluate(
                    availableBytes, ScreenOffRecordingGuard.thermalStatus(context), bitrateBps);
        } catch (RuntimeException error) {
            return ScreenOffRecordingGuard.Admission.reject(
                    "screen-off recording runtime admission failed");
        }
    }

    static boolean authorized(long lease) {
        return active && lease != 0 && authorization.get() == lease;
    }

    static long currentLease() {
        return active ? authorization.get() : 0;
    }

    static void invalidate() {
        active = false;
        authorization.incrementAndGet();
        synchronized (LOCK) {
            pendingLease = 0;
            pendingBitrateBps = 0;
            foregroundReady = null;
            foregroundRejected = null;
            if (foregroundHandler != null && foregroundDeadline != null)
                foregroundHandler.removeCallbacks(foregroundDeadline);
            foregroundDeadline = null;
            foregroundHandler = null;
        }
    }

    static void foregroundPromoted(long lease) {
        Runnable callback = null;
        synchronized (LOCK) {
            if (authorized(lease) && pendingLease == lease) {
                callback = foregroundReady;
                pendingLease = 0;
                pendingBitrateBps = 0;
                foregroundReady = null;
                foregroundRejected = null;
                if (foregroundHandler != null && foregroundDeadline != null)
                    foregroundHandler.removeCallbacks(foregroundDeadline);
                foregroundDeadline = null;
                foregroundHandler = null;
            }
        }
        if (callback != null) callback.run();
    }

    static boolean foregroundAdmitted(long lease, Context context, boolean withAudio) {
        if (!authorized(lease)) return false;
        synchronized (LOCK) {
            if (pendingLease != lease) return false;
            long bitrate = pendingBitrateBps;
            if (bitrate > 0) {
                ScreenOffRecordingGuard.Admission admission =
                        ScreenOffRecordingGuard.evaluate(context, bitrate);
                if (!admission.allowed()) return false;
            }
        }
        return canRequest(context, withAudio) && notificationsAvailable(context, false);
    }

    static void foregroundRejected(long lease) {
        Runnable callback = null;
        synchronized (LOCK) {
            if (pendingLease == lease) {
                callback = foregroundRejected;
                pendingLease = 0;
                pendingBitrateBps = 0;
                foregroundReady = null;
                foregroundRejected = null;
                if (foregroundHandler != null && foregroundDeadline != null)
                    foregroundHandler.removeCallbacks(foregroundDeadline);
                foregroundDeadline = null;
                foregroundHandler = null;
            }
        }
        if (authorized(lease)) invalidate();
        if (callback != null) callback.run();
    }

    static boolean notificationsAvailable(Context context, boolean createChannel) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !NotificationManagerCompat.from(context).areNotificationsEnabled())
            return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null && createChannel) {
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, context.getString(R.string.screen_off_recording_channel),
                    NotificationManager.IMPORTANCE_LOW));
            channel = manager.getNotificationChannel(CHANNEL);
        }
        return channel != null && channel.getImportance() >= NotificationManager.IMPORTANCE_LOW;
    }

    private static boolean consumeVisibleConsent(Activity activity, boolean withAudio) {
        synchronized (LOCK) {
            if (!hasVisibleConsent(activity, withAudio)) return false;
            consentOwner.clear();
            consentOwner = new WeakReference<>(null);
            consentAtMs = 0;
            return true;
        }
    }

    public static void cancelVisibleConsent() {
        synchronized (LOCK) {
            consentOwner.clear();
            consentOwner = new WeakReference<>(null);
            consentAtMs = 0;
            consentWithAudio = false;
        }
    }

    public static void cancelVisibleConsent(Activity activity) {
        synchronized (LOCK) {
            if (consentOwner.get() == activity) {
                consentOwner.clear();
                consentOwner = new WeakReference<>(null);
                consentAtMs = 0;
                consentWithAudio = false;
            }
        }
    }

    private static void discardVisibleConsent(Activity activity) {
        cancelVisibleConsent(activity);
    }

    private static void clearPending(long lease) {
        synchronized (LOCK) {
            if (pendingLease == lease) {
                pendingLease = 0;
                pendingBitrateBps = 0;
                foregroundReady = null;
                foregroundRejected = null;
                if (foregroundHandler != null && foregroundDeadline != null)
                    foregroundHandler.removeCallbacks(foregroundDeadline);
                foregroundDeadline = null;
                foregroundHandler = null;
            }
        }
    }
}
