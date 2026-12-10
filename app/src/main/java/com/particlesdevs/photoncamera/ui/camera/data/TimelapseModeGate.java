package com.particlesdevs.photoncamera.ui.camera.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Settings Timelapse needs; a conflicting current state is confirmed with the user, never blocked. */
public final class TimelapseModeGate {
    private TimelapseModeGate() {
    }

    /** What must change for Timelapse; {@code lensId} is null when the lens already fits. */
    public static final class Plan {
        public final String lensId;
        public final boolean switchFormat;

        Plan(String lensId, boolean switchFormat) {
            this.lensId = lensId;
            this.switchFormat = switchFormat;
        }

        public boolean isEmpty() {
            return lensId == null && !switchFormat;
        }

        public String message() {
            List<String> lines = new ArrayList<>();
            if (lensId != null) lines.add("Camera: main back camera (1x)");
            if (switchFormat) lines.add("Format: RAW + JPEG");
            StringBuilder sb = new StringBuilder("Timelapse is only supported with other settings:");
            for (String line : lines) sb.append("\n- ").append(line);
            return sb.append("\nSwitch them and enter Timelapse?").toString();
        }
    }

    public static Plan plan(Map<String, CameraLensData> lenses, String currentLens, boolean rawOnly) {
        String main = NightMainLens.forNight(lenses, currentLens);
        String lens = main != null && !main.equals(currentLens) ? main : null;
        return new Plan(lens, rawOnly);
    }
}
