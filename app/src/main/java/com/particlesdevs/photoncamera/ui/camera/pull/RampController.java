package com.particlesdevs.photoncamera.ui.camera.pull;

/**
 * One motion engine for every pulled quantity (focus diopters, zoom ratio): a timed A to B pull, a held
 * near/far move at a fixed rate, and a spring rocker whose deflection sets the speed. Time is injected,
 * so the maths are testable; the owner feeds {@link #tick(long)} once per preview frame.
 */
public final class RampController {
    /** Per-target range and units; log targets (zoom) move in stops (log2) so speed feels the same at 1x and 10x. */
    public static final class Target {
        public final float min, max;
        public final boolean log;
        public Target(float min, float max) { this(min, max, false); }
        public Target(float min, float max, boolean log) { this.min = min; this.max = max; this.log = log; }
        float clamp(float v) { return v < min ? min : Math.min(v, max); }
        float to(float v) { return log ? (float) (Math.log(v) / Math.log(2)) : v; }
        float from(float u) { return log ? (float) Math.pow(2, u) : u; }
        float span() { return to(max) - to(min); }
    }

    /** Per-target settings, stored once per target. */
    public static final class Settings {
        public float fullSpanSeconds = 3f;
        /** Full-deflection speed in target units (stops for log targets) per second; 0 derives it from fullSpanSeconds. */
        public float rate = 0f;
        /** Time to reach or leave full speed. */
        public float easeSeconds = 0.3f;
        public EasingCurve curve = new EasingCurve(1f, 1f);
        public float deadZone = 0.06f;
    }

    public static final float HOLD_SCALE = 0.5f;
    private static final float MAX_DT = 0.1f;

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
    private float velocity;
    private float releaseStartVelocity;
    private float releaseProgress = 1f;

    public RampController(Target target, Settings settings, float initial) {
        this.target = target;
        this.settings = settings;
        this.value = target.clamp(initial);
    }

    public float value() { return value; }
    public synchronized boolean active() { return pulling || heldDirection != 0f || rockerDeflection != 0f || Math.abs(velocity) > 1e-5f; }

    /** Starts an eased move to {@code to}; duration scales with the fraction of the full range covered. */
    public synchronized void pullTo(float to, long nowNs) {
        pullFrom = value;
        pullTo = target.clamp(to);
        pullStartNs = nowNs;
        float fraction = target.span() <= 0 ? 0 : Math.abs(target.to(pullTo) - target.to(pullFrom)) / target.span();
        pullDurationNs = Math.max(1L, (long) (fraction * settings.fullSpanSeconds * 1e9));
        pulling = true;
        heldDirection = 0f;
        rockerDeflection = 0f;
        velocity = 0f;
    }

    /** Hold-to-move: direction -1, 0 or +1 at the full-span rate. */
    public synchronized void hold(int direction) {
        heldDirection = Integer.signum(direction);
        if (heldDirection != 0f) { pulling = false; rockerDeflection = 0f; }
    }

    /** Rocker deflection in -1..1; release by passing 0. */
    public synchronized void rocker(float deflection) {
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

    public synchronized void jumpTo(float v) {
        value = target.clamp(v);
        stop();
    }

    public synchronized void stop() {
        pulling = false; heldDirection = 0f; rockerDeflection = 0f;
        velocity = 0f; releaseStartVelocity = 0f; releaseProgress = 1f;
        lastNs = -1;
    }

    public float rate() { return settings.rate > 0 ? settings.rate : target.span() / Math.max(0.05f, settings.fullSpanSeconds); }

    /** Advances to {@code nowNs} and returns the value to put on the next request; speed is accel-limited, never positional. */
    public synchronized float tick(long nowNs) {
        float dt = lastNs < 0 ? 0f : Math.max(0f, Math.min(MAX_DT, (nowNs - lastNs) / 1e9f));
        lastNs = nowNs;
        if (pulling) {
            float t = Math.max(0f, Math.min(1f, (nowNs - pullStartNs) / (float) pullDurationNs));
            float u0 = target.to(pullFrom), u1 = target.to(pullTo);
            value = target.clamp(target.from(u0 + (u1 - u0) * settings.curve.apply(t)));
            if (t >= 1f) { value = pullTo; pulling = false; lastNs = -1; }
            return value;
        }
        float rate = rate();
        float wanted = heldDirection != 0f ? heldDirection * HOLD_SCALE * rate
                : rockerSpeed(rockerDeflection, settings.deadZone, settings.curve) * rate;
        float easeSec = Math.max(0.05f, settings.easeSeconds);
        float next;
        if (wanted == 0f && Math.abs(velocity) > 0f) {
            if (releaseProgress >= 1f || Math.signum(releaseStartVelocity) != Math.signum(velocity)) {
                releaseStartVelocity = velocity;
                releaseProgress = 0f;
            }
            // The Out curve sets how long the glide lasts and how softly it lands: linear stops
            // short and evenly, cinema coasts for four times as long and settles gently.
            float soft = settings.curve.easeOut;
            releaseProgress = Math.min(1f, releaseProgress + dt / (easeSec * (1f + 3f * soft)));
            float p = releaseProgress;
            float shaped = p + (p * p * (3f - 2f * p) - p) * soft;
            next = releaseProgress >= 1f ? 0f : releaseStartVelocity * (1f - shaped);
        } else {
            releaseProgress = 1f;
            releaseStartVelocity = 0f;
            float maxStep = rate / easeSec * dt;
            next = velocity + Math.max(-maxStep, Math.min(maxStep, wanted - velocity));
        }
        float u = target.to(value) + (velocity + next) * 0.5f * dt;
        velocity = next;
        float clamped = target.clamp(target.from(u));
        if (clamped != target.from(u)) {
            velocity = 0f;
            releaseProgress = 1f;
        }
        value = clamped;
        if (rockerDeflection == 0f && heldDirection == 0f && Math.abs(velocity) < 1e-4f) {
            velocity = 0f;
            releaseProgress = 1f;
            lastNs = -1;
        }
        return value;
    }
}
