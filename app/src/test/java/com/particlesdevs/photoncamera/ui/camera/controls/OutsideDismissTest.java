package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import com.particlesdevs.photoncamera.ui.camera.CameraLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class OutsideDismissTest {
    private static MotionEvent ev(int action, float x, float y) {
        long t = SystemClock.uptimeMillis();
        return MotionEvent.obtain(t, t, action, x, y, 0);
    }

    private static void tap(View v, float x, float y) {
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, x, y));
        v.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, x, y));
    }

    @Test public void tapOutsideClosesWithoutReachingOthers() {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        CameraLayout layout = new CameraLayout(app);
        View shutter = new View(app);
        shutter.setId(com.particlesdevs.photoncamera.R.id.shutter_button);
        shutter.setClickable(true);
        boolean[] recording = {false};
        int[] reached = {0};
        shutter.setOnTouchListener((v, e) -> { reached[0]++; return true; });
        ControlSliderView slider = new ControlSliderView(app);
        layout.addView(shutter, new FrameLayout.LayoutParams(1000, 1000));
        layout.addView(slider, new FrameLayout.LayoutParams(400, 200));
        int[] closed = {0};
        layout.setOutsideDismiss(slider, () -> { closed[0]++; slider.setVisibility(View.GONE); }, () -> recording[0]);
        layout.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY));
        layout.layout(0, 0, 1000, 1000);

        tap(layout, 100, 100);
        assertEquals(0, closed[0]);
        tap(layout, 800, 800);
        assertEquals(1, closed[0]);
        assertEquals(0, reached[0]);
        tap(layout, 800, 800);
        assertEquals(1, closed[0]);
        assertEquals(2, reached[0]);
        recording[0] = true;
        slider.setVisibility(View.VISIBLE);
        tap(layout, 800, 800);
        assertEquals(2, closed[0]);
        assertEquals(4, reached[0]);
    }

    @Test public void autoHitTargetIsAtLeast48dp() {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        float dp = app.getResources().getDisplayMetrics().density;
        for (boolean vertical : new boolean[]{false, true}) {
            ControlSliderView s = new ControlSliderView(app);
            s.setVertical(vertical);
            s.measure(View.MeasureSpec.makeMeasureSpec(vertical ? 200 : 1000, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(vertical ? 900 : 200, View.MeasureSpec.EXACTLY));
            s.layout(0, 0, s.getMeasuredWidth(), s.getMeasuredHeight());
            ArrayList<View> found = new ArrayList<>();
            s.findViewsWithText(found, "Auto", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            assertEquals(1, found.size());
            assertTrue(found.get(0).getWidth() >= 48 * dp && found.get(0).getHeight() >= 48 * dp);
        }
    }
}
