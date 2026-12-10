package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent queue of hyperlapse captures whose render is still to do. Each entry is one small text
 * sidecar (speed, fps, size, bitrate, codec, gyro roll samples) next to the untouched source video, so
 * a render can run later, after the app was killed or the phone rebooted.
 */
public final class HyperlapseRenderQueue {
    public static final String SUFFIX = ".lapse";
    private static final String FAILED = ".failed";
    private static final String MAGIC = "photon-lapse-v1";

    public record Entry(Path source, int speed, int sourceFps, int width, int height,
                        int bitrateBps, boolean hevc,
                        List<HyperlapseGyroPath.Sample> gyro) {
        public Entry {
            gyro = List.copyOf(gyro);
        }
    }

    private HyperlapseRenderQueue() {}

    public static Path write(Path dir, String id, Entry entry) throws IOException {
        Files.createDirectories(dir);
        StringBuilder text = new StringBuilder(MAGIC).append('\n')
                .append("source=").append(entry.source()).append('\n')
                .append("speed=").append(entry.speed()).append('\n')
                .append("sourceFps=").append(entry.sourceFps()).append('\n')
                .append("width=").append(entry.width()).append('\n')
                .append("height=").append(entry.height()).append('\n')
                .append("bitrateBps=").append(entry.bitrateBps()).append('\n')
                .append("hevc=").append(entry.hevc()).append('\n')
                .append("gyro\n");
        for (HyperlapseGyroPath.Sample sample : entry.gyro())
            text.append(sample.timestampUs()).append(',').append(sample.rollRadians()).append('\n');
        Path target = dir.resolve(id + SUFFIX);
        Path temp = dir.resolve(id + ".tmp");
        Files.write(temp, text.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    public static Entry read(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !MAGIC.equals(lines.get(0)))
            throw new IOException("Unsupported lapse sidecar");
        Path source = null;
        int speed = 0, fps = 0, width = 0, height = 0, bitrate = 0;
        boolean hevc = false;
        List<HyperlapseGyroPath.Sample> gyro = new ArrayList<>();
        boolean inGyro = false;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (inGyro) {
                int comma = line.indexOf(',');
                if (comma < 0) continue;
                gyro.add(new HyperlapseGyroPath.Sample(
                        Long.parseLong(line.substring(0, comma)),
                        Double.parseDouble(line.substring(comma + 1))));
            } else if (line.equals("gyro")) {
                inGyro = true;
            } else {
                int eq = line.indexOf('=');
                if (eq < 0) continue;
                String value = line.substring(eq + 1);
                switch (line.substring(0, eq)) {
                    case "source" -> source = Path.of(value);
                    case "speed" -> speed = Integer.parseInt(value);
                    case "sourceFps" -> fps = Integer.parseInt(value);
                    case "width" -> width = Integer.parseInt(value);
                    case "height" -> height = Integer.parseInt(value);
                    case "bitrateBps" -> bitrate = Integer.parseInt(value);
                    case "hevc" -> hevc = Boolean.parseBoolean(value);
                    default -> { }
                }
            }
        }
        if (source == null || speed <= 0) throw new IOException("Incomplete lapse sidecar");
        return new Entry(source, speed, fps, width, height, bitrate, hevc, gyro);
    }

    /** Oldest first. Entries that failed are renamed aside and never listed again. */
    public static List<Path> pending(Path dir) throws IOException {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + SUFFIX)) {
            for (Path path : stream) out.add(path);
        }
        out.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
        return out;
    }

    /** Pending sidecars from every directory, oldest name first; an unreadable directory is skipped. */
    public static List<Path> pendingAll(Path... dirs) {
        List<Path> out = new ArrayList<>();
        for (Path dir : dirs) {
            try {
                out.addAll(pending(dir));
            } catch (IOException ignored) {
            }
        }
        return out;
    }

    /**
     * Moves a recorded source into the visible lapse folder under a readable name, never overwriting.
     * Returns the final path; the sidecar is written next to it with the same base name.
     */
    public static Path moveSource(Path source, Path dir, String baseName) throws IOException {
        Files.createDirectories(dir);
        Path target = dir.resolve(baseName + ".mp4");
        for (int n = 2; Files.exists(target); n++) target = dir.resolve(baseName + "_" + n + ".mp4");
        try {
            return Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException error) {
            return Files.move(source, target);
        }
    }

    public static void complete(Path sidecar) throws IOException {
        Files.deleteIfExists(sidecar);
    }

    public static void markFailed(Path sidecar) throws IOException {
        Files.move(sidecar, sidecar.resolveSibling(sidecar.getFileName() + FAILED),
                StandardCopyOption.REPLACE_EXISTING);
    }
}
