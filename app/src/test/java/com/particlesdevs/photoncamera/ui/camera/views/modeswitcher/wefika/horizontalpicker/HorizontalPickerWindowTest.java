package com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HorizontalPickerWindowTest {
    private static int visible(int selected, int count, int side) {
        int shown = 0;
        float shift = HorizontalPicker.endWindowShift(selected, count, side);
        for (int i = 0; i < count; i++) {
            float s = i - selected + side + shift;
            if (s > -0.01f && s < side * 2 + 1 - 0.99f) shown++;
        }
        return shown;
    }

    @Test
    public void everyPositionShowsFiveModes() {
        for (int count : new int[]{6, 7, 9}) {
            for (int sel = 0; sel < count; sel++) {
                assertEquals("count=" + count + " sel=" + sel, 5, visible(sel, count, 2));
            }
        }
    }

    @Test
    public void shortListsAreUnshifted() {
        assertEquals(0f, HorizontalPicker.endWindowShift(0, 5, 2), 0f);
        assertEquals(0f, HorizontalPicker.endWindowShift(1, 3, 2), 0f);
    }

    @Test
    public void middleIsCentredAndEndsPinned() {
        assertEquals(0f, HorizontalPicker.endWindowShift(3, 7, 2), 0f);
        assertEquals(-2f, HorizontalPicker.endWindowShift(0, 7, 2), 0f);
        assertEquals(2f, HorizontalPicker.endWindowShift(6, 7, 2), 0f);
    }
}
