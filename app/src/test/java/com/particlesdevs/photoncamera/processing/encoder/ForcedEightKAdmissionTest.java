package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.util.Range;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ForcedEightKAdmissionTest {
    @Test public void forcedChoiceIsDistinctFromOrdinaryResolutions() {
        assertNotEquals(VideoCodecSupport.EIGHT_K_OUTPUT, VideoCodecSupport.FORCED_EIGHT_K_OUTPUT);
        assertTrue(VideoCodecSupport.isEightKOutput(VideoCodecSupport.EIGHT_K_OUTPUT));
        assertTrue(VideoCodecSupport.isEightKOutput(VideoCodecSupport.FORCED_EIGHT_K_OUTPUT));
        assertFalse(VideoCodecSupport.isEightKOutput("3840x2160"));
        assertFalse(VideoCodecSupport.isEightKOutput(null));
    }

    @Test public void explicitForcedSizeKeepsUnsupportedClassificationAndOtherFormatKeys() {
        try (CodecFixture f = new CodecFixture()) {
            VideoCodecSupport.SurfaceEncoder selected = f.admit();
            assertEquals("c2.qti.hevc.encoder", selected.name);
            assertEquals(f.profile.level, selected.level);
            assertTrue(selected.sizeOverrideUsed);
            verify(f.video).isSizeSupported(7680, 4320);
            verify(f.bitrate).contains(50_000_000);
            verify(f.caps).isFormatSupported(f.format);
            verify(f.format).setInteger(MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
            verify(f.format).setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            verify(f.format).setInteger(MediaFormat.KEY_FRAME_RATE, 30);
            verify(f.format).setInteger(MediaFormat.KEY_BIT_RATE, 50_000_000);
            verify(f.format).setInteger(MediaFormat.KEY_LEVEL, f.profile.level);
            assertEquals(1, f.copies.constructed().size());
            MediaFormat copy = f.copies.constructed().get(0);
            verify(copy).removeKey(MediaFormat.KEY_WIDTH);
            verify(copy).removeKey(MediaFormat.KEY_HEIGHT);
            verifyNoMoreInteractions(copy);
            verify(f.caps).isFormatSupported(copy);
        }
    }

    @Test public void nonForcedChoiceStillRejectsSameUnadvertisedSize() {
        try (CodecFixture f = new CodecFixture()) {
            assertThrows(IllegalArgumentException.class,
                    () -> VideoCodecSupport.requireHevcMainSurfaceEncoder(
                            7680, 4320, 30, 50_000_000));
            assertTrue(f.copies.constructed().isEmpty());
        }
    }

    @Test public void forcedPrototypeNeverSubstitutesSizeFpsOrBitrate() {
        try (MockedConstruction<MediaCodecList> lists = mockConstruction(MediaCodecList.class)) {
            for (int[] request : new int[][]{
                    {3840, 4320, 30, 50_000_000}, {7680, 2160, 30, 50_000_000},
                    {7680, 4320, 24, 50_000_000}, {7680, 4320, 60, 50_000_000},
                    {7680, 4320, 30, 30_000_000}, {7680, 4320, 30, 80_000_000},
                    {7680, 4320, 30, 130_000_000}}) {
                assertThrows(IllegalArgumentException.class,
                        () -> VideoCodecSupport.requireForcedEightKSurfaceEncoder(
                                request[0], request[1], request[2], request[3]));
            }
            assertTrue(lists.constructed().isEmpty());
        }
    }

    @Test public void anotherEncoderCannotSupplyTheException() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.info.getName()).thenReturn("c2.qti.hevc.encoder.cq");
            f.reject();
            verify(f.info, never()).getCapabilitiesForType(anyString());
        }
    }

    @Test public void softwareOrUnidentifiedHardwareCannotSupplyTheException() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.info.isHardwareAccelerated()).thenReturn(false);
            f.reject();
        }
    }

    @Test public void decoderIsNotAnEncoderCandidate() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.info.isEncoder()).thenReturn(false);
            f.reject();
        }
    }

    @Test public void hevcMimeIsStillRequired() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.info.getSupportedTypes()).thenReturn(new String[]{MediaFormat.MIMETYPE_VIDEO_AVC});
            f.reject();
        }
    }

    @Test public void surfaceSupportIsStillRequired() {
        try (CodecFixture f = new CodecFixture()) {
            f.caps.colorFormats = new int[]{19};
            f.reject();
        }
    }

    @Test public void selected50MbpsMustFitThisActualCodecRange() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.bitrate.contains(50_000_000)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void independentWidthAndHeightMustBothBeAdvertised() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.widths.contains(7680)).thenReturn(false);
            f.reject();
        }
        try (CodecFixture f = new CodecFixture()) {
            when(f.heights.contains(4320)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void independentDimensionAlignmentCannotBeBypassed() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.video.getWidthAlignment()).thenReturn(1024);
            f.reject();
        }
        try (CodecFixture f = new CodecFixture()) {
            when(f.video.getHeightAlignment()).thenReturn(1024);
            f.reject();
        }
        try (CodecFixture f = new CodecFixture()) {
            when(f.video.getWidthAlignment()).thenReturn(0);
            f.reject();
        }
    }

    @Test public void advertisedFrameRateRangeCannotBeBypassed() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.frameRates.contains(30)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void rateOnlyFailureIsNotAResolutionException() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.video.isSizeSupported(7680, 4320)).thenReturn(true);
            f.reject();
            assertTrue(f.copies.constructed().isEmpty());
        }
    }

    @Test public void main10CannotSubstituteForMain() {
        try (CodecFixture f = new CodecFixture()) {
            f.profile.profile = MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10;
            f.reject();
        }
    }

    @Test public void adequateMainLevelSizeAndRateAreStillRequired() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.levelVideo.areSizeAndRateSupported(7680, 4320, 30)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void adequateMainLevelBitrateIsStillRequired() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.levelBitrate.contains(50_000_000)).thenReturn(false);
            f.reject();
        }
    }

    @Test public void unrelatedWholeFormatFailureIsNotIgnored() {
        try (CodecFixture f = new CodecFixture()) {
            f.nonDimensionFormatSupported = false;
            f.reject();
            assertEquals(1, f.copies.constructed().size());
        }
    }

    @Test public void contradictorySizeAndFullFormatReportsAreRejected() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.caps.isFormatSupported(f.format)).thenReturn(true);
            f.reject();
        }
    }

    @Test public void advertisedSupportDoesNotGetRelabelledUnsupported() {
        try (CodecFixture f = new CodecFixture()) {
            when(f.video.areSizeAndRateSupported(7680, 4320, 30)).thenReturn(true);
            when(f.caps.isFormatSupported(f.format)).thenReturn(true);
            assertFalse(f.admit().sizeOverrideUsed);
            assertTrue(f.copies.constructed().isEmpty());
        }
    }

    @SuppressWarnings("unchecked")
    private static final class CodecFixture implements AutoCloseable {
        final MediaCodecInfo info = mock(MediaCodecInfo.class);
        final MediaCodecInfo.CodecCapabilities caps = mock(MediaCodecInfo.CodecCapabilities.class);
        final MediaCodecInfo.VideoCapabilities video = mock(MediaCodecInfo.VideoCapabilities.class);
        final MediaCodecInfo.CodecCapabilities levelCaps = mock(MediaCodecInfo.CodecCapabilities.class);
        final MediaCodecInfo.VideoCapabilities levelVideo = mock(MediaCodecInfo.VideoCapabilities.class);
        final MediaCodecInfo.CodecProfileLevel profile = new MediaCodecInfo.CodecProfileLevel();
        final MediaFormat format = mock(MediaFormat.class);
        final Range<Integer> widths = mock(Range.class);
        final Range<Integer> heights = mock(Range.class);
        final Range<Integer> bitrate = mock(Range.class);
        final Range<Integer> levelBitrate = mock(Range.class);
        final Range<Integer> frameRates = mock(Range.class);
        boolean nonDimensionFormatSupported = true;
        final MockedConstruction<MediaCodecList> lists;
        final MockedStatic<MediaFormat> formats;
        final MockedConstruction<MediaFormat> copies;
        final MockedStatic<MediaCodecInfo.CodecCapabilities> levels;

        CodecFixture() {
            when(info.getName()).thenReturn("c2.qti.hevc.encoder");
            when(info.isEncoder()).thenReturn(true);
            when(info.isHardwareAccelerated()).thenReturn(true);
            when(info.getSupportedTypes()).thenReturn(new String[]{MediaFormat.MIMETYPE_VIDEO_HEVC});
            when(info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)).thenReturn(caps);
            caps.colorFormats = new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface};
            profile.profile = MediaCodecInfo.CodecProfileLevel.HEVCProfileMain;
            profile.level = MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62;
            caps.profileLevels = new MediaCodecInfo.CodecProfileLevel[]{profile};
            when(caps.getVideoCapabilities()).thenReturn(video);
            when(video.getSupportedWidths()).thenReturn(widths);
            when(video.getSupportedHeights()).thenReturn(heights);
            when(video.getWidthAlignment()).thenReturn(2);
            when(video.getHeightAlignment()).thenReturn(2);
            when(video.getBitrateRange()).thenReturn(bitrate);
            when(video.getSupportedFrameRates()).thenReturn(frameRates);
            when(widths.contains(7680)).thenReturn(true);
            when(heights.contains(4320)).thenReturn(true);
            when(bitrate.contains(50_000_000)).thenReturn(true);
            when(frameRates.contains(30)).thenReturn(true);
            when(levelCaps.getVideoCapabilities()).thenReturn(levelVideo);
            when(levelVideo.areSizeAndRateSupported(7680, 4320, 30)).thenReturn(true);
            when(levelVideo.getBitrateRange()).thenReturn(levelBitrate);
            when(levelBitrate.contains(50_000_000)).thenReturn(true);
            lists = mockConstruction(MediaCodecList.class, (list, context) -> {
                assertEquals(Integer.valueOf(MediaCodecList.REGULAR_CODECS), context.arguments().get(0));
                when(list.getCodecInfos()).thenReturn(new MediaCodecInfo[]{info});
            });
            formats = mockStatic(MediaFormat.class);
            formats.when(() -> MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_HEVC, 7680, 4320)).thenReturn(format);
            copies = mockConstruction(MediaFormat.class, (copy, context) -> {
                assertSame(format, context.arguments().get(0));
                when(caps.isFormatSupported(copy)).thenAnswer(call -> nonDimensionFormatSupported);
            });
            levels = mockStatic(MediaCodecInfo.CodecCapabilities.class);
            levels.when(() -> MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                    MediaFormat.MIMETYPE_VIDEO_HEVC, profile.profile, profile.level)).thenReturn(levelCaps);
        }

        VideoCodecSupport.SurfaceEncoder admit() {
            return VideoCodecSupport.requireForcedEightKSurfaceEncoder(
                    7680, 4320, 30, 50_000_000);
        }

        void reject() {
            assertThrows(IllegalArgumentException.class, this::admit);
        }

        @Override public void close() {
            levels.close();
            copies.close();
            formats.close();
            lists.close();
        }
    }
}
