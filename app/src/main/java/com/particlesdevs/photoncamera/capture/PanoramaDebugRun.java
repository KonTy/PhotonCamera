package com.particlesdevs.photoncamera.capture;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.Log;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;

/** Gated phone-test run: stitches synthetic overlapping frames through the production path and logs RSS, cancel and cleanup facts. */
public final class PanoramaDebugRun {
    static final String TAG = "PanoDebug";
    private static final int CELL = 256;
    private static final double OVERLAP = 0.45;

    private PanoramaDebugRun() {}

    public static void start(CaptureController cc, Context context, int frames, int width, int height, long cancelAfterMs) {
        if (cc == null || context == null) {
            Log.e(TAG, "rejected: camera controller unavailable");
            return;
        }
        Thread t = new Thread(() -> {
            try {
                run(cc, context, frames, width, height, cancelAfterMs);
            } catch (Throwable error) {
                Log.e(TAG, "run failed", error);
            }
        }, "pano-debug");
        t.setDaemon(true);
        t.start();
    }

    private static void run(CaptureController cc, Context context, int frames, int width, int height, long cancelAfterMs)
            throws IOException, InterruptedException {
        Path cache = context.getCacheDir().toPath().resolve("panorama");
        String runId = UUID.randomUUID().toString();
        Path workspace = cache.resolve("debug-" + runId);
        Files.createDirectories(workspace);
        boolean handedOff = false;
        try {
            handedOff = runOwned(cc, cache, workspace, runId, frames, width, height, cancelAfterMs);
        } finally {
            // After a successful hand-off the production path owns and cleans the workspace.
            if (!handedOff) Log.i(TAG, "run=" + runId + " owned workspace removed="
                    + deleteOwned(cache, workspace));
        }
    }

    /** Deletes only the runner's own debug workspace; refuses anything that is not a direct "debug-" child of cache. */
    static boolean deleteOwned(Path cache, Path workspace) {
        try {
            if (workspace == null || cache == null || !workspace.getParent().equals(cache)
                    || !workspace.getFileName().toString().startsWith("debug-")
                    || Files.isSymbolicLink(workspace) || !Files.isDirectory(workspace)) return false;
            try (Stream<Path> s = Files.list(workspace)) {
                for (Path p : s.toList()) {
                    if (Files.isDirectory(p)) return false;
                    Files.deleteIfExists(p);
                }
            }
            Files.deleteIfExists(workspace);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static boolean runOwned(CaptureController cc, Path cache, Path workspace, String runId,
                                    int frames, int width, int height, long cancelAfterMs)
            throws IOException, InterruptedException {
        PanoramaCaptureSpec spec = PanoramaCaptureSpec.phoneSweep(70d);
        PanoramaCaptureSession session = new PanoramaCaptureSession(spec);
        double step = spec.requiredAngularStepDegrees();
        int stepPx = (int) Math.round(width * (1 - OVERLAP));
        for (int i = 0; i < frames; i++) {
            Path frame = workspace.resolve(String.format(Locale.ROOT, "frame-%02d", i));
            writeFrame(frame, (long) i * stepPx, width, height);
            if (!session.accept(frame, new PanoramaMotion(1_000_000L * (i + 1), i * step, 0d, 0d, 1d))) {
                Log.e(TAG, "run=" + runId + " frame " + i + " rejected by guide; aborting");
                return false;
            }
        }
        resetHighWaterMark();
        long t0 = System.nanoTime();
        Log.i(TAG, "run=" + runId + " stitch start frames=" + frames + " " + width + "x" + height + " rssKb=" + status("VmRSS"));
        if (!cc.debugStartPanoramaStitch(session, workspace)) {
            Log.e(TAG, "run=" + runId + " rejected: a panorama is already active");
            return false;
        }
        boolean cancelSent = false;
        long maxRssKb = 0;
        long deadline = System.nanoTime() + 600_000_000_000L;
        while (cc.debugPanoramaRendering() && System.nanoTime() < deadline) {
            long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;
            if (!cancelSent && cancelAfterMs >= 0 && elapsedMs >= cancelAfterMs) {
                cancelSent = true;
                Log.i(TAG, "run=" + runId + " cancel requested elapsedMs=" + elapsedMs);
                cc.debugCancelPanoramaStitch();
            }
            maxRssKb = Math.max(maxRssKb, status("VmRSS"));
            Thread.sleep(50);
        }
        Log.i(TAG, "run=" + runId + " stitch end elapsedMs=" + (System.nanoTime() - t0) / 1_000_000L
                + " peakHwmKb=" + status("VmHWM") + " maxSampledRssKb=" + maxRssKb
                + " cancelSent=" + cancelSent);
        Thread.sleep(500);
        Log.i(TAG, "run=" + runId + " leftover cacheEntries=" + leftover(cache)
                + " workspaceExists=" + Files.exists(workspace));
        return true;
    }

    private static String leftover(Path cache) throws IOException {
        if (!Files.isDirectory(cache)) return "[]";
        try (Stream<Path> s = Files.walk(cache)) {
            return s.filter(p -> !p.equals(cache)).map(p -> cache.relativize(p).toString()).toList().toString();
        }
    }

    private static void writeFrame(Path target, long worldX, int w, int h) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(0xFF303840);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            long firstCell = Math.floorDiv(worldX, CELL);
            long lastCell = Math.floorDiv(worldX + w - 1, CELL);
            for (long cx = firstCell; cx <= lastCell; cx++) {
                for (int cy = 0; cy * CELL < h; cy++) {
                    Random rnd = new Random(cx * 73856093L ^ cy * 19349663L);
                    for (int k = 0; k < 6; k++) {
                        float x = (float) (cx * CELL - worldX + rnd.nextInt(CELL));
                        float y = cy * CELL + rnd.nextInt(CELL);
                        paint.setColor(0xFF000000 | rnd.nextInt(0xFFFFFF));
                        float r = 6 + rnd.nextInt(40);
                        if ((k & 1) == 0) canvas.drawCircle(x, y, r, paint);
                        else canvas.drawRect(x, y, x + r * 1.6f, y + r, paint);
                    }
                }
            }
            try (FileOutputStream out = new FileOutputStream(target.toFile())) {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out))
                    throw new IOException("frame encode failed");
            }
        } finally {
            bitmap.recycle();
        }
    }

    private static long status(String key) {
        try (Stream<String> lines = Files.lines(java.nio.file.Paths.get("/proc/self/status"))) {
            return lines.filter(l -> l.startsWith(key + ":")).findFirst()
                    .map(l -> Long.parseLong(l.replaceAll("[^0-9]", ""))).orElse(-1L);
        } catch (IOException | RuntimeException e) {
            return -1L;
        }
    }

    // Writing 5 resets VmHWM to the current RSS so the peak covers only the stitch.
    private static void resetHighWaterMark() {
        try (FileOutputStream out = new FileOutputStream("/proc/self/clear_refs")) {
            out.write('5');
        } catch (IOException ignored) {
            Log.w(TAG, "VmHWM reset unavailable; peak includes frame generation");
        }
    }
}
