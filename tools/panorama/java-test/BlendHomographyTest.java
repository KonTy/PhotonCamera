import com.particlesdevs.photoncamera.processing.panorama.*;
import java.util.Random;

public class BlendHomographyTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }

    public static void main(String[] args) {
        int w = 64, h = 48;
        float[] img = new float[w * h], mask = new float[w * h], flat1 = new float[w * h], flat2 = new float[w * h];
        Random r = new Random(1);
        for (int i = 0; i < img.length; i++) img[i] = r.nextFloat();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) mask[y * w + x] = x < w / 2 ? 1 : 0;
        float[] same = MultibandBlender.blend(img, img, mask, w, h, 4);
        double e = 0; for (int i = 0; i < same.length; i++) e = Math.max(e, Math.abs(same[i] - img[i]));
        check(e < 1e-4, "blend of identical images reproduces the image (err " + e + ")");

        java.util.Arrays.fill(flat1, 0.2f); java.util.Arrays.fill(flat2, 0.8f);
        float[] o = MultibandBlender.blend(flat1, flat2, mask, w, h, 4);
        check(Math.abs(o[10 * w + 2] - 0.2f) < 0.02 && Math.abs(o[10 * w + w - 3] - 0.8f) < 0.02, "far from seam keeps each source");
        boolean mono = true; for (int x = 1; x < w; x++) mono &= o[10 * w + x] >= o[10 * w + x - 1] - 1e-3;
        float jump = 0; for (int x = 1; x < w; x++) jump = Math.max(jump, Math.abs(o[10 * w + x] - o[10 * w + x - 1]));
        check(mono && jump < 0.3f, "seam is smoothed, not a hard step (max jump " + jump + ")");
        float hard = 0.6f;
        check(jump < hard, "multiband softer than 0.6 hard step");
        float[] lo = MultibandBlender.blend(flat1, flat2, mask, w, h, 1);
        float jl = 0; for (int x = 1; x < w; x++) jl = Math.max(jl, Math.abs(lo[10 * w + x] - lo[10 * w + x - 1]));
        check(jl > 0.59f, "single level is a hard seam (jump " + jl + ")");
        float[] odd = MultibandBlender.blend(new float[37 * 29], new float[37 * 29], new float[37 * 29], 37, 29, 6);
        check(odd.length == 37 * 29, "odd sizes / level clamp ok");

        double[] H = {1.1, 0.05, 20, -0.03, 0.95, -10, 1e-4, -5e-5, 1};
        int n = 60; double[][] s = new double[n][2], d = new double[n][2];
        for (int i = 0; i < n; i++) {
            s[i] = new double[]{r.nextDouble() * 1000, r.nextDouble() * 700};
            double ww = H[6] * s[i][0] + H[7] * s[i][1] + H[8];
            d[i] = new double[]{(H[0] * s[i][0] + H[1] * s[i][1] + H[2]) / ww, (H[3] * s[i][0] + H[4] * s[i][1] + H[5]) / ww};
        }
        int[] all = new int[n]; for (int i = 0; i < n; i++) all[i] = i;
        double[] f = HomographyRansac.fit(s, d, all);
        double me = 0; for (int i = 0; i < n; i++) me = Math.max(me, HomographyRansac.err(f, s[i], d[i]));
        check(f != null && me < 1e-6, "DLT recovers exact homography (err " + me + ")");

        double[][] dn = new double[n][];
        for (int i = 0; i < n; i++) dn[i] = new double[]{d[i][0] + r.nextGaussian() * 0.3, d[i][1] + r.nextGaussian() * 0.3};
        for (int i = 0; i < 18; i++) dn[i] = new double[]{r.nextDouble() * 1000, r.nextDouble() * 700};
        HomographyRansac.Result res = HomographyRansac.estimate(s, dn, 2.0, 500, 42);
        boolean outliersRejected = res != null;
        if (res != null) for (int i = 0; i < 18; i++) outliersRejected &= !res.inliers[i];
        double pe = 0;
        if (res != null) for (int i = 18; i < n; i++) pe = Math.max(pe, HomographyRansac.err(res.h, s[i], d[i]));
        check(res != null && outliersRejected && res.inlierCount >= 40 && pe < 1.5, "RANSAC rejects 30% outliers (inliers " + (res == null ? -1 : res.inlierCount) + ", err " + pe + ")");
        double[][] a4 = {{0, 0}, {1, 0}, {2, 0}, {3, 0}};
        check(HomographyRansac.fit(a4, a4, new int[]{0, 1, 2, 3}) == null, "collinear points are degenerate");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
