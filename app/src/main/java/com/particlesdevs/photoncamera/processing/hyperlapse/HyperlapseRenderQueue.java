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
                        List<HyperlapseGyroPath.Sample> gyro,
                        String sessionId, int segment, boolean last) {
        public Entry {
            gyro = List.copyOf(gyro);
            sessionId = sessionId == null ? "" : sessionId;
        }

        /** A whole, unsegmented recording. */
        public Entry(Path source, int speed, int sourceFps, int width, int height,
                     int bitrateBps, boolean hevc, List<HyperlapseGyroPath.Sample> gyro) {
            this(source, speed, sourceFps, width, height, bitrateBps, hevc, gyro, "", 0, true);
        }

        public boolean segmented() {
            return !sessionId.isEmpty();
        }
    }

    private HyperlapseRenderQueue() {}

    private static String encode(Entry entry) {
        StringBuilder text = new StringBuilder(MAGIC).append('\n')
                .append("source=").append(entry.source()).append('\n')
                .append("speed=").append(entry.speed()).append('\n')
                .append("sourceFps=").append(entry.sourceFps()).append('\n')
                .append("width=").append(entry.width()).append('\n')
                .append("height=").append(entry.height()).append('\n')
                .append("bitrateBps=").append(entry.bitrateBps()).append('\n')
                .append("hevc=").append(entry.hevc()).append('\n')
                .append("session=").append(entry.sessionId()).append('\n')
                .append("segment=").append(entry.segment()).append('\n')
                .append("last=").append(entry.last()).append('\n')
                .append("gyro\n");
        for (HyperlapseGyroPath.Sample sample : entry.gyro())
            text.append(sample.timestampUs()).append(',').append(sample.rollRadians())
                    .append(',').append(sample.yawRadians()).append(',').append(sample.pitchRadians()).append('\n');
        return text.toString();
    }

    public static Path write(Path dir, String id, Entry entry) throws IOException {
        Files.createDirectories(dir);
        String text = encode(entry);
        Path target = dir.resolve(id + SUFFIX);
        Path temp = dir.resolve(id + ".tmp");
        Files.write(temp, text.getBytes(StandardCharsets.UTF_8));
        Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    public static Entry read(Path file) throws IOException {
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8), null);
    }

    private static Entry parse(List<String> lines, Path sourceOverride) throws IOException {
        if (lines.isEmpty() || !MAGIC.equals(lines.get(0)))
            throw new IOException("Unsupported lapse sidecar");
        Path source = null;
        int speed = 0, fps = 0, width = 0, height = 0, bitrate = 0;
        boolean hevc = false, last = true;
        String session = "";
        int segment = 0;
        List<HyperlapseGyroPath.Sample> gyro = new ArrayList<>();
        boolean inGyro = false;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (inGyro) {
                int comma = line.indexOf(',');
                if (comma < 0) continue;
                String[] f = line.split(",");
                gyro.add(new HyperlapseGyroPath.Sample(
                        Long.parseLong(f[0]), Double.parseDouble(f[1]),
                        f.length > 3 ? Double.parseDouble(f[2]) : 0d,
                        f.length > 3 ? Double.parseDouble(f[3]) : 0d));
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
                    case "session" -> session = value;
                    case "segment" -> segment = Integer.parseInt(value);
                    case "last" -> last = Boolean.parseBoolean(value);
                    default -> { }
                }
            }
        }
        if (sourceOverride != null) source = sourceOverride;
        if (source == null || speed <= 0) throw new IOException("Incomplete lapse sidecar");
        return new Entry(source, speed, fps, width, height, bitrate, hevc, gyro, session, segment, last);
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

    private static final byte[] BOX_TYPE = {'l', 'p', 's', 'e'};
    private static final String DONE = ".done";

    /** Appends the lapse metadata as a trailing top-level MP4 box; players skip unknown boxes. */
    public static void embed(Path mp4, Entry entry) throws IOException {
        byte[] payload = encode(entry).getBytes(StandardCharsets.UTF_8);
        java.nio.ByteBuffer box = java.nio.ByteBuffer.allocate(8 + payload.length);
        box.putInt(8 + payload.length).put(BOX_TYPE).put(payload);
        Files.write(mp4, box.array(), java.nio.file.StandardOpenOption.APPEND);
    }

    /** Reads metadata embedded by {@link #embed}; the source is always the file itself, so moves never orphan it. */
    public static Entry readEmbedded(Path mp4) throws IOException {
        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(mp4.toFile(), "r")) {
            long length = file.length(), pos = 0;
            byte[] header = new byte[8];
            while (pos + 8 <= length) {
                file.seek(pos);
                file.readFully(header);
                long size = java.nio.ByteBuffer.wrap(header, 0, 4).getInt() & 0xFFFFFFFFL;
                int headerSize = 8;
                if (size == 1) {
                    size = file.readLong();
                    headerSize = 16;
                } else if (size == 0) {
                    size = length - pos;
                }
                if (size < headerSize || pos + size > length) break;
                if (header[4] == BOX_TYPE[0] && header[5] == BOX_TYPE[1]
                        && header[6] == BOX_TYPE[2] && header[7] == BOX_TYPE[3]) {
                    byte[] payload = new byte[(int) (size - headerSize)];
                    file.seek(pos + headerSize);
                    file.readFully(payload);
                    return parse(java.util.Arrays.asList(
                            new String(payload, StandardCharsets.UTF_8).split("\n")), mp4);
                }
                pos += size;
            }
        }
        throw new IOException("No embedded lapse metadata");
    }

    /**
     * Rebuilds missing sidecars by scanning source files, so the app-private queue is only an index.
     * Sources already rendered ({@code .done}) or failed are not listed again.
     */
    public static void rebuildIndex(Path sourceDir, Path sidecarDir, String prefix) {
        if (!Files.isDirectory(sourceDir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sourceDir, prefix + "*.mp4")) {
            for (Path mp4 : stream) {
                String id = mp4.getFileName().toString().replaceFirst("\\.mp4$", "");
                if (Files.exists(sidecarDir.resolve(id + SUFFIX))
                        || Files.exists(sidecarDir.resolve(id + SUFFIX + FAILED))
                        || Files.exists(sidecarDir.resolve(id + DONE))) continue;
                try {
                    write(sidecarDir, id, readEmbedded(mp4));
                } catch (IOException | RuntimeException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    public static void complete(Path sidecar) throws IOException {
        Files.deleteIfExists(sidecar);
        String name = sidecar.getFileName().toString();
        if (name.endsWith(SUFFIX))
            Files.write(sidecar.resolveSibling(name.substring(0, name.length() - SUFFIX.length()) + DONE), new byte[0]);
    }

    private static final String ATTEMPTS = ".attempts";

    /** Counts a failed render; true while the entry should stay queued for another try. */
    public static boolean retry(Path sidecar, int maxAttempts) throws IOException {
        Path counter = sidecar.resolveSibling(sidecar.getFileName() + ATTEMPTS);
        int attempts = 1;
        if (Files.exists(counter)) {
            try {
                attempts += Integer.parseInt(new String(Files.readAllBytes(counter),
                        StandardCharsets.UTF_8).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (attempts >= maxAttempts) {
            Files.deleteIfExists(counter);
            return false;
        }
        Files.write(counter, Integer.toString(attempts).getBytes(StandardCharsets.UTF_8));
        return true;
    }

    /** Sessions that have a part which failed for good; joining them would leave a hole. */
    public static java.util.Set<String> failedSessions(Path dir) {
        java.util.Set<String> out = new java.util.HashSet<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + SUFFIX + FAILED)) {
            for (Path path : stream) {
                try {
                    Entry entry = read(path);
                    if (entry.segmented()) out.add(entry.sessionId());
                } catch (IOException | RuntimeException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
        return out;
    }

    /** Gives failed parts of a recording another chance, once per app start. */
    public static void requeueFailedSegments(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*" + SUFFIX + FAILED)) {
            for (Path path : stream) {
                try {
                    if (!read(path).segmented()) continue;
                    String name = path.getFileName().toString();
                    Files.move(path, path.resolveSibling(
                            name.substring(0, name.length() - FAILED.length())));
                } catch (IOException | RuntimeException ignored) {
                }
            }
        } catch (IOException ignored) {
        }
    }

    public static void markFailed(Path sidecar) throws IOException {
        Files.move(sidecar, sidecar.resolveSibling(sidecar.getFileName() + FAILED),
                StandardCopyOption.REPLACE_EXISTING);
    }
}
