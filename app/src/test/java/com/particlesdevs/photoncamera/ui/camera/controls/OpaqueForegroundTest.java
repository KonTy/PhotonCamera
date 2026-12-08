package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Hard UI rule: foreground is always fully opaque; only scrims/backgrounds may be translucent. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class OpaqueForegroundTest {
    private static float effectiveAlpha(View v) {
        float a = 1f;
        for (View c = v; c != null; c = c.getParent() instanceof View ? (View) c.getParent() : null) a *= c.getAlpha();
        return a;
    }

    private static void walk(View v, List<String> bad) {
        if (v.getVisibility() == View.VISIBLE && effectiveAlpha(v) != 1f) bad.add(v.getClass().getSimpleName() + " alpha");
        if (v instanceof TextView && v.getVisibility() == View.VISIBLE
                && ((TextView) v).getText().length() > 0 && (((TextView) v).getCurrentTextColor() >>> 24) != 0xFF)
            bad.add("text " + ((TextView) v).getText());
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
            walk(((ViewGroup) v).getChildAt(i), bad);
    }

    private void check(int orientation) {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        Configuration cfg = app.getResources().getConfiguration();
        cfg.orientation = orientation;
        app.getResources().updateConfiguration(cfg, app.getResources().getDisplayMetrics());
        List<String> bad = new ArrayList<>();
        for (View v : new View[]{new ControlSliderView(app), new TickDialView(app), new ControlStripView(app, true)}) {
            v.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST));
            walk(v, bad);
        }
        assertEquals(bad.toString(), 0, bad.size());
    }

    @Test public void portraitForegroundIsOpaque() { check(Configuration.ORIENTATION_PORTRAIT); }

    @Test public void landscapeForegroundIsOpaque() { check(Configuration.ORIENTATION_LANDSCAPE); }

    @Test public void cameraSourcesHaveNoForegroundAlpha() throws IOException {
        Pattern fractional = Pattern.compile("setAlpha\\((?:0?\\.\\d+f?|locked \\? 0\\.\\d+f)");
        Pattern translucentColor = Pattern.compile("0x(?!FF)[0-9A-F]{2}FFFFFF");
        Path root = Paths.get("src/main/java/com/particlesdevs/photoncamera/ui/camera/controls");
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                String s = new String(Files.readAllBytes(p));
                assertTrue(p + " has translucent foreground", !fractional.matcher(s).find());
                assertTrue(p + " has translucent white", !translucentColor.matcher(s).find());
            }
        }
    }
}
