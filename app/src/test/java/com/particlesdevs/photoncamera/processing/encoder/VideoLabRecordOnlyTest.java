package com.particlesdevs.photoncamera.processing.encoder;

import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.DynamicRangeProfiles;
import android.view.Surface;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class VideoLabRecordOnlyTest {
    private VideoLab.Request request(String color, boolean recordOnly) {
        return new VideoLab.Request("7680x4320", "30", "50", color, true, recordOnly);
    }

    @Test public void defaultOffAndSdrCannotMasqueradeAsHdr() {
        assertFalse(new VideoLab.Request("7680x4320", "30", "50", "hlg10", true).recordOnlyHdr);
        assertThrows(IllegalArgumentException.class, () -> request("sdr8", true));
        assertThrows(IllegalArgumentException.class, () -> request("sdr10", true));
    }

    @Test public void recordOnlyHdrDoesNotRequireStandardPreviewCompatibility() {
        for (String color : new String[]{"hlg10", "hdr10"}) {
            VideoLab.Request r = request(color, true);
            DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
            when(profiles.getSupportedProfiles()).thenReturn(Collections.singleton(r.dynamicRange()));
            when(profiles.getProfileCaptureRequestConstraints(anyLong()))
                    .thenReturn(Collections.singleton(r.dynamicRange()));
            assertEquals(r.dynamicRange(), VideoLab.requireDynamicRange(r, true, profiles));
            verify(profiles, never()).getProfileCaptureRequestConstraints(anyLong());
            assertThrows(IllegalArgumentException.class,
                    () -> VideoLab.requireDynamicRange(request(color, false), true, profiles));
        }
    }

    @Test public void exactProfileAndTenBitRemainRequiredWithoutFallback() {
        VideoLab.Request r = request("hdr10", true);
        DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
        when(profiles.getSupportedProfiles()).thenReturn(Collections.singleton(DynamicRangeProfiles.HLG10));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, true, profiles));
        when(profiles.getSupportedProfiles()).thenReturn(Collections.singleton(DynamicRangeProfiles.HDR10));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, false, profiles));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requireDynamicRange(r, true, null));
    }

    @Test public void recordOnlyOutputsAndRequestOmitPreviewAndRetainOwnedRecorder() {
        VideoLab.Request r = request("hlg10", true);
        Surface preview = mock(Surface.class), recorder = mock(Surface.class);
        CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
        assertEquals(Collections.singletonList(recorder), VideoLab.recordingOutputs(r, preview, recorder));
        VideoLab.addRecordingTargets(r, builder, preview, recorder);
        verify(builder, never()).addTarget(preview);
        verify(builder, times(1)).addTarget(recorder);
        verifyNoMoreInteractions(builder);
        verifyNoInteractions(preview, recorder);
    }

    @Test public void normalLabOutputAndPreviewMembershipRemainUnchanged() {
        for (String color : new String[]{"sdr8", "sdr10", "hlg10", "hdr10"}) {
            VideoLab.Request r = request(color, false);
            Surface preview = mock(Surface.class), recorder = mock(Surface.class);
            CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
            assertEquals(Arrays.asList(preview, recorder), VideoLab.recordingOutputs(r, preview, recorder));
            VideoLab.addRecordingTargets(r, builder, preview, recorder);
            verify(builder).addTarget(preview);
            verify(builder).addTarget(recorder);
            verifyNoMoreInteractions(builder);
        }
    }

    @Test public void explicitSlowMotionUsesOnlyRecorderWithoutClaimingHdr() {
        for (String resolution : new String[]{"1280x720", "1920x1080"}) {
            VideoLab.Request r = new VideoLab.Request(
                    resolution, "240", "15", "sdr8", false, true, true);
            assertTrue(r.recordOnly);
            assertFalse(r.recordOnlyHdr);
            assertEquals(DynamicRangeProfiles.STANDARD,
                    VideoLab.requireDynamicRange(r, false, null));
            Surface preview = mock(Surface.class), recorder = mock(Surface.class);
            CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
            assertEquals(Collections.singletonList(recorder),
                    VideoLab.recordingOutputs(r, preview, recorder));
            VideoLab.addRecordingTargets(r, builder, preview, recorder);
            verify(builder, never()).addTarget(preview);
            verify(builder).addTarget(recorder);
            verifyNoMoreInteractions(builder);
        }
    }

    @Test public void regularSlowMotionRequiresExplicitSingleEncoderAndPreservesSdrRouting() {
        for (String resolution : new String[]{"1280x720", "1920x1080"}) {
            VideoLab.Request r = new VideoLab.Request(
                    resolution, "240", "15", "sdr8", false, true, true, true);
            Surface preview = mock(Surface.class), recorder = mock(Surface.class);
            CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
            assertTrue(r.regularSlowMotion);
            assertEquals(Collections.singletonList(recorder), VideoLab.recordingOutputs(r, preview, recorder));
            VideoLab.addRecordingTargets(r, builder, preview, recorder);
            verify(builder, never()).addTarget(preview);
            verify(builder).addTarget(recorder);
            assertEquals(30, r.playbackFps);
        }
        assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, false, true, true));
        assertThrows(IllegalArgumentException.class, () -> new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", true, true, false, true));
        assertThrows(IllegalArgumentException.class, () -> VideoLab.requirePreset(
                "1280x720|240|15|sdr8|true|slow_unknown"));
    }
}
