package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class TimelapseManifestTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void manifestRetainsExactRenderTimingAndFiles() throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 5_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession session = new TimelapseCaptureSession(spec);
        session.accept(temporary.newFile("one.jpg").toPath());
        session.accept(temporary.newFile("two.heic").toPath());
        Path movie = temporary.getRoot().toPath().resolve("timelapse.mp4");

        Path path = TimelapseManifest.write(session, movie);
        JsonObject root = JsonParser.parseString(
                new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
                .getAsJsonObject();

        assertEquals("normal", root.get("variant").getAsString());
        assertEquals("video/hevc", root.get("mime").getAsString());
        assertEquals(5_000, root.get("interval_ms").getAsLong());
        assertEquals(spec.presentationTimeNs(1),
                root.getAsJsonArray("frames").get(1).getAsJsonObject()
                        .get("presentation_time_ns").getAsLong());
        assertEquals("two.heic", root.getAsJsonArray("frames").get(1)
                .getAsJsonObject().get("still_file").getAsString());
    }

    @Test public void manifestRequiresACompleteSessionAndNeverOverwrites()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 5_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession incomplete = new TimelapseCaptureSession(spec);
        Path movie = temporary.getRoot().toPath().resolve("timelapse.mp4");
        assertThrows(IllegalArgumentException.class,
                () -> TimelapseManifest.write(incomplete, movie));

        TimelapseCaptureSession complete = new TimelapseCaptureSession(spec);
        complete.accept(temporary.newFile("one.jpg").toPath());
        complete.accept(temporary.newFile("two.jpg").toPath());
        Path path = TimelapseManifest.pathForMovie(movie);
        Files.write(path, "keep".getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class,
                () -> TimelapseManifest.write(complete, movie));
        assertEquals("keep", new String(Files.readAllBytes(path), StandardCharsets.UTF_8));
    }
}
