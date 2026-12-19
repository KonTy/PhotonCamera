package com.particlesdevs.photoncamera.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.ui.SplashActivity;
import com.particlesdevs.photoncamera.util.Log;

/** A user-visible process-priority lease. No hardware, workers, timers or cache owners. */
public final class CameraReadyService extends Service {
    static final int NOTIFICATION = 27211;
    private long lease;
    private boolean listening;
    private boolean receiverRegistered;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener =
            (preferences, key) -> {
                if (CameraReadyMode.KEY.equals(key) && !CameraReadyMode.selected(this)) retire();
            };
    private final BroadcastReceiver notificationChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!CameraReadyMode.notificationsAvailable(context, false)) {
                CameraReadyMode.report(context, R.string.camera_ready_notifications_required);
                retire();
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        lease = CameraReadyMode.currentLease();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || CameraReadyMode.STOP.equals(intent.getAction())) {
            retire();
            return START_NOT_STICKY;
        }
        if (CameraReadyMode.START.equals(intent.getAction())
                && !CameraReadyMode.authorized(intent.getLongExtra(CameraReadyMode.LEASE, 0))
                && CameraReadyMode.selected(this)) {
            Log.w("CameraReadyService", "Superseded foreground retention start ignored");
            return START_NOT_STICKY;
        }
        if (!CameraReadyMode.START.equals(intent.getAction())
                || !CameraReadyMode.authorized(intent.getLongExtra(CameraReadyMode.LEASE, 0))
                || !CameraReadyMode.selected(this)) {
            Log.w("CameraReadyService", "Unrequested foreground retention start rejected");
            retire();
            return START_NOT_STICKY;
        }
        lease = intent.getLongExtra(CameraReadyMode.LEASE, 0);
        try {
            if (!CameraReadyMode.notificationsAvailable(this, false)) {
                CameraReadyMode.report(this, R.string.camera_ready_notifications_required);
                retire();
                return START_NOT_STICKY;
            }
            Notification notification = notification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION, notification);
            }
            if (!listening) {
                CameraReadyMode.preferences(this).registerOnSharedPreferenceChangeListener(preferenceListener);
                listening = true;
            }
            if (Build.VERSION.SDK_INT >= 28 && !receiverRegistered) {
                IntentFilter filter = new IntentFilter(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED);
                filter.addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED);
                filter.addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_GROUP_BLOCK_STATE_CHANGED);
                ContextCompat.registerReceiver(this, notificationChanges, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
                receiverRegistered = true;
            }
        } catch (IllegalStateException | IllegalArgumentException | SecurityException error) {
            Log.e("CameraReadyService", "Foreground retention unavailable", error);
            CameraReadyMode.report(this, R.string.camera_ready_start_failed);
            retire();
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        Context app = getApplicationContext();
        Intent launch = new Intent(app, SplashActivity.class).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        PendingIntent open = PendingIntent.getActivity(app, 0, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(app, 1,
                new Intent(app, CameraReadyService.class).setAction(CameraReadyMode.STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(app, CameraReadyMode.CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(getString(R.string.camera_ready_notification_title))
                .setContentText(getString(R.string.camera_ready_notification_text))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(
                        getString(R.string.camera_ready_notification_text)))
                .setContentIntent(open)
                .addAction(0, getString(R.string.camera_ready_stop), stop)
                .setOngoing(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build();
    }

    private void retire() {
        CameraReadyMode.invalidate();
        stopForeground(STOP_FOREGROUND_REMOVE);
        CameraReadyMode.setSelected(this, false);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (listening) {
            CameraReadyMode.preferences(this).unregisterOnSharedPreferenceChangeListener(preferenceListener);
            listening = false;
        }
        if (receiverRegistered) {
            unregisterReceiver(notificationChanges);
            receiverRegistered = false;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        if (CameraReadyMode.authorized(lease)) {
            CameraReadyMode.invalidate();
            CameraReadyMode.setSelected(this, false);
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
