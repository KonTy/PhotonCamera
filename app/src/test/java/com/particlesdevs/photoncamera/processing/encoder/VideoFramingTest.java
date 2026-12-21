package com.particlesdevs.photoncamera.processing.encoder;

import android.app.Application;
import android.util.Size;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class VideoFramingTest {
    private final Size[] sizes = {new Size(4080,3064), new Size(3840,2160), new Size(3840,1644),
            new Size(3840,1608), new Size(2580,1080), new Size(1920,1080), new Size(1440,1080)};

    @Test public void mainLensUsesRealSizesAndDoesNotConfuseCinemaWith21by9() {
        assertEquals(new Size(7680,5760), VideoFraming.largest(new Size[]{sizes[0], new Size(7680,5760)}, "full"));
        assertEquals(new Size(4080,3064), VideoFraming.largest(sizes, "full"));
        assertEquals(new Size(3840,1608), VideoFraming.largest(sizes, "scope"));
        assertNull(VideoFraming.largest(new Size[]{new Size(3840,1644)}, "scope"));
    }

    @Test public void finderTracksRecordedAspectEvenWhenScopeExceeds1080pBudget() {
        for (Size output : new Size[]{new Size(7680,4320), sizes[0], sizes[1], sizes[3]}) {
            Size buffer = VideoFraming.preview(sizes, output, 1920L * 1080);
            assertNotNull(buffer);
            assertEquals((double) output.getWidth()/output.getHeight(),
                    (double) buffer.getHeight()/buffer.getWidth(), .006);
        }
        assertEquals(new Size(1080,2580), VideoFraming.preview(sizes, sizes[3], 1920L * 1080));
    }
}
