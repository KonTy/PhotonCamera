package com.particlesdevs.photoncamera.capture;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Host/offline grouped Night-sky source adapter. Capture uses the raw HDRX path. */
public final class NightSkyTimelapseSource {
    interface Decoder {
        int[] decode(Path path, int width, int height) throws IOException;
    }

    public record Frame(int group, long moviePtsUs, NightSkyTimelapseStacker.Stack stack) {
        public Frame {
            if (group < 0 || moviePtsUs < 0 || stack == null)
                throw new IllegalArgumentException("Invalid Night-sky movie frame");
        }
    }

    public record Source(List<Frame> frames, long frameDurationUs, int width, int height) {
        public Source {
            frames = List.copyOf(frames);
            if (frames.size() < 2 || frameDurationUs <= 0 || width <= 0 || height <= 0)
                throw new IllegalArgumentException("Invalid Night-sky source");
        }
    }

    @FunctionalInterface
    interface Writer {
        void write(Path path, NightSkyTimelapseStacker.Stack stack,
                   int width, int height, int quality) throws IOException;
    }

    public static final class Materialized implements AutoCloseable {
        private final Path directory;
        private final List<Path> frames;
        private final List<Path> paths;
        private final boolean lazy;

        Materialized(Path directory, List<Path> frames) {
            this.directory = directory;
            this.frames = List.copyOf(frames);
            this.paths = this.frames;
            this.lazy = false;
        }

        Materialized(Path directory, List<Path> paths, List<Path> lazyFrames) {
            this.directory = directory;
            this.frames = lazyFrames;
            this.paths = List.copyOf(paths);
            this.lazy = true;
        }

        /** Frame files; a streamed set renders each one on first read and deletes its predecessor. */
        public List<Path> frames() {
            return frames;
        }

        /** Frame identity without rendering it. */
        public Path path(int index) {
            return paths.get(index);
        }

