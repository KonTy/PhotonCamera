package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageReader;

import com.particlesdevs.photoncamera.settings.TunableInjector;

import org.junit.Test;

public class StillFrameRoutingTest {
    @Test public void aLateFrameGoesToTheStillThatExposedIt() {
        try (var tuning = mockStatic(TunableInjector.class);
             var defaults = mockConstruction(DefaultSaver.class);
             var selectors = mockConstruction(ImageSaverSelector.class, (selector, context) -> {
                 DefaultSaver backend = mock(DefaultSaver.class);
                 when(selector.getImageSaver(anyInt(), any())).thenReturn(backend);
             })) {
            ImageSaver first = new ImageSaver(mock(ProcessingEventsListener.class));
            ImageSaver second = new ImageSaver(mock(ProcessingEventsListener.class));
            first.setFrameCount(1);
            second.setFrameCount(1);
            first.expectFrame(777_001);
            Image late = mock(Image.class);
            when(late.getTimestamp()).thenReturn(777_001L);
            when(late.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
            ImageReader reader = mock(ImageReader.class);
            when(reader.acquireNextImage()).thenReturn(late);

            second.initProcess(reader);

            verify((DefaultSaver) first.implementation).addImage(late);
            assertTrue(second.implementation instanceof DefaultSaver);
            verify((DefaultSaver) second.implementation, never()).addImage(any());
        }
    }
}
