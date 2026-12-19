package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Random;

import org.junit.Test;

public class NightOutputCleanupTest {
    static final int W = 640, H = 480;

    static int[] synthetic(long seed, int impulses) {
        Random r = new Random(seed);
        int[] px = new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float base = x < 320 ? 30 : 90; // vertical edge
                if (y > 400 && (x / 4) % 2 == 0) base += 40; // texture strip
                float n = (float) r.nextGaussian() * 8f;
                int R = cl(base + 22 + n), G = cl(base + (float) r.nextGaussian() * 8f), B = cl(base + 13 + n);
                px[y * W + x] = 0xFF000000 | (R << 16) | (G << 8) | B;
            }
        }
        for (int i = 0; i < impulses; i++) {
            int x = 4 + r.nextInt(W - 8), y = 4 + r.nextInt(H - 8);
            if (y > 400) continue;
            px[y * W + x] = 0xFFFFFFFF;
        }
        return px;
    }

    static int cl(float v) { return Math.max(0, Math.min(255, Math.round(v))); }

    static int impulses(int[] px) { return impulses(px, 25); }

    static int impulses(int[] px, int thr) {
        int c = 0;
        for (int y = 2; y < 396; y++) for (int x = 2; x < W - 2; x++) {
            if (Math.abs(x - 320) < 4) continue;
            int[] n = new int[24]; int k = 0;
            for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++)
                if ((dx | dy) != 0) n[k++] = NightOutputCleanup.luma(px[(y + dy) * W + x + dx]);
            java.util.Arrays.sort(n);
            if (NightOutputCleanup.luma(px[y * W + x]) - n[12] > thr) c++;
        }
        return c;
    }

    static double flatStd(int[] px) {
        double s = 0, s2 = 0; int n = 0;
        for (int y = 50; y < 350; y++) for (int x = 20; x < 300; x++) {
            int v = NightOutputCleanup.luma(px[y * W + x]);
            s += v; s2 += (double) v * v; n++;
        }
        double m = s / n;
        return Math.sqrt(s2 / n - m * m);
    }

    @Test
    public void cleansImpulsesPedestalAndGrainButKeepsEdges() {
        int[] px = synthetic(1, 300);
        int[] ref = px.clone();
        int before = impulses(px);
        double stdBefore = flatStd(px);
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, W, H);
        int after = impulses(px, (int) (50 * Math.max(1, s.meanAfter / s.meanBefore)));
        assertTrue("impulses " + before + " -> " + after, after * 10 <= before);
        assertTrue("noise " + stdBefore + " -> " + flatStd(px) + " mean " + s.meanBefore + "->" + s.meanAfter, flatStd(px) * 1.5 <= stdBefore * Math.max(1.0, s.meanAfter / s.meanBefore));
        assertTrue(s.blackApplied);
        assertTrue(s.blackOffsets[0] > s.blackOffsets[1] && s.blackOffsets[2] > s.blackOffsets[1]);
        // edge step preserved (30 vs 90 luma): left/right means keep >45 levels apart
        double l = 0, rr = 0; int n = 0;
        for (int y = 100; y < 300; y++) { for (int x = 280; x < 300; x++) { l += NightOutputCleanup.luma(px[y * W + x]); }
            for (int x = 340; x < 360; x++) { rr += NightOutputCleanup.luma(px[y * W + x]); } n += 20; }
        assertTrue(rr / n - l / n > 45);
        // texture strip keeps contrast
        double hi = 0, lo = 0; int m = 0;
        for (int y = 420; y < 470; y++) for (int x = 20; x < 300; x += 8) {
            hi += NightOutputCleanup.luma(px[y * W + x]); lo += NightOutputCleanup.luma(px[y * W + x + 4]); m++;
        }
        assertTrue("texture " + (hi - lo) / m, Math.abs(hi - lo) / m > 20);
    }

    @Test
    public void darkMagentaSceneIsLiftedAndNeutralised() {
        Random r = new Random(7);
        int[] px = new int[W * H];
        for (int i = 0; i < px.length; i++) {
            int v = 20 + r.nextInt(30);
            px[i] = 0xFF000000 | (Math.min(255, v + 8) << 16) | (Math.max(0, v - 8) << 8) | Math.min(255, v + 12);
        }
        for (int y = 100; y < 140; y++) for (int x = 100; x < 140; x++) px[y * W + x] = 0xFFFFFFFF;
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, W, H);
        double[] m = new double[3];
        int n = 0;
        for (int i = 0; i < px.length; i += 5) {
            if (NightOutputCleanup.luma(px[i]) > 200) continue;
            m[0] += (px[i] >> 16) & 255; m[1] += (px[i] >> 8) & 255; m[2] += px[i] & 255; n++;
        }
        double l = (0.299 * m[0] + 0.587 * m[1] + 0.114 * m[2]) / n;
        assertTrue("meanAfter " + s.meanAfter, s.meanAfter > 35 && s.meanAfter < 130);
        for (int c = 0; c < 3; c++) assertTrue("ch" + c + " " + m[c] / n + " vs " + l, Math.abs(m[c] / n - l) < 6);
        assertTrue((px[120 * W + 120] & 255) >= 240);
    }

    @Test
    public void neutralGainFadesInAboveBlacksAndHighlightsStretch() {
        int W2 = 200, H2 = 200;
        int[] px = new int[W2 * H2];
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < px.length; i++) {
            int v = 3 + r.nextInt(40);
            px[i] = 0xFF000000 | (v << 16) | ((v + 6) << 8) | v;
        }
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, W2, H2);
        assertTrue("stretch " + s.stretch, s.stretch >= 1);
        assertTrue(NightOutputCleanup.smooth(0) == 0 && NightOutputCleanup.smooth(2) == 1);
    }

    @Test
    public void liftPinsBlacksButBrightensMidtones() {
        assertTrue(NightOutputCleanup.liftValue(2 / 255.0, 0.4) <= 3);
        assertTrue(NightOutputCleanup.liftValue(4 / 255.0, 0.4) <= 5);
        assertTrue(NightOutputCleanup.liftValue(60 / 255.0, 0.4) > 120);
        assertEquals(255, NightOutputCleanup.liftValue(1.0, 0.4));
    }

    @Test
    public void brightSceneKeepsBlackPoint() {
        int[] px = new int[W * H];
        java.util.Arrays.fill(px, 0xFF909090);
        assertTrue(!NightOutputCleanup.apply(px, W, H).blackApplied);
    }

    @Test
    public void hotPixelScrubReplacesFixedHotPixelsOnly() {
        int w = 128, h = 96;
        ArrayList<ByteBuffer> frames = new ArrayList<>();
        Random r = new Random(3);
        for (int f = 0; f < 6; f++) {
            ByteBuffer b = ByteBuffer.allocateDirect(w * h * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < w * h; i++) b.putShort(i * 2, (short) (64 + r.nextInt(20)));
            b.putShort((10 * w + 20) * 2, (short) 900);
            b.putShort((40 * w + 70) * 2, (short) 800);
            if (f == 2) b.putShort((50 * w + 50) * 2, (short) 1000); // transient: not mapped
            frames.add(b);
        }
        assertEquals(2, RawHotPixelScrub.scrub(frames, w, h, 64, 1023));
        for (ByteBuffer b : frames) {
            assertTrue((b.getShort((10 * w + 20) * 2) & 0xFFFF) < 100);
            assertTrue((b.getShort((40 * w + 70) * 2) & 0xFFFF) < 100);
        }
        assertEquals(1000, frames.get(2).getShort((50 * w + 50) * 2) & 0xFFFF);
    }

    @Test
    public void hotPixelScrubWorksOnBitPackedFrames() {
        int w = 128, h = 96, bits = 10;
        ArrayList<ByteBuffer> frames = new ArrayList<>();
        Random r = new Random(5);
        for (int f = 0; f < 6; f++) {
            ByteBuffer b = ByteBuffer.allocateDirect((w * h * bits + 7) / 8 + 4);
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(b, bits);
            for (int i = 0; i < w * h; i++) px.put(i, 64 + r.nextInt(20));
            px.put(10 * w + 21, 900);
            px.put(40 * w + 71, 800);
            if (f == 2) px.put(50 * w + 51, 1000);
            frames.add(b);
        }
        assertEquals(2, RawHotPixelScrub.scrub(frames, bits, w, h, 64, 1023));
        for (ByteBuffer b : frames) {
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(b, bits);
            assertTrue(px.get(10 * w + 21) < 100);
            assertTrue(px.get(40 * w + 71) < 100);
            assertTrue(px.get(10 * w + 22) < 100 && px.get(10 * w + 20) < 100);
        }
        assertEquals(1000, RawHotPixelScrub.packed(frames.get(2), bits).get(50 * w + 51));
    }

    @Test
    public void hotPixelScrubFindsPlantedPixelsInHighIsoPackedNoise() {
        int w = 256, h = 192, bits = 10;
        ArrayList<ByteBuffer> frames = new ArrayList<>();
        Random r = new Random(9);
        int[] planted = new int[40];
        for (int k = 0; k < planted.length; k++) planted[k] = (10 + k * 4) * w + 10 + (k * 37) % 230;
        for (int f = 0; f < 6; f++) {
            ByteBuffer b = ByteBuffer.allocateDirect((w * h * bits + 7) / 8 + 4);
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(b, bits);
            for (int i = 0; i < w * h; i++) px.put(i, Math.max(0, Math.min(1023, (int) (80 + r.nextGaussian() * 25))));
            for (int i : planted) px.put(i, 700);
            frames.add(b);
        }
        int n = RawHotPixelScrub.scrub(frames, bits, w, h, 64, 1023);
        assertTrue("replaced " + n, n >= 38 && n <= 60);
        RawHotPixelScrub.Px px = RawHotPixelScrub.packed(frames.get(0), bits);
        for (int i : planted) assertTrue(px.get(i) < 250);
    }

    @Test
    public void guardTripKeepsStrongestCandidatesInsteadOfDroppingAll() {
        int w = 128, h = 96, bits = 10;
        ArrayList<ByteBuffer> frames = new ArrayList<>();
        for (int f = 0; f < 6; f++) {
            ByteBuffer b = ByteBuffer.allocateDirect((w * h * bits + 7) / 8 + 4);
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(b, bits);
            for (int i = 0; i < w * h; i++) px.put(i, 80);
            for (int y = 4; y < 90; y += 4) for (int x = 4; x < 120; x += 4) px.put(y * w + x, 400);
            px.put(50 * w + 50, 1000);
            frames.add(b);
        }
        int n = RawHotPixelScrub.scrub(frames, bits, w, h, 64, 1023);
        assertTrue(RawHotPixelScrub.lastGuardTripped);
        assertTrue(n > 0 && n <= (int) (w * h * 0.005f));
    }

    @Test
    public void columnBandingIsRemovedWithoutTouchingBrightDetail() {
        int w = 200, h = 160;
        int[] px = new int[w * h];
        Random r = new Random(4);
        double[] band = new double[w];
        for (int x = 0; x < w; x++) band[x] = r.nextGaussian() * 3;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int v = (int) Math.max(0, Math.min(255, 40 + band[x] + r.nextGaussian() * 2));
            px[y * w + x] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        for (int y = 60; y < 100; y++) for (int x = 90; x < 110; x++) px[y * w + x] = 0xFFE0E0E0;
        double before = colStd(px, w, 0, 50);
        double rms = NightOutputCleanup.removeColumnBanding(px, w, h);
        double after = colStd(px, w, 0, 50);
        assertTrue("rms " + rms, rms > 1.5);
        assertTrue(before + " -> " + after, after < before * 0.5);
        assertEquals(0xFFE0E0E0, px[80 * w + 100]);
    }

    @Test
    public void floatPathResolvesSubLsbColumnBanding() {
        int w = 300, h = 400;
        int[] px = new int[w * h];
        Random r = new Random(9);
        double[] band = new double[w];
        for (int x = 0; x < w; x++) band[x] = r.nextGaussian() * 0.04;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            double level = y < 300 ? 25 + (y % 40) : 140 + (x * 7) % 90;
            int v = (int) Math.max(0, Math.min(255, Math.round(level * (1 + band[x]) + r.nextGaussian() * 3)));
            px[y * w + x] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        NightFloatTone tone = new NightFloatTone();
        NightOutputCleanup.removeColumnBanding(px, w, h, tone);
        double mean = 0;
        for (int x = 0; x < w; x++) mean += band[x] / w;
        double bandVar = 0, resVar = 0;
        for (int x = 8; x < w - 8; x++) {
            double expect = band[x] - mean;
            bandVar += expect * expect;
            double d = expect - tone.bandGain[1][x];
            resVar += d * d;
        }
        assertTrue("residual " + Math.sqrt(resVar) + " vs " + Math.sqrt(bandVar), resVar < bandVar * 0.3);
    }

    /** Golden CRC measured on the night-baseline-27484 tag: the tone==null (Baseline / 8-bit) path must not change. */
    private static final long GOLDEN = 932059122L;

    @Test
    public void baselinePathIsByteIdentical() {
        int w = 320, h = 400;
        int[] px = new int[w * h];
        Random r = new Random(77);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int base = y < 250 ? 20 + (x % 13) + (y % 7) : 120 + (x * 5 + y) % 100;
            int rr = Math.max(0, Math.min(255, base + (int) Math.round(r.nextGaussian() * 4)));
            int gg = Math.max(0, Math.min(255, base + (int) Math.round(r.nextGaussian() * 4)));
            int bb = Math.max(0, Math.min(255, base + (int) Math.round(r.nextGaussian() * 4)));
            px[y * w + x] = 0xFF000000 | rr << 16 | gg << 8 | bb;
        }
        NightOutputCleanup.apply(px, w, h);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        for (int v : px) { crc.update(v); crc.update(v >> 8); crc.update(v >> 16); }
        assertEquals(GOLDEN, crc.getValue());
    }

    private static double colStd(int[] px, int w, int y0, int y1) {
        double[] m = new double[w];
        double mean = 0;
        for (int x = 0; x < w; x++) {
            for (int y = y0; y < y1; y++) m[x] += (px[y * w + x] >> 8) & 0xFF;
            m[x] /= (y1 - y0);
            mean += m[x] / w;
        }
        double s = 0;
        for (double v : m) s += (v - mean) * (v - mean);
        return Math.sqrt(s / w);
    }

    /** Optional: NIGHT_SAMPLE=in.raw NIGHT_OUT=out.raw (see tools/night-quality/rawio.py). */
    @Test
    public void realSample() throws Exception {
        String in = System.getenv("NIGHT_SAMPLE");
        org.junit.Assume.assumeTrue(in != null);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(java.nio.file.Files.readAllBytes(new File(in).toPath()));
        int w = b.getInt(), h = b.getInt();
        int[] px = new int[w * h];
        b.asIntBuffer().get(px);
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, w, h);
        System.out.println("CLEANUP " + s);
        java.nio.ByteBuffer o = java.nio.ByteBuffer.allocate(8 + px.length * 4);
        o.putInt(w).putInt(h);
        o.asIntBuffer().put(px);
        java.nio.file.Files.write(new File(System.getenv("NIGHT_OUT")).toPath(), o.array());
    }

    @Test
    public void noiseLimitedFloatLiftSkips8BitLift() {
        NightHandheldPolicy.lastFloatLiftGamma = NightHandheldPolicy.MIN_FLOAT_GAMMA;
        try {
            int[] px = new int[400 * 300];
            java.util.Arrays.fill(px, 0xFF000000 | (30 << 16) | (30 << 8) | 30);
            NightOutputCleanup.Stats st = new NightOutputCleanup.Stats();
            NightOutputCleanup.neutralizeAndLift(px, 400, 300, st);
            assertEquals(1.0, st.liftGamma, 1e-9);
            assertEquals(30, px[0] & 255);
        } finally {
            NightHandheldPolicy.lastFloatLiftGamma = 1f;
        }
    }

    @Test
    public void neutralGainsAreCappedToEightPercent() {
        int[] px = new int[400 * 300];
        java.util.Arrays.fill(px, 0xFF000000 | (80 << 16) | (40 << 8) | 80);
        NightOutputCleanup.Stats st = new NightOutputCleanup.Stats();
        NightOutputCleanup.neutralizeAndLift(px, 400, 300, st);
        for (double g : st.balance) assertTrue("gain " + g, g <= 1.16 && g >= 0.86);
    }

    @Test
    public void magentaCastIsNeutralAfterLift() {
        Random r = new Random(9);
        int w = 400, h = 300;
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            float base = 10 + r.nextFloat() * 40;
            px[i] = 0xFF000000 | (cl(base * 1.06f + 3) << 16) | (cl(base * 0.95f) << 8) | cl(base * 1.06f + 3);
        }
        NightOutputCleanup.Stats st = new NightOutputCleanup.Stats();
        NightOutputCleanup.neutralizeAndLift(px, w, h, st);
        double[] m = new double[3];
        for (int p : px) {
            m[0] += (p >> 16) & 255;
            m[1] += (p >> 8) & 255;
            m[2] += p & 255;
        }
        for (int c = 0; c < 3; c++) m[c] /= px.length;
        assertEquals(m[1], m[0], m[1] * 0.12);
        assertEquals(m[1], m[2], m[1] * 0.12);
    }

    @Test
    public void columnBandingSkippedInWellLitFrames() {
        int w = 400, h = 300;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v = (x / 40) % 2 == 0 ? 70 : 85;
                if (y > h / 2) v = 200;
                px[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        }
        int[] before = px.clone();
        assertEquals(0.0, NightOutputCleanup.removeColumnBanding(px, w, h), 0.0);
        org.junit.Assert.assertArrayEquals(before, px);
    }

    @Test
    public void darkFrameWithNoiseLimitedFloatLiftIsRescuedIn8Bit() {
        NightHandheldPolicy.lastFloatLiftGamma = NightHandheldPolicy.MIN_FLOAT_GAMMA;
        try {
            int[] px = new int[400 * 300];
            java.util.Arrays.fill(px, 0xFF000000 | (14 << 16) | (14 << 8) | 14);
            NightOutputCleanup.Stats st = new NightOutputCleanup.Stats();
            NightOutputCleanup.neutralizeAndLift(px, 400, 300, st);
            assertTrue(st.liftGamma < 1.0);
            assertTrue(st.meanAfter > 20);
        } finally {
            NightHandheldPolicy.lastFloatLiftGamma = 1f;
        }
    }

    @Test
    public void shadowLiftRaisesDarkForegroundAndKeepsSky() {
        int w = 640, h = 480;
        int[] px = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int v = y < h / 3 ? 200 : 12;
                px[y * w + x] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        double g = NightShadowLift.apply(px, w, h);
        assertTrue(g > 1.5);
        assertEquals(200, px[10 * w + 320] & 255);
        assertTrue((px[(h - 10) * w + 320] & 255) > 12);
    }

    @Test
    public void shadowLiftSkipsUniformDarkAndBrightScenes() {
        int[] dark = new int[320 * 240];
        java.util.Arrays.fill(dark, 0xFF0A0A0A);
        assertEquals(1.0, NightShadowLift.apply(dark, 320, 240), 1e-9);
        int[] bright = new int[320 * 240];
        java.util.Arrays.fill(bright, 0xFF808080);
        assertEquals(1.0, NightShadowLift.apply(bright, 320, 240), 1e-9);
    }

    @Test
    public void impulseRemovalLeavesModerateTextureAlone() {
        int w = 64, h = 64;
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xFF000000 | (80 << 16) | (80 << 8) | 80);
        px[32 * w + 32] = 0xFF000000 | (100 << 16) | (100 << 8) | 100;
        int n = NightOutputCleanup.removeImpulses(px, NightOutputCleanup.lumaPlane(px, w, h), w, h, 2.0);
        assertEquals(0, n);
        px[10 * w + 10] = 0xFFFFFFFF;
        n = NightOutputCleanup.removeImpulses(px, NightOutputCleanup.lumaPlane(px, w, h), w, h, 2.0);
        assertEquals(1, n);
    }

    @Test
    public void eightBitGammaNeverGoesBelowHalf() {
        NightHandheldPolicy.lastFloatLiftGamma = NightHandheldPolicy.MIN_FLOAT_GAMMA;
        try {
            int[] px = new int[400 * 300];
            java.util.Arrays.fill(px, 0xFF000000 | (10 << 16) | (10 << 8) | 10);
            NightOutputCleanup.Stats st = new NightOutputCleanup.Stats();
            NightOutputCleanup.neutralizeAndLift(px, 400, 300, st);
            assertTrue(st.liftGamma >= 0.5 - 1e-9);
        } finally {
            NightHandheldPolicy.lastFloatLiftGamma = 1f;
        }
    }

    @Test
    public void darkFramesRemoveIsolatedDotsStrictly() {
        int w = 64, h = 64;
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xFF050505);
        px[20 * w + 20] = 0xFF000000 | (40 << 16) | (28 << 8) | 12;
        int n = NightOutputCleanup.removeImpulses(px, NightOutputCleanup.lumaPlane(px, w, h), w, h, 1.0, true);
        assertEquals(1, n);
        assertTrue((px[20 * w + 20] & 255) < 12);
    }

    @Test
    public void shadowGainShrinksWithNoise() {
        assertEquals(NightShadowLift.MAX_GAIN, NightOutputCleanup.shadowGainLimit(1.0), 1e-9);
        assertEquals(1.0, NightOutputCleanup.shadowGainLimit(12.0), 1e-9);
    }

    private static double[] chromaMean(int[] px, int w, int x0, int y0, int bw, int bh) {
        double b = 0, r = 0;
        for (int y = y0; y < y0 + bh; y++) for (int x = x0; x < x0 + bw; x++) {
            int p = px[y * w + x];
            double l = NightOutputCleanup.luma(p);
            b += (p & 255) - l;
            r += ((p >> 16) & 255) - l;
        }
        return new double[]{b / (bw * bh), r / (bw * bh)};
    }

    @Test
    public void lowFreqChromaBlotchRemovedButRealColourKept() {
        int w = 480, h = 320;
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xFF000000 | (50 << 16) | (50 << 8) | 50);
        for (int y = 60; y < 108; y++) for (int x = 60; x < 108; x++) px[y * w + x] = 0xFF000000 | (70 << 16) | (40 << 8) | 70;
        for (int y = 200; y < 280; y++) for (int x = 300; x < 440; x++) px[y * w + x] = 0xFF000000 | (140 << 16) | (40 << 8) | 40;
        double before = Math.abs(chromaMean(px, w, 76, 76, 16, 16)[1]);
        assertTrue(NightLowFreqChroma.apply(px, w, h, 16) > 0);
        assertTrue(Math.abs(chromaMean(px, w, 76, 76, 16, 16)[1]) < before * 0.75);
        assertTrue(chromaMean(px, w, 330, 220, 60, 40)[1] > 30);
    }

    @Test
    public void lowFreqChromaSkippedAtLowNoise() {
        int[] px = new int[200 * 200];
        java.util.Arrays.fill(px, 0xFF402030);
        assertEquals(0.0, NightLowFreqChroma.apply(px, 200, 200, 3), 0.0);
        assertEquals(0xFF402030, px[100]);
    }

    @Test
    public void strictImpulseFilterAppliesInDarkRegionOfBrightFrame() {
        int w = 64, h = 64;
        int[] px = new int[w * h], y = new int[w * h];
        for (int i = 0; i < px.length; i++) { px[i] = 0xFF050505; y[i] = 5; }
        for (int i = 0; i < px.length / 2; i++) { px[i] = 0xFFC0C0C0; y[i] = 192; }
        int dot = 50 * w + 32;
        px[dot] = 0xFF202020; y[dot] = 32;
        int n = NightOutputCleanup.removeImpulses(px, y, w, h, 2.0, false);
        assertTrue(n >= 1);
        assertEquals(5, px[dot] & 255);
    }

    @Test
    public void darkSpeckleBlobsRemovedButEdgesKept() {
        int w = 128, h = 128;
        int[] px = new int[w * h], y = new int[w * h];
        java.util.Arrays.fill(px, 0xFF060606);
        java.util.Arrays.fill(y, 6);
        for (int j = 60; j < 63; j++) for (int i = 40; i < 43; i++) { px[j * w + i] = 0xFF282828; y[j * w + i] = 40; }
        for (int j = 60; j < 63; j++) for (int i = 100; i < 103; i++) { px[j * w + i] = 0xFF282828; y[j * w + i] = 40; }
        for (int j = 40; j < 80; j++) for (int i = 94; i < 99; i++) { px[j * w + i] = 0xFFE0E0E0; y[j * w + i] = 224; }
        int n = NightOutputCleanup.suppressDarkSpeckles(px, y, w, h, 2.0);
        assertTrue(n >= 9);
        assertEquals(6, px[61 * w + 41] & 255);
        assertEquals(0x28, px[61 * w + 101] & 255);
        assertEquals(0xE0, px[50 * w + 96] & 255);
    }
}
