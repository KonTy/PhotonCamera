package com.particlesdevs.photoncamera.processing;

import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageReader;

import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class IntervalImageSaverTest {
    private MockedStatic<TunableInjector> tuning;
    private MockedStatic<ImagePath> paths;
    private MockedConstruction<DefaultSaver> defaults;
    private MockedConstruction<ImageSaverSelector> selectors;
    private DefaultSaver backend;
    private ImageSaver saver;
    private ImageReader reader;
    private final List<ImageFrame> frames = new ArrayList<>();

    @Before public void setup() {
        tuning = mockStatic(TunableInjector.class);
        paths = mockStatic(ImagePath.class);
        paths.when(() -> ImagePath.generateNewFileName("IMG")).thenReturn("synthetic");
        backend = mock(DefaultSaver.class);
        defaults = mockConstruction(DefaultSaver.class);
        selectors = mockConstruction(ImageSaverSelector.class, (selector, context) ->
                when(selector.getImageSaver(anyInt(), any())).thenReturn(backend));
        doAnswer(call -> {
            Image image = call.getArgument(0);
            ImageFrame frame = mock(ImageFrame.class);
            frame.timestamp = image.getTimestamp();
            frames.add(frame);
            SaverImplementation.IMAGE_BUFFER.add(frame);
            image.close();
            return null;
        }).when(backend).addImage(any());
        saver = new ImageSaver(mock(ProcessingEventsListener.class));
        saver.prepareIntervalCapture();
        saver.setFrameCount(2);
        reader = mock(ImageReader.class);
        when(reader.getImageFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(reader.getMaxImages()).thenReturn(3);
    }

    @After public void close() {
        saver.abortPendingStillCapture();
        selectors.close();
        defaults.close();
        paths.close();
        tuning.close();
    }

    private Image image(long timestamp) {
        Image image = mock(Image.class);
        when(image.getTimestamp()).thenReturn(timestamp);
        when(image.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        return image;
    }

    private void deliver(Image image) {
        when(reader.acquireNextImage()).thenReturn(image);
        saver.initProcess(reader);
    }

    @Test public void actualSaverHoldsImageUntilItsOwnedCaptureStartTimestampArrives() {
        Image first = image(100);
        deliver(first);
        assertEquals(0, saver.bufferSize());
        verify(first, never()).close();
        saver.intervalCaptureStarted(100);
        assertEquals(1, saver.bufferSize());
        assertEquals(100, frames.get(0).timestamp);
        verify(first).close();
        saver.intervalCaptureStarted(200);
        deliver(image(200));
        assertEquals(2, saver.bufferSize());
    }

    @Test public void panoramaForcesTheResolvedRenderedJpegRecipeOnTheSelectedSaver() {
        saver.forceRenderedJpegStill();
        saver.selectImplementation(ImageFormat.RAW_SENSOR);

        assertEquals(Integer.valueOf(ImageFormatConfig.SAVE_JPEG),
                backend.forcedStillSaveMode);
    }

    @Test public void abortClosesUnmatchedImagesAndOwnedFramesBeforeReplacementCanUseTheBuffer() {
        Image unmatched = image(10);
        deliver(unmatched);
        saver.intervalCaptureStarted(100);
        deliver(image(100));
        ImageFrame owned = frames.get(0);
        assertTrue(saver.abortPendingStillCapture());
        verify(unmatched).close();
        verify(owned).close();
        assertEquals(0, saver.bufferSize());
        Image late = image(200);
        deliver(late);
        verify(late).close();
        assertEquals(0, saver.bufferSize());
        assertThrows(IllegalStateException.class, () -> saver.intervalCaptureStarted(200));
    }

    @Test public void unmatchedPoolFailsExplicitlyBeforeExhaustingTheReadersThreeImages() {
        Image first = image(10), second = image(20), excess = image(30);
        deliver(first);
        deliver(second);
        assertThrows(IllegalStateException.class, () -> deliver(excess));
        verify(excess).close();
        assertTrue(saver.abortPendingStillCapture());
        verify(first).close();
        verify(second).close();
        verify(backend, never()).addImage(any());
    }

    @Test public void missingOwnedFrameCannotBeEncodedAsASuccessfulPartialBurst() {
        saver.intervalCaptureStarted(100);
        deliver(image(100));
        assertThrows(IllegalStateException.class, () ->
                saver.runRaw(null, null, null, new ArrayList<>(), 0, new HashMap<>()));
        verify(backend, never()).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        assertFalse(com.particlesdevs.photoncamera.control.IntervalCaptureSequence.rawProcessingBusy());
    }

    @Test public void actualSaverExceptionReleasesRawFenceOnlyAfterItsFinallyCleanup() {
        saver.intervalCaptureStarted(100);
        saver.intervalCaptureStarted(200);
        deliver(image(100));
        deliver(image(200));
        doAnswer(call -> {
            assertTrue(com.particlesdevs.photoncamera.control.IntervalCaptureSequence.rawProcessingBusy());
            throw new IllegalStateException("synthetic native failure");
        }).when(backend).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        assertThrows(IllegalStateException.class, () ->
                saver.runRaw(null, null, null, new ArrayList<>(), 0, new HashMap<>()));
        for (ImageFrame frame : frames) verify(frame).close();
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
        assertFalse(com.particlesdevs.photoncamera.control.IntervalCaptureSequence.rawProcessingBusy());
    }

    @Test public void runningSaverRetainsOwnedFramesAndDrainsLateInputUntilActualReturn() {
        saver.intervalCaptureStarted(100);
        saver.intervalCaptureStarted(200);
        deliver(image(100));
        deliver(image(200));
        doAnswer(call -> {
            assertFalse(saver.abortPendingStillCapture());
            for (ImageFrame frame : frames) verify(frame, never()).close();
            Image late = image(300);
            deliver(late);
            verify(late).close();
            assertEquals(2, saver.bufferSize());
            return null;
        }).when(backend).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        saver.runRaw(null, null, null, new ArrayList<>(), 0, new HashMap<>());
        for (ImageFrame frame : frames) verify(frame).close();
        assertEquals(0, saver.bufferSize());
        assertThrows(IllegalStateException.class, () ->
                saver.runRaw(null, null, null, new ArrayList<>(), 0, new HashMap<>()));
    }
}
