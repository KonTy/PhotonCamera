package com.particlesdevs.photoncamera.processing;

import android.hardware.camera2.*;
import com.particlesdevs.photoncamera.processing.parameters.NightStackPolicy;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.HashMap;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NightMetadataTest {
    private CaptureRequest request(NightStackPolicy policy) {
        CaptureRequest request = mock(CaptureRequest.class);
        when(request.getTag()).thenReturn(policy);
        return request;
    }

    private TotalCaptureResult result(CaptureRequest request, Long timestamp, Long exposure, Integer iso) {
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.getRequest()).thenReturn(request);
        // Local Android keys are null: exercise the typed adapter's actual read order.
        doReturn(timestamp, exposure, iso).when(result).get(any());
        return result;
    }

    @Test public void boundedActualResultsAttachByTimestampNotArrivalOrder() {
        try (MockedConstruction<DefaultSaver> implementations = mockConstruction(DefaultSaver.class);
             MockedStatic<ImageSaverSelector> selector = mockStatic(ImageSaverSelector.class);
             MockedStatic<TunableInjector> tuning = mockStatic(TunableInjector.class)) {
            ImageSaver saver = new ImageSaver(mock(ProcessingEventsListener.class));
            NightStackPolicy policy = NightStackPolicy.snapshot(true, false, "75");
            saver.setNightPolicy(policy);
            CaptureRequest request = request(policy);
            TotalCaptureResult second = result(request, 20L, 100L, 200);
            TotalCaptureResult first = result(request, 10L, 200L, 100);
            saver.nightCaptureResult(request, second);
            saver.nightCaptureResult(request, first);
            ImageFrame a = mock(ImageFrame.class), b = mock(ImageFrame.class);
            a.timestamp = 10;
            b.timestamp = 20;
            SaverImplementation.IMAGE_BUFFER = new ArrayList<>(java.util.List.of(a, b));
            saver.runRaw(null, first, request, new ArrayList<>(), 0, new HashMap<>());
            assertSame(first, a.nightCaptureResult);
            assertSame(second, b.nightCaptureResult);
            assertFalse(saver.hasPendingNightCapture());
            assertThrows(IllegalStateException.class, () -> saver.nightCaptureResult(request,
                    result(request, 30L, 1L, 1)));
        } finally {
            SaverImplementation.IMAGE_BUFFER.clear();
        }
    }

    @Test public void foreignDuplicateMissingOverBudgetAndAbortedResultsCannotBeAssociated() {
        try (MockedConstruction<DefaultSaver> implementations = mockConstruction(DefaultSaver.class);
             MockedStatic<ImageSaverSelector> selector = mockStatic(ImageSaverSelector.class);
             MockedStatic<TunableInjector> tuning = mockStatic(TunableInjector.class)) {
            ImageSaver saver = new ImageSaver(mock(ProcessingEventsListener.class));
            NightStackPolicy policy = NightStackPolicy.snapshot(true, false, "75");
            saver.setNightPolicy(policy);
            CaptureRequest request = request(policy);
            CaptureRequest foreign = request(NightStackPolicy.snapshot(true, false, "75"));
            assertThrows(IllegalStateException.class, () -> saver.nightCaptureResult(foreign,
                    result(foreign, 1L, 1L, 1)));
            assertThrows(IllegalStateException.class, () -> saver.nightCaptureResult(request,
                    result(foreign, 1L, 1L, 1)));
            assertThrows(IllegalArgumentException.class, () -> saver.nightCaptureResult(request,
                    result(request, null, 1L, 1)));
            assertThrows(IllegalArgumentException.class, () -> saver.nightCaptureResult(request,
                    result(request, 1L, null, 1)));
            assertThrows(IllegalArgumentException.class, () -> saver.nightCaptureResult(request,
                    result(request, 1L, 1L, 0)));
            saver.nightCaptureResult(request, result(request, 1L, 1L, 1));
            assertThrows(IllegalArgumentException.class, () -> saver.nightCaptureResult(request,
                    result(request, 1L, 1L, 1)));
            for (long i = 2; i <= 32; i++) saver.nightCaptureResult(request, result(request, i, 1L, 1));
            assertThrows(IllegalStateException.class, () -> saver.nightCaptureResult(request,
                    result(request, 33L, 1L, 1)));
            ImageFrame frame = mock(ImageFrame.class);
            SaverImplementation.IMAGE_BUFFER.add(frame);
            saver.abortNightCapture();
            verify(frame).close();
            assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
            assertThrows(IllegalStateException.class, () -> saver.nightCaptureResult(request,
                    result(request, 34L, 1L, 1)));
        } finally {
            SaverImplementation.IMAGE_BUFFER.clear();
        }

    }

    @Test public void failureBeforeProcessorTransferClosesOwnedFramesAndUnblocksShot() {
        try (MockedConstruction<DefaultSaver> implementations = mockConstruction(DefaultSaver.class);
             MockedStatic<ImageSaverSelector> selector = mockStatic(ImageSaverSelector.class);
             MockedStatic<TunableInjector> tuning = mockStatic(TunableInjector.class)) {
            ImageSaver saver = new ImageSaver(mock(ProcessingEventsListener.class));
            NightStackPolicy policy = NightStackPolicy.snapshot(true, false, "75");
            saver.setNightPolicy(policy);
            CaptureRequest request = request(policy);
            ImageFrame frame = mock(ImageFrame.class);
            SaverImplementation.IMAGE_BUFFER.add(frame);
            doThrow(new IllegalStateException("output path unavailable")).when(saver.implementation)
                    .runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
            assertThrows(IllegalStateException.class, () -> saver.runRaw(null, null, request,
                    new ArrayList<>(), 0, new HashMap<>()));
            verify(frame).close();
            assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
            assertFalse(saver.hasPendingNightCapture());
        } finally {
            SaverImplementation.IMAGE_BUFFER.clear();
        }
    }
}
