package com.particlesdevs.photoncamera.processing.processor;

import com.particlesdevs.photoncamera.processing.DngCreator;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.RAW16Saver;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.util.McrawWriter;
import com.particlesdevs.photoncamera.util.FlacAudioRecorder;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.render.Parameters;
import com.particlesdevs.photoncamera.capture.RawCaptureOwner;
import com.particlesdevs.photoncamera.control.Gyro;
import android.media.Image;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;

import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.util.ReflectionHelpers;

import java.nio.ByteBuffer;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.file.Paths;
import java.io.IOException;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = android.app.Application.class,
        instrumentedPackages = {"com.particlesdevs.photoncamera.processing", "com.particlesdevs.photoncamera.util"},
        shadows = {RawVideoDrainTest.DngLibraryShadow.class, RawVideoDrainTest.McrawLibraryShadow.class,
                RawVideoDrainTest.AudioLibraryShadow.class})
public class RawVideoDrainTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;

    @Before public void initialisePreferenceBoundary() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                org.robolectric.RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
    }

    @After public void closePreferenceBoundary() {
        preferences.close();
        app.close();
    }

    @Implements(value = DngCreator.class, isInAndroidSdk = false)
    public static class DngLibraryShadow {
        @Implementation protected static void __staticInitializer__() {}
    }

    @Implements(value = McrawWriter.class, isInAndroidSdk = false)
    public static class McrawLibraryShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static int nativeEncode(ByteBuffer plane, int width, int height, int stride,
                boolean raw10, int cropTop, int cropHeight, boolean bin, ByteBuffer slot) {
            if (plane.get(0) == 1) throw new IllegalStateException("fixture encoder failure");
            return 4;
        }
    }

    @Implements(value = FlacAudioRecorder.class, isInAndroidSdk = false)
    public static class AudioLibraryShadow {
        @Implementation protected static void __staticInitializer__() {}
    }

    private Image image(int firstByte) {
        Image image = mock(Image.class);
        Image.Plane plane = mock(Image.Plane.class);
        ByteBuffer data = ByteBuffer.allocateDirect(8);
        data.put(0, (byte) firstByte);
        when(image.getPlanes()).thenReturn(new Image.Plane[]{plane});
        when(plane.getBuffer()).thenReturn(data);
        when(image.getTimestamp()).thenReturn(100L);
        return image;
    }

    private RawVideoProcessor mcraw(McrawWriter writer) {
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        return mcraw(writer, processor);
    }

    private RawVideoProcessor mcraw(McrawWriter writer, RawVideoProcessor processor) {
        ReflectionHelpers.setField(processor, "recordingPrepared", true);
        ReflectionHelpers.setField(processor, "containerMode", PreferenceKeys.CONTAINER_MCRAW);
        ReflectionHelpers.setField(processor, "mcrawWriter", writer);
        Parameters metadata = mock(Parameters.class);
        metadata.exposureTime = 1.0 / 30.0;
        metadata.whitePoint = new float[]{1f, 1f, 1f};
        ReflectionHelpers.setField(processor, "mcrawParameters", metadata);
        ReflectionHelpers.setField(processor, "rawAudioRecorder", mock(FlacAudioRecorder.class));
        ReflectionHelpers.setField(processor, "mcrawFirstFrameCameraTs", 100L);
        ReflectionHelpers.setField(processor, "mcrawCameraTimeOffsetNs", 0L);
        ReflectionHelpers.setField(processor, "writeExecutor", Executors.newSingleThreadExecutor());
        ReflectionHelpers.setField(processor, "mcrawEncodeExecutor", Executors.newFixedThreadPool(2));
        ReflectionHelpers.setField(processor, "mcrawMaxInFlight", 2);
        ReflectionHelpers.setField(processor, "mcrawSlots",
                new ByteBuffer[]{ByteBuffer.allocateDirect(8), ByteBuffer.allocateDirect(8)});
        AtomicInteger state = ReflectionHelpers.getField(processor, "mcrawState");
        state.set(2);
        java.util.Queue<Integer> slots = ReflectionHelpers.getField(processor, "mcrawFreeSlots");
        slots.add(0);
        slots.add(1);
        return processor;
    }

    private void assertFailedDrain(RawVideoProcessor processor, AtomicReference<RuntimeException> failure) {
        try {
            processor.videoEnd();
            fail("worker failure must not become successful retirement");
        } catch (IllegalStateException expected) {
            assertSame(failure.get(), expected);
        }
        assertNotNull(failure.get());
        assertNull(ReflectionHelpers.getField(processor, "writeExecutor"));
        assertNull(ReflectionHelpers.getField(processor, "mcrawEncodeExecutor"));
        AtomicInteger pending = ReflectionHelpers.getField(processor, "pendingWrites");
        assertEquals(0, pending.get());
    }

    private Gyro gyroSamples(RawVideoProcessor processor, long[] timestamps) {
        Gyro gyro = mock(Gyro.class);
        app.when(PhotonCamera::getGyro).thenReturn(gyro);
        float[] x = new float[timestamps.length];
        float[] y = new float[timestamps.length];
        float[] z = new float[timestamps.length];
        for (int i = 0; i < timestamps.length; i++) {
            x[i] = i + 1;
            y[i] = i + 2;
            z[i] = i + 3;
        }
        when(gyro.stopVideoRecordingForContainer())
                .thenReturn(new Gyro.MediaCinemaRawSamples(timestamps, x, y, z, timestamps.length));
        ReflectionHelpers.setField(processor, "gyroStarted", true);
        ReflectionHelpers.setField(processor, "mcrawEncodedFrames", 1L);
        ReflectionHelpers.setField(processor, "mcrawTimestampSource",
                CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
        return gyro;
    }

    @Test public void actualStopWritesBoundedGyroAfterEncodeAndAudioBeforeCloseOnWriterThread() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        Gyro gyro = gyroSamples(processor, new long[]{90, 100, 110, 150, 999});
        when(gyro.stopVideoRecordingForContainer()).thenReturn(new Gyro.MediaCinemaRawSamples(
                new long[]{90, 100, 110, 150, 999},
                new float[]{1, 2, 3, 4, 99}, new float[]{2, 3, 4, 5, 99},
                new float[]{3, 4, 5, 6, 99}, 4));
        AtomicReference<Thread> frameThread = new AtomicReference<>();
        AtomicReference<Thread> gyroThread = new AtomicReference<>();
        doAnswer(call -> { frameThread.set(Thread.currentThread()); return null; })
                .when(writer).writeFrame(any(), anyInt(), anyLong(), anyString());
        doAnswer(call -> { gyroThread.set(Thread.currentThread()); return null; })
                .when(writer).writeGyro(any(), any(), any(), any(), anyInt());
        ReflectionHelpers.setField(processor, "mcrawEncodedFrames", 0L);
        AtomicInteger held = ReflectionHelpers.getField(processor, "mcrawHeldImages");
        held.set(1);
        ReflectionHelpers.callInstanceMethod(processor, "submitMcrawFrame",
                ReflectionHelpers.ClassParameter.from(Image.class, image(0)),
                ReflectionHelpers.ClassParameter.from(int.class, 0));
        ReflectionHelpers.callInstanceMethod(processor, "enqueueMcrawAudio",
                ReflectionHelpers.ClassParameter.from(long.class, 110L),
                ReflectionHelpers.ClassParameter.from(short[].class, new short[]{1, 2}),
                ReflectionHelpers.ClassParameter.from(int.class, 2));
        processor.videoEnd();

        verify(gyro).stopVideoRecordingForContainer();
        InOrder order = inOrder(writer);
        // Audio can drain just before the frame write; both precede the gyro/footer.
        order.verify(writer).writeFrame(any(), eq(4), eq(0L), anyString());
        order.verify(writer).writeGyro(aryEq(new long[]{0, 10, 50}),
                aryEq(new float[]{2, 3, 4}), aryEq(new float[]{3, 4, 5}),
                aryEq(new float[]{4, 5, 6}), eq(3));
        order.verify(writer).close();
        verify(writer).writeAudio(any(), eq(10L));
        InOrder audioOrder = inOrder(writer);
        audioOrder.verify(writer).writeAudio(any(), eq(10L));
        audioOrder.verify(writer).writeGyro(any(), any(), any(), any(), eq(3));
        audioOrder.verify(writer).close();
        assertSame(frameThread.get(), gyroThread.get());
        assertNotSame(Thread.currentThread(), gyroThread.get());
        assertNull(ReflectionHelpers.getField(processor, "writeExecutor"));
        processor.videoEnd();
        verify(writer, times(1)).writeGyro(any(), any(), any(), any(), anyInt());
        verify(writer, times(1)).close();
    }

    @Test public void zeroGyroSamplesDoNotCreateAFakeBlockAndStillClose() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        gyroSamples(processor, new long[0]);
        processor.videoEnd();
        verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
        verify(writer).close();
    }

    @Test public void longUptimeGyroUsesExactSameFirstFrameOriginWithoutMutatingStoppedSamples() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        long origin = 9_000_000_000_000_000L;
        long[] times = {origin - 1, origin, origin + 123456789};
        gyroSamples(processor, times);
        ReflectionHelpers.setField(processor, "mcrawFirstFrameCameraTs", origin);
        processor.videoEnd();
        verify(writer).writeGyro(aryEq(new long[]{0, 123456789}),
                aryEq(new float[]{2, 3}), aryEq(new float[]{3, 4}),
                aryEq(new float[]{4, 5}), eq(2));
        assertArrayEquals(new long[]{origin - 1, origin, origin + 123456789}, times);
        verify(writer).close();
    }

    @Test public void noRecordedFrameCannotProduceGyroOnlyContainerSuccess() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        gyroSamples(processor, new long[]{100, 110});
        ReflectionHelpers.setField(processor, "mcrawEncodedFrames", 0L);
        processor.videoEnd();
        verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
        verify(writer).close();
    }

    @Test public void unknownCameraClockCannotBePresentedAsAlignedGyro() throws Exception {
        for (Integer source : new Integer[]{null, CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_UNKNOWN}) {
            McrawWriter writer = mock(McrawWriter.class);
            RawVideoProcessor processor = mcraw(writer);
            gyroSamples(processor, new long[]{100, 110});
            ReflectionHelpers.setField(processor, "mcrawTimestampSource", source);
            processor.videoEnd();
            verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
            verify(writer).close();
        }
    }

    @Test public void missingFrameOriginOrOnlyPrerollCannotFabricateGyroTimeline() throws Exception {
        for (long origin : new long[]{Long.MIN_VALUE, 200}) {
            McrawWriter writer = mock(McrawWriter.class);
            RawVideoProcessor processor = mcraw(writer);
            gyroSamples(processor, new long[]{100, 110});
            ReflectionHelpers.setField(processor, "mcrawFirstFrameCameraTs", origin);
            processor.videoEnd();
            verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
            verify(writer).close();
        }
    }

    @Test public void gyroWriteFailureSurfacesAfterClosingAndDrainingOwnedExecutors() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        gyroSamples(processor, new long[]{100, 110});
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        doThrow(new IOException("fixture gyro disk failure"))
                .when(writer).writeGyro(any(), any(), any(), any(), anyInt());
        assertFailedDrain(processor, failure);
        assertEquals("RAW container gyro write failed", failure.get().getMessage());
        verify(writer).close();
    }

    @Test public void malformedGyroSamplesFailExplicitlyAndStillClose() throws Exception {
        for (long[] times : new long[][]{new long[]{110, 100}, new long[]{100, 100}}) {
            McrawWriter writer = mock(McrawWriter.class);
            RawVideoProcessor processor = mcraw(writer);
            gyroSamples(processor, times);
            AtomicReference<RuntimeException> failure = new AtomicReference<>();
            processor.setFailureHandler(failure::set);
            assertFailedDrain(processor, failure);
            verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
            verify(writer).close();
        }
    }

    @Test public void invalidGyroBoundsAndNonFiniteDataFailWithoutWritingAFakeBlock() throws Exception {
        Gyro.MediaCinemaRawSamples[] invalid = {
                new Gyro.MediaCinemaRawSamples(new long[]{100}, new float[1], new float[1], new float[1], 2),
                new Gyro.MediaCinemaRawSamples(new long[]{100}, null, new float[1], new float[1], 1),
                new Gyro.MediaCinemaRawSamples(new long[]{100}, new float[]{Float.NaN},
                        new float[1], new float[1], 1),
        };
        for (Gyro.MediaCinemaRawSamples samples : invalid) {
            McrawWriter writer = mock(McrawWriter.class);
            RawVideoProcessor processor = mcraw(writer);
            Gyro gyro = gyroSamples(processor, new long[]{100});
            when(gyro.stopVideoRecordingForContainer()).thenReturn(samples);
            AtomicReference<RuntimeException> failure = new AtomicReference<>();
            processor.setFailureHandler(failure::set);
            assertFailedDrain(processor, failure);
            verify(writer, never()).writeGyro(any(), any(), any(), any(), anyInt());
            verify(writer).close();
        }
    }

    @Test public void actualDngWriterFailureDrainsRemainingAdmittedFramesBeforeFailedRetirement() throws Exception {
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        DngCreator dng = mock(DngCreator.class);
        ReflectionHelpers.setField(processor, "recordingPrepared", true);
        ReflectionHelpers.setField(processor, "fillParams", true);
        ReflectionHelpers.setField(processor, "isRecording", true);
        ReflectionHelpers.setField(processor, "writeBufferSize", 2);
        ReflectionHelpers.setField(processor, "outputFolder", Paths.get("fixture-raw-output"));
        ReflectionHelpers.setField(processor, "dngCreator", dng);
        ReflectionHelpers.setField(processor, "dngBuffers", new ByteBuffer[]{ByteBuffer.allocateDirect(8), null});
        ReflectionHelpers.setField(processor, "rawBuffers",
                new ByteBuffer[]{ByteBuffer.allocateDirect(8), ByteBuffer.allocateDirect(8)});
        ReflectionHelpers.setField(processor, "writeExecutor", Executors.newSingleThreadExecutor());
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        AtomicInteger attempted = new AtomicInteger();
        doAnswer(call -> {
            if (attempted.incrementAndGet() == 1) throw new IllegalStateException("fixture disk failure");
            return null;
        }).when(dng).writeFile(nullable(ByteBuffer.class), any(), anyString(), anyInt());
        Image first = image(0), second = image(0);
        processor.videoCycle(first);
        processor.videoCycle(second);
        assertFailedDrain(processor, failure);
        assertEquals(2, attempted.get());
        verify(first).close();
        verify(second).close();
        verify(dng).close();
    }

    @Test public void actualEncodeFutureFailureStillWritesTheNextAdmittedFrame() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        Image first = image(1), second = image(0);
        processor.videoCycle(first);
        processor.videoCycle(second);
        assertFailedDrain(processor, failure);
        verify(writer).writeFrame(any(), eq(4), anyLong(), anyString());
        verify(writer).close();
        verify(first).close();
        verify(second).close();
    }

    @Test public void actualContainerFrameFailureDoesNotCancelTheNextQueuedFrame() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        when(writer.writeFrame(any(), anyInt(), anyLong(), anyString()))
                .thenThrow(new IOException("fixture disk failure")).thenReturn(4);
        RawVideoProcessor processor = mcraw(writer);
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        processor.videoCycle(image(0));
        processor.videoCycle(image(0));
        assertFailedDrain(processor, failure);
        verify(writer, times(2)).writeFrame(any(), anyInt(), anyLong(), anyString());
        verify(writer).close();
    }

    @Test public void actualWorkerFailureLeavesProcessLeaseFailedAfterAllAdmittedWritesDrain() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        CountDownLatch release = new CountDownLatch(1), failed = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        when(writer.writeFrame(any(), anyInt(), anyLong(), anyString())).thenAnswer(call -> {
            if (writes.incrementAndGet() == 1) {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture writes not released");
                throw new IOException("fixture disk failure");
            }
            return 4;
        });
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> failed.countDown());
        assertNotNull(owner);
        Object reader = new Object();
        AtomicInteger closes = new AtomicInteger();
        assertTrue(owner.bind(reader, processor::videoEnd));
        assertTrue(owner.deferReaderClose(reader, closes::incrementAndGet));
        processor.setFailureHandler(error -> owner.retire());
        try {
            processor.videoCycle(image(0));
            processor.videoCycle(image(0));
            release.countDown();
            assertTrue(failed.await(5, TimeUnit.SECONDS));
            assertEquals(2, writes.get());
            assertEquals(RawCaptureOwner.State.FAILED, owner.state());
            assertTrue(RawCaptureOwner.busy());
            assertEquals(0, closes.get());
            assertNull(RawCaptureOwner.acquire(error -> fail("failed owner borrowed")));
            verify(writer).close();
        } finally {
            release.countDown();
            ReflectionHelpers.setStaticField(RawCaptureOwner.class, "current", null);
        }
    }

    @Test public void actualQueuedAudioFailureDrainsFollowingAudioAndVideoBeforeFailedRetirement() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        doThrow(new IOException("fixture audio write failure")).doNothing()
                .when(writer).writeAudio(any(), anyLong());
        RawVideoProcessor processor = mcraw(writer);
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        for (long timestamp : new long[]{200L, 300L}) {
            ReflectionHelpers.callInstanceMethod(processor, "enqueueMcrawAudio",
                    ReflectionHelpers.ClassParameter.from(long.class, timestamp),
                    ReflectionHelpers.ClassParameter.from(short[].class, new short[]{0, 0}),
                    ReflectionHelpers.ClassParameter.from(int.class, 2));
        }
        processor.videoCycle(image(0));
        assertFailedDrain(processor, failure);
        verify(writer, times(2)).writeAudio(any(), anyLong());
        verify(writer).writeFrame(any(), anyInt(), anyLong(), anyString());
        verify(writer).close();
    }

    @Test public void failedAudioStopStillDrainsTheActualOrderedFrameQueue() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        FlacAudioRecorder audio = ReflectionHelpers.getField(processor, "rawAudioRecorder");
        doThrow(new IllegalStateException("fixture audio reader failed")).when(audio).stop();
        AtomicReference<RuntimeException> failure = new AtomicReference<>();
        processor.setFailureHandler(failure::set);
        processor.videoCycle(image(0));
        assertFailedDrain(processor, failure);
        verify(writer).writeFrame(any(), anyInt(), anyLong(), anyString());
        verify(writer).close();
    }

    @Test public void saverMatchesMetadataArrivingAfterEncodingInsteadOfUsingStartupSnapshot() throws Exception {
        RAW16Saver saver = new RAW16Saver(mock(ProcessingEventsListener.class));
        ReflectionHelpers.callInstanceMethod(saver, "prepareContinuous",
                ReflectionHelpers.ClassParameter.from(CameraMode.class, CameraMode.RAWVIDEO));
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer, ReflectionHelpers.getField(saver, "mRawVideoProcessor"));
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        CaptureResult startup = mock(CaptureResult.class), exact = mock(CaptureResult.class);
        CaptureResult unrelated = mock(CaptureResult.class);
        when(startup.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(50L);
        when(startup.get(CaptureResult.SENSOR_SENSITIVITY)).thenReturn(100);
        ReflectionHelpers.setField(processor, "captureResult", startup);
        when(exact.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        when(exact.get(CaptureResult.SENSOR_EXPOSURE_TIME)).thenReturn(22_000_000L);
        when(exact.get(CaptureResult.SENSOR_SENSITIVITY)).thenReturn(400);
        when(unrelated.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(200L);
        saver.videoCaptureResult(unrelated);
        when(exact.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)).thenReturn(
                new android.util.Rational[]{new android.util.Rational(1, 2),
                        new android.util.Rational(1, 1), new android.util.Rational(3, 2)});
        ExecutorService executor = ReflectionHelpers.getField(processor, "writeExecutor");
        Thread orderedWriter = executor.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
        Image frameImage = image(0);
        try {
            saver.addImage(frameImage);
            awaitMetadataWait(orderedWriter);
            saver.videoCaptureResult(exact);
        } finally {
            saver.processEnd();
        }
        org.mockito.ArgumentCaptor<String> metadata = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(writer).writeFrame(any(), eq(4), eq(0L), metadata.capture());
        org.json.JSONObject frame = new org.json.JSONObject(metadata.getValue());
        assertTrue(frame.getBoolean("metadataMatched"));
        assertEquals("capture_result", frame.getString("metadataSource"));
        assertEquals("0", frame.getString("metadataTimestamp"));
        assertEquals(22_000_000L, frame.getLong("exposureTime"));
        assertEquals(400, frame.getInt("iso"));
        assertEquals(.5, frame.getJSONArray("asShotNeutral").getDouble(0), 0);
        assertEquals(1.5, frame.getJSONArray("asShotNeutral").getDouble(2), 0);
        verify(frameImage).close();
        verify(writer).close();
    }

    @Test public void retirementRetainsTheBoundedWaitAndKeepsMissingMetadataExplicit() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        CaptureResult startup = mock(CaptureResult.class);
        when(startup.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(50L);
        ReflectionHelpers.setField(processor, "captureResult", startup);
        ExecutorService executor = ReflectionHelpers.getField(processor, "writeExecutor");
        Thread orderedWriter = executor.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
        Image frameImage = image(0);
        try {
            processor.videoCycle(frameImage);
            awaitMetadataWait(orderedWriter);
        } finally {
            processor.videoEnd();
        }
        org.mockito.ArgumentCaptor<String> metadata = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(writer).writeFrame(any(), eq(4), eq(0L), metadata.capture());
        org.json.JSONObject frame = new org.json.JSONObject(metadata.getValue());
        assertFalse(frame.getBoolean("metadataMatched"));
        assertEquals("recording_parameters", frame.getString("metadataSource"));
        assertEquals("", frame.getString("metadataTimestamp"));
        assertTrue(executor.isTerminated());
        AtomicInteger pending = ReflectionHelpers.getField(processor, "pendingWrites");
        assertEquals(0, pending.get());
        verify(frameImage).close();
        verify(writer).close();
    }

    private void awaitMetadataWait(Thread orderedWriter) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (orderedWriter.isAlive() && orderedWriter.getState() != Thread.State.TIMED_WAITING
                && System.nanoTime() < deadline) Thread.yield();
        assertEquals("Ordered writer must wait for the late sensor result",
                Thread.State.TIMED_WAITING, orderedWriter.getState());
    }

    @Test public void queuedFramesExpireFromAdmissionWithoutSerializingAFullWaitForEachFrame() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        ByteBuffer[] buffers = new ByteBuffer[6];
        java.util.Queue<Integer> slots = ReflectionHelpers.getField(processor, "mcrawFreeSlots");
        slots.clear();
        Image[] images = new Image[6];
        for (int i = 0; i < buffers.length; i++) {
            buffers[i] = ByteBuffer.allocateDirect(8);
            slots.add(i);
            images[i] = image(0);
            when(images[i].getTimestamp()).thenReturn(100L + i * 33_333_333L);
        }
        ReflectionHelpers.setField(processor, "mcrawSlots", buffers);
        CountDownLatch written = new CountDownLatch(images.length);
        doAnswer(call -> { written.countDown(); return null; })
                .when(writer).writeFrame(any(), anyInt(), anyLong(), anyString());
        AtomicInteger held = ReflectionHelpers.getField(processor, "mcrawHeldImages");
        try {
            for (Image image : images) {
                processor.videoCycle(image);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (held.get() != 0 && System.nanoTime() < deadline) Thread.yield();
                assertEquals(0, held.get());
            }
            // Worker waits do not advance Robolectric's paused monotonic clock.
            org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(251));
            CaptureResult unrelated = mock(CaptureResult.class);
            when(unrelated.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(Long.MAX_VALUE);
            processor.videoCaptureResult(unrelated);
            assertTrue("Queued frames must not each start another 250ms metadata wait",
                    written.await(1, TimeUnit.SECONDS));
        } finally {
            processor.videoEnd();
        }
        org.mockito.ArgumentCaptor<String> metadata = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(writer, times(images.length)).writeFrame(any(), eq(4), anyLong(), metadata.capture());
        for (String value : metadata.getAllValues()) {
            org.json.JSONObject frame = new org.json.JSONObject(value);
            assertFalse(frame.getBoolean("metadataMatched"));
            assertEquals("recording_parameters", frame.getString("metadataSource"));
            assertEquals("", frame.getString("metadataTimestamp"));
        }
        for (Image image : images) verify(image).close();
        verify(writer).close();
    }

    @Test public void lateCaptureResultCannotAppendAfterMetadataRetirement() throws Exception {
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        CaptureResult initial = mock(CaptureResult.class), late = mock(CaptureResult.class);
        when(initial.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        processor.videoCaptureResult(initial);
        java.util.Map<Long, CaptureResult> results = ReflectionHelpers.getField(processor, "mcrawResults");
        assertEquals(1, results.size());
        CountDownLatch arrived = new CountDownLatch(1), release = new CountDownLatch(1);
        when(late.get(CaptureResult.SENSOR_TIMESTAMP)).thenAnswer(call -> {
            arrived.countDown();
            if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture late result not released");
            return 200L;
        });
        Thread callback = new Thread(() -> processor.videoCaptureResult(late));
        callback.start();
        try {
            assertTrue(arrived.await(5, TimeUnit.SECONDS));
            processor.videoEnd();
        } finally {
            release.countDown();
            callback.join(5000);
        }
        assertFalse(callback.isAlive());
        synchronized (results) {
            assertTrue(results.isEmpty());
        }
        processor.videoCaptureResult(initial);
        assertTrue(results.isEmpty());
    }

    @Test public void queuedFrameRetainsExactSensorMetadataAcrossRetirementWhileLateResultsAreRejected() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        CaptureResult exact = mock(CaptureResult.class), late = mock(CaptureResult.class);
        when(exact.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        when(exact.get(CaptureResult.SENSOR_EXPOSURE_TIME)).thenReturn(22_000_000L);
        when(exact.get(CaptureResult.SENSOR_SENSITIVITY)).thenReturn(400);
        when(exact.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)).thenReturn(
                new android.util.Rational[]{new android.util.Rational(1, 2),
                        new android.util.Rational(1, 1), new android.util.Rational(3, 2)});
        when(late.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(200L);
        processor.videoCaptureResult(exact);
        CountDownLatch blocked = new CountDownLatch(1), release = new CountDownLatch(1);
        CountDownLatch admissionClosed = new CountDownLatch(1);
        ExecutorService executor = ReflectionHelpers.getField(processor, "writeExecutor");
        executor.execute(() -> {
            blocked.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture writer not released");
            } catch (InterruptedException error) {
                throw new AssertionError(error);
            }
        });
        FlacAudioRecorder audio = ReflectionHelpers.getField(processor, "rawAudioRecorder");
        doAnswer(call -> { admissionClosed.countDown(); return null; }).when(audio).stop();
        assertTrue(blocked.await(5, TimeUnit.SECONDS));
        processor.videoCycle(image(0));
        AtomicReference<Throwable> failed = new AtomicReference<>();
        Thread end = new Thread(() -> {
            try {
                processor.videoEnd();
            } catch (Throwable error) {
                failed.set(error);
            }
        });
        end.start();
        try {
            assertTrue(admissionClosed.await(5, TimeUnit.SECONDS));
            assertTrue((Boolean) ReflectionHelpers.getField(processor, "mcrawRetiring"));
            java.util.Set<Long> pending = ReflectionHelpers.getField(
                    processor, "mcrawPendingMetadataTimestamps");
            synchronized (ReflectionHelpers.getField(processor, "mcrawResults")) {
                assertTrue(pending.contains(100L));
            }
            processor.videoCaptureResult(late);
            java.util.Map<Long, CaptureResult> results = ReflectionHelpers.getField(processor, "mcrawResults");
            synchronized (results) {
                assertEquals(1, results.size());
                assertSame(exact, results.get(100L));
                assertFalse(results.containsKey(200L));
            }
        } finally {
            release.countDown();
            end.join(5000);
        }
        assertFalse(end.isAlive());
        assertNull(failed.get());
        org.mockito.ArgumentCaptor<String> metadata = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(writer).writeFrame(any(), eq(4), eq(0L), metadata.capture());
        org.json.JSONObject frame = new org.json.JSONObject(metadata.getValue());
        assertTrue(frame.getBoolean("metadataMatched"));
        assertEquals("capture_result", frame.getString("metadataSource"));
        assertEquals("0", frame.getString("metadataTimestamp"));
        assertEquals(22_000_000L, frame.getLong("exposureTime"));
        assertEquals(400, frame.getInt("iso"));
        assertEquals(.5, frame.getJSONArray("asShotNeutral").getDouble(0), 0);
        assertEquals(1.5, frame.getJSONArray("asShotNeutral").getDouble(2), 0);
        java.util.Map<Long, CaptureResult> results = ReflectionHelpers.getField(processor, "mcrawResults");
        synchronized (results) {
            assertTrue(results.isEmpty());
        }
        verify(writer).close();
    }

    @Test public void retirementAdmitsTheFinalExactResultOnlyUntilOwnedWriterDrainCompletes() throws Exception {
        McrawWriter writer = mock(McrawWriter.class);
        RawVideoProcessor processor = mcraw(writer);
        ReflectionHelpers.setField(processor, "mcrawAcceptingResults", true);
        CaptureResult exact = mock(CaptureResult.class);
        when(exact.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        when(exact.get(CaptureResult.SENSOR_EXPOSURE_TIME)).thenReturn(22_000_000L);
        when(exact.get(CaptureResult.SENSOR_SENSITIVITY)).thenReturn(400);
        Image finalImage = image(0);
        ExecutorService executor = ReflectionHelpers.getField(processor, "writeExecutor");
        Thread orderedWriter = executor.submit(Thread::currentThread).get(5, TimeUnit.SECONDS);
        AtomicReference<Throwable> failed = new AtomicReference<>();
        try {
            processor.videoCycle(finalImage);
            awaitMetadataWait(orderedWriter);
            Thread end = new Thread(() -> {
                try {
                    processor.videoEnd();
                } catch (Throwable error) {
                    failed.set(error);
                }
            });
            end.start();
            try {
                synchronized (ReflectionHelpers.getField(processor, "mcrawResults")) {
                    assertTrue((Boolean) ReflectionHelpers.getField(
                            processor, "mcrawAcceptingResults"));
                }
                processor.videoCaptureResult(exact);
            } finally {
                end.join(5000);
            }
            assertFalse(end.isAlive());
            assertNull(failed.get());
            org.mockito.ArgumentCaptor<String> metadata =
                    org.mockito.ArgumentCaptor.forClass(String.class);
            verify(writer).writeFrame(any(), eq(4), eq(0L), metadata.capture());
            org.json.JSONObject frame = new org.json.JSONObject(metadata.getValue());
            assertTrue(frame.getBoolean("metadataMatched"));
            assertEquals("capture_result", frame.getString("metadataSource"));
            assertEquals("0", frame.getString("metadataTimestamp"));
            assertEquals(22_000_000L, frame.getLong("exposureTime"));
            assertEquals(400, frame.getInt("iso"));
            assertFalse((Boolean) ReflectionHelpers.getField(
                    processor, "mcrawAcceptingResults"));
            verify(writer).close();
            verify(finalImage).close();
        } finally {
            processor.videoEnd();
        }
    }

    @Test public void asynchronousBackendFailureReachesTheBoundOwnerAndCannotBecomeSuccessfulDrain() {
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        java.util.concurrent.atomic.AtomicReference<RuntimeException> observed = new java.util.concurrent.atomic.AtomicReference<>();
        processor.setFailureHandler(observed::set);
        try (MockedStatic<Log> log = mockStatic(Log.class)) {
            ReflectionHelpers.callInstanceMethod(processor, "recordingFailed",
                    ReflectionHelpers.ClassParameter.from(String.class, "container open rejected"),
                    ReflectionHelpers.ClassParameter.from(Throwable.class, new IllegalStateException("storage unavailable")));
            assertNotNull(observed.get());
            try {
                processor.videoEnd();
                fail("failed backend must not become successful retirement");
            } catch (IllegalStateException expected) {
                assertSame(observed.get(), expected);
            }
        }
    }
    @Test public void timeoutAndInterruptionAreNotExecutorRetirement() throws Exception {
        ExecutorService executor = mock(ExecutorService.class);
        when(executor.awaitTermination(5, TimeUnit.SECONDS))
                .thenReturn(false).thenThrow(new InterruptedException("fixture interrupt")).thenReturn(true);
        try (MockedStatic<Log> log = mockStatic(Log.class)) {
            RawVideoProcessor.awaitDrain(executor);
            verify(executor).shutdown();
            verify(executor, times(3)).awaitTermination(5, TimeUnit.SECONDS);
            verify(executor, never()).shutdownNow();
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test public void realVideoEndPreservesDngBuffersUntilBothExecutorsActuallyRetire() throws Exception {
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        ExecutorService encode = mock(ExecutorService.class), writer = mock(ExecutorService.class);
        DngCreator dng = mock(DngCreator.class);
        ByteBuffer[] buffers = {ByteBuffer.allocateDirect(8)};
        ReflectionHelpers.setField(processor, "mcrawEncodeExecutor", encode);
        ReflectionHelpers.setField(processor, "writeExecutor", writer);
        ReflectionHelpers.setField(processor, "dngCreator", dng);
        ReflectionHelpers.setField(processor, "dngBuffers", buffers);
        when(encode.awaitTermination(5, TimeUnit.SECONDS)).thenAnswer(call -> {
            assertSame(buffers, ReflectionHelpers.getField(processor, "dngBuffers"));
            verifyNoInteractions(dng);
            return true;
        });
        when(writer.awaitTermination(5, TimeUnit.SECONDS)).thenAnswer(call -> {
            assertSame(buffers, ReflectionHelpers.getField(processor, "dngBuffers"));
            verifyNoInteractions(dng);
            return false;
        }).thenReturn(true);
        try (MockedStatic<Log> log = mockStatic(Log.class)) {
            processor.videoEnd();
        }
        InOrder order = inOrder(encode, writer, dng);
        order.verify(encode).shutdown();
        order.verify(encode).awaitTermination(5, TimeUnit.SECONDS);
        order.verify(writer).shutdown();
        order.verify(writer, times(2)).awaitTermination(5, TimeUnit.SECONDS);
        order.verify(dng).closeArchive();
        order.verify(dng).releaseDngBuffer(buffers[0]);
        order.verify(dng).close();
        assertNull(ReflectionHelpers.getField(processor, "dngBuffers"));
        assertNull(ReflectionHelpers.getField(processor, "writeExecutor"));
        verify(encode, never()).shutdownNow();
        verify(writer, never()).shutdownNow();
    }
}
