package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.encoder.VideoLab;

import org.junit.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class SlowMotionMp4MetadataTest {
    @Test public void ownedMp4AtomKeepsCaptureAndPlaybackTimingSeparate() throws Exception {
        Path movie = Files.createTempFile("slow-motion-", ".mp4");
        ByteBuffer header = ByteBuffer.allocate(12)
                .putInt(12)
                .put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put("isom".getBytes(StandardCharsets.US_ASCII));
        Files.write(movie, header.array());
        VideoLab.Request request = new VideoLab.Request(
                "1920x1080", "240", "15", "sdr8", false, true, true);
        VideoCaptureCadence.SlowMotionEvidence cadence =
                new VideoCaptureCadence.SlowMotionEvidence(
                        240, 120, 1_000, 501_000_000, 4_100_000,
                        4_300_000, 240, "CAMERA2_HIGH_SPEED_DIRECT");
        try {
            SlowMotionMp4Metadata.append(
                    movie, request, "CAMERA2_CONSTRAINED_HIGH_SPEED", cadence);

            var metadata = SlowMotionMp4Metadata.read(movie);
            assertEquals(240, metadata.get("captureFpsRequested").getAsInt());
            assertEquals(30, metadata.get("playbackFps").getAsInt());
            assertEquals(8.0, metadata.get("slowdownFactor").getAsDouble(), 0.0);
            assertEquals("MEDIARECORDER_AVC_RETIMING",
                    metadata.get("playbackOwner").getAsString());
            assertEquals("UNVERIFIED",
                    metadata.get("physicalSensorAcquisition").getAsString());
            assertEquals(120,
                    metadata.getAsJsonObject("captureCadence")
                            .get("activeFrames").getAsLong());
            assertThrows(IOException.class, () -> SlowMotionMp4Metadata.append(
                    movie, request, "CAMERA2_CONSTRAINED_HIGH_SPEED", cadence));
        } finally {
            Files.deleteIfExists(movie);
        }
    }

    @Test public void invalidContainerCannotReceiveQualifiedTimingMetadata() throws Exception {
        Path invalid = Files.createTempFile("slow-motion-invalid-", ".mp4");
        Files.write(invalid, "not-an-mp4".getBytes(StandardCharsets.US_ASCII));
        byte[] original = Files.readAllBytes(invalid);
        VideoLab.Request request = new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, true, true);
        VideoCaptureCadence.SlowMotionEvidence cadence =
                new VideoCaptureCadence.SlowMotionEvidence(
                        240, 0, 0, 0, -1, 0, 240,
                        "CAMERA2_HIGH_SPEED_RECORDER_ONLY_UNEXPANDED");
        try {
            assertThrows(IOException.class, () -> SlowMotionMp4Metadata.append(
                    invalid, request, "CAMERA2_CONSTRAINED_HIGH_SPEED", cadence));
            assertArrayEquals(original, Files.readAllBytes(invalid));
        } finally {
            Files.deleteIfExists(invalid);
        }
    }

    @Test public void eofSizedMediaAtomRejectsUnsafeAppend() throws Exception {
        Path movie = Files.createTempFile("slow-motion-stream-", ".mp4");
        ByteBuffer container = ByteBuffer.allocate(20)
                .putInt(12)
                .put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put("isom".getBytes(StandardCharsets.US_ASCII))
                .putInt(0)
                .put("mdat".getBytes(StandardCharsets.US_ASCII));
        Files.write(movie, container.array());
        byte[] original = Files.readAllBytes(movie);
        VideoLab.Request request = new VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, true, true);
        VideoCaptureCadence.SlowMotionEvidence cadence =
                new VideoCaptureCadence.SlowMotionEvidence(
                        240, 0, 0, 0, -1, 0, 240,
                        "CAMERA2_HIGH_SPEED_RECORDER_ONLY_UNEXPANDED");
        try {
            assertThrows(IOException.class, () -> SlowMotionMp4Metadata.append(
                    movie, request, "CAMERA2_CONSTRAINED_HIGH_SPEED", cadence));
            assertArrayEquals(original, Files.readAllBytes(movie));
        } finally {
            Files.deleteIfExists(movie);
        }
    }
}
