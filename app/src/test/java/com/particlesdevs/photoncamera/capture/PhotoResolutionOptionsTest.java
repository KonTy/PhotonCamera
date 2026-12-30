package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PhotoResolutionOptionsTest {
    @Test public void aspectSwitchCannotLeaveMaximumRawBehindAWideLabel() {
        var choices = PhotoResolutionOptions.build(BINNED, MAX, new int[][]{{16320,12256}}, 4080,3064);
        var wide = PhotoResolutionOptions.forAspect(choices,"maxraw:16320x12256",true);
        assertTrue(wide.wide169);
        assertFalse(wide.maxRes);
        assertEquals(4080,wide.width);
        assertEquals(2294,wide.height);
        assertEquals("native",PhotoResolutionOptions.forAspect(choices,wide.id,false).id);
        assertEquals("2040x1532",PhotoResolutionOptions.forAspect(choices,"2040x1532@16:9",false).id);
    }
    @Test public void showsFullResolutionRawSeparatelyWithoutMakingItTheDefault() {
        var choices = PhotoResolutionOptions.build(new int[][]{{4080, 3060}},
                new int[][]{{8160, 6128}}, new int[][]{{16320, 12256}}, 4080, 3060);
        String rawId = "maxraw:16320x12256";
        var raw = PhotoResolutionOptions.select(choices, rawId);
        assertEquals(rawId, raw.id);
        assertTrue(raw.label.contains("200 MP"));
        assertTrue(raw.label.contains("DNG"));
        assertTrue(PhotoResolutionOptions.requiresDng(rawId));
        assertTrue(PhotoResolutionOptions.parse(rawId).maxRes);
        assertEquals(rawId, PhotoResolutionOptions.combine(rawId, true));
        assertEquals("max:8160x6128", BestSpecDefaults.bestPhoto(choices));
    }
    private static final int[][] BINNED = {{4080, 3064}, {4080, 2296}, {2040, 1532}, {4080, 3064}};
    private static final int[][] MAX = {{16320, 12256}, {8160, 6128}, {4080, 3064}};

    private static List<String> ids(List<PhotoResolutionOptions.Option> options) {
        List<String> out = new ArrayList<>();
        for (PhotoResolutionOptions.Option o : options) out.add(o.id);
        return out;
    }

    @Test
    public void binnedOnlyListsDefaultFirstAndCropsOnlyFourThree() {
        List<PhotoResolutionOptions.Option> o = PhotoResolutionOptions.build(BINNED, null, 4080, 3064);
        assertEquals(List.of("native", "2040x1532", "native@16:9", "2040x1532@16:9"), ids(o));
        assertEquals("12.5 MP · 4:3 (4080×3064, default)", o.get(0).label);
        assertEquals("9.4 MP · 16:9 (4080×2294, default)", o.get(2).label);
    }

    @Test
    public void wideCropIsEvenSixteenNine() {
        assertEquals(2294, PhotoResolutionOptions.wideHeight(4080));
        List<PhotoResolutionOptions.Option> o = PhotoResolutionOptions.build(BINNED, null, 4080, 3064);
        PhotoResolutionOptions.Option wide = PhotoResolutionOptions.select(o, "native@16:9");
        assertEquals(4080, wide.width);
        assertEquals(2294, wide.height);
        assertTrue(wide.wide169);
    }

    @Test
    public void maxResEntriesComeFirstAndSkipBinnedDuplicates() {
        List<PhotoResolutionOptions.Option> o = PhotoResolutionOptions.build(BINNED, MAX, 4080, 3064);
        assertEquals("max:16320x12256", o.get(0).id);
        assertEquals("200 MP · 4:3 (16320×12256)", o.get(0).label);
        assertEquals("max:8160x6128", o.get(1).id);
        assertEquals("50 MP · 4:3 (8160×6128)", o.get(1).label);
        assertTrue(o.get(0).maxRes);
        assertFalse(ids(o).contains("max:4080x3064"));
    }

    @Test
    public void nearDuplicateMaximumModeIsNotOffered() {
        assertFalse(ids(PhotoResolutionOptions.build(new int[][]{{4080, 3064}},
                new int[][]{{4096, 3072}, {8160, 6128}}, 4080, 3064)).contains("max:4096x3072"));
    }

    @Test
    public void parseHandlesAllIdForms() {
        PhotoResolutionOptions.Parsed p = PhotoResolutionOptions.parse("max:16320x12256");
        assertTrue(p.maxRes);
        assertEquals(16320, p.width);
        assertEquals(12256, p.height);
        p = PhotoResolutionOptions.parse("4080x3064@16:9");
        assertTrue(p.wide169);
        assertEquals("4080x3064", p.sizeId);
        assertEquals("native", PhotoResolutionOptions.parse(null).sizeId);
        assertEquals("native", PhotoResolutionOptions.parse("garbage").sizeId);
    }

    @Test
    public void legacyAspectPreferenceMigratesToMatchingEntry() {
        assertEquals("native@16:9", PhotoResolutionOptions.combine("native", true));
        assertEquals("2040x1532@16:9", PhotoResolutionOptions.combine("2040x1532", true));
        assertEquals("native", PhotoResolutionOptions.combine("native", false));
        assertEquals("native", PhotoResolutionOptions.combine(null, false));
    }

    @Test
    public void migrationIsIdempotentAndLeavesMaxResAlone() {
        assertEquals("native@16:9", PhotoResolutionOptions.combine("native@16:9", true));
        assertEquals("max:16320x12256", PhotoResolutionOptions.combine("max:16320x12256", true));
        assertTrue(PhotoResolutionOptions.impliesWide169(PhotoResolutionOptions.combine("native", true)));
        assertFalse(PhotoResolutionOptions.impliesWide169("max:16320x12256"));
    }

    @Test
    public void unavailableSelectionFallsBackToDefaultOfSameAspect() {
        List<PhotoResolutionOptions.Option> o = PhotoResolutionOptions.build(BINNED, null, 4080, 3064);
        assertEquals("native", PhotoResolutionOptions.select(o, "max:16320x12256").id);
        assertEquals("native@16:9", PhotoResolutionOptions.select(o, "1x1@16:9").id);
        assertNotNull(PhotoResolutionOptions.select(o, "2040x1532"));
    }
}
