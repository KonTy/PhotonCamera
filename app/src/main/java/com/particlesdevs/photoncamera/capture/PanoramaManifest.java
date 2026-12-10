package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.particlesdevs.photoncamera.processing.PanoramaStitcher;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;

public final class PanoramaManifest {
    private PanoramaManifest() {}

    public static Path pathForOutput(Path output) {
        Objects.requireNonNull(output);
        String name = output.getFileName() == null
                ? "panorama.jpg" : output.getFileName().toString();
        return output.resolveSibling(name + ".json");
    }

    public static Path write(PanoramaCaptureSession session, PanoramaStitcher.Result result)
            throws IOException {
        Objects.requireNonNull(session);
        Objects.requireNonNull(result);
        List<PanoramaCaptureSession.Frame> frames = session.frames();
        if (frames.size() != result.frames())
            throw new IllegalArgumentException("Panorama result frame count is incomplete");
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("mode", "panorama");
        root.addProperty("output_file", result.output().getFileName().toString());
        root.addProperty("frame_count", frames.size());
        root.addProperty("width", result.width());
        root.addProperty("height", result.height());
        root.addProperty("field_of_view_degrees", session.spec().fieldOfViewDegrees(session.sweepAxis()));
        root.addProperty("overlap_percent", session.spec().overlapPercent());
        root.addProperty("sweep_axis", session.sweepAxis().name().toLowerCase(java.util.Locale.ROOT));
        root.addProperty("sweep_direction", session.sweepDirection());
        JsonArray sources = new JsonArray();
        for (PanoramaCaptureSession.Frame frame : frames) {
            JsonObject entry = new JsonObject();
            entry.addProperty("index", frame.index());
            entry.addProperty("still_file", frame.source().getFileName().toString());
            entry.addProperty("capture_timestamp_ns", frame.captureTimestampNs());
            entry.addProperty("yaw_degrees", frame.yawDegrees());
            entry.addProperty("pitch_degrees", frame.pitchDegrees());
            entry.addProperty("roll_degrees", frame.rollDegrees());
            sources.add(entry);
        }
        root.add("frames", sources);
        Path manifest = pathForOutput(result.output());
        Path temporary = SharedMediaOutput.createTemporary(manifest, ".tmp");
        try {
            Files.write(temporary, root.toString().getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
            SharedMediaOutput.publish(temporary, manifest);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return manifest;
    }
}
