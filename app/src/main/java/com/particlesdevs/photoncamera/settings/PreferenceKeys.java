package com.particlesdevs.photoncamera.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.os.Build;
import com.particlesdevs.photoncamera.util.Log;

import androidx.annotation.StringRes;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec;
import com.particlesdevs.photoncamera.capture.PhotoResolutionOptions;
import com.particlesdevs.photoncamera.capture.PhotoStabilization;
import com.particlesdevs.photoncamera.capture.StillFrameOptions;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Created by Vibhor 06/09/2020
 */
public class PreferenceKeys {
    public static final String SCOPE_GLOBAL = SettingsManager.SCOPE_GLOBAL;
    private static final String TAG = "PreferenceKeys";
    private static final Set<String> COMMON_KEYS = new HashSet<>();
    private static final String PER_LENS_KEY_PREFIX = "settings_for_camera_";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static PreferenceKeys preferenceKeys;

    static {
        COMMON_KEYS.add(Key.CAMERA_ID.mValue);
        COMMON_KEYS.add(Key.KEY_SAVE_PER_LENS_SETTINGS.mValue);
        COMMON_KEYS.add(Key.KEY_PRESERVE_MANUAL_WB.mValue);
        COMMON_KEYS.add(Key.KEY_SHOW_AF_DATA.mValue);
        COMMON_KEYS.add(Key.KEY_THEME_ACCENT.mValue);
        COMMON_KEYS.add(Key.KEY_THEME.mValue);
        COMMON_KEYS.add(Key.KEY_SHOW_GRID.mValue);
        COMMON_KEYS.add(Key.KEY_LENS_BAR_POSITION.mValue);
        COMMON_KEYS.add(Key.KEY_VIEWFINDER_BRIGHTNESS.mValue);
        COMMON_KEYS.add(Key.KEY_SHOW_ROUND_EDGE.mValue);
        COMMON_KEYS.add(Key.KEY_CAMERA_SOUNDS.mValue);
        COMMON_KEYS.add(Key.KEY_NIGHT_RETAINED_AREA.mValue);
        COMMON_KEYS.add(Key.KEY_ASTROPHOTOGRAPHY.mValue);
        COMMON_KEYS.add(Key.KEY_VIEWFINDER_BACKGROUND.mValue);
        COMMON_KEYS.add(Key.KEY_BAR_BACKGROUND.mValue);
        COMMON_KEYS.add(Key.KEY_AF_MODE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_AF_MODE.mValue);
        COMMON_KEYS.add(Key.KEY_TAPPED_SUBJECT_FOCUS.mValue);
        COMMON_KEYS.add(Key.KEY_SUBJECT_FOCUS_TARGET.mValue);
        COMMON_KEYS.add(Key.KEY_SUBJECT_FOCUS_RESPONSE.mValue);
        COMMON_KEYS.add(Key.KEY_INTERVAL_CAPTURE_COUNT.mValue);
        COMMON_KEYS.add(Key.KEY_INTERVAL_CAPTURE_PERIOD.mValue);
        COMMON_KEYS.add(Key.KEY_TIMELAPSE_MOVIE.mValue);
        COMMON_KEYS.add(Key.KEY_HYPERLAPSE.mValue);
        COMMON_KEYS.add(Key.KEY_HYPERLAPSE_SPEED.mValue);
        COMMON_KEYS.add(Key.KEY_SUPER_STEADY.mValue);
        COMMON_KEYS.add(Key.KEY_SUPER_STEADY_PRESET.mValue);
        COMMON_KEYS.add(Key.KEY_FOCUS_PEAK.mValue);
        COMMON_KEYS.add(Key.KEY_AE_MODE.mValue);
        COMMON_KEYS.add(Key.CAMERA_MODE.mValue);
        COMMON_KEYS.add(Key.KEY_QUICK_MODES.mValue);
        COMMON_KEYS.add(Key.KEY_SAVE_RAW.mValue);
        COMMON_KEYS.add(Key.KEY_SAVE_HEIC.mValue);
        COMMON_KEYS.add(Key.KEY_SAVE_ULTRA_HDR.mValue);
        COMMON_KEYS.add(Key.KEY_ZOOM_LOCK.mValue);
        COMMON_KEYS.add(Key.KEY_AUTO_ZOOM_SWITCH.mValue);
        // Video settings are global: per-lens copies would resurrect another
        // lens's resolution/bitrate/codec when switching lenses.
        COMMON_KEYS.add(Key.KEY_VIDEO_RESOLUTION.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_BITRATE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_BITRATE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_FPS.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_COLOR.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_SLOW_MOTION.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION.mValue);
        COMMON_KEYS.add(Key.KEY_HIDE_8K_PREVIEW_WARNING.mValue);
        COMMON_KEYS.add(Key.KEY_R4_COLLAPSED.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_HEVC.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_APV.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_HDR.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_HDR_TRANSFER.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_COLOR_RANGE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_OIS.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_SCREEN_OFF.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_SCREEN_OFF_INDICATOR.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_STOP_BLACK.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_HDR_SESSION_TYPE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_SDR_SESSION_TYPE.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_USE_LOGICAL_ID.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_SEAMLESS_LENSES.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LOGICAL_ID.mValue);
        COMMON_KEYS.add(Key.KEY_VIDEO_LOGICAL_LENSES.mValue);
        // Audio settings are global like video.
        COMMON_KEYS.add(Key.KEY_AUDIO_BITRATE.mValue);
        COMMON_KEYS.add(Key.KEY_AUDIO_STEREO.mValue);
        COMMON_KEYS.add(Key.KEY_AUDIO_SOURCE.mValue);
    }

    private final SettingsManager settingsManager;
    private final StillResolutionMemory stillResolutions;
    /** STEADY per still mode ("ois:MODE") and FRAMES per still mode and lens ("frames:MODE:lens"). */
    private final SharedPreferences stillCapture;

    private PreferenceKeys(SettingsManager settingsManager) {
        stillResolutions = new StillResolutionMemory(settingsManager.getContext()
                .getSharedPreferences("still_resolution_by_mode_and_lens", Context.MODE_PRIVATE));
        stillCapture = settingsManager.getContext()
                .getSharedPreferences("still_capture_by_mode_and_lens", Context.MODE_PRIVATE);
        this.settingsManager = settingsManager;
    }

