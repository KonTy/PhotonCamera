package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StripFitTest {
    @Test public void sevenCellsFitLandscapeColumn() {
        int available = 1080 - 140, margin = 11, min = 85, max = 131;
        for (int count = 5; count <= 8; count++) {
            int cell = ControlStripView.fitCellHeight(available, count, margin, min, max);
            assertTrue(cell <= max);
            if (cell > min) assertTrue(count * (cell + margin) <= available);
        }
    }

    @Test public void roomyColumnKeepsNominalHeight() {
        assertEquals(131, ControlStripView.fitCellHeight(1000, 3, 11, 85, 131));
    }
}