        @Override public void close() throws IOException {
            IOException failure = null;
            for (Path frame : paths) {
                try {
                    Files.deleteIfExists(frame);
                } catch (IOException error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
            try {
                Files.deleteIfExists(directory);
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
            if (failure != null) throw failure;
        }
    }

    private NightSkyTimelapseSource() {}

    public static Source load(Path index, int maxShiftPixels) throws IOException {
        return load(index, maxShiftPixels, NightSkyTimelapseSource::decodeBitmap);
    }

    static Source load(Path index, int maxShiftPixels, Decoder decoder) throws IOException {
        if (index == null || !Files.isRegularFile(index) || decoder == null)
            throw new IOException("Night-sky source index is missing");
        String encoded = new String(Files.readAllBytes(index), StandardCharsets.UTF_8);
        JsonObject root;
        try {
            root = JsonParser.parseString(encoded).getAsJsonObject();
        } catch (RuntimeException error) {
            throw new IOException("Invalid Night-sky index", error);
        }
        JsonArray dimensions = requiredArray(root, "size_wh_px");
        if (dimensions.size() != 2)
            throw new IOException("Night-sky dimensions are invalid");
        int width = dimensions.get(0).getAsInt();
        int height = dimensions.get(1).getAsInt();
        long duration = requiredLong(root, "movie_frame_duration_us");
        JsonArray groups = requiredArray(root, "groups");
        if (groups.size() < 2 || groups.size() > TimelapseCaptureSpec.MAX_FRAMES)
            throw new IOException("Night-sky source group count is outside 2-600");
        Path rootDirectory = index.toAbsolutePath().normalize().getParent();
        if (rootDirectory == null) throw new IOException("Night-sky source root is unavailable");
        List<Frame> frames = new ArrayList<>(groups.size());
        long previousPts = -1;
        for (JsonElement groupElement : groups) {
            JsonObject group = groupElement.getAsJsonObject();
            int number = requiredInt(group, "group");
            long pts = requiredLong(group, "movie_pts_us");
            if (number != frames.size() || pts <= previousPts
                    || (frames.isEmpty() ? pts != 0 : pts - previousPts != duration))
                throw new IOException("Night-sky source ordering or PTS is invalid");
            JsonArray exposures = requiredArray(group, "exposures");
            if (exposures.size() < 2 || exposures.size() > 32)
                throw new IOException("Night-sky source stack is outside 2-32 exposures");
            List<NightSkyTimelapseStacker.Exposure> decoded =
                    new ArrayList<>(exposures.size());
            long previousCapture = -1;
            for (JsonElement exposureElement : exposures) {
                JsonObject exposure = exposureElement.getAsJsonObject();
                long captureMid = requiredLong(exposure, "capture_mid_us");
                if (captureMid <= previousCapture)
                    throw new IOException("Night-sky capture timestamps are not increasing");
                Path file = safeRelative(rootDirectory,
                        requiredString(exposure, "file"));
                decoded.add(new NightSkyTimelapseStacker.Exposure(
                        captureMid, decoder.decode(file, width, height)));
                previousCapture = captureMid;
            }
            frames.add(new Frame(number, pts, NightSkyTimelapseStacker.stack(
                    width, height, decoded, maxShiftPixels)));
            previousPts = pts;
        }
        return new Source(frames, duration, width, height);
    }

    public static Materialized materialize(Source source, Path scratchRoot, int quality)
            throws IOException {
        return materialize(source, scratchRoot, quality,
                NightSkyTimelapseSource::writeBitmap);
    }

    static Materialized materialize(Source source, Path scratchRoot, int quality,
                                    Writer writer) throws IOException {
        if (source == null || scratchRoot == null || writer == null
                || quality < 1 || quality > 100)
            throw new IllegalArgumentException("Invalid Night-sky materialization request");
        Files.createDirectories(scratchRoot);
        Path directory = Files.createTempDirectory(scratchRoot, "night-sky-");
        List<Path> frames = new ArrayList<>(source.frames().size());
        try {
            for (Frame frame : source.frames()) {
                Path output = directory.resolve(String.format(
                        java.util.Locale.ROOT, "group-%03d.jpg", frame.group()));
                writer.write(output, frame.stack(), source.width(), source.height(), quality);
                frames.add(output);
            }
            return new Materialized(directory, frames);
        } catch (IOException | RuntimeException error) {
            IOException cleanup = cleanup(directory, frames);
            if (cleanup != null) error.addSuppressed(cleanup);
            throw error;
        }
    }

    public static Materialized stream(Source source, Path scratchRoot, int quality)
            throws IOException {
        return stream(source, scratchRoot, quality, NightSkyTimelapseSource::writeBitmap);
    }

    /** Disk use stays at one frame: each stack is written when first read in order. */
    static Materialized stream(Source source, Path scratchRoot, int quality, Writer writer)
            throws IOException {
        if (source == null || scratchRoot == null || writer == null
                || quality < 1 || quality > 100)
            throw new IllegalArgumentException("Invalid Night-sky materialization request");
        Files.createDirectories(scratchRoot);
        Path directory = Files.createTempDirectory(scratchRoot, "night-sky-");
        List<Frame> sourceFrames = source.frames();
        List<Path> paths = new ArrayList<>(sourceFrames.size());
        for (Frame frame : sourceFrames)
            paths.add(directory.resolve(String.format(
                    java.util.Locale.ROOT, "group-%03d.jpg", frame.group())));
        List<Path> lazy = new java.util.AbstractList<>() {
            private int lastIndex = -1;
            @Override public int size() { return paths.size(); }
            @Override public Path get(int index) {
                try {
                    if (index != lastIndex) {
                        if (lastIndex >= 0) Files.deleteIfExists(paths.get(lastIndex));
                        writer.write(paths.get(index), sourceFrames.get(index).stack(),
                                source.width(), source.height(), quality);
                        lastIndex = index;
                        try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                            android.util.Log.i("NightSkyRender", "scratch frame=" + index
                                    + "/" + paths.size() + " onDisk=" + files.count());
                        }
                    }
                    return paths.get(index);
                } catch (IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
            }
        };
        return new Materialized(directory, paths, lazy);
    }

    private static int[] decodeBitmap(Path path, int width, int height) throws IOException {
        Bitmap bitmap = BitmapFactory.decodeFile(path.toString());
        if (bitmap == null)
            throw new IOException("Night-sky image could not decode: " + path);
        try {
            if (bitmap.getWidth() != width || bitmap.getHeight() != height)
                throw new IOException("Night-sky image dimensions changed: " + path);
            int[] pixels = new int[width * height];
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
            return pixels;
        } finally {
            bitmap.recycle();
        }
    }

    private static void writeBitmap(Path path, NightSkyTimelapseStacker.Stack stack,
                                    int width, int height, int quality) throws IOException {
        float[] luma = stack.meanLuma();
        int[] pixels = new int[luma.length];
        for (int index = 0; index < pixels.length; index++) {
            int gray = Math.round(luma[index] * 255);
            if (gray < 0) gray = 0;
            else if (gray > 255) gray = 255;
            pixels[index] = 0xff000000 | gray << 16 | gray << 8 | gray;
        }
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try (var output = Files.newOutputStream(path,
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE)) {
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
                throw new IOException("Night-sky stack JPEG compression failed");
        } finally {
            bitmap.recycle();
        }
    }

    private static IOException cleanup(Path directory, List<Path> frames) {
        IOException failure = null;
        for (Path frame : frames) {
            try {
                Files.deleteIfExists(frame);
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        try {
            Files.deleteIfExists(directory);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static Path safeRelative(Path root, String relative) throws IOException {
        if (relative == null || relative.isEmpty())
            throw new IOException("Night-sky relative path is missing");
        Path file = root.resolve(relative).toAbsolutePath().normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)
                || !relative.endsWith(".png"))
            throw new IOException("Night-sky source path escaped or is missing: " + relative);
        return file;
    }

    private static JsonArray requiredArray(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonArray())
            throw new IOException("Night-sky index is missing " + key);
        return value.getAsJsonArray();
    }

    private static String requiredString(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isString())
            throw new IOException("Night-sky index is missing " + key);
        return value.getAsString();
    }

    private static int requiredInt(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber())
            throw new IOException("Night-sky index is missing " + key);
        return value.getAsInt();
    }

    private static long requiredLong(JsonObject object, String key) throws IOException {
        JsonElement value = object.get(key);
        if (value == null || !value.isJsonPrimitive()
                || !value.getAsJsonPrimitive().isNumber())
            throw new IOException("Night-sky index is missing " + key);
        return value.getAsLong();
    }
}
