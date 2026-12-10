package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;

import org.junit.Test;

import java.util.List;

public class TopBarChipPolicyTest {
    private static List<ControlDescriptor> items(Mode m) {
        return ControlLayoutConfig.resolve(ControlDescriptor.Slot.OVERLAY, m,
                ControlLayoutConfig.Orientation.LANDSCAPE);
    }

    @Test public void photoAndNightAreUntouched() {
        for (Mode m : new Mode[]{Mode.PHOTO, Mode.NIGHT}) {
            assertEquals(items(m), TopBarChipPolicy.filter(items(m), m, true, true));
        }
    }

    @Test public void plainVideoIsUntouched() {
        assertEquals(items(Mode.VIDEO), TopBarChipPolicy.filter(items(Mode.VIDEO), Mode.VIDEO, false, false));
    }

    @Test public void hyperlapseKeepsSpeedResolutionAndBitrate() {
        List<ControlDescriptor> f = TopBarChipPolicy.filter(items(Mode.VIDEO), Mode.VIDEO, true, false);
        for (ControlDescriptor d : f) {
            assertFalse(d.id, TopBarChipPolicy.hidden(Mode.VIDEO, true, false).contains(d.id));
        }
        for (String keep : new String[]{"speed", "resolution", "bitrate", "focus_area"}) {
            assertTrue(keep, f.stream().anyMatch(d -> d.id.equals(keep)));
        }
        assertFalse(f.stream().anyMatch(d -> d.id.equals("codec") || d.id.equals("fps")));
    }

    @Test public void slowMotionKeepsFpsAndResolution() {
        List<ControlDescriptor> f = TopBarChipPolicy.filter(items(Mode.VIDEO), Mode.VIDEO, false, true);
        assertTrue(f.stream().anyMatch(d -> d.id.equals("fps")));
        assertTrue(f.stream().anyMatch(d -> d.id.equals("resolution")));
        assertFalse(f.stream().anyMatch(d -> d.id.equals("stabilization")));
    }
}
