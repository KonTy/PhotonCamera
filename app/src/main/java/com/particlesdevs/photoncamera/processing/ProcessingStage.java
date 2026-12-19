package com.particlesdevs.photoncamera.processing;

import java.util.Locale;

/** Truthful per-stage progress of a long still pipeline (label for the user, 0-100 overall). */
public final class ProcessingStage {
    public final String label;
    public final int percent;

    private ProcessingStage(String label, int percent) {
        this.label = label;
        this.percent = Math.max(0, Math.min(100, percent));
    }

    public static ProcessingStage merging(int frames) {
        return new ProcessingStage(String.format(Locale.US, "Merging %d frames", frames), 10);
    }

    public static ProcessingStage cleaning() {
        return new ProcessingStage("Cleaning noise", 25);
    }

    /** Denoise occupies 30..90 of the overall bar, proportional to finished tiles. */
    public static ProcessingStage denoising(int done, int total) {
        int t = Math.max(1, total);
        int d = Math.max(0, Math.min(done, t));
        return new ProcessingStage(String.format(Locale.US, "Denoising %d/%d", d, t), 30 + 60 * d / t);
    }

    public static ProcessingStage saving() {
        return new ProcessingStage("Saving", 95);
    }
}
