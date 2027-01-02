package com.particlesdevs.photoncamera.processing.encoder;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.BitmapFactory;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.PowerManager;

import androidx.exifinterface.media.ExifInterface;

import com.particlesdevs.photoncamera.capture.NightSkyTimelapseManifest;
import com.particlesdevs.photoncamera.capture.TimelapseCaptureSession;
import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;
import com.particlesdevs.photoncamera.capture.TimelapseJobStore;
import com.particlesdevs.photoncamera.capture.TimelapseManifest;
import com.particlesdevs.photoncamera.capture.TimelapseRules;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;
import com.particlesdevs.photoncamera.util.Log;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Turns an ended session into its movie. The frames and the persisted job are only removed once the
 * movie is published or the user cancelled; anything else keeps them for a later attempt.
 */
public final class TimelapseRenderer {
    private static final String TAG = "TimelapseRenderer";

    public interface Events {
        void started();
        void finished(Object message);
        void error(String message);
        void saved(Path movie);
    }

    private TimelapseRenderer() {}

    /** Where jobs persist, or null without app storage. */
    public static Path jobsDir(Context context) {
        java.io.File files = context == null ? null : context.getFilesDir();
        return files == null ? null : files.toPath().resolve("timelapse-jobs");
    }

    public static void persist(Context context, TimelapseCaptureSession session) {
        Path jobs = jobsDir(context);
        if (jobs == null) return;
        try {
            TimelapseJobStore.save(jobs, session);
        } catch (IOException error) {
            Log.w(TAG, "Timelapse job could not be saved", error);
        }
    }

    /** Removes the job and the private frames. */
    public static void discard(Context context, TimelapseCaptureSession session) throws IOException {
        Path jobs = jobsDir(context);
        if (jobs != null) TimelapseJobStore.delete(jobs, session.id());
        session.cleanupPrivateFrames();
    }

    public static void render(Context context, TimelapseCaptureSession session, Events events) {
        Path output = null;
        AtomicReference<String> deferred = new AtomicReference<>();
        boolean drop = false;
        try {
            if (session.cancelled()) {
                drop = true;
                events.finished("Timelapse rendering cancelled");
                return;
            }
            persist(context, session);
            deferred.set(deferReason(context, session));
            if (deferred.get() == null) {
                output = ImagePath.newTimelapseFilePath();
                events.started();
                orient(session);
                TimelapseMovieEncoder.encode(session.renderSpec(), session.frames(), output, () -> {
                    if (session.cancelled()) return true;
                    String reason = deferReason(context, session);
                    if (reason != null) deferred.set(reason);
                    return reason != null;
                });
                if (session.cancelled()) {
                    drop = true;
                    SharedMediaOutput.deleteIfOwned(output);
                    events.finished("Timelapse rendering cancelled");
                    return;
                }
                writeManifest(session, output);
                drop = true;
                events.saved(output);
            } else {
                events.finished("Timelapse kept for later: " + deferred.get());
            }
        } catch (Exception error) {
            if (session.cancelled()) {
                drop = true;
                events.finished("Timelapse rendering cancelled");
            } else if (deferred.get() != null) {
                events.finished("Timelapse kept for later: " + deferred.get());
            } else {
                session.setRenderAttempts(session.renderAttempts() + 1);
                persist(context, session);
                Log.e(TAG, "Timelapse render failed", error);
                events.error("Timelapse render failed; frames kept: " + error.getMessage());
            }
        } finally {
            session.finish();
            if (drop) {
                try {
                    discard(context, session);
                } catch (IOException error) {
                    Log.e(TAG, "Timelapse frame cleanup failed", error);
                    events.error("Timelapse frame cleanup failed: " + error.getMessage());
                }
            }
            TimelapseJobStore.release(session.id());
        }
    }

    private static void writeManifest(TimelapseCaptureSession session, Path movie) {
        try {
            Path manifest = session.spec().nightSky()
                    ? NightSkyTimelapseManifest.write(session, movie)
                    : TimelapseManifest.write(session, movie);
            Log.i(TAG, "TimelapseOutput saved " + movie + " manifest=" + manifest);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "TimelapseOutput saved " + movie + " without a manifest", error);
        }
    }

    private static void orient(TimelapseCaptureSession session) {
        try {
            String first = session.frames().get(0).toString();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(first, bounds);
            int orientation = new ExifInterface(first).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            boolean turned = orientation >= ExifInterface.ORIENTATION_TRANSPOSE;
            session.orient(turned ? bounds.outHeight : bounds.outWidth,
                    turned ? bounds.outWidth : bounds.outHeight);
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Timelapse orientation unknown", error);
        }
    }

    private static String deferReason(Context context, TimelapseCaptureSession session) {
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            Intent battery = context.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = battery == null ? -1 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery == null ? 100
                    : Math.max(1, battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
            boolean plugged = battery != null
                    && battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
            TimelapseCaptureSpec spec = session.spec();
            return TimelapseRules.renderDeferReason(
                    Environment.getExternalStorageDirectory().getUsableSpace(),
                    spec.bitrateBps(), session.frames().size(), spec.outputFps(),
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && power != null
                            ? power.getCurrentThermalStatus() : 0,
                    level < 0 ? -1 : level * 100 / scale, plugged);
        } catch (RuntimeException error) {
            return null;
        }
    }
}
