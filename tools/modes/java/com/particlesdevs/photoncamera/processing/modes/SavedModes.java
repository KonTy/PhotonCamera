package com.particlesdevs.photoncamera.processing.modes;

import java.util.Map;
import java.util.TreeMap;

/**
 * Saved mode presets keyed by mode NAME (not enum ordinal). Serialised as "v1;name;k=v;k=v". Unknown keys survive a round trip,
 * unknown versions and malformed entries are rejected (null) so a bad preference can never crash the camera.
 */
public final class SavedModes {
    public final String mode; public final Map<String, String> params = new TreeMap<>();

    public SavedModes(String mode) { this.mode = mode; }

    public SavedModes put(String k, String v) {
        if (k.matches(".*[;=].*") || v.matches(".*[;].*")) throw new IllegalArgumentException("reserved char");
        params.put(k, v); return this;
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder("v1;").append(mode);
        for (Map.Entry<String, String> e : params.entrySet()) sb.append(';').append(e.getKey()).append('=').append(e.getValue());
        return sb.toString();
    }

    public static SavedModes parse(String s) {
        if (s == null) return null;
        String[] p = s.split(";");
        if (p.length < 2 || !p[0].equals("v1") || p[1].isEmpty()) return null;
        SavedModes m = new SavedModes(p[1]);
        for (int i = 2; i < p.length; i++) {
            int eq = p[i].indexOf('=');
            if (eq <= 0) return null;
            m.params.put(p[i].substring(0, eq), p[i].substring(eq + 1));
        }
        return m;
    }
}
