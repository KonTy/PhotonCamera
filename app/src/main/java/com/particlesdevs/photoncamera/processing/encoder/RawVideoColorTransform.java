package com.particlesdevs.photoncamera.processing.encoder;

import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.BlackLevelPattern;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.Image;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Per-frame RAW calibration; never substitutes a result from another frame. */
public final class RawVideoColorTransform {
    public final int width;
    public final int height;
    public final int rowLength;
    public final int cfa;
    public final long timestampNs;
    public final float white;
    private final float[] black;
    private final float[] gains;
    private final float[] matrix;
    private final ByteBuffer pixels;

    private RawVideoColorTransform(int width, int height, int rowStride, int cfa,
            long timestampNs, float white, float[] black, float[] gains,
            float[] matrix, ByteBuffer pixels) {
        this.width = width;
        this.height = height;
        this.rowLength = rowStride / 2;
        this.cfa = cfa;
        this.timestampNs = timestampNs;
        this.white = white;
        this.black = black.clone();
        this.gains = gains.clone();
        this.matrix = matrix.clone();
        this.pixels = pixels.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
    }

    public static RawVideoColorTransform from(Image image, CaptureResult result,
                                              CameraCharacteristics characteristics) {
        if (image == null || result == null || characteristics == null) {
            throw new IllegalArgumentException("RAW APV requires image, exact result and calibration");
        }
        Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
        if (timestamp == null || timestamp <= 0 || timestamp != image.getTimestamp()) {
            throw new IllegalArgumentException("RAW APV capture-result timestamp does not match image");
        }
        if (image.getFormat() != ImageFormat.RAW_SENSOR || image.getPlanes().length != 1) {
            throw new IllegalArgumentException("RAW APV requires one RAW_SENSOR plane, not YUV/RAW10");
        }
        android.graphics.Rect crop = image.getCropRect();
        if (crop == null || crop.left != 0 || crop.top != 0
                || crop.width() != image.getWidth() || crop.height() != image.getHeight()) {
            throw new IllegalArgumentException("RAW APV does not admit an unbound image crop");
        }
        Image.Plane plane = image.getPlanes()[0];
        Integer cfa = characteristics.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
        Integer white = result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL);
        if (white == null) white = characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
        float[] black = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL);
        if (black == null) {
            BlackLevelPattern pattern =
                    characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
            if (pattern == null) {
                throw new IllegalArgumentException("RAW APV has no sensor black-level calibration");
            }
            black = new float[]{pattern.getOffsetForIndex(0, 0), pattern.getOffsetForIndex(1, 0),
                    pattern.getOffsetForIndex(0, 1), pattern.getOffsetForIndex(1, 1)};
        }
        RggbChannelVector gainVector = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        ColorSpaceTransform transform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
        if (cfa == null || white == null || gainVector == null || transform == null) {
            throw new IllegalArgumentException("RAW APV has incomplete per-frame sensor color metadata");
        }
        float[] gains = {gainVector.getRed(), gainVector.getGreenEven(),
                gainVector.getGreenOdd(), gainVector.getBlue()};
        float[] matrix = new float[9];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                matrix[row * 3 + column] = transform.getElement(column, row).floatValue();
            }
        }
        ByteBuffer source = plane.getBuffer();
        if (!source.isDirect() || source.position() != 0) {
            throw new IllegalArgumentException("RAW APV requires a direct plane bound to the image origin");
        }
        ByteBuffer pixels = source.slice().order(ByteOrder.LITTLE_ENDIAN);
        validate(image.getWidth(), image.getHeight(), plane.getRowStride(), plane.getPixelStride(),
                pixels.remaining(), cfa, white, black, gains, matrix);
        return new RawVideoColorTransform(image.getWidth(), image.getHeight(), plane.getRowStride(),
                cfa, timestamp, white, black, gains, matrix, pixels);
    }

    static void validate(int width, int height, int rowStride, int pixelStride, long bytes,
            int cfa, float white, float[] black, float[] gains, float[] matrix) {
        if (width < 8 || height < 8 || width > 8192 || height > 8192
                || (width & 1) != 0 || (height & 1) != 0 || pixelStride != 2
                || (rowStride & 1) != 0 || rowStride < (long) width * 2
                || (long) (height - 1) * rowStride + (long) width * 2 > bytes
                || bytes > 24L * 1024 * 1024) {
            throw new IllegalArgumentException("RAW APV plane exceeds supported geometry/memory bounds");
        }
        if (cfa < CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB
                || cfa > CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_BGGR
                || !Float.isFinite(white) || white <= 0 || white > 65535
                || black == null || black.length != 4
                || gains == null || gains.length != 4 || matrix == null || matrix.length != 9) {
            throw new IllegalArgumentException("RAW APV has unsupported CFA or calibration shape");
        }
        for (float value : black) {
            if (!Float.isFinite(value) || value < 0 || value >= white) {
                throw new IllegalArgumentException("RAW APV has invalid black/white levels");
            }
        }
        for (float value : gains) {
            if (!Float.isFinite(value) || value <= 0 || value > 64) {
                throw new IllegalArgumentException("RAW APV white-balance gain is outside supported bounds");
            }
        }
        for (float value : matrix) {
            if (!Float.isFinite(value) || Math.abs(value) > 16) {
                throw new IllegalArgumentException("RAW APV color transform is outside supported bounds");
            }
        }
        float determinant = matrix[0] * (matrix[4] * matrix[8] - matrix[5] * matrix[7])
                - matrix[1] * (matrix[3] * matrix[8] - matrix[5] * matrix[6])
                + matrix[2] * (matrix[3] * matrix[7] - matrix[4] * matrix[6]);
        if (Math.abs(determinant) < 1e-8f) {
            throw new IllegalArgumentException("RAW APV color transform is singular");
        }
    }

    public ByteBuffer pixels() {
        return pixels.duplicate().order(ByteOrder.LITTLE_ENDIAN);
    }

    public float[] black() { return black.clone(); }
    public float[] gains() { return gains.clone(); }
    public float[] matrix() { return matrix.clone(); }
}
