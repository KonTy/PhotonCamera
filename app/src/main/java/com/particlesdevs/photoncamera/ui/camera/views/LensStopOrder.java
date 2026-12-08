package com.particlesdevs.photoncamera.ui.camera.views;

/** Child position of the highest zoom stop in the lens bar: [max, lens pill, more] vertically, [lens pill, max, more] horizontally. */
public final class LensStopOrder {
    private LensStopOrder() {}

    public static int maxStopIndex(boolean vertical, int childCount) {
        return vertical ? 0 : Math.max(0, childCount - 2);
    }
}
