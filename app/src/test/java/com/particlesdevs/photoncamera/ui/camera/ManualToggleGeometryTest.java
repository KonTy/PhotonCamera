package com.particlesdevs.photoncamera.ui.camera;

import org.junit.Test;
import static org.junit.Assert.*;

public class ManualToggleGeometryTest {
    private float top(float layoutTop, float ceiling) {
        return layoutTop + ManualToggleGeometry.translationY(layoutTop, 123, 3168, ceiling, 28);
    }

    @Test public void photoVideoPhotoClosedUsesBottomControlsNotViewfinder() {
        assertEquals(2110, top(2289, 2261), 0);
        assertEquals(2430, top(2929, 2581), 0);
        assertEquals(2110, top(2289, 2261), 0);
        assertTrue(top(2929, 2581) + 123 < 2942);
    }

    @Test public void openAndClosedPanelTransitionsRestoreWithoutAccumulation() {
        for (int repeat = 0; repeat < 3; repeat++) {
            assertEquals(1502, top(2289, 1653), 0);
            assertEquals(1822, top(2929, 1973), 0);
            assertEquals(2110, top(2289, 2261), 0);
        }
    }

    @Test public void rightDockedChromeDoesNotMoveCenteredArrowButOverlapDoes() {
        assertEquals(2261, ManualToggleGeometry.aboveOverlappingChrome(
                2261, 659, 123, 1256, 156, 1651), 0);
        assertEquals(2140, ManualToggleGeometry.aboveOverlappingChrome(
                2581, 659, 123, 600, 250, 2140), 0);
        assertEquals(1989, top(2929, 2140), 0);
    }

    @Test public void touchingHorizontalEdgesDoNotOverlap() {
        assertEquals(2261, ManualToggleGeometry.aboveOverlappingChrome(
                2261, 659, 123, 782, 100, 1000), 0);
    }

    @Test public void invalidBoundsRejectInsteadOfClampingIntoChrome() {
        assertThrows(IllegalArgumentException.class,
                () -> ManualToggleGeometry.translationY(100, 123, 3168, 151, 28));
        assertThrows(IllegalArgumentException.class,
                () -> ManualToggleGeometry.translationY(Float.NaN, 123, 3168, 2581, 28));
        assertThrows(IllegalArgumentException.class,
                () -> ManualToggleGeometry.aboveOverlappingChrome(2581, 659, 0, 500, 440, 2300));
    }
}
