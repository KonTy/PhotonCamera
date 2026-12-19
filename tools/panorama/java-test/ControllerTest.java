import com.particlesdevs.photoncamera.processing.panorama.*;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaSession.State;
import java.util.*;

public class ControllerTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }

    static class FakeHost implements PanoramaController.Host {
        boolean locked; int lockChanges, captures, previews; State fin; String finOut;
        PanoramaController.SweepUi last; final List<Double> shotYaws = new ArrayList<>();
        public void lockExposure(boolean l) { locked = l; lockChanges++; }
        public void requestCapture(int i) { captures++; }
        public void showSweep(PanoramaController.SweepUi u) { last = u; }
        public void runBackground(Runnable r) { r.run(); }
        public void showPreview(Object p) { previews++; }
        public void onFinished(State s, String o) { fin = s; finOut = o; }
        public StitchPipeline.Engine engine() {
            return new StitchPipeline.Engine() {
                public void features(List<String> f, StitchPipeline.StageSink k) {}
                public void matchAndHomography(StitchPipeline.StageSink k) {}
                public void bundleAdjust(StitchPipeline.StageSink k) {}
                public void exposureCompensation(StitchPipeline.StageSink k) {}
                public void findSeams(StitchPipeline.StageSink k) {}
                public void blendTile(int t, int n, StitchPipeline.StageSink k) { k.preview("t" + t); }
                public void encode(String o, StitchPipeline.StageSink k) {}
            };
        }
    }

    public static void main(String[] a) {
        double fov = Math.toRadians(65), step = PanoramaGuidance.yawForOverlap(fov, 0.30);

        FakeHost h = new FakeHost();
        PanoramaController c = new PanoramaController(h);
        c.start(fov, 1, 10, "pano.jpg");
        check(h.locked, "AE/AWB locked when sweep starts");
        int saveIn = -1, n = 0; List<Double> yaws = new ArrayList<>();
        int lastCaptures = 0;
        for (double yaw = 0; yaw <= Math.toRadians(150); yaw += Math.toRadians(0.5)) {
            c.onOrientation(yaw, 0.01, Math.toRadians(1));
            if (h.captures > lastCaptures) { yaws.add(yaw); lastCaptures = h.captures; saveIn = 3; }
            if (saveIn > 0 && --saveIn == 0) c.onFrameSaved("f" + (n++) + ".jpg");
        }
        check(yaws.size() == 4, "sweep of 150 deg takes 4 frames (got " + yaws.size() + ")");
        boolean gaps = true;
        for (int i = 1; i < yaws.size(); i++) { double d = yaws.get(i) - yaws.get(i - 1); gaps &= d >= step - 1e-6 && d <= step + Math.toRadians(1.5); }
        check(gaps, "shots land on the 30% overlap yaw step");
        check(c.finish() && h.fin == State.DONE && "pano.jpg".equals(h.finOut) && h.previews == 8, "finish stitches, 8 progressive previews, DONE");
        check(!h.locked, "locks released after capture");

        FakeHost lh = new FakeHost(); PanoramaController lc = new PanoramaController(lh);
        lc.start(fov, 1, 10, "o");
        lc.onOrientation(0, 0, Math.toRadians(12));
        check(lh.captures == 0 && !lh.last.levelOk, "tilted horizon blocks the shutter");
        lc.onOrientation(0.001, 0, Math.toRadians(2));
        check(lh.captures == 1, "levelled -> first frame fires");
        lc.onFrameSaved("a");
        lc.onOrientation(step * 1.7, 0, 0);
        check(lh.last.tooFast && lh.captures == 1, "too-fast sweep flagged, no shot");

        FakeHost ch = new FakeHost(); PanoramaController cc = new PanoramaController(ch);
        cc.start(fov, 1, 10, "o");
        cc.onOrientation(0, 0, 0); cc.onFrameSaved("a");
        cc.cancel();
        check(ch.fin == State.CANCELLED && !ch.locked && ch.finOut == null, "cancel mid-capture releases locks, CANCELLED");
        cc.onFrameSaved("late"); cc.onOrientation(1, 0, 0);
        check(cc.frames().size() == 1 && ch.captures == 1, "late frame/orientation after cancel ignored");
        FakeHost oh = new FakeHost(); PanoramaController oc = new PanoramaController(oh);
        oc.start(fov, 1, 10, "o"); oc.onOrientation(0, 0, 0); oc.onFrameSaved("a");
        check(!oc.finish(), "finish refuses with a single frame");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
