package com.particlesdevs.photoncamera.ui.camera.viewmodel;

import android.hardware.camera2.CameraCharacteristics;

import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class AuxButtonsViewModelRouteFilterTest {
    private static final String OPPO_FINGERPRINT =
            "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
                    + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys";

    @Test public void exactOppoFingerprintRemovesDeadOneAndThreeXControls() {
        List<CameraLensData> lenses = new ArrayList<>();
        lenses.add(lens("2", 1.0f));
        lenses.add(lens("3", 0.593f));
        lenses.add(lens("4", 2.963f));
        lenses.add(lens("5", 9.810f));

        assertEquals(
                List.of("3", "5"),
                AuxButtonsViewModel.availableRearIds(
                        OPPO_FINGERPRINT, lenses));
    }

    @Test public void otherFirmwareKeepsAdvertisedRearControls() {
        List<CameraLensData> lenses = List.of(
                lens("2", 1.0f),
                lens("3", 0.6f),
                lens("4", 3.0f),
                lens("5", 9.8f));

        assertEquals(
                List.of("3", "2", "4", "5"),
                AuxButtonsViewModel.availableRearIds(
                        "different-device", lenses));
    }

    private static CameraLensData lens(String id, float zoom) {
        CameraLensData lens = new CameraLensData(id);
        lens.setFacing(CameraCharacteristics.LENS_FACING_BACK);
        lens.setZoomFactor(zoom);
        return lens;
    }
}
