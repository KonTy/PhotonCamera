import com.particlesdevs.photoncamera.processing.panorama.*;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaGuidance.Hint;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaSession.State;

/** Dependency-free JVM tests; run via run_java_tests.sh. Methods are JUnit-portable (copy into app/src/test). */
public class PanoramaCoreTest {
    static int failed;
    static void check(boolean ok, String name) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failed++;
    }
    static boolean near(double a, double b, double t) { return Math.abs(a - b) <= t; }
    static double rad(double d) { return Math.toRadians(d); }

    public static void main(String[] a) {
        double fov = rad(65);
        check(near(PanoramaGuidance.overlapForYaw(fov, PanoramaGuidance.yawForOverlap(fov, 0.30)), 0.30, 1e-9), "overlap/yaw roundtrip");
        check(near(Math.toDegrees(PanoramaGuidance.yawForOverlap(fov, 0.30)), 46.8, 0.1), "30% step at 65deg FOV = 46.8");

        PanoramaGuidance g = new PanoramaGuidance(fov);
        check(g.update(0, 1) == Hint.START, "start hint before first shot");
        g.markShot(0);
        check(g.update(rad(20), 1) == Hint.HOLD, "hold early");
        check(g.update(rad(44), 1) == Hint.HOLD, "hold just before target");
        check(g.update(rad(47), 1) == Hint.SHOOT, "shoot at target");
        check(g.update(rad(56), 1) == Hint.TOO_FAST, "too fast past 25%");
        PanoramaGuidance w = new PanoramaGuidance(fov);
        w.markShot(rad(350));
        check(w.update(rad(37), 1) == Hint.SHOOT, "wrap across north");
        int shots = 0; double yaw = 0, last = 0; boolean spacingOk = true;
        PanoramaGuidance s = new PanoramaGuidance(fov); s.markShot(0);
        for (int i = 1; i <= 200; i++) {
            yaw = rad(i);
            if (s.update(yaw, 1) == Hint.SHOOT) { spacingOk &= Math.toDegrees(yaw - last) >= 44 && Math.toDegrees(yaw - last) <= 48; last = yaw; s.markShot(yaw); shots++; }
        }
        check(shots >= 3 && spacingOk, "yaw-step gating spacing 44-48 deg");

        PanoramaSession p = new PanoramaSession(4);
        p.arm(); p.frameCaptured(); p.frameCaptured(); p.frameCaptured(); p.frameCaptured();
        double c = p.progress();
        p.finishCapture(2);
        double prev = p.progress();
        boolean mono = prev >= c;
        for (int i = 0; i <= 10; i++) { p.stitchProgress(i / 10.0); mono &= p.progress() >= prev; prev = p.progress(); }
        p.complete();
        check(mono && p.state() == State.DONE && p.progress() == 1.0, "progress monotonic -> DONE");

        PanoramaSession m = new PanoramaSession(4); m.arm(); m.frameCaptured(); m.cancel();
        boolean rejected = false;
        try { m.frameCaptured(); } catch (IllegalStateException e) { rejected = true; }
        check(m.state() == State.CANCELLED && rejected && m.isCancelled(), "cancel mid-capture");

        PanoramaSession t = new PanoramaSession(2); t.arm(); t.frameCaptured(); t.frameCaptured(); t.finishCapture(2);
        t.cancel();
        boolean threw = false;
        try { t.checkCancel(); } catch (PanoramaSession.CancelledException e) { threw = true; }
        check(t.state() == State.STITCHING && threw, "stitch cancel is cooperative");
        t.acknowledgeCancel();
        check(t.state() == State.CANCELLED, "acknowledgeCancel -> CANCELLED");
        PanoramaSession late = new PanoramaSession(2); late.arm(); late.frameCaptured(); late.frameCaptured(); late.finishCapture(2); late.cancel(); late.complete();
        check(late.state() == State.CANCELLED, "late complete after cancel stays cancelled");

        String x = XmpGPano.buildPacket(24000, 3000, 360, 90, 0);
        check(x.contains("GPano:FullPanoWidthPixels=\"24000\"") && x.contains("GPano:CroppedAreaLeftPixels=\"0\"")
                && x.contains("GPano:CroppedAreaTopPixels=\"4500\""), "GPano full 360 fields");
        String part = XmpGPano.buildPacket(12000, 3000, 180, 0, 0);
        check(part.contains("FullPanoWidthPixels=\"24000\"") && part.contains("CroppedAreaLeftPixels=\"6000\""), "GPano partial sweep centred");
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1, 0, 8, 'E', 'x', 'i', 'f', 0, 0, (byte) 0xFF, (byte) 0xD9};
        byte[] out = XmpGPano.insert(jpeg, x);
        check((out[12] & 0xFF) == 0xFF && (out[13] & 0xFF) == 0xE1 && out[out.length - 1] == (byte) 0xD9
                && new String(out, java.nio.charset.StandardCharsets.UTF_8).contains("http://ns.adobe.com/xap/1.0/"), "XMP APP1 placed after EXIF APP1");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
