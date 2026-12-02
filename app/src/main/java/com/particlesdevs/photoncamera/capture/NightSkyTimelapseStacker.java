package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMotionEstimator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Translation-only intra-group stack source for night-sky movie frames. */
public final class NightSkyTimelapseStacker {
    public record Exposure(long captureMidUs, int[] pixels) {
        public Exposure {
            if (captureMidUs < 0 || pixels == null || pixels.length == 0)
                throw new IllegalArgumentException("Invalid Night-sky exposure");
            pixels = pixels.clone();
        }

        @Override public int[] pixels() {
            return pixels.clone();
        }
    }

    public record Shift(long captureMidUs, int x, int y,
                        double cost, double confidence) {
        public Shift {
            if (captureMidUs < 0 || !Double.isFinite(cost) || cost < 0
                    || !Double.isFinite(confidence) || confidence < 0 || confidence > 1)
                throw new IllegalArgumentException("Invalid Night-sky alignment");
        }
    }

    public static final class Stack {
        private final long referenceCaptureMidUs;
        private final float[] meanLuma;
        private final List<Shift> shifts;

        Stack(long referenceCaptureMidUs, float[] meanLuma, List<Shift> shifts) {
            if (referenceCaptureMidUs < 0 || meanLuma == null || meanLuma.length == 0
                    || shifts == null || shifts.size() < 2 || shifts.size() > 32)
                throw new IllegalArgumentException("Invalid Night-sky stack");
            for (float value : meanLuma) {
                if (!Float.isFinite(value) || value < 0 || value > 1)
                    throw new IllegalArgumentException("Night-sky stack luma is outside [0,1]");
            }
            this.referenceCaptureMidUs = referenceCaptureMidUs;
            this.meanLuma = meanLuma.clone();
            this.shifts = List.copyOf(shifts);
        }

        public long referenceCaptureMidUs() {
            return referenceCaptureMidUs;
        }

        public float[] meanLuma() {
            return meanLuma.clone();
        }

        public List<Shift> shifts() {
            return shifts;
        }

        public int contributors() {
            return shifts.size();
        }
    }

    private NightSkyTimelapseStacker() {}

    public static Stack stack(int width, int height, List<Exposure> exposures,
                              int maxShiftPixels) {
        if (width <= 0 || height <= 0 || exposures == null
                || exposures.size() < 2 || exposures.size() > 32)
            throw new IllegalArgumentException("Night-sky stack requires 2-32 exposures");
        int count = Math.multiplyExact(width, height);
        HyperlapseMotionEstimator.Frame reference =
                toFrame(width, height, exposures.get(0));
        List<Shift> shifts = new ArrayList<>(exposures.size());
        shifts.add(new Shift(exposures.get(0).captureMidUs(), 0, 0, 0, 1));
        List<HyperlapseMotionEstimator.Frame> aligned = new ArrayList<>();
        aligned.add(reference);
        for (int index = 1; index < exposures.size(); index++) {
            Exposure exposure = exposures.get(index);
            HyperlapseMotionEstimator.Frame target = toFrame(width, height, exposure);
            HyperlapseMotionEstimator.Estimate estimate =
                    HyperlapseMotionEstimator.estimate(reference, target, maxShiftPixels);
            if (!Double.isFinite(estimate.matchingCost())
                    || !estimate.reliable(0))
                throw new IllegalStateException("Night-sky alignment is unavailable");
            shifts.add(new Shift(exposure.captureMidUs(),
                    (int) estimate.xPixels(), (int) estimate.yPixels(),
                    estimate.matchingCost(), estimate.confidence()));
            aligned.add(target);
        }

        float[] result = new float[count];
        float[] referenceLuma = reference.luminance();
        List<float[]> alignedLuma = aligned.stream()
                .map(HyperlapseMotionEstimator.Frame::luminance)
                .collect(java.util.stream.Collectors.toList());
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                double sum = 0;
                int contributors = 0;
                for (int index = 0; index < aligned.size(); index++) {
                    Shift shift = shifts.get(index);
                    int sourceX = x + shift.x();
                    int sourceY = y + shift.y();
                    if (sourceX < 0 || sourceX >= width || sourceY < 0 || sourceY >= height)
                        continue;
                    float[] luma = alignedLuma.get(index);
                    sum += luma[sourceY * width + sourceX];
                    contributors++;
                }
                int output = y * width + x;
                result[output] = contributors == 0
                        ? referenceLuma[output] : (float) (sum / contributors);
            }
        }
        return new Stack(exposures.get(0).captureMidUs(), result,
                Collections.unmodifiableList(shifts));
    }

    private static HyperlapseMotionEstimator.Frame toFrame(
            int width, int height, Exposure exposure) {
        Objects.requireNonNull(exposure);
        int[] pixels = exposure.pixels();
        if (pixels.length != Math.multiplyExact(width, height))
            throw new IllegalArgumentException("Night-sky exposure dimensions do not match");
        float[] luma = new float[pixels.length];
        for (int index = 0; index < pixels.length; index++) {
            int pixel = pixels[index];
            int red = (pixel >>> 16) & 0xff;
            int green = (pixel >>> 8) & 0xff;
            int blue = pixel & 0xff;
            luma[index] = (float) ((0.2126 * red + 0.7152 * green + 0.0722 * blue) / 255);
        }
        return HyperlapseMotionEstimator.Frame.fromLuminance(width, height, luma);
    }
}
