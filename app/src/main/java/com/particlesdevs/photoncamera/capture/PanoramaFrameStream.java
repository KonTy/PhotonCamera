package com.particlesdevs.photoncamera.capture;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.util.Size;
import android.view.Surface;

import androidx.exifinterface.media.ExifInterface;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * YUV stream for panorama frames. It is a session output only in panorama mode and a
 * repeating target only during a sweep; the newest image is kept with its SENSOR_TIMESTAMP so the
 * frame's pose can be read at that time.
 */
public final class PanoramaFrameStream implements ImageReader.OnImageAvailableListener {
    /** Up to 4.9 MP; 36 decoded BGR frames still fit the native input budget. */
    static final int MAX_WIDTH = 2560;

    private final ImageReader reader;
    private final android.os.HandlerThread thread;
    private Image latest;
    private long lastImageMs;

    /**
     * The listener runs on the stream's own thread, alive as long as the reader: the camera
     * background thread is quit and recreated with the session, which left the reader posting
     * to a dead handler (no frames at all on device, 28866).
     */
    public PanoramaFrameStream(Size size) {
        thread = new android.os.HandlerThread("PanoramaStream");
        thread.start();
        // One candidate, one current frame, one queued frame and two acquisition slots.
        reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.YUV_420_888, 5);
        reader.setOnImageAvailableListener(this, new Handler(thread.getLooper()));
    }

    /** Largest 4:3 YUV size no wider than MAX_WIDTH; else the largest at most ~2.2 MP. */
    public static Size choose(StreamConfigurationMap map) {
        if (map == null) return null;
        Size[] sizes = map.getOutputSizes(ImageFormat.YUV_420_888);
        if (sizes == null) return null;
        Size best = null, fallback = null;
        for (Size s : sizes) {
            int w = Math.max(s.getWidth(), s.getHeight()), h = Math.min(s.getWidth(), s.getHeight());
            long area = (long) s.getWidth() * s.getHeight();
            if (w <= MAX_WIDTH && Math.abs(w * 3 - h * 4) <= w / 50
                    && (best == null || area > (long) best.getWidth() * best.getHeight())) best = s;
            if (area <= 2_300_000L && (fallback == null || area > (long) fallback.getWidth() * fallback.getHeight()))
                fallback = s;
        }
        return best != null ? best : fallback;
    }

    public Surface surface() {
        return reader.getSurface();
    }

    public Size size() {
        return new Size(reader.getWidth(), reader.getHeight());
    }

    @Override
    public void onImageAvailable(ImageReader source) {
        Image image;
        try {
            image = source.acquireLatestImage();
        } catch (IllegalStateException error) {
            return;
        }
        if (image == null) return;
        synchronized (this) {
            if (latest != null) latest.close();
            latest = image;
            lastImageMs = android.os.SystemClock.elapsedRealtime();
        }
    }

    /** Takes the newest image (the caller closes it); null when none arrived since the last take. */
    public synchronized Image take() {
        Image image = latest;
        latest = null;
        return image;
    }

    /** Uptime (ms) of the newest image received; 0 when none ever arrived. */
    public synchronized long lastImageMs() {
        return lastImageMs;
    }

    public synchronized void close() {
        if (latest != null) latest.close();
        latest = null;
        reader.close();
        thread.quitSafely();
    }

    /** Writes the image as a JPEG with an EXIF orientation that turns it upright. */
    public static void writeJpeg(Image image, int clockwiseDegrees, Path output) throws IOException {
        int w = image.getWidth(), h = image.getHeight();
        byte[] nv21 = nv21(image);
        YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
        try (OutputStream out = Files.newOutputStream(output)) {
            if (!yuv.compressToJpeg(new Rect(0, 0, w, h), 98, out))
                throw new IOException("Panorama frame JPEG encode failed");
        }
        ExifInterface exif = new ExifInterface(output.toFile());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(switch (((clockwiseDegrees % 360) + 360) % 360) {
            case 90 -> ExifInterface.ORIENTATION_ROTATE_90;
            case 180 -> ExifInterface.ORIENTATION_ROTATE_180;
            case 270 -> ExifInterface.ORIENTATION_ROTATE_270;
            default -> ExifInterface.ORIENTATION_NORMAL;
        }));
        exif.saveAttributes();
    }

    static byte[] nv21(Image image) {
        int w = image.getWidth(), h = image.getHeight();
        byte[] out = new byte[w * h * 3 / 2];
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer y = planes[0].getBuffer();
        int yRow = planes[0].getRowStride(), yPixel = planes[0].getPixelStride();
        int position = 0;
        for (int row = 0; row < h; row++) {
            if (yPixel == 1) {
                y.position(row * yRow);
                y.get(out, position, w);
                position += w;
            } else {
                for (int col = 0; col < w; col++) out[position++] = y.get(row * yRow + col * yPixel);
            }
        }
        ByteBuffer u = planes[1].getBuffer(), v = planes[2].getBuffer();
        int uRow = planes[1].getRowStride(), uPixel = planes[1].getPixelStride();
        int vRow = planes[2].getRowStride(), vPixel = planes[2].getPixelStride();
        for (int row = 0; row < h / 2; row++) {
            for (int col = 0; col < w / 2; col++) {
                out[position++] = v.get(row * vRow + col * vPixel);
                out[position++] = u.get(row * uRow + col * uPixel);
            }
        }
        return out;
    }
}
