package com.particlesdevs.photoncamera.capture;

import android.os.Build;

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

    static final String CPH2841_BUILD_ID = "BP2A.250605.015";
    static final String CPH2841_INCREMENTAL = "B.R4T2.29f5fc9-54e8c2-574b37";

    /**
     * The self-built LineageOS image spoofs the stock CPH2841 fingerprint but has a
     * working camera provider. Its real Build.ID / incremental differ from the
     * fingerprint segments (apps cannot read ro.lineage.* under SELinux), so only a
     * runtime whose own build identity matches the stock fingerprint is guarded.
     */
    static boolean isLineageRuntime() {
        String id = Build.ID;
        String incremental = Build.VERSION.INCREMENTAL;
        return id != null && incremental != null
                && (!CPH2841_BUILD_ID.equals(id)
                || !CPH2841_INCREMENTAL.equals(incremental));
    }

    public static boolean hasKnownProviderFailure(
            @Nullable String fingerprint, @Nullable String cameraId) {
        return hasKnownProviderFailure(fingerprint, cameraId, isLineageRuntime());
    }

    static boolean hasKnownProviderFailure(
            @Nullable String fingerprint, @Nullable String cameraId, boolean lineage) {
        return !lineage && CPH2841_FINGERPRINT.equals(fingerprint)
                && ("0".equals(cameraId)
                || "2".equals(physicalCameraId(cameraId))
                || "4".equals(physicalCameraId(cameraId)));
    }

    /** Main-camera maximum-resolution failures reproduced on the Lighthouse PMA110. */
    public static boolean hasKnownMaximumStillFailure(String cameraId, String resolution) {
        return (isLighthouseMain(cameraId)
                && knownMaximumStillFailure(resolution, hasFullResolutionRawPath()))
                || (isLighthouse(cameraId, "4") && MAX_RAW_TELE_3X.equals(resolution));
    }

    /**
     * The PMA110 3x flicker-detection stage reads freed memory and kills the camera provider when a
     * session with this output opens on a provider that already ran one. 50 MP is unaffected.
     */
    public static String withoutProviderCrash(String cameraId, String resolution) {
        return isLighthouse(cameraId, "4") && MAX_RAW_TELE_3X.equals(resolution) ? TELE_50MP : resolution;
    }

    /**
     * With the full-resolution RAW path, 200 MP DNG works and 50 MP is binned from it; the native
     * 8160x6128 YUV/JPEG route still crashes CamX (libcamxtintlessalgo), so it is never requested.
     */
    static boolean knownMaximumStillFailure(String resolution, boolean fullResolutionRaw) {
        return !fullResolutionRaw && (MAX_RAW_200MP.equals(resolution) || BINNED_50MP.equals(resolution));
    }

    /** 50 MP stills captured as one 200 MP RAW frame and 2x2 same-colour binned in the app. */
    public static boolean binsMaximumStillFromFullRaw(String cameraId, String resolution) {
        return isLighthouseMain(cameraId) && hasFullResolutionRawPath() && BINNED_50MP.equals(resolution);
    }

    /** Colour cell size of the full-resolution RAW (4 = 16-cell CFA, needs remosaic), 1 for Bayer. */
    public static int fullResolutionRawCell(String cameraId) {
        return isLighthouseMain(cameraId) && hasFullResolutionRawPath() ? 4 : 1;
    }

    static final String MAX_RAW_200MP = "maxraw:16320x12256";
    static final String BINNED_50MP = "max:8160x6128";
    static final String MAX_RAW_TELE_3X = "maxraw:16384x12288";
    static final String TELE_50MP = "max:8160x6128";

    private static boolean isLighthouseMain(String cameraId) {
        return isLighthouse(cameraId, "2");
    }

    private static boolean isLighthouse(String cameraId, String physicalId) {
        return isLineageRuntime() && CPH2841_FINGERPRINT.equals(Build.FINGERPRINT)
                && "PMA110".equals(Build.MODEL) && physicalId.equals(physicalCameraId(cameraId));
    }

    /** Lighthouse images whose CamX lets 16320-wide QCFA frames through the snapshot pipeline. */
    static boolean hasFullResolutionRawPath() {
        return "1".equals(systemProperty("vendor.camera.lighthouse.fullres_raw"));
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
