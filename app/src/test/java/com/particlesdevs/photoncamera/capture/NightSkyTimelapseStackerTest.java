package com.particlesdevs.photoncamera.capture;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import static org.junit.Assert.*;

public class NightSkyTimelapseStackerTest {
    @Test public void translatedExposuresRecoverReferenceAndRetainExactProof() {
        int width = 24, height = 16;
        int[] reference = texture(width, height, 7);
        List<NightSkyTimelapseStacker.Exposure> exposures = List.of(
                new NightSkyTimelapseStacker.Exposure(1, reference),
                new NightSkyTimelapseStacker.Exposure(2, shifted(reference, width, height, 2, 1)),
                new NightSkyTimelapseStacker.Exposure(3, shifted(reference, width, height, -2, -1)));

        NightSkyTimelapseStacker.Stack stack =
                NightSkyTimelapseStacker.stack(width, height, exposures, 4);

        assertEquals(3, stack.contributors());
        assertEquals(0, stack.shifts().get(0).x());
        assertEquals(2, stack.shifts().get(1).x());
        assertEquals(1, stack.shifts().get(1).y());
        assertEquals(-2, stack.shifts().get(2).x());
        assertEquals(-1, stack.shifts().get(2).y());
        assertEquals(reference.length, stack.meanLuma().length);
    }

    @Test public void flatOrMismatchedInputCannotBecomeANightStack() {
        int width = 12, height = 10;
        int[] flat = new int[width * height];
        Arrays.fill(flat, 0xff808080);
        assertThrows(IllegalStateException.class,
                () -> NightSkyTimelapseStacker.stack(width, height, List.of(
                        new NightSkyTimelapseStacker.Exposure(1, flat),
                        new NightSkyTimelapseStacker.Exposure(2, flat)), 2));
        assertThrows(IllegalArgumentException.class,
                () -> NightSkyTimelapseStacker.stack(width, height, List.of(
                        new NightSkyTimelapseStacker.Exposure(1, texture(width, height, 1)),
                        new NightSkyTimelapseStacker.Exposure(2, new int[3])), 2));
    }

    private static int[] texture(int width, int height, long seed) {
        Random random = new Random(seed);
        int[] pixels = new int[width * height];
        for (int index = 0; index < pixels.length; index++) {
            int gray = random.nextInt(200);
            pixels[index] = 0xff000000 | gray << 16 | gray << 8 | gray;
        }
        return pixels;
    }

    private static int[] shifted(int[] source, int width, int height, int dx, int dy) {
        int[] result = new int[source.length];
        Arrays.fill(result, 0xff808080);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int targetX = x + dx;
                int targetY = y + dy;
                if (targetX >= 0 && targetX < width && targetY >= 0 && targetY < height)
                    result[targetY * width + targetX] = source[y * width + x];
            }
        }
        return result;
    }
}
