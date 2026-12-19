package com.particlesdevs.photoncamera.capture;

/** Constant-space callback diagnostics, accessed under the owning controller's video lock. */
final class VideoCaptureCadence {
    record SlowMotionEvidence(
            int requestedFps,
            long activeFrames,
            long firstTimestampNs,
            long lastTimestampNs,
            long minimumGapNs,
            long maximumGapNs,
            int highSpeedBatchFps,
            String callbackDomain) {}

    private long beforeStartFrames;
    private long activeFrames;
    private long drainingFrames;
    private long nonRepeatingActiveFrames;
    private long invalidTimestamps;
    private long nonIncreasingTimestamps;
    private long invalidFrameNumbers;
    private long nonIncreasingFrameNumbers;
    private long frameNumberGaps;
    private long invalidFrameDurations;
    private long firstTimestamp;
    private long lastTimestamp;
    private long firstFrameNumber = -1;
    private long lastFrameNumber = -1;
    private long minimumGap = Long.MAX_VALUE;
    private long maximumGap;
    private long maximumGapFrameIndex;
    private long maximumGapOffsetNs;
    private long largeGaps;
    private long minimumFrameDuration = Long.MAX_VALUE;
    private long maximumFrameDuration;
    private long activeFailures;
    private long otherFailures;
    private long activeBufferLosses;
    private long otherBufferLosses;
    private long firstBufferLossFrame = -1;
    private long lastBufferLossFrame = -1;
    private long unreliableBufferLossFrames;
    private long activeRepeatingAborts;
    private long otherRepeatingAborts;
    private long unprovenRequestCallbacks;
    private int requestedFps;
    private int highSpeedBatchFps;
    private int highSpeedBatchSubmissions;
    private String highSpeedTargetRoles = "UNOBSERVED";
    private String highSpeedCallbackDomain = "DIRECT_OR_UNOBSERVED";
    private boolean finished;

    void highSpeedBatch(int fps, int[] targetCounts, int[] recorderCounts) {
        requireOpen();
        if (fps <= 0 || targetCounts == null || recorderCounts == null
                || targetCounts.length == 0 || targetCounts.length > 32
                || targetCounts.length != recorderCounts.length)
            throw new IllegalArgumentException("Invalid high-speed request-batch provenance");
        StringBuilder roles = new StringBuilder("[");
        for (int index = 0; index < targetCounts.length; index++) {
            if (targetCounts[index] <= 0 || recorderCounts[index] < 0
                    || recorderCounts[index] > targetCounts[index])
                throw new IllegalArgumentException("Invalid high-speed request target roles");
            if (index != 0) roles.append(',');
            roles.append(targetCounts[index]).append(':').append(recorderCounts[index]);
        }
        if (highSpeedBatchFps != 0 && highSpeedBatchFps != fps)
            throw new IllegalArgumentException("High-speed batch FPS changed within an attempt");
        highSpeedBatchFps = fps;
        highSpeedBatchSubmissions++;
        highSpeedTargetRoles = roles.append(']').toString();
        boolean reconstructed = targetCounts.length > 1
                && targetCounts[0] == 2 && recorderCounts[0] == 1;
        boolean recorderOnly = true;
        for (int index = 0; index < targetCounts.length; index++)
            if (targetCounts[index] != 1 || recorderCounts[index] != 1)
                recorderOnly = false;
        highSpeedCallbackDomain = reconstructed
                ? "CAMERA2_HIGH_SPEED_BATCH_RECONSTRUCTED"
                : recorderOnly
                        ? "CAMERA2_HIGH_SPEED_RECORDER_ONLY_UNEXPANDED"
                        : "CAMERA2_HIGH_SPEED_DIRECT";
    }

    String callbackDomain() {
        return highSpeedCallbackDomain;
    }

    void completed(boolean started, boolean closing, boolean repeating, int fps,
                   long frameNumber, Long timestamp, Long frameDuration) {
        requireOpen();
        if (fps <= 0 || (requestedFps != 0 && requestedFps != fps)) {
            throw new IllegalArgumentException("Video cadence requires one positive attempt-owned FPS");
        }
        requestedFps = fps;
        if (closing) {
            drainingFrames++;
            return;
        }
        if (!started) {
            beforeStartFrames++;
            return;
        }
        activeFrames++;
        if (!repeating) nonRepeatingActiveFrames++;
        if (frameNumber < 0) invalidFrameNumbers++;
        else if (frameNumber <= lastFrameNumber) nonIncreasingFrameNumbers++;
        else {
            if (firstFrameNumber < 0) firstFrameNumber = frameNumber;
            if (lastFrameNumber >= 0 && frameNumber - lastFrameNumber > 1) frameNumberGaps++;
            lastFrameNumber = frameNumber;
        }
        if (timestamp == null || timestamp <= 0) invalidTimestamps++;
        else if (lastTimestamp != 0 && timestamp <= lastTimestamp) nonIncreasingTimestamps++;
        else {
            if (firstTimestamp == 0) firstTimestamp = timestamp;
            if (lastTimestamp != 0) {
                long gap = timestamp - lastTimestamp;
                minimumGap = Math.min(minimumGap, gap);
                if (gap > maximumGap) {
                    maximumGap = gap;
                    maximumGapFrameIndex = activeFrames;
                    maximumGapOffsetNs = timestamp - firstTimestamp;
                }
                if (gap > 1_500_000_000L / fps) largeGaps++;
            }
            lastTimestamp = timestamp;
        }
        if (frameDuration == null || frameDuration <= 0) invalidFrameDurations++;
        else {
            minimumFrameDuration = Math.min(minimumFrameDuration, frameDuration);
            maximumFrameDuration = Math.max(maximumFrameDuration, frameDuration);
        }
    }

