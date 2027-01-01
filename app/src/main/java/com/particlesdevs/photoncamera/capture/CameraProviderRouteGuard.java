package com.particlesdevs.photoncamera.capture;

import android.os.Build;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;

/** Camera routes the device profile marks as unsafe or as needing another capture path. */
public final class CameraProviderRouteGuard {
    private CameraProviderRouteGuard() {}

    /**
     * True unless this is the stock build the profile was measured on. A self-built image may carry
     * the stock fingerprint, but its own Build.ID or incremental differs from the fingerprint's
     * segments (apps cannot read ro.lineage.* under SELinux) and its camera provider works.
     */
    static boolean isLineageRuntime(@Nullable String fingerprint) {
        String id = Build.ID;
        String incremental = Build.VERSION.INCREMENTAL;
        if (fingerprint == null || id == null || incremental == null) return false;
        String[] parts = fingerprint.split("/");
        return parts.length != 6 || !parts[3].equals(id)
                || !parts[4].startsWith(incremental + ":");
    }

    public static boolean hasKnownProviderFailure(
            @Nullable String fingerprint, @Nullable String cameraId) {
        return hasKnownProviderFailure(fingerprint, cameraId, isLineageRuntime(fingerprint));
    }

    static boolean hasKnownProviderFailure(
            @Nullable String fingerprint, @Nullable String cameraId, boolean lineage) {
        VideoProfile profile = lineage ? null : VideoProfile.forFirmware(fingerprint);
        return profile != null && cameraId != null && (profile.stockCrashCameras().contains(cameraId)
                || profile.stockCrashCameras().contains(physicalCameraId(cameraId)));
    }

    /** Maximum-resolution stills the profile blocks because requesting them crashes the camera. */
    public static boolean hasKnownMaximumStillFailure(String cameraId, String resolution) {
        return stillRule(cameraId, resolution, true) != null;
    }

    /** The output to use instead of one that kills the camera provider; the same value when it is safe. */
    public static String withoutProviderCrash(String cameraId, String resolution) {
        VideoProfile.StillRule rule = stillRule(cameraId, resolution, true);
        return rule == null || rule.replacement() == null ? resolution : rule.replacement();
    }

    /** Stills captured as one full-resolution RAW frame and 2x2 same-colour binned in the app. */
    public static boolean binsMaximumStillFromFullRaw(String cameraId, String resolution) {
        return stillRule(cameraId, resolution, false) != null;
    }

    /** Colour cell size of the full-resolution RAW (4 = 16-cell CFA, needs remosaic), 1 for Bayer. */
    public static int fullResolutionRawCell(String cameraId) {
        VideoProfile.StillRule rule = stillRule(cameraId, null, false);
        return rule == null ? 1 : rule.cell();
    }

    private static VideoProfile.StillRule stillRule(String cameraId, @Nullable String resolution, boolean blocked) {
        VideoProfile profile = VideoProfile.forFirmware(Build.FINGERPRINT);
        if (profile == null || !isLineageRuntime(Build.FINGERPRINT)) return null;
        return stillRule(profile, cameraId, resolution, blocked,
                property -> "1".equals(systemProperty(property)));
    }

    static VideoProfile.StillRule stillRule(VideoProfile profile, String cameraId, @Nullable String resolution,
                                            boolean blocked, java.util.function.Predicate<String> propertySet) {
        String lens = physicalCameraId(cameraId);
        for (VideoProfile.StillRule rule : profile.stills())
            if (rule.blocked() == blocked && rule.cameras().contains(lens)
                    && (resolution == null || rule.sizes().contains(resolution))
                    && (rule.property() == null || propertySet.test(rule.property()) == rule.whenSet())) return rule;
        return null;
    }

    private static String systemProperty(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            return (String) sp.getMethod("get", String.class, String.class).invoke(null, key, "");
        } catch (ReflectiveOperationException e) {
            return "";
        }
    }

    @Nullable
    public static String safeColdOpenFallback(
            @Nullable String fingerprint, @Nullable String cameraId) {
        return hasKnownProviderFailure(fingerprint, cameraId)
                ? VideoProfile.forFirmware(fingerprint).stockCrashFallback() : null;
    }

    @Nullable
    static String physicalCameraId(@Nullable String cameraId) {
        if (cameraId == null || cameraId.isEmpty()) return null;
        int member = cameraId.indexOf('#');
        if (member > 0) return cameraId.substring(member + 1);
        String[] routed = cameraId.split("-");
        return routed.length > 1 ? routed[1] : cameraId;
    }
}
