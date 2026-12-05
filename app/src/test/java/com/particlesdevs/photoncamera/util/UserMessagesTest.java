package com.particlesdevs.photoncamera.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UserMessagesTest {
    @Test public void repeatInsideWindowIsSuppressed() {
        assertFalse(UserMessages.shouldShow("a", "a", 1000, 3000));
    }

    @Test public void differentOrLateMessageShows() {
        assertTrue(UserMessages.shouldShow("b", "a", 1000, 1500));
        assertTrue(UserMessages.shouldShow("a", "a", 1000, 1000 + UserMessages.REPEAT_WINDOW_MS));
        assertTrue(UserMessages.shouldShow("a", null, 0, 0));
    }
}
