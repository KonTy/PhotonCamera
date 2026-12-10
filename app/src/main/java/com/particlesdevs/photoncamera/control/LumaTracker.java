package com.particlesdevs.photoncamera.control;

/** Template tracker (normalised cross-correlation on a small luma plane) for tap-to-object; no ML, no HAL support needed. */
public final class LumaTracker {
    public static final double TRACK_MIN = 0.6, REACQUIRE_MIN = 0.8, UPDATE_MIN = 0.9;
    public static final int LOST_AFTER = 4;
    /** Flat patches (dark drapes, sky) match anything under NCC, so they never count as a match. */
    private static final double MIN_VARIANCE = 25;
    private static final double[] NEAR_SCALES = {0.9, 0.94, 1.06, 1.1}, WIDE_SCALES = {0.8, 0.9, 0.94, 1.06, 1.1, 1.25};
    public enum State { IDLE, TRACKING, LOST }

    private byte[] tpl, goodTpl, origTpl;
    /** Per-frame scratch: trial templates for rescale (alternating) and the crop used to blend the template. */
    private byte[] trialA, trialB, cropBuf;
    private int goodW, goodH;
    private int tw, th, x, y, misses, baseSize, ticks;
    private State state = State.IDLE;
    private double score;

    public State state() { return state; }
    public double score() { return score; }
    public boolean active() { return state != State.IDLE; }
    public void reset() { state = State.IDLE; tpl = null; misses = 0; trialA = trialB = cropBuf = null; }

    /** Box in frame pixels {l,t,r,b} while tracking, else null. */
    public float[] box() { return state == State.TRACKING ? new float[]{x, y, x + tw, y + th} : null; }

    public boolean start(byte[] luma, int w, int h, int cx, int cy, int size) {
        if (luma == null || size < 8 || w < size || h < size) return false;
        tw = th = baseSize = size;
        x = Math.max(0, Math.min(w - tw, cx - tw / 2));
        y = Math.max(0, Math.min(h - th, cy - th / 2));
        tpl = crop(luma, w, x, y);
        if (variance(tpl) < 25) { reset(); return false; }
        state = State.TRACKING; misses = 0; score = 1; goodTpl = tpl; origTpl = tpl; goodW = tw; goodH = th;
        return true;
    }

    public State update(byte[] luma, int w, int h) {
        if (tpl == null || luma == null || w < tw || h < th) return state;
        if (state == State.TRACKING) {
            int r = Math.max(tw, th);
            search(luma, w, h, x - r, y - r, x + r, y + r, 2);
            if (score >= TRACK_MIN && (score < UPDATE_MIN || ++ticks % 3 == 0)) rescale(luma, w, h, NEAR_SCALES);
            else if (score < TRACK_MIN) rescale(luma, w, h, WIDE_SCALES);
            if (score >= TRACK_MIN) { misses = 0; goodTpl = tpl; goodW = tw; goodH = th; }
            else if (++misses >= LOST_AFTER) {
                state = State.LOST;
                if (goodTpl != null) { tpl = goodTpl; tw = goodW; th = goodH; }
            }
        } else {
            search(luma, w, h, 0, 0, w - tw, h - th, 4);
            if (score >= REACQUIRE_MIN) { state = State.TRACKING; misses = 0; }
        }
        return state;
    }

