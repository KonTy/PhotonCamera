package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/** Current EGL frame plus the runtime evidence sampled for that exact frame. */
final class SuperSteadyFramePayload {
    final SuperSteadySurfaceGraph graph;
    final SuperSteadyGuardrails.RuntimeState renderRuntimeState;
    final SuperSteadyGuardrails.RuntimeState captureRuntimeState;
    final long decodedPresentationUs;
    final long cameraFrameNumber;

    SuperSteadyFramePayload(
            SuperSteadySurfaceGraph graph,
            SuperSteadyGuardrails.RuntimeState renderRuntimeState,
            SuperSteadyGuardrails.RuntimeState captureRuntimeState,
            long decodedPresentationUs,
            long cameraFrameNumber) {
        this.graph = Objects.requireNonNull(graph, "graph");
        this.renderRuntimeState =
                Objects.requireNonNull(renderRuntimeState, "renderRuntimeState");
        this.captureRuntimeState =
                Objects.requireNonNull(captureRuntimeState, "captureRuntimeState");
        this.decodedPresentationUs = decodedPresentationUs;
        this.cameraFrameNumber = cameraFrameNumber;
    }
}
