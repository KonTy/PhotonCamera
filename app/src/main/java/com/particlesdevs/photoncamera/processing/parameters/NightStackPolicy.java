package com.particlesdevs.photoncamera.processing.parameters;

public record NightStackPolicy(boolean enabled, boolean wide, double minimumPercent) {
    public NightStackPolicy {
        CommonRawCrop.parsePercent(Double.toString(minimumPercent));
    }

    public static NightStackPolicy snapshot(boolean eligible, boolean wide, String storedPercent) {
        return new NightStackPolicy(eligible, wide, eligible
                ? CommonRawCrop.parsePercent(storedPercent) : CommonRawCrop.DEFAULT_PERCENT);
    }
}
