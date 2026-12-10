package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.processing.parameters.AstroExposurePolicy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Pure fixed-focus Night-sky schedule. Sensor ownership remains in
 * CaptureController; this plan only proves that a bounded request exists.
 */
public final class NightSkyTimelapsePlan {
    public static final double MAXIMUM_PER_FRAME_EXPOSURE_CHANGE = 0.125;
    public static final double FOCUS_AUTO = ManualParamModel.FOCUS_AUTO;

    public record ExposureCommand(long exposureNs, int iso) {
        public ExposureCommand {
            if (exposureNs <= 0 || iso <= 0)
                throw new IllegalArgumentException("Night-sky exposure command is invalid");
        }
    }

    public record Slot(int index, long startOffsetNs, ExposureCommand exposure) {
        public Slot {
            if (index < 0 || startOffsetNs < 0 || exposure == null)
                throw new IllegalArgumentException("Night-sky slot is invalid");
        }
    }

    private final List<Slot> slots;
    private final long minimumExposureNs;
    private final long maximumExposureNs;
    private final int minimumIso;
    private final int maximumIso;
    private final double fixedFocusDiopters;
    private final double targetMeanLuma;

    public NightSkyTimelapsePlan(
            TimelapseCaptureSpec spec,
            long minimumExposureNs,
            long maximumExposureNs,
            int minimumIso,
            int maximumIso,
            double requestedFocusDiopters,
            long requestedExposureNs,
            int requestedIso,
            double equivalentFocalLengthMm,
            double targetMeanLuma) {
        if (spec == null || !spec.nightSky())
            throw new IllegalArgumentException("Night-sky plan requires the Night-sky variant");
        if (minimumExposureNs <= 0 || maximumExposureNs < minimumExposureNs
                || minimumIso <= 0 || maximumIso < minimumIso)
            throw new IllegalArgumentException("Night-sky camera exposure bounds are invalid");
        if (requestedFocusDiopters == FOCUS_AUTO)
            throw new IllegalStateException(
                    "Night-sky timelapse requires fixed manual focus");
        if (!Double.isFinite(requestedFocusDiopters) || requestedFocusDiopters < 0)
            throw new IllegalArgumentException("Night-sky focus is invalid");
        if (!Double.isFinite(targetMeanLuma) || targetMeanLuma <= 0 || targetMeanLuma >= 1)
            throw new IllegalArgumentException("Night-sky target luma is invalid");
        long exposure = requestedExposureNs > 0
                ? requestedExposureNs
                : AstroExposurePolicy.trailSafeExposureNs(
                        equivalentFocalLengthMm, maximumExposureNs);
        exposure = clamp(exposure, minimumExposureNs, maximumExposureNs);
        int iso = requestedIso > 0
                ? (int) clamp(requestedIso, minimumIso, maximumIso)
                : minimumIso;
        long intervalNs = Math.multiplyExact(spec.intervalMillis(), 1_000_000L);
        if (exposure >= intervalNs)
            throw new IllegalStateException(
                    "Night-sky interval must be longer than the selected exposure: interval "
                            + spec.intervalMillis() + " ms, exposure " + exposure / 1_000_000L + " ms");
        List<Slot> result = new ArrayList<>(spec.frameCount());
        ExposureCommand command = new ExposureCommand(exposure, iso);
        for (int index = 0; index < spec.frameCount(); index++) {
            result.add(new Slot(
                    index, Math.multiplyExact(index, intervalNs), command));
        }
        this.slots = Collections.unmodifiableList(result);
        this.minimumExposureNs = minimumExposureNs;
        this.maximumExposureNs = maximumExposureNs;
        this.minimumIso = minimumIso;
        this.maximumIso = maximumIso;
        this.fixedFocusDiopters = requestedFocusDiopters;
        this.targetMeanLuma = targetMeanLuma;
    }

    public List<Slot> slots() {
        return slots;
    }

    public ExposureCommand adjust(
            ExposureCommand previous, double measuredMeanLuma) {
        if (previous == null || !Double.isFinite(measuredMeanLuma)
                || measuredMeanLuma <= 0)
            throw new IllegalArgumentException("Night-sky exposure feedback is invalid");
        double ratio = clamp(targetMeanLuma / measuredMeanLuma,
                1.0 - MAXIMUM_PER_FRAME_EXPOSURE_CHANGE,
                1.0 + MAXIMUM_PER_FRAME_EXPOSURE_CHANGE);
        long exposure = clamp(
                Math.round(previous.exposureNs() * ratio),
                minimumExposureNs, maximumExposureNs);
        int iso = previous.iso();
        if (exposure == previous.exposureNs() && ratio > 1.0 && iso < maximumIso) {
            iso = (int) clamp(
                    Math.round(iso * Math.min(
                            1.0 + MAXIMUM_PER_FRAME_EXPOSURE_CHANGE, ratio)),
                    minimumIso, maximumIso);
        } else if (exposure == previous.exposureNs()
                && ratio < 1.0 && iso > minimumIso) {
            iso = (int) clamp(
                    Math.round(iso * Math.max(
                            1.0 - MAXIMUM_PER_FRAME_EXPOSURE_CHANGE, ratio)),
                    minimumIso, maximumIso);
        }
        return new ExposureCommand(exposure, iso);
    }

    public double fixedFocusDiopters() {
        return fixedFocusDiopters;
    }

    public double targetMeanLuma() {
        return targetMeanLuma;
    }

    public long minimumExposureNs() {
        return minimumExposureNs;
    }

    public long maximumExposureNs() {
        return maximumExposureNs;
    }

    public int minimumIso() {
        return minimumIso;
    }

    public int maximumIso() {
        return maximumIso;
    }

    private static long clamp(long value, long low, long high) {
        return Math.max(low, Math.min(high, value));
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }
}
