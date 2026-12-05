package com.particlesdevs.photoncamera.app;

import com.particlesdevs.photoncamera.util.UserMessages;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationChannelGroup;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.Toast;

import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.util.Log;

import java.util.concurrent.atomic.AtomicLong;

/** Explicit visible-user authorization, not a persisted permission to restart a service. */
public final class CameraReadyMode {
    public static final String KEY = "pref_camera_ready_mode";
    static final String CHANNEL = "camera_ready";
    static final String START = "com.particlesdevs.photoncamera.READY_START";
    static final String STOP = "com.particlesdevs.photoncamera.READY_STOP";
    static final String LEASE = "ready_lease";
    private static final AtomicLong authorization = new AtomicLong();
    private static volatile boolean requested;

    private CameraReadyMode() {}

    public static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences("camera-ready-mode", Context.MODE_PRIVATE);
    }

    public static boolean selected(Context context) {
        return requested && "1".equals(preferences(context).getString(KEY, "0"));
    }

    static void setSelected(Context context, boolean selected) {
        requested = selected;
        preferences(context).edit().putString(KEY, selected ? "1" : "0").apply();
    }

    static boolean authorized(long lease) {
        return lease != 0 && authorization.get() == lease;
    }

    static long currentLease() {
        return requested ? authorization.get() : 0;
    }

    static void invalidate() {
        authorization.incrementAndGet();
    }

    public static boolean enable(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()
                || !(activity instanceof LifecycleOwner)
                || !((LifecycleOwner) activity).getLifecycle().getCurrentState()
                .isAtLeast(Lifecycle.State.RESUMED)) {
            report(activity, R.string.camera_ready_not_visible);
            return false;
        }
        Context context = activity.getApplicationContext();
        try {
            if (!notificationsAvailable(context, true)) {
                disable(context);
                report(context, R.string.camera_ready_notifications_required);
                return false;
            }
            long lease = authorization.incrementAndGet();
            setSelected(context, true);
            Intent intent = new Intent(context, CameraReadyService.class).setAction(START)
                    .putExtra(LEASE, lease);
            if (context.startForegroundService(intent) == null) {
                disable(context);
                report(context, R.string.camera_ready_start_failed);
                return false;
            }
            return true;
        } catch (IllegalStateException | IllegalArgumentException | SecurityException error) {
            disable(context);
            Log.e("CameraReadyMode", "Foreground retention start rejected", error);
            report(context, R.string.camera_ready_start_failed);
            return false;
        }
    }

    public static void disable(Context context) {
        Context app = context.getApplicationContext();
        invalidate();
        setSelected(app, false);
        app.stopService(new Intent(app, CameraReadyService.class));
    }

    static boolean notificationsAvailable(Context context, boolean createChannel) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null) return false;
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        if (channel == null && createChannel) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                    context.getString(R.string.camera_ready_channel), NotificationManager.IMPORTANCE_LOW));
            channel = manager.getNotificationChannel(CHANNEL);
        }
        if (channel == null || channel.getImportance() < NotificationManager.IMPORTANCE_LOW) return false;
        if (Build.VERSION.SDK_INT >= 28 && channel.getGroup() != null) {
            NotificationChannelGroup group = manager.getNotificationChannelGroup(channel.getGroup());
            if (group != null && group.isBlocked()) return false;
        }
        return true;
    }

    static void report(Context context, int message) {
        Log.e("CameraReadyMode", context.getString(message));
        UserMessages.show(context, message, Toast.LENGTH_LONG);
    }
}