    void failed(boolean active) {
        requireOpen();
        if (active) activeFailures++;
        else otherFailures++;
    }

    void bufferLost(boolean active, long frameNumber) {
        requireOpen();
        if (!active) {
            otherBufferLosses++;
            return;
        }
        activeBufferLosses++;
        if (frameNumber < 0 || frameNumber <= lastBufferLossFrame) {
            unreliableBufferLossFrames++;
            return;
        }
        if (firstBufferLossFrame < 0) firstBufferLossFrame = frameNumber;
        lastBufferLossFrame = frameNumber;
    }

    void repeatingAborted(boolean active) {
        requireOpen();
        if (active) activeRepeatingAborts++;
        else otherRepeatingAborts++;
    }

    void unprovenRequest() {
        requireOpen();
        unprovenRequestCallbacks++;
    }

    boolean hasSignificantCadenceLoss() {
        long span = lastTimestamp - firstTimestamp;
        if (requestedFps <= 0 || activeFrames < 2 || span < 1_000_000_000L
                || invalidTimestamps != 0 || nonIncreasingTimestamps != 0
                || invalidFrameNumbers != 0 || nonIncreasingFrameNumbers != 0
                || nonRepeatingActiveFrames != 0 || unprovenRequestCallbacks != 0) return false;
        // This is observed camera-result cadence, not a count of lost encoded frames.
        if ((activeFrames - 1) * 1_000_000_000d <= span * (double) requestedFps * 0.9d) return true;
        if (activeBufferLosses == 0 || unreliableBufferLossFrames != 0) return false;
        // Lost recorder buffers may still have completed metadata. The union's frame-number
        // span bounds the request count without subtracting losses from completed results.
        long first = Math.min(firstFrameNumber, firstBufferLossFrame);
        long last = Math.max(lastFrameNumber, lastBufferLossFrame);
        return activeBufferLosses >= ((double) (last - first) + 1d) * 0.1d;
    }

    SlowMotionEvidence slowMotionEvidence() {
        requireOpen();
        return new SlowMotionEvidence(
                requestedFps,
                activeFrames,
                firstTimestamp,
                lastTimestamp,
                maximumGap == 0 ? -1L : minimumGap,
                maximumGap,
                highSpeedBatchFps,
                highSpeedCallbackDomain);
    }

    String finish(boolean finalized) {
        requireOpen();
        finished = true;
        return "schema=1 before_start_frames=" + beforeStartFrames
                + " active_frames=" + activeFrames + " draining_frames=" + drainingFrames
                + " non_repeating_active_frames=" + nonRepeatingActiveFrames
                + " requested_fps=" + (requestedFps == 0 ? "UNOBSERVED" : requestedFps)
                + " first_sensor_timestamp_ns=" + firstTimestamp
                + " last_sensor_timestamp_ns=" + lastTimestamp
                + " sensor_span_ns=" + (lastTimestamp - firstTimestamp)
                + " minimum_gap_ns=" + (maximumGap == 0 ? "UNOBSERVED" : minimumGap)
                + " maximum_gap_ns=" + maximumGap
                + " maximum_gap_frame_index=" + maximumGapFrameIndex
                + " maximum_gap_offset_ns=" + maximumGapOffsetNs
                + " gaps_above_one_and_half_nominal_periods=" + largeGaps
                + " invalid_timestamps=" + invalidTimestamps
                + " non_increasing_timestamps=" + nonIncreasingTimestamps
                + " invalid_frame_numbers=" + invalidFrameNumbers
                + " non_increasing_frame_numbers=" + nonIncreasingFrameNumbers
                + " high_speed_batch_fps=" + (highSpeedBatchFps == 0
                        ? "UNOBSERVED" : highSpeedBatchFps)
                + " high_speed_batch_list_length="
                + (highSpeedBatchFps == 0 ? "UNOBSERVED"
                        : highSpeedTargetRoles.substring(1, highSpeedTargetRoles.length() - 1)
                                .split(",", -1).length)
                + " high_speed_batch_target_and_recorder_counts=" + highSpeedTargetRoles
                + " high_speed_batch_target_source=OWNED_CONSTRUCTION_PLUS_RETURNED_LIST"
                + " high_speed_batch_submissions=" + highSpeedBatchSubmissions
                + " observed_frame_number_gaps=" + frameNumberGaps
                + " invalid_frame_durations=" + invalidFrameDurations
                + " minimum_frame_duration_ns="
                + (maximumFrameDuration == 0 ? "UNOBSERVED" : minimumFrameDuration)
                + " maximum_frame_duration_ns=" + maximumFrameDuration
                + " active_capture_failures=" + activeFailures + " other_capture_failures=" + otherFailures
                + " active_buffer_losses=" + activeBufferLosses + " other_buffer_losses=" + otherBufferLosses
                + " unreliable_buffer_loss_frames=" + unreliableBufferLossFrames
                + " active_repeating_aborts=" + activeRepeatingAborts
                + " other_repeating_aborts=" + otherRepeatingAborts
                + " callbacks_without_recorder_target_proof=" + unprovenRequestCallbacks
                + " recorder_finalized=" + finalized
                + " callback_timestamp_domain=" + highSpeedCallbackDomain
                + " sensor_acquisition_rate=UNVERIFIED"
                + " encoded_delivery=UNVERIFIED physical_no_drop=UNVERIFIED";
    }

    private void requireOpen() {
        if (finished) throw new IllegalStateException("Video cadence already finalized");
    }
}
