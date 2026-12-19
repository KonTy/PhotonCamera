package com.particlesdevs.photoncamera.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class NoticeBannerTest {
    @Test public void persistsUntilDismissedAndCollapsesDuplicates() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        NoticeBanner b = new NoticeBanner(a);
        b.post("Recorder failed", true);
        b.post("Recorder failed", true);
        org.robolectric.shadows.ShadowLooper.idleMainLooper(60, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(1, b.pendingCount());
        assertTrue(b.shownText().toString().contains("\u00d72"));
        b.post("Other", true);
        assertEquals(2, b.pendingCount());
        assertTrue(b.shownText().toString().startsWith("Other"));
        b.dismissNewest();
        assertTrue(b.shownText().toString().startsWith("Recorder failed"));
        b.dismissNewest();
        assertEquals(0, b.pendingCount());
    }

    @Test public void infoAutoHidesAfterSixSeconds() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        NoticeBanner b = new NoticeBanner(a);
        b.post("Saved", false);
        assertEquals(1, b.pendingCount());
        org.robolectric.shadows.ShadowLooper.idleMainLooper(7, java.util.concurrent.TimeUnit.SECONDS);
        assertEquals(0, b.pendingCount());
    }
}
