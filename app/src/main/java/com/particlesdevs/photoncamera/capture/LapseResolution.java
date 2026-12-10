package com.particlesdevs.photoncamera.capture;

/** Output sizes offered for hyperlapse; the chip and the saved file always state the same value. */
public final class LapseResolution {
    public static final String HD = "1920x1080";
    public static final String UHD = "3840x2160";
    public static final String[] OPTIONS = {HD, UHD};
    public static final int OUTPUT_FPS = 30;

    private LapseResolution() {}

    public static String normalize(String value) {
        for (String option : OPTIONS) if (option.equals(value)) return option;
        return HD;
    }

    public static int width(String value) {
        return Integer.parseInt(normalize(value).split("x")[0]);
    }

    public static int height(String value) {
        return Integer.parseInt(normalize(value).split("x")[1]);
    }

    /** Chip text, e.g. "4K30" or "1080p30". */
    public static String label(String value) {
        return (height(value) >= 2160 ? "4K" : "1080p") + OUTPUT_FPS;
    }

    /** Highest option the device can encode, never below HD. */
    public static String highestSupported(java.util.function.Predicate<String> encoderOk) {
        for (int i = OPTIONS.length - 1; i > 0; i--)
            if (encoderOk.test(OPTIONS[i])) return OPTIONS[i];
        return HD;
    }
}
