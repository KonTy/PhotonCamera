package com.particlesdevs.photoncamera.ui.settings;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.MarginLayoutParams;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.transition.MaterialSharedAxis;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.app.CameraReadyMode;
import com.particlesdevs.photoncamera.app.base.BaseActivity;
import com.particlesdevs.photoncamera.pro.SupportedDevice;
import com.particlesdevs.photoncamera.settings.BackupRestoreUtil;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.settings.TunablePreferenceGenerator;
import com.particlesdevs.photoncamera.ui.settings.custompreferences.ResetPreferences;
import com.particlesdevs.photoncamera.ui.settings.custompreferences.TunablePngPreference;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.util.SecureCameraHelper;
import com.particlesdevs.photoncamera.util.log.FragmentLifeCycleMonitor;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;

import static com.particlesdevs.photoncamera.settings.PreferenceKeys.Key.ALL_DEVICES_NAMES_KEY;
import static com.particlesdevs.photoncamera.settings.PreferenceKeys.SCOPE_GLOBAL;

public class SettingsActivity extends BaseActivity implements PreferenceFragmentCompat.OnPreferenceStartScreenCallback {
    public static boolean toRestartApp;
    private static int sCameraMode = -1;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        getDelegate().setLocalNightMode(PreferenceKeys.getThemeValue());
        super.onCreate(savedInstanceState);
        // Defense-in-depth: settings are blocked while the device is locked. The
        // camera UI already hides these entry points in a secure session.
        if (SecureCameraHelper.isDeviceLocked(this)) {
            Toast.makeText(this, getString(R.string.secure_camera_settings_locked),
                    Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        setContentView(R.layout.activity_settings);

        MaterialToolbar toolbar = findViewById(R.id.settings_toolbar);
        if (toolbar != null) {
            toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        }

        // Predictive-back compatible handling: applies the restart side effect,
        // then disables and re-dispatches so FragmentManager pops its back stack.
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (toRestartApp) {
                    PhotonCamera.restartApp(SettingsActivity.this);
                }
                setEnabled(false);
                getOnBackPressedDispatcher().onBackPressed();
            }
        });

        // Get camera mode from intent
        sCameraMode = getIntent().getIntExtra("camera_mode", -1);

        // Setup window insets to handle navigation bar
        setupWindowInsets();

        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.settings_container, new SettingsFragment())
                .commit();
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentLifeCycleMonitor(), true);

        // Video modes land directly on the Video settings screen; the general
        // settings root stays one back-press away.
        CameraMode cameraMode = CameraMode.valueOf(sCameraMode);
        if (savedInstanceState == null
                && (cameraMode == CameraMode.VIDEO || cameraMode == CameraMode.RAWVIDEO)) {
            startSubScreen(SettingsRegistry.Tab.SHOOTING.key);
        }

    }
    
    private void setupWindowInsets() {
        View toolbar = findViewById(R.id.settings_toolbar);
        if (toolbar != null) {
            com.particlesdevs.photoncamera.util.SystemBarsHelper.padTopForStatusBar(toolbar);
            ViewCompat.requestApplyInsets(toolbar);
        }
        View settingsContainer = findViewById(R.id.settings_container);
        if (settingsContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(settingsContainer, (v, windowInsets) -> {
                Insets insets = windowInsets.getInsets(
                        WindowInsetsCompat.Type.navigationBars()
                                | WindowInsetsCompat.Type.displayCutout());
                int navbarBottom = insets.bottom;

                // Apply margin bottom if navigation bar is present
                MarginLayoutParams layoutParams = (MarginLayoutParams) v.getLayoutParams();
                if (layoutParams != null) {
                    layoutParams.bottomMargin = navbarBottom;
                    v.setLayoutParams(layoutParams);
                }

                // Return consumed insets to prevent default behavior
                return windowInsets;
            });

            // Request insets to be applied
            ViewCompat.requestApplyInsets(settingsContainer);
        }
    }

    @Override
    public boolean onPreferenceStartScreen(@NonNull PreferenceFragmentCompat preferenceFragmentCompat,
                                           PreferenceScreen preferenceScreen) {
        Log.d("SettingsActivity", "onPreferenceStartScreen called for key: " + preferenceScreen.getKey());

        // Note: Tunable preferences are already generated in onPreferenceTreeClick before reaching here

        startSubScreen(preferenceScreen.getKey());
        return true;
    }

    /**
     * Opens a sub-settings screen (by root key) on top of the current one and
     * adds it to the back stack, so back returns to the previous screen. Used
     * both for user navigation and to auto-open the Video settings screen in
     * video modes.
     */
    void reopenCurrentScreen() {
        FragmentManager fm = getSupportFragmentManager();
        int n = fm.getBackStackEntryCount();
        if (n == 0) return;
        String rootKey = fm.getBackStackEntryAt(n - 1).getName();
        fm.popBackStackImmediate();
        startSubScreen(rootKey);
    }

    private void startSubScreen(String rootKey) {
        SettingsFragment fragment = new SettingsFragment();
        Bundle args = new Bundle();
        args.putString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT, rootKey);
        fragment.setArguments(args);
        // M3 shared-axis transitions for sub-screen navigation (predictive-back compatible).
        fragment.setEnterTransition(new MaterialSharedAxis(MaterialSharedAxis.X, true));
        fragment.setReturnTransition(new MaterialSharedAxis(MaterialSharedAxis.X, false));
        fragment.setExitTransition(new MaterialSharedAxis(MaterialSharedAxis.X, true));
        fragment.setReenterTransition(new MaterialSharedAxis(MaterialSharedAxis.X, false));
        FragmentTransaction ft = getSupportFragmentManager().beginTransaction()
                .setReorderingAllowed(true);
        ft.replace(R.id.settings_container, fragment, rootKey);
        ft.addToBackStack(rootKey);
        ft.commit();
    }

    public static class SettingsFragment extends PreferenceFragmentCompat implements SharedPreferences.OnSharedPreferenceChangeListener, PreferenceManager.OnPreferenceTreeClickListener {
        private static final String KEY_MAIN_PARENT_SCREEN = "prefscreen";
        private Activity activity;
        private SettingsManager mSettingsManager;
        private Context mContext;
        private View mRootView;
        private SupportedDevice supportedDevice;
        private boolean tunablePreferencesGenerated = false;
        private boolean sensorConfigPreferencesGenerated = false;
        private boolean videoTunablePreferencesGenerated = false;
        private ActivityResultLauncher<String[]> lutImportLauncher;
        /** Viewfinder background mode before the current settings change. */
        private String viewfinderBackgroundBefore;
        private final SharedPreferences.OnSharedPreferenceChangeListener readyStateListener =
                (preferences, key) -> {
                    if (CameraReadyMode.KEY.equals(key) && isAdded()) refreshReadyMode();
                };

        private void refreshReadyMode() {
            androidx.preference.SwitchPreferenceCompat ready = findPreference(CameraReadyMode.KEY);
            if (ready != null) ready.setChecked(CameraReadyMode.selected(requireContext()));
        }

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.preferences, null);
            PreferenceScreen full = getPreferenceScreen();
            PreferenceScreen spare = getPreferenceManager()
                    .inflateFromResource(requireContext(), R.xml.preferences, null);
            boolean movie = sCameraMode == CameraMode.VIDEO.ordinal()
                    || sCameraMode == CameraMode.RAWVIDEO.ordinal();
            boolean advanced = getPreferenceManager().getSharedPreferences()
                    .getBoolean(SettingsRegistry.ADVANCED_KEY, false);
            SettingsLayout.apply(requireContext(), getPreferenceManager(), full, spare,
                    new SettingsRegistry.Context(sCameraMode != -1, movie,
                            PreferenceKeys.isHdrXOn(), advanced));
            if (rootKey != null) {
                Preference target = full.findPreference(rootKey);
                if (target instanceof PreferenceScreen) setPreferenceScreen((PreferenceScreen) target);
            }
        }

        @Override
        public void onCreate(@Nullable Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            activity = getActivity();
            mContext = getContext();
            mSettingsManager = Objects.requireNonNull(PhotonCamera.getInstance(activity)).getSettingsManager();
            supportedDevice = Objects.requireNonNull(PhotonCamera.getInstance(activity)).getSupportedDevice();
            Objects.requireNonNull(getPreferenceScreen().getSharedPreferences())
                    .registerOnSharedPreferenceChangeListener(this);

            // Register PNG import launcher for TunablePngPreference
            // Uses OpenDocument to show the system file picker instead of gallery
            lutImportLauncher = registerForActivityResult(
                    new ActivityResultContracts.OpenDocument(),
                    uri -> {
                        if (uri != null) {
                            String error = TunablePngPreference.handleImportResult(mContext, uri);
                            if (error != null) {
                                PhotonCamera.showToast("PNG import failed: " + error);
                            } else {
                                PhotonCamera.showToast("PNG imported successfully");
                            }
                            TunablePngPreference.refreshActivePreference();
                        }
                    }
            );
            TunablePngPreference.setImportLauncher(lutImportLauncher);
            
            // Check if we're opening the tunable submenu specifically
            String rootKey = getArguments() != null ? getArguments().getString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT) : null;
            Log.d("SettingsFragment", "onCreate with rootKey: " + rootKey);
            
            if ("pref_tunable_submenu".equals(rootKey)) {
                Log.d("SettingsFragment", "This is the tunable submenu fragment, generating preferences now");
                generateTunablePreferences();
            }

            if ("pref_sensor_config_submenu".equals(rootKey)) {
                Log.d("SettingsFragment", "This is the sensor config submenu fragment, generating preferences now");
                generateSensorConfigPreferences();
            }

            if ("pref_video_tunable_submenu".equals(rootKey)) {
                Log.d("SettingsFragment", "This is the video tunable submenu fragment, generating preferences now");
                generateVideoTunablePreferences(
                        com.particlesdevs.photoncamera.settings.VideoTunablePreferenceGenerator.SDR);
            }

            if ("pref_video_hdr_tunable_submenu".equals(rootKey)) {
                Log.d("SettingsFragment", "This is the HDR video tunable submenu fragment, generating preferences now");
                generateVideoTunablePreferences(
                        com.particlesdevs.photoncamera.settings.VideoTunablePreferenceGenerator.HDR);
            }
            
            filterPreferencesByMode();
            applySaveHeicUi();
            applyVideoUi();
            showHideHdrxSettings();
            setFramesSummary();
            setVersionDetails();
            setHdrxTitle();
            viewfinderBackgroundBefore = PreferenceKeys.getViewfinderBackground();
            androidx.preference.ListPreference lapseRes = findPreference("pref_lapse_resolution");
            if (lapseRes != null) {
                lapseRes.setOnPreferenceChangeListener((preference, value) -> {
                    String wanted = com.particlesdevs.photoncamera.capture.LapseResolution.normalize((String) value);
                    java.util.function.Predicate<String> encoderOk = r ->
                            com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport
                                    .advertisesQuickVideoFormat(
                                            com.particlesdevs.photoncamera.capture.LapseResolution.width(r),
                                            com.particlesdevs.photoncamera.capture.LapseResolution.height(r),
                                            com.particlesdevs.photoncamera.capture.LapseResolution.OUTPUT_FPS,
                                            24_000_000, PreferenceKeys.isVideoHevc(), false, true);
                    if (encoderOk.test(wanted)) return true;
                    String best = com.particlesdevs.photoncamera.capture.LapseResolution.highestSupported(encoderOk);
                    String bestLabel = com.particlesdevs.photoncamera.capture.LapseResolution.label(best);
                    new androidx.appcompat.app.AlertDialog.Builder(requireActivity())
                            .setTitle(com.particlesdevs.photoncamera.capture.LapseResolution.label(wanted) + " lapse not supported")
                            .setMessage("This phone's video encoder cannot produce "
                                    + com.particlesdevs.photoncamera.capture.LapseResolution.label(wanted)
                                    + " here. Switch Lapse resolution to " + bestLabel + "?")
                            .setPositiveButton("Yes", (d, w) -> lapseRes.setValue(best))
                            .setNegativeButton("No", null)
                            .show();
                    return false;
                });
            }
            Preference capProbe = findPreference("pref_capability_probe");
            if (capProbe != null) {
                capProbe.setOnPreferenceClickListener(preference -> {
                    CapabilityProbeDialog.show(requireActivity());
                    return true;
                });
            }
            Preference lapseList = findPreference("pref_lapse_list");
            if (lapseList != null) {
                lapseList.setOnPreferenceClickListener(preference -> {
                    LapseProcessingDialog.show(requireActivity());
                    return true;
                });
                if (requireActivity().getIntent().getBooleanExtra("open_lapse_list", false)) {
                    requireActivity().getIntent().removeExtra("open_lapse_list");
                    LapseProcessingDialog.show(requireActivity());
                }
            }
            Preference processNow = findPreference("pref_lapse_process_now");
            if (processNow != null) {
                int waiting = com.particlesdevs.photoncamera.app.LapseRenderService.pendingCount(mContext);
                processNow.setTitle(waiting == 0 ? "Process saved lapses now"
                        : "Process saved lapses now (" + waiting + " waiting)");
                processNow.setOnPreferenceClickListener(preference -> {
                    int count = com.particlesdevs.photoncamera.app.LapseRenderService.pendingCount(mContext);
                    android.widget.Toast.makeText(mContext, count == 0
                            ? "No saved lapses. Sources appear in DCIM/Camera as HYPERLAPSE_SOURCE_*"
                            : "Processing " + count + " saved lapse(s) in the background",
                            android.widget.Toast.LENGTH_LONG).show();
                    if (count > 0) com.particlesdevs.photoncamera.app.LapseRenderService.start(mContext);
                    return true;
                });
            }
            androidx.preference.SwitchPreferenceCompat ready = findPreference(CameraReadyMode.KEY);
            if (ready != null) {
                ready.setChecked(CameraReadyMode.selected(mContext));
                ready.setOnPreferenceChangeListener((preference, value) -> {
                    if (Boolean.TRUE.equals(value)) CameraReadyMode.enable(requireActivity());
                    else CameraReadyMode.disable(mContext);
                    ready.setChecked(CameraReadyMode.selected(mContext));
                    return false;
                });
            }
            setTelegramPref();
            setGithubPref();
            setBackupPref();
            setRestorePref();
            setSupportedDevices();
            setProTitle();
            setThisDevice();
            setFetchConfigurationsPref();
        }
        
        private void generateTunablePreferences() {
            // Only generate once per fragment instance
            if (tunablePreferencesGenerated) {
                Log.d("SettingsActivity", "Tunable preferences already generated, skipping");
                return;
            }
            tunablePreferencesGenerated = true;
            Log.d("SettingsActivity", "=== generateTunablePreferences called ===");
            Log.d("SettingsActivity", "Context: " + (mContext != null ? "OK" : "NULL"));
            Log.d("SettingsActivity", "PreferenceScreen: " + (getPreferenceScreen() != null ? "OK" : "NULL"));
            
            try {
                // Ensure tunable classes are registered
                com.particlesdevs.photoncamera.settings.TunableSettingsManager.ensureTunableClassesRegistered();
                
                // Register with TunablePreferenceGenerator for UI generation
                for (Class<?> clazz : com.particlesdevs.photoncamera.settings.TunableRegistry.TUNABLE_CLASSES) {
                    TunablePreferenceGenerator.registerTunableClass(clazz);
                }
                
                Log.d("SettingsActivity", "Registered classes, now generating preferences...");
                
                PreferenceScreen screen = getPreferenceScreen();
                Log.d("SettingsActivity", "Target PreferenceScreen: " + screen.getKey() + " (count before: " + screen.getPreferenceCount() + ")");
                
                // Generate preferences and add to screen
                TunablePreferenceGenerator.generatePreferences(mContext, screen);
                
                Log.d("SettingsActivity", "Generated preferences (count after: " + screen.getPreferenceCount() + ")");
                
                // Add reset button for tunable preferences
                addTunableResetButton();
                
                Log.d("SettingsActivity", "=== generateTunablePreferences completed (final count: " + screen.getPreferenceCount() + ") ===");
            } catch (Exception e) {
                Log.e("SettingsActivity", "ERROR in generateTunablePreferences", e);
                e.printStackTrace();
            }
        }
        
        private void generateSensorConfigPreferences() {
            // Only generate once per fragment instance
            if (sensorConfigPreferencesGenerated) {
                Log.d("SettingsActivity", "Sensor config preferences already generated, skipping");
                return;
            }
            sensorConfigPreferencesGenerated = true;
            Log.d("SettingsActivity", "=== generateSensorConfigPreferences called ===");
            Log.d("SettingsActivity", "Context: " + (mContext != null ? "OK" : "NULL"));
            Log.d("SettingsActivity", "PreferenceScreen: " + (getPreferenceScreen() != null ? "OK" : "NULL"));

            try {
                PreferenceScreen screen = getPreferenceScreen();
                if (screen == null) {
                    Log.w("SettingsActivity", "PreferenceScreen is null, cannot generate sensor config preferences");
                    return;
                }
                Log.d("SettingsActivity", "Target PreferenceScreen: " + screen.getKey() + " (count before: " + screen.getPreferenceCount() + ")");

                com.particlesdevs.photoncamera.settings.SensorConfigPreferenceGenerator.generatePreferences(mContext, screen);

                Log.d("SettingsActivity", "Generated sensor config preferences (count after: " + screen.getPreferenceCount() + ")");
                addSensorConfigResetButton();
                Log.d("SettingsActivity", "=== generateSensorConfigPreferences completed (final count: " + screen.getPreferenceCount() + ") ===");
            } catch (Exception e) {
                Log.e("SettingsActivity", "ERROR in generateSensorConfigPreferences", e);
                e.printStackTrace();
            }
        }

        private void generateVideoTunablePreferences(
                com.particlesdevs.photoncamera.settings.VideoTunablePreferenceGenerator.Config config) {
            // Only generate once per fragment instance
            if (videoTunablePreferencesGenerated) {
                Log.d("SettingsActivity", "Video tunable preferences already generated, skipping");
                return;
            }
            videoTunablePreferencesGenerated = true;
            try {
                PreferenceScreen screen = getPreferenceScreen();
                if (screen == null) {
                    Log.w("SettingsActivity", "PreferenceScreen is null, cannot generate video tunable preferences");
                    return;
                }
                com.particlesdevs.photoncamera.settings.VideoTunablePreferenceGenerator.generatePreferences(mContext, screen, config);
            } catch (Exception e) {
                Log.e("SettingsActivity", "ERROR in generateVideoTunablePreferences", e);
                e.printStackTrace();
            }
        }

        private void addSensorConfigResetButton() {
            try {
                PreferenceScreen submenu = getPreferenceScreen();
                if (submenu == null) {
                    Log.w("SettingsActivity", "PreferenceScreen is null, cannot add sensor config reset button");
                    return;
                }

                Preference resetButton = new Preference(mContext);
                resetButton.setKey("pref_reset_sensor_config_settings");
                resetButton.setTitle("Reset All to Defaults");
                resetButton.setSummary("Reset all sensor configuration parameters to their default values");
                resetButton.setIcon(android.R.drawable.ic_menu_revert);
                resetButton.setOrder(9999); // Force to the end

                resetButton.setOnPreferenceClickListener(preference -> {
                    SharedPreferences prefs = mSettingsManager.getDefaultPreferences();
                    SharedPreferences.Editor editor = prefs.edit();
                    int resetCount = 0;
                    String videoKey = "pref_sensorconfig_"
                            + com.particlesdevs.photoncamera.settings.TunableKeyManager.VIDEO_TUNABLE_ID
                            + "_tunablekeys";
                    String videoHdrKey = "pref_sensorconfig_"
                            + com.particlesdevs.photoncamera.settings.TunableKeyManager.VIDEO_HDR_TUNABLE_ID
                            + "_tunablekeys";
                    for (String key : prefs.getAll().keySet()) {
                        if (key != null && key.startsWith("pref_sensorconfig_")
                                && !key.equals(videoKey) && !key.equals(videoHdrKey)) {
                            editor.remove(key);
                            resetCount++;
                        }
                    }
                    editor.apply();
                    if (getActivity() != null) {
                        getActivity().recreate();
                    }
                    PhotonCamera.showToast("Sensor config settings reset to defaults (" + resetCount + ")");
                    return true;
                });

                submenu.addPreference(resetButton);
                Log.d("SettingsActivity", "Added sensor config reset button (preferenceCount after: " + submenu.getPreferenceCount() + ")");
            } catch (Exception e) {
                Log.e("SettingsActivity", "Error adding sensor config reset button", e);
            }
        }

        private void addTunableResetButton() {
            try {
                // When we're inside the tunable submenu fragment, getPreferenceScreen() IS the tunable submenu
                androidx.preference.PreferenceScreen tunableSubmenu = getPreferenceScreen();
                
                if (tunableSubmenu != null) {
                    Log.d("SettingsActivity", "Adding reset button to tunable submenu (preferenceCount before: " + tunableSubmenu.getPreferenceCount() + ")");
                    
                    // Create reset button preference
                    androidx.preference.Preference resetButton = new androidx.preference.Preference(mContext);
                    resetButton.setKey("pref_reset_tunable_settings");
                    resetButton.setTitle("Reset All to Defaults");
                    resetButton.setSummary("Reset all tunable parameters to their default values");
                    resetButton.setIcon(android.R.drawable.ic_menu_revert);
                    resetButton.setOrder(9999); // Force to the end
                    
                    resetButton.setOnPreferenceClickListener(preference -> {
                        // Reset all tunable settings
                        com.particlesdevs.photoncamera.settings.TunableSettingsManager.resetAllToDefaults(mContext);
                        
                        // Restart the settings activity to refresh UI
                        if (getActivity() != null) {
                            getActivity().recreate();
                        }
                        
                        com.particlesdevs.photoncamera.app.PhotonCamera.showToast("Tunable settings reset to defaults");
                        return true;
                    });
                    
                    tunableSubmenu.addPreference(resetButton);
                    Log.d("SettingsActivity", "Added reset button (preferenceCount after: " + tunableSubmenu.getPreferenceCount() + ")");
                } else {
                    Log.w("SettingsActivity", "PreferenceScreen is null, cannot add reset button");
                }
            } catch (Exception e) {
                Log.e("SettingsActivity", "Error adding reset button", e);
            }
        }

        /**
         * No-op retained for history: settings groups used to be hidden per
         * camera mode. All groups are always shown now; the Video settings
         * live in their own shortcut screen.
         */
        private void filterPreferencesByMode() {
        }

        private void showHideHdrxSettings() {
            // HDR+ / JPEG processing groups are placed by SettingsRegistry.Proc.
        }

        /**
         * Applies the Save HEIC toggle to the settings UI: the "Save" list
         * shows its JPEG or HEIC entries depending on the toggle. On devices
         * without HEIC encode (API &lt;28 or no HEVC encoder) the toggle is
         * hidden entirely and forced off.
         */
        private void applySaveHeicUi() {
            try {
                boolean supported = com.particlesdevs.photoncamera.processing.encoder.HeicSupport.isHeicEncodeSupported();
                Preference heicPref = findPreference(
                        mContext.getString(R.string.pref_save_heic_key));
                if (heicPref != null) {
                    heicPref.setVisible(supported);
                    if (!supported) {
                        PreferenceKeys.setHeicSave(false);
                    }
                }
                androidx.preference.ListPreference savePref = findPreference(
                        mContext.getString(R.string.pref_save_raw_key));
                if (savePref != null) {
                    boolean heic = supported && PreferenceKeys.isHeicSave();
                    savePref.setEntries(heic
                            ? R.array.raw_mode_entries_heic
                            : R.array.raw_mode_entries);
                }
            } catch (Exception e) {
                Log.e("SettingsFragment", "applySaveHeicUi failed", e);
            }
        }

        /**
         * Applies capability gating and dependency visibility for the Video
         * Settings category:
         * <ul>
         *   <li>Save storage (HEVC) disabled with a reason when no HEVC
         *       video encoder exists; forced off.</li>
         *   <li>HDR video shown only when Save storage is on; disabled with
         *       a reason when no 10-bit Main10 encoder exists; forced off.</li>
         *   <li>HDR Transfer shown only when Save storage and HDR are on.</li>
         *   <li>HDR tunable keys entry shown only when HDR is on.</li>
         *   <li>HDR session type entry shown only when HDR is on.</li>
         *   <li>Logical id entry shown only when the logical-id switch is on;
         *       the switch is forced off when the id is not logical.</li>
         * </ul>
         */
        private void bindLabChoice(String key, String current, boolean visible, boolean fps) {
            androidx.preference.ListPreference field = findPreference(key);
            if (field == null) return;
            VideoProfile profile = VideoProfile.current();
            java.util.List<Integer> steps = fps ? new java.util.ArrayList<>(profile.labRates()) : profile.labBitrates();
            if (fps) steps.removeIf(rate -> !com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.offered(rate));
            String[] values = new String[steps.size() + 1];
            String[] labels = new String[values.length];
            for (int i = 0; i < steps.size(); i++) {
                values[i] = steps.get(i).toString();
                labels[i] = values[i] + (fps ? " fps requested" : " Mbit/s requested");
            }
            values[steps.size()] = "custom";
            labels[steps.size()] = mContext.getString(fps ? R.string.video_custom_fps : R.string.video_custom_bitrate);
            field.setEntries(labels);
            field.setEntryValues(values);
            field.setVisible(visible);
            field.setValue(field.findIndexOfValue(current) >= 0 ? current : "custom");
            field.setSummary(current + (fps ? " fps requested" : " Mbit/s requested"));
            field.setOnPreferenceChangeListener((preference, value) -> {
                if ("custom".equals(value)) return false;
                try {
                    new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                            PreferenceKeys.getVideoResolution(),
                            fps ? value.toString() : PreferenceKeys.getVideoLabFps(),
                            fps ? PreferenceKeys.getVideoLabBitrate() : value.toString(),
                            PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc(),
                            PreferenceKeys.isVideoLabRecordOnlyHdr(), PreferenceKeys.isVideoLabSlowMotion(),
                            PreferenceKeys.isVideoLabRegularSlowMotion());
                    mSettingsManager.set(SettingsManager.SCOPE_GLOBAL, fps
                            ? PreferenceKeys.Key.KEY_VIDEO_LAB_FPS
                            : PreferenceKeys.Key.KEY_VIDEO_BITRATE, value.toString());
                    return true;
                } catch (IllegalArgumentException e) {
                    PhotonCamera.showToast(e.getMessage());
                    return false;
                }
            });
        }

        private void applyVideoUi() {
            try {
                boolean lab = PreferenceKeys.isVideoLab();
                androidx.preference.SwitchPreferenceCompat labSwitch =
                        findPreference(mContext.getString(R.string.pref_video_lab_key));
                if (labSwitch != null) labSwitch.setChecked(lab);
                androidx.preference.SwitchPreferenceCompat hevcSwitch =
                        findPreference(mContext.getString(R.string.pref_video_hevc_key));
                if (hevcSwitch != null) hevcSwitch.setChecked(PreferenceKeys.isVideoHevc());
                androidx.preference.SwitchPreferenceCompat recordOnlySwitch =
                        findPreference(mContext.getString(R.string.pref_video_lab_record_only_hdr_key));
                if (recordOnlySwitch != null) {
                    recordOnlySwitch.setVisible(lab && !PreferenceKeys.isVideoLabSlowMotion());
                    recordOnlySwitch.setChecked(PreferenceKeys.isVideoLabRecordOnlyHdr());
                }
                androidx.preference.ListPreference preset = findPreference("pref_video_lab_preset");
                if (preset != null) {
                    CharSequence[] values = preset.getEntryValues();
                    CharSequence[] labels = preset.getEntries();
                    if (values != null && labels != null) {
                        java.util.List<CharSequence> safe = new java.util.ArrayList<>();
                        java.util.List<CharSequence> names = new java.util.ArrayList<>();
                        for (int i = 0; i < values.length; i++) {
                            String[] parts = values[i].toString().split("\\|");
                            if (parts.length > 1 && !com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport
                                    .offered(Integer.parseInt(parts[1]))) continue;
                            safe.add(values[i]);
                            names.add(labels[i]);
                        }
                        preset.setEntryValues(safe.toArray(new CharSequence[0]));
                        preset.setEntries(names.toArray(new CharSequence[0]));
                    }
                    String current = PreferenceKeys.getVideoLabPresetValue();
                    preset.setValue(preset.findIndexOfValue(current) >= 0 ? current : "custom");
                    preset.setSummary(preset.getEntry() + "\n"
                            + mContext.getString(PreferenceKeys.isVideoLabSlowMotion()
                                    ? R.string.video_lab_slow_motion_detail : R.string.video_lab_preset_summary));
                    preset.setOnPreferenceChangeListener((preference, value) -> {
                        if ("custom".equals(value)) return false;
                        try {
                            PreferenceKeys.applyVideoLabPreset(value.toString());
                            applyVideoUi();
                            return true;
                        } catch (IllegalArgumentException e) {
                            PhotonCamera.showToast(e.getMessage());
                            return false;
                        }
                    });
                }
                bindLabChoice("pref_video_lab_fps_common", PreferenceKeys.getVideoLabFps(), lab, true);
                bindLabChoice("pref_video_lab_bitrate_common", PreferenceKeys.getVideoLabBitrate(), lab, false);
                for (int id : new int[]{R.string.pref_video_lab_bitrate_key,
                        R.string.pref_video_lab_fps_key, R.string.pref_video_lab_color_key}) {
                    Preference field = findPreference(mContext.getString(id));
                    if (field != null) field.setVisible(lab);
                }
                Preference bitratePref = findPreference(mContext.getString(R.string.pref_video_bitrate_key));
                if (bitratePref != null) bitratePref.setVisible(!lab);
                androidx.preference.EditTextPreference labBitrate =
                        findPreference(mContext.getString(R.string.pref_video_lab_bitrate_key));
                if (labBitrate != null) {
                    // Display only: persisting the resolved Mbps would overwrite an Auto bitrate.
                    labBitrate.setPersistent(false);
                    labBitrate.setText(PreferenceKeys.getVideoLabBitrate());
                    labBitrate.setOnBindEditTextListener(edit -> edit.setInputType(
                            android.text.InputType.TYPE_CLASS_NUMBER));
                    labBitrate.setSummary(PreferenceKeys.getVideoLabBitrate() + " Mbit/s\n"
                            + mContext.getString(R.string.video_lab_bitrate_summary));
                    labBitrate.setOnPreferenceChangeListener((preference, value) -> {
                        try {
                            new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                                    PreferenceKeys.getVideoResolution(), PreferenceKeys.getVideoLabFps(),
                                    value.toString(), PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc(),
                                    PreferenceKeys.isVideoLabRecordOnlyHdr(), PreferenceKeys.isVideoLabSlowMotion(),
                                    PreferenceKeys.isVideoLabRegularSlowMotion());
                            return true;
                        } catch (IllegalArgumentException e) {
                            PhotonCamera.showToast(e.getMessage());
                            return false;
                        }
                    });
                }
                androidx.preference.EditTextPreference labFps =
                        findPreference(mContext.getString(R.string.pref_video_lab_fps_key));
                if (labFps != null) {
                    labFps.setText(PreferenceKeys.getVideoLabFps());
                    labFps.setOnBindEditTextListener(edit -> edit.setInputType(
                            android.text.InputType.TYPE_CLASS_NUMBER));
                    labFps.setSummary(PreferenceKeys.getVideoLabFps() + " fps requested\n"
                            + mContext.getString(R.string.video_lab_fps_summary));
                    labFps.setOnPreferenceChangeListener((preference, value) -> {
                        try {
                            new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                                    PreferenceKeys.getVideoResolution(), value.toString(),
                                    PreferenceKeys.getVideoLabBitrate(), PreferenceKeys.getVideoLabColor(),
                                    PreferenceKeys.isVideoHevc(), PreferenceKeys.isVideoLabRecordOnlyHdr(),
                                    PreferenceKeys.isVideoLabSlowMotion(), PreferenceKeys.isVideoLabRegularSlowMotion());
                            return true;
                        } catch (IllegalArgumentException e) {
                            PhotonCamera.showToast(e.getMessage());
                            return false;
                        }
                    });
                }
                androidx.preference.ListPreference labColor =
                        findPreference(mContext.getString(R.string.pref_video_lab_color_key));
                if (labColor != null) {
                    labColor.setValue(PreferenceKeys.getVideoLabColor());
                    labColor.setSummaryProvider(
                            new Preference.SummaryProvider<androidx.preference.ListPreference>() {
                        @Override public CharSequence provideSummary(androidx.preference.ListPreference field) {
                            return field.getEntry() + "\n"
                                    + mContext.getString(R.string.video_lab_color_summary);
                        }
                    });
                }
                androidx.preference.ListPreference resolution = findPreference(
                        mContext.getString(R.string.pref_video_resolution_key));
                if (resolution != null) {
                    VideoProfile profile = VideoProfile.current();
                    java.util.List<String> sizes = new java.util.ArrayList<>(profile.sizes());
                    int index = sizes.indexOf(VideoCodecSupport.EIGHT_K_OUTPUT);
                    if (index >= 0) sizes.add(index + 1, VideoCodecSupport.FORCED_EIGHT_K_OUTPUT);
                    for (String size : profile.labSizes()) if (!sizes.contains(size)) sizes.add(size);
                    String[] labels = sizes.toArray(new String[0]);
                    if (index >= 0) {
                        labels[index] = mContext.getString(R.string.video_res_8k_output);
                        labels[index + 1] = mContext.getString(R.string.video_res_8k_forced_output);
                    }
                    resolution.setEntries(labels);
                    resolution.setEntryValues(sizes.toArray(new String[0]));
                    resolution.setValue(PreferenceKeys.getVideoResolution());
                    resolution.setSummaryProvider(
                            new Preference.SummaryProvider<androidx.preference.ListPreference>() {
                        @Override
                        public CharSequence provideSummary(androidx.preference.ListPreference preference) {
                            if (lab) {
                                return preference.getEntry() + "\n"
                                        + mContext.getString(R.string.video_lab_resolution_summary);
                            }
                            if (com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport
                                    .FORCED_EIGHT_K_OUTPUT.equals(preference.getValue())) {
                                return preference.getEntry() + "\n"
                                        + mContext.getString(R.string.video_8k_forced_summary);
                            }
                            return com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport
                                    .EIGHT_K_OUTPUT.equals(preference.getValue())
                                    ? preference.getEntry() + "\n"
                                            + mContext.getString(R.string.video_8k_output_summary)
                                    : preference.getEntry();
                        }
                    });
                }
                boolean hasHevc = com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.hasHevcEncoder();
                boolean hasHdr = com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isHdrVideoSupported();
                boolean hevcOn = hasHevc && PreferenceKeys.isVideoHevc();
                boolean hdrOn = hevcOn && hasHdr && PreferenceKeys.isVideoHdr();
                boolean eightK = lab || com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport
                        .isEightKOutput(PreferenceKeys.getVideoResolution());

                Preference hevcPref = findPreference(mContext.getString(R.string.pref_video_hevc_key));
                if (hevcPref != null) {
                    if (!hasHevc) {
                        hevcPref.setEnabled(false);
                        hevcPref.setSummary(mContext.getString(eightK
                                ? R.string.video_8k_hevc_unsupported : R.string.video_hevc_unsupported));
                        if (!eightK && PreferenceKeys.isVideoHevc()) PreferenceKeys.setVideoHevc(false);
                        hevcOn = false;
                    } else {
                        hevcPref.setEnabled(true);
                        hevcPref.setSummary(mContext.getString(R.string.video_save_storage_summary));
                    }
                }
                Preference hdrPref = findPreference(mContext.getString(R.string.pref_video_hdr_key));
                if (hdrPref != null) {
                    hdrPref.setVisible(hevcOn && !lab);
                    if (!hevcOn) {
                        if (!eightK && PreferenceKeys.isVideoHdr()) PreferenceKeys.setVideoHdr(false);
                        hdrOn = false;
                    } else if (!hasHdr) {
                        hdrPref.setEnabled(eightK && PreferenceKeys.isVideoHdr());
                        hdrPref.setSummary(mContext.getString(R.string.video_hdr_unsupported));
                        if (!eightK && PreferenceKeys.isVideoHdr()) PreferenceKeys.setVideoHdr(false);
                        hdrOn = false;
                    } else {
                        hdrPref.setEnabled(true);
                        hdrPref.setSummary(mContext.getString(R.string.video_hdr_summary));
                    }
                }
                Preference transferPref = findPreference(mContext.getString(R.string.pref_video_hdr_transfer_key));
                if (transferPref != null) {
                    transferPref.setVisible(hdrOn && !lab);
                }
                Preference colorRangePref = findPreference(mContext.getString(R.string.pref_video_color_range_key));
                if (colorRangePref != null) {
                    colorRangePref.setVisible(hdrOn && !lab);
                }
                Preference hdrTunablePref = findPreference("pref_video_hdr_tunable_submenu");
                if (hdrTunablePref != null) {
                    hdrTunablePref.setVisible(lab
                            ? !"sdr8".equals(PreferenceKeys.getVideoLabColor())
                                    && !"sdr10".equals(PreferenceKeys.getVideoLabColor())
                            : hdrOn);
                }
                androidx.preference.EditTextPreference hdrSessionPref =
                        findPreference(mContext.getString(R.string.pref_video_hdr_session_type_key));
                if (hdrSessionPref != null) {
                    hdrSessionPref.setText(PreferenceKeys.getVideoHdrSessionType());
                    hdrSessionPref.setVisible(lab
                            ? "hlg10".equals(PreferenceKeys.getVideoLabColor())
                                    || "hdr10".equals(PreferenceKeys.getVideoLabColor())
                            : hdrOn);
                }
                androidx.preference.EditTextPreference sdrSessionPref =
                        findPreference(mContext.getString(R.string.pref_video_sdr_session_type_key));
                if (sdrSessionPref != null) sdrSessionPref.setText(PreferenceKeys.getVideoSdrSessionType());
                boolean useLogicalOn = PreferenceKeys.isVideoSeamlessLenses();
                if (!eightK && useLogicalOn
                        && !isLogicalCameraId(mContext, PreferenceKeys.getVideoLogicalId())) {
                    PreferenceKeys.setVideoSeamlessLenses(false);
                    useLogicalOn = false;
                    PhotonCamera.showToast(mContext.getString(R.string.video_logical_id_unsupported));
                }
                Preference logicalIdPref = findPreference(mContext.getString(R.string.pref_video_logical_id_key));
                if (logicalIdPref != null) {
                    logicalIdPref.setVisible(useLogicalOn);
                }
                Preference logicalLensesPref = findPreference(mContext.getString(R.string.pref_video_logical_lenses_key));
                if (logicalLensesPref != null) {
                    logicalLensesPref.setVisible(useLogicalOn);
                }
            } catch (Exception e) {
                Log.e("SettingsFragment", "applyVideoUi failed", e);
            }
        }

        /**
         * True when {@code id} names a logical camera (one with physical
         * members) on this device. Guards the video logical-id toggle.
         */
        private boolean isLogicalCameraId(Context context, String id) {
            if (context == null || id == null || id.isEmpty()) return false;
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) return false;
            try {
                android.hardware.camera2.CameraManager manager =
                        (android.hardware.camera2.CameraManager)
                                context.getSystemService(Context.CAMERA_SERVICE);
                if (manager == null) return false;
                android.hardware.camera2.CameraCharacteristics chars =
                        manager.getCameraCharacteristics(id.trim());
                return chars != null && !chars.getPhysicalCameraIds().isEmpty();
            } catch (Exception e) {
                return false;
            }
        }

        @NonNull
        @Override
        public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
            if (container != null) container.removeAllViews();
            return super.onCreateView(inflater, container, savedInstanceState);
        }

        @Override
        public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            mRootView = view;
            setupToolbar();
        }

        private void setupToolbar() {
            if (activity != null) {
                Toolbar toolbar = activity.findViewById(R.id.settings_toolbar);
                if (toolbar != null) {
                    CharSequence title = getPreferenceScreen().getTitle();
                    // Default to "Settings" if title is null
                    if (title == null || title.toString().isEmpty()) {
                        title = "Settings";
                    }
                    toolbar.setTitle(title);
                }
            }
        }
        
        @Override
        public void onResume() {
            super.onResume();
            CameraReadyMode.preferences(requireContext())
                    .registerOnSharedPreferenceChangeListener(readyStateListener);
            refreshReadyMode();
            // Update toolbar title when fragment resumes (e.g., after navigating back)
            setupToolbar();
        }

        @Override public void onPause() {
            CameraReadyMode.preferences(requireContext())
                    .unregisterOnSharedPreferenceChangeListener(readyStateListener);
            super.onPause();
        }


        @Override
        public void onDestroy() {
            super.onDestroy();
            SharedPreferences prefs = getPreferenceManager().getSharedPreferences();
            if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(this);
            getParentFragmentManager().beginTransaction().remove(SettingsFragment.this).commitAllowingStateLoss();
        }

        private void setTelegramPref() {
            activity.runOnUiThread(()-> {
                Preference myPref = findPreference(PreferenceKeys.Key.KEY_TELEGRAM.mValue);
                if (myPref != null)
                    myPref.setOnPreferenceClickListener(preference -> {
                        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/photon_camera_channel"));
                        startActivity(browserIntent);
                        return true;
                    });
            });
        }

        private void setGithubPref() {
            activity.runOnUiThread(()-> {
            Preference github = findPreference(PreferenceKeys.Key.KEY_CONTRIBUTORS.mValue);
            if (github != null)
                github.setOnPreferenceClickListener(preference -> {
                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/eszdman/PhotonCamera"));
                    startActivity(browserIntent);
                    return true;
                });
            });
        }

        private void setRestorePref() {
                activity.runOnUiThread(()-> {
            Preference restorePref = findPreference(mContext.getString(R.string.pref_restore_preferences_key));
            if (restorePref != null) {
                restorePref.setSummary(mContext.getString(R.string.restore_summary_json));
                restorePref.setOnPreferenceChangeListener((preference, newValue) -> {
                    String restoreResult = BackupRestoreUtil.restorePreferences(mContext, newValue.toString());
                    Snackbar.make(mRootView, restoreResult, Snackbar.LENGTH_LONG).show();
                    return true;
                });
            }
          });
        }

        private void setBackupPref() {
            activity.runOnUiThread(()-> {
                Preference backupPref = findPreference(mContext.getString(R.string.pref_backup_preferences_key));
                if (backupPref != null) {
                    backupPref.setSummary(mContext.getString(R.string.backup_summary_json));
                    backupPref.setOnPreferenceChangeListener((preference, newValue) -> {
                        String backupResult = BackupRestoreUtil.backupSettings(mContext, newValue.toString());
                        Snackbar.make(mRootView, backupResult, Snackbar.LENGTH_LONG).show();
                        return true;
                    });
                }
           });
        }
        private void setSupportedDevices() {
            activity.runOnUiThread(()-> {
                Preference preference = findPreference(PreferenceKeys.Key.ALL_DEVICES_NAMES_KEY.mValue);
                if (preference != null) {
                    preference.setSummary((mSettingsManager.getStringSet(PreferenceKeys.Key.DEVICES_PREFERENCE_FILE_NAME.mValue,
                            ALL_DEVICES_NAMES_KEY, Collections.singleton(mContext.getString(R.string.list_not_loaded)))
                            .stream().sorted().map(s -> s + "\n").reduce("\n", String::concat)));
                }
           });
        }

        private void setProTitle() {
            activity.runOnUiThread(()-> {
                    Preference preference = findPreference(mContext.getString(R.string.pref_about_key));
                    if (preference != null && supportedDevice.isSupportedDevice()) {
                        preference.setTitle(R.string.device_support);
                    }
            });
        }

        private void setThisDevice() {
            Preference preference = findPreference(mContext.getString(R.string.pref_this_device_key));
            if (preference != null) {
                preference.setSummary(mContext.getString(R.string.this_device, SupportedDevice.THIS_DEVICE));
            }
        }

        private void setFetchConfigurationsPref() {
            Preference fetchPref = findPreference(mContext.getString(R.string.pref_fetch_configurations_key));
            if (fetchPref != null) {
                fetchPref.setOnPreferenceClickListener(preference -> {
                    preference.setSummary(mContext.getString(R.string.fetch_configurations_summary) + " (fetching…)");
                    new Thread(() -> {
                        supportedDevice.fetchFromNetwork();
                    if (activity != null) {
                        activity.runOnUiThread(() -> {
                            preference.setSummary(mContext.getString(R.string.fetch_configurations_summary));
                            com.google.android.material.snackbar.Snackbar.make(
                                    activity.findViewById(android.R.id.content),
                                    "Device configurations updated. Restart to apply camera changes.",
                                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG
                            ).show();
                        });
                    }
                    }).start();
                    return true;
                });
            }
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
            // Guard against null key (can happen during preference restore)
            if (key == null) {
                return;
            }
            
            Log.d("SettingsFragment", "onSharedPreferenceChanged: key=" + key);
            
            if (key.equals(PreferenceKeys.Key.KEY_SAVE_PER_LENS_SETTINGS.mValue)) {
                setHdrxTitle();
                if (PreferenceKeys.isPerLensSettingsOn()) {
                    PreferenceKeys.loadSettingsForCamera(PreferenceKeys.getCameraID());
                    restartActivity();
                }
            }
            if (key.equals(SettingsRegistry.ADVANCED_KEY) && isResumed()) {
                if (activity instanceof SettingsActivity && getView() != null) {
                    SettingsActivity host = (SettingsActivity) activity;
                    getView().post(host::reopenCurrentScreen);
                } else {
                    restartActivity();
                }
            }
            if (key.equalsIgnoreCase(PreferenceKeys.Key.KEY_THEME.mValue)) {
                restartActivity();
            }
            if (key.equalsIgnoreCase(PreferenceKeys.Key.KEY_THEME_ACCENT.mValue)) {
                restartActivity();
                toRestartApp = true;
            }
            if (key.equalsIgnoreCase(PreferenceKeys.Key.KEY_VIEWFINDER_BACKGROUND.mValue)) {
                // Only the gradient lives in the activity theme and needs an app
                // restart; the blurred edges apply when the camera resumes.
                String mode = PreferenceKeys.getViewfinderBackground();
                if (PreferenceKeys.VIEWFINDER_BACKGROUND_GRADIENT.equals(mode)
                        || PreferenceKeys.VIEWFINDER_BACKGROUND_GRADIENT.equals(viewfinderBackgroundBefore)) {
                    toRestartApp = true;
                }
                viewfinderBackgroundBefore = mode;
            }
            if (key.equalsIgnoreCase(PreferenceKeys.Key.KEY_FRAME_COUNT.mValue)) {
                setFramesSummary();
            }
            if (key.equals(PreferenceKeys.Key.KEY_SAVE_HEIC.mValue)) {
                applySaveHeicUi();
            }
            if (key.equals(PreferenceKeys.Key.KEY_VIDEO_HEVC.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LAB.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_BITRATE.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LAB_FPS.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_HDR_SESSION_TYPE.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_SDR_SESSION_TYPE.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LAB_COLOR.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_RESOLUTION.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_HDR.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_SEAMLESS_LENSES.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LOGICAL_ID.mValue)
                    || key.equals(PreferenceKeys.Key.KEY_VIDEO_LOGICAL_LENSES.mValue)) {
                applyVideoUi();
            }
            if (key.equalsIgnoreCase(PreferenceKeys.Key.KEY_HIDE_GALLERY_ICON.mValue)) {
                Log.d("SettingsFragment", "Hide gallery icon changed, expected key: " + PreferenceKeys.Key.KEY_HIDE_GALLERY_ICON.mValue);
                try {
                    boolean hideIcon = mSettingsManager.getBoolean(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_HIDE_GALLERY_ICON);
                    Log.d("SettingsFragment", "Hide gallery icon value: " + hideIcon);
                    toggleGalleryIconVisibility(hideIcon);
                } catch (Exception e) {
                    Log.e("SettingsFragment", "Error toggling gallery icon: " + e.getMessage());
                    e.printStackTrace();
                }
            }
        }

        private void setHdrxTitle() {
            Preference p = findPreference(SettingsRegistry.group("image_quality").preferenceKey());
            if (p != null) {
                p.setTitle(SettingsRegistry.groupTitle("image_quality",
                        PreferenceKeys.isPerLensSettingsOn(), String.valueOf(PreferenceKeys.getCameraID())));
            }
        }

        private void setFramesSummary() {
            Preference frameCountPreference = findPreference(PreferenceKeys.Key.KEY_FRAME_COUNT.mValue);
            if (frameCountPreference != null) {
                if (mSettingsManager.getInteger(PreferenceKeys.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_FRAME_COUNT) == 1) {
                    frameCountPreference.setSummary(mContext.getString(R.string.unprocessed_raw));
                } else {
                    frameCountPreference.setSummary(mContext.getString(R.string.frame_count_summary));
                }
            }
        }

        private void toggleGalleryIconVisibility(boolean hideIcon) {
            try {
                // Get the ComponentName for the activity-alias using explicit package name
                String packageName = mContext.getPackageName();
                ComponentName galleryLauncher = new ComponentName(
                        packageName,
                        packageName + ".gallery.ui.GalleryActivityLauncher"
                );
                
                // Get the package manager
                PackageManager pm = mContext.getPackageManager();
                
                // Set the component enabled state based on hideIcon preference
                // If hideIcon is true, disable the launcher icon; otherwise enable it
                int newState = hideIcon ? 
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED : 
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
                
                Log.d("SettingsFragment", "Toggling gallery icon visibility:");
                Log.d("SettingsFragment", "  hideIcon=" + hideIcon);
                Log.d("SettingsFragment", "  newState=" + newState);
                Log.d("SettingsFragment", "  component=" + galleryLauncher);
                
                pm.setComponentEnabledSetting(
                        galleryLauncher,
                        newState,
                        PackageManager.DONT_KILL_APP
                );
                
                Log.d("SettingsFragment", "Component state changed successfully");
                
                // Show a message to user
                if (activity != null) {
                    String message = hideIcon ? 
                            "Gallery icon will be hidden from launcher" : 
                            "Gallery icon will be visible in launcher";
                    activity.runOnUiThread(() -> 
                            com.google.android.material.snackbar.Snackbar.make(
                                    activity.findViewById(android.R.id.content),
                                    message,
                                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG
                            ).show()
                    );
                }
            } catch (Exception e) {
                Log.e("SettingsFragment", "Error in toggleGalleryIconVisibility: " + e.getMessage());
                e.printStackTrace();
                // Show error message to user
                if (activity != null) {
                    activity.runOnUiThread(() -> 
                            com.google.android.material.snackbar.Snackbar.make(
                                    activity.findViewById(android.R.id.content),
                                    "Error toggling gallery icon: " + e.getMessage(),
                                    com.google.android.material.snackbar.Snackbar.LENGTH_LONG
                            ).show()
                    );
                }
            }
        }

        private void restartActivity() {
            if (getActivity() != null) {
                Intent intent = new Intent(mContext, getActivity().getClass());
                intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(intent,
                        ActivityOptions.makeCustomAnimation(mContext, R.anim.fade_in, R.anim.fade_out).toBundle());
            }
        }

        private void setVersionDetails() {
            activity.runOnUiThread(() -> {
                Preference about = findPreference(mContext.getString(R.string.pref_version_key));
                if (about != null) {
                    try {
                        PackageInfo packageInfo = mContext.getPackageManager().getPackageInfo(mContext.getPackageName(), 0);
                        String versionName = packageInfo.versionName;
                        long versionCode = packageInfo.versionCode;

                        Date date = new Date(packageInfo.lastUpdateTime);
                        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy HH:mm:ss z", Locale.US);
                        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));

                        about.setSummary(mContext.getString(R.string.version_summary, versionName + "." + versionCode, sdf.format(date)));

                    } catch (PackageManager.NameNotFoundException e) {
                        e.printStackTrace();
                    }

                }
            });

        }

        @Override
        public boolean onPreferenceTreeClick(@NonNull Preference preference) {
            // Log which preference was clicked
            Log.d("SettingsFragment", "onPreferenceTreeClick: " + preference.getKey());

            // Navigate manually only for dynamically-generated (empty) sub-screens:
            // non-empty screens are already opened once by default handling
            // (PreferenceScreen.onClick -> onNavigateToScreen), so forwarding
            // them here would stack the same screen twice (two backs to exit).
            if (preference instanceof PreferenceScreen) {
                PreferenceScreen screen = (PreferenceScreen) preference;
                if (screen.getPreferenceCount() != 0) {
                    return super.onPreferenceTreeClick(preference);
                }
                Log.d("SettingsFragment", "Submenu clicked, navigating: " + preference.getKey());

                // Navigate to the submenu (preferences will be generated in the new fragment's onCreate)
                if (activity instanceof SettingsActivity) {
                    ((SettingsActivity) activity).onPreferenceStartScreen(this, screen);
                    return true;
                }
            }

            // Return false to allow default handling
            return super.onPreferenceTreeClick(preference);
        }

        @Override
        public void onDisplayPreferenceDialog(@NonNull Preference preference) {
            if (preference instanceof ResetPreferences) {
                DialogFragment dialogFragment = ResetPreferences.Dialog.newInstance(preference);
                dialogFragment.setTargetFragment(this, 0);
                dialogFragment.show(getParentFragmentManager(), null);
            } else {
                super.onDisplayPreferenceDialog(preference);
            }
        }

    }
}
