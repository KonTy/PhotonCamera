package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** One owned MP4 UUID atom separates Night-sky capture slots from playback PTS. */
public final class NightSkyTimelapseMp4Metadata {
    private static final byte[] USER_TYPE = {
            (byte) 0x8d, (byte) 0x8a, (byte) 0x72, (byte) 0x2a,
            (byte) 0xaa, (byte) 0x4e, (byte) 0x4a, (byte) 0x1d,
            (byte) 0x9e, (byte) 0x3b, (byte) 0x01, (byte) 0xf4,
            (byte) 0xc5, (byte) 0x27, (byte) 0x60, (byte) 0xb5};

    private NightSkyTimelapseMp4Metadata() {}

    public static void append(
            Path output, TimelapseCaptureSpec spec) throws IOException {
        if (!Files.isRegularFile(output) || spec == null || !spec.nightSky())
            throw new IOException("Night-sky MP4 metadata owner is unavailable");
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("mode", "NIGHT_SKY_TIMELAPSE");
        root.addProperty("frameCount", spec.frameCount());
        root.addProperty("captureIntervalMs", spec.intervalMillis());
        root.addProperty("captureDurationMs", spec.captureDurationMillis());
        root.addProperty("playbackFps", spec.outputFps());
        root.addProperty("playbackDurationSeconds", spec.outputDurationSeconds());
        root.addProperty("captureToPlaybackSpeed", spec.intervalMillis()
                * spec.outputFps() / 1000.0);
        root.addProperty("captureTimingSource", "OWNED_INTERVAL_SCHEDULE");
        root.addProperty("playbackTimingSource", "MEDIA_CODEC_TIMELAPSE_PTS");
        root.addProperty("physicalSkyAcceptance", "UNVERIFIED");
        SlowMotionMp4Metadata.appendOwned(output, USER_TYPE, root);
    }

    static JsonObject read(Path output) throws IOException {
        return SlowMotionMp4Metadata.readOwned(output, USER_TYPE);
    }
}
