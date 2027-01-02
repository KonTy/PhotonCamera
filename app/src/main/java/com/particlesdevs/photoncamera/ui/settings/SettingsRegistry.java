package com.particlesdevs.photoncamera.ui.settings;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single source of truth for where each setting lives in the settings UI.
 *
 * <p>The widget itself (title, summary, entries) is still declared in
 * {@code res/xml/preferences.xml}; this registry decides placement and
 * visibility only. Moving a setting means changing its {@code group} id (and,
 * for a different tab, pointing the group at another {@link Tab}); no pipeline
 * code reads these descriptors. Preference keys and defaults are never changed
 * here: {@code SettingsRegistryTest} checks them against the XML.
 */
public final class SettingsRegistry {
    private SettingsRegistry() {}

    /** Top-level tabs, modelled on the Sony Alpha menu. */
    public enum Tab {
        SHOOTING("pref_tab_shooting", "Shooting", 10),
        EXPOSURE("pref_tab_exposure", "Exposure / Color", 20),
        FOCUS("pref_tab_focus", "Focus", 30),
        PLAYBACK("pref_tab_playback", "Playback", 40),
        NETWORK("pref_tab_network", "Network", 50),
        SETUP("pref_tab_setup", "Setup", 60);

        public final String key;
        public final String title;
        public final int order;

        Tab(String key, String title, int order) {
            this.key = key;
            this.title = title;
            this.order = order;
        }
    }

    /** Which capture family an entry or group applies to. */
    public enum Mode { STILL, MOVIE, BOTH }

    /** Which still processing path an entry applies to. */
    public enum Proc { ANY, HDRX, JPEG }

    public enum Type { SWITCH, LIST, SEEKBAR, TEXT, SCREEN, ACTION }

    public static final String MY_MENU_KEY = "pref_tab_mymenu";
    public static final String MY_MENU_TITLE = "My Menu";
    public static final String ADVANCED_KEY = "pref_show_advanced_settings";

    /** Pinned favourites, in display order. Pure data: edit freely. */
    public static final List<String> MY_MENU = Collections.unmodifiableList(Arrays.asList(
            "pref_camera_ready_mode",
            "pref_save_heic_key",
            "pref_heic_bit_depth",
            "pref_night_tuning"));

    public static final class Group {
        public final String id;
        public final Tab tab;
        public final String title;
        public final int order;
        public final Mode mode;
        public final boolean advanced;

        Group(String id, Tab tab, String title, int order, Mode mode, boolean advanced) {
            this.id = id;
            this.tab = tab;
            this.title = title;
            this.order = order;
            this.mode = mode;
            this.advanced = advanced;
        }

        public String preferenceKey() {
            return "pref_group_" + id;
        }
    }

    public static final class Setting {
        public final String key;
        public final Type type;
        /** Default exactly as declared in preferences.xml (resolved), or null if none. */
        public final String defaultValue;
        public final String group;
        public final Mode mode;
        public final Proc proc;
        public final boolean advanced;
        public final int order;

        Setting(String key, Type type, String defaultValue, String group, Mode mode, Proc proc,
                boolean advanced, int order) {
            this.key = key;
            this.type = type;
            this.defaultValue = defaultValue;
            this.group = group;
            this.mode = mode;
            this.proc = proc;
            this.advanced = advanced;
            this.order = order;
        }
    }

    /** Header text for a group; the per-lens suffix is appended to the registry title, never replaces it. */
    public static String groupTitle(String id, boolean perLens, String cameraId) {
        String t = group(id).title;
        return perLens ? t + "\t(Lens: " + cameraId + ')' : t;
    }

    private static Group group(String id, Tab tab, String title, int order, Mode mode, boolean advanced) {
        return new Group(id, tab, title, order, mode, advanced);
    }

    private static Setting s(String key, Type type, String def, String group, Mode mode, Proc proc,
                             boolean advanced, int order) {
        return new Setting(key, type, def, group, mode, proc, advanced, order);
    }

