package com.particlesdevs.photoncamera.capture;

import android.media.MediaFormat;

import java.util.Objects;

public final class TimelapseCaptureSpec {
    public enum Variant {
        NORMAL,
        NIGHT_SKY
    }

    public static final int MIN_FRAMES = 2;
    public static final int MAX_FRAMES = 600;
    public static final long MIN_INTERVAL_MS = 1_000L;
    /** Night-sky needs a trail-safe exposure plus settle time, so shorter saved periods are raised for that run only. */
    public static final long NIGHT_SKY_MIN_INTERVAL_MS = 45_000L;

    public static long nightSkyAdmissionInterval(long savedIntervalMillis) {
        return Math.max(NIGHT_SKY_MIN_INTERVAL_MS, savedIntervalMillis);
    }
    public static final long MAX_INTERVAL_MS = 300_000L;
    public static final int MAX_BITRATE_BPS = 200_000_000;

    private final Variant variant;
    private final int frameCount;
    private final long intervalMillis;
    private final int outputWidth;
    private final int outputHeight;
    private final int outputFps;
    private final int bitrateBps;
    private final boolean hevc;

    public TimelapseCaptureSpec(Variant variant, int frameCount, long intervalMillis,
                                int outputWidth, int outputHeight, int outputFps,
                                int bitrateBps, boolean hevc) {
        this(variant, frameCount, intervalMillis, outputWidth, outputHeight, outputFps,
                bitrateBps, hevc, MAX_FRAMES);
    }

    private TimelapseCaptureSpec(Variant variant, int frameCount, long intervalMillis,
                                 int outputWidth, int outputHeight, int outputFps,
                                 int bitrateBps, boolean hevc, int maxFrames) {
        this.variant = Objects.requireNonNull(variant, "Timelapse variant is required");
        if (frameCount < MIN_FRAMES || frameCount > maxFrames)
            throw new IllegalArgumentException("Timelapse frame count is outside 2-" + maxFrames);
        if (intervalMillis < MIN_INTERVAL_MS || intervalMillis > MAX_INTERVAL_MS)
            throw new IllegalArgumentException("Timelapse interval is outside 1-300 seconds");
        if (outputWidth <= 0 || outputHeight <= 0
                || (outputWidth & 1) != 0 || (outputHeight & 1) != 0)
            throw new IllegalArgumentException("Timelapse output dimensions must be positive and even");
        if (outputFps <= 0 || outputFps > 120)
            throw new IllegalArgumentException("Timelapse output fps is outside 1-120");
        if (bitrateBps <= 0 || bitrateBps > MAX_BITRATE_BPS)
            throw new IllegalArgumentException("Timelapse bitrate is outside 1-200 Mbit/s");
        Math.multiplyExact(frameCount, intervalMillis);
        this.frameCount = frameCount;
        this.intervalMillis = intervalMillis;
        this.outputWidth = outputWidth;
        this.outputHeight = outputHeight;
        this.outputFps = outputFps;
        this.bitrateBps = bitrateBps;
        this.hevc = hevc;
    }

    public static TimelapseCaptureSpec normal(int frameCount, long intervalMillis,
                                              int width, int height, int fps,
                                              int bitrateBps, boolean hevc) {
        return new TimelapseCaptureSpec(Variant.NORMAL, frameCount, intervalMillis,
                width, height, fps, bitrateBps, hevc);
    }

    /** Long hike hyperlapse render: the 600-frame cap of the still timelapse modes does not apply (no cap at all). */
    public static TimelapseCaptureSpec hyperlapse(int frameCount, int width, int height, int fps,
                                                  int bitrateBps, boolean hevc) {
        return new TimelapseCaptureSpec(Variant.NORMAL, frameCount, MIN_INTERVAL_MS, width, height,
                fps, bitrateBps, hevc, Integer.MAX_VALUE);
    }

    public static TimelapseCaptureSpec nightSky(int frameCount, long intervalMillis,
                                                int width, int height, int fps,
                                                int bitrateBps, boolean hevc) {
        return new TimelapseCaptureSpec(Variant.NIGHT_SKY, frameCount, intervalMillis,
                width, height, fps, bitrateBps, hevc);
    }

    public static TimelapseCaptureSpec fromDuration(Variant variant, long durationMillis,
                                                    long intervalMillis, int width, int height,
                                                    int fps, int bitrateBps, boolean hevc) {
        if (durationMillis < 2L * intervalMillis)
            throw new IllegalArgumentException("Timelapse duration must span at least two frames");
        long count = (durationMillis + intervalMillis - 1L) / intervalMillis + 1L;
        if (count > MAX_FRAMES || count > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Timelapse duration exceeds 600 frames");
        return new TimelapseCaptureSpec(variant, (int) count, intervalMillis,
                width, height, fps, bitrateBps, hevc);
    }

    /** The same recipe for what was really captured or for a differently oriented output. */
    public TimelapseCaptureSpec with(int frames, long interval, int width, int height) {
        return new TimelapseCaptureSpec(variant, frames, interval, width, height, outputFps,
                bitrateBps, hevc);
    }

    public Variant variant() { return variant; }
    public int frameCount() { return frameCount; }
    public long intervalMillis() { return intervalMillis; }
    public int outputWidth() { return outputWidth; }
    public int outputHeight() { return outputHeight; }
    public int outputFps() { return outputFps; }
    public int bitrateBps() { return bitrateBps; }
    public boolean hevc() { return hevc; }
    public boolean nightSky() { return variant == Variant.NIGHT_SKY; }
    public long captureDurationMillis() {
        return Math.multiplyExact(frameCount - 1L, intervalMillis);
    }
    public String mimeType() {
        return hevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
    }
    public long presentationTimeNs(int frameIndex) {
        if (frameIndex < 0) throw new IllegalArgumentException("Negative timelapse frame index");
        return Math.multiplyExact(frameIndex, 1_000_000_000L) / outputFps;
    }
    public long presentationTimeUs(int frameIndex) {
        return presentationTimeNs(frameIndex) / 1_000L;
    }
    public long exclusiveEndTimeUs() {
        return Math.multiplyExact(frameCount, 1_000_000L) / outputFps;
    }
    public double outputDurationSeconds() {
        return frameCount / (double) outputFps;
    }
}
