package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderPlanBuilder;

public final class HyperlapseCaptureSpec {
    public static final int[] SPEED_PRESETS = {2, 4, 8, 16};
    /** Hike speeds: uncapped output, for hours-long captures (60x turns a 2 h hike into 2 min). */
    public static final int[] HIKE_SPEED_PRESETS = {30, 60, 120};
    /** Lowest fixed AE range the sensor advertises (10-10): hike capture runs at this rate. */
    public static final int HIKE_SOURCE_FPS = 10;
    /**
     * Source bitrate ceilings by size. Hike sources run at 10 fps for hours; the others at 30 fps, where
     * 160 Mbit/s once filled 3.9 GB in 3 minutes.
     */
    private static final int HIKE_HD_MBPS = 12, HIKE_UHD_MBPS = 30, HD_MBPS = 24, UHD_MBPS = 60;
    /** The finished 30 fps movie is never encoded below this, however lean its source was. */
    private static final int HD_OUTPUT_MIN_BPS = 20_000_000, UHD_OUTPUT_MIN_BPS = 50_000_000;
    /** Analysis frames kept in RAM; longer sources widen the sampling stride rather than being refused. */
    public static final int ANALYSIS_FRAME_BUDGET = 20_000;
    private static final int OUTPUT_FPS = 30;
    private static final int ANALYSIS_WIDTH = 96;
    private static final int ANALYSIS_HEIGHT = 54;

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
                Integer.MAX_VALUE, isHikeSpeed(speed));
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

    public int maxOutputFrames() { return maxOutputFrames; }

    /** Gyro samples to keep for the whole capture, at the batched hike rate. */
    public static int gyroSampleBudget(HikeHyperlapsePlan plan) {
        return (int) Math.min(Integer.MAX_VALUE, plan.hikeMillis / 1000L * HikeHyperlapsePlan.GYRO_HZ);
    }

    public static boolean supportsSpeed(int speed) {
        for (int supported : SPEED_PRESETS) if (supported == speed) return true;
        return isHikeSpeed(speed);
    }

    /** Every speed the menus offer, slowest first. */
    public static int[] allSpeeds() {
        return java.util.stream.IntStream.concat(java.util.Arrays.stream(SPEED_PRESETS),
                java.util.Arrays.stream(HIKE_SPEED_PRESETS)).toArray();
    }

    public static boolean isHikeSpeed(int speed) {
        for (int supported : HIKE_SPEED_PRESETS) if (supported == speed) return true;
        return false;
    }

    public int speed() { return speed; }
    public int sourceFps() { return sourceFps; }
    public int width() { return width; }
    public int height() { return height; }
    public int bitrateBps() { return bitrateBps; }
    public boolean hevc() { return hevc; }

    public long samplingIntervalUs() {
        // Speed is always relative to the fixed 30 fps output, whatever the capture fps.
        return Math.max(1L, (1_000_000L * speed) / OUTPUT_FPS);
    }

    public HyperlapseMoviePipeline.Sampling sampling() {
        return new HyperlapseMoviePipeline.Sampling(
                samplingIntervalUs(), ANALYSIS_WIDTH, ANALYSIS_HEIGHT, ANALYSIS_FRAME_BUDGET);
    }

    public HyperlapseRenderPlanBuilder.Config planning() {
        return new HyperlapseRenderPlanBuilder.Config(
                1, 1, 6, 0.18, 200d, 80d, 3, 6d, 0.04d, 0.02d);
    }

    public static int sourceCapMbps(int speed, int width, int height) {
        if (isUhd(width, height)) return isHikeSpeed(speed) ? HIKE_UHD_MBPS : UHD_MBPS;
        return isHikeSpeed(speed) ? HIKE_HD_MBPS : HD_MBPS;
    }

    public int outputBitrateBps() {
        return Math.max(bitrateBps, isUhd(width, height) ? UHD_OUTPUT_MIN_BPS : HD_OUTPUT_MIN_BPS);
    }

    private static boolean isUhd(int width, int height) {
        return (long) width * height >= 3840L * 2160L;
    }

    public HyperlapseMoviePipeline.Output output() {
        return new HyperlapseMoviePipeline.Output(
                width, height, OUTPUT_FPS, outputBitrateBps(), hevc);
    }
}