    public static final List<Group> GROUPS = Collections.unmodifiableList(Arrays.asList(
        group("settings_general", Tab.SETUP, "Settings", 5, Mode.BOTH, false),
        group("image_quality", Tab.SHOOTING, "Image Quality", 10, Mode.STILL, false),
        group("shooting_mode", Tab.SHOOTING, "Shooting Mode", 20, Mode.STILL, false),
        group("shutter_silent", Tab.SHOOTING, "Shutter / Silent", 30, Mode.BOTH, false),
        group("zoom", Tab.SHOOTING, "Zoom", 40, Mode.BOTH, false),
        group("stabilization", Tab.SHOOTING, "Image Stabilization", 45, Mode.MOVIE, false),
        group("lapse", Tab.SHOOTING, "Timelapse / Hyperlapse", 47, Mode.BOTH, false),
        group("shooting_display", Tab.SHOOTING, "Shooting Display", 50, Mode.BOTH, false),
        group("movie_format", Tab.SHOOTING, "Movie Format", 60, Mode.MOVIE, false),
        group("movie_lab", Tab.SHOOTING, "Movie Lab", 65, Mode.MOVIE, false),
        group("movie_audio", Tab.SHOOTING, "Audio Recording", 70, Mode.MOVIE, false),
        group("movie_raw", Tab.SHOOTING, "RAW Video", 80, Mode.MOVIE, false),
        group("exposure", Tab.EXPOSURE, "Exposure", 10, Mode.STILL, false),
        group("white_balance", Tab.EXPOSURE, "White Balance", 15, Mode.STILL, false),
        group("color_tone", Tab.EXPOSURE, "Color / Tone", 20, Mode.STILL, false),
        group("night_tuning", Tab.EXPOSURE, "Night Tuning", 30, Mode.STILL, false),
        group("af_mf", Tab.FOCUS, "AF / MF", 10, Mode.BOTH, false),
        group("focus_assist", Tab.FOCUS, "Focus Assist", 20, Mode.BOTH, false),
        group("playback_options", Tab.PLAYBACK, "Gallery", 10, Mode.BOTH, false),
        group("finder_monitor", Tab.SETUP, "Finder / Monitor", 20, Mode.BOTH, false),
        group("power", Tab.SETUP, "Power", 30, Mode.BOTH, false),
        group("reset", Tab.SETUP, "Backup / Reset", 40, Mode.BOTH, false),
        group("about", Tab.SETUP, "About", 50, Mode.BOTH, false),
        group("device", Tab.SETUP, "Device", 55, Mode.BOTH, false),
        group("debug", Tab.SETUP, "Debug / Developer", 60, Mode.BOTH, true)
    ));

