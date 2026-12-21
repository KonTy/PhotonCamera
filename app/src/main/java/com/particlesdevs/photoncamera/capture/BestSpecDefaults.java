package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Best-spec defaults for Photo and Video: the highest resolution (and for video the highest frame
 * rate) a lens supports, applied once per mode and lens until the user chooses something else.
 * After that the stored per-mode setting is simply left alone.
 */
public final class BestSpecDefaults {
    /** Regular video defaults stop at 60 fps; higher rates are slow-motion territory. */
    public static final int MAX_DEFAULT_FPS = com.particlesdevs.photoncamera.processing.encoder.VideoProfile.current().regularMax();
    public static final String ANY_LENS = "*";

    private BestSpecDefaults() {}

    /** Highest-resolution 4:3 option; the 16:9 crops are never the default. */
    public static String bestPhoto(List<PhotoResolutionOptions.Option> options) {
        PhotoResolutionOptions.Option best = null;
        for (PhotoResolutionOptions.Option option : options) {
            if (option.wide169 || PhotoResolutionOptions.requiresDng(option.id)) continue;
            long pixels = (long) option.width * option.height;
            if (pixels <= 0) continue;
            if (best == null || pixels > (long) best.width * best.height) best = option;
        }
        return best == null ? PhotoResolutionOptions.NATIVE : best.id;
    }

    /**
     * First supported combination going from the largest resolution down and, within one
     * resolution, from the highest frame rate down. Color, codec and bitrate stay as they are.
     * @param resolutionsLargestFirst "WxH" values, @param fps all candidate rates in any order.
     */
    public static Combo bestVideo(List<String> resolutionsLargestFirst, List<Integer> fps, Combo current,
                                  Predicate<Combo> supported) {
        List<Integer> rates = new ArrayList<>();
        for (int rate : fps) if (rate > 0 && rate <= MAX_DEFAULT_FPS) rates.add(rate);
        rates.sort((a, b) -> b - a);
        for (String resolution : resolutionsLargestFirst) {
            for (int rate : rates) {
                Combo candidate = new Combo(resolution, rate, current.color, current.codec, current.mbps);
                if (supported.test(candidate)) return candidate;
            }
        }
        return null;
    }

    public static String key(String mode, String lens) {
        return mode + "|" + lens;
    }

    public static boolean settled(Set<String> ledger, String mode, String lens) {
        return ledger.contains(key(mode, lens)) || ledger.contains(key(mode, ANY_LENS));
    }

    /** Settings stored before this feature existed count as the user's own choice. */
    public static boolean storedByUser(String stored, String factoryDefault) {
        return stored != null && !stored.isEmpty() && !stored.equals(factoryDefault);
    }
}
