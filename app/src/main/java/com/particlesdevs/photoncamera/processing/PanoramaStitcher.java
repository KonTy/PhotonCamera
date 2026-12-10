package com.particlesdevs.photoncamera.processing;

import com.particlesdevs.photoncamera.capture.PanoramaCaptureSession;
import com.particlesdevs.photoncamera.capture.PanoramaCaptureSpec;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaMemoryBudget;
import com.particlesdevs.photoncamera.processing.panorama.XmpGPano;

import androidx.exifinterface.media.ExifInterface;
import android.graphics.BitmapFactory;
import android.os.Build;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

public final class PanoramaStitcher {
    public record Result(Path output, int width, int height, int frames) {}

    private PanoramaStitcher() {}

    public static boolean nativeSupported() {
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis == null || abis.length == 0) return true;
        for (String abi : abis) if ("arm64-v8a".equals(abi)) return true;
        for (String abi : abis) if ("armeabi-v7a".equals(abi)
                || "armeabi".equals(abi)) return false;
        return true;
    }

    public static Result stitch(PanoramaCaptureSession session, Path output,
                                BooleanSupplier cancelled, IntConsumer progress) throws IOException {
        Objects.requireNonNull(session);
        Objects.requireNonNull(output);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(progress);
        List<PanoramaCaptureSession.Frame> frames = session.frames();
        PanoramaCaptureSpec spec = session.spec();
        if (frames.size() < PanoramaCaptureSpec.MIN_FRAMES)
            throw new IllegalArgumentException("Panorama needs at least two frames");
        if (frames.size() > spec.frameLimit())
            throw new IllegalArgumentException("Panorama frame list exceeds the session limit");
        if (Files.exists(output)) throw new IOException("Panorama output already exists: " + output);
        Path temporary = SharedMediaOutput.createTemporary(output, ".tmp.jpg");
        try {
            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Panorama stitching cancelled");
            String[] sources = new String[frames.size()];
            long[] timestamps = new long[frames.size()];
            double[] yaw = new double[frames.size()];
            double[] pitch = new double[frames.size()];
            double[] roll = new double[frames.size()];
            for (int index = 0; index < frames.size(); index++) {
                PanoramaCaptureSession.Frame frame = frames.get(index);
                if (!Files.isRegularFile(frame.source()))
                    throw new IOException("Panorama source frame is missing: " + frame.source());
                sources[index] = frame.source().toString();
                timestamps[index] = frame.captureTimestampNs();
                yaw[index] = frame.yawDegrees();
                pitch[index] = frame.pitchDegrees();
                roll[index] = frame.rollDegrees();
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(sources[0], bounds);
            if (bounds.outWidth > 0 && bounds.outHeight > 0
                    && !PanoramaMemoryBudget.fits(frames.size(), bounds.outWidth,
                    bounds.outHeight, spec.overlapPercent(),
                    PanoramaMemoryBudget.DEFAULT_LIMIT_BYTES))
                throw new IOException("Panorama stitch needs about "
                        + PanoramaMemoryBudget.estimatePeakBytes(frames.size(), bounds.outWidth,
                        bounds.outHeight, spec.overlapPercent()) / (1024L * 1024L)
                        + " MiB, over the " + PanoramaMemoryBudget.DEFAULT_LIMIT_BYTES
                        / (1024L * 1024L) + " MiB limit; use a lower resolution or fewer frames");
            int[] nativeProgress = {0};
            int[] cancel = {0};
            int[] dimensions = {0, 0};
            progress.accept(0);
            AtomicReference<RuntimeException> monitorFailure = new AtomicReference<>();
            Thread monitor = new Thread(() -> {
                int reported = -1;
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        if (cancelled.getAsBoolean()) {
                            cancel[0] = 1;
                            return;
                        }
                        int current = Math.max(0, Math.min(100, nativeProgress[0]));
                        if (current != reported) {
                            progress.accept(current);
                            reported = current;
                        }
                        if (current >= 100) return;
                        Thread.sleep(50L);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        return;
                    } catch (RuntimeException error) {
                        monitorFailure.compareAndSet(null, error);
                        cancel[0] = 1;
                        return;
                    }
                }
            }, "panorama-monitor");
            monitor.setDaemon(true);
            monitor.start();
            String error;
            try {
                error = PanoramaNative.stitch(
                        sources, timestamps, yaw, pitch, roll, spec.fieldOfViewDegrees(),
                        temporary.toString(), nativeProgress, cancel, dimensions);
            } finally {
                monitor.interrupt();
                monitor.join();
            }
            RuntimeException monitorError = monitorFailure.get();
            if (monitorError != null) throw monitorError;
            progress.accept(Math.max(0, Math.min(100, nativeProgress[0])));
            if (cancelled.getAsBoolean() || cancel[0] != 0)
                throw new IllegalStateException("Panorama stitching cancelled");
            if (error != null)
                throw new IOException("Panorama stitch failed: " + error);
            if (dimensions[0] <= 0 || dimensions[1] <= 0
                    || !Files.isRegularFile(temporary) || Files.size(temporary) == 0L)
                throw new IOException("Panorama stitch produced no usable image");
            addPanoramaMetadata(session, frames, temporary, dimensions[0], dimensions[1]);
            progress.accept(100);
            SharedMediaOutput.publish(temporary, output);
            return new Result(output, dimensions[0], dimensions[1], frames.size());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Panorama stitching was interrupted", error);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void addPanoramaMetadata(PanoramaCaptureSession session,
                                            List<PanoramaCaptureSession.Frame> frames,
                                            Path output, int width, int height) throws IOException {
        ExifInterface source = new ExifInterface(frames.get(0).source().toFile());
        ExifInterface target = new ExifInterface(output.toFile());
        for (String tag : new String[]{
                ExifInterface.TAG_DATETIME,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                ExifInterface.TAG_DATETIME_DIGITIZED,
                ExifInterface.TAG_MAKE,
                ExifInterface.TAG_MODEL,
                ExifInterface.TAG_SOFTWARE,
                ExifInterface.TAG_F_NUMBER,
                ExifInterface.TAG_EXPOSURE_TIME,
                ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
                ExifInterface.TAG_FOCAL_LENGTH,
                ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
                ExifInterface.TAG_WHITE_BALANCE,
                ExifInterface.TAG_COLOR_SPACE,
                ExifInterface.TAG_LIGHT_SOURCE,
                ExifInterface.TAG_FLASH
        }) {
            String value = source.getAttribute(tag);
            if (value != null) target.setAttribute(tag, value);
        }
        target.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, Integer.toString(width));
        target.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, Integer.toString(height));
        target.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, Integer.toString(width));
        target.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, Integer.toString(height));
        target.setAttribute(ExifInterface.TAG_ORIENTATION,
                Integer.toString(ExifInterface.ORIENTATION_NORMAL));
        target.saveAttributes();

        double horizontalField = session.spec().fieldOfViewDegrees()
                + session.sweepDegrees();
        horizontalField = Math.min(359.9d, Math.max(session.spec().fieldOfViewDegrees(),
                horizontalField));
        double heading = frames.get(frames.size() / 2).yawDegrees() % 360d;
        if (heading < 0d) heading += 360d;
        double pitch = 0d;
        for (PanoramaCaptureSession.Frame frame : frames)
            pitch += frame.pitchDegrees();
        pitch /= frames.size();
        String packet = XmpGPano.buildPacket(
                width, height, horizontalField, heading, pitch);
        byte[] tagged = XmpGPano.insert(Files.readAllBytes(output), packet);
        Files.write(output, tagged, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }
}
