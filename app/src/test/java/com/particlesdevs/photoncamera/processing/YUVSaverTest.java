package com.particlesdevs.photoncamera.processing;

import android.graphics.ImageFormat;
import android.media.Image;

import org.junit.Test;

import java.nio.ByteBuffer;

import static org.junit.Assert.assertArrayEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class YUVSaverTest {
    @Test public void convertsStridedYuvPlanesToNv21() {
        Image image = mock(Image.class);
        Image.Plane y = plane(new byte[]{1, 2, 99, 3, 4, 98}, 3, 1);
        Image.Plane u = plane(new byte[]{5, 99}, 2, 2);
        Image.Plane v = plane(new byte[]{6, 98}, 2, 2);
        when(image.getFormat()).thenReturn(ImageFormat.YUV_420_888);
        when(image.getWidth()).thenReturn(2);
        when(image.getHeight()).thenReturn(2);
        when(image.getPlanes()).thenReturn(new Image.Plane[]{y, u, v});

        assertArrayEquals(new byte[]{1, 2, 3, 4, 6, 5}, YUVSaver.toNv21(image));
    }

    private static Image.Plane plane(byte[] bytes, int rowStride, int pixelStride) {
        Image.Plane plane = mock(Image.Plane.class);
        when(plane.getBuffer()).thenReturn(ByteBuffer.wrap(bytes));
        when(plane.getRowStride()).thenReturn(rowStride);
        when(plane.getPixelStride()).thenReturn(pixelStride);
        return plane;
    }
}
