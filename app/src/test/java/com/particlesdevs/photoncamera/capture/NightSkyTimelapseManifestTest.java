package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.processing.NightStackResult;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class NightSkyTimelapseManifestTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void manifestRetainsExactContributorsAndTimestampsPerMovieFrame()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 5_000, 1920, 1080, 24, 10_000_000, true);
        NightSkyTimelapsePlan plan = new NightSkyTimelapsePlan(
                spec, 1_000_000_000L, 4_000_000_000L,
                100, 3200, 0.0, 1_000_000_000L, 400, 24.0, 0.18);
        TimelapseCaptureSession session =
                new TimelapseCaptureSession(spec, null, plan);
        session.accept(temporary.newFile("first.jpg").toPath(),
                new NightStackResult(true, 3, List.of(10L, 11L, 12L)));
        session.accept(temporary.newFile("second.heic").toPath(),
                new NightStackResult(true, 2, List.of(20L, 21L)));
        Path movie = temporary.getRoot().toPath().resolve("night.mp4");

        Path manifest = NightSkyTimelapseManifest.write(session, movie);
        JsonObject root = JsonParser.parseString(
                new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8))
                .getAsJsonObject();

        assertEquals("night-sky", root.get("variant").getAsString());
        assertEquals(2, root.get("frame_count").getAsInt());
        assertEquals(5_000, root.get("capture_interval_ms").getAsLong());
        assertEquals(24, root.get("output_fps").getAsInt());
        assertEquals(120.0, root.get("capture_to_playback_speed").getAsDouble(), 0);
        assertEquals("UNVERIFIED",
                root.get("physical_sky_acceptance").getAsString());
        JsonObject exposure = root.getAsJsonObject("exposure_plan");
        assertEquals(0.0, exposure.get("fixed_focus_diopters").getAsDouble(), 0);
        assertEquals(1_000_000_000L,
                exposure.get("exposure_ns").getAsLong());
        assertEquals(400, exposure.get("iso").getAsInt());
        JsonObject first = root.getAsJsonArray("frames").get(0).getAsJsonObject();
        assertEquals(3, first.get("contributors").getAsInt());
        assertEquals(10L, first.getAsJsonArray("timestamps").get(0).getAsLong());
        assertEquals("first.jpg", first.get("still_file").getAsString());
        JsonObject second = root.getAsJsonArray("frames").get(1).getAsJsonObject();
        assertEquals(2, second.get("contributors").getAsInt());
    }

    @Test public void manifestNeverOverwritesAnExistingProvenanceFile() throws Exception {
        TimelapseCaptureSession session = new TimelapseCaptureSession(
                TimelapseCaptureSpec.nightSky(
                        2, 5_000, 1920, 1080, 24, 10_000_000, true));
        session.accept(temporary.newFile("one.jpg").toPath(),
                new NightStackResult(true, 2, List.of(1L, 2L)));
        session.accept(temporary.newFile("two.jpg").toPath(),
                new NightStackResult(true, 2, List.of(3L, 4L)));
        Path movie = temporary.getRoot().toPath().resolve("night.mp4");
        Path manifest = NightSkyTimelapseManifest.pathForMovie(movie);
        Files.write(manifest, "keep".getBytes(StandardCharsets.UTF_8));

        assertThrows(java.io.IOException.class,
                () -> NightSkyTimelapseManifest.write(session, movie));
        assertEquals("keep", new String(Files.readAllBytes(manifest), StandardCharsets.UTF_8));
    }
}
