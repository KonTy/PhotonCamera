package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.particlesdevs.photoncamera.processing.NightStackResult;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Objects;

/** Durable source proof for every rendered frame in a Night-sky timelapse. */
public final class NightSkyTimelapseManifest {
    private NightSkyTimelapseManifest() {}

    public static Path pathForMovie(Path movie) {
        Objects.requireNonNull(movie);
        String name = movie.getFileName() == null ? "timelapse.mp4" : movie.getFileName().toString();
        return movie.resolveSibling(name + ".json");
    }

    public static Path write(TimelapseCaptureSession session, Path movie) throws IOException {
        Objects.requireNonNull(session);
        Objects.requireNonNull(movie);
        if (!session.spec().nightSky())
            throw new IllegalArgumentException("Night-sky manifest requires a Night-sky session");
        List<Path> frames = session.frames();
        List<NightStackResult> stacks = session.nightStacks();
        if (frames.size() != stacks.size() || frames.size() < 2)
            throw new IllegalArgumentException("Night-sky provenance is incomplete");

        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("variant", "night-sky");
        root.addProperty("movie_file", movie.getFileName().toString());
        root.addProperty("frame_count", frames.size());
        root.addProperty("capture_interval_ms", session.spec().intervalMillis());
        root.addProperty("output_fps", session.spec().outputFps());
        root.addProperty("capture_to_playback_speed",
                session.spec().intervalMillis()
                        * session.spec().outputFps() / 1000.0);
        root.addProperty("physical_sky_acceptance", "UNVERIFIED");
        NightSkyTimelapsePlan plan = session.nightSkyPlan();
        if (plan != null) {
            JsonObject planned = new JsonObject();
            planned.addProperty("fixed_focus_diopters", plan.fixedFocusDiopters());
            planned.addProperty("target_mean_luma", plan.targetMeanLuma());
            planned.addProperty(
                    "exposure_ns", plan.slots().get(0).exposure().exposureNs());
            planned.addProperty("iso", plan.slots().get(0).exposure().iso());
            planned.addProperty("minimum_exposure_ns", plan.minimumExposureNs());
            planned.addProperty("maximum_exposure_ns", plan.maximumExposureNs());
            planned.addProperty("minimum_iso", plan.minimumIso());
            planned.addProperty("maximum_iso", plan.maximumIso());
            root.add("exposure_plan", planned);
        }
        JsonArray encodedFrames = new JsonArray();
        for (int index = 0; index < frames.size(); index++) {
            NightStackResult stack = stacks.get(index);
            if (!stack.qualifiesForMovieFrame(2))
                throw new IllegalArgumentException("Night-sky manifest contains unqualified proof");
            JsonObject frame = new JsonObject();
            frame.addProperty("frame_index", index);
            frame.addProperty("still_file", frames.get(index).getFileName().toString());
            frame.addProperty("aligned", stack.aligned());
            frame.addProperty("contributors", stack.contributors());
            JsonArray timestamps = new JsonArray();
            for (Long timestamp : stack.timestamps()) timestamps.add(timestamp);
            frame.add("timestamps", timestamps);
            encodedFrames.add(frame);
        }
        root.add("frames", encodedFrames);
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
