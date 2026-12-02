package com.particlesdevs.photoncamera.processing.encoder;

import android.hardware.camera2.params.DynamicRangeProfiles;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.PersistableBundle;
import android.util.Range;
import android.util.Size;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.util.Collections;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoLabTest {
    private MockedConstruction<Size> sizes;

    @Before public void dimensions() {
        sizes = mockConstruction(Size.class, (size, context) -> {
            when(size.getWidth()).thenReturn((Integer) context.arguments().get(0));
            when(size.getHeight()).thenReturn((Integer) context.arguments().get(1));
        });
    }

    @After public void close() {
        sizes.close();
    }

    @Test public void bitrateAndFpsAreExactBeyondOldLimits() {
        for (String bitrate : new String[]{"50", "100", "130", "160", "200", "300", "800"}) {
            for (String fps : new String[]{"1", "24", "25", "30", "50", "60", "90", "100", "120", "240", "500", "1000"}) {
                VideoLab.Request r = request("7680x4320", fps, bitrate, "sdr8");
                assertEquals(Integer.parseInt(bitrate) * 1_000_000, r.bitrate);
                assertEquals(Integer.parseInt(fps), r.fps);
                assertEquals(7680, r.size.getWidth());
                assertEquals(4320, r.size.getHeight());
            }
        }
    }

    @Test public void allExistingSizesRemainExactWithoutProfileFallback() {
        for (String resolution : new String[]{"7680x4320", "3840x2160", "1920x1080", "1280x720"}) {
            VideoLab.Request r = request(resolution, "50", "160", "sdr10");
            String[] parts = resolution.split("x");
            assertEquals(Integer.parseInt(parts[0]), r.size.getWidth());
            assertEquals(Integer.parseInt(parts[1]), r.size.getHeight());
        }
        assertEquals(7680, request(VideoCodecSupport.FORCED_EIGHT_K_OUTPUT,
                "60", "200", "sdr8").size.getWidth());
    }

    @Test public void structuralErrorsNeverBecomeDefaults() {
        for (String value : new String[]{"", "x", "0", "-1", "2148", "5000000000", "100.5"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> request("7680x4320", "30", value, "sdr8"));
        }
        for (String fps : new String[]{"0", "-1", "1001", "500.5", "auto", "", "5000000000"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> request("7680x4320", fps, "100", "sdr8"));
        }
        assertThrows(IllegalArgumentException.class, () -> request("auto", "30", "100", "sdr8"));
        assertThrows(IllegalArgumentException.class, () -> request("7680x4320", "30", "100", "hdr"));
        assertThrows(IllegalArgumentException.class,
                () -> new VideoLab.Request("7680x4320", "30", "100", "sdr8", false));
    }

    @Test public void main10SdrIsNotHdrAndHdrProfilesAreExact() {
        VideoLab.Request sdr = request("7680x4320", "30", "100", "sdr10");
        assertEquals(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10, sdr.profile);
        assertFalse(sdr.hdr());
        assertEquals(DynamicRangeProfiles.STANDARD, sdr.dynamicRange());
        assertEquals(DynamicRangeProfiles.HLG10, request("7680x4320", "30", "100", "hlg10").dynamicRange());
        assertEquals(DynamicRangeProfiles.HDR10, request("7680x4320", "30", "100", "hdr10").dynamicRange());
    }

    @Test public void slowMotionIsExplicitAvc240CaptureAnd30PlaybackOnly() {
        for (String resolution : new String[]{"1280x720", "1920x1080"}) {
            VideoLab.Request r = new VideoLab.Request(
                    resolution, "240", "15", "sdr8", false, false, true);
            assertEquals(240, r.fps);
            assertEquals(30, r.playbackFps);
            assertEquals(MediaFormat.MIMETYPE_VIDEO_AVC, r.mime());
            assertEquals(MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, r.profile);
            assertFalse(r.hdr());
        }
        for (String resolution : new String[]{"3840x2160", "7680x4320"}) {
            assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                    resolution, "240", "15", "sdr8", false, false, true));
        }
        for (String fps : new String[]{"30", "120", "480", "520", "560"}) {
            assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                    "1280x720", fps, "15", "sdr8", false, false, true));
        }
        assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", true, false, true));
        assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                "1280x720", "240", "15", "hlg10", false, false, true));
        assertEquals(240, request("1280x720", "240", "15", "sdr8").playbackFps);
    }

    @Test public void slowMotionInspectsAvcAtCaptureRateRatherThanHevcOrPlaybackRate() {
        try (Fixture f = new Fixture(new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, false, true))) {
            when(f.info.getSupportedTypes()).thenReturn(new String[]{MediaFormat.MIMETYPE_VIDEO_AVC});
            f.profile.level = MediaCodecInfo.CodecProfileLevel.AVCLevel52;
            VideoLab.Candidate result = VideoLab.inspect(f.request);
            assertEquals(f.profile.level, result.level);
            verify(f.info).getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC);
            verify(f.format).setInteger(MediaFormat.KEY_FRAME_RATE, 240);
            verify(f.format).setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
        }
    }

    @Test public void exactHdrInputAndPreviewCompatibilityRequired() {
        VideoLab.Request r = request("7680x4320", "30", "100", "hlg10");
        DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
        when(profiles.getSupportedProfiles()).thenReturn(Collections.singleton(DynamicRangeProfiles.HLG10));
        when(profiles.getProfileCaptureRequestConstraints(anyLong())).thenReturn(Collections.emptySet());
        assertEquals(DynamicRangeProfiles.HLG10, VideoLab.requireDynamicRange(r, true, profiles));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, false, profiles));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, true, null));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(
                request("7680x4320", "30", "100", "hdr10"), true, profiles));
        when(profiles.getProfileCaptureRequestConstraints(DynamicRangeProfiles.HLG10))
                .thenReturn(Collections.singleton(DynamicRangeProfiles.HLG10));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, true, profiles));
        when(profiles.getProfileCaptureRequestConstraints(DynamicRangeProfiles.HLG10))
                .thenReturn(Collections.emptySet());
        when(profiles.getProfileCaptureRequestConstraints(DynamicRangeProfiles.STANDARD))
                .thenReturn(Collections.singleton(DynamicRangeProfiles.STANDARD));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, true, profiles));
    }

    @Test public void sdrDoesNotDemandOrInventHdrCameraCapability() {
        assertEquals(DynamicRangeProfiles.STANDARD, VideoLab.requireDynamicRange(
                request("1920x1080", "60", "160", "sdr10"), false, null));
    }

    @Test public void rejectedAdvertisedFieldsAreDiagnosticNotLabGates() {
        try (Fixture f = new Fixture()) {
            VideoLab.Candidate result = VideoLab.inspect(f.request);
            assertEquals("c2.qti.hevc.encoder", result.name);
            assertTrue(result.advertised.contains("bitrate=false"));
            assertTrue(result.advertised.contains("size_rate=false"));
            assertTrue(result.advertised.contains("whole_format=false"));
            verify(f.format).setInteger(MediaFormat.KEY_BIT_RATE, 200_000_000);
            verify(f.format).setInteger(MediaFormat.KEY_FRAME_RATE, 60);
            verify(f.format).setInteger(MediaFormat.KEY_PROFILE, f.request.profile);
            verify(f.format).setInteger(MediaFormat.KEY_LEVEL, result.level);
            assertEquals(1, f.inventories.constructed().size());
        }
    }

    @Test public void requestedProfileSurfaceAndHardwareCannotBeOverridden() {
        try (Fixture f = new Fixture()) {
            f.caps.colorFormats = new int[]{19};
            f.reject();
            f.caps.colorFormats = new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface};
            f.profile.profile = MediaCodecInfo.CodecProfileLevel.HEVCProfileMain;
            f.reject();
            f.profile.profile = f.request.profile;
            when(f.info.isHardwareAccelerated()).thenReturn(false);
            f.reject();
            when(f.info.isHardwareAccelerated()).thenReturn(true);
            when(f.info.isEncoder()).thenReturn(false);
            f.reject();
        }
    }

    @Test public void impossibleStandardSizeIsExplicitFailure() {
        try (Fixture f = new Fixture()) {
            when(f.levelVideo.isSizeSupported(anyInt(), anyInt())).thenReturn(false);
            f.reject();
        }
    }

    @Test public void fpsProbeBeyondLevelThroughputKeepsExactOriginalRequest() {
        try (Fixture f = new Fixture("500")) {
            when(f.levelVideo.areSizeAndRateSupported(anyInt(), anyInt(), anyDouble())).thenReturn(false);
            VideoLab.Candidate result = VideoLab.inspect(f.request);
            assertTrue(result.advertised.contains("level_qualifies_requested_fps=false"));
            verify(f.format).setInteger(MediaFormat.KEY_FRAME_RATE, 500);
            verify(f.format).setInteger(MediaFormat.KEY_BIT_RATE, 200_000_000);
            assertEquals(500, f.request.fps);
            when(f.levelVideo.getBitrateRange().contains(200_000_000)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void standardLevelMustAlsoContainRequestedBitrate() {
        try (Fixture f = new Fixture()) {
            when(f.levelVideo.getBitrateRange().contains(200_000_000)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void insufficientLowerLevelIsNotUsedForHighRateRequest() {
        try (Fixture f = new Fixture()) {
            f.levels.when(() -> MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                    anyString(), anyInt(), anyInt())).thenAnswer(call ->
                    (Integer) call.getArgument(2) == MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61
                            ? f.levelCaps : null);
            assertEquals(MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61,
                    VideoLab.inspect(f.request).level);
        }
    }

    @Test public void adequateAdvertisedLevelIsPreferredOverUnlistedStandardLevel() {
        try (Fixture f = new Fixture()) {
            f.profile.level = MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62;
            VideoLab.Candidate result = VideoLab.inspect(f.request);
            assertEquals(f.profile.level, result.level);
            assertTrue(result.advertised.contains("exact_level_listed=true"));
        }
    }

    @Test public void changedOrUnknownRecorderProfileLevelIsNotOutputProofOrSuccess() {
        PersistableBundle metrics = mock(PersistableBundle.class);
        String profile = MediaRecorder.MetricsConstants.VIDEO_PROFILE;
        String level = MediaRecorder.MetricsConstants.VIDEO_LEVEL;
        when(metrics.containsKey(anyString())).thenReturn(true);
        when(metrics.getInt(profile)).thenReturn(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
        when(metrics.getInt(level)).thenReturn(MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61);
        VideoLab.requireProfileMetrics(metrics, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61);
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireProfileMetrics(metrics,
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireProfileMetrics(metrics,
                MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62));
        when(metrics.containsKey(profile)).thenReturn(false);
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireProfileMetrics(metrics, 2, 1));
        when(metrics.containsKey(profile)).thenReturn(true);
        when(metrics.containsKey(level)).thenReturn(false);
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireProfileMetrics(metrics, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireProfileMetrics(null, 2, 1));
    }

    private static VideoLab.Request request(String size, String fps, String bitrate, String color) {
        return new VideoLab.Request(size, fps, bitrate, color, true);
    }

    private static class Fixture implements AutoCloseable {
        final VideoLab.Request request;
        final MediaCodecInfo info = mock(MediaCodecInfo.class);
        final MediaCodecInfo.CodecCapabilities caps = mock(MediaCodecInfo.CodecCapabilities.class);
        final MediaCodecInfo.VideoCapabilities video = mock(MediaCodecInfo.VideoCapabilities.class);
        final MediaCodecInfo.CodecProfileLevel profile = new MediaCodecInfo.CodecProfileLevel();
        final MediaCodecInfo.CodecCapabilities levelCaps = mock(MediaCodecInfo.CodecCapabilities.class);
        final MediaCodecInfo.VideoCapabilities levelVideo = mock(MediaCodecInfo.VideoCapabilities.class);
        final MediaFormat format = mock(MediaFormat.class);
        final MockedStatic<MediaFormat> formats;
        final MockedStatic<MediaCodecInfo.CodecCapabilities> levels;
        final MockedConstruction<MediaCodecList> inventories;

        Fixture() {
            this("60");
        }

        Fixture(String fps) {
            this(request("7680x4320", fps, "200", "sdr10"));
        }

        @SuppressWarnings("unchecked")
        Fixture(VideoLab.Request request) {
            this.request = request;
            when(info.isEncoder()).thenReturn(true);
            when(info.isHardwareAccelerated()).thenReturn(true);
            when(info.getName()).thenReturn("c2.qti.hevc.encoder");
            when(info.getSupportedTypes()).thenReturn(new String[]{MediaFormat.MIMETYPE_VIDEO_HEVC});
            when(info.getCapabilitiesForType(anyString())).thenReturn(caps);
            caps.colorFormats = new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface};
            profile.profile = request.profile;
            profile.level = MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4;
            caps.profileLevels = new MediaCodecInfo.CodecProfileLevel[]{profile};
            when(caps.getVideoCapabilities()).thenReturn(video);
            Range<Integer> range = mock(Range.class);
            when(range.contains(anyInt())).thenReturn(false);
            when(video.getSupportedWidths()).thenReturn(range);
            when(video.getSupportedHeights()).thenReturn(range);
            when(video.getBitrateRange()).thenReturn(range);
            when(video.getSupportedFrameRates()).thenReturn(range);
            when(video.getWidthAlignment()).thenReturn(2);
            when(video.getHeightAlignment()).thenReturn(2);
            when(levelCaps.getVideoCapabilities()).thenReturn(levelVideo);
            Range<Integer> levelRate = mock(Range.class);
            when(levelRate.contains(anyInt())).thenReturn(true);
            when(levelVideo.getBitrateRange()).thenReturn(levelRate);
            when(levelVideo.isSizeSupported(anyInt(), anyInt())).thenReturn(true);
            when(levelVideo.areSizeAndRateSupported(anyInt(), anyInt(), anyDouble())).thenReturn(true);
            levels = mockStatic(MediaCodecInfo.CodecCapabilities.class);
            levels.when(() -> MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                    anyString(), anyInt(), anyInt())).thenAnswer(call ->
                    (Integer) call.getArgument(2) == MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4
                            ? null : levelCaps);
            formats = mockStatic(MediaFormat.class);
            formats.when(() -> MediaFormat.createVideoFormat(anyString(), anyInt(), anyInt())).thenReturn(format);
            inventories = mockConstruction(MediaCodecList.class, (list, context) -> {
                assertEquals(MediaCodecList.REGULAR_CODECS, context.arguments().get(0));
                when(list.getCodecInfos()).thenReturn(new MediaCodecInfo[]{info});
            });
        }

        void reject() {
            assertThrows(IllegalArgumentException.class, () -> VideoLab.inspect(request));
        }

        @Override public void close() {
            inventories.close();
            formats.close();
            levels.close();
        }
    }
}
