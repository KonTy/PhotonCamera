package com.particlesdevs.photoncamera.capture;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Photo resolution entries. Each entry carries its own aspect ratio:
 * "native"/"WxH" are 4:3 binned modes, "…@16:9" are centre crops of a binned
 * mode and "max:WxH" is a maximum-resolution (non-binned) mode.
 */
public final class PhotoResolutionOptions {
    public static final String NATIVE = "native";
    public static final String WIDE_SUFFIX = "@16:9";
    public static final String MAX_PREFIX = "max:";
    public static final String MAX_RAW_PREFIX = "maxraw:";

    private PhotoResolutionOptions() {
    }

    public static final class Option {
        public final String id;
        public final String label;
        public final int width;
        public final int height;
        public final boolean wide169;
        public final boolean maxRes;

        Option(String id, String label, int width, int height, boolean wide169, boolean maxRes) {
            this.id = id;
            this.label = label;
            this.width = width;
            this.height = height;
            this.wide169 = wide169;
            this.maxRes = maxRes;
        }
    }

    public static final class Parsed {
        /** "native" or "WxH" with no suffix or prefix. */
        public final String sizeId;
        public final boolean wide169;
        public final boolean maxRes;
        /** Requested size, or 0 for "native". */
        public final int width;
        public final int height;

        Parsed(String sizeId, boolean wide169, boolean maxRes, int width, int height) {
            this.sizeId = sizeId;
            this.wide169 = wide169;
            this.maxRes = maxRes;
            this.width = width;
            this.height = height;
        }
    }

    public static Parsed parse(String id) {
        String s = id == null || id.isEmpty() ? NATIVE : id;
        boolean wide = s.endsWith(WIDE_SUFFIX);
        if (wide) s = s.substring(0, s.length() - WIDE_SUFFIX.length());
        boolean raw = requiresDng(s);
        boolean max = raw || s.startsWith(MAX_PREFIX);
        if (max) s = s.substring(raw ? MAX_RAW_PREFIX.length() : MAX_PREFIX.length());
        if (NATIVE.equals(s)) return new Parsed(NATIVE, wide, max, 0, 0);
        int x = s.indexOf('x');
        try {
            int w = Integer.parseInt(s.substring(0, x));
            int h = Integer.parseInt(s.substring(x + 1));
            if (w > 0 && h > 0) return new Parsed(s, wide, max, w, h);
        } catch (RuntimeException ignored) {
        }
        return new Parsed(NATIVE, wide, false, 0, 0);
    }

    public static boolean requiresDng(String id) {
        return id != null && id.startsWith(MAX_RAW_PREFIX);
    }

    /** Folds the legacy separate 16:9 flag into a saved resolution value. */
    public static String combine(String savedResolution, boolean legacyWide169) {
        String base = savedResolution == null || savedResolution.isEmpty() ? NATIVE : savedResolution;
        if (legacyWide169 && !base.endsWith(WIDE_SUFFIX) && !parse(base).maxRes) {
            return base + WIDE_SUFFIX;
        }
        return base;
    }

    /** Resolution value to store in the size preference. Crops keep the suffix. */
    public static String storedResolution(String optionId) {
        return optionId == null || optionId.isEmpty() ? NATIVE : optionId;
    }

    /** Whether the option implies the 16:9 centre-crop pipeline (legacy flag). */
    public static boolean impliesWide169(String optionId) {
        return parse(optionId).wide169;
    }

    /** Match the existing sensor readout, or the largest offered crop for a max-only still. */
    public static Option forAspect(List<Option> options, String current, boolean wide) {
        Parsed source = parse(current);
        Option largest = null;
        for (Option option : options) {
            if (option.wide169 != wide || option.maxRes) continue;
            if (!source.maxRes && source.sizeId.equals(parse(option.id).sizeId)) return option;
            if (largest == null || (long) option.width * option.height > (long) largest.width * largest.height)
                largest = option;
        }
        return largest;
    }

    /** Height of a centre 16:9 crop of a frame of the given width, kept even. */
    public static int wideHeight(int width) {
        return (width * 9 / 16) & ~1;
    }

    static boolean isFourThree(int w, int h) {
        return h > 0 && Math.abs((double) w / h - 4.0 / 3.0) < 0.01;
    }

    public static String megapixelsLabel(long pixels) {
        return megapixels(pixels);
    }

    static String megapixels(long pixels) {
        double mp = pixels / 1_000_000.0;
        return mp >= 20 ? String.format(Locale.US, "%.0f MP", mp) : String.format(Locale.US, "%.1f MP", mp);
    }

    private static String label(long w, long h, String ratio, boolean isDefault) {
        return megapixels(w * h) + " · " + ratio + " (" + w + "×" + h + (isDefault ? ", default" : "") + ")";
    }

