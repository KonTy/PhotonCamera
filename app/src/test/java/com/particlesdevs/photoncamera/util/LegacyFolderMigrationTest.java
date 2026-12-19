package com.particlesdevs.photoncamera.util;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class LegacyFolderMigrationTest {
    @Test
    public void movesEverythingInPlaceAndRemovesOnlyEmptyFolders() throws Exception {
        Path dcim = Files.createTempDirectory("dcim");
        Path camera = Files.createDirectories(dcim.resolve("Camera"));
        Path app = Files.createTempDirectory("app");
        Path raw = Files.write(Files.createDirectories(dcim.resolve("PhotonCamera/Raw")).resolve("a.dng"), new byte[]{1});
        Files.write(Files.createDirectories(dcim.resolve("PhotonCamera/PhotonLog")).resolve("log.txt"), new byte[]{2});
        Files.write(Files.createDirectories(dcim.resolve("PhotonCamera/Tuning")).resolve("t.ini"), new byte[]{3});
        Files.write(dcim.resolve("PhotonCamera/customCCT.txt"), new byte[]{4});
        Path lapse = Files.createDirectories(camera.resolve("Lapse sources"));
        Files.write(lapse.resolve("S.mp4"), new byte[]{5});
        Files.write(lapse.resolve("S.lapse"), ("source=" + lapse + "/S.mp4\nspeed=8\n").getBytes(StandardCharsets.UTF_8));
        Files.write(camera.resolve("a.dng"), new byte[]{9});

        LegacyFolderMigration.migrate(dcim, camera, app);

        assertTrue(Files.exists(camera.resolve("a_2.dng")));
        assertTrue(Files.exists(camera.resolve("a.dng")));
        assertTrue(Files.exists(app.resolve("Logs/log.txt")));
        assertTrue(Files.exists(app.resolve("Tuning/t.ini")));
        assertTrue(Files.exists(app.resolve("customCCT.txt")));
        assertTrue(Files.exists(camera.resolve("S.mp4")));
        assertTrue(new String(Files.readAllBytes(camera.resolve("S.lapse")), StandardCharsets.UTF_8)
                .contains("source=" + camera + "/S.mp4"));
        assertFalse(Files.exists(dcim.resolve("PhotonCamera")));
        assertFalse(Files.exists(lapse));
    }
}
