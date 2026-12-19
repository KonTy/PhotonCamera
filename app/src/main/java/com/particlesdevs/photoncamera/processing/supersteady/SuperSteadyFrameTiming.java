package com.particlesdevs.photoncamera.processing.supersteady;

/** Camera2 frame identity and sensor-clock evidence for one admitted video result. */
public record SuperSteadyFrameTiming(
        long sequenceNumber,
        long cameraFrameNumber,
        long sensorTimestampNs,
        long rollingShutterSkewNs,
        SuperSteadyGuardrails.RuntimeState captureRuntimeState) {
    public SuperSteadyFrameTiming {
        if (sequenceNumber < 0 || cameraFrameNumber < 0)
            throw new IllegalArgumentException("frame numbers must be non-negative");
        if (sensorTimestampNs < 0)
            throw new IllegalArgumentException("sensor timestamp must be non-negative");
        if (rollingShutterSkewNs < -1L)
            throw new IllegalArgumentException("invalid rolling-shutter evidence");
        if (captureRuntimeState == null)
            throw new IllegalArgumentException("capture runtime state is required");
    }

    public boolean hasReadoutEvidence() {
        return rollingShutterSkewNs >= 0L;
    }
}
