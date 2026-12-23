package com.particlesdevs.photoncamera.processing.parameters;

import android.hardware.camera2.CameraCharacteristics;
import android.app.Application;
import android.util.Range;
import android.util.SizeF;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.control.Gyro;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class AstroExposurePolicyTest {
    @Test public void fiveHundredRuleRespectsFocalLengthAndSensorRange() {
        long second = ExposureIndex.sec;
        assertEquals(second * 500 / 24,
                AstroExposurePolicy.trailSafeExposureNs(24, second * 30));
        assertEquals(second * 5,
                AstroExposurePolicy.trailSafeExposureNs(100, second * 30));
        assertEquals(second * 3,
                AstroExposurePolicy.trailSafeExposureNs(24, second * 3));
    }

    @Test public void absoluteBoundsAvoidExtremeAndImpossibleExposures() {
        long second = ExposureIndex.sec;
        assertEquals(second * 30,
                AstroExposurePolicy.trailSafeExposureNs(10, second * 60));
        assertEquals(second / 10,
                AstroExposurePolicy.trailSafeExposureNs(5000, second));
    }

    @Test public void rampStartNeverExceedsTheSensorBoundedTrailLimit() {
        long second = ExposureIndex.sec;
        assertEquals(1_000L, AstroExposurePolicy.trailRampStartNs(1_000L, 2 * second));
        assertEquals(50_000_000L,
                AstroExposurePolicy.trailRampStartNs(100_000_000L, 2 * second));
        assertEquals(2 * second,
                AstroExposurePolicy.trailRampStartNs(10 * second, 2 * second));
        assertThrows(IllegalArgumentException.class,
                () -> AstroExposurePolicy.trailRampStartNs(0, second));
        assertThrows(IllegalArgumentException.class,
                () -> AstroExposurePolicy.trailRampStartNs(second, 0));
    }

    @Test public void malformedBoundsFailClosed() {
        assertThrows(IllegalArgumentException.class,
                () -> AstroExposurePolicy.trailSafeExposureNs(0, 1_000_000_000L));
        assertThrows(IllegalArgumentException.class,
                () -> AstroExposurePolicy.trailSafeExposureNs(Double.NaN, 1_000_000_000L));
        assertThrows(IllegalArgumentException.class,
                () -> AstroExposurePolicy.trailSafeExposureNs(24, 0));
    }

    private IsoExpoSelector.ExpoPair nightTripodPair(boolean astro) {
        CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(org.mockito.ArgumentMatchers.<CameraCharacteristics.Key<?>>any()))
                .thenAnswer(call -> {
                    CameraCharacteristics.Key<?> key = call.getArgument(0);
                    if (key == CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                        return new Range<>(1_000_000L,30_000_000_000L);
                    if (key == CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                        return new Range<>(100,3200);
                    if (key == CameraCharacteristics.SENSOR_MAX_ANALOG_SENSITIVITY)
                        return 100;
                    if (key == CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                        return new float[]{4.7f};
                    if (key == CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                        return new SizeF(7f,5.25f);
                    return null;
                });
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.NIGHT;
        settings.exposureCompensation = 0;
        Gyro gyro = mock(Gyro.class);
        when(gyro.getTripod()).thenReturn(true);
        CaptureController capture = mock(CaptureController.class);
        capture.mPreviewExposureTime = 8_000_000_000L;
        capture.mPreviewIso = 3200;
        capture.exposureBalanceMultiplier = 1f;
        capture.exposureBalanceIsoLimit = -1;
        capture.exposureBalanceShutterLimit = -1;
        CameraCharacteristics previous = CaptureController.mCameraCharacteristics;
        CaptureController.mCameraCharacteristics = characteristics;
        boolean previousHdr = IsoExpoSelector.HDR;
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(PhotonCamera::getSettings).thenReturn(settings);
            app.when(PhotonCamera::getGyro).thenReturn(gyro);
            IsoExpoSelector.HDR = false;
            return IsoExpoSelector.GenerateExpoPair(-1,capture,astro);
        } finally {
            CaptureController.mCameraCharacteristics = previous;
            IsoExpoSelector.HDR = previousHdr;
        }
    }

    @Test public void nightTripodOptInActuallyExtendsTheIsoExposureSelectorPolicy() {
        IsoExpoSelector.ExpoPair pair = nightTripodPair(true);
        long limit = AstroExposurePolicy.trailSafeExposureNs(
                (36.0 / 7.0) * 4.7,30_000_000_000L);
        assertTrue(pair.exposure > 2 * ExposureIndex.sec);
        assertTrue(pair.exposure <= limit);
    }

    @Test public void astroOffKeepsTheExistingTripodCurveInsteadOfTheAstroLimit() {
        IsoExpoSelector.ExpoPair normal = nightTripodPair(false);
        IsoExpoSelector.ExpoPair astro = nightTripodPair(true);
        assertTrue("normal=" + normal.exposure + " astro=" + astro.exposure,
                normal.exposure < astro.exposure);
    }

    @Test
    public void stillsUseShortEnoughFramesAndBoundTheWait() {
        long second = 1_000_000_000L;
        assertEquals(16 * second, AstroExposurePolicy.stillExposureNs(23, second * 30));
        assertEquals(5 * second, AstroExposurePolicy.stillExposureNs(100, second * 30));
        assertEquals(7, AstroExposurePolicy.stillFrames(16 * second, 20));
        assertEquals(20, AstroExposurePolicy.stillFrames(second, 20));
        assertEquals(6, AstroExposurePolicy.stillFrames(30 * second, 20));
        assertEquals(4, AstroExposurePolicy.stillFrames(30 * second, 4));
    }
}
