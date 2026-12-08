package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;
import org.junit.Test;
import java.io.File;
import java.nio.file.Files;

public class BarStyleTest {
    @Test public void defaultIsBlurAndBlackIsOpaque() {
        assertEquals(BarStyle.Mode.BLUR, BarStyle.parse(BarStyle.DEFAULT_VALUE));
        assertEquals(BarStyle.Mode.BLUR, BarStyle.parse(null));
        assertEquals(BarStyle.Mode.BLACK, BarStyle.parse("black"));
        assertEquals(0xFF000000, BarStyle.background(BarStyle.Mode.BLACK));
        assertTrue((BarStyle.background(BarStyle.Mode.BLUR) >>> 24) >= 0xA0);
        assertTrue(BarStyle.blurs(BarStyle.Mode.BLUR));
        assertFalse(BarStyle.blurs(BarStyle.Mode.BLACK));
    }

    @Test public void registryAndResourcesDefaultToBlur() throws Exception {
        String reg = new String(Files.readAllBytes(new File("src/main/java/com/particlesdevs/photoncamera/ui/settings/SettingsRegistry.java").toPath()));
        assertTrue(reg.contains("s(\"pref_bar_background_key\", Type.LIST, \"blur\""));
        String d = new String(Files.readAllBytes(new File("src/main/res/values/default_prefs.xml").toPath()));
        assertTrue(d.contains("pref_bar_background_default_value\" translatable=\"false\">blur<"));
    }

    @Test public void noBarHardcodesItsOwnBackground() throws Exception {
        for (String f : new String[]{"CameraControlsController.java", "CameraFragment.java"}) {
            String s = new String(Files.readAllBytes(new File("src/main/java/com/particlesdevs/photoncamera/ui/camera/" + f).toPath()));
            assertFalse(f, s.contains("overlayHost.setBackgroundColor"));
            assertFalse(f, s.contains("overlayRow.setBackgroundColor"));
        }
    }
}
