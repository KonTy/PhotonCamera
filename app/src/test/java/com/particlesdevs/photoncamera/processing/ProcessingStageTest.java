package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.processing.ml.AiDenoiseTiler;
import org.junit.Test;

public class ProcessingStageTest {
    @Test public void denoiseProgressIsMonotonicAndBounded() {
        int last = ProcessingStage.cleaning().percent;
        for (int d = 0; d <= 30; d++) {
            ProcessingStage s = ProcessingStage.denoising(d, 30);
            assertTrue(s.percent >= last);
            last = s.percent;
        }
        assertEquals("Denoising 30/30", ProcessingStage.denoising(30, 30).label);
        assertTrue(last <= ProcessingStage.saving().percent);
        assertEquals("Denoising 30/30", ProcessingStage.denoising(99, 30).label);
    }

    @Test public void tilerReportsEveryTileAndClampsYield() {
        int w = 40, h = 40, tile = 16;
        int[] px = new int[w * h];
        int[] done = {0, 0};
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, w, h, tile, 4, 1f,
                (in, out, t) -> { out.put(in); out.rewind(); in.rewind(); return true; },
                0, (d, total) -> { done[0] = d; done[1] = total; }, 1);
        assertTrue(r.ok);
        assertEquals(r.tiles, done[0]);
        assertEquals(r.totalTiles, done[1]);
        assertEquals(50, AiDenoiseTiler.clampYieldMs(500));
        assertEquals(0, AiDenoiseTiler.clampYieldMs(-3));
    }

    @Test public void yieldOverrideParsesAndClamps() {
        assertEquals(10, AiDenoiseTiler.parseYieldMs(" 10\n"));
        assertEquals(50, AiDenoiseTiler.parseYieldMs("999"));
        assertEquals(0, AiDenoiseTiler.parseYieldMs("-4"));
        assertEquals(0, AiDenoiseTiler.parseYieldMs("abc"));
        assertEquals(0, AiDenoiseTiler.parseYieldMs(null));
    }
}
