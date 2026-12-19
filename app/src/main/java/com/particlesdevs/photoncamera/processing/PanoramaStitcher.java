package com.particlesdevs.photoncamera.processing;

import com.particlesdevs.photoncamera.capture.PanoramaAxis;
import com.particlesdevs.photoncamera.capture.PanoramaCaptureSession;
import com.particlesdevs.photoncamera.capture.PanoramaCaptureSpec;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaCancelMonitor;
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
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

public final class PanoramaStitcher {
    /** method: 0 feature registration, 1 gyro cameras, 2 gyro registered seam, 3 sensor paste. */
    public record Result(Path output, int width, int height, int frames, int method) {
        public Result(Path output, int width, int height, int frames) {
            this(output, width, height, frames, 0);
        }

        /** True when feature registration failed and a gyro-placed fallback was saved. */
        public boolean simplified() {
            return method != 0;
        }
    }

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
            // Sweep-axis angles: heading for horizontal sweeps, elevation for vertical ones.
            double[] sweep = session.sweepAngles();
            System.arraycopy(sweep, 0, yaw, 0, yaw.length);
            PanoramaAxis axis = session.sweepAxis();
            int[] nativeProgress = {0};
            int[] cancel = {0};
            int[] dimensions = new int[9];
            progress.accept(0);
            PanoramaCancelMonitor monitor = new PanoramaCancelMonitor(
                    cancelled, progress, nativeProgress, cancel);
            monitor.start();
            String error;
            try {
                error = PanoramaNative.stitch(
                        sources, timestamps, yaw, pitch, roll, spec.fieldOfViewDegrees(axis), axis.nativeCode(),
                        temporary.toString(), nativeProgress, cancel, dimensions);
            } finally {
                monitor.stop();
            }
            RuntimeException monitorError = monitor.failure();
            if (monitorError != null) throw monitorError;
            progress.accept(Math.max(0, Math.min(100, nativeProgress[0])));
            if (cancelled.getAsBoolean() || cancel[0] != 0)
                throw new IllegalStateException("Panorama stitching cancelled");
            if (error != null)
                throw new IOException("Panorama stitch failed: " + error);
            if (dimensions[0] <= 0 || dimensions[1] <= 0
                    || !Files.isRegularFile(temporary) || Files.size(temporary) == 0L)
                throw new IOException("Panorama stitch produced no usable image");
            addPanoramaMetadata(session, frames, temporary, dimensions[0], dimensions[1],
                    dimensions[3] == 1 && axis == PanoramaAxis.HORIZONTAL, dimensions[4], dimensions[5], dimensions[6], dimensions[7]);
            progress.accept(100);
            SharedMediaOutput.publish(temporary, output);
            return new Result(output, dimensions[0], dimensions[1], frames.size(), dimensions[8]);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Panorama stitching was interrupted", error);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void addPanoramaMetadata(PanoramaCaptureSession session,
                                            List<PanoramaCaptureSession.Frame> frames,
                                            Path output, int width, int height,
                                            boolean exactGeometry, int fullWidth, int fullHeight,
                                            int cropLeft, int cropTop)
            throws IOException {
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

        // GPano is written only when the native stitch reproduced its exact placement in the
        // full sphere; the sensor-guided cylinder and unplaceable results carry no panorama tag.
        if (!exactGeometry) return;
        String packet;
        try {
            packet = XmpGPano.buildExactPacket(width, height, fullWidth, fullHeight, cropLeft, cropTop);
        } catch (IllegalArgumentException inconsistent) {
            return;
        }
        byte[] tagged = XmpGPano.insert(Files.readAllBytes(output), packet);
        Files.write(output, tagged, StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }
}