    /**
     * @param binned    output sizes of the normal (binned) stream map
     * @param maxRes    output sizes of the maximum-resolution stream map, or null
     * @param defaultW  size "native" resolves to (0 if unknown)
     * @param defaultH  size "native" resolves to (0 if unknown)
     */
    public static List<Option> build(int[][] binned, int[][] maxRes, int defaultW, int defaultH) {
        return build(binned, maxRes, null, defaultW, defaultH);
    }

    public static List<Option> build(int[][] binned, int[][] maxRes, int[][] maxRaw,
                                     int defaultW, int defaultH) {
        List<int[]> normal = sortedUnique(binned, false);
        List<int[]> big = sortedUnique(maxRes, true);
        List<Option> out = new ArrayList<>();
        // A maximum mode a few pixels wider than a normal one is the same picture, not a choice.
        long sameAsNormal = normal.isEmpty() ? 0 : (long) normal.get(0)[0] * normal.get(0)[1] * 21 / 20;
        for (int[] s : sortedUnique(maxRaw, true)) {
            if (isFourThree(s[0], s[1]) && (long) s[0] * s[1] > sameAsNormal) {
                out.add(new Option(MAX_RAW_PREFIX + s[0] + "x" + s[1],
                        label(s[0], s[1], "4:3", false) + " · DNG",
                        s[0], s[1], false, true));
            }
        }
        for (int[] s : big) {
            if (!isFourThree(s[0], s[1])) continue;
            if ((long) s[0] * s[1] <= sameAsNormal) continue;
            out.add(new Option(MAX_PREFIX + s[0] + "x" + s[1], label(s[0], s[1], "4:3", false),
                    s[0], s[1], false, true));
        }
        boolean haveDefault = defaultW > 0 && defaultH > 0;
        out.add(new Option(NATIVE, haveDefault ? label(defaultW, defaultH, ratioName(defaultW, defaultH), true)
                : "Default · 4:3", defaultW, defaultH, false, false));
        for (int[] s : normal) {
            if (haveDefault && s[0] == defaultW && s[1] == defaultH) continue;
            if (!isFourThree(s[0], s[1])) continue;
            out.add(new Option(s[0] + "x" + s[1], label(s[0], s[1], ratioName(s[0], s[1]), false),
                    s[0], s[1], false, false));
        }
        int[] wideBase = haveDefault && isFourThree(defaultW, defaultH) ? new int[]{defaultW, defaultH} : null;
        if (wideBase != null) {
            out.add(wideOption(NATIVE + WIDE_SUFFIX, wideBase, true));
        } else if (!haveDefault) {
            out.add(new Option(NATIVE + WIDE_SUFFIX, "Default · 16:9", 0, 0, true, false));
        }
        for (int[] s : normal) {
            if (!isFourThree(s[0], s[1])) continue;
            if (wideBase != null && s[0] == wideBase[0] && s[1] == wideBase[1]) continue;
            out.add(wideOption(s[0] + "x" + s[1] + WIDE_SUFFIX, s, false));
        }
        return out;
    }

    private static Option wideOption(String id, int[] base, boolean isDefault) {
        int h = wideHeight(base[0]);
        return new Option(id, label(base[0], h, "16:9", isDefault), base[0], h, true, false);
    }

    private static String ratioName(int w, int h) {
        if (isFourThree(w, h)) return "4:3";
        if (h > 0 && Math.abs((double) w / h - 16.0 / 9.0) < 0.02) return "16:9";
        if (h > 0 && Math.abs((double) w / h - 1.0) < 0.01) return "1:1";
        return w + ":" + h;
    }

    private static boolean contains(List<int[]> list, int[] s) {
        for (int[] e : list) if (e[0] == s[0] && e[1] == s[1]) return true;
        return false;
    }

    private static List<int[]> sortedUnique(int[][] sizes, boolean ignored) {
        List<int[]> list = new ArrayList<>();
        if (sizes == null) return list;
        for (int[] s : sizes) {
            if (s == null || s.length < 2 || s[0] <= 0 || s[1] <= 0 || contains(list, s)) continue;
            list.add(new int[]{s[0], s[1]});
        }
        Collections.sort(list, (a, b) -> Long.compare((long) b[0] * b[1], (long) a[0] * a[1]));
        return list;
    }

    /**
     * Picks the option matching a saved value, falling back to "native" when the
     * saved size is not offered (for example after switching lens).
     */
    public static Option select(List<Option> options, String id) {
        for (Option o : options) if (o.id.equals(id)) return o;
        Parsed p = parse(id);
        String fallback = p.wide169 ? NATIVE + WIDE_SUFFIX : NATIVE;
        for (Option o : options) if (o.id.equals(fallback)) return o;
        for (Option o : options) if (o.id.equals(NATIVE)) return o;
        return null;
    }
}
