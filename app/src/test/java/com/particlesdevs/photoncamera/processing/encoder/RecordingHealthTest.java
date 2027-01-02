package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RecordingHealthTest {
    private static final long GB = 1L << 30;

    private static RecordingHealth.Sample sample(long ms, long bytes, long free) {
        return new RecordingHealth.Sample(ms, bytes, 10, free, 80, false, 0, 100);
    }

    @Test public void healthyTakeIsQuiet() {
        RecordingHealth health = new RecordingHealth();
        for (long ms = 0; ms < 60_000; ms += 500) {
            RecordingHealth.Verdict v = health.check(sample(ms, ms * 1000, 100 * GB));
            assertNull(v.stop());
            assertTrue(v.warnings().isEmpty());
        }
    }

    @Test public void stopsWhileThereIsStillRoomToFinishTheFile() {
        // 170 MB/s of APV: 4 GB free is less than 30 seconds.
        assertNotNull(new RecordingHealth().check(sample(10_000, 1_700_000_000L, 4 * GB)).stop());
        assertNull(new RecordingHealth().check(sample(10_000, 120_000_000L, 4 * GB)).stop());
        assertNotNull(new RecordingHealth().check(sample(10_000, 1000, GB / 2)).stop());
    }

    @Test public void stopsForAnEmptyBatteryOnlyWhenUnplugged() {
        assertNotNull(new RecordingHealth().check(
                new RecordingHealth.Sample(100, 1, 1, 10 * GB, 3, false, 0, 1)).stop());
        assertNull(new RecordingHealth().check(
                new RecordingHealth.Sample(100, 1, 1, 10 * GB, 3, true, 0, 1)).stop());
    }

    @Test public void stalledFramesDataAndSoundWarnOnceUntilTheRepeatInterval() {
        RecordingHealth health = new RecordingHealth();
        int warnings = 0;
        for (long ms = 0; ms <= 12_000; ms += 500) {
            RecordingHealth.Verdict v = health.check(
                    new RecordingHealth.Sample(ms, 5, 4000, 10 * GB, 80, false, 0, 0));
            assertNull(v.stop());
            warnings += v.warnings().size();
        }
        assertEquals(3, warnings);
    }

    @Test public void unknownReadingsDoNotWarn() {
        RecordingHealth health = new RecordingHealth();
        for (long ms = 0; ms <= 12_000; ms += 500) {
            assertTrue(health.check(new RecordingHealth.Sample(
                    ms, ms, -1, -1, 80, false, -1, -1)).warnings().isEmpty());
        }
    }

    private static RecordingHealth.Sample picture(long ms, int brightest) {
        return new RecordingHealth.Sample(ms, ms, 10, 100 * GB, 80, false, 0, 100, brightest);
    }

    @Test public void aMinuteOfBlackStopsTheTakeAndLightRestartsTheCount() {
        RecordingHealth health = new RecordingHealth(true);
        for (long ms = 0; ms < 60_000; ms += 500) assertNull(health.check(picture(ms, 5)).stop());
        assertNotNull(health.check(picture(60_000, 5)).stop());

        health = new RecordingHealth(true);
        for (long ms = 0; ms < 200_000; ms += 500)
            assertNull(health.check(picture(ms, ms % 50_000 == 0 ? 200 : 5)).stop());

        health = new RecordingHealth(true);
        for (long ms = 0; ms < 200_000; ms += 500) assertNull(health.check(picture(ms, -1)).stop());
    }

    @Test public void blackNeverStopsATakeUnlessAsked() {
        RecordingHealth health = new RecordingHealth();
        for (long ms = 0; ms < 200_000; ms += 500) assertNull(health.check(picture(ms, 5)).stop());
    }
}
