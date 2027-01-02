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
    @Test public void aLitTorchShowsOnTheTopBarInEveryMode() {
        for (ControlDescriptor.Mode mode : ControlDescriptor.Mode.values())
            org.junit.Assert.assertTrue(ControlLayoutConfig
                    .resolve(ControlDescriptor.Slot.OVERLAY, mode, ControlLayoutConfig.Orientation.LANDSCAPE)
                    .stream().anyMatch(d -> d.id.equals("flash")));
        org.junit.Assert.assertFalse(ControlLayoutConfig.overflow().contains("flash"));
    }

    @Test public void meterSitsOnTheSideRailBesideFocus() {
        for (Orientation o : Orientation.values()) for (Mode m : Mode.values()) {
            java.util.List<String> ids = new java.util.ArrayList<>();
            for (ControlDescriptor d : ControlLayoutConfig.resolve(Slot.R4, m, o)) ids.add(d.id);
            assertEquals(ids.indexOf("focus") + 1, ids.indexOf("meter"));
        }
        assertEquals("METER", CameraControlRegistry.get("meter").label);
        assertTrue(CameraControlRegistry.isPicker("meter"));
    }

    @Test
    public void everyLayoutIdExistsInRegistryAndMatchesSlot() {
        for (Orientation o : Orientation.values()) {
            for (Slot s : new Slot[]{Slot.R4, Slot.OVERLAY, Slot.PINNED}) {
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
    public void everyOverlayChipHasAnOptionListOrIsDeclaredAToggle() {
        for (ControlDescriptor d : CameraControlRegistry.all().values()) {
            if (d.defaultSlot != Slot.OVERLAY) continue;
            assertTrue(d.id + " must be exactly one of picker/toggle",
                    CameraControlRegistry.isPicker(d.id) ^ CameraControlRegistry.isToggle(d.id));
        }
    }

    @Test
    public void resolveHonoursModeVisibility() {
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.PHOTO, Orientation.PORTRAIT)
                .stream().anyMatch(d -> d.id.equals("stabilization")));
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.NIGHT, Orientation.PORTRAIT)
                .stream().anyMatch(d -> d.id.equals("frames")));
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.VIDEO, Orientation.PORTRAIT)
                .stream().noneMatch(d -> d.id.equals("frames")));
        assertTrue(ControlLayoutConfig.resolve(Slot.OVERLAY, Mode.VIDEO, Orientation.LANDSCAPE)
                .stream().anyMatch(d -> d.id.equals("stabilization")));
    }

    @Test
    public void settingsAndPaletteArePinnedInEveryModeAndOrientation() {
        for (Mode m : Mode.values()) for (Orientation o : Orientation.values()) {
            java.util.List<ControlDescriptor> pinned = ControlLayoutConfig.resolve(Slot.PINNED, m, o);
            assertTrue(pinned.stream().anyMatch(d -> d.id.equals("settings")));
            assertTrue(pinned.stream().anyMatch(d -> d.id.equals("color_profile")));
        }
    }

    @Test
    public void formatters() {
        assertEquals("1/60", CameraControlRegistry.get("shutter").formatter.format(1f / 60f));
        assertEquals("+1.0", CameraControlRegistry.get("ev").formatter.format(1f));
    }

    @Test public void nightR4HasNoManualExposureControls() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (ControlDescriptor d : ControlLayoutConfig.resolve(Slot.R4, Mode.NIGHT, Orientation.PORTRAIT))
            ids.add(d.id);
        assertFalse(ids.contains("iso"));
        assertFalse(ids.contains("shutter"));
        assertTrue(ids.containsAll(java.util.Arrays.asList("ev", "overflow", "focus")));
        assertFalse(ids.contains("aperture"));
    }

    @Test public void apertureFollowsShutterAndWbMovesIntoOverflow() {
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (ControlDescriptor d : ControlLayoutConfig.resolve(Slot.R4, Mode.PHOTO, Orientation.LANDSCAPE))
            ids.add(d.id);
        assertEquals(ids.indexOf("shutter") + 1, ids.indexOf("aperture"));
        assertEquals(0, ids.indexOf("overflow"));
        assertFalse(ids.contains("wb"));
        assertTrue(ControlLayoutConfig.overflow().contains("wb"));
        assertFalse(CameraControlRegistry.get("aperture").adjustable());
    }
}
