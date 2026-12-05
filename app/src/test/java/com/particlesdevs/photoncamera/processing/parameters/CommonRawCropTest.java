package com.particlesdevs.photoncamera.processing.parameters;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Random;
import static org.junit.Assert.*;

public class CommonRawCropTest {
    private static ByteBuffer support(int w, int h, int cfa, int left, int top, int right, int bottom) {
        int sx = cfa == 1 ? 1 : 0, sy = cfa == 2 ? 1 : 0;
        int pw = w / 2 + sx, ph = h / 2 + sy;
        ByteBuffer data = ByteBuffer.allocate(pw * ph * 4);
        for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) {
            int rawX = x * 2 - sx, rawY = y * 2 - sy;
            boolean valid = rawX >= left && rawY >= top && rawX + 2 <= right && rawY + 2 <= bottom;
            data.put((y * pw + x) * 4, (byte) (valid ? 255 : 0));
        }
        return data;
    }

    @Test public void identityAndPhaseSafeInterior() {
        for (int cfa = 0; cfa < 4; cfa++) {
            CommonRawCrop crop = new CommonRawCrop(128, 96, cfa, 4, 3, 60);
            assertTrue(crop.prepare(support(128, 96, cfa, 0, 0, 128, 96)));
            crop.commit();
            var roi = crop.retained();
            assertEquals(0, (roi.left() | roi.top() | roi.width() | roi.height()) & 3);
            assertEquals(roi.width() * 3, roi.height() * 4);
            if (cfa == 1) assertTrue(roi.left() >= 4);
            if (cfa == 2) assertTrue(roi.top() >= 4);
        }
    }

    @Test public void fixedOriginalBudgetCannotCompound() {
        CommonRawCrop crop = new CommonRawCrop(160, 120, 0, 4, 3, CommonRawCrop.DEFAULT_PERCENT);
        assertTrue(crop.prepare(support(160, 120, 0, 0, 0, 144, 120)));
        crop.commit();
        assertEquals(144, crop.retained().width());
        assertFalse(crop.prepare(support(160, 120, 0, 16, 0, 160, 120)));
        assertEquals("insufficient-common-area", crop.rejection);
        assertEquals(144, crop.retained().width());
        assertThrows(IllegalStateException.class, crop::commit);
    }

    @Test public void exactBoundaryUsesAreaAfterAspectSnap() {
        assertTrue(CommonRawCrop.retainsArea(7500, 10000, CommonRawCrop.DEFAULT_PERCENT));
        assertFalse(CommonRawCrop.retainsArea(7499, 10000, CommonRawCrop.DEFAULT_PERCENT));
        assertTrue(CommonRawCrop.retainsArea(7501, 10000, CommonRawCrop.DEFAULT_PERCENT));
        for (double percent : new double[]{80.99, 81, 81.01}) {
            CommonRawCrop crop = new CommonRawCrop(160, 120, 0, 4, 3, percent);
            assertEquals(percent <= 81, crop.prepare(support(160, 120, 0, 0, 0, 144, 108)));
        }
        CommonRawCrop snap = new CommonRawCrop(160, 120, 0, 4, 3, CommonRawCrop.DEFAULT_PERCENT);
        assertFalse(snap.prepare(support(160, 120, 0, 0, 0, 136, 120)));
    }

    @Test public void selectedWidePortraitAndCfaRoundingAreBudgetedAfterSnapping() {
        for (int cfa = 0; cfa < 4; cfa++) {
            for (boolean portrait : new boolean[]{false, true}) {
                int w = portrait ? 144 : 256, h = portrait ? 256 : 144;
                CommonRawCrop crop = new CommonRawCrop(w, h, cfa,
                        portrait ? 9 : 16, portrait ? 16 : 9, 100);
                boolean accepted = crop.prepare(support(w, h, cfa, 0, 0, w, h));
                assertTrue(accepted);
                if (accepted) {
                    crop.commit();
                    assertEquals(crop.original.area(), crop.retained().area());
                }
            }
        }
    }

    @Test public void rejectsCorruptAndEmptyWithoutCommitting() {
        CommonRawCrop crop = new CommonRawCrop(128, 96, 0, 4, 3, 1);
        var before = crop.retained();
        ByteBuffer invalid = support(128, 96, 0, 0, 0, 128, 96);
        invalid.put(1, (byte) 255);
        assertFalse(crop.prepare(invalid));
        assertEquals("nonfinite-or-unusable-field", crop.rejection);
        assertEquals(before, crop.retained());
        assertFalse(crop.prepare(ByteBuffer.allocate(invalid.capacity())));
        assertEquals(before, crop.retained());
    }

    @Test public void immutablePolicyValidatesPersistedValues() {
        assertEquals(75, CommonRawCrop.DEFAULT_PERCENT);
        var saved = NightStackPolicy.snapshot(true, true, "63.25");
        String changedPreference = "99";
        assertEquals(63.25, saved.minimumPercent(), 0);
        assertEquals(99, NightStackPolicy.snapshot(true, false, changedPreference).minimumPercent(), 0);
        for (String valid : new String[]{"1", "100", "75.0"}) assertTrue(CommonRawCrop.parsePercent(valid) >= 1);
        for (String bad : new String[]{null, "0", "-1", "100.01", "NaN", "Infinity", "", "garbage"}) {
            assertThrows(IllegalArgumentException.class, () -> NightStackPolicy.snapshot(true, false, bad));
        }
        assertFalse(NightStackPolicy.snapshot(false, false, "invalid-unused-value").enabled());
    }

    @Test public void discardedBarsCannotAdmitOrCommitAContributor() {
        CommonRawCrop crop = new CommonRawCrop(128, 96, 0, 16, 9, 75);
        assertThrows(IllegalStateException.class, crop::preparedPacked);
        assertTrue(crop.prepare(support(128, 96, 0, 0, 0, 128, 96)));
        assertEquals(new CommonRawCrop.Roi(0, 6, 64, 36), crop.preparedPacked());
        IntBuffer evidence = IntBuffer.allocate(64 * 48);
        for (int y = 0; y < 48; y++) for (int x = 0; x < 64; x++) {
            if (y < 6 || y >= 42) evidence.put(y * 64 + x, 1);
        }
        assertFalse(crop.preservesContributors(evidence, 1));
        assertEquals("discarded-contributor-evidence", crop.rejection);
        assertEquals(crop.original, crop.retained());
        assertThrows(IllegalStateException.class, crop::commit);
        assertTrue(crop.prepare(support(128, 96, 0, 0, 0, 128, 96)));
        evidence.put(24 * 64 + 32, 1);
        assertTrue(crop.preservesContributors(evidence, 1));
        crop.commit();
        assertEquals(crop.original, crop.retained());
    }

    @Test public void laterIntersectionCannotEraseAnAdmittedContributorsOnlyEvidence() {
        CommonRawCrop crop = new CommonRawCrop(128, 96, 0, 4, 3, 75);
        IntBuffer evidence = IntBuffer.allocate(64 * 48);
        evidence.put(20 * 64 + 1, 1);
        assertTrue(crop.prepare(support(128, 96, 0, 0, 0, 128, 96)));
        assertTrue(crop.preservesContributors(evidence, 1));
        crop.commit();
        var before = crop.retained();
        ByteBuffer later = support(128, 96, 0, 16, 0, 128, 96);
        assertTrue(crop.prepare(later));
        assertEquals(new CommonRawCrop.Roi(8, 2, 56, 42), crop.preparedPacked());
        evidence.put(20 * 64 + 20, 2);
        assertFalse(crop.preservesContributors(evidence, 3));
        assertEquals(before, crop.retained());
        assertThrows(IllegalStateException.class, crop::commit);
        assertTrue(crop.prepare(later));
        evidence.put(20 * 64 + 20, 3);
        assertTrue(crop.preservesContributors(evidence, 3));
        crop.commit();
        assertEquals(new CommonRawCrop.Roi(16, 4, 112, 84), crop.retained());
    }

    @Test public void preparedPackedRoiMatchesActuallySampledCfaSites() {
        for (int cfa = 0; cfa < 4; cfa++) for (boolean portrait : new boolean[]{false, true}) {
            int sx = cfa == 1 ? 1 : 0, sy = cfa == 2 ? 1 : 0;
            int w = portrait ? 96 : 128, h = portrait ? 128 : 96;
            CommonRawCrop crop = new CommonRawCrop(w, h, cfa, portrait ? 9 : 16, portrait ? 16 : 9, 75);
            ByteBuffer support = support(w, h, cfa, 0, 0, w, h);
            assertTrue(crop.prepare(support));
            var raw = crop.original;
            int packedWidth = w / 2 + sx, packedHeight = h / 2 + sy;
            boolean[][] sampled = new boolean[packedHeight][packedWidth];
            for (int y = raw.top(); y < raw.top() + raw.height(); y++) {
                for (int x = raw.left(); x < raw.left() + raw.width(); x++) {
                    sampled[(y + sy) / 2][(x + sx) / 2] = true;
                }
            }
            var packed = crop.preparedPacked();
            for (int y = 0; y < packedHeight; y++) for (int x = 0; x < packedWidth; x++) {
                assertEquals(sampled[y][x], x >= packed.left() && x < packed.left() + packed.width()
                        && y >= packed.top() && y < packed.top() + packed.height());
            }
            IntBuffer evidence = IntBuffer.allocate(packedWidth * packedHeight);
            evidence.put(packed.top() * packedWidth + packed.left(), 1);
            assertTrue(crop.preservesContributors(evidence, 1));
            crop.commit();
        }
    }

    @Test public void contributorEvidenceRequiresEveryAdmittedBitAndValidReadback() {
        CommonRawCrop crop = new CommonRawCrop(128, 96, 0, 4, 3, 75);
        ByteBuffer support = support(128, 96, 0, 0, 0, 128, 96);
        assertTrue(crop.prepare(support));
        assertThrows(IllegalArgumentException.class,
                () -> crop.preservesContributors(IntBuffer.allocate(64 * 48 - 1), 1));
        assertThrows(IllegalArgumentException.class,
                () -> crop.preservesContributors(IntBuffer.allocate(64 * 48), 0));
        IntBuffer evidence = IntBuffer.allocate(64 * 48);
        evidence.put(0, 0x40000000);
        assertFalse(crop.preservesContributors(evidence, 0x7fffffff));
        assertTrue(crop.prepare(support));
        evidence.put(1, 0x3fffffff);
        assertTrue(crop.preservesContributors(evidence, 0x7fffffff));
        crop.commit();
    }

    @Test public void largestRectangleMatchesExhaustiveSyntheticOracle() {
        Random random = new Random(17);
        for (int trial = 0; trial < 80; trial++) {
            int cellsW = 16, cellsH = 12;
            ByteBuffer data = ByteBuffer.allocate(cellsW * cellsH * 16);
            boolean[][] valid = new boolean[cellsH][cellsW];
            for (int y = 0; y < cellsH; y++) for (int x = 0; x < cellsW; x++) {
                valid[y][x] = random.nextDouble() > 0.06;
                for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++) {
                    data.put(((y * 2 + dy) * cellsW * 2 + x * 2 + dx) * 4,
                            (byte) (valid[y][x] ? 255 : 0));
                }
            }
            long best = 0;
            for (int k = 1; k <= 4; k++) for (int y = 0; y + 3*k <= cellsH; y++) {
                for (int x = 0; x + 4*k <= cellsW; x++) {
                    boolean all = true;
                    for (int yy = y; yy < y + 3*k; yy++) for (int xx = x; xx < x + 4*k; xx++) all &= valid[yy][xx];
                    if (all) best = Math.max(best, 16L * 12 * k * k);
                }
            }
            CommonRawCrop crop = new CommonRawCrop(64, 48, 0, 4, 3, 1);
            assertEquals(best > 0, crop.prepare(data));
            if (best > 0) {
                crop.commit();
                assertEquals(best, crop.retained().area());
            }
        }
    }

    @Test public void requiredMaskIsValidFromThirtyOneToSixtyFrames() {
        for (int n : new int[]{1, 2, 31, 32, 33, 48, 60, 64}) {
            CommonRawCrop crop = new CommonRawCrop(128, 96, 0, 4, 3, 75);
            assertTrue(crop.prepare(support(128, 96, 0, 0, 0, 128, 96)));
            IntBuffer evidence = IntBuffer.allocate(64 * 48);
            evidence.put(20 * 64 + 1, -1);
            int mask = NightHandheldPolicy.requiredMask(n);
            assertTrue("mask " + n, mask != 0);
            assertTrue("n=" + n, crop.preservesContributors(evidence, mask));
        }
    }
}
