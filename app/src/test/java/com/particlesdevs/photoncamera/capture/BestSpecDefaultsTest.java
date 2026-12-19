package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class BestSpecDefaultsTest {
    @Test
    public void photoPicksLargestFourThreeIncludingMaxResolution() {
        var options = PhotoResolutionOptions.build(
                new int[][]{{4000, 3000}, {2000, 1500}}, new int[][]{{8000, 6000}}, 4000, 3000);
        assertEquals("max:8000x6000", BestSpecDefaults.bestPhoto(options));
    }

    @Test
    public void photoPicksNativeWhenItIsTheLargest() {
        var options = PhotoResolutionOptions.build(
                new int[][]{{4000, 3000}, {2000, 1500}}, null, 4000, 3000);
        assertEquals(PhotoResolutionOptions.NATIVE, BestSpecDefaults.bestPhoto(options));
    }

    @Test
    public void photoNeverDefaultsToSixteenNine() {
        var options = PhotoResolutionOptions.build(new int[][]{{4000, 3000}}, null, 0, 0);
        String best = BestSpecDefaults.bestPhoto(options);
        assertFalse(best.endsWith(PhotoResolutionOptions.WIDE_SUFFIX));
    }

    private static final Combo NOW = new Combo("1920x1080", 30, "sdr8", "hevc", 50);

    @Test
    public void videoPicksLargestResolutionThenHighestFps() {
        Combo best = BestSpecDefaults.bestVideo(List.of("7680x4320", "3840x2160", "1920x1080"),
                List.of(24, 30, 60, 120), NOW, c -> true);
        assertEquals("7680x4320", best.resolution);
        assertEquals(60, best.fps);
        assertEquals("hevc", best.codec);
        assertEquals(50, best.mbps);
    }

    @Test
    public void videoFallsBackToWhatTheLensSupports() {
        Combo best = BestSpecDefaults.bestVideo(List.of("7680x4320", "3840x2160", "1920x1080"),
                List.of(24, 30, 60), NOW, c -> c.resolution.equals("3840x2160") && c.fps <= 30);
        assertEquals("3840x2160", best.resolution);
        assertEquals(30, best.fps);
    }

    @Test
    public void videoReturnsNullWhenNothingIsSupported() {
        assertNull(BestSpecDefaults.bestVideo(List.of("3840x2160"), List.of(30), NOW, c -> false));
    }

    @Test
    public void settledIsTrackedPerModeAndLens() {
        Set<String> ledger = new HashSet<>();
        ledger.add(BestSpecDefaults.key("VIDEO", "2"));
        assertTrue(BestSpecDefaults.settled(ledger, "VIDEO", "2"));
        assertFalse(BestSpecDefaults.settled(ledger, "VIDEO", "0"));
        assertFalse(BestSpecDefaults.settled(ledger, "PHOTO", "2"));
        ledger.add(BestSpecDefaults.key("PHOTO", BestSpecDefaults.ANY_LENS));
        assertTrue(BestSpecDefaults.settled(ledger, "PHOTO", "7"));
    }

    @Test
    public void existingNonDefaultSettingsCountAsChosen() {
        assertTrue(BestSpecDefaults.storedByUser("3840x2160", "1920x1080"));
        assertFalse(BestSpecDefaults.storedByUser("1920x1080", "1920x1080"));
        assertFalse(BestSpecDefaults.storedByUser(null, "1920x1080"));
    }
}
