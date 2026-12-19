package com.particlesdevs.photoncamera.control;

public final class SubjectFocusPolicy {
    public enum Target {
        BODY(false, false),
        AUTO_BODY(true, false),
        FACE(false, false),
        EYE(false, true),
        AUTO_FACE(true, false),
        AUTO_EYE(true, true);

        private final boolean automatic;
        private final boolean eye;

        Target(boolean automatic, boolean eye) {
            this.automatic = automatic;
            this.eye = eye;
        }

        public boolean automatic() { return automatic; }
        public boolean usesEye() { return eye; }
    }
    public enum Response {
        SLOW(400_000_000L), NORMAL(200_000_000L), FAST(100_000_000L);
        public final long intervalNs;
        Response(long intervalNs) { this.intervalNs = intervalNs; }
    }

    private SubjectFocusPolicy() {}
}
