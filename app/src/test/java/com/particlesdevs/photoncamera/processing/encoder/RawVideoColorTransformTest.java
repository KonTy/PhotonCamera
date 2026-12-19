package com.particlesdevs.photoncamera.processing.encoder;

import android.app.Application;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.BlackLevelPattern;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.Image;
import android.util.Rational;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.ByteBuffer;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class RawVideoColorTransformTest {
    private Image image;
    private Image.Plane plane;
    private CaptureResult result;
    private CameraCharacteristics characteristics;
    private static final float[] BLACK = {64, 65, 66, 67};
    private static final float[] GAINS = {2, 1, 1.1f, 1.5f};
    private static final float[] MATRIX = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    @Before public void initialiseExactRawFrame() {
        image = mock(Image.class);
        plane = mock(Image.Plane.class);
        result = mock(CaptureResult.class);
        characteristics = mock(CameraCharacteristics.class);
        when(image.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(image.getWidth()).thenReturn(8);
        when(image.getHeight()).thenReturn(8);
        when(image.getTimestamp()).thenReturn(123L);
        when(image.getCropRect()).thenReturn(new Rect(0, 0, 8, 8));
        when(image.getPlanes()).thenReturn(new Image.Plane[]{plane});
        when(plane.getRowStride()).thenReturn(20);
        when(plane.getPixelStride()).thenReturn(2);
        when(plane.getBuffer()).thenReturn(ByteBuffer.allocateDirect(156));
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(123L);
        when(result.get(CaptureResult.COLOR_CORRECTION_GAINS))
                .thenReturn(new RggbChannelVector(2, 1, 1.1f, 1.5f));
        when(result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM))
                .thenReturn(new ColorSpaceTransform(new Rational[]{
                        new Rational(1, 1), Rational.ZERO, Rational.ZERO,
                        Rational.ZERO, new Rational(1, 1), Rational.ZERO,
                        Rational.ZERO, Rational.ZERO, new Rational(1, 1)}));
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT))
                .thenReturn(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB);
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)).thenReturn(1023);
        when(characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN))
                .thenReturn(new BlackLevelPattern(new int[]{64, 65, 66, 67}));
    }

    @Test public void acceptsLastRowWithoutStridePaddingAndDoesNotMutateSource() {
        ByteBuffer source = plane.getBuffer();
        RawVideoColorTransform frame = RawVideoColorTransform.from(image, result, characteristics);
        assertEquals(10, frame.rowLength);
        assertEquals(156, frame.pixels().remaining());
        assertTrue(frame.pixels().isReadOnly());
        assertEquals(0, source.position());
        assertArrayEquals(BLACK, frame.black(), 0);
        assertArrayEquals(GAINS, frame.gains(), 0);
        assertArrayEquals(MATRIX, frame.matrix(), 0);
        verify(image, never()).close();
    }

    @Test public void dynamicLevelsOverrideOnlyStaticCalibrationNotCaptureIdentity() {
        float[] dynamic = {100.5f, 101, 102, 103};
        when(result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)).thenReturn(dynamic);
        when(result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL)).thenReturn(4095);
        RawVideoColorTransform frame = RawVideoColorTransform.from(image, result, characteristics);
        dynamic[0] = 0;
        assertEquals(4095, frame.white, 0);
        assertEquals(100.5f, frame.black()[0], 0);
        float[] returned = frame.gains();
        returned[0] = 0;
        assertEquals(2, frame.gains()[0], 0);
    }

    @Test public void preservesNonSymmetricRowMajorTransform() {
        when(result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM))
                .thenReturn(new ColorSpaceTransform(new Rational[]{
                        new Rational(2, 1), new Rational(-1, 2), new Rational(1, 4),
                        Rational.ZERO, new Rational(3, 1), new Rational(-1, 4),
                        Rational.ZERO, Rational.ZERO, new Rational(4, 1)}));
        assertArrayEquals(new float[]{2, -.5f, .25f, 0, 3, -.25f, 0, 0, 4},
                RawVideoColorTransform.from(image, result, characteristics).matrix(), 0);
    }

    @Test public void acceptsAllFourBayerLayoutsButNotMonochromeOrRgb() {
        for (int cfa = 0; cfa < 4; cfa++) validate(8, 8, 20, 2, 156, cfa, 1023, BLACK, GAINS, MATRIX);
        denied(() -> validate(8, 8, 20, 2, 156, 4, 1023, BLACK, GAINS, MATRIX));
    }

    @Test public void rejectsWrongOrAbsentResultEvenWithCompleteOtherCalibration() {
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(124L);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(null);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
        denied(() -> RawVideoColorTransform.from(image, null, characteristics));
    }

    @Test public void rejectsYuvPackedRawAndUnboundCrop() {
        when(image.getFormat()).thenReturn(ImageFormat.YUV_420_888);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
        when(image.getFormat()).thenReturn(ImageFormat.RAW10);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
        when(image.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(image.getCropRect()).thenReturn(new Rect(2, 0, 8, 8));
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
    }

    @Test public void rejectsMissingPerFrameGainsRatherThanInventingWhiteBalance() {
        when(result.get(CaptureResult.COLOR_CORRECTION_GAINS)).thenReturn(null);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
    }

    @Test public void rejectsMovedOrHeapPlaneInsteadOfChangingBayerOrigin() {
        ByteBuffer moved = ByteBuffer.allocateDirect(160);
        moved.position(2);
        when(plane.getBuffer()).thenReturn(moved);
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
        when(plane.getBuffer()).thenReturn(ByteBuffer.allocate(156));
        denied(() -> RawVideoColorTransform.from(image, result, characteristics));
    }

    @Test public void rejectsTruncatedOddPaddedAndOverBudgetGeometry() {
        denied(() -> validate(8, 8, 20, 2, 155, 0, 1023, BLACK, GAINS, MATRIX));
        denied(() -> validate(8, 8, 19, 2, 156, 0, 1023, BLACK, GAINS, MATRIX));
        denied(() -> validate(7, 8, 20, 2, 156, 0, 1023, BLACK, GAINS, MATRIX));
        denied(() -> validate(8, 8, 20, 1, 156, 0, 1023, BLACK, GAINS, MATRIX));
        denied(() -> validate(8192, 8192, 16384, 2, 134217728, 0, 1023, BLACK, GAINS, MATRIX));
        denied(() -> validate(Integer.MAX_VALUE, 8, 20, 2, 156, 0, 1023, BLACK, GAINS, MATRIX));
    }

    @Test public void rejectsInvalidLevelsGainsAndSingularTransforms() {
        denied(() -> validate(8, 8, 20, 2, 156, 0, 0, BLACK, GAINS, MATRIX));
        denied(() -> validate(8, 8, 20, 2, 156, 0, 1023,
                new float[]{64, 64, Float.NaN, 64}, GAINS, MATRIX));
        denied(() -> validate(8, 8, 20, 2, 156, 0, 1023,
                new float[]{64, 64, 1023, 64}, GAINS, MATRIX));
        denied(() -> validate(8, 8, 20, 2, 156, 0, 1023, BLACK,
                new float[]{2, 1, Float.POSITIVE_INFINITY, 1}, MATRIX));
        denied(() -> validate(8, 8, 20, 2, 156, 0, 1023, BLACK,
                new float[]{2, 0, 1, 1}, MATRIX));
        denied(() -> validate(8, 8, 20, 2, 156, 0, 1023, BLACK, GAINS, new float[9]));
    }

    private static void validate(int width, int height, int rowStride, int pixelStride,
            long bytes, int cfa, float white, float[] black, float[] gains, float[] matrix) {
        RawVideoColorTransform.validate(width, height, rowStride, pixelStride,
                bytes, cfa, white, black, gains, matrix);
    }

    private static void denied(Runnable action) {
        assertThrows(IllegalArgumentException.class, action::run);
    }
}
