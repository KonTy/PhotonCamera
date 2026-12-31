package com.particlesdevs.photoncamera.ui.camera;

/** Even perceived zoom speed, stopping on each lens so it can be chosen without looking. */
final class HardwareZoomStep {
    static final float FACTOR = 1.08f;

    private HardwareZoomStep() {}

    static float next(float current, int direction, float[] lenses, float min, float max) {
        float to = direction > 0 ? current * FACTOR : current / FACTOR;
        to = Math.max(min, Math.min(max, to));
        for (float lens : lenses) {
            boolean crossed = direction > 0
                    ? lens > current + 1e-3f && lens <= to
                    : lens < current - 1e-3f && lens >= to;
            if (crossed) to = lens;
        }
        return to;
    }
}
