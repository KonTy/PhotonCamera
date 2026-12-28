package com.particlesdevs.photoncamera.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SaveBothDefaultTest {
    @Test public void stillRecordsMoveToRawAndJpeg() {
        assertEquals("{\"PHOTO_RESOLUTION\":\"native\",\"SAVE_RAW\":\"1\"}",
                SaveBothDefault.upgrade("{\"PHOTO_RESOLUTION\":\"native\",\"SAVE_RAW\":\"2\"}"));
        assertEquals("{\"SAVE_RAW\":\"1\"}", SaveBothDefault.upgrade("{\"SAVE_RAW\":\"0\"}"));
    }

    @Test public void largeSizesKeepTheirOnlyFormat() {
        String raw = "{\"PHOTO_RESOLUTION\":\"maxraw:16320x12256\",\"SAVE_RAW\":\"2\"}";
        assertEquals(raw, SaveBothDefault.upgrade(raw));
    }
}
