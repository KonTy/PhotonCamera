package com.particlesdevs.photoncamera.processing.encoder;

/** Measured output/rate exceptions, not changes to the HAL's advertised capabilities. */
public final class VerifiedVideoModes {
    private static final String FIRMWARE =
            "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys";
    private VerifiedVideoModes() {}

    public static boolean hasKnownDeliveryFailure(String fingerprint, String cameraId,
                                                  String resolution, int fps, String color,
                                                  boolean hevc, boolean recordOnlyHdr,
                                                  int bitrate) {
        if (!FIRMWARE.equals(fingerprint) || !hevc
                || !"7680x4320".equals(resolution)) return false;
        if ("4".equals(cameraId) && !recordOnlyHdr
                && ((fps == 60 && bitrate == 50_000_000
                && ("sdr8".equals(color) || "sdr10".equals(color)))
                || ((fps == 30 || fps == 60) && bitrate == 200_000_000
                && "sdr10".equals(color)))) return true;
        if (fps == 30 && bitrate == 200_000_000 && recordOnlyHdr
                && (("4".equals(cameraId) && ("hlg10".equals(color) || "hdr10".equals(color)))
                || ("3".equals(cameraId) && "hdr10".equals(color)))) return true;
        if ("4".equals(cameraId) && fps == 30 && bitrate == 15_000_000
                && recordOnlyHdr && "hdr10".equals(color)) return true;
        if (bitrate != 50_000_000) return false;
        if (fps == 50 && ("sdr8".equals(color) || "sdr10".equals(color)) && !recordOnlyHdr
                && ("2".equals(cameraId) || "4".equals(cameraId))) return true;
        // Sustained 3x HLG50 lost 10 owned buffers; PQ50 exceeds the timing budget.
        if ("4".equals(cameraId) && fps == 50 && recordOnlyHdr
                && ("hlg10".equals(color) || "hdr10".equals(color))) return true;
        // All retained HDR60 clips exceed the timing budget; main HDR50 fails rate.
        return recordOnlyHdr && (("2".equals(cameraId) && fps == 50)
                || (fps == 60 && ("2".equals(cameraId) || "3".equals(cameraId)
                || "4".equals(cameraId) || "5".equals(cameraId))))
                && ("hlg10".equals(color) || "hdr10".equals(color));
    }

    public static boolean supports(String fingerprint, String cameraId, String resolution,
                                   int fps, String color, boolean hevc, boolean recordOnlyHdr,
                                   int bitrate) {
        if (!FIRMWARE.equals(fingerprint) || !hevc) return false;
        boolean rear = "2".equals(cameraId) || "3".equals(cameraId)
                || "4".equals(cameraId) || "5".equals(cameraId);
        if (recordOnlyHdr) return rear && "7680x4320".equals(resolution)
                && (fps == 30 || (fps == 50 && bitrate == 50_000_000
                && ("3".equals(cameraId) || "5".equals(cameraId))))
                && ("hlg10".equals(color) || "hdr10".equals(color));
        boolean testedColor = "sdr8".equals(color) || "sdr10".equals(color)
                || "hlg10".equals(color) || "hdr10".equals(color);
        // PMA110 main camera, measured 4K30 HEVC Main + AAC at the 130 Mbps setting.
        // Without this exception, returning from Photo rejects the working 8K -> gyro preset.
        if ("2".equals(cameraId) && "3840x2160".equals(resolution) && fps == 30
                && "sdr8".equals(color) && bitrate == 130_000_000) return true;
        if (rear && ("1280x720".equals(resolution) || "1920x1080".equals(resolution)
                || "3840x2160".equals(resolution)) && testedColor
                && (fps == 25 || fps == 50)) return true;
        if (rear && "3840x2160".equals(resolution) && fps == 60 && testedColor) return true;
        if (rear && "7680x4320".equals(resolution) && "sdr10".equals(color)
                && (fps == 30 || fps == 50 || fps == 60)) return true;
        if (("2".equals(cameraId) || "3".equals(cameraId) || "5".equals(cameraId))
                && "7680x4320".equals(resolution) && "sdr8".equals(color) && fps == 60) return true;
        return rear && "7680x4320".equals(resolution) && "sdr8".equals(color)
                && (fps == 25 || fps == 30 || fps == 50);
    }
}
