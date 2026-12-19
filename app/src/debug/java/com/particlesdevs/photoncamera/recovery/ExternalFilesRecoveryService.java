package com.particlesdevs.photoncamera.recovery;

import android.app.Service;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class ExternalFilesRecoveryService extends Service {
    public static final String ACTION_RECOVER =
            "com.particlesdevs.photoncamera.RECOVER_EXTERNAL_DATA";
    static final String CHANNEL_ID = "photon-recovery-export";
    private static final int NOTIFICATION_ID = 73159;

    private final AtomicBoolean admitted = new AtomicBoolean();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String phase = "foreground";
        Path files = getFilesDir().toPath();
        String apkSha256 = "unavailable";
        AtomicReference<Path> reserved = new AtomicReference<>();
        try {
            Notification notification = foregroundNotification();
            AdmissionResult result = foregroundThenAdmit(() -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
                } else {
                    startForeground(NOTIFICATION_ID, notification);
                }
            }, admitted, intent == null ? null : intent.getAction());
            if (result != AdmissionResult.ACCEPTED) {
                stopSelf(startId);
                stopForeground(true);
                return START_NOT_STICKY;
            }

            apkSha256 = ExternalFilesRecovery.shaFile(Paths.get(getPackageCodePath()));
            phase = "reserve";
            reserved.set(ExternalFilesRecovery.reserveInvocation(
                    files, android.system.Os.getuid(), android.system.Os.getgid()));
            final Path invocation = reserved.get();
            final String finalApkSha256 = apkSha256;
            phase = "worker_submission";
            worker.execute(() -> {
                try {
                    java.io.File root = getExternalFilesDir(null);
                    runWorker(root == null ? null : root.toPath(), invocation,
                            finalApkSha256);
                } finally {
                    stopSelf(startId);
                    stopForeground(true);
                    worker.shutdownNow();
                }
            });
        } catch (Throwable error) {
            try {
                if (apkSha256.equals("unavailable")) {
                    try {
                        apkSha256 = ExternalFilesRecovery.shaFile(
                                Paths.get(getPackageCodePath()));
                    } catch (Throwable ignored) {
                    }
                }
                if (reserved.get() != null) {
                    ExternalFilesRecovery.recordFailure(
                            reserved.get(), apkSha256, "unavailable", phase, error,
                            System.currentTimeMillis());
                } else {
                    ExternalFilesRecovery.recordPreInvocationFailure(
                            files, android.system.Os.getuid(), android.system.Os.getgid(),
                            apkSha256, phase, error, System.currentTimeMillis());
                }
            } catch (Throwable ignored) {
            }
            stopSelf(startId);
            stopForeground(true);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private Notification foregroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL_ID, "Photon recovery export",
                    NotificationManager.IMPORTANCE_LOW));
        }
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("PhotonCamera recovery export")
                .setContentText("Exporting app-private external files")
                .setOngoing(true)
                .build();
    }

    static ExternalFilesRecovery.Result runLiteralInvocation(
            String action, Path sourceRoot, Path outputParent, int expectedUid, int expectedGid,
            String apkSha256)
            throws IOException {
        if (!ACTION_RECOVER.equals(action)) {
            throw new InvalidRecoveryActionException("invalid recovery action");
        }
        return ExternalFilesRecovery.run(
                sourceRoot, outputParent, expectedUid, expectedGid, apkSha256);
    }

    static ExternalFilesRecovery.Result runWorker(
            Path sourceRoot, Path invocation, String apkSha256) {
        long now = System.currentTimeMillis();
        try {
            if (sourceRoot == null) {
                throw new IOException("external files root unavailable");
            }
            ExternalFilesRecovery.Result result =
                    ExternalFilesRecovery.export(sourceRoot, invocation);
            ExternalFilesRecovery.publishSuccess(invocation, result, sourceRoot);
            return result;
        } catch (Throwable error) {
            try {
                ExternalFilesRecovery.recordFailure(
                        invocation, apkSha256,
                        sourceRoot == null ? "unavailable" : sourceRoot.toString(),
                        sourceRoot == null ? "external_root" : "archive",
                        error, now);
            } catch (Throwable ignored) {
            }
            return null;
        }
    }

    static AdmissionResult foregroundThenAdmit(Runnable startForeground,
                                               AtomicBoolean admitted, String action) {
        startForeground.run();
        if (!ACTION_RECOVER.equals(action)) {
            return AdmissionResult.INVALID;
        }
        if (!admitted.compareAndSet(false, true)) {
            return AdmissionResult.DUPLICATE;
        }
        return AdmissionResult.ACCEPTED;
    }

    enum AdmissionResult {
        ACCEPTED,
        INVALID,
        DUPLICATE
    }

    static final class InvalidRecoveryActionException extends IOException {
        InvalidRecoveryActionException(String message) {
            super(message);
        }
    }
}