    public static void initialise(SettingsManager settingsManager) {
        preferenceKeys = new PreferenceKeys(settingsManager);
    }
    public static void setDefaults(Context context) {
        SettingsManager settingsManager = preferenceKeys.settingsManager;
        Resources resources = context.getResources();
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_TAPPED_SUBJECT_FOCUS, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_ASTROPHOTOGRAPHY, false);

        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_HDRX, resources.getBoolean(R.bool.pref_hdrx_mode_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_NIGHT_RETAINED_AREA,
                resources.getString(R.string.pref_night_retained_area_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_SAVE_HEIC, resources.getBoolean(R.bool.pref_save_heic_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_SAVE_ULTRA_HDR, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_EIS_PHOTO, resources.getBoolean(R.bool.pref_eis_photo_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_ZOOM_LOCK, resources.getBoolean(R.bool.pref_zoom_lock_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AUTO_ZOOM_SWITCH, resources.getBoolean(R.bool.pref_auto_zoom_switch_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_QUAD_BAYER, resources.getBoolean(R.bool.pref_quad_bayer_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_REMOSAIC, resources.getBoolean(R.bool.pref_remosaic_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_ULTRAHDR, resources.getBoolean(R.bool.pref_ultrahdr_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_FPS_PREVIEW, 0);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AE_MODE, resources.getString(R.string.pref_ae_mode_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.CAMERA_MODE, resources.getString(R.string.pref_camera_mode_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_COUNTDOWN_TIMER, 0);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_BRACKETING_MODE, 0); // Default to disable bracketing
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AE_METERING_STD, -1); // Default to Off
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_RESOLUTION, resources.getString(R.string.pref_video_resolution_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_BITRATE, resources.getString(R.string.video_bitrate_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB, false);
        // The Lab bitrate pref was a divergent duplicate of the chip bitrate; fold it in once.
        android.content.SharedPreferences labPrefs = settingsManager.getDefaultPreferences();
        Object legacyLab = labPrefs.getAll().get(Key.KEY_VIDEO_LAB_BITRATE.mValue);
        Object labOn = labPrefs.getAll().get(Key.KEY_VIDEO_LAB.mValue);
        if (legacyLab instanceof String) {
            android.content.SharedPreferences.Editor fold = labPrefs.edit().remove(Key.KEY_VIDEO_LAB_BITRATE.mValue);
            Object cur = labPrefs.getAll().get(Key.KEY_VIDEO_BITRATE.mValue);
            boolean curAuto = cur instanceof String && ((String) cur).trim().matches("-?0*");
            if (!curAuto && (Boolean.TRUE.equals(labOn) || "1".equals(labOn))) fold.putString(Key.KEY_VIDEO_BITRATE.mValue, (String) legacyLab);
            fold.apply();
        }
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_FPS, "30");
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_COLOR, "sdr8");
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_SLOW_MOTION, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_HIDE_8K_PREVIEW_WARNING, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_R4_COLLAPSED, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_HEVC, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_APV, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_TRANSFER, resources.getString(R.string.video_hdr_transfer_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_COLOR_RANGE, resources.getString(R.string.video_color_range_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_OIS, resources.getBoolean(R.bool.pref_video_ois_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_SCREEN_OFF, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_SCREEN_OFF_INDICATOR, true);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_STOP_BLACK, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_HYPERLAPSE, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_HYPERLAPSE_SPEED,
                resources.getString(R.string.pref_hyperlapse_speed_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_SUPER_STEADY, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_SUPER_STEADY_PRESET,
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_SESSION_TYPE, resources.getString(R.string.video_session_type_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_SDR_SESSION_TYPE, resources.getString(R.string.video_session_type_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_USE_LOGICAL_ID, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_SEAMLESS_LENSES, true);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_ID, resources.getString(R.string.video_logical_id_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_LENSES, resources.getString(R.string.video_logical_lenses_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AUDIO_BITRATE, resources.getString(R.string.audio_bitrate_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AUDIO_STEREO, true);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_AUDIO_SOURCE, resources.getString(R.string.audio_source_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_LENS_BAR_POSITION, resources.getString(R.string.pref_lens_bar_position_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_VIEWFINDER_BRIGHTNESS, resources.getString(R.string.pref_viewfinder_brightness_default));
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_DOWNSCALE_4X, false);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_WRITE_ZIP, true);
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_CROP_169, true);
        // Migrate the legacy "Write ZIP" switch into the container selector
        // (true -> zip, false -> dng) the first time the new key is seen.
        if (!settingsManager.getDefaultPreferences().contains(Key.KEY_RAWVIDEO_CONTAINER.mValue)) {
            settingsManager.set(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_CONTAINER,
                    settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_WRITE_ZIP)
                            ? CONTAINER_ZIP : CONTAINER_DNG);
        }
        settingsManager.setInitial(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_CONTAINER, CONTAINER_ZIP);
        // Shutter sounds are off by default; turn them off once on installs that
        // still carry the old default so multi-frame captures stay quiet.
        android.content.SharedPreferences sp = settingsManager.getDefaultPreferences();
        if (!sp.getBoolean("camera_sounds_default_off_applied", false)) {
            settingsManager.set(SCOPE_GLOBAL, Key.KEY_CAMERA_SOUNDS, false);
            sp.edit().putBoolean("camera_sounds_default_off_applied", true).apply();
        }

        settingsManager.setDefaults(Key.CAMERA_ID, resources.getString(R.string.camera_id_default), new String[]{"0", "1"});
        settingsManager.setDefaults(Key.TONEMAP, resources.getString(R.string.tonemap_default), new String[]{resources.getString(R.string.tonemap_default)});
        settingsManager.setDefaults(Key.GAMMA, resources.getString(R.string.gamma_default), new String[]{resources.getString(R.string.gamma_default)});
        settingsManager.setDefaults(Key.KEY_SHOW_AF_DATA, "0", new String[]{"0", "1", "2", "3"});

        preferenceKeys.stillResolutions.migrateActiveChoice(CameraMode.valueOf(getCameraModeOrdinal()),
                getCameraID(), settingsManager.getString(SCOPE_GLOBAL, Key.KEY_PHOTO_RESOLUTION, null),
                isAspect169On());


        settingsManager.addListener((settingsManager1, key) -> {
            // Guard against null key (can happen during preference restore)
            if (key == null) {
                return;
            }
            
            if (isPerLensSettingsOn()) {
                if (key.equals(Key.CAMERA_ID.mValue)) {
                    loadSettingsForCamera(getCameraID());
                }
                if (!COMMON_KEYS.contains(key)) {
                    saveJsonForCamera(getCameraID());
                }
            }
            PhotonCamera.getSettings().loadCache();
            //Log.d(TAG, key + " : changed!");
        });
    }
    public static void addIds(String[] ids){
        if(ids != null && ids.length > 0) {
            SettingsManager settingsManager = preferenceKeys.settingsManager;
            Log.d(TAG, "Added IDS:" + Arrays.toString(ids));
            settingsManager.setDefaults(Key.CAMERA_ID, ids[0], ids);
            Map<String, ?> map = settingsManager.getDefaultPreferences().getAll();
            map.keySet().removeAll(COMMON_KEYS);
            // Exclude tunable and sensor config preferences - they manage their own scope
            map.keySet().removeIf(key -> key != null && (key.startsWith("pref_tunable_") || key.startsWith("pref_sensorconfig_")));
            String json = GSON.toJson(map);
            for (String cameraId : ids) { //Makes a copy of default settings for each camera
                settingsManager.setInitial(Key.PER_LENS_FILE_NAME.mValue, PER_LENS_KEY_PREFIX + cameraId, json);
            }
        }
    }

    private static void saveJsonForCamera(String cameraID) {
        SettingsManager settingsManager = preferenceKeys.settingsManager;
        Map<String, ?> map = settingsManager.getDefaultPreferences().getAll();
        map.keySet().removeAll(COMMON_KEYS);
        // Exclude tunable and sensor config preferences - they manage their own scope
        map.keySet().removeIf(key -> key != null && (key.startsWith("pref_tunable_") || key.startsWith("pref_sensorconfig_")));
        String hashmapAsJson = GSON.toJson(map);
        String alreadySavedJSON = settingsManager.getString(Key.PER_LENS_FILE_NAME.mValue, PER_LENS_KEY_PREFIX + cameraID, "");
        if (!alreadySavedJSON.equals(hashmapAsJson)) {
            settingsManager.set(Key.PER_LENS_FILE_NAME.mValue, PER_LENS_KEY_PREFIX + getCameraID(), hashmapAsJson);
//            Log.d(TAG, PER_LENS_KEY_PREFIX + getCameraID() + " : JSON : " + hashmapAsJson);
        }
    }

    public static void loadSettingsForCamera(String cameraID) {
        SettingsManager settingsManager = preferenceKeys.settingsManager;
        String alreadySavedJSON = settingsManager.getString(Key.PER_LENS_FILE_NAME.mValue, PER_LENS_KEY_PREFIX + cameraID, null);
        if (alreadySavedJSON == null) {
            return;
        }
        HashMap<String, ?> map = GSON.fromJson(alreadySavedJSON, HashMap.class);
        if (map == null) {
            return;
        }
        for (Map.Entry<String, ?> e : map.entrySet()) {
            String key = e.getKey();
            // Skip tunable and sensor config preferences - they manage their own scope
            if (key != null && (key.startsWith("pref_tunable_") || key.startsWith("pref_sensorconfig_"))) {
                continue;
            }
            Object value = e.getValue();
            // Normalize boolean values to the "1"/"0" String convention used by
            // SettingsManager/ManagedSwitchPreference. This also fixes up legacy
            // data that may have been serialized as a raw Boolean ("true"/"false").
            if (value instanceof Boolean) {
                value = ((Boolean) value) ? "1" : "0";
            }
            settingsManager.set(SCOPE_GLOBAL, key, value.toString());
        }
    }

    public static void setActivityTheme(Activity activity) {
        SettingsManager sm = preferenceKeys.settingsManager;

        String theme = sm.getString(SCOPE_GLOBAL, Key.KEY_THEME_ACCENT, activity.getResources().getString(R.string.pref_theme_accent_default_value));

        if (isShowGradientOn()) {
            activity.getTheme().applyStyle(R.style.ThemeOverlay_Photon_GradientBackground, true);
        }

        int themeRes = resolveAccentTheme(theme);
        if (themeRes != 0) {
            activity.getTheme().applyStyle(themeRes, true);
        }
    }

    private static int resolveAccentTheme(String accent) {
        if (accent == null) {
            return 0;
        }
        switch (accent.toLowerCase(Locale.ROOT)) {
            case "default":
                // Material You dynamic color on Android 12+, legacy purple below.
                return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                        ? R.style.ThemeOverlay_Photon_Dynamic
                        : R.style.ThemeOverlay_Photon_Default;
            case "red":
                return R.style.ThemeOverlay_Photon_Red;
            case "blue":
                return R.style.ThemeOverlay_Photon_Blue;
            case "orange":
                return R.style.ThemeOverlay_Photon_Orange;
            case "green":
                return R.style.ThemeOverlay_Photon_Green;
            case "eszdman":
                return R.style.ThemeOverlay_Photon_Eszdman;
            case "pink":
                return R.style.ThemeOverlay_Photon_Pink;
            case "cyan":
                return R.style.ThemeOverlay_Photon_Cyan;
            case "teal":
                return R.style.ThemeOverlay_Photon_Teal;
            case "white":
                return R.style.ThemeOverlay_Photon_White;
            default:
                return 0;
        }
    }

    /**
     * Helper functions for some keys defined in PreferenceFragment.
     */
    public static int getAfDataValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_SHOW_AF_DATA);
    }

    public static boolean isAfDataOn() {
        return getAfDataValue() > 0;
    }

    public static boolean isFullDebugOn() {
        return getAfDataValue() == 3;
    }

    public static boolean isHorizonOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_SHOW_HORIZON)
                || isHorizonLock();
    }

    public static int isSystemNrOn() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_ENABLE_SYSTEM_NR);
    }

    public static boolean isRemosaicOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_REMOSAIC);
    }

