package com.particlesdevs.photoncamera.processing.encoder;

import android.app.Application;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.util.Range;
import android.util.Size;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class VideoModeSupportTest {
    private CameraCharacteristics camera;
    private StreamConfigurationMap streams;
    private final Size hd = new Size(1280, 720);
    private final Size uhd = new Size(3840, 2160);

    @Before public void setup() {
        camera = mock(CameraCharacteristics.class);
        streams = mock(StreamConfigurationMap.class);
        when(camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streams);
        when(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(15, 30), new Range<>(60, 60)});
        when(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(new int[]{
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO});
        when(streams.getOutputSizes(MediaRecorder.class)).thenReturn(new Size[]{hd, uhd});
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, hd)).thenReturn(16_666_666L);
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, uhd)).thenReturn(33_333_333L);
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{hd});
        when(streams.getHighSpeedVideoFpsRangesFor(hd)).thenReturn(new Range[]{
                new Range<>(30, 120), new Range<>(120, 120), new Range<>(240, 240)});
    }

    @Test public void stableIndicesPreserveOldSettingsAndAddRatesThrough240() {
        int[] expected = {0, 24, 30, 60, 50, 90, 120, 240, 25, 100};
        assertEquals(expected.length, VideoModeSupport.modeCount());
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], VideoModeSupport.fpsForMode(i));
            assertEquals(i, VideoModeSupport.modeForFps(expected[i]));
        }
        assertThrows(IllegalArgumentException.class, () -> VideoModeSupport.fpsForMode(10));
        assertThrows(IllegalArgumentException.class, () -> VideoModeSupport.modeForFps(37));
    }

    @Test public void regularRateDoesNotRequireHighSpeedCapability() {
        when(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(30, 30), new Range<>(60, 60)});
        assertNull(VideoModeSupport.requireCameraRoute(camera, uhd, 30, false));
        assertNull(VideoModeSupport.requireCameraRoute(camera, hd, 60, false));
        verify(streams, never()).getHighSpeedVideoSizes();
    }

    @Test public void variableAeRangeDoesNotPromiseAnUnadvertisedFixedRate() {
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, uhd, 25, false));
    }

    @Test public void highSpeed120And240DoNotNeedOrdinaryAeOrMinDurationSupport() {
        assertEquals(new Range<>(120, 120), VideoModeSupport.requireCameraRoute(camera, hd, 120, false));
        assertEquals(new Range<>(240, 240), VideoModeSupport.requireCameraRoute(camera, hd, 240, false));
    }

    @Test public void regular120IsPreferredWhenBothRoutesAdvertiseIt() {
        when(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(120, 120)});
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, hd)).thenReturn(8_333_333L);
        assertNull(VideoModeSupport.requireCameraRoute(camera, hd, 120, false));
    }

    @Test public void exact4k100NeedsItsOwnRangeAndSufficientFrameDuration() {
        when(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(100, 100)});
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, uhd)).thenReturn(10_000_000L);
        assertNull(VideoModeSupport.requireCameraRoute(camera, uhd, 100, false));
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, uhd)).thenReturn(16_666_666L);
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, uhd, 100, false));
    }

    @Test public void highSpeed4k120CannotStandInFor60Or100() {
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{uhd});
        when(streams.getHighSpeedVideoFpsRangesFor(uhd))
                .thenReturn(new Range[]{new Range<>(30, 120), new Range<>(120, 120)});
        assertEquals(new Range<>(120, 120), VideoModeSupport.requireCameraRoute(camera, uhd, 120, false));
        for (int fps : new int[]{60, 100}) {
            assertThrows(IllegalArgumentException.class,
                    () -> VideoModeSupport.requireCameraRoute(camera, uhd, fps, false));
        }
    }

    @Test public void variableHighSpeedRangeCannotEstablishFixed120() {
        when(streams.getHighSpeedVideoFpsRangesFor(hd)).thenReturn(new Range[]{new Range<>(30, 120)});
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, hd, 120, false));
    }

    @Test public void highSpeedIsPerSizeAndCannotSubstitute720For4k() {
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, uhd, 240, false));
    }

    @Test public void constrainedHighSpeedCannotSubstituteSdrForHdr() {
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, hd, 240, true));
    }

    @Test public void explicitConstrainedHighSpeedRequiresTheExactAdvertisedRange() {
        assertEquals(new Range<>(240, 240),
                VideoModeSupport.requireConstrainedHighSpeedRoute(camera, hd, 240));
        when(streams.getHighSpeedVideoFpsRangesFor(hd))
                .thenReturn(new Range[]{new Range<>(30, 240)});
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireConstrainedHighSpeedRoute(camera, hd, 240));
    }

    @Test public void regularFixedRateCannotSubstituteForConstrainedSlowMotion() {
        when(camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(240, 240)});
        when(streams.getOutputMinFrameDuration(MediaRecorder.class, hd)).thenReturn(4_000_000L);
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[0]);
        assertNull(VideoModeSupport.requireCameraRoute(camera, hd, 240, false));
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireConstrainedHighSpeedRoute(camera, hd, 240));
    }

    @Test public void slowMotionCapabilityExposesRoutesAndSelectsExact240Preset() {
        Size fullHd = new Size(1920, 1080);
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{hd, fullHd});
        when(streams.getHighSpeedVideoFpsRangesFor(fullHd)).thenReturn(new Range[]{
                new Range<>(60, 240), new Range<>(240, 240)});

        VideoModeSupport.SlowMotionCapability capability =
                VideoModeSupport.slowMotionCapability(camera);

        assertTrue(capability.available());
        assertEquals(fullHd, capability.selected().size());
        assertEquals(240, capability.selected().lowerFps());
        assertEquals(8, capability.slowdownFactor());
        assertEquals("1920x1080|240|15|sdr8|false|slow",
                capability.presetValue());
        assertEquals("CAMERA2_CONSTRAINED_HIGH_SPEED", capability.captureOwner());
        assertEquals("MEDIARECORDER_AVC_RETIMING", capability.playbackOwner());
        assertTrue(capability.advertised().contains(
                new VideoModeSupport.HighSpeedRange(
                        fullHd, 60, 240)));
    }

    @Test public void slowMotionFallsBackTo120AfterThe240RouteFaults() {
        Size fullHd = new Size(1920, 1080);
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{fullHd});
        when(streams.getHighSpeedVideoFpsRangesFor(fullHd)).thenReturn(new Range[]{
                new Range<>(120, 120), new Range<>(240, 240)});
        VideoModeSupport.markSlowMotion240Failed();
        try {
            VideoModeSupport.SlowMotionCapability capability =
                    VideoModeSupport.slowMotionCapability(camera);
            assertTrue(capability.available());
            assertEquals(120, capability.selected().lowerFps());
            assertEquals(4, capability.slowdownFactor());
            assertEquals("1920x1080|120|15|sdr8|false|slow", capability.presetValue());
        } finally {
            VideoModeSupport.resetSlowMotionFallback();
        }
    }

    @Test public void slowMotionCapabilityReportsWhyUnsupportedRoutesCannotStandIn() {
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{uhd});
        when(streams.getHighSpeedVideoFpsRangesFor(uhd))
                .thenReturn(new Range[]{new Range<>(120, 240), new Range<>(240, 240)});
        VideoModeSupport.SlowMotionCapability wrongSize =
                VideoModeSupport.slowMotionCapability(camera);
        assertFalse(wrongSize.available());
        assertTrue(wrongSize.reason().contains("720p or 1080p"));
        assertThrows(IllegalStateException.class, wrongSize::presetValue);

        when(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                .thenReturn(new int[0]);
        VideoModeSupport.SlowMotionCapability missingCapability =
                VideoModeSupport.slowMotionCapability(camera);
        assertFalse(missingCapability.available());
        assertTrue(missingCapability.reason().contains("capability"));
        assertTrue(missingCapability.advertised().isEmpty());
    }

    @Test public void missingCapabilityCannotPromoteHighSpeedTable() {
        when(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(new int[0]);
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, hd, 240, false));
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireConstrainedHighSpeedRoute(camera, hd, 240));
    }

    @Test public void missingCameraAndInvalidRatesFailExplicitly() {
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(null, hd, 240, false));
        assertThrows(IllegalArgumentException.class,
                () -> VideoModeSupport.requireCameraRoute(camera, hd, 0, false));
    }

    @Test public void slowMotionRoutePicksHighestEncodableSizeAtExactRate() {
        Size fhd = new Size(1920, 1080);
        java.util.List<VideoModeSupport.HighSpeedRange> ranges = java.util.List.of(
                new VideoModeSupport.HighSpeedRange(uhd, 120, 120),
                new VideoModeSupport.HighSpeedRange(fhd, 120, 120),
                new VideoModeSupport.HighSpeedRange(hd, 240, 240),
                new VideoModeSupport.HighSpeedRange(fhd, 30, 120));
        assertEquals(uhd, VideoModeSupport.slowMotionRoute(ranges, 120).size());
        assertEquals(hd, VideoModeSupport.slowMotionRoute(ranges, 240).size());
        assertNull(VideoModeSupport.slowMotionRoute(ranges, 960));
        assertEquals("3840x2160|120|60|sdr8|false|slow",
                VideoModeSupport.slowMotionPreset(VideoModeSupport.slowMotionRoute(ranges, 120)));
    }

    @Test
    public void staleSlowMotionPreferenceResolvesToNormalFpsWhenUnsupported() {
        org.junit.Assert.assertEquals("30", VideoModeSupport.fpsChipValue(true, false, "240"));
        org.junit.Assert.assertEquals("slow240", VideoModeSupport.fpsChipValue(true, true, "240"));
        org.junit.Assert.assertEquals("60", VideoModeSupport.fpsChipValue(false, false, "60"));
    }

    @Test
    public void brokenProviderAlsoBlocksRegularLabRequestsBeforeOpeningACamera() {
        org.robolectric.shadows.ShadowBuild.setModel("PMA110");
        for (int rate : new int[]{90, 100, 120, 240, 480, 490}) {
            org.junit.Assert.assertFalse(VideoModeSupport.offered(rate));
            org.junit.Assert.assertThrows(IllegalArgumentException.class, () ->
                    new VideoLab.Request("1280x720", Integer.toString(rate), "15", "sdr8", true));
        }
        org.junit.Assert.assertEquals(60, new VideoLab.Request("1280x720", "60", "15", "sdr8", true).fps);
    }

    @Test
    public void rateAboveSixtyIsHiddenWhileHalIsBroken() {
        org.junit.Assert.assertTrue(VideoModeSupport.offered(60));
        org.junit.Assert.assertEquals(!VideoModeSupport.halHfrBroken(), VideoModeSupport.offered(120));
        org.junit.Assert.assertTrue(VideoModeSupport.halHfrBroken("canoe", "x"));
        org.junit.Assert.assertTrue(VideoModeSupport.halHfrBroken("x", "PMA110"));
        org.junit.Assert.assertFalse(VideoModeSupport.halHfrBroken("pineapple", "Pixel"));
        org.junit.Assert.assertEquals(VideoModeSupport.offered(120), VideoModeSupport.offered(240));
    }

    @Test public void the120FallbackTriesTheSizesListedFor120() {
        when(streams.getHighSpeedVideoSizes()).thenReturn(new Size[]{uhd});
        when(streams.getHighSpeedVideoFpsRangesFor(uhd)).thenReturn(new Range[]{new Range<>(120, 120)});
        VideoModeSupport.SlowMotionCapability capability = VideoModeSupport.slowMotionCapability(camera);
        assertTrue(capability.available());
        assertEquals(120, capability.selected().lowerFps());
    }
}
