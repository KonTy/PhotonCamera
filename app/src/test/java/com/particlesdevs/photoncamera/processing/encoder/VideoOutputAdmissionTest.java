package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.PersistableBundle;
import android.util.Range;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoOutputAdmissionTest {
    @Test public void exactEightKSettingsAreAccepted() {
        VideoCodecSupport.requireEightKSettings(true, false, 2, 0, 80);
    }

    @Test public void noImplicitCodecHdrFpsSessionOrBitrateFallback() {
        assertThrows(IllegalArgumentException.class,
                () -> VideoCodecSupport.requireEightKSettings(false, false, 2, 0, 80));
        assertThrows(IllegalArgumentException.class,
                () -> VideoCodecSupport.requireEightKSettings(true, true, 2, 0, 80));
        for (int fps : new int[]{0, 4, 5, 6, 7}) {
            assertThrows(IllegalArgumentException.class,
                    () -> VideoCodecSupport.requireEightKSettings(true, false, fps, 0, 80));
        }
        assertThrows(IllegalArgumentException.class,
                () -> VideoCodecSupport.requireEightKSettings(true, false, 2, 32768, 80));
        for (int bitrate : new int[]{29, 201}) {
            assertThrows(IllegalArgumentException.class,
                    () -> VideoCodecSupport.requireEightKSettings(true, false, 2, 0, bitrate));
        }
    }

    @Test public void oneCompleteSurfaceMainFormatIsRequired() {
        checkFormat(true, true, true, true, true, true);
    }

    @Test public void sizeRateIsNotReplacedByCodecPresence() {
        checkFormat(false, true, true, true, true, false);
    }

    @Test public void bitrateIsNotTakenFromAnotherEncoder() {
        checkFormat(true, false, true, true, true, false);
    }

    @Test public void onlyMain10DoesNotQualifyMainSdr() {
        checkFormat(true, true, false, true, true, false);
    }

    @Test public void byteBufferOnlyDoesNotQualifySurface() {
        checkFormat(true, true, true, false, true, false);
    }

    @Test public void advertisedLevelMustAlsoFitTheRequestedFormat() {
        checkFormat(true, true, true, true, false, false);
    }

    @Test public void preparedVideoAndAudioMustRemainUnchanged() {
        checkMetrics(-1, false);
    }

    @Test public void recorderSideAudioOrVideoClippingIsNotAccepted() {
        for (int field = 0; field < 7; field++) checkMetrics(field, false);
    }

    @Test public void missingMetricsAreUnknownNotRequestedValues() {
        checkMetrics(0, true);
        assertThrows(IllegalArgumentException.class,
                () -> VideoCodecSupport.requirePreparedMetrics(
                        null, 7680, 4320, 30, 80_000_000, 128_000, 2, 48_000));
    }

    @Test public void silentVideoStillRequiresExactReportedPlaybackFormat() {
        PersistableBundle metrics = mock(PersistableBundle.class);
        String[] keys = {MediaRecorder.MetricsConstants.WIDTH, MediaRecorder.MetricsConstants.HEIGHT,
                MediaRecorder.MetricsConstants.FRAMERATE, MediaRecorder.MetricsConstants.VIDEO_BITRATE};
        int[] values = {1280, 720, 30, 15_000_000};
        for (int i = 0; i < keys.length; i++) {
            when(metrics.containsKey(keys[i])).thenReturn(true);
            when(metrics.getInt(keys[i])).thenReturn(values[i]);
        }
        VideoCodecSupport.requirePreparedVideoMetrics(metrics, 1280, 720, 30, 15_000_000);
        when(metrics.getInt(MediaRecorder.MetricsConstants.FRAMERATE)).thenReturn(240);
        assertThrows(IllegalArgumentException.class, () ->
                VideoCodecSupport.requirePreparedVideoMetrics(metrics, 1280, 720, 30, 15_000_000));
        when(metrics.getInt(MediaRecorder.MetricsConstants.FRAMERATE)).thenReturn(30);
        when(metrics.containsKey(MediaRecorder.MetricsConstants.FRAMERATE)).thenReturn(false);
        assertThrows(IllegalArgumentException.class, () ->
                VideoCodecSupport.requirePreparedVideoMetrics(metrics, 1280, 720, 30, 15_000_000));
    }

    private void checkMetrics(int changed, boolean missing) {
        PersistableBundle metrics = mock(PersistableBundle.class);
        String[] keys = {MediaRecorder.MetricsConstants.WIDTH, MediaRecorder.MetricsConstants.HEIGHT,
                MediaRecorder.MetricsConstants.FRAMERATE, MediaRecorder.MetricsConstants.VIDEO_BITRATE,
                MediaRecorder.MetricsConstants.AUDIO_BITRATE, MediaRecorder.MetricsConstants.AUDIO_CHANNELS,
                MediaRecorder.MetricsConstants.AUDIO_SAMPLERATE};
        int[] requested = {7680, 4320, 30, 80_000_000, 128_000, 2, 48_000};
        for (int i = 0; i < keys.length; i++) {
            when(metrics.containsKey(keys[i])).thenReturn(!(missing && changed == i));
            when(metrics.getInt(keys[i])).thenReturn(requested[i] - (changed == i ? 1 : 0));
        }
        if (changed < 0) {
            VideoCodecSupport.requirePreparedMetrics(
                    metrics, 7680, 4320, 30, 80_000_000, 128_000, 2, 48_000);
        } else {
            assertThrows(IllegalArgumentException.class,
                    () -> VideoCodecSupport.requirePreparedMetrics(
                            metrics, 7680, 4320, 30, 80_000_000, 128_000, 2, 48_000));
        }
    }

    @SuppressWarnings("unchecked")
    private void checkFormat(boolean sizeRate, boolean bitrate, boolean main,
                             boolean surface, boolean levelFits, boolean accepted) {
        MediaCodecInfo info = mock(MediaCodecInfo.class);
        MediaCodecInfo.CodecCapabilities caps = mock(MediaCodecInfo.CodecCapabilities.class);
        MediaCodecInfo.CodecCapabilities levelCaps = mock(MediaCodecInfo.CodecCapabilities.class);
        MediaCodecInfo.VideoCapabilities video = mock(MediaCodecInfo.VideoCapabilities.class);
        MediaCodecInfo.VideoCapabilities levelVideo = mock(MediaCodecInfo.VideoCapabilities.class);
        Range<Integer> range = mock(Range.class);
        when(range.contains(80_000_000)).thenReturn(bitrate);
        when(video.getBitrateRange()).thenReturn(range);
        when(levelVideo.getBitrateRange()).thenReturn(range);
        when(video.areSizeAndRateSupported(7680, 4320, 30)).thenReturn(sizeRate);
        when(levelVideo.areSizeAndRateSupported(7680, 4320, 30)).thenReturn(levelFits);
        when(caps.getVideoCapabilities()).thenReturn(video);
        when(levelCaps.getVideoCapabilities()).thenReturn(levelVideo);
        caps.colorFormats = surface
                ? new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface} : new int[]{19};
        MediaCodecInfo.CodecProfileLevel profile = new MediaCodecInfo.CodecProfileLevel();
        profile.profile = main ? MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
                : MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10;
        profile.level = MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel6;
        caps.profileLevels = new MediaCodecInfo.CodecProfileLevel[]{profile};
        when(info.isEncoder()).thenReturn(true);
        when(info.getName()).thenReturn("test.hevc.encoder");
        when(info.getSupportedTypes()).thenReturn(new String[]{MediaFormat.MIMETYPE_VIDEO_HEVC});
        when(info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC)).thenReturn(caps);
        MediaFormat format = mock(MediaFormat.class);
        when(caps.isFormatSupported(format)).thenReturn(true);
        try (MockedConstruction<MediaCodecList> lists = mockConstruction(MediaCodecList.class,
                     (list, context) -> when(list.getCodecInfos()).thenReturn(new MediaCodecInfo[]{info}));
             MockedStatic<MediaFormat> formats = mockStatic(MediaFormat.class);
             MockedStatic<MediaCodecInfo.CodecCapabilities> levels =
                     mockStatic(MediaCodecInfo.CodecCapabilities.class)) {
            formats.when(() -> MediaFormat.createVideoFormat(
                    MediaFormat.MIMETYPE_VIDEO_HEVC, 7680, 4320)).thenReturn(format);
            levels.when(() -> MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                    MediaFormat.MIMETYPE_VIDEO_HEVC, profile.profile, profile.level)).thenReturn(levelCaps);
            if (accepted) {
                VideoCodecSupport.SurfaceEncoder chosen =
                        VideoCodecSupport.requireHevcMainSurfaceEncoder(7680, 4320, 30, 80_000_000);
                assertEquals("test.hevc.encoder", chosen.name);
                assertEquals(profile.level, chosen.level);
                verify(format).setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
                verify(format).setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                verify(format).setInteger(MediaFormat.KEY_BIT_RATE, 80_000_000);
            } else {
                assertThrows(IllegalArgumentException.class,
                        () -> VideoCodecSupport.requireHevcMainSurfaceEncoder(
                                7680, 4320, 30, 80_000_000));
            }
        }
    }
}
