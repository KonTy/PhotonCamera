package com.particlesdevs.photoncamera.ui.camera.views;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import java.time.Duration;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = android.app.Application.class)
public class TapIndicatorTest {
    @Test public void feedbackStartsWithoutDetectionAndStopsOnCancelOrTimeout() {
        TrackBoxView view = new TrackBoxView(RuntimeEnvironment.getApplication(), null);
        view.layout(0, 0, 800, 600);
        int[] color = {0};
        Canvas canvas = new Canvas() {
            @Override public void drawLine(float x, float y, float x2, float y2, Paint p) {
                color[0] = p.getColor();
            }
        };
        view.beginTap(100, 200);
        view.onDraw(canvas);
        assertEquals(0xFFFFD54F, color[0]);
        ShadowSystemClock.advanceBy(Duration.ofMillis(310));
        view.onDraw(canvas);
        assertEquals(0xFFFF5252, color[0]);
        view.update(TrackBoxView.NONE, null);
        assertEquals(View.GONE, view.getVisibility());
        view.beginTap(200, 300);
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        view.onDraw(canvas);
        assertEquals(View.GONE, view.getVisibility());
    }
}
