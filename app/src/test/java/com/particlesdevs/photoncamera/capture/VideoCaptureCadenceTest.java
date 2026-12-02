package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class VideoCaptureCadenceTest {
    private VideoCaptureCadence sample(int frames, long span) {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        for (int i = 0; i < frames; i++)
            cadence.completed(true, false, true, 60, i,
                    1 + span * i / (frames - 1), 16_666_667L);
        return cadence;
    }

    @Test public void smallFrameLossDoesNotRequestWarning() {
        assertFalse(sample(119, 2_000_000_000L).hasSignificantCadenceLoss());
        assertFalse(sample(110, 2_000_000_000L).hasSignificantCadenceLoss());
    }

    @Test public void warningThresholdIsInclusiveAtTenPercent() {
        assertTrue(sample(109, 2_000_000_000L).hasSignificantCadenceLoss());
        assertTrue(sample(108, 2_000_000_000L).hasSignificantCadenceLoss());
    }

    @Test public void recorderLossThresholdIsInclusiveWithoutSubtractingCompletedResults() {
        VideoCaptureCadence cadence = sample(120, 1_983_333_333L);
        for (int i = 4; i < 15; i++) cadence.bufferLost(true, i);
        assertFalse(cadence.hasSignificantCadenceLoss());
        cadence.bufferLost(true, 15);
        assertTrue(cadence.hasSignificantCadenceLoss());
    }

    @Test public void lostRequestsOutsideCompletedFrameRangeExpandTheDenominator() {
        VideoCaptureCadence cadence = sample(120, 1_983_333_333L);
        for (int i = 118; i < 130; i++) cadence.bufferLost(true, i);
        assertFalse(cadence.hasSignificantCadenceLoss());
    }

    @Test public void inactiveAndUnreliableBufferLossesCannotInventWarning() {
        VideoCaptureCadence inactive = sample(120, 1_983_333_333L);
        VideoCaptureCadence duplicate = sample(120, 1_983_333_333L);
        VideoCaptureCadence invalid = sample(120, 1_983_333_333L);
        for (int i = 0; i < 20; i++) {
            inactive.bufferLost(false, i);
            duplicate.bufferLost(true, 5);
            invalid.bufferLost(true, -1);
        }
        assertFalse(inactive.hasSignificantCadenceLoss());
        assertFalse(duplicate.hasSignificantCadenceLoss());
        assertFalse(invalid.hasSignificantCadenceLoss());
    }

    @Test public void outOfOrderBufferLossFramesCannotInventWarning() {
        VideoCaptureCadence cadence = sample(120, 1_983_333_333L);
        for (int i = 0; i < 12; i++) cadence.bufferLost(true, i);
        cadence.bufferLost(true, 10);
        assertFalse(cadence.hasSignificantCadenceLoss());
    }

    @Test public void recorderLossWarningHandlesFullWidthFrameNumbers() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        for (int i = 0; i < 120; i++) {
            long frame = Long.MAX_VALUE - 119 + i;
            cadence.completed(true, false, true, 60, frame,
                    1 + 1_983_333_333L * i / 119, 16_666_667L);
            if (i < 12) cadence.bufferLost(true, frame);
        }
        assertTrue(cadence.hasSignificantCadenceLoss());
    }

    @Test public void unobservedShortAndUnreliableCadenceCannotInventDropWarning() {
        assertFalse(new VideoCaptureCadence().hasSignificantCadenceLoss());
        assertFalse(sample(10, 999_999_999L).hasSignificantCadenceLoss());
        VideoCaptureCadence missing = sample(10, 2_000_000_000L);
        missing.completed(true, false, true, 60, 10, null, 16_666_667L);
        assertFalse(missing.hasSignificantCadenceLoss());
        VideoCaptureCadence unproven = sample(10, 2_000_000_000L);
        unproven.unprovenRequest();
        assertFalse(unproven.hasSignificantCadenceLoss());
    }

    @Test public void preStartAndDrainDoNotBecomeActiveSensorEvidence() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.completed(false, false, true, 30, 1, 1L, 33_333_333L);
        cadence.completed(true, false, true, 30, 2, 100L, 33_333_333L);
        cadence.completed(true, false, true, 30, 3, 33_333_433L, 33_333_334L);
        cadence.completed(true, true, true, 30, 4, 999_999_999L, 100_000_000L);
        String report = cadence.finish(true);
        assertTrue(report.contains("before_start_frames=1 active_frames=2 draining_frames=1"));
        assertTrue(report.contains("sensor_span_ns=33333333"));
        assertTrue(report.contains("minimum_frame_duration_ns=33333333 maximum_frame_duration_ns=33333334"));
        assertTrue(report.contains("encoded_delivery=UNVERIFIED physical_no_drop=UNVERIFIED"));
    }

    @Test public void gapCountersDescribeObservationsWithoutInventingEncodedDrops() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.completed(true, false, true, 30, 5, 1L, 33_461_667L);
        cadence.completed(true, false, false, 30, 6, 33_461_668L, 33_461_667L);
        cadence.completed(true, false, true, 30, 8, 100_385_002L, 33_461_667L);
        String report = cadence.finish(true);
        assertTrue(report.contains("non_repeating_active_frames=1"));
        assertTrue(report.contains("minimum_gap_ns=33461667 maximum_gap_ns=66923334"));
        assertTrue(report.contains("gaps_above_one_and_half_nominal_periods=1"));
        assertTrue(report.contains("observed_frame_number_gaps=1"));
        assertFalse(report.contains("encoded_drops=0"));
    }

    @Test public void missingAndOutOfOrderResultsRemainExplicit() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.completed(true, false, true, 30, 4, 100L, 10L);
        cadence.completed(true, false, true, 30, 4, 100L, null);
        cadence.completed(true, false, true, 30, 3, 90L, -1L);
        cadence.completed(true, false, true, 30, -1, null, 0L);
        String report = cadence.finish(false);
        assertTrue(report.contains("invalid_timestamps=1 non_increasing_timestamps=2"));
        assertTrue(report.contains("invalid_frame_numbers=1 non_increasing_frame_numbers=2"));
        assertTrue(report.contains("invalid_frame_durations=3"));
        assertTrue(report.contains("last_sensor_timestamp_ns=100 sensor_span_ns=0"));
        assertTrue(report.contains("recorder_finalized=false"));
    }

    @Test public void lossFailureAndAbortCountersSeparateActiveFromOtherPhases() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.failed(true);
        cadence.failed(false);
        cadence.bufferLost(true, 1);
        cadence.bufferLost(false, 2);
        cadence.repeatingAborted(true);
        cadence.repeatingAborted(false);
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=1 other_capture_failures=1"));
        assertTrue(report.contains("active_buffer_losses=1 other_buffer_losses=1"));
        assertTrue(report.contains("active_repeating_aborts=1 other_repeating_aborts=1"));
    }

    @Test public void noFramesIsUnobservedNotSuccessfulCadence() {
        String report = new VideoCaptureCadence().finish(false);
        assertTrue(report.contains("active_frames=0"));
        assertTrue(report.contains("requested_fps=UNOBSERVED"));
        assertTrue(report.contains("minimum_gap_ns=UNOBSERVED"));
        assertTrue(report.contains("minimum_frame_duration_ns=UNOBSERVED"));
        assertTrue(report.contains("physical_no_drop=UNVERIFIED"));
    }

    @Test public void terminalReportIsExactlyOnceAndRejectsLateMutation() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.finish(true);
        assertThrows(IllegalStateException.class, () -> cadence.finish(true));
        assertThrows(IllegalStateException.class,
                () -> cadence.completed(true, false, true, 30, 1, 1L, 1L));
        assertThrows(IllegalStateException.class, () -> cadence.failed(true));
        assertThrows(IllegalStateException.class, () -> cadence.bufferLost(true, 1));
        assertThrows(IllegalStateException.class, () -> cadence.repeatingAborted(true));
        assertThrows(IllegalStateException.class, cadence::unprovenRequest);
    }

    @Test public void missingRequestProofIsExplicitAndNeverInventsActiveFrames() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.unprovenRequest();
        String report = cadence.finish(false);
        assertTrue(report.contains("active_frames=0"));
        assertTrue(report.contains("callbacks_without_recorder_target_proof=1"));
    }

    @Test public void highSpeedBatchProvenanceIsReportedWithoutProvingSensorRate() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.highSpeedBatch(240, new int[]{2, 1, 1, 1}, new int[]{1, 1, 1, 1});
        String report = cadence.finish(true);

        assertTrue(report.contains("high_speed_batch_fps=240"));
        assertTrue(report.contains("high_speed_batch_list_length=4"));
        assertTrue(report.contains(
                "high_speed_batch_target_and_recorder_counts=[2:1,1:1,1:1,1:1]"));
        assertTrue(report.contains(
                "callback_timestamp_domain=CAMERA2_HIGH_SPEED_BATCH_RECONSTRUCTED"));
        assertTrue(report.contains("sensor_acquisition_rate=UNVERIFIED"));
        assertTrue(report.contains("encoded_delivery=UNVERIFIED"));
    }

    @Test public void recorderOnlyHighSpeedListsAreNotLabeledAsReconstructed() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.highSpeedBatch(240, new int[]{1, 1, 1, 1}, new int[]{1, 1, 1, 1});
        String report = cadence.finish(true);

        assertTrue(report.contains(
                "callback_timestamp_domain=CAMERA2_HIGH_SPEED_RECORDER_ONLY_UNEXPANDED"));
        assertFalse(report.contains("CAMERA2_HIGH_SPEED_BATCH_RECONSTRUCTED"));
        assertTrue(report.contains("sensor_acquisition_rate=UNVERIFIED"));
    }

    @Test public void invalidHighSpeedTargetProofCannotEnterTheReport() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        assertThrows(IllegalArgumentException.class,
                () -> cadence.highSpeedBatch(240, new int[]{0}, new int[]{0}));
        assertThrows(IllegalArgumentException.class,
                () -> cadence.highSpeedBatch(240, new int[]{1}, new int[]{2}));
        assertThrows(IllegalArgumentException.class,
                () -> cadence.highSpeedBatch(0, new int[]{1}, new int[]{1}));
    }

    @Test public void invalidOrChangedFpsCannotSilentlyChangeAnAttempt() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        assertThrows(IllegalArgumentException.class,
                () -> cadence.completed(true, false, true, 0, 1, 1L, 1L));
        cadence.completed(true, false, true, 30, 1, 1L, 1L);
        assertThrows(IllegalArgumentException.class,
                () -> cadence.completed(true, false, true, 60, 2, 2L, 1L));
    }

    @Test public void fullWidthPositiveDurationsAndFrameNumbersDoNotOverflowSentinels() {
        VideoCaptureCadence cadence = new VideoCaptureCadence();
        cadence.completed(true, false, true, 30, Long.MAX_VALUE - 1, 1L, Long.MAX_VALUE);
        cadence.completed(true, false, true, 30, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE);
        String report = cadence.finish(true);
        assertTrue(report.contains("minimum_frame_duration_ns=" + Long.MAX_VALUE));
        assertTrue(report.contains("maximum_gap_ns=" + (Long.MAX_VALUE - 1)));
        assertTrue(report.contains("observed_frame_number_gaps=0"));
    }
}
