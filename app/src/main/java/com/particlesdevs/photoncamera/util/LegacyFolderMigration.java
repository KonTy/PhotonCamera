package com.particlesdevs.photoncamera.util;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * One-time, in-place move of files from the old extra folders into the single media folder
 * (DCIM/Camera) and the app-private folder. Nothing is overwritten or deleted; only folders that
 * end up empty are removed. Files.move keeps modification times.
 */
public final class LegacyFolderMigration {
    private LegacyFolderMigration() {}

    /** Returns the media files now in {@code camera} that need a MediaStore rescan. */
    public static List<Path> migrate(Path dcim, Path camera, Path appDir) {
        List<Path> toScan = new ArrayList<>();
        Path photon = dcim.resolve("PhotonCamera");
        moveAll(photon.resolve("Raw"), camera, toScan);
        moveAll(photon.resolve("Tuning"), appDir.resolve("Tuning"), null);
        moveAll(photon.resolve("PhotonLog"), appDir.resolve("Logs"), null);
        moveAll(photon, appDir, null);
        moveAll(dcim.resolve("PhotonDebug"), appDir.resolve("Debug"), null);
        Path lapse = camera.resolve("Lapse sources");
        moveAll(lapse, camera, toScan);
        rewriteSidecars(camera, lapse);
        for (Path dir : new Path[]{photon.resolve("Raw"), photon.resolve("Tuning"),
                photon.resolve("PhotonLog"), photon, dcim.resolve("PhotonDebug"), lapse}) {
            try {
                Files.deleteIfExists(dir);
            } catch (IOException | RuntimeException notEmpty) {
                // A non-empty folder is left exactly as it is.
            }
        }
        return toScan;
    }

    private static void moveAll(Path from, Path to, List<Path> moved) {
        if (!Files.isDirectory(from)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(from)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry) && isLegacyChildFolder(entry)) continue;
                Files.createDirectories(to);
                Path target = to.resolve(entry.getFileName());
                for (int n = 2; Files.exists(target); n++)
                    target = to.resolve(suffixed(entry.getFileName().toString(), n));
                Files.move(entry, target);
                if (moved != null) moved.add(target);
            }
        } catch (IOException | RuntimeException error) {
            // Entries that could not move stay where they are and are retried next launch.
        }
    }

    private static boolean isLegacyChildFolder(Path dir) {
        String name = dir.getFileName().toString();
        return name.equals("Raw") || name.equals("Tuning") || name.equals("PhotonLog");
    }

    private static String suffixed(String name, int n) {
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name + "_" + n : name.substring(0, dot) + "_" + n + name.substring(dot);
    }

    private static void rewriteSidecars(Path camera, Path oldDir) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(camera, "*.lapse*")) {
            for (Path sidecar : stream) {
                String text = new String(Files.readAllBytes(sidecar), StandardCharsets.UTF_8);
                String old = "source=" + oldDir + java.io.File.separator;
                if (!text.contains(old)) continue;
                Files.write(sidecar, text.replace(old, "source=" + camera + java.io.File.separator)
                        .getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }
}
