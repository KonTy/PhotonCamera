package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraDevice;
import android.media.CamcorderProfile;
import android.media.MediaCodecInfo;
import android.media.MediaRecorder;
import android.os.PersistableBundle;
import android.util.Size;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoLabRecorderTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private MockedConstruction<Size> sizes;
    private CaptureController controller;
    private MediaRecorder recorder;
    private Object input;
    private Object attempt;
    private Class<?> attemptType;
    private final RuntimeException stopBeforeOutput = new IllegalStateException("test boundary before output");

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        preferences = mockStatic(PreferenceKeys.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        sizes = mockConstruction(Size.class, (size, context) -> {
            when(size.getWidth()).thenReturn((Integer) context.arguments().get(0));
            when(size.getHeight()).thenReturn((Integer) context.arguments().get(1));
        });
        controller = new CaptureController(mock(Activity.class),
                mock(ExecutorService.class), mock(CameraEventsListener.class));
        recorder = mock(MediaRecorder.class);
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        input = mock(inputType);
        Constructor<?> constructor = attemptType.getDeclaredConstructor(
                int.class, int.class, CameraDevice.class, inputType, MediaRecorder.class);
        constructor.setAccessible(true);
        attempt = constructor.newInstance(1, 0, mock(CameraDevice.class), input, recorder);
        CamcorderProfile audio = mock(CamcorderProfile.class);
        audio.audioSampleRate = 48000;
        audio.videoFrameRate = 24;
        audio.videoBitRate = 30_000_000;
        set(input, "profile", audio);
        set(input, "lab", true);
        set(input, "stereo", true);
        set(input, "bitrateMbps", 30);
        set(input, "audioKbps", 256);
        set(input, "audioSource", MediaRecorder.AudioSource.CAMCORDER);
        configure("7680x4320", "60", "200", "sdr10");
    }

    @After public void close() {
        sizes.close();
        managers.close();
        preferences.close();
        app.close();
    }

    @Test public void ownedAeRequestRangeKeepsEveryCustomFpsUnchanged() throws Exception {
        set(controller, "mVideoAttempt", attempt);
        controller.mIsRecordingVideo = true;
        Method selected = CaptureController.class.getDeclaredMethod("getSelectedFpsRange");
        selected.setAccessible(true);
        for (int fps : new int[]{1, 500, 1000}) {
            configure("7680x4320", Integer.toString(fps), "50", "sdr8");
            try (MockedConstruction<android.util.Range> ranges =
                    mockConstruction(android.util.Range.class, (range, context) -> {
                        assertEquals(fps, context.arguments().get(0));
                        assertEquals(fps, context.arguments().get(1));
                    })) {
                Object range = selected.invoke(controller);
                assertEquals(1, ranges.constructed().size());
                assertSame(ranges.constructed().get(0), range);
            }
        }
    }

    @Test public void actualRecorderReceivesExactLabValuesWithoutMainOverwrite() throws Exception {
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder).setVideoFrameRate(60);
        verify(recorder).setCaptureRate(60);
        verify(recorder).setVideoSize(7680, 4320);
        verify(recorder).setVideoEncodingBitRate(200_000_000);
        verify(recorder).setVideoEncoder(MediaRecorder.VideoEncoder.HEVC);
        verify(recorder, times(1)).setVideoEncodingProfileLevel(
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62);
        verify(recorder, never()).prepare();
        verify(recorder, never()).start();
    }

    @Test public void sdrEncoderOnlySessionExplainsPausedPreviewBeforeRecorderSetup() throws Exception {
        set(input, "labRequest",
                new VideoLab.Request("1280x720", "240", "15", "sdr8", false, true, true));
        set(controller, "mVideoAttempt", attempt);
        set(controller, "mImageReaderPreview", mock(android.media.ImageReader.class));
        set(controller, "mImageReaderRaw", mock(android.media.ImageReader.class));
        set(controller, "isDualSession", true);
        controller.mIsRecordingVideo = true;
        Activity activity = (Activity) get(controller, "activity");
        doReturn("slow-motion detail").when(activity).getString(
                com.particlesdevs.photoncamera.R.string.video_lab_slow_motion_record_only_detail);
        com.particlesdevs.photoncamera.util.UserMessages.resetRepeatWindow();
        Method configure = CaptureController.class.getDeclaredMethod("configureSurfaces", boolean.class);
        configure.setAccessible(true);
        try (MockedConstruction<android.os.Handler> handlers =
                     mockConstruction(android.os.Handler.class)) {
            try {
                configure.invoke(controller, false);
                fail("Unowned recorder must not be prepared");
            } catch (InvocationTargetException e) {
                assertEquals("Recording attempt is no longer current", e.getCause().getMessage());
            }
            verify(activity).getString(
                    com.particlesdevs.photoncamera.R.string.video_lab_slow_motion_record_only_detail);
            assertEquals(1, handlers.constructed().size());
            verify(handlers.constructed().get(0)).post(any(Runnable.class));
        }
        verify(recorder, never()).prepare();
        verify(recorder, never()).start();
    }

    @Test public void requested500FpsIsSubmittedWithoutClampOrAlternateSession() throws Exception {
        configure("7680x4320", "500", "600", "sdr8");
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder).setVideoFrameRate(500);
        verify(recorder).setCaptureRate(500);
        verify(recorder).setVideoEncodingBitRate(600_000_000);
        verify(recorder).setVideoSize(7680, 4320);
        verify(recorder, never()).setVideoFrameRate(60);
        assertFalse((Boolean) get(controller, "mHighSpeedRecording"));
    }

    @Test public void normalResolutionAlsoBypassesLabRateAndSizeFallbacks() throws Exception {
        configure("1920x1080", "50", "160", "sdr8");
        set(input, "fpsMode", 3);
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder).setVideoFrameRate(50);
        verify(recorder).setCaptureRate(50);
        verify(recorder).setVideoSize(1920, 1080);
        verify(recorder).setVideoEncodingBitRate(160_000_000);
        verify(recorder).setVideoEncodingProfileLevel(
                eq(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain), anyInt());
        assertFalse((Boolean) get(controller, "mHighSpeedRecording"));
    }

    @Test public void explicit4k60And100And120ReachRecorderAndOwnedAeExactly() throws Exception {
        set(controller, "mVideoAttempt", attempt);
        controller.mIsRecordingVideo = true;
        Method selected = CaptureController.class.getDeclaredMethod("getSelectedFpsRange");
        selected.setAccessible(true);
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        for (int fps : new int[]{60, 100, 120}) {
            configure("3840x2160", Integer.toString(fps), "100", "sdr8");
            try (MockedConstruction<android.util.Range> ranges =
                         mockConstruction(android.util.Range.class, (range, context) -> {
                             assertEquals(fps, context.arguments().get(0));
                             assertEquals(fps, context.arguments().get(1));
                         })) {
                assertSame(stopBeforeOutput, prepareFailure(true));
                verify(recorder).setVideoFrameRate(fps);
                verify(recorder).setCaptureRate(fps);
                verify(recorder).setVideoSize(3840, 2160);
                verify(recorder).setVideoEncodingBitRate(100_000_000);
                Object range = selected.invoke(controller);
                assertEquals(1, ranges.constructed().size());
                assertSame(ranges.constructed().get(0), range);
                assertFalse((Boolean) get(controller, "mHighSpeedRecording"));
                verify(recorder, never()).prepare();
                verify(recorder, never()).start();
            }
            clearInvocations(recorder);
        }
    }

    @Test public void fourK60BitrateEndpointsAreExactForEveryColor() throws Exception {
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        for (String color : new String[]{"sdr8", "sdr10", "hlg10", "hdr10"}) {
            for (int mbps : new int[]{50, 100, 200}) {
                configure("3840x2160", "60", Integer.toString(mbps), color);
                VideoLab.Request request = (VideoLab.Request) get(input, "labRequest");
                set(controller, "mPendingVideoDynamicRange", request.dynamicRange());
                assertSame(stopBeforeOutput, prepareFailure(true));
                verify(recorder, times(1)).setVideoEncodingBitRate(mbps * 1_000_000);
                verify(recorder, times(1)).setVideoEncodingBitRate(anyInt());
                verify(recorder).setVideoFrameRate(60);
                verify(recorder).setCaptureRate(60);
                verify(recorder).setVideoSize(3840, 2160);
                verify(recorder).setVideoEncoder(MediaRecorder.VideoEncoder.HEVC);
                verify(recorder, times(1)).setVideoEncodingProfileLevel(
                        eq(request.profile), anyInt());
                assertEquals(mbps * 1_000_000, get(controller, "mVideoBitrateBps"));
                assertEquals(request.hdr(), get(attempt, "hdrActive"));
                verify(recorder, never()).prepare();
                verify(recorder, never()).start();
                clearInvocations(recorder);
            }
        }
    }

    @Test public void rejectedHdrBitrateDoesNotRetryAnotherBitrateOrColor() throws Exception {
        configure("3840x2160", "60", "50", "hlg10");
        set(controller, "mPendingVideoDynamicRange",
                android.hardware.camera2.params.DynamicRangeProfiles.HLG10);
        doThrow(stopBeforeOutput).when(recorder).setVideoEncodingBitRate(50_000_000);
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder, times(1)).setVideoEncodingBitRate(anyInt());
        verify(recorder, never()).setVideoEncodingProfileLevel(anyInt(), anyInt());
        verify(recorder, never()).prepare();
        verify(recorder, never()).start();
    }

    @Test public void ordinaryBitratesAreNotRaisedOrCappedByLegacyLimits() throws Exception {
        set(input, "lab", false);
        set(input, "eightK", false);
        set(input, "resolution", "1920x1080");
        set(input, "fpsMode", 3);
        Method exact = input.getClass().getDeclaredMethod("exact");
        exact.setAccessible(true);
        when((Boolean) exact.invoke(input)).thenReturn(false);
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        try (MockedStatic<VideoCodecSupport> support = mockStatic(VideoCodecSupport.class)) {
            support.when(VideoCodecSupport::hasHevcEncoder).thenReturn(true);
            support.when(() -> VideoCodecSupport.clampVideoBitrate(anyString(), anyInt()))
                    .thenAnswer(call -> call.getArgument(1));
            for (boolean hevc : new boolean[]{false, true}) {
                set(input, "hevc", hevc);
                for (int mbps : new int[]{15, 30, 50, 100, 150, 200}) {
                    set(input, "bitrateMbps", mbps);
                    assertSame(stopBeforeOutput, prepareFailure(false));
                    verify(recorder, times(1)).setVideoEncodingBitRate(mbps * 1_000_000);
                    verify(recorder, times(1)).setVideoEncodingBitRate(anyInt());
                    assertEquals(mbps * 1_000_000, get(controller, "mVideoBitrateBps"));
                    verify(recorder, never()).prepare();
                    clearInvocations(recorder);
                }
            }
        }
    }

    @Test public void ordinaryOutOfRangeBitrateIsClampedToEncoderRangeWithoutError() throws Exception {
        set(input, "lab", false);
        set(input, "eightK", false);
        set(input, "resolution", "1920x1080");
        set(input, "fpsMode", 3);
        set(input, "bitrateMbps", 200);
        Method exact = input.getClass().getDeclaredMethod("exact");
        exact.setAccessible(true);
        when((Boolean) exact.invoke(input)).thenReturn(false);
        try (MockedStatic<VideoCodecSupport> support = mockStatic(VideoCodecSupport.class)) {
            support.when(() -> VideoCodecSupport.clampVideoBitrate(anyString(), anyInt()))
                    .thenReturn(100_000_000);
            // Out-of-range ordinary bitrates are clamped, never an error banner.
            try {
                prepareFailure(false);
            } catch (AssertionError | RuntimeException ignored) {
                // Later recorder setup may stop at the fixture boundary.
            }
            verify(recorder).setVideoEncodingBitRate(100_000_000);
            verify(recorder, never()).start();
        }
    }

    @Test public void ordinaryInvalidBitrateCannotBecomeProfileOrOverflowedBitrate() throws Exception {
        set(input, "lab", false);
        set(input, "eightK", false);
        set(input, "resolution", "1920x1080");
        set(input, "fpsMode", 3);
        Method exact = input.getClass().getDeclaredMethod("exact");
        exact.setAccessible(true);
        when((Boolean) exact.invoke(input)).thenReturn(false);
        for (int mbps : new int[]{0, -1, 2148, Integer.MAX_VALUE}) {
            set(input, "bitrateMbps", mbps);
            assertTrue(prepareFailure(false) instanceof IllegalArgumentException);
            verify(recorder, never()).setVideoEncodingBitRate(anyInt());
            verify(recorder, never()).prepare();
        }
    }

    @Test public void ordinary120And240ReachRecorderAndOwnedAeWithoutClamp() throws Exception {
        set(input, "lab", false);
        set(input, "eightK", false);
        set(input, "hevc", false);
        set(input, "resolution", "1280x720");
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        Method selected = CaptureController.class.getDeclaredMethod("getSelectedFpsRange");
        selected.setAccessible(true);
        set(controller, "mVideoAttempt", attempt);
        controller.mIsRecordingVideo = true;
        for (int mode : new int[]{6, 7}) {
            int fps = mode == 6 ? 120 : 240;
            set(input, "fpsMode", mode);
            android.util.Range<Integer> highSpeed = mock(android.util.Range.class);
            when(highSpeed.getUpper()).thenReturn(fps);
            when(highSpeed.getLower()).thenReturn(fps);
            set(input, "highSpeedFps", highSpeed);
            assertSame(stopBeforeOutput, prepareFailure(true));
            verify(recorder).setVideoFrameRate(fps);
            verify(recorder).setCaptureRate(fps);
            assertTrue((Boolean) get(controller, "mHighSpeedRecording"));
            assertSame(highSpeed, selected.invoke(controller));
        }
        verify(recorder, never()).setVideoFrameRate(30);
        verify(recorder, never()).setVideoFrameRate(60);
    }

    @Test public void ordinary24And30And60KeepCaptureAndPlaybackRatesEqual() throws Exception {
        set(input, "lab", false);
        set(input, "eightK", false);
        set(input, "hevc", false);
        set(input, "resolution", "1920x1080");
        set(controller, "mVideoAttempt", attempt);
        controller.mIsRecordingVideo = true;
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        for (int mode : new int[]{1, 2, 3}) {
            int fps = mode == 1 ? 24 : mode == 2 ? 30 : 60;
            set(input, "fpsMode", mode);
            try (MockedConstruction<android.util.Range> ranges =
                         mockConstruction(android.util.Range.class, (range, context) -> {
                             when(range.getLower()).thenReturn(fps);
                             when(range.getUpper()).thenReturn(fps);
                         })) {
                assertSame(stopBeforeOutput, prepareFailure(true));
                verify(recorder).setVideoFrameRate(fps);
                verify(recorder).setCaptureRate(fps);
                verify(recorder, times(1)).setCaptureRate(anyDouble());
                verify(recorder).setAudioSource(MediaRecorder.AudioSource.CAMCORDER);
                verify(recorder, never()).prepare();
            }
            clearInvocations(recorder);
        }
    }

    @Test public void hdrCannotPrepareAnSdrReplacement() throws Exception {
        configure("7680x4320", "30", "100", "hlg10");
        assertTrue(prepareFailure(false) instanceof IllegalArgumentException);
        verify(recorder, never()).setVideoEncodingProfileLevel(anyInt(), anyInt());
        verify(recorder, never()).prepare();
        verify(recorder, never()).start();
    }

    @Test public void explicitSlowMotionKeepsCapture240AndChsButRecordsSilentAvc30() throws Exception {
        configure("1280x720", "240", "15", "sdr8");
        set(input, "labRequest", new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, false, true));
        android.util.Range<Integer> highSpeed = mock(android.util.Range.class);
        set(input, "highSpeedFps", highSpeed);
        set(controller, "mVideoAttempt", attempt);
        controller.mIsRecordingVideo = true;
        doThrow(stopBeforeOutput).when(recorder).setOnInfoListener(controller);
        assertSame(stopBeforeOutput, prepareFailure(false));
        verify(recorder).setVideoFrameRate(30);
        verify(recorder).setCaptureRate(240);
        verify(recorder).setVideoSize(1280, 720);
        verify(recorder).setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        verify(recorder, never()).setAudioSource(anyInt());
        verify(recorder, never()).setAudioEncoder(anyInt());
        verify(recorder, never()).setAudioEncodingBitRate(anyInt());
        verify(recorder, never()).setAudioChannels(anyInt());
        verify(recorder, never()).setAudioSamplingRate(anyInt());
        assertEquals(240, get(controller, "mVideoFrameRate"));
        assertTrue((Boolean) get(controller, "mHighSpeedRecording"));
        Method selected = CaptureController.class.getDeclaredMethod("getSelectedFpsRange");
        selected.setAccessible(true);
        assertSame(highSpeed, selected.invoke(controller));
    }

    @Test public void slowMotionMetricsRequirePlayback30WithoutInventingAudio() throws Exception {
        configure("1280x720", "240", "15", "sdr8");
        set(input, "labRequest", new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, false, true));
        PersistableBundle metrics = mock(PersistableBundle.class);
        when(recorder.getMetrics()).thenReturn(metrics);
        when(metrics.containsKey(anyString())).thenReturn(true);
        when(metrics.getInt(MediaRecorder.MetricsConstants.VIDEO_PROFILE))
                .thenReturn(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
        when(metrics.getInt(MediaRecorder.MetricsConstants.VIDEO_LEVEL))
                .thenReturn(MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62);
        try (MockedStatic<VideoCodecSupport> support = mockStatic(VideoCodecSupport.class)) {
            Method check = CaptureController.class.getDeclaredMethod("requireEightKRecorderMetrics", attemptType);
            check.setAccessible(true);
            check.invoke(controller, attempt);
            support.verify(() -> VideoCodecSupport.requirePreparedVideoMetrics(
                    metrics, 1280, 720, 30, 15_000_000));
            support.verifyNoMoreInteractions();
        }
    }

    @Test public void regularSlowMotionKeepsCapture240Playback30WithoutChsOrSessionOverride() throws Exception {
        configure("1280x720", "240", "15", "sdr8");
        set(input, "labRequest", new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, true, true, true));
        set(input, "highSpeedFps", null);
        set(input, "sdrSession", "1");
        set(controller, "mVideoAttempt", attempt);
        set(controller, "sessionType", 777);
        controller.mIsRecordingVideo = true;
        doThrow(stopBeforeOutput).when(recorder).setOnInfoListener(controller);
        assertSame(stopBeforeOutput, prepareFailure(false));
        verify(recorder).setVideoFrameRate(30);
        verify(recorder).setCaptureRate(240);
        verify(recorder).setVideoSize(1280, 720);
        verify(recorder).setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        verify(recorder, never()).setAudioSource(anyInt());
        verify(recorder, never()).setAudioEncoder(anyInt());
        assertFalse((Boolean) get(controller, "mHighSpeedRecording"));
        Method sessionType = CaptureController.class.getDeclaredMethod("resolveVideoSessionType");
        sessionType.setAccessible(true);
        assertEquals(0, sessionType.invoke(controller));
        try (MockedConstruction<android.util.Range> ranges =
                     mockConstruction(android.util.Range.class, (range, context) -> {
                         assertEquals(240, context.arguments().get(0));
                         assertEquals(240, context.arguments().get(1));
                     })) {
            Method selected = CaptureController.class.getDeclaredMethod("getSelectedFpsRange");
            selected.setAccessible(true);
            selected.invoke(controller);
            assertEquals(1, ranges.constructed().size());
        }
    }

    @Test public void selectedHdrProfileIsAppliedOnceWithoutLegacyLevel51() throws Exception {
        configure("7680x4320", "30", "100", "hdr10");
        set(controller, "mPendingVideoDynamicRange",
                android.hardware.camera2.params.DynamicRangeProfiles.HDR10);
        doThrow(stopBeforeOutput).when(recorder).setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder, times(1)).setVideoEncodingProfileLevel(
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62);
        assertTrue((Boolean) get(attempt, "hdrActive"));
    }

    @Test public void mainProfileRejectionDoesNotBecomeAnotherProfile() throws Exception {
        doThrow(stopBeforeOutput).when(recorder).setVideoEncodingProfileLevel(anyInt(), anyInt());
        assertSame(stopBeforeOutput, prepareFailure(true));
        verify(recorder, times(1)).setVideoEncodingProfileLevel(anyInt(), anyInt());
        verify(recorder, never()).prepare();
    }

    @Test public void labChannelFailureDoesNotFallBackToMono() throws Exception {
        doThrow(stopBeforeOutput).when(recorder).setAudioChannels(2);
        Throwable failure = prepareFailure(true);
        assertTrue(failure instanceof IllegalStateException);
        assertSame(stopBeforeOutput, failure.getCause());
        verify(recorder, never()).setAudioChannels(1);
        verify(recorder, never()).prepare();
    }

    @Test public void labMetricsUseOwnedSizeRateBitrateAndAudioAtAnyResolution() throws Exception {
        configure("1920x1080", "50", "160", "sdr10");
        PersistableBundle metrics = mock(PersistableBundle.class);
        when(recorder.getMetrics()).thenReturn(metrics);
        when(metrics.containsKey(MediaRecorder.MetricsConstants.VIDEO_PROFILE)).thenReturn(true);
        when(metrics.containsKey(MediaRecorder.MetricsConstants.VIDEO_LEVEL)).thenReturn(true);
        when(metrics.getInt(MediaRecorder.MetricsConstants.VIDEO_PROFILE))
                .thenReturn(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
        when(metrics.getInt(MediaRecorder.MetricsConstants.VIDEO_LEVEL))
                .thenReturn(MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62);
        try (MockedStatic<VideoCodecSupport> support = mockStatic(VideoCodecSupport.class)) {
            Method check = CaptureController.class.getDeclaredMethod("requireEightKRecorderMetrics", attemptType);
            check.setAccessible(true);
            check.invoke(controller, attempt);
            support.verify(() -> VideoCodecSupport.requirePreparedMetrics(
                    metrics, 1920, 1080, 50, 160_000_000, 256000, 2, 48000));
        }
    }

    private void configure(String resolution, String fps, String bitrate, String color) throws Exception {
        VideoLab.Request request = new VideoLab.Request(resolution, fps, bitrate, color, true);
        Constructor<VideoLab.Candidate> candidate = VideoLab.Candidate.class.getDeclaredConstructor(
                String.class, int.class, String.class);
        candidate.setAccessible(true);
        set(input, "labRequest", request);
        set(input, "labCandidate", candidate.newInstance("c2.qti.hevc.encoder",
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62, "unsupported"));
        set(input, "size", request.size);
        set(input, "recordSize", request.size);
        set(input, "resolution", resolution);
        set(input, "eightK", VideoCodecSupport.isEightKOutput(resolution));
        Method exact = input.getClass().getDeclaredMethod("exact");
        exact.setAccessible(true);
        when((Boolean) exact.invoke(input)).thenReturn(true);
    }

    private Throwable prepareFailure(boolean hdr) throws Exception {
        Method prepare = CaptureController.class.getDeclaredMethod(
                "prepareMediaRecorder", attemptType, boolean.class, boolean.class);
        prepare.setAccessible(true);
        try {
            prepare.invoke(controller, attempt, hdr, false);
            fail("Expected explicit rejection before output creation");
            return null;
        } catch (InvocationTargetException e) {
            return e.getCause();
        }
    }

    private static void set(Object object, String field, Object value) throws Exception {
        Field f = object.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(object, value);
    }

    private static Object get(Object object, String field) throws Exception {
        Field f = object.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(object);
    }
}
