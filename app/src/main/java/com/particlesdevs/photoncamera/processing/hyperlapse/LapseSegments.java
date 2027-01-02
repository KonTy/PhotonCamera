package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Pure planning for "process while recording": fixed-length segments rendered separately then joined. */
public final class LapseSegments {
    public static final long SEGMENT_MS = 5L * 60_000L;

    private LapseSegments() {}

    /** The file armed for the next part stays empty when the app is killed; only that one matches. */
    public static boolean isUnusedPart(String name, long length) {
        return length == 0 && name.matches("VID_\\d{13}_\\d+\\.mp4");
    }

    /** Recording time, in microseconds, at which segment index starts. */
    public static long startUs(int index) {
        return index * SEGMENT_MS * 1000L;
    }

    /** The segment that holds a recording time. */
    public static int indexAt(long elapsedUs) {
        return (int) Math.max(0L, elapsedUs / (SEGMENT_MS * 1000L));
    }

    /**
     * Gyro samples for [fromUs, toUs], rebased to start at 0. The two boundaries are interpolated, so a
     * segment ends and the next begins on the same angles and the path stays continuous across the join.
     */
    public static List<HyperlapseGyroPath.Sample> slice(
            List<HyperlapseGyroPath.Sample> samples, long fromUs, long toUs) {
        List<HyperlapseGyroPath.Sample> out = new ArrayList<>();
        if (samples.isEmpty() || toUs <= fromUs) return out;
        HyperlapseGyroPath.Sample first = at(samples, fromUs);
        if (first != null) out.add(rebase(first, fromUs, fromUs));
        for (HyperlapseGyroPath.Sample s : samples)
            if (s.timestampUs() > fromUs && s.timestampUs() < toUs) out.add(rebase(s, s.timestampUs(), fromUs));
        HyperlapseGyroPath.Sample end = at(samples, toUs);
        if (end != null) out.add(rebase(end, toUs, fromUs));
        return out;
    }

    private static HyperlapseGyroPath.Sample rebase(HyperlapseGyroPath.Sample s, long atUs, long originUs) {
        return new HyperlapseGyroPath.Sample(atUs - originUs, s.rollRadians(), s.yawRadians(), s.pitchRadians());
    }

    /** Linear interpolation of the angles at tUs; null when tUs lies outside the recorded samples. */
    private static HyperlapseGyroPath.Sample at(List<HyperlapseGyroPath.Sample> samples, long tUs) {
        HyperlapseGyroPath.Sample prev = null;
        for (HyperlapseGyroPath.Sample s : samples) {
            if (s.timestampUs() == tUs) return s;
            if (s.timestampUs() > tUs) {
                if (prev == null) return null;
                double f = (double) (tUs - prev.timestampUs()) / (s.timestampUs() - prev.timestampUs());
                return new HyperlapseGyroPath.Sample(tUs,
                        lerp(prev.rollRadians(), s.rollRadians(), f),
                        lerp(prev.yawRadians(), s.yawRadians(), f),
                        lerp(prev.pitchRadians(), s.pitchRadians(), f));
            }
            prev = s;
        }
        return null;
    }

    private static double lerp(double a, double b, double f) {
        return a + (b - a) * f;
    }

    public record Part(int index, Path rendered) {}

    /** Rendered parts in recording order, whatever order they finished in. */
    public static List<Path> concatOrder(List<Part> parts) {
        List<Part> sorted = new ArrayList<>(parts);
        sorted.sort(Comparator.comparingInt(Part::index));
        List<Path> out = new ArrayList<>();
        for (Part part : sorted) out.add(part.rendered());
        return out;
    }

    /**
     * A session is joined once nothing is recording it and none of its segments is still waiting to render.
     * After a crash no segment is marked last, so the segments that finished are joined and none is lost.
     */
    public static boolean readyToConcat(boolean recording, Set<Integer> pendingSegments,
                                        boolean failedSegment, int renderedCount) {
        return !recording && pendingSegments.isEmpty() && !failedSegment && renderedCount > 0;
    }
}