    /** Try the template at +-10% scale around the current position; adopt the better size (kept within 0.5x..2x). */
    private void rescale(byte[] f, int w, int h, double[] scales) {
        double base = score;
        byte[] t0 = tpl; int w0 = tw, h0 = th, x0 = x, y0 = y;
        double bestScore = base; byte[] bestTpl = null; int bw = tw, bh = th, bx = x, by = y;
        for (double k : scales) {
            int nw = (int) Math.round(w0 * k), nh = (int) Math.round(h0 * k);
            if (nw < baseSize / 2 || nw > baseSize * 2 || nw >= w || nh >= h) continue;
            byte[] r = trialBuffer(bestTpl);
            resize(origTpl, baseSize, baseSize, nw, nh, r);
            tpl = r; tw = nw; th = nh;
            int cx = Math.max(0, Math.min(w - nw, x0 + (w0 - nw) / 2)), cy = Math.max(0, Math.min(h - nh, y0 + (h0 - nh) / 2));
            double sc = -1; int sx = cx, sy = cy;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int xx = cx + dx, yy = cy + dy;
                if (xx < 0 || yy < 0 || xx + nw > w || yy + nh > h) continue;
                double v = ncc(f, w, xx, yy);
                if (v > sc) { sc = v; sx = xx; sy = yy; }
            }
            if (sc > bestScore + 0.03) { bestScore = sc; bestTpl = r; bw = nw; bh = nh; bx = sx; by = sy; }
        }
        if (bestTpl != null) { tpl = java.util.Arrays.copyOf(bestTpl, bw * bh); tw = bw; th = bh; x = bx; y = by; score = bestScore; }
        else { tpl = t0; tw = w0; th = h0; x = x0; y = y0; score = base; }
    }

    /** The scratch array that does not hold the best trial so far; sized for the largest allowed scale (2x). */
    private byte[] trialBuffer(byte[] best) {
        int max = 4 * baseSize * baseSize;
        if (trialA == null || trialA.length < max) { trialA = new byte[max]; trialB = new byte[max]; }
        return best == trialA ? trialB : trialA;
    }

    private static void resize(byte[] a, int aw, int ah, int nw, int nh, byte[] o) {
        for (int j = 0; j < nh; j++) for (int i = 0; i < nw; i++)
            o[j * nw + i] = a[Math.min(ah - 1, j * ah / nh) * aw + Math.min(aw - 1, i * aw / nw)];
    }

    private void search(byte[] f, int w, int h, int x0, int y0, int x1, int y1, int step) {
        int bx = x, by = y; double best = -1;
        x0 = Math.max(0, x0); y0 = Math.max(0, y0); x1 = Math.min(w - tw, x1); y1 = Math.min(h - th, y1);
        for (int yy = y0; yy <= y1; yy += step) for (int xx = x0; xx <= x1; xx += step) {
            double s = ncc(f, w, xx, yy);
            if (s > best) { best = s; bx = xx; by = yy; }
        }
        if (step > 1) {
            int cx = bx, cy = by;
            for (int yy = Math.max(0, cy - step); yy <= Math.min(h - th, cy + step); yy++)
                for (int xx = Math.max(0, cx - step); xx <= Math.min(w - tw, cx + step); xx++) {
                    double s = ncc(f, w, xx, yy);
                    if (s > best) { best = s; bx = xx; by = yy; }
                }
        }
        score = best;
        if (best >= TRACK_MIN || state == State.LOST && best >= REACQUIRE_MIN) {
            x = bx; y = by;
            if (best >= UPDATE_MIN) {
                int n = tw * th;
                if (cropBuf == null || cropBuf.length < n) cropBuf = new byte[n];
                byte[] cur = cropBuf;
                for (int j = 0; j < th; j++) System.arraycopy(f, (y + j) * w + x, cur, j * tw, tw);
                for (int i = 0; i < tpl.length; i++) tpl[i] = (byte) (((tpl[i] & 255) * 7 + (cur[i] & 255)) / 8);
            }
        }
    }

    private byte[] crop(byte[] f, int w, int px, int py) {
        byte[] o = new byte[tw * th];
        for (int j = 0; j < th; j++) System.arraycopy(f, (py + j) * w + px, o, j * tw, tw);
        return o;
    }

    private static double variance(byte[] a) {
        double m = 0, v = 0;
        for (byte b : a) m += b & 255;
        m /= a.length;
        for (byte b : a) { double d = (b & 255) - m; v += d * d; }
        return v / a.length;
    }

    private double ncc(byte[] f, int w, int px, int py) {
        double sf = 0, st = 0, sff = 0, stt = 0, sft = 0;
        int n = tw * th;
        for (int j = 0; j < th; j++) {
            int fo = (py + j) * w + px, to = j * tw;
            for (int i = 0; i < tw; i++) {
                int a = f[fo + i] & 255, b = tpl[to + i] & 255;
                sf += a; st += b; sff += a * a; stt += b * b; sft += a * b;
            }
        }
        double cov = sft - sf * st / n, vf = sff - sf * sf / n, vt = stt - st * st / n;
        if (vf / n < MIN_VARIANCE || vt / n < MIN_VARIANCE) return -1;
        return cov / Math.sqrt(vf * vt);
    }
}
