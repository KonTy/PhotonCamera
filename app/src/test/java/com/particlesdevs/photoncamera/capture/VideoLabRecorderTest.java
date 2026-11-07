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

    @Test public void hdrCannotPrepareAnSdrReplacement() throws Exception {
        configure("7680x4320", "30", "100", "hlg10");
        assertTrue(prepareFailure(false) instanceof IllegalArgumentException);
        verify(recorder, never()).setVideoEncodingProfileLevel(anyInt(), anyInt());
        verify(recorder, never()).prepare();
        verify(recorder, never()).start();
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
