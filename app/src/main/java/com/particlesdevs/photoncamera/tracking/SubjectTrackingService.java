package com.particlesdevs.photoncamera.tracking;

import android.content.Context;
import android.graphics.Bitmap;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;
import android.view.PixelCopy;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Runs the shared {@link SubjectTracker} on the live preview: PixelCopy of the viewfinder at low
 * resolution, MediaPipe face/person detection, tracking. One instance serves Person/Eye AF, tapped
 * subject follow, Super Steady follow-person and Auto Framing; each just reads {@link #latest()}.
 * It only runs while somebody needs it (tap pending, auto-lock wanted, or a subject is held).
 */
public final class SubjectTrackingService {
    private static final String TAG = "SubjectTracking";
    private static final int MIN_INTERVAL_MS = 66;
    private static final int TAP_MISS_FRAMES = 4;
    private static final long TAP_BUDGET_MS = 450;
    private long tapStarted;
    private static final long INTERP_MS = 33;
    private volatile long lastDetTs;

    public interface Listener {
        /** Called on the tracking thread each processed frame. target is null when nobody is held. */
        void onFrame(SubjectTracker.Target target, List<Box> faces, int viewW, int viewH);

        /** A tap found no person or face; the caller may fall back to object tracking. */
        void onTapMiss(float viewX, float viewY);
    }

    private final Context context;
    private final Supplier<GLSurfaceView> viewSource;
    private final Listener listener;
    private final SubjectTracker tracker = new SubjectTracker();
    private HandlerThread thread;
    private Handler handler;
    private MediaPipeSubjectDetector detector;
    private boolean detectorFailed;
    private boolean running, autoLock;
    private int lastPid = -1;
    private float[] pendingTap;
    private static final boolean TRACE = true;
    private int tapFrames, frames;
    private Bitmap bmp;
    private volatile SubjectTracker.Target latest;

    public SubjectTrackingService(Context context, Supplier<GLSurfaceView> viewSource, Listener listener) {
        this.context = context.getApplicationContext();
        this.viewSource = viewSource;
        this.listener = listener;
    }

    /** Latest held subject, or null. Safe from any thread. */
    public SubjectTracker.Target latest() { return latest; }

    public synchronized boolean available() { return !detectorFailed; }

    /** Person/Eye AF without a tap: provisionally lock the most prominent face. */
    public synchronized void setAutoLock(boolean on) {
        if (autoLock == on) return;
        autoLock = on;
        if (on) ensureRunning();
        else if (tracker.provisional()) post(tracker::unlock);
    }

    /** Tap at viewfinder-surface pixels. */
    public synchronized void tap(float viewX, float viewY) {
        pendingTap = new float[]{viewX, viewY};
        tapStarted = SystemClock.elapsedRealtime();
        tapFrames = 0;
        ensureRunning();
    }

    /** Forget the chosen subject (tap-to-clear or mode change). */
    public synchronized void release() {
        pendingTap = null;
        post(() -> { tracker.unlock(); latest = null; });
    }

    public synchronized boolean hasSubject() { return latest != null; }

    public synchronized void stop() {
        running = false;
        pendingTap = null;
        autoLock = false;
        latest = null;
        if (handler != null) {
            Handler h = handler;
            h.removeCallbacksAndMessages(null);
            h.post(() -> {
                tracker.reset();
                if (detector != null) { detector.close(); detector = null; }
            });
        }
        if (thread != null) { thread.quitSafely(); thread = null; handler = null; }
    }

    private void post(Runnable r) {
        Handler h = handler;
        if (h != null) h.post(r);
    }

    private void ensureRunning() {
        if (running || detectorFailed) return;
        running = true;
        if (handler == null) {
            thread = new HandlerThread("SubjectTracking");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        handler.post(this::tick);
    }

    private synchronized boolean wanted() {
        return running && (autoLock || pendingTap != null || tracker.hasSubject());
    }

    private void tick() {
        final Handler h = handler;
        final GLSurfaceView view = viewSource.get();
        if (h == null) return;
        synchronized (this) {
            if (!wanted()) { running = false; if (!tracker.hasSubject()) latest = null; return; }
        }
        if (view == null || view.getWidth() <= 0 || !view.getHolder().getSurface().isValid()) {
            h.postDelayed(this::tick, 200);
            return;
        }
        if (detector == null) {
            try { detector = new MediaPipeSubjectDetector(context); }
            catch (Throwable e) {
                Log.e(TAG, "detector unavailable", e);
                synchronized (this) { detectorFailed = true; running = false; }
                float[] tap;
                synchronized (this) { tap = pendingTap; pendingTap = null; }
                if (tap != null) listener.onTapMiss(tap[0], tap[1]);
                return;
            }
        }
        final int w = Math.max(64, view.getWidth() / 2), hh = Math.max(64, view.getHeight() / 2);
        if (bmp == null || bmp.getWidth() != w || bmp.getHeight() != hh)
            bmp = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
        final long started = SystemClock.elapsedRealtime();
        try {
            PixelCopy.request(view, bmp, result -> {
                if (result == PixelCopy.SUCCESS) process(view.getWidth(), view.getHeight());
                long wait = Math.max(0, MIN_INTERVAL_MS - (SystemClock.elapsedRealtime() - started));
                h.postDelayed(this::tick, wait);
            }, h);
        } catch (RuntimeException e) {
            h.postDelayed(this::tick, 200);
        }
    }

    private int meanLuma() {
        long sum = 0; int n = 0;
        for (int y = 0; y < bmp.getHeight(); y += 16) for (int x = 0; x < bmp.getWidth(); x += 16) {
            int c = bmp.getPixel(x, y); sum += (c >> 8) & 0xff; n++;
        }
        return n == 0 ? 0 : (int) (sum / n);
    }

    private void process(int viewW, int viewH) {
        long ts = SystemClock.elapsedRealtimeNanos();
        List<Detection> dets;
        long t0 = SystemClock.elapsedRealtime();
        try { dets = detector.detect(bmp); }
        catch (RuntimeException e) { Log.w(TAG, "detect failed", e); return; }
        if (++frames % 30 == 1) Log.d(TAG, "detect " + (SystemClock.elapsedRealtime() - t0) + " ms, "
                + dets.size() + " detections, " + bmp.getWidth() + "x" + bmp.getHeight() + ", tracks="
                + tracker.tracks().size() + " luma=" + meanLuma() + " lock=" + tracker.lockState());
        lastDetTs = ts;
        tracker.update(dets, ts);
        float[] tap;
        boolean auto;
        synchronized (this) {
            tap = pendingTap;
            auto = autoLock;
            if (tap != null) {
                if (tracker.lockAt(tap[0] / viewW, tap[1] / viewH, ts)) {
                    pendingTap = null;
                } else if (fallbackDue(++tapFrames, SystemClock.elapsedRealtime() - tapStarted)) {
                    // lockAt already includes a small snap radius. Never jump to an unrelated
                    // face elsewhere in the frame when the tapped object needs patch tracking.
                    pendingTap = null;
                    listener.onTapMiss(tap[0], tap[1]);
                    return;
                } else return;
            }
        }
        if (auto && !tracker.hasSubject()) tracker.autoLock(ts);
        SubjectTracker.Target t = tracker.target();
        if (t != null && t.personId != lastPid && t.personId >= 0) {
            Log.i(TAG, "identity pid " + lastPid + " -> " + t.personId + " state=" + t.state);
            lastPid = t.personId;
        }
        latest = t;
        if (Log.isLoggable(TAG, Log.VERBOSE) || TRACE) {
            StringBuilder sb = new StringBuilder("trace ").append(ts / 1000000).append(" dets=").append(dets.size())
                    .append(" tracks=").append(tracker.tracks().size());
            if (t == null) sb.append(" none");
            else sb.append(' ').append(t.state).append(" pid=").append(t.personId).append(" fid=").append(t.faceId)
                    .append(String.format(java.util.Locale.US, " box=%.3f,%.3f,%.3f,%.3f",
                            t.box.left, t.box.top, t.box.right, t.box.bottom));
            Log.i(TAG, sb.toString());
        }
        List<Box> faces = new ArrayList<>();
        for (SubjectTracker.Track tr : tracker.tracks())
            if (tr.kind == Detection.Kind.FACE && tr.live(ts)) faces.add(tr.box());
        listener.onFrame(t, faces, viewW, viewH);
        final Handler hh = handler;
        if (hh != null && t != null) hh.postDelayed(() -> interpolate(viewW, viewH, ts), INTERP_MS);
    }

    static boolean fallbackDue(int misses, long elapsedMs) {
        return misses >= TAP_MISS_FRAMES || (misses > 0 && elapsedMs >= TAP_BUDGET_MS);
    }

    /** Per-frame box propagation between detections (constant velocity). */
    private void interpolate(int viewW, int viewH, long detTs) {
        if (!running || lastDetTs != detTs) return;
        long now = SystemClock.elapsedRealtimeNanos();
        SubjectTracker.Target t = tracker.targetAt(now);
        if (t == null || t.state != SubjectTracker.LockState.TRACKING) return;
        latest = t;
        List<Box> faces = new ArrayList<>();
        for (SubjectTracker.Track tr : tracker.tracks())
            if (tr.kind == Detection.Kind.FACE && tr.live(now)) faces.add(tr.predicted(now));
        listener.onFrame(t, faces, viewW, viewH);
        Handler h = handler;
        if (h != null) h.postDelayed(() -> interpolate(viewW, viewH, detTs), INTERP_MS);
    }
}
