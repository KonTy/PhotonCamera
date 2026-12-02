package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.List;
import java.util.Objects;

/**
 * Exact start/end ownership for a bounded camera-to-recorder sequence.
 * A startup prefix may be discarded only when the remaining MediaRecorder PTS
 * and CaptureResult timestamps form the same continuous sequence.
 */
final class SuperSteadyMediaAlignment {
    static final int MAX_VIDEO_PREFIX_FRAMES = 4;
    static final int MAX_TIMING_PREFIX_FRAMES = 4;
    static final int MAX_TRAILING_FRAMES = 5;
    static final int MINIMUM_ALIGNED_FRAMES = 2;

    private final int videoStartIndex;
    private final int timingStartIndex;
    private final int frameCount;
    private final List<Long> videoPresentationTimesUs;
    private final List<SuperSteadyFrameTiming> timings;

    private SuperSteadyMediaAlignment(
            int videoStartIndex,
            int timingStartIndex,
            int frameCount,
            List<Long> videoPresentationTimesUs,
            List<SuperSteadyFrameTiming> timings) {
        this.videoStartIndex = videoStartIndex;
        this.timingStartIndex = timingStartIndex;
        this.frameCount = frameCount;
        this.videoPresentationTimesUs = videoPresentationTimesUs;
        this.timings = timings;
    }

    static SuperSteadyMediaAlignment find(
            List<Long> videoPresentationTimesUs,
            List<SuperSteadyFrameTiming> timings,
            long nominalFramePeriodNs,
            long maximumRelativeSkewUs) {
        Objects.requireNonNull(videoPresentationTimesUs, "videoPresentationTimesUs");
        Objects.requireNonNull(timings, "timings");
        if (nominalFramePeriodNs <= 0 || maximumRelativeSkewUs < 0)
            throw new IllegalArgumentException("valid Super Steady alignment bounds are required");
        requireStrictVideoTimes(videoPresentationTimesUs);
        requireStrictSensorTimes(timings);
        SuperSteadyMediaAlignment best = null;
        int maximumVideoStart =
                Math.min(MAX_VIDEO_PREFIX_FRAMES, videoPresentationTimesUs.size() - 1);
        int maximumTimingStart =
                Math.min(MAX_TIMING_PREFIX_FRAMES, timings.size() - 1);
        for (int videoStart = 0; videoStart <= maximumVideoStart; videoStart++) {
            for (int timingStart = 0; timingStart <= maximumTimingStart; timingStart++) {
                int available = Math.min(
                        videoPresentationTimesUs.size() - videoStart,
                        timings.size() - timingStart);
                int matching = matchingFrames(
                        videoPresentationTimesUs,
                        timings,
                        videoStart,
                        timingStart,
                        available,
                        nominalFramePeriodNs,
                        maximumRelativeSkewUs);
                int trailingVideo =
                        videoPresentationTimesUs.size() - videoStart - matching;
                int trailingTiming =
                        timings.size() - timingStart - matching;
                if (matching < MINIMUM_ALIGNED_FRAMES
                        || trailingVideo > MAX_TRAILING_FRAMES
                        || trailingTiming > MAX_TRAILING_FRAMES) {
                    continue;
                }
                SuperSteadyMediaAlignment candidate = new SuperSteadyMediaAlignment(
                        videoStart,
                        timingStart,
                        matching,
                        videoPresentationTimesUs,
                        timings);
                if (better(candidate, best)) best = candidate;
            }
        }
        if (best == null) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "decoded media and Camera2 sensor timestamps have no exact bounded "
                            + "continuous sequence");
        }
        return best;
    }

    int videoStartIndex() {
        return videoStartIndex;
    }

    int timingStartIndex() {
        return timingStartIndex;
    }

    int frameCount() {
        return frameCount;
    }

    boolean matchesInputs(
            List<Long> videoPresentationTimesUs,
            List<SuperSteadyFrameTiming> timings) {
        return this.videoPresentationTimesUs == videoPresentationTimesUs
                && this.timings == timings;
    }

    private static int matchingFrames(
            List<Long> videoTimes,
            List<SuperSteadyFrameTiming> timings,
            int videoStart,
            int timingStart,
            int available,
            long nominalFramePeriodNs,
            long maximumRelativeSkewUs) {
        long firstSensorTimestampNs = timings.get(0).sensorTimestampNs();
        long maximumSensorIntervalNs =
                nominalFramePeriodNs + Math.max(1L, nominalFramePeriodNs / 5L);
        int count = 0;
        long previousSensorNs = timings.get(timingStart).sensorTimestampNs();
        long previousVideoUs = videoTimes.get(videoStart);
        for (int index = 0; index < available; index++) {
            long videoTimeUs = videoTimes.get(videoStart + index);
            SuperSteadyFrameTiming timing = timings.get(timingStart + index);
            long sensorTimeFromSessionStartUs =
                    (timing.sensorTimestampNs() - firstSensorTimestampNs) / 1000L;
            if (Math.abs(videoTimeUs - sensorTimeFromSessionStartUs)
                    > maximumRelativeSkewUs) {
                break;
            }
            if (index > 0) {
                long sensorIntervalNs =
                        timing.sensorTimestampNs() - previousSensorNs;
                long videoIntervalUs =
                        videoTimeUs - previousVideoUs;
                if (sensorIntervalNs <= 0
                        || sensorIntervalNs > maximumSensorIntervalNs
                        || videoIntervalUs <= 0) {
                    break;
                }
            }
            previousSensorNs = timing.sensorTimestampNs();
            previousVideoUs = videoTimeUs;
            count++;
        }
        return count;
    }

    private static boolean better(
            SuperSteadyMediaAlignment candidate,
            SuperSteadyMediaAlignment current) {
        if (current == null || candidate.frameCount > current.frameCount) return true;
        if (candidate.frameCount < current.frameCount) return false;
        int candidateTrim = candidate.videoStartIndex + candidate.timingStartIndex;
        int currentTrim = current.videoStartIndex + current.timingStartIndex;
        if (candidateTrim != currentTrim) return candidateTrim < currentTrim;
        return candidate.videoStartIndex < current.videoStartIndex;
    }

    private static void requireStrictVideoTimes(List<Long> times) {
        if (times.isEmpty())
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "source video has no presentation timestamps");
        long previous = Long.MIN_VALUE;
        for (Long timestamp : times) {
            if (timestamp == null || timestamp < 0 || timestamp <= previous) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "source video presentation timestamps are not strictly increasing");
            }
            previous = timestamp;
        }
    }

    private static void requireStrictSensorTimes(
            List<SuperSteadyFrameTiming> timings) {
        if (timings.isEmpty())
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "no owned Camera2 frame timestamps are available");
        long previous = Long.MIN_VALUE;
        long previousSequence = -1L;
        for (SuperSteadyFrameTiming timing : timings) {
            if (timing == null
                    || timing.sequenceNumber() != previousSequence + 1L
                    || timing.sensorTimestampNs() <= previous) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "owned Camera2 frame sequence is not exact");
            }
            previousSequence = timing.sequenceNumber();
            previous = timing.sensorTimestampNs();
        }
    }
}
