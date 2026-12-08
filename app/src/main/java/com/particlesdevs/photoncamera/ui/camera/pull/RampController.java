package com.particlesdevs.photoncamera.ui.camera.pull;

/**
 * One motion engine for every pulled quantity (focus diopters, zoom ratio): a timed A to B pull, a held
 * near/far move at a fixed rate, and a spring rocker whose deflection sets the speed. Time is injected,
 * so the maths are testable; the owner feeds {@link #tick(long)} once per preview frame.
 */
public final class RampController {
    /** Per-target range and units; the only thing that differs between focus and zoom. */
    public static final class Target {
        public final float min, max;
        public Target(float min, float max) { this.min = min; this.max = max; }
        float clamp(float v) { return v < min ? min : Math.min(v, max); }
        float span() { return max - min; }
    }

    /** Per-target settings, stored once per target. */
    public static final class Settings {
        public float fullSpanSeconds = 3f;
        public EasingCurve curve = new EasingCurve(1f, 1f);
        public float deadZone = 0.06f;
    }

    private final Target target;
    private final Settings settings;
    private float value;

    private boolean pulling;
    private float pullFrom, pullTo;
    private long pullStartNs;
    private long pullDurationNs;
    private float heldDirection;
    private float rockerDeflection;
    private long lastNs = -1;

    public RampController(Target target, Settings settings, float initial) {
        this.target = target;
        this.settings = settings;
        this.value = target.clamp(initial);
    }

    public float value() { return value; }
    public boolean active() { return pulling || heldDirection != 0f || rockerDeflection != 0f; }

    /** Starts an eased move to {@code to}; duration scales with the fraction of the full range covered. */
    public void pullTo(float to, long nowNs) {
        pullFrom = value;
        pullTo = target.clamp(to);
        pullStartNs = nowNs;
        float fraction = target.span() <= 0 ? 0 : Math.abs(pullTo - pullFrom) / target.span();
        pullDurationNs = Math.max(1L, (long) (fraction * settings.fullSpanSeconds * 1e9));
        pulling = true;
        heldDirection = 0f;
        rockerDeflection = 0f;
    }

    /** Hold-to-move: direction -1, 0 or +1 at the full-span rate. */
    public void hold(int direction) {
        heldDirection = Integer.signum(direction);
        if (heldDirection != 0f) { pulling = false; rockerDeflection = 0f; }
    }

    /** Rocker deflection in -1..1; release by passing 0. */
    public void rocker(float deflection) {
        rockerDeflection = deflection < -1f ? -1f : Math.min(deflection, 1f);
        if (rockerDeflection != 0f) { pulling = false; heldDirection = 0f; }
    }

    /** Unit speed 0..1 for a rocker deflection: dead zone, then the ease-in response curve. */
    public static float rockerSpeed(float deflection, float deadZone, EasingCurve curve) {
        float a = Math.abs(deflection);
        if (a <= deadZone) return 0f;
        float t = (a - deadZone) / (1f - deadZone);
        return Math.signum(deflection) * curve.apply(Math.min(t, 1f));
    }

    public void stop() { pulling = false; heldDirection = 0f; rockerDeflection = 0f; }

    /** Advances to {@code nowNs} and returns the value to put on the next request. */
    public float tick(long nowNs) {
        long dt = lastNs < 0 ? 0 : nowNs - lastNs;
        lastNs = nowNs;
        float perSecond = target.span() / Math.max(0.05f, settings.fullSpanSeconds);
        if (pulling) {
            float t = Math.min(1f, (nowNs - pullStartNs) / (float) pullDurationNs);
            value = pullFrom + (pullTo - pullFrom) * settings.curve.apply(t);
            if (t >= 1f) { value = pullTo; pulling = false; }
        } else if (heldDirection != 0f) {
            value = target.clamp(value + heldDirection * perSecond * dt / 1e9f);
        } else if (rockerDeflection != 0f) {
            float speed = rockerSpeed(rockerDeflection, settings.deadZone, settings.curve);
            value = target.clamp(value + speed * perSecond * dt / 1e9f);
        }
        return value;
    }
}
