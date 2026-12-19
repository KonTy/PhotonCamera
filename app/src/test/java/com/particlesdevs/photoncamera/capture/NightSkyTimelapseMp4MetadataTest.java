package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonObject;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.*;

public class NightSkyTimelapseMp4MetadataTest {
    @Test public void movieKeepsCaptureSlotsAndPlaybackTimingInOneMp4() throws Exception {
        Path movie = Files.createTempFile("night-sky-metadata-", ".mp4");
        ByteBuffer ftyp = ByteBuffer.allocate(12)
                .putInt(12)
                .put("ftyp".getBytes(StandardCharsets.US_ASCII))
                .put("isom".getBytes(StandardCharsets.US_ASCII));
        Files.write(movie, ftyp.array());
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                4, 45_000, 1920, 1080, 30, 10_000_000, true);
        try {
            NightSkyTimelapseMp4Metadata.append(movie, spec);
            JsonObject metadata = NightSkyTimelapseMp4Metadata.read(movie);
            assertEquals(45_000,
                    metadata.get("captureIntervalMs").getAsLong());
            assertEquals(30, metadata.get("playbackFps").getAsInt());
            assertEquals(1350.0,
                    metadata.get("captureToPlaybackSpeed").getAsDouble(), 0.0);
            assertEquals("OWNED_INTERVAL_SCHEDULE",
                    metadata.get("captureTimingSource").getAsString());
            assertEquals("UNVERIFIED",
                    metadata.get("physicalSkyAcceptance").getAsString());
        } finally {
            Files.deleteIfExists(movie);
        }
    }
}
