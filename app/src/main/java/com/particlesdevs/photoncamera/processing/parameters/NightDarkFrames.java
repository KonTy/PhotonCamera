package com.particlesdevs.photoncamera.processing.parameters;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.List;

/**
 * Master dark frames: the per-pixel fixed pattern (hot pixels, column/row offsets) of a covered lens,
 * kept per ISO/exposure bucket in app-private storage and subtracted from plain 16-bit RAW frames before the merge.
 * Only the deviation from each CFA position's mean is stored, so the black level is untouched.
 */
public final class NightDarkFrames {
    public static final String PREF_USE = "pref_night_use_dark";
    public static final String PREF_CALIBRATE = "pref_night_calibrate_dark";
    static final int MAX_DEV = 4000;
    static final float MAX_ISO_RATIO = 1.25f, MAX_EXPO_RATIO = 2f;

    public static final class Master {
        public final int width, height, iso;
        public final long exposureNs;
        public final short[] pattern;

        Master(int w, int h, int iso, long exposureNs, short[] pattern) {
            this.width = w; this.height = h; this.iso = iso; this.exposureNs = exposureNs; this.pattern = pattern;
        }
    }

    private NightDarkFrames() {}

    static final int MIN_DEV = 3, MAX_CAL_FRAMES = 12;

    private static RawHotPixelScrub.Px px(ByteBuffer b, int bits) {
        return bits > 0 ? RawHotPixelScrub.packed(b, bits) : RawHotPixelScrub.plain(b);
    }

    /** Plain 16-bit little-endian frames. */
    public static short[] buildPattern(List<ByteBuffer> frames, int w, int h) {
        return buildPattern(frames, 0, w, h);
    }

    /**
     * Averages up to MAX_CAL_FRAMES frames (plain when bits is 0, else tightly packed at that bit depth) and returns the
     * per-pixel deviation from the CFA-position mean; deviations under MIN_DEV are dropped as noise.
     */
    public static short[] buildPattern(List<ByteBuffer> frames, int bits, int w, int h) {
        int n = Math.min(frames.size(), MAX_CAL_FRAMES), count = w * h;
        if (n == 0) throw new IllegalArgumentException("no dark frames");
        RawHotPixelScrub.Px[] sb = new RawHotPixelScrub.Px[n];
        for (int i = 0; i < n; i++) sb[i] = px(frames.get(i), bits);
        float[] mean = new float[count];
        double[] posSum = new double[4];
        long[] posCnt = new long[4];
        for (int i = 0; i < count; i++) {
            long s = 0;
            for (int f = 0; f < n; f++) s += sb[f].get(i);
            float m = (float) s / n;
            mean[i] = m;
            int pos = ((i / w) & 1) * 2 + ((i % w) & 1);
            posSum[pos] += m;
            posCnt[pos]++;
        }
        short[] out = new short[count];
        for (int i = 0; i < count; i++) {
            int pos = ((i / w) & 1) * 2 + ((i % w) & 1);
            float d = mean[i] - (float) (posSum[pos] / posCnt[pos]);
            int r = Math.max(-MAX_DEV, Math.min(MAX_DEV, Math.round(d)));
            out[i] = (short) (Math.abs(r) < MIN_DEV ? 0 : r);
        }
        return out;
    }

    public static int apply(ByteBuffer frame, short[] pattern, int w, int h) {
        return apply(frame, 0, pattern, w, h);
    }

    /** Subtracts the pattern in place (clamped to the sample range); returns how many samples changed. */
    public static int apply(ByteBuffer frame, int bits, short[] pattern, int w, int h) {
        RawHotPixelScrub.Px s = px(frame, bits);
        int max = bits > 0 ? (1 << bits) - 1 : 0xFFFF;
        int changed = 0, count = w * h;
        for (int i = 0; i < count; i++) {
            int p = pattern[i];
            if (p == 0) continue;
            s.put(i, Math.max(0, Math.min(max, s.get(i) - p)));
            changed++;
        }
        return changed;
    }

    /** Picks the closest stored master within the ISO and exposure tolerance, or null. */
    public static Master pick(List<Master> all, int w, int h, int iso, long exposureNs) {
        Master best = null;
        double bestScore = Double.MAX_VALUE;
        for (Master m : all) {
            if (m.width != w || m.height != h || m.iso <= 0 || m.exposureNs <= 0) continue;
            double ir = Math.max(iso, m.iso) / (double) Math.min(iso, m.iso);
            double er = Math.max(exposureNs, m.exposureNs) / (double) Math.min(exposureNs, m.exposureNs);
            if (ir > MAX_ISO_RATIO || er > MAX_EXPO_RATIO) continue;
            double score = Math.log(ir) + Math.log(er);
            if (score < bestScore) { bestScore = score; best = m; }
        }
        return best;
    }

    private static File dir(android.content.Context c) {
        File d = new File(c.getFilesDir(), "nightdark");
        d.mkdirs();
        return d;
    }

    public static void save(android.content.Context c, int w, int h, int iso, long exposureNs, short[] pattern) throws IOException {
        File f = new File(dir(c), "dark_" + w + "x" + h + "_iso" + iso + "_" + (exposureNs / 1000000L) + "ms.bin");
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            o.writeInt(w); o.writeInt(h); o.writeInt(iso); o.writeLong(exposureNs);
            for (short v : pattern) o.writeShort(v);
        }
    }

    public static java.util.ArrayList<Master> loadAll(android.content.Context c) {
        java.util.ArrayList<Master> list = new java.util.ArrayList<>();
        File[] files = dir(c).listFiles();
        if (files == null) return list;
        for (File f : files) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
                int w = in.readInt(), h = in.readInt(), iso = in.readInt();
                long e = in.readLong();
                if (w <= 0 || h <= 0 || (long) w * h > 64_000_000L) continue;
                short[] p = new short[w * h];
                for (int i = 0; i < p.length; i++) p[i] = in.readShort();
                list.add(new Master(w, h, iso, e, p));
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return list;
    }

    private static android.content.SharedPreferences prefs(android.content.Context c) {
        return androidx.preference.PreferenceManager.getDefaultSharedPreferences(c);
    }

    public static boolean useEnabled(android.content.Context c) {
        return prefs(c).getBoolean(PREF_USE, false);
    }

    /** Reads and clears the one-shot calibration request. */
    public static boolean consumeCalibrate(android.content.Context c) {
        boolean on = prefs(c).getBoolean(PREF_CALIBRATE, false);
        if (on) prefs(c).edit().putBoolean(PREF_CALIBRATE, false).apply();
        return on;
    }
}
