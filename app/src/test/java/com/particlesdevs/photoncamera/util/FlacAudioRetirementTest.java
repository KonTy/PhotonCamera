package com.particlesdevs.photoncamera.util;

import android.media.AudioRecord;
import android.media.AudioTimestamp;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadow.api.Shadow;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = android.app.Application.class,
        instrumentedPackages = "com.particlesdevs.photoncamera.util",
        shadows = FlacAudioRetirementTest.LibraryShadow.class)
public class FlacAudioRetirementTest {
    @Implements(value = FlacAudioRecorder.class, isInAndroidSdk = false)
    public static class LibraryShadow {
        final AtomicInteger closes = new AtomicInteger();
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected void nativeClose(long context) { closes.incrementAndGet(); }
        @Implementation protected void nativeWriteFrame(long context, short[] samples, int frames, int channels) {
            throw new IllegalStateException("fixture native audio encoding failure");
        }
    }

    private void failedReader(boolean nativeEncoder, boolean readError) throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        LibraryShadow boundary = Shadow.extract(recorder);
        AudioRecord audio = mock(AudioRecord.class);
        when(audio.read(any(short[].class), anyInt(), anyInt())).thenReturn(readError ? -6 : 4);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "recording", true);
        ReflectionHelpers.setField(recorder, "nativeCtx", nativeEncoder ? 7L : 0L);
        ReflectionHelpers.setField(recorder, "pcmSink", (FlacAudioRecorder.PcmSink) (timestamp, samples, channels) -> {
            throw new IllegalStateException("fixture PCM sink failure");
        });
        Thread reader = new Thread(() -> ReflectionHelpers.callInstanceMethod(recorder, "recordLoop"));
        ReflectionHelpers.setField(recorder, "recordThread", reader);
        reader.start();
        reader.join(5000);
        assertFalse(reader.isAlive());
        try {
            recorder.stop();
            fail("failed audio reader cannot retire successfully");
        } catch (IllegalStateException expected) {
            assertNotNull(expected.getCause());
        }
        verify(audio).release();
        assertEquals(nativeEncoder ? 1 : 0, boundary.closes.get());
        assertNull(ReflectionHelpers.getField(recorder, "recordThread"));
    }

    @Test public void actualNativeAudioWorkerFailureIsReportedByStopAfterRelease() throws Exception {
        failedReader(true, false);
    }

    @Test public void actualPcmSinkWorkerFailureIsReportedByStopAfterRelease() throws Exception {
        failedReader(false, false);
    }

    @Test public void actualAudioReadErrorIsReportedInsteadOfSuccessfulStop() throws Exception {
        failedReader(false, true);
    }

    @Test public void actualStopNeverClosesNativeEncoderOrAudioRecordWhileReaderStillRuns() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        LibraryShadow nativeBoundary = Shadow.extract(recorder);
        AudioRecord audio = mock(AudioRecord.class);
        CountDownLatch reading = new CountDownLatch(1), stopRequested = new CountDownLatch(1);
        CountDownLatch finishRead = new CountDownLatch(1);
        Thread reader = new Thread(() -> {
            reading.countDown();
            try {
                if (!finishRead.await(5, TimeUnit.SECONDS)) throw new AssertionError("fixture reader not released");
            } catch (InterruptedException error) {
                throw new AssertionError(error);
            }
        });
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "recordThread", reader);
        ReflectionHelpers.setField(recorder, "nativeCtx", 7L);
        ReflectionHelpers.setField(recorder, "recording", true);
        doAnswer(call -> { stopRequested.countDown(); return null; }).when(audio).stop();
        reader.start();
        assertTrue(reading.await(5, TimeUnit.SECONDS));
        Thread stop = new Thread(recorder::stop);
        stop.start();
        try {
            assertTrue(stopRequested.await(5, TimeUnit.SECONDS));
            stop.interrupt();
            assertTrue(reader.isAlive());
            assertEquals(0, nativeBoundary.closes.get());
            verify(audio, never()).release();
        } finally {
            finishRead.countDown();
            reader.join(5000);
            stop.join(5000);
        }
        assertFalse(reader.isAlive());
        assertFalse(stop.isAlive());
        verify(audio).release();
        assertEquals(1, nativeBoundary.closes.get());
        assertNull(ReflectionHelpers.getField(recorder, "recordThread"));
        assertEquals(0L, (long) ReflectionHelpers.getField(recorder, "nativeCtx"));
    }

    @Test public void fileSampleZeroIsVerifiedOnlyFromSuccessfulPreReadClockAnchor() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        ReflectionHelpers.setField(recorder, "pcmFramesWritten", 0L);
        doAnswer(call -> {
            AudioTimestamp timestamp = call.getArgument(0);
            timestamp.framePosition = 0;
            timestamp.nanoTime = 123_456_789L;
            return AudioRecord.SUCCESS;
        }).when(audio).getTimestamp(any(AudioTimestamp.class), anyInt());
        ReflectionHelpers.callInstanceMethod(recorder, "captureFileSampleZeroClock");
        ReflectionHelpers.setField(recorder, "pcmFramesWritten", 1L);
        org.json.JSONObject metadata = recorder.getClockMetadata();
        assertTrue(metadata.getBoolean("fileSampleZeroMappingVerified"));
        assertEquals(0L, metadata.getLong("fileSampleZeroFramePosition"));
        assertEquals(123_456_789L, metadata.getLong("fileSampleZeroBootTimeNs"));
    }

    @Test public void missingOrNonZeroPreReadAnchorCannotQualifyFileSampleZero() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        ReflectionHelpers.setField(recorder, "pcmFramesWritten", 0L);
        doAnswer(call -> {
            AudioTimestamp timestamp = call.getArgument(0);
            timestamp.framePosition = 24;
            timestamp.nanoTime = 123_456_789L;
            return AudioRecord.SUCCESS;
        }).when(audio).getTimestamp(any(AudioTimestamp.class), anyInt());
        ReflectionHelpers.callInstanceMethod(recorder, "captureFileSampleZeroClock");
        assertFalse(recorder.getClockMetadata().getBoolean("fileSampleZeroMappingVerified"));
    }

    @Test public void preReadClockFailureLeavesAudioRecordingStartUnqualified() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        when(audio.getTimestamp(any(AudioTimestamp.class), anyInt()))
                .thenThrow(new IllegalStateException("fixture timestamp rejection"));

        ReflectionHelpers.callInstanceMethod(recorder, "captureFileSampleZeroClock");
        org.json.JSONObject metadata = recorder.getClockMetadata();
        assertFalse(metadata.getBoolean("fileSampleZeroMappingVerified"));
        assertEquals(1, metadata.getInt("clockPolls"));
        assertEquals(1, metadata.getInt("unavailableClockPolls"));
    }

    @Test public void postWriteClockFailureDoesNotFailCompletedAudio() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        ReflectionHelpers.setField(recorder, "pcmFramesWritten", 48L);
        when(audio.getTimestamp(any(AudioTimestamp.class), anyInt()))
                .thenThrow(new IllegalStateException("fixture polling rejection"));

        ReflectionHelpers.callInstanceMethod(recorder, "captureClock",
                ReflectionHelpers.ClassParameter.from(AudioTimestamp.class, new AudioTimestamp()));
        org.json.JSONObject metadata = recorder.getClockMetadata();
        assertFalse(metadata.getBoolean("recordingFailed"));
        assertFalse(metadata.getBoolean("hardwareClockAnchorsAvailable"));
        assertEquals(48L, metadata.getLong("pcmFramesWritten"));
        assertEquals(1, metadata.getInt("clockPolls"));
        assertEquals(1, metadata.getInt("unavailableClockPolls"));
    }

    @Test public void workerFailureAndNewStartCannotRetainAStaleSampleZeroClaim() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        doAnswer(call -> {
            AudioTimestamp timestamp = call.getArgument(0);
            timestamp.framePosition = 0;
            timestamp.nanoTime = 123_456_789L;
            return AudioRecord.SUCCESS;
        }).when(audio).getTimestamp(any(AudioTimestamp.class), anyInt());
        ReflectionHelpers.callInstanceMethod(recorder, "captureFileSampleZeroClock");
        @SuppressWarnings("unchecked")
        java.util.concurrent.atomic.AtomicReference<RuntimeException> failure =
                ReflectionHelpers.getField(recorder, "workerFailure");
        ReflectionHelpers.setField(recorder, "pcmFramesWritten", 1L);
        failure.set(new IllegalStateException("fixture worker failure"));
        assertFalse(recorder.getClockMetadata().getBoolean("fileSampleZeroMappingVerified"));

        ReflectionHelpers.callInstanceMethod(recorder, "resetClock",
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
        assertNull(failure.get());
        assertFalse(recorder.getClockMetadata().getBoolean("fileSampleZeroMappingVerified"));
    }

    @Test public void successfulPreReadCannotQualifyANonexistentFileSample() throws Exception {
        FlacAudioRecorder recorder = new FlacAudioRecorder();
        AudioRecord audio = mock(AudioRecord.class);
        ReflectionHelpers.setField(recorder, "audioRecord", audio);
        ReflectionHelpers.setField(recorder, "captureClock", true);
        doAnswer(call -> {
            AudioTimestamp timestamp = call.getArgument(0);
            timestamp.framePosition = 0;
            timestamp.nanoTime = 123_456_789L;
            return AudioRecord.SUCCESS;
        }).when(audio).getTimestamp(any(AudioTimestamp.class), anyInt());

        ReflectionHelpers.callInstanceMethod(recorder, "captureFileSampleZeroClock");
        assertFalse(recorder.getClockMetadata().getBoolean("fileSampleZeroMappingVerified"));
    }
}
