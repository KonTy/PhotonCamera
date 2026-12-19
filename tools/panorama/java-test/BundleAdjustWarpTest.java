import com.particlesdevs.photoncamera.processing.panorama.*;
import com.particlesdevs.photoncamera.processing.panorama.SphericalWarp.Projection;
import java.util.*;

public class BundleAdjustWarpTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }

    static double[] proj(double[] R, double f, double cx, double cy, double[] d) {
        double[] c = BundleAdjust.apply(BundleAdjust.transpose(R), d);
        return c[2] < 0.2 ? null : new double[]{f * c[0] / c[2] + cx, f * c[1] / c[2] + cy};
    }

    public static void main(String[] a) {
        int W = 640, H = 480; double cx = W / 2.0, cy = H / 2.0, f = 500;
        double[][] trueRv = {{0, 0, 0}, {0.01, 0.52, 0.015}, {-0.012, 1.04, 0.02}, {0.02, 1.57, -0.01}};
        int n = trueRv.length;
        double[][] R = new double[n][];
        for (int i = 0; i < n; i++) R[i] = BundleAdjust.rodrigues(trueRv[i]);
        Random rnd = new Random(5);
        List<BundleAdjust.Obs> obs = new ArrayList<>();
        for (int i = 0; i + 1 < n; i++) for (int k = 0; k < 80; k++) {
            double yaw = trueRv[i][1] + (rnd.nextDouble() * 0.9 - 0.2) + 0.3, pitch = (rnd.nextDouble() - 0.5) * 0.4;
            double[] d = {Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
            double[] pi = proj(R[i], f, cx, cy, d), pj = proj(R[i + 1], f, cx, cy, d);
            if (pi == null || pj == null || pi[0] < 0 || pi[0] > W || pi[1] < 0 || pi[1] > H || pj[0] < 0 || pj[0] > W || pj[1] < 0 || pj[1] > H) continue;
            obs.add(new BundleAdjust.Obs(i, i + 1, pi[0] + rnd.nextGaussian() * 0.3, pi[1] + rnd.nextGaussian() * 0.3,
                    pj[0] + rnd.nextGaussian() * 0.3, pj[1] + rnd.nextGaussian() * 0.3));
        }
        check(obs.size() > 100, "synthetic correspondences generated (" + obs.size() + ")");

        // gyro seed: yaw off by ~2 deg cumulative, focal 20% off
        double[][] seed = new double[n][3];
        for (int i = 1; i < n; i++) seed[i] = new double[]{trueRv[i][0] + 0.02, trueRv[i][1] + 0.035 * i, trueRv[i][2] - 0.02};
        BundleAdjust.Result r = BundleAdjust.optimize(seed, f * 1.2, obs, cx, cy, 100);
        double worst = 0;
        for (int i = 1; i < n; i++) worst = Math.max(worst, BundleAdjust.angleBetween(R[i], BundleAdjust.rodrigues(r.rotVec[i])));
        System.out.println("BA focal " + r.focal + " rms " + r.rms + " worst rot err deg " + Math.toDegrees(worst) + " iters " + r.iterations);
        check(Math.abs(r.focal / f - 1) < 0.01, "focal recovered within 1%");
        check(Math.toDegrees(worst) < 1.0, "rotations recovered within 1 deg from a ~6 deg gyro-seed error (residual is the focal/yaw coupling: 0.6% focal ~ 0.18 deg per step)");
        check(r.rms < 0.6, "reprojection rms ~ noise level");
        double[] r0 = new double[n * 0];
        BundleAdjust.Result none = BundleAdjust.optimize(seed, f * 1.2, obs, cx, cy, 0);
        check(none.rms > 5 * r.rms, "gyro seed alone leaves large chained error (rms " + none.rms + ")");

        int outW = 3000, outH = 1000; double scale = 500;
        double[] I = BundleAdjust.rodrigues(new double[3]);
        double[] ctr = SphericalWarp.sourcePixel(Projection.SPHERICAL, I, f, cx, cy, outW / 2.0, outH / 2.0, outW, outH, scale);
        check(Math.abs(ctr[0] - cx) < 1e-9 && Math.abs(ctr[1] - cy) < 1e-9, "output centre maps to frame principal point");
        boolean rt = true;
        for (Projection pr : Projection.values()) for (int k = 0; k < 50; k++) {
            double u = 200 + rnd.nextDouble() * 2000, v = 100 + rnd.nextDouble() * 800;
            double[] src = SphericalWarp.sourcePixel(pr, R[1], f, cx, cy, u, v, outW, outH, scale);
            if (src == null) continue;
            double[] d = BundleAdjust.apply(R[1], new double[]{(src[0] - cx) / f, (src[1] - cy) / f, 1});
            double[] o = SphericalWarp.rayToOutput(pr, d, outW, outH, scale);
            rt &= Math.hypot(o[0] - u, o[1] - v) < 1e-6;
        }
        check(rt, "warp round-trips for spherical and cylindrical");
        double[] left = SphericalWarp.outputToRay(Projection.SPHERICAL, outW / 2.0 + scale * Math.PI / 2, outH / 2.0, outW, outH, scale);
        check(Math.abs(left[0] - 1) < 1e-9, "lon +90 deg is +x");

        // GPano consistency: spherical full width must be 2*pi*scale, height half of it, centred
        String pk = SphericalWarp.gpano(Projection.SPHERICAL, outW, outH, scale, 0, 0);
        int fw = (int) Math.round(2 * Math.PI * scale);
        check(pk.contains("FullPanoWidthPixels=\"" + fw + "\"") || pk.contains(">" + fw + "<"), "GPano FullPanoWidth == 2*pi*scale (" + fw + ")");
        check(pk.contains("equirectangular"), "GPano projection equirectangular");
        check(SphericalWarp.gpano(Projection.CYLINDRICAL, outW, outH, scale, 0, 0) == null, "cylindrical output gets no GPano packet");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
