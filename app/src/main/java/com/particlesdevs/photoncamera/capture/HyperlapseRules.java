package com.particlesdevs.photoncamera.capture;

/** Pure rules that keep a long hyperlapse recording alive and its footage usable. */
public final class HyperlapseRules {
    private HyperlapseRules() { }

    /** A hyperlapse whose recorder stopped cleanly is always rendered, whatever ended it. */
    public static boolean renders(boolean hyperlapse, boolean recorderStopped) {
        return hyperlapse && recorderStopped;
    }
}
