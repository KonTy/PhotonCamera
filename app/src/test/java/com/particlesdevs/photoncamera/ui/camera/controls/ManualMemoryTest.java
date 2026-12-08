package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;

import org.junit.Test;

public class ManualMemoryTest {
    @Test
    public void valuesAreRememberedPerMode() {
        ManualMemory m = new ManualMemory();
        m.save(Mode.PHOTO, 1, 400, 1e7, 4500, -1, true);
        m.save(Mode.VIDEO, 0, 100, 1e7, 0, -1, true);
        assertArrayEquals(new double[]{1, 400, 1e7, 4500, -1}, m.recall(Mode.PHOTO), 0);
        assertArrayEquals(new double[]{0, 100, 1e7, 0, -1}, m.recall(Mode.VIDEO), 0);
        assertNull(m.recall(Mode.NIGHT));
    }

    @Test
    public void autoClearsTheMemory() {
        ManualMemory m = new ManualMemory();
        m.save(Mode.PHOTO, 1, 400, 0, 0, -1, true);
        m.save(Mode.PHOTO, 0, 0, 0, 0, -1, false);
        assertNull(m.recall(Mode.PHOTO));
    }
}
