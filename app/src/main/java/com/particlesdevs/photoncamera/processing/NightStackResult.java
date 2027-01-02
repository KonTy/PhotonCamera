package com.particlesdevs.photoncamera.processing;

import java.util.List;

/** Immutable proof that a rendered Night still came from the aligned stack. */
public record NightStackResult(boolean aligned, int contributors, List<Long> timestamps,
                               long exposureNs, int iso) {
    public NightStackResult(boolean aligned, int contributors, List<Long> timestamps) {
        this(aligned, contributors, timestamps, 0, 0);
    }

    public NightStackResult {
        if (contributors < 1 || timestamps == null)
            throw new IllegalArgumentException("Invalid Night stack result");
        timestamps = List.copyOf(timestamps);
        if (!aligned && contributors != 1)
            throw new IllegalArgumentException("Unaligned Night stack cannot claim contributors");
    }

    public boolean qualifiesForMovieFrame(int minimumContributors) {
        return aligned && contributors >= minimumContributors;
    }
}