    public static boolean isDisableAligningOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_DISABLE_ALIGNINIG);
    }

    public static boolean isPerLensSettingsOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_SAVE_PER_LENS_SETTINGS);
    }

    public static boolean isPreserveManualWbOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_PRESERVE_MANUAL_WB);
    }

    public static boolean isEnhancedProcessionOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_ENHANCED_PROCESSING);
    }

    public static boolean isHdrxNrOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_HDRX_NR);
    }

    public static int isSaveRaw() {
        int v = preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_SAVE_RAW);
        // One-time migration for installs that stored the old 5-option Save
        // values (3 = HEIC, 4 = RAW + HEIC): fold back to the JPEG
        // counterpart and enable the Save HEIC toggle instead.
        if (v == 3 || v == 4) {
            int migrated = (v == 4) ? 1 : 0;
            preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SAVE_RAW, migrated);
            preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SAVE_HEIC, true);
            return migrated;
        }
        return v;
    }

    /** True when the Save HEIC toggle is on: HEIC is used instead of JPEG. */
    public static boolean isHeicSave() {
        return getBool(Key.KEY_SAVE_HEIC);
    }

    /** True when PHOTO saves the HAL Ultra HDR (JPEG_R) still instead of the processed JPEG. */
    public static boolean isUltraHdrSave() {
        return getBool(Key.KEY_SAVE_ULTRA_HDR);
    }

    /** STEADY choice of a still mode: {@link PhotoStabilization#ON}, AUTO or OFF. */
    public static String getPhotoStabilization(CameraMode mode) {
        if (preferenceKeys == null) return PhotoStabilization.ON;
        return PhotoStabilization.normalize(
                preferenceKeys.stillCapture.getString("ois:" + mode.name(), PhotoStabilization.ON));
    }

    public static void setPhotoStabilization(CameraMode mode, String value) {
        preferenceKeys.stillCapture.edit()
                .putString("ois:" + mode.name(), PhotoStabilization.normalize(value)).apply();
    }

    /** FRAMES choice of the current still mode and lens: {@link StillFrameOptions#AUTO} or a count. */
    public static String getStillFrames() {
        if (preferenceKeys == null) return StillFrameOptions.AUTO;
        CameraMode mode = CameraMode.valueOf(getCameraModeOrdinal());
        if (!StillFrameOptions.supports(mode)) return StillFrameOptions.AUTO;
        String saved = preferenceKeys.stillCapture.getString(
                "frames:" + mode.name() + ':' + getCameraID(), StillFrameOptions.AUTO);
        if (mode != CameraMode.PHOTO) return saved;
        // PHOTO takes one picture unless asked for more; bracketing needs at least three.
        int frames = Math.max(1, StillFrameOptions.parse(saved));
        return Integer.toString(getBracketingMode() > 0 ? Math.max(3, frames) : frames);
    }

    public static void setStillFrames(String value) {
        CameraMode mode = CameraMode.valueOf(getCameraModeOrdinal());
        if (!StillFrameOptions.supports(mode)) return;
        preferenceKeys.stillCapture.edit()
                .putString("frames:" + mode.name() + ':' + getCameraID(), value).apply();
    }

    /** Fixed burst length of the current still mode and lens, or 0 for Auto. */
    public static int getFixedStillFrames() {
        return StillFrameOptions.parse(getStillFrames());
    }

    /** True when the current Save mode writes a DNG (RAW+JPEG, RAW). */
    public static boolean isRawSave() {
        int v = isSaveRaw();
        return v == 1 || v == 2;
    }

    public static boolean isBatterySaverOn(){
        return getBool(PreferenceKeys.Key.KEY_ENERGY_SAVING);
    }
    public static boolean isAspect169On(){
        if (!getBool(Key.KEY_WIDE169)) return false;
        return !com.particlesdevs.photoncamera.capture.PhotoResolutionOptions.parse(getPhotoResolution()).maxRes;
    }

    public static boolean isBinningOn(){
        return getBool(Key.KEY_BINNING);
    }

    public static void setBatterySaver(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_ENERGY_SAVING,value);
    }
    public static void setSaveRaw(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SAVE_RAW,value);
    }

    public static void setHeicSave(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SAVE_HEIC,value);
    }

    public static boolean isRoundEdgeOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_SHOW_ROUND_EDGE);
    }

    /** "blur" or "black"; see BarStyle. */
    public static String getBarBackground() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_BAR_BACKGROUND);
    }

    /** Viewfinder background modes, stored in {@link Key#KEY_VIEWFINDER_BACKGROUND}. */
    public static final String VIEWFINDER_BACKGROUND_NONE = "none";
    public static final String VIEWFINDER_BACKGROUND_GRADIENT = "gradient";
    public static final String VIEWFINDER_BACKGROUND_BLUR = "blur";

    /** The selected viewfinder background: none, gradient or blurred edges. */
    public static String getViewfinderBackground() {
        return preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_VIEWFINDER_BACKGROUND);
    }

    /**
     * True when the black areas above and below the preview should show the
     * unflipped, blurred strips of the live viewfinder edges.
     */
    public static boolean isBlurViewfinderEdgesOn() {
        return VIEWFINDER_BACKGROUND_BLUR.equals(getViewfinderBackground());
    }

    /** True when the camera background should use the themed gradient. */
    public static boolean isShowGradientOn() {
        return VIEWFINDER_BACKGROUND_GRADIENT.equals(getViewfinderBackground());
    }

    public static int getGridValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_SHOW_GRID);
    }

    public static void setGridValue(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SHOW_GRID, value);
    }

    /**
     * Position of the multi-lens pill: {@code "right"}, {@code "center"} or
     * {@code "left"}. Right/left render the pill vertically docked to that edge,
     * center keeps the horizontal centered pill.
     */
    public static String getViewfinderBrightnessMode() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIEWFINDER_BRIGHTNESS, "keep");
    }

    public static String getLensBarPosition() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_LENS_BAR_POSITION, "right");
    }

    public static boolean isCameraSoundsOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_CAMERA_SOUNDS);
    }

    public static int getChromaNrValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_CHROMA_NR_SEEKBAR);
    }

    public static int getLumaNrValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_LUMA_NR_SEEKBAR);
    }

    public static int getFrameCountValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_FRAME_COUNT);
    }

    public static float getSharpnessValue() {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, Key.KEY_SHARPNESS_SEEKBAR);
    }

    public static float getCompressorValue() {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, Key.KEY_COMPRESSOR_SEEKBAR);
    }

    public static float getGainValue() {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, Key.KEY_GAIN_SEEKBAR);
    }

    public static float getSaturationValue() {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, Key.KEY_SATURATION_SEEKBAR);
    }

    public static float getContrastValue() {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, Key.KEY_CONTRAST_SEEKBAR);
    }

    public static int getAlignMethodValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_ALIGN_METHOD);
    }

    public static int getColorMethodValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_COLOR_METHOD);
    }

    public static int getFocusPeakValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_FOCUS_PEAK);
    }

    public static int getPreviewFormatValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_PREVIEW_FORMAT);
    }

    public static int getCFAValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_CFA);
    }

    public static int getThemeValue() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_THEME);
    }

    /**
     * Helper functions for other keys such as viewfinder buttons, etc.
     */
    public static boolean isHdrXOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_HDRX);
    }

    public static void setHdrX(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_HDRX, value);
    }

    public static final int STABILIZATION_OFF = 0, STABILIZATION_STANDARD = 1, STABILIZATION_SUPER = 2,
            STABILIZATION_HORIZON = 3, STABILIZATION_AUTO_FRAME = 4, STABILIZATION_OPTICAL = 5;

    /** Video stabilisation: 0 off, 1 standard (HAL EIS), 2 super steady (gyro EIS), 3 horizon lock, 4 auto framing. */
    public static int getVideoStabilization() {
        int v = preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_EIS_PHOTO);
        return v >= STABILIZATION_OFF && v <= STABILIZATION_OPTICAL ? v : STABILIZATION_OFF;
    }

    public static void setVideoStabilization(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_EIS_PHOTO, Integer.toString(value));
    }

    /** True for Standard stabilisation, i.e. the HAL's own video EIS. */
    public static boolean isEisPhotoOn() {
        return getVideoStabilization() == STABILIZATION_STANDARD;
    }

    /** True for every gyro-EIS mode (Super steady and Horizon lock). */
    public static boolean isSuperSteadyEis() {
        int v = getVideoStabilization();
        return v == STABILIZATION_SUPER || v == STABILIZATION_HORIZON;
    }

    /** True when 8K is captured and a 4K window follows the tracked subject. */
    public static boolean isAutoFrame() {
        return getVideoStabilization() == STABILIZATION_AUTO_FRAME;
    }

    public static boolean isHorizonLock() {
        return getVideoStabilization() == STABILIZATION_HORIZON;
    }

    /** True when zoom is locked to the current lens (no auto lens-switch on zoom). */
    public static boolean isZoomLockOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_ZOOM_LOCK);
    }

    public static void setZoomLock(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_ZOOM_LOCK, value);
    }

    /** Master switch for auto lens-switch on zoom (separate from the pill lock). */
    public static boolean isAutoZoomSwitchOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_AUTO_ZOOM_SWITCH);
    }

    public static void setAutoZoomSwitch(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AUTO_ZOOM_SWITCH, value);
    }

    public static int getFpsMode() {
        int mode = preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_FPS_PREVIEW);
        try {
            if (mode > 0 && PhotonCamera.getSettings().selectedMode == com.particlesdevs.photoncamera.api.CameraMode.VIDEO)
                return com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.modeForFps(configuredFps(
                        com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(mode)));
        } catch (RuntimeException ignored) {
        }
        return mode;
    }

    /** A stored rate, limited only where the device profile limits its size and codec. */
    private static int configuredFps(int fps) {
        String size = getVideoResolution();
        return com.particlesdevs.photoncamera.processing.encoder.VideoRules.capFps(
                com.particlesdevs.photoncamera.processing.encoder.VideoProfile.current(),
                com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isEightKOutput(size)
                        ? com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.EIGHT_K_OUTPUT : size,
                isVideoApv() ? "apv" : isVideoHevc() ? "hevc" : "avc", fps);
    }

    /** Saved 120/240 fps or slow motion cannot run where high-speed sessions crash: fall back to 60 fps. Returns true if changed. */
    public static boolean clampSavedHighSpeed() {
        boolean blocked = com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.blocked();
        boolean changed = false;
        if (com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.clearsSlowMotion(
                com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked(), isVideoLabSlowMotion())) {
            preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_SLOW_MOTION, false);
            changed = true;
        }
        int mode = preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_FPS_PREVIEW);
        int fps = mode > 0 ? com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(mode) : 0;
        int clamped = com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.clampedFpsMode(blocked, fps);
        if (clamped >= 0) { setFpsMode(clamped); changed = true; }
        if (blocked && isVideoLab() && !(isVideoLabSlowMotion()
                && !com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked())) {
            int max = com.particlesdevs.photoncamera.processing.encoder.VideoProfile.current().regularMax();
            String saved = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_FPS, "30");
            try {
                if (Integer.parseInt(saved) > max) {
                    preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_FPS, Integer.toString(max));
                    changed = true;
                }
            } catch (NumberFormatException ignored) { /* getVideoLabFps handles malformed values. */ }
        }
        return changed;
    }

    public static void setFpsMode(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_FPS_PREVIEW, value);
    }

    public static boolean isQuadBayerOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_QUAD_BAYER);
    }
    public static boolean isUltraHdrOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_ULTRAHDR);
    }

    public static void setQuadBayer(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_QUAD_BAYER, value);
    }

    public static String getCameraID() {
        return preferenceKeys.settingsManager.getString(Key.CAMERAS_PREFERENCE_FILE_NAME.mValue, Key.CAMERA_ID);
    }

    public static int getCountdownTimerIndex() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_COUNTDOWN_TIMER);
    }

    public static void setCountdownTimerIndex(int valueMS) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_COUNTDOWN_TIMER, valueMS);
    }
    
    public static int getBracketingMode() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_BRACKETING_MODE);
    }
    
    public static void setBracketingMode(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_BRACKETING_MODE, value);
    }

    public static int getAeMeteringStd() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_AE_METERING_STD);
    }

    public static void setAeMeteringStd(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AE_METERING_STD, value);
    }

    public static void setCameraID(String value) {
        String old = getCameraID();
        preferenceKeys.settingsManager.set(Key.CAMERAS_PREFERENCE_FILE_NAME.mValue, Key.CAMERA_ID, value);
        if (!java.util.Objects.equals(old, value)) {
            restoreStillResolution(CameraMode.valueOf(getCameraModeOrdinal()), value);
        }
    }

    public static int getAfMode() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_AF_MODE);
    }

    public static int getVideoAfMode() {
        return Integer.parseInt(preferenceKeys.settingsManager.getString(SCOPE_GLOBAL,
                Key.KEY_VIDEO_AF_MODE, "3"));
    }

    private static String storedAfArea() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_AF_REGION_POLICY, "legacy");
    }

    public static String getAfRegionPolicy() {
        return FocusSettings.area(storedAfArea());
    }

    public static String getAfSubject() {
        return FocusSettings.subject(preferenceKeys.settingsManager.getString(SCOPE_GLOBAL,
                Key.KEY_AF_SUBJECT, ""), storedAfArea());
    }

    public static boolean isPersonAf() {
        return FocusSettings.SUBJECT_PERSON.equals(getAfSubject());
    }

    public static String getPhotoResolution() {
        // A value saved by an earlier build may name an output that now crashes the camera provider.
        return com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard.withoutProviderCrash(
                getCameraID(), preferenceKeys.settingsManager.getString(
                        SCOPE_GLOBAL, Key.KEY_PHOTO_RESOLUTION, "native"));
    }

    public static void rememberStillResolution() {
        CameraMode mode = CameraMode.valueOf(getCameraModeOrdinal());
        preferenceKeys.stillResolutions.remember(mode, getCameraID(), getPhotoResolution(), isAspect169On());
    }

    private static void restoreStillResolution(CameraMode mode, String lens) {
        if (!StillResolutionMemory.supports(mode) || lens == null || lens.isEmpty()) return;
        String resolution = preferenceKeys.stillResolutions.get(mode, lens, null);
        if (resolution == null) {
            resolution = legacyStillResolution(mode, lens);
        }
        var editor = preferenceKeys.settingsManager.getDefaultPreferences().edit()
                .putString(Key.KEY_PHOTO_RESOLUTION.mValue, resolution)
                .putString(Key.KEY_WIDE169.mValue,
                        PhotoResolutionOptions.impliesWide169(resolution) ? "1" : "0");
        if (mode == CameraMode.PHOTO && PhotoResolutionOptions.parse(resolution).maxRes
                && !com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard
                        .binsMaximumStillFromFullRaw(lens, resolution)) {
            editor.putString(Key.KEY_SAVE_RAW.mValue, PhotoResolutionOptions.requiresDng(resolution) ? "2" : "0");
            editor.putString(Key.KEY_SAVE_HEIC.mValue, "0");
        }
        editor.apply();
    }

    private static String legacyStillResolution(CameraMode mode, String lens) {
        if (mode == CameraMode.PHOTO && isPerLensSettingsOn()) {
            String json = preferenceKeys.settingsManager.getString(
                    Key.PER_LENS_FILE_NAME.mValue, PER_LENS_KEY_PREFIX + lens, null);
            if (json != null) {
                try {
                    Map<?, ?> saved = GSON.fromJson(json, Map.class);
                    if (saved != null && saved.get(Key.KEY_PHOTO_RESOLUTION.mValue) instanceof String size) {
                        Object wide = saved.get(Key.KEY_WIDE169.mValue);
                        return PhotoResolutionOptions.combine(
                                size, "1".equals(wide) || Boolean.TRUE.equals(wide));
                    }
                } catch (com.google.gson.JsonParseException error) {
                    Log.w(TAG, "Ignoring an unreadable legacy lens resolution", error);
                }
            }
        }
        return PhotoResolutionOptions.NATIVE;
    }

    public static boolean isTappedSubjectFocus() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_TAPPED_SUBJECT_FOCUS, false);
    }

    public static boolean isAstrophotographyEnabled() {
        return preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_ASTROPHOTOGRAPHY, false);
    }

    public static com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target getSubjectFocusTarget() {
        return com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target.valueOf(
                preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_SUBJECT_FOCUS_TARGET, "AUTO_EYE"));
    }

    public static com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Response getSubjectFocusResponse() {
        return com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Response.valueOf(
                preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_SUBJECT_FOCUS_RESPONSE, "NORMAL"));
    }

    public static int getIntervalCaptureCount() {
        int count = Integer.parseInt(preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_INTERVAL_CAPTURE_COUNT, "1"));
        if (count < 1 || count > 300) throw new IllegalArgumentException("Invalid interval capture count");
        return count;
    }

    public static void setIntervalCapture(Integer count, Integer periodSeconds) {
        if (count != null) preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_INTERVAL_CAPTURE_COUNT, Integer.toString(count));
        if (periodSeconds != null) preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_INTERVAL_CAPTURE_PERIOD, Integer.toString(periodSeconds));
    }

    public static long getIntervalCapturePeriodMillis() {
        int seconds = Integer.parseInt(preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_INTERVAL_CAPTURE_PERIOD, "30"));
        if (seconds < 1 || seconds > 300) throw new IllegalArgumentException("Invalid interval capture period");
        return seconds * 1000L;
    }

    public static boolean isTimelapseMovie() {
        return preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_TIMELAPSE_MOVIE, false);
    }

    public static void setTimelapseMovie(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_TIMELAPSE_MOVIE, value);
    }

    public static boolean isHyperlapse() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_HYPERLAPSE, false);
    }

    public static void setHyperlapse(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_HYPERLAPSE, value);
    }

    public static int getHyperlapseSpeed() {
        String value = preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_HYPERLAPSE_SPEED, "8");
        int speed;
        try {
            speed = Integer.parseInt(value);
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid hyperlapse speed", error);
        }
        if (!HyperlapseCaptureSpec.supportsSpeed(speed))
            throw new IllegalArgumentException("Invalid hyperlapse speed: " + speed);
        return speed;
    }

    public static void setHyperlapseSpeed(int speed) {
        if (!HyperlapseCaptureSpec.supportsSpeed(speed))
            throw new IllegalArgumentException("Invalid hyperlapse speed: " + speed);
        preferenceKeys.settingsManager.set(
                SCOPE_GLOBAL, Key.KEY_HYPERLAPSE_SPEED, Integer.toString(speed));
    }

    public static boolean isSuperSteady() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_SUPER_STEADY, false);
    }

    public static void setSuperSteady(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SUPER_STEADY, value);
    }

    public static String getSuperSteadyPreset() {
        String value = preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_SUPER_STEADY_PRESET,
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET);
        if (!SuperSteadyCaptureSpec.supportsPreset(value))
            throw new IllegalArgumentException("Invalid Super Steady preset: " + value);
        return value;
    }

    public static void setSuperSteadyPreset(String value) {
        if (!SuperSteadyCaptureSpec.supportsPreset(value))
            throw new IllegalArgumentException("Invalid Super Steady preset: " + value);
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_SUPER_STEADY_PRESET, value);
    }

    public static int getAeMode() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.KEY_AE_MODE);
    }

    public static void setAeMode(int value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AE_MODE, value);
    }

    public static int getCameraModeOrdinal() {
        return preferenceKeys.settingsManager.getInteger(SCOPE_GLOBAL, Key.CAMERA_MODE);
    }

    public static void setCameraModeOrdinal(int value) {
        int previous = getCameraModeOrdinal();
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.CAMERA_MODE, value);
        if (previous != value) restoreStillResolution(
                CameraMode.valueOf(value), getCameraID());
    }

    public static String getQuickModes() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_QUICK_MODES, null);
    }

    public static void setQuickModes(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_QUICK_MODES, value);
    }

    public static String getToneMap() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.TONEMAP);
    }

    public static String getPref(Key key) {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, key);
    }

    public static Set<String> getStringSet(Key key) {
        return preferenceKeys.settingsManager.getStringSet(SCOPE_GLOBAL, key,new HashSet<>(0));
    }

    public static boolean getBool(Key key) {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, key);
    }

    public static float getFloat(Key key) {
        return preferenceKeys.settingsManager.getFloat(SCOPE_GLOBAL, key);
    }

    public static String getVideoResolution() {
        return com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.clampVideoResolution(
                preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_RESOLUTION, "1920x1080"));
    }

    public static void setVideoResolution(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_RESOLUTION, value);
    }

    /** Stored value 0 means Auto; it resolves to a codec-appropriate default. */
    public static boolean isVideoBitrateAuto() {
        try {
            int v = Integer.parseInt(preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_BITRATE, "0"));
            return v <= 0;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    public static int getVideoBitrateMbps() {
        try {
            int v = Integer.parseInt(preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_BITRATE, "0"));
            if (v > 0) return v;
        } catch (NumberFormatException ignored) {
        }
        // An exact recording carries its own rate and colour; the menu values are stale then.
        boolean exact = isVideoLab() && !isVideoLabSlowMotion();
        int fps = exact ? Integer.parseInt(getVideoLabFps())
                : com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(getFpsMode());
        int w = 1920, h = 1080;
        try {
            String[] wh = getVideoResolution().split("x");
            w = Integer.parseInt(wh[0].trim());
            h = Integer.parseInt(wh[1].trim());
        } catch (RuntimeException ignored) {
        }
        if (isVideoApv() && com.particlesdevs.photoncamera.processing.encoder.ApvRecorder.isAvailable())
            return com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.apvAutoBitrateMbps(w, h, fps);
        boolean hdr = exact ? com.particlesdevs.photoncamera.processing.encoder.VideoRules.hdr(getVideoLabColor())
                : isVideoHdr();
        return com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.autoBitrateMbps(w, h, fps, isVideoHevc(), isVideoHevc() && hdr);
    }


    public static boolean isVideoLab() {
        // The Lab recorder takes HEVC, APV or high-speed AVC. Plain H.264 left in Lab mode would
        // refuse to record, so it always uses the ordinary recorder.
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB, false)
                && (isVideoHevc() || isVideoApv() || isVideoLabSlowMotion());
    }

    public static String getVideoLabBitrate() {
        return Integer.toString(getVideoBitrateMbps());
    }

    public static String getVideoLabFps() {
        if (isVideoApv() && !isVideoLabSlowMotion()) {
            int rate = com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(getFpsMode());
            if (rate > 0) return Integer.toString(rate);
        }
        String fps = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_FPS, "30");
        try {
            // An exact request is limited by nothing but its size; slow motion has its own table.
            int requested = Integer.parseInt(fps);
            Integer limit = isVideoLabSlowMotion() ? null : com.particlesdevs.photoncamera.processing.encoder
                    .VideoProfile.current().frameLimits().get(getVideoResolution());
            return limit == null || requested <= limit ? fps : Integer.toString(limit);
        } catch (NumberFormatException invalid) { return "30"; }
    }

    public static String getVideoLabColor() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_COLOR, "sdr8");
    }

    public static boolean isVideoLabRecordOnlyHdr() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, false);
    }

    public static boolean isVideoLabSlowMotion() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_SLOW_MOTION, false);
    }

    /** Drops a saved slow-motion selection that the HAL cannot run; returns true when it changed. */
    public static boolean clearStaleSlowMotion() {
        if (!isVideoLabSlowMotion()) return false;
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_FPS, "30");
        return true;
    }

    public static boolean isVideoLabRegularSlowMotion() {
        return isVideoLabSlowMotion() && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, false);
    }

    /** UI state of the collapsible fourth control bar; open by default. */
    public static boolean isR4Collapsed() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_R4_COLLAPSED, false);
    }

    public static void setR4Collapsed(boolean collapsed) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_R4_COLLAPSED, collapsed);
    }

    private static final String HIDDEN_NOTICES = "pref_hidden_video_notices";

    private static String hiddenNotices() {
        // The switch alone used to stand for the preview notice.
        return preferenceKeys.settingsManager.getDefaultPreferences().getString(HIDDEN_NOTICES, ",preview_pauses,");
    }

    /** True when the user turned this explanation off; the switch in Settings shows all of them again. */
    public static boolean isNoticeHidden(String topic) {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_HIDE_8K_PREVIEW_WARNING, false)
                && hiddenNotices().contains("," + topic + ",");
    }

    public static void hideNotice(String topic) {
        boolean some = preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_HIDE_8K_PREVIEW_WARNING, false);
        preferenceKeys.settingsManager.getDefaultPreferences().edit()
                .putString(HIDDEN_NOTICES, (some ? hiddenNotices() : ",") + topic + ",").apply();
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_HIDE_8K_PREVIEW_WARNING, true);
    }

    public static void applyVideoLabPreset(String value) {
        com.particlesdevs.photoncamera.processing.encoder.VideoLab.Preset preset =
                com.particlesdevs.photoncamera.processing.encoder.VideoLab.requirePreset(value);
        preferenceKeys.settingsManager.getDefaultPreferences().edit()
                .putString(Key.KEY_VIDEO_LAB.mValue, "1")
                .putString(Key.KEY_VIDEO_APV.mValue, "0")
                .putString(Key.KEY_VIDEO_HEVC.mValue, preset.slowMotion ? "0" : "1")
                .putString(Key.KEY_VIDEO_RESOLUTION.mValue, preset.resolution)
                .putString(Key.KEY_VIDEO_LAB_FPS.mValue, preset.fps)
                .putString(Key.KEY_VIDEO_BITRATE.mValue, preset.mbps)
                .putString(Key.KEY_VIDEO_LAB_COLOR.mValue, preset.color)
                .putString(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue, preset.recordOnlyHdr ? "1" : "0")
                .putString(Key.KEY_VIDEO_LAB_SLOW_MOTION.mValue, preset.slowMotion ? "1" : "0")
                .putString(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION.mValue,
                        preset.regularSlowMotion ? "1" : "0")
                .putString(Key.KEY_VIDEO_SDR_SESSION_TYPE.mValue, "0")
                .putString(Key.KEY_VIDEO_HDR_SESSION_TYPE.mValue, "0")
                .apply();
    }

    public static String getVideoLabPresetValue() {
        if (!isVideoLab() || isVideoHevc() == isVideoLabSlowMotion() || !"0".equals(getVideoSdrSessionType())
                || !"0".equals(getVideoHdrSessionType())) return "custom";
        return getVideoResolution() + "|" + getVideoLabFps() + "|" + getVideoLabBitrate()
                + "|" + getVideoLabColor() + "|" + isVideoLabRecordOnlyHdr()
                + (isVideoLabRegularSlowMotion() ? "|slow_regular" : isVideoLabSlowMotion() ? "|slow" : "");
    }

    public static void setVideoBitrateMbps(int mbps) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_BITRATE, String.valueOf(mbps));
    }

    public static boolean isVideoHevc() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_HEVC);
    }

    public static void setVideoHevc(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_HEVC, value);
    }

    public static boolean isVideoApv() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_APV);
    }

    public static boolean isVideoHdr() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR);
    }

    public static void setVideoHdr(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR, value);
    }

    public static String getVideoHdrTransfer() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_TRANSFER, "hlg");
    }

    public static void setVideoHdrTransfer(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_TRANSFER, value);
    }

    /**
     * HDR video color range: "limited" (default, spec-correct for HLG/PQ) or
     * "full". Full rewrites the encoded stream's range metadata on stop.
     */
    public static String getVideoColorRange() {
        return preferenceKeys.settingsManager.getString(
                SCOPE_GLOBAL, Key.KEY_VIDEO_COLOR_RANGE, "limited");
    }

    public static void setVideoColorRange(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_COLOR_RANGE, value);
    }

    /** Video OIS master switch: keeps OIS on even when EIS is active. */
    public static boolean isVideoOisOn() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_OIS, true);
    }

    public static void setVideoOisOn(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_OIS, value);
    }

    /** Screen-off chip: true shows a black cover with a blinking red dot, false leaves the screen to the Power button. */
    public static boolean isScreenOffIndicator() {
        return preferenceKeys == null || preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_VIDEO_SCREEN_OFF_INDICATOR, true);
    }

    public static boolean isStopWhenBlack() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_VIDEO_STOP_BLACK, false);
    }

    /** Managed switch stored through SettingsManager (string-backed), never via raw SharedPreferences.getBoolean. */
    public static boolean isDialHaptics() {
        return preferenceKeys == null || preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, "pref_dial_haptics", true);
    }

    /** Lapse processing: true saves a sidecar and waits, false renders in the background right after stop. */
    public static String getLapseResolution() {
        return com.particlesdevs.photoncamera.capture.LapseResolution.normalize(
                preferenceKeys == null ? null : preferenceKeys.settingsManager.getString(
                        SCOPE_GLOBAL, "pref_lapse_resolution", "1920x1080"));
    }

    public static void setLapseResolution(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, "pref_lapse_resolution",
                com.particlesdevs.photoncamera.capture.LapseResolution.normalize(value));
    }

    public static boolean isLapseFinishLater() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, "pref_lapse_finish_later", false);
    }

    public static void setLapseFinishLater(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, "pref_lapse_finish_later", value);
    }

    public static void setLapseProcessWhileRecording(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, "pref_lapse_process_while_recording", value);
    }

    /** Hidden switch (default off): encode timelapse movies in LapseRenderService instead of the shared executor. */
    public static boolean isTimelapseEncodeInService() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, "pref_timelapse_encode_in_service", false);
    }

    public static void setTimelapseEncodeInService(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, "pref_timelapse_encode_in_service", value);
    }

    public static boolean isLapseCloseDevice() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, "pref_lapse_close_device", false);
    }

    public static boolean isLapseProcessWhileRecording() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, "pref_lapse_process_while_recording", false);
    }

    public static boolean isVideoScreenOffRecording() {
        return preferenceKeys != null && preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_VIDEO_SCREEN_OFF, false);
    }

    public static void setVideoScreenOffRecording(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_SCREEN_OFF, value);
    }

    public static String getVideoHdrSessionType() {
        String value = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_SESSION_TYPE, "");
        return value != null ? value.trim() : "";
    }

    public static void setVideoHdrSessionType(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_HDR_SESSION_TYPE, value);
    }

    public static String getVideoSdrSessionType() {
        String value = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_SDR_SESSION_TYPE, "");
        return value != null ? value.trim() : "";
    }

    public static void setVideoSdrSessionType(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_SDR_SESSION_TYPE, value);
    }

    /** Video records through the logical camera, so lenses change without stopping. */
    public static boolean isVideoSeamlessLenses() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_SEAMLESS_LENSES);
    }

    public static void setVideoSeamlessLenses(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_SEAMLESS_LENSES, value);
    }

    public static boolean isVideoUseLogicalId() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_VIDEO_USE_LOGICAL_ID);
    }

    public static void setVideoUseLogicalId(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_USE_LOGICAL_ID, value);
    }

    public static String getVideoLogicalId() {
        String id = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_ID, "0");
        return id != null ? id.trim() : "0";
    }

    public static void setVideoLogicalId(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_ID, value);
    }

    public static String getVideoLogicalLenses() {
        String value = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_LENSES, "");
        return value != null ? value.trim() : "";
    }

    public static void setVideoLogicalLenses(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_VIDEO_LOGICAL_LENSES, value);
    }

    public static int getAudioBitrateKbps() {
        try {
            return Integer.parseInt(preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_AUDIO_BITRATE, "128"));
        } catch (NumberFormatException e) {
            return 128;
        }
    }

    public static void setAudioBitrateKbps(int kbps) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AUDIO_BITRATE, String.valueOf(kbps));
    }

    public static boolean isAudioStereo() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_AUDIO_STEREO);
    }

    public static void setAudioStereo(boolean value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AUDIO_STEREO, value);
    }

    public static String getAudioSource() {
        return preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_AUDIO_SOURCE, "camcorder");
    }

    public static void setAudioSource(String value) {
        preferenceKeys.settingsManager.set(SCOPE_GLOBAL, Key.KEY_AUDIO_SOURCE, value);
    }

    public static boolean isRawVideoDownscale4x() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_DOWNSCALE_4X);
    }

    public static boolean isRawVideoApvP210Input() {
        return preferenceKeys.settingsManager.getBoolean(
                SCOPE_GLOBAL, Key.KEY_RAWVIDEO_APV_P210_INPUT, false);
    }

    /** Raw video container selector values. */
    public static final String CONTAINER_DNG = "dng";
    public static final String CONTAINER_ZIP = "zip";
    public static final String CONTAINER_MCRAW = "mcraw";
    public static final String CONTAINER_APV = "apv720";

    public static String getRawVideoContainer() {
        String value = preferenceKeys.settingsManager.getString(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_CONTAINER, CONTAINER_ZIP);
        if (CONTAINER_MCRAW.equals(value) || CONTAINER_ZIP.equals(value)
                || CONTAINER_DNG.equals(value) || CONTAINER_APV.equals(value)) {
            return value;
        }
        return CONTAINER_ZIP;
    }

    public static boolean isRawVideoWriteZip() {
        return CONTAINER_ZIP.equals(getRawVideoContainer());
    }

    public static boolean isRawVideoCrop169() {
        return preferenceKeys.settingsManager.getBoolean(SCOPE_GLOBAL, Key.KEY_RAWVIDEO_CROP_169);
    }

    public enum Key {
        KEY_PREF_VERSION(R.string._pref_version),

        KEY_ENABLE_SYSTEM_NR(R.string.pref_enable_system_nr_key),
        KEY_SAVE_PER_LENS_SETTINGS(R.string.pref_save_per_lens_settings),
        KEY_PRESERVE_MANUAL_WB(R.string.pref_preserve_manual_wb_key),
        KEY_DISABLE_ALIGNINIG(R.string.pref_disable_aligning_key),
        KEY_ENERGY_SAVING(R.string.pref_energy_safe_key),
        KEY_WIDE169(R.string.pref_wide169_key),
        KEY_BINNING(R.string.pref_binning_key),
        KEY_ENHANCED_PROCESSING(R.string.pref_enhanced_processing_key),
        KEY_HDRX_NR(R.string.pref_hdrx_nr_key),
        KEY_SHOW_ROUND_EDGE(R.string.pref_show_roundedge_key),
        KEY_SHOW_GRID(R.string.pref_show_grid_key),
        KEY_LENS_BAR_POSITION(R.string.pref_lens_bar_position_key),
        KEY_VIEWFINDER_BRIGHTNESS(R.string.pref_viewfinder_brightness_key),
        KEY_CAMERA_SOUNDS(R.string.pref_camera_sounds_key),
        KEY_CHROMA_NR_SEEKBAR(R.string.pref_chroma_nr_seekbar_key),
        KEY_LUMA_NR_SEEKBAR(R.string.pref_luma_nr_seekbar_key),
        KEY_COMPRESSOR_SEEKBAR(R.string.pref_compressor_seekbar_key),
        KEY_NOISESTR_SEEKBAR(R.string.pref_noise_seekbar_key),
        KEY_MERGE_SEEKBAR(R.string.pref_merge_seekbar_key),
        KEY_GAIN_SEEKBAR(R.string.pref_gain_seekbar_key),
        KEY_SHADOWS_SEEKBAR(R.string.pref_shadows_seekbar_key),
        KEY_FRAME_COUNT(R.string.pref_frame_count_key),
        KEY_NIGHT_RETAINED_AREA(R.string.pref_night_retained_area_key),
        KEY_ASTROPHOTOGRAPHY(R.string.pref_astrophotography_key),
        KEY_CONTRAST_SEEKBAR(R.string.pref_contrast_seekbar_key),
        KEY_SHARPNESS_SEEKBAR(R.string.pref_sharpness_seekbar_key),
        KEY_EXPOCOMPENSATE_SEEKBAR(R.string.pref_expocompensation_seekbar_key),
        KEY_SATURATION_SEEKBAR(R.string.pref_saturation_seekbar_key),
        KEY_ALIGN_METHOD(R.string.pref_align_method_key),
        KEY_COLOR_METHOD(R.string.pref_color_method_key),
        KEY_FOCUS_PEAK(R.string.pref_peak_method_key),
        KEY_PREVIEW_FORMAT(R.string.pref_preview_format_key),
        KEY_TELEGRAM(R.string.pref_telegram_channel_key),
        KEY_CONTRIBUTORS(R.string.pref_contributors_key),
        KEY_THEME(R.string.pref_theme_key),
        KEY_THEME_ACCENT(R.string.pref_theme_accent_key),
        KEY_VIEWFINDER_BACKGROUND(R.string.pref_viewfinder_background_key),
        KEY_BAR_BACKGROUND(R.string.pref_bar_background_key),
        KEY_HIDE_GALLERY_ICON(R.string.pref_hide_gallery_icon_key),
        KEY_AF_MODE(R.string.pref_af_mode_key),
        KEY_VIDEO_AF_MODE(R.string.pref_video_af_mode_key),
        KEY_AF_REGION_POLICY(R.string.pref_af_region_policy_key),
        KEY_AF_SUBJECT(R.string.pref_af_subject_key),
        KEY_PHOTO_RESOLUTION(R.string.pref_photo_resolution_key),
        KEY_TAPPED_SUBJECT_FOCUS(R.string.pref_tapped_subject_focus_key),
        KEY_SUBJECT_FOCUS_TARGET(R.string.pref_subject_focus_target_key),
        KEY_SUBJECT_FOCUS_RESPONSE(R.string.pref_subject_focus_response_key),
        KEY_INTERVAL_CAPTURE_COUNT(R.string.pref_interval_capture_count_key),
        KEY_INTERVAL_CAPTURE_PERIOD(R.string.pref_interval_capture_period_key),
        KEY_TIMELAPSE_MOVIE(R.string.pref_timelapse_movie_key),
        KEY_HYPERLAPSE(R.string.pref_hyperlapse_key),
        KEY_HYPERLAPSE_SPEED(R.string.pref_hyperlapse_speed_key),
        KEY_SUPER_STEADY(R.string.pref_super_steady_key),
        KEY_SUPER_STEADY_PRESET(R.string.pref_super_steady_preset_key),
        KEY_AE_MODE(R.string.pref_ae_mode_key),
        KEY_AE_METERING_STD(R.string.pref_ae_metering_std_key),
        KEY_BRACKETING_MODE(R.string.pref_bracketing_key),
        KEY_COUNTDOWN_TIMER(R.string.pref_countdown_timer_key),
        /**
         * Enhanced settings keys
         */
        KEY_PREVIEW_RESOLUTION(R.string.pref_preview_resolution_key),////TODO add preview resolution selector
        KEY_VIDEO_RESOLUTION(R.string.pref_video_resolution_key),
        KEY_VIDEO_BITRATE(R.string.pref_video_bitrate_key),
        KEY_VIDEO_LAB(R.string.pref_video_lab_key),
        KEY_VIDEO_LAB_BITRATE(R.string.pref_video_lab_bitrate_key),
        KEY_VIDEO_LAB_FPS(R.string.pref_video_lab_fps_key),
        KEY_VIDEO_LAB_COLOR(R.string.pref_video_lab_color_key),
        KEY_VIDEO_LAB_RECORD_ONLY_HDR(R.string.pref_video_lab_record_only_hdr_key),
        KEY_HIDE_8K_PREVIEW_WARNING(R.string.pref_hide_8k_preview_warning_key),
        KEY_R4_COLLAPSED(R.string.pref_r4_collapsed_key),
        KEY_VIDEO_LAB_SLOW_MOTION(R.string.pref_video_lab_slow_motion_key),
        KEY_VIDEO_LAB_REGULAR_SLOW_MOTION(R.string.pref_video_lab_regular_slow_motion_key),
        KEY_VIDEO_HEVC(R.string.pref_video_hevc_key),
        KEY_VIDEO_APV(R.string.pref_video_apv_key),
        KEY_VIDEO_HDR(R.string.pref_video_hdr_key),
        KEY_VIDEO_HDR_TRANSFER(R.string.pref_video_hdr_transfer_key),
        KEY_VIDEO_COLOR_RANGE(R.string.pref_video_color_range_key),
        KEY_VIDEO_OIS(R.string.pref_video_ois_key),
        KEY_VIDEO_SCREEN_OFF(R.string.pref_video_screen_off_key),
        KEY_VIDEO_SCREEN_OFF_INDICATOR(R.string.pref_video_screen_off_indicator_key),
        KEY_VIDEO_STOP_BLACK(R.string.pref_video_stop_black_key),
        KEY_VIDEO_HDR_SESSION_TYPE(R.string.pref_video_hdr_session_type_key),
        KEY_VIDEO_SDR_SESSION_TYPE(R.string.pref_video_sdr_session_type_key),
        KEY_VIDEO_USE_LOGICAL_ID(R.string.pref_video_use_logical_id_key),
        KEY_VIDEO_SEAMLESS_LENSES(R.string.pref_video_seamless_lenses_key),
        KEY_VIDEO_LOGICAL_ID(R.string.pref_video_logical_id_key),
        KEY_VIDEO_LOGICAL_LENSES(R.string.pref_video_logical_lenses_key),
        KEY_AUDIO_BITRATE(R.string.pref_audio_bitrate_key),
        KEY_AUDIO_STEREO(R.string.pref_audio_stereo_key),
        KEY_AUDIO_SOURCE(R.string.pref_audio_source_key),
        KEY_RAWVIDEO_DOWNSCALE_4X(R.string.pref_rawvideo_downscale_4x_key),
        KEY_RAWVIDEO_WRITE_ZIP(R.string.pref_rawvideo_write_zip_key),
        KEY_RAWVIDEO_CONTAINER(R.string.pref_rawvideo_container_key),
        KEY_RAWVIDEO_APV_P210_INPUT(R.string.pref_rawvideo_apv_p210_input_key),
        KEY_RAWVIDEO_CROP_169(R.string.pref_rawvideo_crop_169_key),
        KEY_SHOW_AF_DATA(R.string.pref_show_afdata_key),
        KEY_SHOW_HORIZON(R.string.pref_horizon),
        KEY_SAVE_RAW(R.string.pref_save_raw_key),
        KEY_SAVE_HEIC(R.string.pref_save_heic_key),
        KEY_SAVE_ULTRA_HDR(R.string.pref_save_ultra_hdr_key),
        KEY_CFA(R.string.pref_cfa_key),
        KEY_REMOSAIC(R.string.pref_remosaic_key),////TODO

        /**
         * Other Keys
         */
        KEY_HDRX(R.string.pref_hdrx_key),
        KEY_EIS_PHOTO(R.string.pref_eis_photo_key),
        KEY_ZOOM_LOCK(R.string.pref_zoom_lock_key),
        KEY_AUTO_ZOOM_SWITCH(R.string.pref_auto_zoom_switch_key),
        KEY_QUAD_BAYER(R.string.pref_quad_bayer_key),
        KEY_FPS_PREVIEW(R.string.pref_fps_preview_key),
        KEY_ULTRAHDR(R.string.pref_ultrahdr_key),
        CAMERA_ID(R.string.camera_id),
        TONEMAP(R.string.tonemap_key),
        GAMMA(R.string.gamma_key),
        CAMERA_MODE(R.string.pref_camera_mode_key),
        KEY_QUICK_MODES(R.string.pref_quick_modes_key),

        /* CameraManager 2 keys */
        CAMERAS_PREFERENCE_FILE_NAME(R.string._cameras),
        ALL_CAMERA_IDS_KEY(R.string.all_camera_ids),
        FRONT_IDS_KEY(R.string.front_camera_ids),
        BACK_IDS_KEY(R.string.back_camera_ids),
        ALL_CAMERA_LENS_KEY(R.string.all_camera_lens),
        CAMERA_COUNT_KEY(R.string.all_camera_count),

        /* SupportedDevice keys */
        DEVICES_PREFERENCE_FILE_NAME(R.string._devices),
        ALL_DEVICES_NAMES_KEY(R.string.all_devices_names),
        /**
         * Per Lens File
         */
        PER_LENS_FILE_NAME(R.string._per_lens),
        FOLDERS_LIST(R.string.pref_folders_list);
        public final String mValue;

        Key(@StringRes int stringId) {
            mValue = PhotonCamera.getStringStatic(stringId);
        }
    }
}
