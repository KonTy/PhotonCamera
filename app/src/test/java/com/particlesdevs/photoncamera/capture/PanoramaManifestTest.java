package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.processing.PanoramaStitcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PanoramaManifestTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void manifestRecordsFinalDimensionsAndStableSourceProvenance()
            throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path first = temporary.newFile("frame-00.jpg").toPath();
        Path second = temporary.newFile("frame-01.jpg").toPath();
        assertTrue(session.accept(first,
                new PanoramaMotion(10, 0d, 0d, 0d, 1d)));
        assertTrue(session.accept(second,
                new PanoramaMotion(20, 22.4d, 1d, 0d, 1d)));
        Path output = temporary.getRoot().toPath().resolve("PANORAMA.jpg");
        PanoramaStitcher.Result result = new PanoramaStitcher.Result(
                output, 4096, 1024, 2);

        Path manifest = PanoramaManifest.write(session, result);
        var json = JsonParser.parseString(new String(
                Files.readAllBytes(manifest), java.nio.charset.StandardCharsets.UTF_8))
                .getAsJsonObject();

        assertEquals(1, json.get("schema").getAsInt());
        assertEquals("panorama", json.get("mode").getAsString());
        assertEquals(2, json.get("frame_count").getAsInt());
        assertEquals("horizontal", json.get("sweep_axis").getAsString());
        assertEquals(1, json.get("sweep_direction").getAsInt());
        assertEquals(4096, json.get("width").getAsInt());
        assertEquals(1024, json.get("height").getAsInt());
        assertEquals("frame-00.jpg",
                json.getAsJsonArray("frames").get(0).getAsJsonObject()
                        .get("still_file").getAsString());
        assertEquals(output.getFileName().toString(),
                json.get("output_file").getAsString());
    }

    @Test public void existingManifestIsNeverReplaced() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path first = temporary.newFile("frame-a.jpg").toPath();
        Path second = temporary.newFile("frame-b.jpg").toPath();
        assertTrue(session.accept(
                first, new PanoramaMotion(10, 0d, 0d, 0d, 1d)));
        assertTrue(session.accept(
                second, new PanoramaMotion(20, 22.4d, 0d, 0d, 1d)));
        Path output = temporary.getRoot().toPath().resolve("PANORAMA.jpg");
        Path manifest = PanoramaManifest.pathForOutput(output);
        Files.write(manifest, new byte[]{8, 9});
        PanoramaStitcher.Result result =
                new PanoramaStitcher.Result(output, 4096, 1024, 2);

        assertThrows(IOException.class,
                () -> PanoramaManifest.write(session, result));
        assertArrayEquals(new byte[]{8, 9}, Files.readAllBytes(manifest));
    }
}
