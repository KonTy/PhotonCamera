package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public class RecordingIndicatorPlannerTest {
    @Test
    public void blinksOnLongerThanOff() {
        assertTrue(RecordingIndicatorPlanner.blinkOn(0));
        assertTrue(RecordingIndicatorPlanner.blinkOn(999));
        assertTrue(RecordingIndicatorPlanner.blinkOn(1499));
        assertFalse(RecordingIndicatorPlanner.blinkOn(1500));
        assertFalse(RecordingIndicatorPlanner.blinkOn(1999));
        assertTrue(RecordingIndicatorPlanner.blinkOn(2000));
    }

    @Test
    public void movesEveryIntervalAndNeverRepeatsAPosition() {
        assertEquals(0, RecordingIndicatorPlanner.step(RecordingIndicatorPlanner.MOVE_INTERVAL_MS - 1));
        assertEquals(1, RecordingIndicatorPlanner.step(RecordingIndicatorPlanner.MOVE_INTERVAL_MS));
        Set<String> seen = new HashSet<>();
        float minX = 1f, maxX = 0f, minY = 1f, maxY = 0f;
        for (int i = 0; i < 300; i++) {
            float[] p = RecordingIndicatorPlanner.position(i);
            float dx = Math.min(p[0], 1f - p[0]), dy = Math.min(p[1], 1f - p[1]);
            assertTrue("not in a corner at " + i, dx >= 0.04f && dx <= 0.12f && dy >= 0.04f && dy <= 0.12f);
            assertTrue("repeat at " + i, seen.add(p[0] + "," + p[1]));
            minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
        }
        assertTrue(maxX - minX > 0.7f && maxY - minY > 0.7f);
        assertEquals(25_000L, RecordingIndicatorPlanner.MOVE_INTERVAL_MS);
    }

    @Test
    public void consecutivePositionsAreFarApart() {
        for (int i = 0; i < 50; i++) {
            float[] a = RecordingIndicatorPlanner.position(i), b = RecordingIndicatorPlanner.position(i + 1);
            assertTrue(RecordingIndicatorPlanner.corner(i) != RecordingIndicatorPlanner.corner(i + 1));
        }
    }

    @Test
    public void stoppedRecorderBlinksFastWhileRunningBlinksSlow() {
        assertEquals(RecordingIndicatorPlanner.Indicator.WARNING, RecordingIndicatorPlanner.indicator(false, 0));
        assertEquals(RecordingIndicatorPlanner.Indicator.HIDDEN, RecordingIndicatorPlanner.indicator(false, 200));
        assertEquals(RecordingIndicatorPlanner.Indicator.DOT, RecordingIndicatorPlanner.indicator(true, 0));
        assertEquals(RecordingIndicatorPlanner.Indicator.HIDDEN, RecordingIndicatorPlanner.indicator(true, 1600));
    }

    @org.junit.Test public void overlayDrawsOnlyPureRedDotInEveryState() {
        for (boolean rec : new boolean[]{true, false}) {
            for (long t = 0; t < 20_000; t += 100) {
                RecordingIndicatorPlanner.Frame f = RecordingIndicatorPlanner.frame(rec, t);
                if (f.visible) org.junit.Assert.assertEquals(0xFFFF0000, f.color);
            }
        }
        org.junit.Assert.assertTrue(RecordingIndicatorPlanner.frame(false, 0).visible);
        org.junit.Assert.assertFalse(RecordingIndicatorPlanner.frame(false, 200).visible);
        org.junit.Assert.assertTrue(RecordingIndicatorPlanner.shouldAutoExit(6000));
        org.junit.Assert.assertFalse(RecordingIndicatorPlanner.shouldAutoExit(1000));
    }

    @org.junit.Test public void dotIsSmallAndWarningLarger() {
        org.junit.Assert.assertEquals(1f, RecordingIndicatorPlanner.frame(true, 0).radiusScale, 0f);
        org.junit.Assert.assertTrue(RecordingIndicatorPlanner.frame(false, 0).radiusScale > 1f);
    }

    @org.junit.Test public void indicatorIsOnByDefault() throws Exception {
        String xml = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/res/xml/preferences.xml")), java.nio.charset.StandardCharsets.UTF_8);
        int at = xml.indexOf("@string/pref_video_screen_off_indicator_key");
        org.junit.Assert.assertTrue(at > 0);
        org.junit.Assert.assertTrue(xml.substring(at, xml.indexOf("/>", at)).contains("defaultValue=\"true\""));
        String keys = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(
                "src/main/java/com/particlesdevs/photoncamera/settings/PreferenceKeys.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        org.junit.Assert.assertTrue(keys.contains("Key.KEY_VIDEO_SCREEN_OFF_INDICATOR, true)"));
    }
}
