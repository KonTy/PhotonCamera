package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;

/** Render provenance for a completed normal timelapse movie. */
public final class TimelapseManifest {
    private TimelapseManifest() {}

    public static Path pathForMovie(Path movie) {
        Objects.requireNonNull(movie);
        String name = movie.getFileName() == null ? "timelapse.mp4" : movie.getFileName().toString();
        return movie.resolveSibling(name + ".json");
    }

    public static Path write(TimelapseCaptureSession session, Path movie) throws IOException {
        Objects.requireNonNull(session);
        Objects.requireNonNull(movie);
        if (session.spec().nightSky())
            throw new IllegalArgumentException("Use Night-sky manifest for Night timelapse");
        TimelapseCaptureSpec spec = session.renderSpec();
        List<Path> frames = session.frames();
        if (!TimelapseRules.renderable(frames.size()))
            throw new IllegalArgumentException("Timelapse render provenance is incomplete");
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("variant", "normal");
        root.addProperty("movie_file", movie.getFileName().toString());
        root.addProperty("frame_count", frames.size());
        root.addProperty("interval_ms", spec.intervalMillis());
        root.addProperty("planned_interval_ms", session.spec().intervalMillis());
        root.addProperty("planned_frame_count", session.spec().frameCount());
        root.addProperty("output_fps", spec.outputFps());
        root.addProperty("width", spec.outputWidth());
        root.addProperty("height", spec.outputHeight());
        root.addProperty("bitrate_bps", spec.bitrateBps());
        root.addProperty("mime", spec.mimeType());
        JsonArray encoded = new JsonArray();
        for (int index = 0; index < frames.size(); index++) {
            JsonObject frame = new JsonObject();
            frame.addProperty("frame_index", index);
            frame.addProperty("still_file", frames.get(index).getFileName().toString());
            frame.addProperty("presentation_time_ns", spec.presentationTimeNs(index));
            encoded.add(frame);
        }
        root.add("frames", encoded);
        Path manifest = pathForMovie(movie);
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
