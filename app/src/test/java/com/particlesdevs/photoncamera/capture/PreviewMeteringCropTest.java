package com.particlesdevs.photoncamera.capture;

import android.app.Application;
import android.graphics.Rect;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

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
}
