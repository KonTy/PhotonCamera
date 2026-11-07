package com.particlesdevs.photoncamera.control;

public final class SubjectFocusPolicy {
    public enum Target { FACE, EYE }
    public enum Response {
        SLOW(400_000_000L), NORMAL(200_000_000L), FAST(100_000_000L);
        public final long intervalNs;
        Response(long intervalNs) { this.intervalNs = intervalNs; }
    }

    private SubjectFocusPolicy() {}
}
