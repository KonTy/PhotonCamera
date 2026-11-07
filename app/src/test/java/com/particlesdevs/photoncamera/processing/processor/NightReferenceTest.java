package com.particlesdevs.photoncamera.processing.processor;

import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.processing.ImageFrame;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NightReferenceTest {
    private ImageFrame frame(float exposureRatio, float shakiness, long timestamp, int number) {
        ImageFrame frame = mock(ImageFrame.class);
        frame.pair = new IsoExpoSelector.ExpoPair(1, 1, 1, 100, 100, 100, 100);
        frame.pair.layerMpy = exposureRatio;
        frame.nightExposureProduct = exposureRatio;
        frame.frameGyro = new GyroBurst(1);
        frame.frameGyro.shakiness = shakiness;
        when(frame.getTimestamp()).thenReturn(timestamp);
        frame.number = number;
        return frame;
    }

    @Test public void exposureThenFiniteGyroTimestampAndOriginalIndexChooseReference() {
        var order = HdrxProcessor.nightReferenceOrder();
        assertTrue(order.compare(frame(1, 20, 9, 0), frame(2, 0, 1, 0)) < 0);
        assertTrue(order.compare(frame(1, 1, 9, 0), frame(1, 2, 1, 0)) < 0);
        assertTrue(order.compare(frame(1, 1, 9, 0), frame(1, Float.NaN, 1, 0)) < 0);
        assertTrue(order.compare(frame(1, 1, 1, 0), frame(1, 1, 2, 0)) < 0);
        assertTrue(order.compare(frame(1, 1, 1, 0), frame(1, 1, 1, 1)) < 0);
    }

    @Test public void actualExposureProductDoesNotCollapseToFloatRatio() {
        ImageFrame lower = frame(1, 20, 9, 0);
        ImageFrame higher = frame(1, 0, 1, 0);
        lower.nightExposureProduct = 1.000000001;
        higher.nightExposureProduct = 1.000000002;
        assertTrue(HdrxProcessor.nightReferenceOrder().compare(lower, higher) < 0);
    }
}
