package com.particlesdevs.photoncamera.app;

import android.content.Context;
import android.media.MediaScannerConnection;

import com.particlesdevs.photoncamera.capture.TimelapseCaptureSession;
import com.particlesdevs.photoncamera.capture.TimelapseJobStore;
import com.particlesdevs.photoncamera.capture.TimelapseRules;
import com.particlesdevs.photoncamera.processing.encoder.TimelapseRenderer;
import com.particlesdevs.photoncamera.util.Log;

import java.io.IOException;
import java.nio.file.Path;

/** Queues the renders a killed or deferred timelapse left behind. */
final class TimelapseResume {
    private static final String TAG = "TimelapseResume";

    private TimelapseResume() {}

    /** Off the main thread: this runs at camera start. */
    static void queue(Context context) {
        new Thread(() -> queueNow(context), "timelapse-resume").start();
    }

    private static void queueNow(Context context) {
        Path jobs = TimelapseRenderer.jobsDir(context);
        if (jobs == null) return;
        Context app = context.getApplicationContext();
        try {
            for (String id : TimelapseJobStore.ids(jobs)) {
                if (!TimelapseJobStore.claim(id)) continue;
                try {
                    TimelapseCaptureSession session = TimelapseJobStore.load(jobs, id);
                    if (!TimelapseRules.renderable(session.frames().size())) {
                        TimelapseRenderer.discard(app, session);
                    } else if (session.renderAttempts() < TimelapseRules.MAX_RENDER_ATTEMPTS
                            && session.beginRendering()) {
                        LapseRenderService.submitJob(app, () -> TimelapseRenderer.render(
                                app, session, events(app)));
                        continue;
                    }
                } catch (IOException | RuntimeException error) {
                    Log.e(TAG, "Timelapse job " + id + " could not be resumed", error);
                }
                TimelapseJobStore.release(id);
            }
        } catch (IOException error) {
            Log.e(TAG, "Timelapse jobs could not be listed", error);
        }
    }

    private static TimelapseRenderer.Events events(Context context) {
        return new TimelapseRenderer.Events() {
            @Override public void started() {
                Log.i(TAG, "Rendering a saved timelapse");
            }

            @Override public void finished(Object message) {
                Log.i(TAG, String.valueOf(message));
            }

            @Override public void error(String message) {
                Log.e(TAG, message);
            }

            @Override public void saved(Path movie) {
                MediaScannerConnection.scanFile(context, new String[]{movie.toString()}, null, null);
            }
        };
    }
}
