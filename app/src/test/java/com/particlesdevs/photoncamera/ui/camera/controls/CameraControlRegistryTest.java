package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Slot;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlLayoutConfig.Orientation;

import org.junit.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

public class CameraControlRegistryTest {
    @Test
    public void everyLayoutIdExistsInRegistryAndMatchesSlot() {
        for (Orientation o : Orientation.values()) {
            for (Slot s : new Slot[]{Slot.R4, Slot.OVERLAY}) {
                Set<String> seen = new HashSet<>();
                for (String id : ControlLayoutConfig.slot(s, o)) {
                    ControlDescriptor d = CameraControlRegistry.get(id);
                    assertNotNull("unknown id " + id, d);
                    assertEquals(id, s, d.defaultSlot);
                    assertTrue("duplicate " + id, seen.add(id));
                }
            }
        }
    }

    @Test
    public void everyControlHasExactlyOneBinding() {
        Set<ControlDescriptor.BindingKey> keys = EnumSet.noneOf(ControlDescriptor.BindingKey.class);
        for (ControlDescriptor d : CameraControlRegistry.all().values()) {
            assertNotNull(d.binding);
            assertTrue("shared binding " + d.binding, keys.add(d.binding));
        }
        assertEquals(ControlDescriptor.BindingKey.values().length, keys.size());
    }

    @Test
    public void resolveHonoursModeVisibility() {
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.PHOTO, Orientation.PORTRAIT)
                .stream().noneMatch(d -> d.id.equals("stabilization")));
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.VIDEO, Orientation.LANDSCAPE)
                .stream().anyMatch(d -> d.id.equals("stabilization")));
    }

    @Test
    public void formatters() {
        assertEquals("1/60", CameraControlRegistry.get("shutter").formatter.format(1f / 60f));
        assertEquals("+1.0", CameraControlRegistry.get("ev").formatter.format(1f));
    }
}
