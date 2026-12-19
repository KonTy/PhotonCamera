package com.particlesdevs.photoncamera.processing.panorama;

import java.util.ArrayList;
import java.util.List;

/**
 * Android-free glue for the guided sweep: gyro -> guidance -> auto shutter -> frame store -> stitch -> output.
 * Threading: {@code start/onOrientation/onFrameSaved/finish/cancel} must be called from ONE thread (the UI/sensor thread);
 * the stitch runs on {@link Host#runBackground}, and only {@link PanoramaSession#cancel()} state is shared.
 */
public final class PanoramaController {
    public static final double MAX_ROLL_DEG = 5.0, MAX_PITCH_DRIFT_DEG = 12.0;

    /** Everything the app has to provide. Methods are called on the controller thread unless noted. */
    public interface Host {
        void lockExposure(boolean lock);                 // AE/AWB (and AF) lock around the sweep
        void requestCapture(int index);                  // take one still, later call onFrameSaved(path)
        void showSweep(SweepUi ui);                      // guided sweep overlay
        void runBackground(Runnable r);                  // executor for the stitch
        void showPreview(Object lowResPreview);          // called from the background thread
        void onFinished(PanoramaSession.State state, String outputPath);   // background thread
        StitchPipeline.Engine engine();
    }

    /** Immutable snapshot for the overlay. */
    public static final class SweepUi {
        public final PanoramaGuidance.Hint hint;
        public final int frames;
        public final double sweptDeg, stepDeg, nextShotFraction, rollDeg, pitchDriftDeg;
        public final boolean levelOk, tooFast;
        SweepUi(PanoramaGuidance.Hint h, int f, double sw, double st, double nf, double roll, double pd, boolean lv, boolean tf) {
            hint = h; frames = f; sweptDeg = sw; stepDeg = st; nextShotFraction = nf; rollDeg = roll; pitchDriftDeg = pd; levelOk = lv; tooFast = tf;
        }
    }

    private final Host host;
    private PanoramaSession session;
    private PanoramaGuidance guidance;
    private final List<String> frames = new ArrayList<>();
    private double fov, stepRad, startYaw, startPitch, lastShotYaw;
    private int direction, maxFrames, requested;
    private boolean pending;
    private String output;

    public PanoramaController(Host host) { this.host = host; }

    public PanoramaSession session() { return session; }
    public List<String> frames() { return frames; }

    public void start(double fovRad, int direction, int maxFrames, String outputPath) {
        this.fov = fovRad; this.direction = direction >= 0 ? 1 : -1; this.maxFrames = maxFrames; this.output = outputPath;
        frames.clear(); requested = 0; pending = false;
        guidance = new PanoramaGuidance(fovRad);
        stepRad = PanoramaGuidance.yawForOverlap(fovRad, PanoramaGuidance.TARGET);
        session = new PanoramaSession(maxFrames);
        session.arm();
        host.lockExposure(true);
        startYaw = Double.NaN;
    }

    public void onOrientation(double yaw, double pitch, double roll) {
        if (session == null || !(session.state() == PanoramaSession.State.ARMED || session.state() == PanoramaSession.State.CAPTURING)) return;
        if (Double.isNaN(startYaw)) { startYaw = yaw; startPitch = pitch; lastShotYaw = yaw; }
        double rollDeg = Math.toDegrees(roll), drift = Math.toDegrees(pitch - startPitch);
        boolean level = Math.abs(rollDeg) <= MAX_ROLL_DEG && Math.abs(drift) <= MAX_PITCH_DRIFT_DEG;
        PanoramaGuidance.Hint hint = guidance.update(yaw, direction);
        double delta = Math.max(0, PanoramaGuidance.wrapPi(yaw - lastShotYaw) * direction);
        boolean tooFast = hint == PanoramaGuidance.Hint.TOO_FAST;
        double swept = Math.toDegrees(Math.max(0, PanoramaGuidance.wrapPi(yaw - startYaw) * direction));
        host.showSweep(new SweepUi(hint, frames.size(), swept, Math.toDegrees(stepRad), Math.min(1.0, delta / stepRad),
                rollDeg, drift, level, tooFast));
        boolean fire = (hint == PanoramaGuidance.Hint.START || hint == PanoramaGuidance.Hint.SHOOT) && level && !pending && requested < maxFrames;
        if (fire) {
            guidance.markShot(yaw); lastShotYaw = yaw; pending = true;
            host.requestCapture(requested++);
        }
    }

    public void onFrameSaved(String path) {
        if (session == null || !(session.state() == PanoramaSession.State.ARMED || session.state() == PanoramaSession.State.CAPTURING)) return;
        frames.add(path); pending = false;
        session.frameCaptured();
        if (frames.size() >= maxFrames) finish();
    }

    /** Ends capture and stitches in the background. Returns false if fewer than 2 frames were taken. */
    public boolean finish() {
        if (session == null || frames.size() < 2 || pending && frames.size() < 2) return false;
        if (session.state() != PanoramaSession.State.CAPTURING) return false;
        session.finishCapture(2);
        host.lockExposure(false);
        final PanoramaSession s = session; final List<String> fr = new ArrayList<>(frames); final String out = output;
        host.runBackground(() -> {
            new StitchPipeline(s, host.engine(), new StitchPipeline.Listener() {
                public void onStage(String st) {}
                public void onPreview(Object p) { host.showPreview(p); }
            }).run(fr, 8, out);
            host.onFinished(s.state(), out);
        });
        return true;
    }

    public void cancel() {
        if (session == null) return;
        PanoramaSession.State before = session.state();
        session.cancel();
        if (before == PanoramaSession.State.ARMED || before == PanoramaSession.State.CAPTURING) {
            host.lockExposure(false);
            host.onFinished(PanoramaSession.State.CANCELLED, null);
        }
    }
}
