package com.particlesdevs.photoncamera.capture;

import android.app.Application;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.MeteringRectangle;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import org.mockito.MockedStatic;
import org.robolectric.util.ReflectionHelpers;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import java.util.Arrays;
import java.util.HashMap;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class PreviewMeteringCropTest {
    @Test public void unchangedNativePhotoPreservesFullSensorContent() {
        Rect crop = new Rect(0, 0, 4096, 3072);
        assertEquals(crop, CaptureController.centeredPreviewCrop(crop, 2560, 1920));
    }

    @Test public void videoMappingUsesNativeStreamCropWithoutChangingCameraCrop() {
        Rect crop = new Rect(0, 0, 4096, 3072);
        assertEquals(new Rect(0, 384, 4096, 2688),
                CaptureController.centeredPreviewCrop(crop, 1920, 1080));
        assertEquals(new Rect(0, 0, 4096, 3072), crop);
    }

    @Test public void zoomCropKeepsItsOwnCenterAndOffsets() {
        assertEquals(new Rect(1024, 960, 3072, 2112),
                CaptureController.centeredPreviewCrop(new Rect(1024, 768, 3072, 2304), 1920, 1080));
    }

    @Test public void invalidGeometryCannotMeter() {
        assertNull(CaptureController.centeredPreviewCrop(null, 1920, 1080));
        assertNull(CaptureController.centeredPreviewCrop(new Rect(), 1920, 1080));
        assertNull(CaptureController.centeredPreviewCrop(new Rect(0, 0, 100, 100), 0, 1080));
    }

    @Test public void selectableZonesStayCenteredInsideTheActualZoomCrop() {
        Rect crop = new Rect(100, 200, 1100, 1000);
        for (String policy : new String[]{"spot", "center", "wide"}) {
            int divisor = policy.equals("spot") ? 10 : policy.equals("wide") ? 2 : 5;
            MeteringRectangle[] regions = CaptureController.focusRegions(policy, crop, 1);
            assertEquals(1, regions.length);
            Rect region = regions[0].getRect();
            assertEquals(crop.centerX(), region.centerX());
            assertEquals(crop.centerY(), region.centerY());
            assertEquals(crop.width() / divisor, region.width());
            assertEquals(policy.equals("wide") ? 300 : crop.height() / divisor, region.height());
            assertTrue(crop.contains(region));
        }
        assertEquals(new Rect(100, 200, 1100, 1000), crop);
    }

    @Test public void unsupportedZonesCannotManufactureLensRegionSupport() {
        for (String policy : new String[]{"spot", "center", "wide", "regions", "unknown"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> CaptureController.focusRegions(policy, new Rect(0, 0, 100, 100), 0));
        }
        assertThrows(IllegalArgumentException.class,
                () -> CaptureController.focusRegions("regions", new Rect(0, 0, 100, 100), 1));
        for (String policy : new String[]{"spot", "wide"}) {
            assertEquals(new Rect(100, 200, 101, 201),
                    CaptureController.focusRegions(policy, new Rect(100, 200, 101, 201), 1)[0].getRect());
        }
    }

    @Test public void highResolutionTapRetainsItsPositionAndWeight() {
        MeteringRectangle tap = new MeteringRectangle(800, 600, 200, 200, 122);
        MeteringRectangle scaled = CaptureController.scaleAfRegions(new MeteringRectangle[]{tap},
                new Rect(0, 0, 4080, 3064), new Rect(0, 0, 16320, 12256))[0];
        assertEquals(new Rect(3200, 2400, 4000, 3200), scaled.getRect());
        assertEquals(122, scaled.getMeteringWeight());
    }

    @Test public void zoneClampsAtEdgesAndRotatesInTheZoomedSensorCrop() {
        Rect crop = new Rect(300, 150, 1500, 1050);
        assertEquals(new Rect(300,750,700,1050), CaptureController.focusRegions("zone", crop, 1, 0, 1, 0, false)[0].getRect());
        assertEquals(new Rect(300,150,700,450), CaptureController.focusRegions("zone", crop, 1, 0, 1, 90, false)[0].getRect());
        assertEquals(new Rect(1100,750,1500,1050), CaptureController.focusRegions("zone", crop, 1, 0, 1, 0, true)[0].getRect());
    }

    @Test public void everyFixedAreaUsesTheSameFractionInPreviewAndSensorSpace() {
        Rect crop = new Rect(480, 360, 2400, 1440);
        for (String policy : new String[]{"spot", "center", "zone", "wide"}) {
            Rect area = CaptureController.focusRegions(policy, crop, 1)[0].getRect();
            float fraction = CaptureController.fixedAfAreaFraction(policy);
            assertEquals(crop.width() * fraction, area.width(), 1f);
            assertEquals(crop.height() * (policy.equals("wide") ? .375f : fraction), area.height(), 1f);
            assertEquals(crop.centerX(), area.centerX());
            assertEquals(crop.centerY(), area.centerY());
        }
    }

    @Test
    @Config(shadows = SubjectFocusPolicyTest.BuilderShadow.class)
    public void actualZoneApplicationRetainsManualFocusAndMetersOnlySupportedChannels() {
        CameraCharacteristics previous = CaptureController.mCameraCharacteristics;
        CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
        CaptureController.mCameraCharacteristics = characteristics;
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                    call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
                CaptureController controller = mock(CaptureController.class, CALLS_REAL_METHODS);
                ReflectionHelpers.setField(controller, "mVideoLock", new Object());
                ParamController manual = mock(ParamController.class);
                manual.FOCUS = 0;
                ReflectionHelpers.setField(controller, "paramController", manual);
                controller.mTouchFocus = mock(TouchFocus.class);
                controller.mSensorOrientation = 90;
                controller.mPreviewRequestBuilder = Shadow.newInstanceOf(CaptureRequest.Builder.class);
                SubjectFocusPolicyTest.BuilderShadow builder = Shadow.extract(controller.mPreviewRequestBuilder);
                builder.values = new HashMap<>();
                builder.values.put(CaptureRequest.SCALER_CROP_REGION.getName(), new Rect(100, 200, 1100, 1000));
                when(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(1);
                when(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)).thenReturn(1);
                doReturn(true).when(controller).canEditCaptureConfiguration();
                doNothing().when(controller).clearSubjectFocusOwnership();
                doNothing().when(controller).rebuildPreviewBuilder();
                for (String policy : new String[]{"spot", "wide"}) {
                    preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn(policy);
                    controller.applyFocusConfiguration(false);
                    MeteringRectangle[] actual = controller.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS);
                    assertArrayEquals(CaptureController.focusRegions(policy, new Rect(100, 200, 1100, 1000), 1), actual);
                    assertArrayEquals(actual, controller.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AE_REGIONS));
                    assertEquals(0, manual.FOCUS, 0);
                }
                verifyNoInteractions(manual);
                verify(controller.mTouchFocus, times(2)).clearFocusOwnership();
                assertFalse(builder.writes.contains(CaptureRequest.CONTROL_AWB_REGIONS.getName()));
                assertFalse(builder.writes.contains(CaptureRequest.CONTROL_AE_MODE.getName()));
                verify(controller, times(2)).rebuildPreviewBuilder();
            }
        } finally {
            CaptureController.mCameraCharacteristics = previous;
        }
    }
}
