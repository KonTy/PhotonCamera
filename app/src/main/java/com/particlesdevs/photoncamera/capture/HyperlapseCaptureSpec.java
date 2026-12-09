package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderPlanBuilder;

public final class HyperlapseCaptureSpec {
    public static final int[] SPEED_PRESETS = {2, 4, 8, 16};
    /** Hike speeds: uncapped output, for hours-long captures (60x turns a 2 h hike into 2 min). */
    public static final int[] HIKE_SPEED_PRESETS = {30, 60, 120};
    public static final int MAX_OUTPUT_FRAMES = TimelapseCaptureSpec.MAX_FRAMES;
    private static final int OUTPUT_FPS = 30;
    private static final int ANALYSIS_WIDTH = 96;
    private static final int ANALYSIS_HEIGHT = 54;

    /** Hike mode keeps the 1080p source at a low frame rate, so any sampling stride is allowed. */
    public static final int MAX_HIKE_OUTPUT_FRAMES = 30 * 60 * 60;

    private final int speed;
    private final int maxOutputFrames;
    private final int sourceFps;
    private final int width;
    private final int height;
    private final int bitrateBps;
    private final boolean hevc;

    public HyperlapseCaptureSpec(int speed, int sourceFps, int width, int height,
                                 int bitrateBps, boolean hevc) {
        this(speed, sourceFps, width, height, bitrateBps, hevc,
                isHikeSpeed(speed) ? MAX_HIKE_OUTPUT_FRAMES : MAX_OUTPUT_FRAMES, isHikeSpeed(speed));
    }

    private HyperlapseCaptureSpec(int speed, int sourceFps, int width, int height,
                                  int bitrateBps, boolean hevc, int maxOutputFrames, boolean hike) {
        if ((hike ? speed < 1 : !supportsSpeed(speed)) || sourceFps <= 0 || sourceFps > 120
                || width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0
                || bitrateBps <= 0
                || bitrateBps > TimelapseCaptureSpec.MAX_BITRATE_BPS)
            throw new IllegalArgumentException("Invalid hyperlapse capture specification");
        this.speed = speed;
        this.maxOutputFrames = maxOutputFrames;
        this.sourceFps = sourceFps;
        this.width = width;
        this.height = height;
        this.bitrateBps = bitrateBps;
        this.hevc = hevc;
    }

    /** Uncapped long-hike capture: the source runs at the plan's low sensor fps and every Nth frame is sampled. */
    public static HyperlapseCaptureSpec forHike(HikeHyperlapsePlan plan, int width, int height,
                                                int bitrateBps, boolean hevc) {
        if (plan.outputFrames > MAX_HIKE_OUTPUT_FRAMES)
            throw new IllegalArgumentException("Hike hyperlapse output is too long");
        int sourceFps = Math.max(1, plan.sensorFps);
        int stride = (int) Math.max(1, Math.round(plan.intervalMillis * sourceFps / 1000.0));
        return new HyperlapseCaptureSpec(stride, sourceFps, width, height, bitrateBps, hevc,
                (int) plan.outputFrames, true);
    }

    public int maxOutputFrames() { return maxOutputFrames; }

    /** Gyro samples to keep for the whole capture, at the batched hike rate. */
    public static int gyroSampleBudget(HikeHyperlapsePlan plan) {
        return (int) Math.min(Integer.MAX_VALUE, plan.hikeMillis / 1000L * HikeHyperlapsePlan.GYRO_HZ);
    }

    public static boolean supportsSpeed(int speed) {
        for (int supported : SPEED_PRESETS) if (supported == speed) return true;
        return isHikeSpeed(speed);
    }

    public static boolean isHikeSpeed(int speed) {
        for (int supported : HIKE_SPEED_PRESETS) if (supported == speed) return true;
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
                maxOutputFrames, samplingIntervalUs());
        long milliseconds = (microseconds + 999L) / 1000L;
        if (milliseconds > Integer.MAX_VALUE)
            throw new IllegalStateException("Hyperlapse duration exceeds MediaRecorder range");
        return (int) milliseconds;
    }

    public HyperlapseMoviePipeline.Sampling sampling() {
        return new HyperlapseMoviePipeline.Sampling(
                samplingIntervalUs(), ANALYSIS_WIDTH, ANALYSIS_HEIGHT, maxOutputFrames);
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
