package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyCapability;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SuperSteadyCaptureSpecTest {
    @Test public void hikeRunUsesExactFourKOverscanAndNeverClaimsEightK() {
        SuperSteadyCaptureSpec spec = new SuperSteadyCaptureSpec(
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET, 50_000_000);
        assertEquals(new SuperSteadyCapability.Size(3840, 2160), spec.sourceSize());
        assertEquals(new SuperSteadyCapability.Size(1920, 1080), spec.outputSize());
        assertEquals(30, spec.framesPerSecond());
        assertEquals(15 * 60 * 1000,
                SuperSteadyCaptureSpec.MAX_SOURCE_DURATION_MS);
        assertThrows(
                IllegalArgumentException.class,
                () -> spec.capability(
                        SuperSteadyCapability.ProducerProof.physical(
                                "OPPO/realistic-host-fingerprint",
                                "3",
                                "physical-camera-3",
                                new SuperSteadyCapability.Size(3840, 2160),
                                "paired-device-record-1",
                                "CAMERA_SENSOR_NS"),
                        "record-1"));
    }

    @Test public void unverifiedOrUnknownPresetAndZeroBitrateAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> new SuperSteadyCaptureSpec("8k-guess", 50_000_000));
        assertThrows(IllegalArgumentException.class,
                () -> new SuperSteadyCaptureSpec(
                        SuperSteadyCaptureSpec.HIKE_RUN_PRESET, 0));
        SuperSteadyCaptureSpec spec = new SuperSteadyCaptureSpec(
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET, 50_000_000);
        assertThrows(IllegalArgumentException.class,
                () -> spec.capability(SuperSteadyCapability.ProducerProof.unverified(),
                        "missing"));
    }

}
