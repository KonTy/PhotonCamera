package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderPlanBuilder;

public final class HyperlapseCaptureSpec {
    public static final int[] SPEED_PRESETS = {2, 4, 8, 16};
    public static final int MAX_OUTPUT_FRAMES = TimelapseCaptureSpec.MAX_FRAMES;
    private static final int OUTPUT_FPS = 30;
    private static final int ANALYSIS_WIDTH = 96;
    private static final int ANALYSIS_HEIGHT = 54;

    private final int speed;
    private final int sourceFps;
    private final int width;
    private final int height;
    private final int bitrateBps;
    private final boolean hevc;

    public HyperlapseCaptureSpec(int speed, int sourceFps, int width, int height,
                                 int bitrateBps, boolean hevc) {
        if (!supportsSpeed(speed) || sourceFps <= 0 || sourceFps > 120
                || width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0
                || bitrateBps <= 0
                || bitrateBps > TimelapseCaptureSpec.MAX_BITRATE_BPS)
            throw new IllegalArgumentException("Invalid hyperlapse capture specification");
        this.speed = speed;
        this.sourceFps = sourceFps;
        this.width = width;
        this.height = height;
        this.bitrateBps = bitrateBps;
        this.hevc = hevc;
    }

    public static boolean supportsSpeed(int speed) {
        for (int supported : SPEED_PRESETS) if (supported == speed) return true;
        return false;
    }

    public int speed() { return speed; }
    public int sourceFps() { return sourceFps; }
    public int width() { return width; }
    public int height() { return height; }

    public long samplingIntervalUs() {
        return Math.max(1L, (1_000_000L * speed) / sourceFps);
    }

    public int maximumSourceDurationMs() {
        long microseconds = Math.multiplyExact(
                MAX_OUTPUT_FRAMES, samplingIntervalUs());
        long milliseconds = (microseconds + 999L) / 1000L;
        if (milliseconds > Integer.MAX_VALUE)
            throw new IllegalStateException("Hyperlapse duration exceeds MediaRecorder range");
        return (int) milliseconds;
    }

    public HyperlapseMoviePipeline.Sampling sampling() {
        return new HyperlapseMoviePipeline.Sampling(
                samplingIntervalUs(), ANALYSIS_WIDTH, ANALYSIS_HEIGHT, MAX_OUTPUT_FRAMES);
    }

    public HyperlapseRenderPlanBuilder.Config planning() {
        return new HyperlapseRenderPlanBuilder.Config(
                1, 1, 6, 0.18, 200d, 80d, 3, 6d, 0.04d, 0.02d);
    }

    public HyperlapseMoviePipeline.Output output() {
        return new HyperlapseMoviePipeline.Output(
                width, height, OUTPUT_FPS, bitrateBps, hevc);
    }
}
