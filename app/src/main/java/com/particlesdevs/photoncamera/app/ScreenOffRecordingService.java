package com.particlesdevs.photoncamera.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.ui.SplashActivity;
import com.particlesdevs.photoncamera.util.Log;

public final class ScreenOffRecordingService extends Service {
    private static final int NOTIFICATION_ID = 27212;
    private long lease;
    private long promotedLease;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            if (!requestRecordingStop()) {
                ScreenOffRecordingLease.invalidate();
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        if (ScreenOffRecordingLease.STOP.equals(intent.getAction())) {
            long requestedLease = intent.getLongExtra(ScreenOffRecordingLease.LEASE, 0);
            if (requestedLease != 0
                    && !ScreenOffRecordingLease.authorized(requestedLease)) {
                Log.w("ScreenOffRecordingService",
                        "Stale screen-off recording Stop lease rejected");
                return START_NOT_STICKY;
            }
            if (!requestRecordingStop()) {
                ScreenOffRecordingLease.invalidate();
                stopSelf();
            }
            return START_NOT_STICKY;
        }
        long requestedLease = intent.getLongExtra(ScreenOffRecordingLease.LEASE, 0);
        if (!ScreenOffRecordingLease.START.equals(intent.getAction())
                || !ScreenOffRecordingLease.authorized(requestedLease)) {
            Log.w("ScreenOffRecordingService", "Unrequested recording lease rejected");
            if (!ScreenOffRecordingLease.isActive()) stopSelf();
            return START_NOT_STICKY;
        }
        if (requestedLease == promotedLease) return START_NOT_STICKY;
        lease = requestedLease;
        boolean withAudio = intent.getBooleanExtra(ScreenOffRecordingLease.AUDIO, true);
        try {
            if (!ScreenOffRecordingLease.foregroundAdmitted(lease, this, withAudio)) {
                requestRecordingStop();
                ScreenOffRecordingLease.foregroundRejected(lease);
                ScreenOffRecordingLease.invalidate();
                stopSelf();
                return START_NOT_STICKY;
            }
            Notification notification = notification(lease);
            int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            if (withAudio)
                type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, type);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            ScreenOffRecordingLease.foregroundPromoted(lease);
            promotedLease = lease;
            return START_NOT_STICKY;
        } catch (IllegalStateException | SecurityException error) {
            Log.e("ScreenOffRecordingService", "Screen-off recording lease failed", error);
            requestRecordingStop();
            ScreenOffRecordingLease.foregroundRejected(lease);
            ScreenOffRecordingLease.invalidate();
            stopSelf();
            return START_NOT_STICKY;
        }
    }

    private Notification notification(long authorizedLease) {
        Intent launch = new Intent(this, SplashActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        PendingIntent open = PendingIntent.getActivity(this, 2, launch,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 3,
                new Intent(this, ScreenOffRecordingService.class)
                        .setAction(ScreenOffRecordingLease.STOP)
                        .putExtra(ScreenOffRecordingLease.LEASE, authorizedLease),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, ScreenOffRecordingLease.CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle(getString(R.string.screen_off_recording_title))
                .setContentText(getString(R.string.screen_off_recording_text))
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText(getString(R.string.screen_off_recording_text)))
                .setContentIntent(open)
                .addAction(0, getString(R.string.screen_off_recording_stop), stop)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build();
    }

    private boolean requestRecordingStop() {
        CaptureController controller = PhotonCamera.getCaptureControllerIfAvailable();
        if (controller == null) return false;
        boolean owned = controller.hasPendingScreenOffForegroundOwner();
        controller.stopRecordingFromForegroundService();
        return owned;
    }

    @Override public void onDestroy() {
        if (ScreenOffRecordingLease.authorized(lease)) {
            requestRecordingStop();
            ScreenOffRecordingLease.invalidate();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
