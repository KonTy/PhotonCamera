package com.particlesdevs.photoncamera.settings;

/**
 * Focus area and focus subject are separate preferences. Older builds stored "person" in the
 * area preference, so reads derive the split without rewriting stored data.
 */
public final class FocusSettings {
    public static final String SUBJECT_OFF = "off";
    public static final String SUBJECT_PERSON = "person";
    public static final String AREA_DEFAULT = "legacy";
    private static final String LEGACY_PERSON_AREA = "auto";

    private FocusSettings() { }

    public static String area(String storedArea) {
        if (storedArea == null || storedArea.isEmpty()) return AREA_DEFAULT;
        if ("small".equals(storedArea) || "spot_m".equals(storedArea) || "spot_l".equals(storedArea)) return "spot";
        if ("regions".equals(storedArea)) return "zone";
        return SUBJECT_PERSON.equals(storedArea) ? LEGACY_PERSON_AREA : storedArea;
    }

    /** Same normalized geometry for the viewfinder and Camera2's visible sensor crop. */
    public static int divisor(String policy) {
        if (policy == null) return 0;
        return switch (policy) {
            case "wide" -> 2;
            case "zone" -> 3;
            case "center" -> 5;
            case "spot", "small" -> 10;
            default -> 0;
        };
    }

    public static float heightFraction(String area) {
        int d = divisor(area);
        return d == 0 ? 0 : ("wide".equals(area) ? .75f : 1f) / d;
    }

    public static float zoneCenter(float v) {
        return Math.max(1f/6, Math.min(5f/6, v));
    }

    public static String subject(String storedSubject, String storedArea) {
        if (storedSubject != null && !storedSubject.isEmpty()) return storedSubject;
        return SUBJECT_PERSON.equals(storedArea) ? SUBJECT_PERSON : SUBJECT_OFF;
    }

    /** The single value the AF area menu shows: the subject when one is active, else the area. */
    public static String menuValue(String area, String subject) {
        return SUBJECT_PERSON.equals(subject) ? SUBJECT_PERSON : area;
    }

    /** Result of one menu pick; tracking and touch settings are never part of it. */
    public static final class Update {
        public final String area;
        public final String subject;
        Update(String area, String subject) { this.area = area; this.subject = subject; }
    }

    public static Update pick(String currentArea, String choice) {
        if (SUBJECT_PERSON.equals(choice)) return new Update(currentArea, SUBJECT_PERSON);
        return new Update(choice, SUBJECT_OFF);
    }
}
