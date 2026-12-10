package com.particlesdevs.photoncamera.ui.camera;

import java.io.File;
import java.util.Locale;

/** Debug broadcast that runs exactly one capability probe; pure Java so the gating is host-testable. */
final class DebugProbeCommand {
    static final String ACTION = "com.particlesdevs.photoncamera.DEBUG_PROBE";
    /** Same override file that opens the debug lapse receiver. */
    static final String GATE_FILE = DebugLapseCommand.GATE_FILE;

    static boolean gateOpen(File filesDir) {
        return filesDir != null && new File(filesDir, GATE_FILE).isFile();
    }

    /** Maps the mode extra (photo|video) to a built-in capture mode id, or throws. */
    static String modeId(String extra) {
        if (extra == null) throw new IllegalArgumentException("mode extra required");
        switch (extra.trim().toLowerCase(Locale.ROOT)) {
            case "photo": return com.particlesdevs.photoncamera.api.CaptureModeIds.PHOTO;
            case "video": return com.particlesdevs.photoncamera.api.CaptureModeIds.VIDEO;
            default: throw new IllegalArgumentException("unknown mode: " + extra);
        }
    }

    /** Maps lens1, lens6, hfr120, hfr240, raw, 4k60, ... to the probe id, or throws. */
    static String probeId(String extra) {
        if (extra == null) throw new IllegalArgumentException("probe extra required");
        String p = extra.trim().toLowerCase(Locale.ROOT);
        if (p.matches("lens-?\\d{1,2}")) return "lens-" + p.replaceAll("\\D", "");
        switch (p) {
            case "hfr120": case "hfr-120": return "hfr-120";
            case "hfr240": case "hfr-240": return "hfr-240";
            case "raw": return "raw";
            case "4k60": case "video-4k60": return "video-4k60";
            case "8k30": case "video-8k30": return "video-8k30";
            case "8k60": case "video-8k60": return "video-8k60";
            case "apv4k30": case "apv-4k30": return "apv-4k30";
            case "apv8k30": case "apv-8k30": return "apv-8k30";
            case "hdr": case "hdr-hlg": return "hdr-hlg";
            default: throw new IllegalArgumentException("unknown probe: " + extra);
        }
    }
}
