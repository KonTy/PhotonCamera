import com.particlesdevs.photoncamera.processing.panorama.*;
import java.nio.charset.StandardCharsets;
import java.util.Random;

/** Synthetic 3-frame panorama through guidance -> match -> homography -> gains -> seam -> multiband -> GPano. */
public class EndToEndStitchTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }
    static final int FW = 400, FH = 300, SW = 960;

    static float[] scene() {
        Random r = new Random(7);
        float[] s = new float[SW * FH];
        for (int i = 0; i < s.length; i++) s[i] = r.nextFloat();
        for (int k = 0; k < 2; k++) s = blur(s);
        float mn = 1e9f, mx = -1e9f;
        for (float v : s) { mn = Math.min(mn, v); mx = Math.max(mx, v); }
        for (int i = 0; i < s.length; i++) s[i] = 0.2f + 0.6f * (s[i] - mn) / (mx - mn);
        return s;
    }
    static float[] blur(float[] s) {
        float[] o = new float[s.length];
        for (int y = 0; y < FH; y++) for (int x = 0; x < SW; x++) {
            float a = 0; int c = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int yy = y + dy, xx = x + dx;
                if (yy >= 0 && yy < FH && xx >= 0 && xx < SW) { a += s[yy * SW + xx]; c++; }
            }
            o[y * SW + x] = a / c;
        }
        return o;
    }
    static double[] inv(double[] m) {
        double a = m[0], b = m[1], c = m[2], d = m[3], e = m[4], f = m[5], g = m[6], h = m[7], i = m[8];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        return new double[]{(e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det,
                (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
                (d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det};
    }
    static double[] mul(double[] a, double[] b) {
        double[] o = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) o[i * 3 + j] += a[i * 3 + k] * b[k * 3 + j];
        return o;
    }
    /** Warp frame to canvas using canvas->frame inverse; NaN where outside. */
    static float[] warp(float[] f, double[] toCanvas) {
        double[] iv = inv(toCanvas);
        float[] o = new float[SW * FH];
        for (int y = 0; y < FH; y++) for (int x = 0; x < SW; x++) {
            double w = iv[6] * x + iv[7] * y + iv[8];
            double u = (iv[0] * x + iv[1] * y + iv[2]) / w, v = (iv[3] * x + iv[4] * y + iv[5]) / w;
            int x0 = (int) Math.floor(u), y0 = (int) Math.floor(v);
            if (x0 < 0 || y0 < 0 || x0 + 1 >= FW || y0 + 1 >= FH) { o[y * SW + x] = Float.NaN; continue; }
            double tx = u - x0, ty = v - y0;
            o[y * SW + x] = (float) ((1 - ty) * ((1 - tx) * f[y0 * FW + x0] + tx * f[y0 * FW + x0 + 1])
                    + ty * ((1 - tx) * f[(y0 + 1) * FW + x0] + tx * f[(y0 + 1) * FW + x0 + 1]));
        }
        return o;
    }

    public static void main(String[] args) {
        // guidance: shots at the yaw step for 30% overlap
        double fov = Math.toRadians(65), step = PanoramaGuidance.yawForOverlap(fov, 0.30);
        PanoramaGuidance g = new PanoramaGuidance(fov);
        g.markShot(0);
        check(g.update(step, 1) == PanoramaGuidance.Hint.SHOOT, "guidance says SHOOT at the 30% overlap yaw step");
        check(g.update(step * 1.6, 1) == PanoramaGuidance.Hint.TOO_FAST, "guidance says TOO_FAST when overlap < 25%");

        float[] sc = scene();
        int[] off = {0, 280, 560};
        double[] gainTruth = {1.0, 0.85, 1.12};
        float[][] frames = new float[3][FW * FH];
        Random nr = new Random(3);
        for (int i = 0; i < 3; i++) for (int y = 0; y < FH; y++) for (int x = 0; x < FW; x++)
            frames[i][y * FW + x] = (float) (sc[y * SW + x + off[i]] * gainTruth[i] + nr.nextGaussian() * 0.004);

        PanoramaSession s = new PanoramaSession(3);
        s.arm(); for (int i = 0; i < 3; i++) s.frameCaptured(); s.finishCapture(2);

        FeatureMatcher.Features[] ft = new FeatureMatcher.Features[3];
        for (int i = 0; i < 3; i++) ft[i] = FeatureMatcher.detect(frames[i], FW, FH, 400);
        double[][] toCanvas = new double[3][];
        toCanvas[0] = new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        boolean matchOk = true;
        for (int i = 1; i < 3; i++) {
            FeatureMatcher.Matches m = FeatureMatcher.match(ft[i - 1], ft[i], 0.8, 60);
            HomographyRansac.Result r = HomographyRansac.estimate(m.b, m.a, 1.5, 400, 11);
            matchOk &= r != null && r.inlierCount >= 15;
            if (r == null) { toCanvas[i] = toCanvas[i - 1]; continue; }
            toCanvas[i] = mul(toCanvas[i - 1], r.h);
            check(Math.abs(r.h[2] - off[i] + off[i - 1]) < 1.0 && Math.abs(r.h[5]) < 1.0, "pair " + (i - 1) + "-" + i
                    + " homography translation ~" + (off[i] - off[i - 1]) + " (got " + r.h[2] + "," + r.h[5] + ", inliers " + r.inlierCount + ")");
        }
        check(matchOk, "enough inliers on every pair");

        float[][] w = new float[3][];
        for (int i = 0; i < 3; i++) w[i] = warp(frames[i], toCanvas[i]);

        double[][] mean = new double[3][3]; boolean[][] valid = new boolean[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            if (i == j) continue;
            double sum = 0; int c = 0;
            for (int k = 0; k < w[i].length; k++) if (!Float.isNaN(w[i][k]) && !Float.isNaN(w[j][k])) { sum += w[i][k]; c++; }
            if (c > 500) { mean[i][j] = sum / c; valid[i][j] = true; }
        }
        double[] gains = ExposureGains.solve(mean, valid);
        check(Math.abs(gains[1] * gainTruth[1] / (gains[0] * gainTruth[0]) - 1) < 0.02
                && Math.abs(gains[2] * gainTruth[2] / (gains[0] * gainTruth[0]) - 1) < 0.02, "gains equalise exposure");
        for (int i = 0; i < 3; i++) for (int k = 0; k < w[i].length; k++) w[i][k] *= (float) gains[i];

        float[] acc = w[0].clone();
        for (int i = 1; i < 3; i++) {
            float[] cost = new float[SW * FH];
            int lo = SW, hi = -1;
            float[][] c2 = new float[FH][SW];
            for (int y = 0; y < FH; y++) for (int x = 0; x < SW; x++) {
                int k = y * SW + x;
                boolean both = !Float.isNaN(acc[k]) && !Float.isNaN(w[i][k]);
                c2[y][x] = both ? Math.abs(acc[k] - w[i][k]) : 1e3f;
                if (both) { lo = Math.min(lo, x); hi = Math.max(hi, x); }
            }
            float[][] sub = new float[FH][hi - lo + 1];
            for (int y = 0; y < FH; y++) System.arraycopy(c2[y], lo, sub[y], 0, hi - lo + 1);
            int[] seam = DpSeam.find(sub);
            float[] mask = new float[SW * FH], a = new float[SW * FH], b = new float[SW * FH];
            for (int y = 0; y < FH; y++) for (int x = 0; x < SW; x++) {
                int k = y * SW + x;
                boolean av = !Float.isNaN(acc[k]), bv = !Float.isNaN(w[i][k]);
                mask[k] = av && bv ? (x <= seam[y] + lo ? 1 : 0) : (av ? 1 : 0);
                a[k] = av ? acc[k] : (bv ? w[i][k] : 0);
                b[k] = bv ? w[i][k] : a[k];
            }
            float[] bl = MultibandBlender.blend(a, b, mask, SW, FH, 5);
            for (int k = 0; k < bl.length; k++) acc[k] = (Float.isNaN(acc[k]) && Float.isNaN(w[i][k])) ? Float.NaN : bl[k];
        }
        double se = 0, sa = 0, sb = 0; int n = 0;
        for (int y = 0; y < FH; y++) for (int x = 20; x < SW - 20; x++) {
            float v = acc[y * SW + x];
            if (Float.isNaN(v)) continue;
            sa += v; sb += sc[y * SW + x]; n++;
        }
        double scale = sb / sa; double maxE = 0; int mx = 0, my = 0;
        for (int y = 40; y < FH - 40; y++) for (int x = 40; x < SW - 40; x++) {
            float v = acc[y * SW + x];
            if (Float.isNaN(v)) continue;
            double e = Math.abs(v * scale - sc[y * SW + x]); se += e; if (e > maxE) { maxE = e; mx = x; my = y; }
        }
        System.out.println("mosaic mean abs err " + se / n + " max " + maxE + " at " + mx + "," + my + " px " + n);
        check(n > SW * FH * 0.9 && se / n < 0.01 && maxE < 0.15 /* free 8-DoF homography drifts ~0.5 px over the span; bundle adjustment removes it */, "mosaic matches ground truth scene with no visible seam/exposure step");

        int outW = SW; double hfov = 2 * 0 + Math.toDegrees(fov) + 2 * Math.toDegrees(step);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        byte[] outJ = XmpGPano.insert(jpeg, XmpGPano.buildPacket(outW, FH, hfov, 0, 0));
        String t = new String(outJ, StandardCharsets.UTF_8);
        check(t.contains("FullPanoWidthPixels") && t.contains("CroppedAreaImageWidthPixels"), "GPano written for stitched output");
        s.stitchProgress(1.0); s.complete();
        check(s.state() == PanoramaSession.State.DONE, "session completes");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
