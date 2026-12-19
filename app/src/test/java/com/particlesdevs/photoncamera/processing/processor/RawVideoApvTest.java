package com.particlesdevs.photoncamera.processing.processor;

import android.app.Application;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.BlackLevelPattern;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;

import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.encoder.RawApvEncoder;
import com.particlesdevs.photoncamera.processing.encoder.RawVideoColorTransform;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class,
        instrumentedPackages = {"com.particlesdevs.photoncamera.processing",
                "com.particlesdevs.photoncamera.util"},
        shadows = {RawVideoStartTest.AudioBoundary.class, RawVideoStartTest.MetadataBoundary.class,
                RawVideoStartTest.ContainerBoundary.class, RawVideoApvTest.EncoderBoundary.class})
public class RawVideoApvTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final RawVideoStartTest applicationFixture = new RawVideoStartTest();
    private RawVideoProcessor processor;
    private final ConcurrentLinkedQueue<RuntimeException> failures = new ConcurrentLinkedQueue<>();
    private static volatile boolean openingFails;
    private static CountDownLatch constructed;
    private static CountDownLatch openingRelease;
    private static CountDownLatch entered;
    private static CountDownLatch releaseFrame;
    private static volatile int written;
    private static volatile int submitted;
    private static boolean p210;
    private static volatile Runnable pendingCompletion;
    private static long firstSourceTimestamp;
    private static volatile int closed;
    private static volatile Thread writerThread;
    private CountDownLatch failed;

    @Implements(value = RawApvEncoder.class, isInAndroidSdk = false)
    public static class EncoderBoundary {
        @Implementation protected static void requireAvailable() {}
        @Implementation protected static void requireAvailable(boolean p210Input) {}
        @Implementation protected void __constructor__(Path directory, int rotation) throws IOException {
            if (openingFails) throw new IOException("fixture APV opening failure");
            writerThread = Thread.currentThread();
            firstSourceTimestamp = Long.MIN_VALUE;
            constructed.countDown();
            try {
                if (!openingRelease.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("fixture APV opening release deadline");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IOException(error);
            }
        }
        @Implementation protected void __constructor__(Path directory, int rotation, boolean p210Input)
                throws IOException {
            p210 = p210Input;
            __constructor__(directory, rotation);
        }
        @Implementation protected void frame(RawVideoColorTransform frame, Runnable completion) {
            assertSame(writerThread, Thread.currentThread());
            assertNotNull(frame);
            entered.countDown();
            try {
                if (!releaseFrame.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("fixture APV frame release deadline");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(error);
            }
            if (pendingCompletion != null) {
                Runnable previous = pendingCompletion;
                pendingCompletion = null;
                written++;
                previous.run();
            }
            if (submitted == 0) firstSourceTimestamp = frame.timestampNs;
            submitted++;
            if (p210) pendingCompletion = completion;
            else {
                written++;
                completion.run();
            }
        }
        @Implementation protected long frames() { return written; }
        @Implementation protected long bytes() { return written * 100L; }
        @Implementation protected long firstFrameTimestampNs() {
            assertSame(writerThread, Thread.currentThread());
            assertTrue(written > 0);
            return firstSourceTimestamp;
        }
        @Implementation protected void close() {
            assertSame(writerThread, Thread.currentThread());
            closed++;
            if (pendingCompletion != null) {
                Runnable previous = pendingCompletion;
                pendingCompletion = null;
                written++;
                previous.run();
            }
            if (written == 0) throw new IllegalStateException("RAW APV stopped without a calibrated frame");
        }
    }

    @Before public void initialiseApvWriter() {
        applicationFixture.initialiseApplicationAndDescriptorBoundaries();
        openingFails = false;
        constructed = new CountDownLatch(1);
        openingRelease = new CountDownLatch(0);
        entered = new CountDownLatch(1);
        releaseFrame = new CountDownLatch(1);
        written = submitted = closed = 0;
        p210 = false;
        pendingCompletion = null;
        writerThread = null;
        Object application = ReflectionHelpers.getStaticField(
                com.particlesdevs.photoncamera.app.PhotonCamera.class, "sPhotonCamera");
        SettingsManager manager = ReflectionHelpers.getField(application, "mSettingsManager");
        manager.set(
                SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_RAWVIDEO_CONTAINER,
                PreferenceKeys.CONTAINER_APV);
        manager.set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_RAWVIDEO_APV_P210_INPUT, false);
        processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        failed = new CountDownLatch(1);
        processor.setFailureHandler(error -> {
            failures.add(error);
            failed.countDown();
        });
    }

    private CameraCharacteristics calibration() {
        CameraCharacteristics chars = mock(CameraCharacteristics.class);
        when(chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)).thenReturn(0);
        when(chars.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL)).thenReturn(1023);
        when(chars.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN))
                .thenReturn(new BlackLevelPattern(new int[]{64, 64, 64, 64}));
        return chars;
    }

    private void start() {
        processor.videoStart(temporary.getRoot().toPath().resolve("VID_apv"), null,
                calibration(), mock(CaptureResult.class), mock(CaptureRequest.class), 0, null);
    }

    private void startP210() {
        Object application = ReflectionHelpers.getStaticField(
                com.particlesdevs.photoncamera.app.PhotonCamera.class, "sPhotonCamera");
        SettingsManager manager = ReflectionHelpers.getField(application, "mSettingsManager");
        manager.set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_RAWVIDEO_APV_P210_INPUT, true);
        start();
    }

    private android.media.Image image(long timestamp) {
        android.media.Image image = mock(android.media.Image.class);
        android.media.Image.Plane plane = mock(android.media.Image.Plane.class);
        when(image.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(image.getWidth()).thenReturn(8);
        when(image.getHeight()).thenReturn(8);
        when(image.getCropRect()).thenReturn(new Rect(0, 0, 8, 8));
        when(image.getTimestamp()).thenReturn(timestamp);
        when(image.getPlanes()).thenReturn(new android.media.Image.Plane[]{plane});
        when(plane.getRowStride()).thenReturn(16);
        when(plane.getPixelStride()).thenReturn(2);
        when(plane.getBuffer()).thenReturn(ByteBuffer.allocateDirect(128));
        return image;
    }

    private CaptureResult result(long timestamp) {
        CaptureResult result = mock(CaptureResult.class);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(timestamp);
        when(result.get(CaptureResult.COLOR_CORRECTION_GAINS))
                .thenReturn(new RggbChannelVector(2, 1, 1, 2));
        when(result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM))
                .thenReturn(new ColorSpaceTransform(new int[]{1, 1, 0, 1, 0, 1,
                        0, 1, 1, 1, 0, 1, 0, 1, 0, 1, 1, 1}));
        return result;
    }

    private void awaitReady() throws Exception {
        assertTrue(constructed.await(2, TimeUnit.SECONDS));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!(Boolean) ReflectionHelpers.getField(processor, "apvReady")) {
            if (System.nanoTime() > deadline) fail("APV writer was not published");
            Thread.yield();
        }
    }

    private void assertClockMetadata(long frames) throws Exception {
        Path output = ReflectionHelpers.getField(processor, "outputFolder");
        JSONObject metadata = new JSONObject(new String(
                Files.readAllBytes(output.resolve("RAW_AV_SYNC.json")), StandardCharsets.UTF_8));
        assertEquals(frames, metadata.getLong("encodedVideoFrames"));
        assertEquals(1000L, metadata.getLong("firstEncodedCameraTimestampNs"));
        assertFalse(metadata.getBoolean("audioVideoSynchronizationQualified"));
        assertFalse(metadata.getBoolean("sharedBootTimeClockAvailable"));
        assertTrue(metadata.getJSONObject("audio").getBoolean("clockPollingEnabled"));
        assertFalse(metadata.getJSONObject("audio").getBoolean("hardwareClockAnchorsAvailable"));
    }

    @Test public void actualSaverRouteBoundsImagesAndDrainsExactResultsOnItsWriter() throws Exception {
        start();
        awaitReady();
        android.media.Image first = image(1000), second = image(2000), excess = image(3000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        processor.videoCaptureResult(result(2000));
        processor.videoCycle(second);
        processor.videoCycle(excess);
        verify(excess).close();
        assertEquals(1, ((java.util.concurrent.atomic.AtomicInteger)
                ReflectionHelpers.getField(processor, "apvQueueFullDrops")).get());
        assertEquals(0, ((java.util.concurrent.atomic.AtomicInteger)
                ReflectionHelpers.getField(processor, "apvNotReadyDrops")).get());
        verify(first, never()).close();
        releaseFrame.countDown();
        processor.videoEnd();
        assertEquals(2, written);
        assertEquals(1, closed);
        verify(first).close();
        verify(second).close();
        assertTrue(failures.isEmpty());
    }

    @Test public void framesQueueBehindEncoderOpeningInsteadOfBecomingNotReadyDrops() throws Exception {
        openingRelease = new CountDownLatch(1);
        start();
        assertTrue(constructed.await(2, TimeUnit.SECONDS));
        android.media.Image first = image(1000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        verify(first, never()).close();
        assertEquals(0, ((AtomicInteger) ReflectionHelpers.getField(
                processor, "apvNotReadyDrops")).get());
        assertEquals(1, ((AtomicInteger) ReflectionHelpers.getField(
                processor, "pendingWrites")).get());
        openingRelease.countDown();
        releaseFrame.countDown();
        verify(first, timeout(2000)).close();
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertEquals(1, submitted);
        processor.videoEnd();
        assertEquals(1, written);
        assertTrue(failures.isEmpty());
    }

    @Test public void p210RetainsOneCompletionWithoutRetainingItsRawImage() throws Exception {
        startP210();
        awaitReady();
        releaseFrame.countDown();
        android.media.Image first = image(1000), second = image(2000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        verify(first, timeout(2000)).close();
        assertEquals(1, submitted);
        assertEquals(0, written);
        assertNotNull(pendingCompletion);
        assertEquals(0L, (long) ReflectionHelpers.getField(processor, "apvEncodedBytes"));
        for (java.lang.reflect.Field field : pendingCompletion.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) continue;
            assertTrue(field.toString(),
                    field.getType().isPrimitive() || field.getType() == RawVideoProcessor.class);
        }
        processor.videoCaptureResult(result(2000));
        processor.videoCycle(second);
        verify(second, timeout(2000)).close();
        assertEquals(2, submitted);
        assertEquals(1, written);
        assertNotNull(pendingCompletion);
        assertEquals(100L, (long) ReflectionHelpers.getField(processor, "apvEncodedBytes"));
        processor.videoEnd();
        assertEquals(2, written);
        assertEquals(1, closed);
        assertNull(pendingCompletion);
        assertTrue(failures.isEmpty());
        assertEquals(200L, (long) ReflectionHelpers.getField(processor, "apvEncodedBytes"));
        assertClockMetadata(2);
        Object application = ReflectionHelpers.getStaticField(
                com.particlesdevs.photoncamera.app.PhotonCamera.class, "sPhotonCamera");
        com.particlesdevs.photoncamera.control.Gyro gyro =
                ReflectionHelpers.getField(application, "mGyro");
        verify(gyro).syncFirstFrame(1000);
        verify(gyro, never()).syncFirstFrame(2000);
    }

    @Test public void p210SinglePendingFrameCompletesDuringRetirement() throws Exception {
        startP210();
        awaitReady();
        releaseFrame.countDown();
        android.media.Image first = image(1000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        verify(first, timeout(2000)).close();
        assertEquals(0, written);
        processor.videoEnd();
        assertEquals(1, submitted);
        assertEquals(1, written);
        assertEquals(1, closed);
        assertNull(pendingCompletion);
        assertTrue(failures.isEmpty());
        assertEquals(100L, (long) ReflectionHelpers.getField(processor, "apvEncodedBytes"));
        assertClockMetadata(1);
    }

    @Test public void p210PendingOutputSurvivesUnmatchedTailCancellation() throws Exception {
        startP210();
        awaitReady();
        releaseFrame.countDown();
        android.media.Image first = image(1000), tail = image(2000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        verify(first, timeout(2000)).close();
        assertEquals(0, written);
        processor.videoCycle(tail);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread retirement = beginRetirement(error);
        retirement.join(2000);
        assertFalse(retirement.isAlive());
        assertNull(error.get());
        assertEquals(1, submitted);
        assertEquals(1, written);
        assertEquals(1, closed);
        assertNull(pendingCompletion);
        assertEquals(1L, (long) ReflectionHelpers.getField(processor, "apvRetirementCancelledFrames"));
        verify(first).close();
        verify(tail).close();
        assertTrue(failures.isEmpty());
        assertEquals(100L, (long) ReflectionHelpers.getField(processor, "apvEncodedBytes"));
        assertClockMetadata(1);
    }

    @Test public void unmatchedCaptureResultFailsInsteadOfUsingRecordingStartFallback() throws Exception {
        start();
        awaitReady();
        releaseFrame.countDown();
        android.media.Image frame = image(1000);
        processor.videoCaptureResult(result(999));
        processor.videoCycle(frame);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(251));
        processor.videoCaptureResult(result(998));
        assertTrue(failed.await(2, TimeUnit.SECONDS));
        assertThrows(IllegalStateException.class, processor::videoEnd);
        assertEquals(0, written);
        assertEquals(1, closed);
        verify(frame).close();
        assertFalse(failures.isEmpty());
    }

    private Thread beginRetirement(AtomicReference<Throwable> error) throws Exception {
        Thread retirement = new Thread(() -> {
            try {
                processor.videoEnd();
            } catch (Throwable failure) {
                error.set(failure);
            }
        });
        retirement.start();
        Object results = ReflectionHelpers.getField(processor, "mcrawResults");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (true) {
            synchronized (results) {
                if ((Boolean) ReflectionHelpers.getField(processor, "mcrawRetiring")) break;
            }
            if (System.nanoTime() > deadline) fail("APV retirement did not enter bounded capture-result drain");
            Thread.yield();
        }
        return retirement;
    }

    @Test public void retirementAcceptsLateExactMetadataForAnAlreadyAdmittedFrame() throws Exception {
        start();
        awaitReady();
        android.media.Image frame = image(1000);
        processor.videoCycle(frame);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread retirement = beginRetirement(error);
        processor.videoCaptureResult(result(2000));
        processor.videoCaptureResult(result(1000));
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        releaseFrame.countDown();
        retirement.join(2000);

        assertFalse(retirement.isAlive());
        assertNull(error.get());
        assertEquals(1, submitted);
        assertEquals(1, written);
        assertEquals(1, closed);
        assertEquals(0L, (long) ReflectionHelpers.getField(processor, "apvRetirementCancelledFrames"));
        assertTrue(failures.isEmpty());
        verify(frame).close();
    }

    @Test public void retirementCancelsUnmatchedTailWithoutEncodingFallbackOrFailingValidFrames() throws Exception {
        start();
        awaitReady();
        android.media.Image first = image(1000), tail = image(2000);
        processor.videoCaptureResult(result(1000));
        processor.videoCycle(first);
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        processor.videoCaptureResult(result(1999));
        processor.videoCycle(tail);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread retirement = beginRetirement(error);
        releaseFrame.countDown();
        retirement.join(2000);
        assertFalse(retirement.isAlive());
        assertNull(error.get());
        assertEquals(1, written);
        assertEquals(1, closed);
        assertEquals(1L, (long) ReflectionHelpers.getField(processor, "apvRetirementCancelledFrames"));
        assertEquals(0, ((AtomicInteger) ReflectionHelpers.getField(processor, "pendingWrites")).get());
        verify(first).close();
        verify(tail).close();
        assertTrue(failures.isEmpty());
    }

    @Test public void retirementCancellationCannotQualifyAnEmptyRecording() throws Exception {
        start();
        awaitReady();
        java.util.concurrent.ExecutorService writer = ReflectionHelpers.getField(processor, "writeExecutor");
        CountDownLatch blocked = new CountDownLatch(1);
        writer.execute(() -> {
            blocked.countDown();
            try {
                if (!releaseFrame.await(2, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("fixture APV queue release deadline");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(error);
            }
        });
        assertTrue(blocked.await(2, TimeUnit.SECONDS));
        android.media.Image tail = image(1000);
        processor.videoCycle(tail);
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread retirement = beginRetirement(error);
        releaseFrame.countDown();
        retirement.join(2000);
        assertFalse(retirement.isAlive());
        assertNotNull(error.get());
        assertEquals(0, written);
        assertEquals(1, closed);
        assertEquals(1L, (long) ReflectionHelpers.getField(processor, "apvRetirementCancelledFrames"));
        verify(tail).close();
        assertFalse(failures.isEmpty());
    }

    @Test public void failedOpeningCannotBecomeSuccessfulEmptyVideo() {
        openingFails = true;
        start();
        assertThrows(IllegalStateException.class, processor::videoEnd);
        assertFalse(failures.isEmpty());
        assertEquals(0, written);
    }

    @After public void drainOwnedApvFixture() {
        try {
            releaseFrame.countDown();
            if (processor != null) {
                try {
                    processor.videoEnd();
                } catch (IllegalStateException expectedFailure) {
                    assertFalse(failures.isEmpty());
                }
            }
        } finally {
            applicationFixture.restoreApplication();
        }
    }
}
