package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.ui.camera.CameraQuickSettings.Field;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlLayoutConfig;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;

public class ModeChipPolicyTest {
    private static List<Field> v(CameraMode m, boolean hyper, boolean steady, boolean slow) {
        return ModeChipPolicy.visible(m, hyper, steady, slow);
    }

    @Test public void everyModeKeepsCoreChips() {
        for (CameraMode m : CameraMode.values()) {
            List<Field> f = v(m, false, false, false);
            assertTrue(m + " pipeline", f.contains(Field.PIPELINE));
            assertTrue(m + " focus", f.contains(Field.FOCUS));
            assertEquals(m + " duplicates", f.size(), new HashSet<>(f).size());
        }
    }

    @Test public void slowMotionHidesIrrelevantChips() {
        List<Field> f = v(CameraMode.VIDEO, false, false, true);
        for (Field hidden : new Field[]{Field.OUTPUT, Field.COLOR, Field.STABILIZATION,
                Field.SUBJECT, Field.RESPONSE}) {
            assertFalse(hidden.name(), f.contains(hidden));
        }
        assertTrue(f.contains(Field.FPS));
        assertTrue(f.contains(Field.RESOLUTION));
    }

    @Test public void lapseRowsOnlyInVideo() {
        assertTrue(v(CameraMode.VIDEO, true, false, false).contains(Field.HYPERLAPSE_SPEED));
        assertFalse(v(CameraMode.PHOTO, true, false, false).contains(Field.HYPERLAPSE_SPEED));
        assertTrue(v(CameraMode.VIDEO, false, true, false).contains(Field.SUPER_STEADY_PRESET));
        assertFalse(v(CameraMode.VIDEO, true, false, false).contains(Field.FPS));
    }

    @Test public void photoModesKeepOutputAndNightHasAstro() {
        assertTrue(v(CameraMode.PHOTO, false, false, false).contains(Field.OUTPUT));
        assertTrue(v(CameraMode.NIGHT, false, false, false).contains(Field.ASTRO));
        assertFalse(v(CameraMode.PHOTO, false, false, false).contains(Field.ASTRO));
        assertTrue(v(CameraMode.VIDEO, false, false, false).contains(Field.STABILIZATION));
        for (CameraMode m : new CameraMode[]{CameraMode.PHOTO, CameraMode.NIGHT}) {
            assertTrue(m + " steady", v(m, false, false, false).contains(Field.STABILIZATION));
            assertTrue(m + " frames", v(m, false, false, false).contains(Field.FRAMES));
        }
        assertFalse(v(CameraMode.UNLIMITED, false, false, false).contains(Field.FRAMES));
    }

    @Test public void meteringAndBracketFollowTheCaptureMode() {
        for (CameraMode m : CameraMode.values()) {
            List<Field> f = v(m, false, false, false);
            boolean still = m != CameraMode.VIDEO && m != CameraMode.RAWVIDEO;
            assertEquals(m + " metering", still, f.contains(Field.METERING));
            assertEquals(m + " bracket", m != CameraMode.VIDEO && m != CameraMode.PANORAMA,
                    f.contains(Field.BRACKET));
        }
    }

    private static List<ControlDescriptor> items(Mode m) {
        return ControlLayoutConfig.resolve(ControlDescriptor.Slot.OVERLAY, m,
                ControlLayoutConfig.Orientation.LANDSCAPE);
    }

    private static boolean has(List<ControlDescriptor> l, String id) {
        return l.stream().anyMatch(d -> d.id.equals(id));
    }

    @Test public void overlayUntouchedOutsideLapseAndSlowMo() {
        for (Mode m : new Mode[]{Mode.PHOTO, Mode.NIGHT}) {
            assertEquals(items(m), ModeChipPolicy.filterOverlay(items(m), m, true, true));
        }
        assertEquals(items(Mode.VIDEO), ModeChipPolicy.filterOverlay(items(Mode.VIDEO), Mode.VIDEO, false, false));
    }

    @Test public void overlayHyperlapseKeepsSpeedResolutionBitrate() {
        List<ControlDescriptor> f = ModeChipPolicy.filterOverlay(items(Mode.VIDEO), Mode.VIDEO, true, false);
        for (String keep : new String[]{"speed", "resolution", "bitrate", "focus_area"}) assertTrue(keep, has(f, keep));
        for (String gone : new String[]{"fps", "codec", "format", "quad", "stabilization", "bit_depth"}) assertFalse(gone, has(f, gone));
    }

    @Test public void overlaySlowMoKeepsFpsAndResolution() {
        List<ControlDescriptor> f = ModeChipPolicy.filterOverlay(items(Mode.VIDEO), Mode.VIDEO, false, true);
        assertTrue(has(f, "fps"));
        assertTrue(has(f, "resolution"));
        assertFalse(has(f, "stabilization"));
        assertFalse(has(f, "codec"));
    }

    @Test public void framesChipOnlyInStillModesAndVideoKeepsItsChips() {
        assertTrue(has(items(Mode.PHOTO), "frames"));
        assertTrue(has(items(Mode.NIGHT), "frames"));
        List<ControlDescriptor> video = ModeChipPolicy.filterOverlay(items(Mode.VIDEO), Mode.VIDEO, false, false);
        assertFalse(has(video, "frames"));
        for (String keep : new String[]{"codec", "bit_depth", "bitrate", "stabilization", "fps", "resolution"})
            assertTrue(keep, has(video, keep));
        assertEquals(Mode.VIDEO, CameraControlsController.toMode(CameraMode.VIDEO));
        assertEquals(Mode.VIDEO, CameraControlsController.toMode(CameraMode.RAWVIDEO));
        assertEquals(Mode.PHOTO, CameraControlsController.toMode(CameraMode.PHOTO));
        assertEquals(Mode.NIGHT, CameraControlsController.toMode(CameraMode.NIGHT));
    }

    @Test public void sharedChipsKeepTheirPlaceAcrossModes() {
        for (Mode m : new Mode[]{Mode.PHOTO, Mode.NIGHT, Mode.VIDEO}) {
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (ControlDescriptor d : items(m)) if (!"codec".equals(d.id) || m == Mode.VIDEO) ids.add(d.id);
            // FORMAT is hidden at runtime in video, where CODEC takes its slot.
            if (m == Mode.VIDEO) ids.remove("format");
            assertEquals(m.name(), "resolution", ids.get(0));
            assertEquals(m.name(), m == Mode.VIDEO ? "codec" : "format", ids.get(1));
            assertEquals(m.name(), java.util.Arrays.asList("aspect", "focus_area", "stabilization"),
                    ids.subList(2, 5));
        }
    }
}
