package com.particlesdevs.photoncamera.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaMetadataRetriever;
import android.media.MediaScannerConnection;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

import com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.util.Log;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Renders queued hyperlapses in the background so the camera is free the moment a capture stops.
 * The queue is persisted sidecars, so a killed app or a reboot loses nothing; the source video is
 * only ever read, and the sidecar is removed after the output has been verified playable.
 */
public final class LapseRenderService extends Service {
    private static final String TAG = "LapseRenderService";
    private static final String CHANNEL = "lapse_render";
    private static final int NOTIFICATION_ID = 27213;
    private static final long MIN_FREE_BYTES = 512L << 20;
    private static volatile boolean running;

    /** Visible DCIM/Camera/Lapse sources folder: sources and sidecars live together where the user can find them. */
    public static Path queueDir() {
        return ImagePath.lapseSourceDir();
    }

    /** Pre-27709 builds kept sidecars in app-private storage; they are still drained from there. */
    private static Path legacyQueueDir(Context context) {
        java.io.File external = context.getExternalFilesDir(null);
        java.io.File base = external != null ? external : context.getFilesDir();
        return base.toPath().resolve("lapse-queue");
    }

    /** Moves old private-storage sidecars (and failed markers) into the visible folder; sources already live in DCIM. */
    private static void migrateLegacy(Context context) {
        Path legacy = legacyQueueDir(context);
        if (!Files.isDirectory(legacy)) return;
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(legacy, "*.lapse*")) {
            Files.createDirectories(queueDir());
            for (Path old : stream) {
                Path target = queueDir().resolve(old.getFileName());
                if (!Files.exists(target)) Files.move(old, target);
            }
        } catch (java.io.IOException | RuntimeException error) {
            Log.e(TAG, "Legacy lapse queue migration failed; entries stay readable in place", error);
        }
    }

    public static List<Path> pendingSidecars(Context context) {
        migrateLegacy(context);
        return HyperlapseRenderQueue.pendingAll(queueDir(), legacyQueueDir(context));
    }

    public static int pendingCount(Context context) {
        return pendingSidecars(context).size();
    }

    public static void start(Context context) {
        if (running) return;
        try {
            context.startForegroundService(new Intent(context, LapseRenderService.class));
        } catch (RuntimeException error) {
            Log.e(TAG, "Lapse render service could not start", error);
        }
    }

    /** Persistent "saved for later" notification whose Process now action starts the render service. */
    public static void notifySavedForLater(Context context) {
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null) return;
            if (manager.getNotificationChannel(CHANNEL) == null)
                manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                        "Hyperlapse processing", NotificationManager.IMPORTANCE_LOW));
            int waiting = pendingCount(context);
            android.app.PendingIntent process = android.app.PendingIntent.getForegroundService(
                    context, 0, new Intent(context, LapseRenderService.class),
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE);
            manager.notify(NOTIFICATION_ID + 1, new NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_menu_camera)
                    .setContentTitle("Hyperlapse saved for later")
                    .setContentText(waiting + " waiting in DCIM/Camera. Tap to see them")
                    .setContentIntent(android.app.PendingIntent.getActivity(context, 1,
                            new Intent(context, com.particlesdevs.photoncamera.ui.settings.SettingsActivity.class)
                                    .putExtra("open_lapse_list", true),
                            android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE))
                    .addAction(0, "Process now", process)
                    .setAutoCancel(true)
                    .setSilent(true)
                    .build());
        } catch (RuntimeException error) {
            Log.e(TAG, "Saved-for-later notification failed", error);
        }
    }

    /** Resumes leftovers at launch: always when processing right after stop, else only while charging. */
    public static void resumeIfDue(Context context) {
        if (pendingCount(context) == 0) return;
        if (!PreferenceKeys.isLapseFinishLater() || charging(context)) start(context);
    }

    private static boolean charging(Context context) {
        Intent battery = context.registerReceiver(null,
                new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int plugged = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plugged != 0;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (running) return START_NOT_STICKY;
        running = true;
        NotificationManager saved = getSystemService(NotificationManager.class);
        if (saved != null) saved.cancel(NOTIFICATION_ID + 1);
        try {
            Notification notification = notification("Preparing hyperlapse", 0, 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "Lapse render foreground promotion failed", error);
            running = false;
            stopSelf();
            return START_NOT_STICKY;
        }
        Thread worker = new Thread(() -> {
            try {
                drain();
            } finally {
                running = false;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            }
        }, "lapse-render");
        worker.start();
        return START_NOT_STICKY;
    }

    private void drain() {
        Path scratch = getCacheDir().toPath().resolve("hyperlapse");
        List<Path> pending = pendingSidecars(this);
        int total = pending.size();
        for (int index = 0; index < total; index++) {
            Path sidecar = pending.get(index);
            notify(notification("Finishing hyperlapse " + (index + 1) + " of " + total, index, total));
            try {
                renderOne(sidecar, scratch);
            } catch (Exception error) {
                Log.e(TAG, "Lapse render failed; original video kept", error);
                try {
                    HyperlapseRenderQueue.markFailed(sidecar);
                } catch (java.io.IOException ignored) {
                }
                notify(notification("Hyperlapse failed; original video kept", 0, 0));
            }
        }
    }

    private void renderOne(Path sidecar, Path scratch) throws Exception {
        HyperlapseRenderQueue.Entry entry = HyperlapseRenderQueue.read(sidecar);
        if (!Files.isRegularFile(entry.source())) {
            HyperlapseRenderQueue.complete(sidecar);
            return;
        }
        Path output = ImagePath.newHyperlapseFilePath(entry.speed());
        if (output.getParent().toFile().getUsableSpace() < MIN_FREE_BYTES)
            throw new IllegalStateException("Not enough free storage to render");
        HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(entry.speed(), entry.sourceFps(),
                entry.width(), entry.height(), entry.bitrateBps(), entry.hevc());
        boolean published = false;
        try {
            Path encoded = HyperlapseMoviePipeline.encode(entry.source(), output, scratch,
                    spec.sampling(), spec.planning(), spec.output(), entry.gyro(), () -> false);
            if (encoded == null || !verified(encoded))
                throw new IllegalStateException("Hyperlapse output failed verification");
            published = true;
            MediaScannerConnection.scanFile(this, new String[]{encoded.toString()}, null, null);
            MediaScannerConnection.scanFile(this, new String[]{entry.source().toString()}, null, null);
            HyperlapseRenderQueue.complete(sidecar);
        } finally {
            if (!published) Files.deleteIfExists(output);
        }
    }

    private static boolean verified(Path file) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(file.toString());
            String duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            String video = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO);
            return duration != null && Long.parseLong(duration) > 0 && "yes".equals(video);
        } catch (RuntimeException error) {
            return false;
        } finally {
            try {
                retriever.release();
            } catch (java.io.IOException ignored) {
            }
        }
    }

    private void notify(Notification notification) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, notification);
    }

    private Notification notification(String text, int done, int total) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null && manager.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Hyperlapse processing",
                    NotificationManager.IMPORTANCE_LOW);
            manager.createNotificationChannel(channel);
        }
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("Photon hyperlapse")
                .setContentText(text)
                .setProgress(total, done, total == 0)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .build();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
