package com.particlesdevs.photoncamera.ui.camera.views;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;

import androidx.test.core.app.ApplicationProvider;

import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "mdpi")
public class PreviewFillAndPickerTest {
    @Test
    public void landscapeBoxFillsHeightWithFourByThree() {
        int[] fit = ViewfinderFrameView.fit(2000, 1080, 3, 4);
        assertEquals(1080, fit[1]);
        assertEquals(1440, fit[0]);
    }

    @Test
    public void portraitBoxFillsWidthWithThreeByFour() {
        int[] fit = ViewfinderFrameView.fit(1080, 2000, 3, 4);
        assertEquals(1080, fit[0]);
        assertEquals(1440, fit[1]);
    }

    @Test
    public void selectedModeIsCenteredIncludingFirstItem() throws Exception {
        try (org.mockito.MockedStatic<com.particlesdevs.photoncamera.app.PhotonCamera> app =
                     org.mockito.Mockito.mockStatic(com.particlesdevs.photoncamera.app.PhotonCamera.class)) {
            checkCentered();
        }
    }

    private void checkCentered() throws Exception {
        HorizontalPicker picker = new HorizontalPicker(ApplicationProvider.getApplicationContext());
        picker.setValues(new CharSequence[]{"Photo", "Video", "Night", "Panorama"});
        picker.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        picker.layout(0, 0, 1080, 120);
        for (int index = 0; index < 4; index++) {
            picker.setSelectedItem(index);
            java.lang.reflect.Field w = HorizontalPicker.class.getDeclaredField("itemWidth");
            w.setAccessible(true);
            java.lang.reflect.Field d = HorizontalPicker.class.getDeclaredField("dividerSize");
            d.setAccessible(true);
            float item = w.getFloat(picker);
            float period = item + d.getFloat(picker);
            float center = period * picker.getSideItems() + index * period + item / 2f
                    - picker.getScrollX();
            assertEquals(540f, center, 2f);
        }
    }
}
