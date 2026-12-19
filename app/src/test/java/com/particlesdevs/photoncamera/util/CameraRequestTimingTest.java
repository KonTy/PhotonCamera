package com.particlesdevs.photoncamera.util;

import android.hardware.camera2.CaptureRequest;

import com.particlesdevs.photoncamera.BuildConfig;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class CameraRequestTimingTest {
    @Test public void scopesRestoreAfterFailureAndDoNotCrossThreads() throws Exception {
        CameraRequestTiming trace = new CameraRequestTiming();
        try (var outer = trace.scope(CameraRequestTiming.INITIAL_MANUAL_UI, 7, 9)) {
            try {
                try (var inner = trace.scope(CameraRequestTiming.SUBJECT_RESULT, 8, 10)) {
                    if (BuildConfig.CAMERA_STARTUP_TIMING) assertEquals(6, trace.origin().reason);
                    throw new IllegalStateException("fixture");
                }
            } catch (IllegalStateException expected) {
                assertEquals("fixture", expected.getMessage());
            }
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertEquals(3, trace.origin().reason);
                assertEquals(7, trace.origin().run);
                assertEquals(9, trace.origin().open);
            } else assertNull(trace.origin());
            AtomicReference<CameraRequestTiming.Origin> other = new AtomicReference<>();
            Thread worker = new Thread(() -> other.set(trace.origin()));
            worker.start();
            worker.join(5000);
            assertFalse(worker.isAlive());
            assertNull(other.get());
        }
        assertNull(trace.origin());
    }

    @Test public void revisionsUseBoundedWeakIdentityAndKeepOnlyScalarOrigins() {
        CameraRequestTiming trace = new CameraRequestTiming();
        CaptureRequest first = mock(CaptureRequest.class);
        CaptureRequest latest = first;
        try (var scope = trace.scope(CameraRequestTiming.INITIAL_MANUAL_UI, 3, 5)) {
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 1 : 0, trace.register(first));
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 1 : 0, trace.register(first));
            for (int i = 0; i < 8; i++) {
                latest = mock(CaptureRequest.class);
                trace.register(latest);
            }
        }
        assertEquals(0, trace.revision(first));
        if (BuildConfig.CAMERA_STARTUP_TIMING) {
            assertEquals(9, trace.revision(latest));
            assertEquals(3, trace.originFor(latest).reason);
            assertEquals(3, trace.originFor(latest).run);
            assertEquals(5, trace.originFor(latest).open);
        } else {
            assertEquals(0, trace.revision(latest));
            assertNull(trace.originFor(latest));
        }
        verifyNoInteractions(first, latest);
    }

    @Test public void untrackedRequestsNeverBorrowTheCurrentOrigin() {
        CameraRequestTiming trace = new CameraRequestTiming();
        CaptureRequest unknown = mock(CaptureRequest.class);
        try (var scope = trace.scope(CameraRequestTiming.NON_INITIAL_MANUAL_RESET, 2, 4)) {
            assertEquals(0, trace.revision(unknown));
            assertNull(trace.originFor(unknown));
        }
        assertNull(trace.originFor(unknown));
    }
}
