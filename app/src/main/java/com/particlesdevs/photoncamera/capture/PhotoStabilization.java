package com.particlesdevs.photoncamera.capture;

/**
 * Still-mode optical stabilization choice (STEADY chip in PHOTO and NIGHT): On, Auto (off on a
 * tripod or during continuous capture) or Off.
 */
public final class PhotoStabilization {
    // TODO(PMA110): OPPO's HAL keeps OIS on for every capture (NCSUpdate mode 1/3) and ignores both
    // LENS_OPTICAL_STABILIZATION_MODE and com.oplus.ois.control.mode (not a request key). OIS is
    // configured through the com.oplus.sois.custom.info byte blob; Auto/Off need that before they work.
    public static final String ON = "on";
    public static final String AUTO = "auto";
    public static final String OFF = "off";
    public static final String[] CHOICES = {ON, AUTO, OFF};

    /**
     * OPPO/OnePlus vendor request key (int32, vendor tag 0x811900fc). PMA110 advertises
     * LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION=[0], so the standard key alone may be ignored.
     * TODO(PMA110): verify the vendor value semantics on device; assumed 1 = OIS on, 0 = OIS off.
     */
    public static final String OPLUS_OIS_CONTROL_MODE = "com.oplus.ois.control.mode";
    public static final int OPLUS_OIS_CONTROL_MODE_TAG = 0x811900fc;

    private PhotoStabilization() {
    }

    public static String normalize(String value) {
        if (AUTO.equals(value) || OFF.equals(value)) return value;
        return ON;
    }

    /** Whether OIS should run for the choice under the current conditions. */
    public static boolean opticalOn(String choice, boolean tripod, boolean continuousCapture) {
        switch (normalize(choice)) {
            case OFF: return false;
            case AUTO: return !(tripod || continuousCapture);
            default: return true;
        }
    }

    /** Legacy SensorConfig numbering used by exposure heuristics: 0 on, 1 auto, 2 off. */
    public static int legacyCode(String choice) {
        switch (normalize(choice)) {
            case AUTO: return 1;
            case OFF: return 2;
            default: return 0;
        }
    }

    public static int oplusValue(boolean on) {
        return on ? 1 : 0;
    }
}
