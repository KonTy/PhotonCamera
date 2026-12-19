package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Keeps a sweep's frames and a manifest under files/panorama-debug/&lt;timestamp&gt;/ so a failed
 * (or, with the ALWAYS flag file, every) panorama can be replayed by tools/panorama/native.
 */
public final class PanoramaDebugKeep {
    /** Create files/panorama-debug/ALWAYS to keep every sweep, not only failed ones. */
    public static final String ALWAYS_FLAG = "ALWAYS";
    static final int MAX_KEPT = 8;

    private PanoramaDebugKeep() {}

    public static boolean keepAlways(Path root) {
        return root != null && Files.exists(root.resolve(ALWAYS_FLAG));
    }

    public static Path keep(Path root, PanoramaCaptureSession session, String status, String detail,
                            long nowMs) throws IOException {
        List<PanoramaCaptureSession.Frame> frames = session.frames();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date(nowMs));
        Path dir = root.resolve(stamp);
        Files.createDirectories(dir);
        JsonObject manifest = new JsonObject();
        manifest.addProperty("status", status);
        if (detail != null) manifest.addProperty("detail", detail);
        double fov = session.spec().fieldOfViewDegrees(session.sweepAxis());
        manifest.addProperty("field_of_view_degrees", fov);
        manifest.addProperty("vertical_field_of_view_degrees", session.spec().fieldOfViewDegrees(
                session.sweepAxis() == PanoramaAxis.HORIZONTAL ? PanoramaAxis.VERTICAL : PanoramaAxis.HORIZONTAL));
        manifest.addProperty("sweep_axis", session.sweepAxis().name().toLowerCase(Locale.ROOT));
        manifest.addProperty("sweep_direction", session.sweepDirection());
        manifest.addProperty("swept_degrees", session.sweepDegrees());
        double[] angles = session.sweepAngles();
        JsonArray list = new JsonArray();
        StringBuilder yaws = new StringBuilder();
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < frames.size(); i++) {
            PanoramaCaptureSession.Frame frame = frames.get(i);
            String name = String.format(Locale.ROOT, "frame-%02d.jpg", i);
            if (Files.isRegularFile(frame.source()))
                Files.copy(frame.source(), dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            JsonObject entry = new JsonObject();
            entry.addProperty("file", name);
            entry.addProperty("sweep_angle_degrees", angles[i]);
            entry.addProperty("yaw_degrees", frame.yawDegrees());
            entry.addProperty("pitch_degrees", frame.pitchDegrees());
            entry.addProperty("roll_degrees", frame.rollDegrees());
            entry.addProperty("capture_timestamp_ns", frame.captureTimestampNs());
            list.add(entry);
            if (i > 0) yaws.append(',');
            yaws.append(String.format(Locale.ROOT, "%.3f:%.3f:%.3f", angles[i],
                    frame.pitchDegrees(), frame.rollDegrees()));
            names.append(' ').append(name);
        }
        manifest.add("frames", list);
        manifest.addProperty("harness", String.format(Locale.ROOT,
                "harness stitch out.jpg %.3f %s%s", fov, yaws, names));
        Files.write(dir.resolve("manifest.json"), manifest.toString().getBytes(StandardCharsets.UTF_8));
        prune(root);
        return dir;
    }

    /** Oldest kept sweeps go first so the debug folder stays bounded. */
    static void prune(Path root) throws IOException {
        List<Path> kept;
        try (var paths = Files.list(root)) {
            kept = paths.filter(Files::isDirectory).sorted().collect(java.util.stream.Collectors.toList());
        }
        for (int i = 0; i < kept.size() - MAX_KEPT; i++) {
            try (var children = Files.list(kept.get(i))) {
                for (Path child : (Iterable<Path>) children::iterator) Files.deleteIfExists(child);
            }
            Files.deleteIfExists(kept.get(i));
        }
    }
}
