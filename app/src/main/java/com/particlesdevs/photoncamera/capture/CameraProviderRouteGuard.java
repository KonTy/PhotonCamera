package com.particlesdevs.photoncamera.capture;

import androidx.annotation.Nullable;

/**
 * Process-independent route exceptions proven unsafe by real provider crashes.
 */
public final class CameraProviderRouteGuard {
    static final String CPH2841_FINGERPRINT =
            "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
                    + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys";
    static final String CPH2841_SAFE_WIDE_FALLBACK = "3";

    private CameraProviderRouteGuard() {}

    public static boolean hasKnownProviderFailure(
            @Nullable String fingerprint, @Nullable String cameraId) {
        return CPH2841_FINGERPRINT.equals(fingerprint)
                && ("0".equals(cameraId)
                || "2".equals(physicalCameraId(cameraId))
                || "4".equals(physicalCameraId(cameraId)));
    }

    @Nullable
    public static String safeColdOpenFallback(
            @Nullable String fingerprint, @Nullable String cameraId) {
        return hasKnownProviderFailure(fingerprint, cameraId)
                ? CPH2841_SAFE_WIDE_FALLBACK : null;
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
