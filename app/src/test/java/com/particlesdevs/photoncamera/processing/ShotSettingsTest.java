package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;
import static org.mockito.Mockito.mockStatic;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

public class ShotSettingsTest {
    private final Settings live = new Settings();
    private MockedStatic<PhotonCamera> app;
    private ArrayList<IsoExpoSelector.ExpoPair> pairs;
    private boolean hdr;
    private float gain;

    private static IsoExpoSelector.ExpoPair pair(int iso) {
        return new IsoExpoSelector.ExpoPair(1000, 1, 2000, iso, 100, 6400, 100);
    }

    @Before public void setup() {
        pairs = IsoExpoSelector.fullpairs;
        hdr = IsoExpoSelector.HDR;
        gain = IsoExpoSelector.previewMatchGain;
        app = mockStatic(PhotonCamera.class);
        app.when(PhotonCamera::getSettings).thenReturn(live);
        live.selectedMode = CameraMode.NIGHT;
        live.rawSaver = 1;
        IsoExpoSelector.fullpairs = new ArrayList<>(List.of(pair(200)));
        IsoExpoSelector.HDR = true;
        IsoExpoSelector.previewMatchGain = 3f;
    }

    @After public void cleanup() {
        ShotSettings.end();
        app.close();
        IsoExpoSelector.fullpairs = pairs;
        IsoExpoSelector.HDR = hdr;
        IsoExpoSelector.previewMatchGain = gain;
    }

    @Test public void laterShotsAndSettingsDoNotReachAQueuedShot() {
        ShotSettings shot = ShotSettings.capture();
        live.selectedMode = CameraMode.VIDEO;
        live.rawSaver = 0;
        IsoExpoSelector.fullpairs.clear();
        IsoExpoSelector.HDR = false;
        IsoExpoSelector.previewMatchGain = 1f;

        shot.begin(null);
        assertEquals(CameraMode.NIGHT, ShotSettings.processingSettings().selectedMode);
        assertEquals(1, ShotSettings.processingSettings().rawSaver);
        assertEquals(200, ShotSettings.pairs().get(0).iso);
        assertTrue(ShotSettings.hdr());
        assertEquals(3f, ShotSettings.previewMatchGain(), 0);

        ShotSettings.end();
        assertNull(ShotSettings.processingSettings());
        assertFalse(ShotSettings.hdr());
    }

    @Test public void sharpeningUsesTheValuesOfTheShot() {
        try (var keys = mockStatic(com.particlesdevs.photoncamera.settings.PreferenceKeys.class)) {
            keys.when(com.particlesdevs.photoncamera.settings.PreferenceKeys::getSharpnessValue).thenReturn(0.5f);
            ShotSettings shot = ShotSettings.capture();
            keys.when(com.particlesdevs.photoncamera.settings.PreferenceKeys::getSharpnessValue).thenReturn(-1f);
            shot.withFrames(List.of(pair(50))).begin(null);
            assertEquals(0.5f, ShotSettings.sharpness(), 0);
            ShotSettings.end();
            assertEquals(-1f, ShotSettings.sharpness(), 0);
        }
    }

    @Test public void onlyTheProcessingThreadSeesTheShot() throws Exception {
        ShotSettings.capture().begin(null);
        Settings[] seen = {live};
        Thread other = new Thread(() -> seen[0] = ShotSettings.processingSettings());
        other.start();
        other.join();
        assertNull(seen[0]);
    }

    @Test public void framesAtPreviewBrightnessNeedNoExtraGain() {
        ShotSettings.capture().withFrames(List.of(pair(50), pair(25))).begin(null);
        assertEquals(1f, ShotSettings.previewMatchGain(), 0);
        assertEquals(2, ShotSettings.pairs().size());
        assertEquals(1, IsoExpoSelector.fullpairs.size());
    }
}
