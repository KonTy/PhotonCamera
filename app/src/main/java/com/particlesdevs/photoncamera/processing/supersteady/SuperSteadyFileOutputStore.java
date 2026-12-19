package com.particlesdevs.photoncamera.processing.supersteady;

import java.nio.file.Path;
import java.util.Objects;

final class SuperSteadyFileOutputStore implements SuperSteadyExport.OutputStore {
    private final SuperSteadyExport.OutputStore ownedStore;
    private SuperSteadyVideoWriter encoder;

    SuperSteadyFileOutputStore(
            Path source,
            Path output,
            Path scratchRoot,
            int orientationHint,
            boolean sharedStorage) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(output, "output");
        ownedStore = SuperSteadyEncoderAdapter.ownedOutputStore(
                plan -> SuperSteadyFileReservation.reserveNew(
                        plan, source, output, scratchRoot, orientationHint, sharedStorage),
                (plan, target) -> {
                    encoder = new SuperSteadyVideoWriter(plan, target);
                    return encoder;
                });
    }

    @Override
    public SuperSteadyExport.Writer reserveNew(SuperSteadyOutputPlan plan)
            throws java.io.IOException, SuperSteadyException {
        return ownedStore.reserveNew(plan);
    }

    SuperSteadySurfaceGraph graph() {
        if (encoder == null)
            throw new IllegalStateException("Super Steady encoder was not opened");
        return encoder.graph();
    }
}
