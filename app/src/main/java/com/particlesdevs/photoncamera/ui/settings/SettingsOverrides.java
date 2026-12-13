package com.particlesdevs.photoncamera.ui.settings;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The user's own placement of settings, layered over {@link SettingsRegistry} defaults.
 * Stored as {@code key=group:order;...}; preference keys and values are never touched.
 */
public final class SettingsOverrides {
    public static final String PREF_KEY = "pref_settings_layout_overrides";

    public static final class Placement {
        public final String group;
        public final int order;

        Placement(String group, int order) {
            this.group = group;
            this.order = order;
        }
    }

    private final Map<String, Placement> placements = new LinkedHashMap<>();

    public static SettingsOverrides parse(String text) {
        SettingsOverrides out = new SettingsOverrides();
        if (text == null) return out;
        for (String entry : text.split(";")) {
            int eq = entry.indexOf('=');
            int colon = entry.lastIndexOf(':');
            if (eq <= 0 || colon <= eq) continue;
            String key = entry.substring(0, eq);
            String group = entry.substring(eq + 1, colon);
            if (!SettingsRegistry.isRegistered(key) || SettingsRegistry.group(group) == null) continue;
            try {
                out.placements.put(key, new Placement(group, Integer.parseInt(entry.substring(colon + 1))));
            } catch (NumberFormatException ignored) {
                // A damaged entry falls back to the registry default.
            }
        }
        return out;
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Placement> e : placements.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append('=').append(e.getValue().group).append(':')
                    .append(e.getValue().order);
        }
        return sb.toString();
    }

    public Placement get(String key) {
        return placements.get(key);
    }

    public boolean isEmpty() {
        return placements.isEmpty();
    }

    /** Moves a setting to the end of another group. */
    public void moveToGroup(String key, String groupId, List<String> targetKeysNow) {
        if (!SettingsRegistry.isRegistered(key) || SettingsRegistry.group(groupId) == null) return;
        List<String> keys = new ArrayList<>(targetKeysNow);
        keys.remove(key);
        keys.add(key);
        pin(groupId, keys);
    }

    /** Shifts a setting one place within the group's current visible order. */
    public void shift(String key, String groupId, List<String> keysNow, int delta) {
        List<String> keys = new ArrayList<>(keysNow);
        int i = keys.indexOf(key);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= keys.size()) return;
        Collections.swap(keys, i, j);
        pin(groupId, keys);
    }

    public void reset() {
        placements.clear();
    }

    private void pin(String groupId, List<String> keys) {
        for (int i = 0; i < keys.size(); i++) {
            placements.put(keys.get(i), new Placement(groupId, (i + 1) * 10));
        }
    }
}
