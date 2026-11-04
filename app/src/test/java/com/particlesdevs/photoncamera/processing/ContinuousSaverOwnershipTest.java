package com.particlesdevs.photoncamera.processing;

import android.media.Image;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor;

import org.junit.Test;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ContinuousSaverOwnershipTest {
    @Test public void gracefulEndAndLateImagesUseTheAssignedBackendNotMutableSelectedMode() {
        RAW16Saver saver = mock(RAW16Saver.class, CALLS_REAL_METHODS);
        RawVideoProcessor processor = mock(RawVideoProcessor.class);
        ReflectionHelpers.setField(saver, "mRawVideoProcessor", processor);
        saver.prepareContinuous(CameraMode.RAWVIDEO);
        assertEquals(CameraMode.RAWVIDEO, saver.imageMode());
        saver.processEnd();
        verify(processor).videoEnd();
        Image late = mock(Image.class);
        saver.addImage(late);
        verify(late).close();
        verifyNoMoreInteractions(processor);
    }
}
