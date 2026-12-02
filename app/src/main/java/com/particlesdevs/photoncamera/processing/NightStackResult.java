package com.particlesdevs.photoncamera.processing;

import java.util.List;

/** Immutable proof that a rendered Night still came from the aligned stack. */
public record NightStackResult(boolean aligned, int contributors, List<Long> timestamps) {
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
