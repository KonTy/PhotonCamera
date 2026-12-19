package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodec;

import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class TimelapseMovieEncoderTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void endMarkerCarriesOnlyTheExclusiveTrackEnd() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                4, 1_000, 320, 180, 25, 8_000_000, false);

        MediaCodec.BufferInfo marker =
                TimelapseMovieEncoder.exclusiveEndMarker(spec.exclusiveEndTimeUs());

        assertEquals(0, marker.offset);
        assertEquals(0, marker.size);
        assertEquals(160_000L, marker.presentationTimeUs);
        assertEquals(MediaCodec.BUFFER_FLAG_END_OF_STREAM, marker.flags);
    }

    @Test public void endMarkerRejectsANonpositiveExclusiveEnd() {
        assertThrows(IllegalArgumentException.class,
                () -> TimelapseMovieEncoder.exclusiveEndMarker(0));
    }

    @Test public void muxEndRequiresEveryAcceptedPicture() {
        TimelapseMovieEncoder.requireEncodedFrameCount(4, 4);
        assertThrows(IllegalStateException.class,
                () -> TimelapseMovieEncoder.requireEncodedFrameCount(4, 3));
        assertThrows(IllegalStateException.class,
                () -> TimelapseMovieEncoder.requireEncodedFrameCount(4, 5));
    }

    @Test public void muxEndRequiresEveryExpectedPresentationTimestamp() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                4, 1_000, 320, 180, 25, 8_000_000, false);

        assertEquals(0, TimelapseMovieEncoder.outputFrameIndex(spec, 0));
        assertEquals(3, TimelapseMovieEncoder.outputFrameIndex(spec, 120_000));
        assertEquals(-1, TimelapseMovieEncoder.outputFrameIndex(spec, 100_000));
        assertEquals(-1, TimelapseMovieEncoder.outputFrameIndex(spec, 160_000));
    }

    @Test public void firstMuxedPictureMustBeAKeyFrame() {
        TimelapseMovieEncoder.requireFirstSampleIsKeyFrame(
                0, MediaCodec.BUFFER_FLAG_KEY_FRAME);
        TimelapseMovieEncoder.requireFirstSampleIsKeyFrame(1, 0);
        assertThrows(IllegalStateException.class,
                () -> TimelapseMovieEncoder.requireFirstSampleIsKeyFrame(0, 0));
    }

    @Test public void temporaryOutputNeverOverwritesAnExistingDestination()
            throws Exception {
        Path destination = temporary.getRoot().toPath().resolve("movie.mp4");
        byte[] original = new byte[]{1, 2, 3};
        Files.write(destination, original);

        assertThrows(IOException.class,
                () -> TimelapseMovieEncoder.createTemporaryOutput(destination));
        assertTrue(Arrays.equals(original, Files.readAllBytes(destination)));

        Path owned = destination.resolveSibling("owned.tmp");
        Files.write(owned, new byte[]{4, 5, 6});
        assertThrows(IOException.class,
                () -> TimelapseMovieEncoder.publishTemporaryOutput(owned, destination));
        assertTrue(Arrays.equals(original, Files.readAllBytes(destination)));
        assertTrue(Files.exists(owned));
    }

    @Test public void nightSkyDeflickerScalesRgbAndPreservesAlpha() {
        ByteBuffer rgba = ByteBuffer.allocateDirect(8);
        rgba.put((byte) 100).put((byte) 50).put((byte) 25).put((byte) 7);
        rgba.put((byte) 200).put((byte) 150).put((byte) 100).put((byte) 9);

        TimelapseMovieEncoder.applyNightSkyDeflicker(rgba, 1.1);
        rgba.position(0);

        assertEquals(110, Byte.toUnsignedInt(rgba.get()));
        assertEquals(55, Byte.toUnsignedInt(rgba.get()));
        assertEquals(28, Byte.toUnsignedInt(rgba.get()));
        assertEquals(7, Byte.toUnsignedInt(rgba.get()));
        assertEquals(220, Byte.toUnsignedInt(rgba.get()));
        assertEquals(165, Byte.toUnsignedInt(rgba.get()));
        assertEquals(110, Byte.toUnsignedInt(rgba.get()));
        assertEquals(9, Byte.toUnsignedInt(rgba.get()));
    }
}
