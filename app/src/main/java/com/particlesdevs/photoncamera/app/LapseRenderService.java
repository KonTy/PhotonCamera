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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;

import com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec;
import com.particlesdevs.photoncamera.capture.TimelapseRules;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue;
import com.particlesdevs.photoncamera.processing.hyperlapse.LapseConcat;
import com.particlesdevs.photoncamera.processing.hyperlapse.LapseSegments;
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
    private static final long MIN_FREE_BYTES =
            com.particlesdevs.photoncamera.capture.HyperlapseRecordingGuard.RENDER_MIN_FREE_BYTES;
    private static final LapseDrainGate gate = new LapseDrainGate();

    /** Sources live in DCIM/Camera; MediaProvider refuses non-media files there, so the tiny .lapse sidecars stay app-private. */
    public static Path sourceDir() {
        return ImagePath.lapseSourceDir();
    }

    public static Path sidecarDir(Context context) {
        java.io.File external = context.getExternalFilesDir(null);
        java.io.File base = external != null ? external : context.getFilesDir();
        return base.toPath().resolve("lapse-queue");
    }

    public static List<Path> pendingSidecars(Context context) {
        HyperlapseRenderQueue.rebuildIndex(sourceDir(), sidecarDir(context), "HYPERLAPSE_SOURCE_");
        return HyperlapseRenderQueue.pendingAll(sidecarDir(context));
    }

    /** Session id whose segments are still being recorded; its parts are never joined meanwhile. */
    public static volatile String recordingSession;

    /** App-private home of rendered segments until they are joined; deleted after the join. */
    static Path partsDir(Context context) {
        return sidecarDir(context).resolve("parts");
    }

    /** Set by the camera screen so its "N to process" badge follows the queue. */
    public static volatile Runnable onQueueChanged;

    public static void queueChanged() {
        Runnable listener = onQueueChanged;
        if (listener != null) listener.run();
    }

    public static int pendingCount(Context context) {
        return pendingSidecars(context).size();
    }

    private static final LapseJobQueue jobs = new LapseJobQueue();

    /** Runs a render job (e.g. timelapse encode) on the service worker so the camera is free; false if it could not start. */
    public static boolean submitJob(Context context, Runnable job) {
        jobs.add(job);
        start(context);
        return true;
    }

    public static void start(Context context) {
        if (!gate.request()) return;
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
    private static boolean failedRequeued;

    public static void resumeIfDue(Context context) {
        TimelapseResume.queue(context);
        if (recordingSession == null) removeUnusedParts();
        if (!failedRequeued) {
            failedRequeued = true;
            HyperlapseRenderQueue.requeueFailedSegments(sidecarDir(context));
        }
        boolean orphanParts = recordingSession == null && Files.isDirectory(partsDir(context));
        if (pendingCount(context) == 0 && !orphanParts) return;
        if (!PreferenceKeys.isLapseFinishLater() || charging(context) || orphanParts) start(context);
    }

    private static void removeUnusedParts() {
        long now = System.currentTimeMillis();
        new Thread(() -> {
            java.io.File[] files = sourceDir().toFile().listFiles();
            if (files == null) return;
            // The age check spares the part a take started since this scan was requested has just armed.
            for (java.io.File file : files)
                if (LapseSegments.isUnusedPart(file.getName(), file.length())
                        && file.lastModified() < now && file.delete()) Log.i(TAG, "removed unused part " + file);
        }, "lapse-sweep").start();
    }

    private static boolean charging(Context context) {
        Intent battery = context.registerReceiver(null,
                new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int plugged = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return plugged != 0;
    }

    private int lastStartId;

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        if (!gate.begin()) return START_NOT_STICKY;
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
            gate.abandon();
            stopSelf();
            return START_NOT_STICKY;
        }
        startWorker();
        return START_NOT_STICKY;
    }

    private void startWorker() {
        Thread worker = new Thread(() -> {
            PowerManager.WakeLock awake = null;
            try {
                // Keeps rendering with the screen off instead of stalling in suspend.
                awake = getSystemService(PowerManager.class)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PhotonCamera:lapseRender");
                awake.acquire(6L * 60 * 60_000);
                drain();
            } finally {
                if (awake != null && awake.isHeld()) awake.release();
                // On the main thread, so no start request can slip in between the check and the stop.
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (gate.again()) {
                        startWorker();
                    } else {
                        stopForeground(STOP_FOREGROUND_REMOVE);
                        // Not the bare stopSelf(): a start already on its way must survive.
                        stopSelf(lastStartId);
                    }
                });
            }
        }, "lapse-render");
        worker.start();
    }

    private void drain() {
        Path scratch = getCacheDir().toPath().resolve("hyperlapse");
        // Left queued for a later run, when there is room again.
        java.util.Set<Path> deferred = new java.util.HashSet<>();
        // Segments of a live recording keep arriving, so look again until the queue is empty.
        while (true) {
            if (!jobs.isEmpty()) {
                notify(notification("Rendering timelapse", 0, 0));
                jobs.runAll();
            }
            List<Path> pending = new java.util.ArrayList<>(pendingSidecars(this));
            pending.removeAll(deferred);
            int total = pending.size();
            if (total == 0) {
                if (jobs.isEmpty()) break;
                continue;
            }
            for (int index = 0; index < total; index++) {
                Path sidecar = pending.get(index);
                notify(notification("Finishing hyperlapse " + (index + 1) + " of " + total, index, total));
                try {
                    renderOne(sidecar, scratch);
                } catch (Exception error) {
                    Log.e(TAG, "Lapse render failed; original video kept", error);
                    if (getCacheDir().getUsableSpace() < MIN_FREE_BYTES) {
                        deferred.add(sidecar);
                        notify(notification("Low storage; hyperlapse kept for later", 0, 0));
                        continue;
                    }
                    try {
                        if (HyperlapseRenderQueue.retry(
                                sidecar, TimelapseRules.MAX_RENDER_ATTEMPTS)) {
                            // Tried again on the next round of the queue.
                            continue;
                        }
                        HyperlapseRenderQueue.markFailed(sidecar);
                        queueChanged();
                    } catch (java.io.IOException ignored) {
                        deferred.add(sidecar);
                    }
                    notify(notification("Hyperlapse failed; original video kept", 0, 0));
                }
            }
        }
        joinFinishedSessions();
    }

    /** Joins every finished live-recording session whose segments are all rendered. */
    private void joinFinishedSessions() {
        Path parts = partsDir(this);
        if (!Files.isDirectory(parts)) return;
        java.util.Map<String, java.util.Set<Integer>> pendingBySession = new java.util.HashMap<>();
        for (Path sidecar : pendingSidecars(this)) {
            try {
                HyperlapseRenderQueue.Entry entry = HyperlapseRenderQueue.read(sidecar);
                if (entry.segmented())
                    pendingBySession.computeIfAbsent(entry.sessionId(), k -> new java.util.HashSet<>())
                            .add(entry.segment());
            } catch (java.io.IOException | RuntimeException ignored) {
            }
        }
        try (java.nio.file.DirectoryStream<Path> sessions = Files.newDirectoryStream(parts)) {
            for (Path dir : sessions) joinSession(dir, pendingBySession);
        } catch (java.io.IOException error) {
            Log.e(TAG, "Lapse parts could not be listed", error);
        }
    }

    private void joinSession(Path dir, java.util.Map<String, java.util.Set<Integer>> pendingBySession) {
        String session = dir.getFileName().toString();
        List<LapseSegments.Part> parts = new java.util.ArrayList<>();
        int speed = 0;
        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(dir, "part_*.mp4")) {
            for (Path file : files) {
                String[] f = file.getFileName().toString().replaceAll("\\.mp4$", "").split("_");
                parts.add(new LapseSegments.Part(Integer.parseInt(f[1]), file));
                speed = Integer.parseInt(f[2].replace("x", ""));
            }
        } catch (java.io.IOException | RuntimeException error) {
            Log.e(TAG, "Lapse parts unreadable for " + session, error);
            return;
        }
        if (parts.isEmpty()) {
            try {
                Files.deleteIfExists(dir);
            } catch (java.io.IOException ignored) {
            }
            return;
        }
        boolean failed = HyperlapseRenderQueue.failedSessions(sidecarDir(this)).contains(session);
        if (failed) notify(notification("A hyperlapse part failed; originals kept in DCIM/Camera", 0, 0));
        if (!LapseSegments.readyToConcat(session.equals(recordingSession),
                pendingBySession.getOrDefault(session, java.util.Set.of()), failed, parts.size())) return;
        Path output = ImagePath.newHyperlapseFilePath(speed);
        boolean published = false;
        try {
            LapseConcat.join(LapseSegments.concatOrder(parts), output);
            if (!verified(output)) throw new IllegalStateException("Joined hyperlapse failed verification");
            published = true;
            MediaScannerConnection.scanFile(this, new String[]{output.toString()}, null, null);
            for (LapseSegments.Part part : parts) Files.deleteIfExists(part.rendered());
            Files.deleteIfExists(dir);
            queueChanged();
        } catch (Exception error) {
            Log.e(TAG, "Lapse segments could not be joined; parts kept", error);
        } finally {
            if (!published) {
                try {
                    Files.deleteIfExists(output);
                } catch (java.io.IOException ignored) {
                }
            }
        }
    }

    private void renderOne(Path sidecar, Path scratch) throws Exception {
        HyperlapseRenderQueue.Entry entry = HyperlapseRenderQueue.read(sidecar);
        if (!Files.isRegularFile(entry.source())) {
            HyperlapseRenderQueue.complete(sidecar);
            queueChanged();
            return;
        }
        Path output = entry.segmented()
                ? partsDir(this).resolve(entry.sessionId()).resolve(
                        "part_" + entry.segment() + "_" + entry.speed() + "x.mp4")
                : ImagePath.newHyperlapseFilePath(entry.speed());
        if (entry.segmented()) Files.createDirectories(output.getParent());
        Files.deleteIfExists(output);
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
            if (!entry.segmented())
                MediaScannerConnection.scanFile(this, new String[]{encoded.toString()}, null, null);
            MediaScannerConnection.scanFile(this, new String[]{entry.source().toString()}, null, null);
            HyperlapseRenderQueue.complete(sidecar);
            queueChanged();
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