    public static final List<Setting> SETTINGS = Collections.unmodifiableList(Arrays.asList(
        s("pref_camera_ready_mode", Type.SWITCH, "false", "shooting_mode", Mode.STILL, Proc.ANY, false, 10),
        s("pref_night_retained_area", Type.SEEKBAR, "75", "night_tuning", Mode.STILL, Proc.ANY, false, 10),
        s("pref_astrophotography", Type.SWITCH, "false", "shooting_mode", Mode.STILL, Proc.ANY, false, 20),
        s("pref_binning_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.ANY, false, 10),
        s("pref_energy_safe_key", Type.SWITCH, "false", "power", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_camera_sounds_key", Type.SWITCH, "false", "shutter_silent", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_hide_gallery_icon_key", Type.SWITCH, "false", "playback_options", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_lens_bar_position_key", Type.LIST, "right", "zoom", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_viewfinder_brightness_key", Type.LIST, "keep", "finder_monitor", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_show_grid_key", Type.LIST, "0", "shooting_display", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_show_roundedge_key", Type.SWITCH, "true", "shooting_display", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_horizon", Type.SWITCH, "false", "shooting_display", Mode.BOTH, Proc.ANY, false, 30),
        s("pref_video_resolution_key", Type.LIST, "1920x1080", "movie_format", Mode.MOVIE, Proc.ANY, false, 10),
        s("pref_video_bitrate_key", Type.SEEKBAR, "0", "movie_format", Mode.MOVIE, Proc.ANY, false, 20),
        s("pref_hide_8k_preview_warning", Type.SWITCH, "false", "movie_format", Mode.MOVIE, Proc.ANY, false, 30),
        s("pref_video_lab", Type.SWITCH, "false", "movie_lab", Mode.MOVIE, Proc.ANY, false, 10),
        s("pref_video_lab_preset", Type.LIST, "custom", "movie_lab", Mode.MOVIE, Proc.ANY, false, 20),
        s("pref_video_lab_bitrate_common", Type.LIST, "custom", "movie_lab", Mode.MOVIE, Proc.ANY, false, 30),
        s("pref_video_lab_bitrate", Type.TEXT, "50", "movie_lab", Mode.MOVIE, Proc.ANY, false, 40),
        s("pref_video_lab_fps", Type.TEXT, "30", "movie_lab", Mode.MOVIE, Proc.ANY, false, 50),
        s("pref_video_lab_fps_common", Type.LIST, "custom", "movie_lab", Mode.MOVIE, Proc.ANY, false, 60),
        s("pref_video_lab_color", Type.LIST, "sdr8", "movie_lab", Mode.MOVIE, Proc.ANY, false, 70),
        s("pref_video_lab_record_only_hdr", Type.SWITCH, "false", "movie_lab", Mode.MOVIE, Proc.ANY, false, 80),
        s("pref_video_hevc_key", Type.SWITCH, "false", "movie_format", Mode.MOVIE, Proc.ANY, false, 40),
        s("pref_video_hdr_key", Type.SWITCH, "false", "movie_format", Mode.MOVIE, Proc.ANY, false, 50),
        s("pref_video_hdr_transfer_key", Type.LIST, "hlg", "movie_format", Mode.MOVIE, Proc.ANY, false, 60),
        s("pref_video_color_range_key", Type.LIST, "limited", "movie_format", Mode.MOVIE, Proc.ANY, false, 70),
        s("pref_video_ois_key", Type.SWITCH, "true", "stabilization", Mode.MOVIE, Proc.ANY, false, 10),
        s("pref_video_screen_off_indicator_key", Type.SWITCH, "true", "stabilization", Mode.MOVIE, Proc.ANY, false, 11),
        s("pref_video_stop_black_key", Type.SWITCH, "false", "stabilization", Mode.MOVIE, Proc.ANY, false, 12),
        s("pref_lapse_close_device", Type.SWITCH, "false", "lapse", Mode.BOTH, Proc.ANY, false, 15),
        s("pref_lapse_finish_later", Type.SWITCH, "false", "lapse", Mode.BOTH, Proc.ANY, false, 12),
        s("pref_lapse_process_while_recording", Type.SWITCH, "false", "lapse", Mode.BOTH, Proc.ANY, false, 12),
        s("pref_lapse_resolution", Type.LIST, "1920x1080", "lapse", Mode.BOTH, Proc.ANY, false, 11),
        s("pref_lapse_list", Type.ACTION, null, "lapse", Mode.BOTH, Proc.ANY, false, 14),
        s("pref_lapse_process_now", Type.ACTION, null, "lapse", Mode.BOTH, Proc.ANY, false, 13),
        s("pref_video_seamless_lenses_key", Type.SWITCH, "true", "debug", Mode.MOVIE, Proc.ANY, true, 10),
        s("pref_video_logical_id_key", Type.TEXT, "0", "debug", Mode.MOVIE, Proc.ANY, true, 20),
        s("pref_video_logical_lenses_key", Type.TEXT, "", "debug", Mode.MOVIE, Proc.ANY, true, 30),
        s("pref_video_hdr_session_type_key", Type.TEXT, "", "debug", Mode.MOVIE, Proc.ANY, true, 40),
        s("pref_video_sdr_session_type_key", Type.TEXT, "", "debug", Mode.MOVIE, Proc.ANY, true, 50),
        s("pref_video_tunable_submenu", Type.SCREEN, null, "debug", Mode.MOVIE, Proc.ANY, true, 60),
        s("pref_video_hdr_tunable_submenu", Type.SCREEN, null, "debug", Mode.MOVIE, Proc.ANY, true, 70),
        s("pref_audio_bitrate_key", Type.SEEKBAR, "128", "movie_audio", Mode.MOVIE, Proc.ANY, false, 10),
        s("pref_audio_stereo_key", Type.SWITCH, "true", "movie_audio", Mode.MOVIE, Proc.ANY, false, 20),
        s("pref_audio_source_key", Type.LIST, "camcorder", "movie_audio", Mode.MOVIE, Proc.ANY, false, 30),
        s("pref_rawvideo_downscale_4x_key", Type.SWITCH, "false", "movie_raw", Mode.MOVIE, Proc.ANY, false, 10),
        s("pref_rawvideo_container_key", Type.LIST, "mcraw", "movie_raw", Mode.MOVIE, Proc.ANY, false, 20),
        s("pref_rawvideo_crop_169_key", Type.SWITCH, "true", "movie_raw", Mode.MOVIE, Proc.ANY, false, 30),
        s("pref_frame_count_key", Type.SEEKBAR, "15", "image_quality", Mode.STILL, Proc.ANY, true, 20),
        s("pref_night_preset_key", Type.LIST, "HANDHELD", "night_tuning", Mode.STILL, Proc.ANY, false, 20),
        s("pref_night_linear_denoise", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 30),
        s("pref_night_long_stack", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 40),
        s("pref_night_3mp", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 50),
        s("pref_night_sigma_clip", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 60),
        s("pref_night_amaze_pedestal", Type.SWITCH, "true", "debug", Mode.STILL, Proc.ANY, true, 80),
        s("pref_night_ai_reinject", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 70),
        s("pref_night_debug_dump", Type.SWITCH, "false", "debug", Mode.STILL, Proc.ANY, true, 90),
        s("pref_native_cfa_dng", Type.SWITCH, "false", "debug", Mode.STILL, Proc.ANY, true, 95),
        s("pref_bracket_frame_dngs", Type.SWITCH, "false", "debug", Mode.STILL, Proc.ANY, true, 96),
        s("pref_hdr_ghost_reject", Type.SWITCH, "false", "debug", Mode.STILL, Proc.ANY, true, 97),
        s("pref_night_tuning", Type.LIST, "experimental", "night_tuning", Mode.STILL, Proc.ANY, false, 80),
        s("pref_night_still_stab_off", Type.SWITCH, "true", "debug", Mode.STILL, Proc.ANY, true, 100),
        s("pref_night_use_dark", Type.SWITCH, "false", "night_tuning", Mode.STILL, Proc.ANY, false, 90),
        s("pref_night_calibrate_dark", Type.SWITCH, "false", "night_tuning", Mode.STILL, Proc.ANY, false, 100),
        s("night_ai_denoise", Type.SWITCH, "true", "night_tuning", Mode.STILL, Proc.ANY, false, 110),
        s("night_ai_denoise_strength", Type.SEEKBAR, "100", "night_tuning", Mode.STILL, Proc.ANY, false, 120),
        s("night_ai_denoise_passes", Type.LIST, "1", "night_tuning", Mode.STILL, Proc.ANY, false, 130),
        s("pref_enable_system_nr_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.JPEG, false, 30),
        s("pref_disable_aligning_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.JPEG, true, 40),
        s("pref_chroma_nr_seekbar_key", Type.SEEKBAR, "12", "image_quality", Mode.STILL, Proc.JPEG, false, 50),
        s("pref_luma_nr_seekbar_key", Type.SEEKBAR, "12", "image_quality", Mode.STILL, Proc.JPEG, false, 60),
        s("pref_enhanced_processing_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.JPEG, false, 70),
        s("pref_save_raw_key", Type.LIST, "1", "image_quality", Mode.STILL, Proc.HDRX, false, 80),
        s("pref_hdrx_nr_key", Type.SWITCH, "true", "image_quality", Mode.STILL, Proc.HDRX, false, 90),
        s("pref_sharpness_seekbar_key", Type.SEEKBAR, "0.20", "image_quality", Mode.STILL, Proc.HDRX, false, 100),
        s("pref_saturation_seekbar_key", Type.SEEKBAR, "1.0", "color_tone", Mode.STILL, Proc.HDRX, false, 10),
        s("pref_contrast_seekbar_key", Type.SEEKBAR, "0.0", "color_tone", Mode.STILL, Proc.HDRX, false, 20),
        s("pref_expocompensation_seekbar_key", Type.SEEKBAR, "0.0", "exposure", Mode.STILL, Proc.HDRX, false, 10),
        s("pref_noise_seekbar_key", Type.SEEKBAR, "0.0", "image_quality", Mode.STILL, Proc.HDRX, false, 110),
        s("pref_merge_seekbar_key", Type.SEEKBAR, "0.0", "image_quality", Mode.STILL, Proc.HDRX, true, 120),
        s("pref_shadows_seekbar_key", Type.SEEKBAR, "0.0", "color_tone", Mode.STILL, Proc.HDRX, false, 30),
        s("pref_compressor_seekbar_key", Type.SEEKBAR, "0.0", "color_tone", Mode.STILL, Proc.HDRX, false, 40),
        s("pref_preview_format_key", Type.LIST, "0", "debug", Mode.STILL, Proc.HDRX, true, 110),
        s("pref_theme_key", Type.LIST, "-1", "finder_monitor", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_theme_accent_key", Type.LIST, "default", "finder_monitor", Mode.BOTH, Proc.ANY, false, 30),
        s("pref_viewfinder_background_key", Type.LIST, "blur", "finder_monitor", Mode.BOTH, Proc.ANY, false, 40),
        s("pref_bar_background_key", Type.LIST, "blur", "finder_monitor", Mode.BOTH, Proc.ANY, false, 45),
        s("pref_tapped_subject_focus", Type.SWITCH, "false", "af_mf", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_af_mode_key", Type.LIST, "4", "af_mf", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_peak_method_key", Type.LIST, "2", "focus_assist", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_show_afdata_key", Type.LIST, "0", "debug", Mode.BOTH, Proc.ANY, true, 120),
        s("pref_save_per_lens_settings", Type.SWITCH, null, "shooting_mode", Mode.STILL, Proc.ANY, false, 30),
        s("pref_preserve_manual_wb_key", Type.SWITCH, "false", "white_balance", Mode.STILL, Proc.ANY, false, 10),
        s("pref_auto_lens_switch_key", Type.SWITCH, "true", "zoom", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_dial_haptics", Type.SWITCH, "true", "finder_monitor", Mode.BOTH, Proc.ANY, false, 50),
        s("pref_save_heic_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.ANY, false, 130),
        s("pref_heic_bit_depth", Type.LIST, "10", "image_quality", Mode.STILL, Proc.ANY, false, 140),
        s("pref_ultrahdr_key", Type.SWITCH, "false", "image_quality", Mode.STILL, Proc.ANY, false, 150),
        s("pref_force_ui_orientation", Type.LIST, "auto", "debug", Mode.BOTH, Proc.ANY, true, 130),
        s("pref_cfa_key", Type.LIST, "-1", "image_quality", Mode.STILL, Proc.ANY, true, 160),
        s("pref_align_method_key", Type.LIST, "1", "image_quality", Mode.STILL, Proc.ANY, true, 170),
        s("pref_color_method_key", Type.LIST, "1", "image_quality", Mode.STILL, Proc.ANY, true, 180),
        s("pref_tunable_submenu", Type.SCREEN, null, "debug", Mode.STILL, Proc.ANY, true, 130),
        s("pref_sensor_config_submenu", Type.SCREEN, null, "debug", Mode.BOTH, Proc.ANY, true, 140),
        s("pref_fetch_configurations_key", Type.ACTION, null, "device", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_capability_probe", Type.ACTION, null, "device", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_backup_preferences_key", Type.ACTION, null, "reset", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_restore_preferences_key", Type.ACTION, null, "reset", Mode.BOTH, Proc.ANY, false, 20),
        s("pref_reset_preferences_key", Type.ACTION, null, "reset", Mode.BOTH, Proc.ANY, false, 30),
        s("pref_about_key", Type.SCREEN, null, "about", Mode.BOTH, Proc.ANY, false, 10),
        s("pref_show_advanced_settings", Type.SWITCH, "false", "settings_general", Mode.BOTH, Proc.ANY, false, 10)
    ));

    private static final Map<String, Group> GROUP_BY_ID = new HashMap<>();

    static {
        for (Group g : GROUPS) GROUP_BY_ID.put(g.id, g);
    }

    public static Group group(String id) {
        return GROUP_BY_ID.get(id);
    }

    /** What the user is looking at when settings open. Advanced mode shows every mode's entries. */
    public static final class Context {
        public final boolean movie;
        public final boolean modeKnown;
        public final boolean hdrx;
        public final boolean showAdvanced;

        public Context(boolean modeKnown, boolean movie, boolean hdrx, boolean showAdvanced) {
            this.modeKnown = modeKnown;
            this.movie = movie;
            this.hdrx = hdrx;
            this.showAdvanced = showAdvanced;
        }
    }

    public static final class GroupPlan {
        public final Group group;
        public final List<String> keys = new ArrayList<>();

        GroupPlan(Group group) {
            this.group = group;
        }
    }

    public static final class TabPlan {
        public final Tab tab;
        public final List<GroupPlan> groups = new ArrayList<>();

        TabPlan(Tab tab) {
            this.tab = tab;
        }
    }

    private static boolean modeVisible(Mode m, Context c) {
        if (!c.modeKnown || c.showAdvanced || m == Mode.BOTH) return true;
        return m == Mode.MOVIE ? c.movie : !c.movie;
    }

    public static boolean isRegistered(String key) {
        for (Setting st : SETTINGS) if (st.key.equals(key)) return true;
        return false;
    }

    public static List<TabPlan> plan(Context c) {
        return plan(c, null);
    }

    /**
     * Tabs and groups to show for a context; empty groups and tabs are dropped. A moved setting
     * keeps its own mode and advanced rules and ignores those of its new group.
     */
    public static List<TabPlan> plan(Context c, SettingsOverrides overrides) {
        Map<String, GroupPlan> byGroup = new HashMap<>();
        Map<String, Integer> order = new HashMap<>();
        Map<String, Group> groupOf = new HashMap<>();
        List<Setting> sorted = new ArrayList<>();
        for (Setting st : SETTINGS) {
            SettingsOverrides.Placement moved = overrides == null ? null : overrides.get(st.key);
            Group g = moved == null ? GROUP_BY_ID.get(st.group) : GROUP_BY_ID.get(moved.group);
            if (g == null) continue;
            groupOf.put(st.key, g);
            order.put(st.key, moved == null ? st.order : moved.order);
            sorted.add(st);
        }
        Collections.sort(sorted, Comparator.comparingInt(x -> order.get(x.key)));
        for (Setting st : sorted) {
            Group g = groupOf.get(st.key);
            boolean moved = !g.id.equals(st.group);
            if (!c.showAdvanced && (st.advanced || (!moved && g.advanced))) continue;
            if (!modeVisible(st.mode, c) || (!moved && !modeVisible(g.mode, c))) continue;
            if (st.proc == Proc.HDRX && !c.hdrx) continue;
            if (st.proc == Proc.JPEG && c.hdrx) continue;
            GroupPlan gp = byGroup.get(g.id);
            if (gp == null) {
                gp = new GroupPlan(g);
                byGroup.put(g.id, gp);
            }
            gp.keys.add(st.key);
        }
        List<GroupPlan> groups = new ArrayList<>(byGroup.values());
        Collections.sort(groups, Comparator.comparingInt(x -> x.group.order));
        List<TabPlan> tabs = new ArrayList<>();
        for (Tab t : Tab.values()) {
            TabPlan tp = new TabPlan(t);
            for (GroupPlan gp : groups) if (gp.group.tab == t) tp.groups.add(gp);
            if (!tp.groups.isEmpty()) tabs.add(tp);
        }
        return tabs;
    }

    /** My Menu keys that exist as registered settings, in pinned order. */
    public static List<String> myMenuKeys() {
        Set<String> known = new LinkedHashSet<>();
        for (Setting st : SETTINGS) known.add(st.key);
        List<String> out = new ArrayList<>();
        for (String k : MY_MENU) if (known.contains(k)) out.add(k);
        return out;
    }
}
