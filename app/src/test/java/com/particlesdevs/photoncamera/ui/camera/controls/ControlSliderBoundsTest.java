package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The adjuster is a child of the R4 host that fills it, so it always occupies the R4 bounds. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class ControlSliderBoundsTest {
    private void check(boolean vertical, int w, int h) {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        FrameLayout host = new FrameLayout(app);
        ControlStripView r4 = new ControlStripView(app, false);
        r4.setVertical(vertical);
        ControlSliderView slider = new ControlSliderView(app);
        slider.setVertical(vertical);
        host.addView(r4, new FrameLayout.LayoutParams(-1, -1));
        host.addView(slider, new FrameLayout.LayoutParams(-1, -1));
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, w, h);
        assertEquals(r4.getLeft(), slider.getLeft());
        assertEquals(r4.getTop(), slider.getTop());
        assertEquals(r4.getRight(), slider.getRight());
        assertEquals(r4.getBottom(), slider.getBottom());
        assertEquals(w, slider.getWidth());
        assertEquals(h, slider.getHeight());
    }

    @Test public void portraitSliderFillsR4Row() { check(false, 1000, 160); }

    @Test public void landscapeSliderFillsR4Column() { check(true, 160, 900); }
}
