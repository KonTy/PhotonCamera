package com.particlesdevs.photoncamera.probe;

import java.util.Arrays;
import java.util.List;

/** One high-speed probe configuration; the plan goes from the app's own layout to the barest one. */
final class HfrAttempt {
    final boolean withPreview;
    final boolean rateHints;

    private HfrAttempt(boolean withPreview, boolean rateHints) {
        this.withPreview = withPreview;
        this.rateHints = rateHints;
    }

    /** First the app's layout (preview + recorder targets), then recorder only, then no codec rate hints. */
    static List<HfrAttempt> plan() {
        return Arrays.asList(new HfrAttempt(true, true), new HfrAttempt(false, true), new HfrAttempt(true, false));
    }
}
