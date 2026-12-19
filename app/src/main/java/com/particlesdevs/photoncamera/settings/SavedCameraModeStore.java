package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class SavedCameraModeStore {
    private static final String KEY = "saved_camera_modes_v1";
    private static final String LAST = "last_capture_v1:";

    /** Working copies are separate from the user's named presets and pin ordering. */
    public void remember(String identity, SavedCameraMode snapshot) {
        if (identity.startsWith("saved:")) return;
        preferences.edit().putString(LAST + identity + ":" + snapshot.cameraId(),
                encode(snapshot).toString()).putString(LAST + identity, snapshot.cameraId()).apply();
    }

    public SavedCameraMode remembered(String identity, String lens) {
        String raw = preferences.getString(LAST + identity + ":" + lens, null);
        if (raw == null) {
            String previous = preferences.getString(LAST + identity, null);
            if (previous == null) return null;
            raw = preferences.getString(LAST + identity + ":" + previous, null);
        }
        return raw == null ? null : decode(com.google.gson.JsonParser.parseString(raw).getAsJsonObject());
    }

    public void selectedPreset(String id) {
        preferences.edit().putString("selected_preset_v1", id).apply();
    }

    public String selectedPreset() { return preferences.getString("selected_preset_v1", null); }
    private static final int MAX_MODES = 32;
    private static final Object WRITE_LOCK = new Object();
    private final SharedPreferences preferences;

    public SavedCameraModeStore(SharedPreferences preferences) {
        this.preferences = java.util.Objects.requireNonNull(preferences);
    }

    public List<SavedCameraMode> list() {
        String encoded = preferences.getString(KEY, null);
        if (encoded == null) return Collections.emptyList();
        if (encoded.length() > 262_144)
            throw new IllegalArgumentException("Saved mode collection is too large");
        try {
            JsonObject root = JsonParser.parseString(encoded).getAsJsonObject();
            exactFields(root, fields("version", "modes"));
            if (!"1".equals(root.get("version").toString()))
                throw new IllegalArgumentException("Unsupported saved mode version");
            JsonArray entries = root.getAsJsonArray("modes");
            if (entries.size() > MAX_MODES)
                throw new IllegalArgumentException("Too many saved modes");
            List<SavedCameraMode> result = new ArrayList<>();
            Set<String> identities = new java.util.HashSet<>();
            for (JsonElement entry : entries) {
                SavedCameraMode mode = decode(entry.getAsJsonObject());
                if (!identities.add(mode.id()))
                    throw new IllegalArgumentException("Duplicate saved mode identity");
                result.add(mode);
            }
            return Collections.unmodifiableList(result);
        } catch (JsonParseException | IllegalStateException | UnsupportedOperationException
                 | ClassCastException error) {
            throw new IllegalArgumentException("Unreadable saved camera modes", error);
        }
    }

    public SavedCameraMode save(String name, CameraMode baseMode, String cameraId,
                                double zoom, SavedCameraMode.Manual manual,
                                Map<SavedCameraMode.Setting, String> settings) {
        SavedCameraMode mode = new SavedCameraMode(UUID.randomUUID().toString(), name,
                baseMode, cameraId, zoom, manual, settings, false);
        save(mode);
        return mode;
    }

    public void save(SavedCameraMode mode) {
        java.util.Objects.requireNonNull(mode);
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            if (modes.size() >= MAX_MODES)
                throw new IllegalStateException("At most 32 camera modes can be saved");
            for (SavedCameraMode existing : modes)
                if (existing.id().equals(mode.id()))
                    throw new IllegalArgumentException("Saved mode identity already exists");
            modes.add(mode);
            write(modes);
        }
    }

    public void remove(String id) {
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            if (!modes.removeIf(mode -> mode.id().equals(id)))
                throw new IllegalArgumentException("Saved mode no longer exists");
            write(modes);
        }
    }

    public SavedCameraMode find(String id) {
        return list().stream().filter(mode -> mode.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Saved mode no longer exists"));
    }

    public SavedCameraMode rename(String id, String name) {
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            for (int index = 0; index < modes.size(); index++) {
                SavedCameraMode mode = modes.get(index);
                if (!mode.id().equals(id)) continue;
                SavedCameraMode renamed = new SavedCameraMode(
                        mode.id(), name, mode.baseMode(), mode.cameraId(), mode.zoom(),
                        mode.manual(), mode.settings(), mode.pinned());
                modes.set(index, renamed);
                write(modes);
                return renamed;
            }
            throw new IllegalArgumentException("Saved mode no longer exists");
        }
    }

    public void move(String id, int direction) {
        if (Math.abs(direction) != 1)
            throw new IllegalArgumentException("Saved mode move must be one position");
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            int from = indexOf(modes, id);
            boolean pinned = modes.get(from).pinned();
            int to = from + direction;
            while (to >= 0 && to < modes.size() && modes.get(to).pinned() != pinned)
                to += direction;
            if (to < 0 || to >= modes.size())
                throw new IllegalArgumentException("Saved mode cannot move farther in that direction");
            Collections.swap(modes, from, to);
            write(modes);
        }
    }

    public void reorder(List<String> orderedIds) {
        java.util.Objects.requireNonNull(orderedIds, "orderedIds");
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            if (orderedIds.size() != modes.size()
                    || new java.util.HashSet<>(orderedIds).size() != orderedIds.size()) {
                throw new IllegalArgumentException("Saved mode order must contain every identity once");
            }
            Map<String, SavedCameraMode> byId = new java.util.LinkedHashMap<>();
            modes.forEach(mode -> byId.put(mode.id(), mode));
            List<SavedCameraMode> reordered = new ArrayList<>(modes.size());
            for (String id : orderedIds) {
                SavedCameraMode mode = byId.get(id);
                if (mode == null)
                    throw new IllegalArgumentException("Saved mode no longer exists");
                reordered.add(mode);
            }
            write(reordered);
        }
    }

    public void pin(String id, boolean pinned) {
        synchronized (WRITE_LOCK) {
            List<SavedCameraMode> modes = new ArrayList<>(list());
            for (int index = 0; index < modes.size(); index++) {
                SavedCameraMode mode = modes.get(index);
                if (!mode.id().equals(id)) continue;
                modes.set(index, new SavedCameraMode(mode.id(), mode.name(), mode.baseMode(),
                        mode.cameraId(), mode.zoom(), mode.manual(), mode.settings(), pinned));
                write(modes);
                return;
            }
            throw new IllegalArgumentException("Saved mode no longer exists");
        }
    }

    private void write(List<SavedCameraMode> modes) {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray entries = new JsonArray();
        for (SavedCameraMode mode : modes) entries.add(encode(mode));
        root.add("modes", entries);
        if (!preferences.edit().putString(KEY, root.toString()).commit())
            throw new IllegalStateException("Unable to persist saved camera modes");
    }

    private static JsonObject encode(SavedCameraMode mode) {
        JsonObject entry = new JsonObject();
        entry.addProperty("id", mode.id());
        entry.addProperty("name", mode.name());
        entry.addProperty("mode", mode.baseMode().name());
        entry.addProperty("camera", mode.cameraId());
        entry.addProperty("zoom", mode.zoom());
        entry.addProperty("pinned", mode.pinned());
        JsonObject manual = new JsonObject();
        manual.addProperty("iso", mode.manual().iso());
        manual.addProperty("exposureNs", mode.manual().exposureNs());
        manual.addProperty("ev", mode.manual().ev());
        manual.addProperty("focus", mode.manual().focusDiopters());
        manual.addProperty("wb", mode.manual().whiteBalanceKelvin());
        entry.add("manual", manual);
        JsonObject settings = new JsonObject();
        mode.settings().forEach((key, value) -> settings.addProperty(key.name(), value));
        entry.add("settings", settings);
        return entry;
    }

    private static SavedCameraMode decode(JsonObject entry) {
        exactFields(entry, fields("id", "name", "mode", "camera", "zoom", "manual", "settings", "pinned"));
        JsonObject manual = entry.getAsJsonObject("manual");
        exactFields(manual, fields("iso", "exposureNs", "ev", "focus", "wb"));
        Map<SavedCameraMode.Setting, String> settings = new EnumMap<>(SavedCameraMode.Setting.class);
        entry.getAsJsonObject("settings").entrySet().forEach(setting ->
                settings.put(SavedCameraMode.Setting.valueOf(setting.getKey()), string(setting.getValue())));
        return new SavedCameraMode(string(entry.get("id")), string(entry.get("name")),
                CameraMode.valueOf(string(entry.get("mode"))), string(entry.get("camera")),
                number(entry.get("zoom")), new SavedCameraMode.Manual(number(manual.get("iso")),
                number(manual.get("exposureNs")), number(manual.get("ev")),
                number(manual.get("focus")), number(manual.get("wb"))), settings,
                bool(entry.get("pinned")));
    }

    private static String string(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("Saved mode requires a string");
        return value.getAsString();
    }

    private static double number(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Saved mode requires a number");
        return value.getAsDouble();
    }

    private static boolean bool(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException("Saved mode requires a boolean pin state");
        return value.getAsBoolean();
    }

    private static void exactFields(JsonObject value, Set<String> fields) {
        if (value == null || !value.keySet().equals(fields))
            throw new IllegalArgumentException("Incomplete or unknown saved mode fields");
    }

    private static Set<String> fields(String... names) {
        return new java.util.HashSet<>(Arrays.asList(names));
    }

    private static int indexOf(List<SavedCameraMode> modes, String id) {
        for (int index = 0; index < modes.size(); index++)
            if (modes.get(index).id().equals(id)) return index;
        throw new IllegalArgumentException("Saved mode no longer exists");
    }
}
