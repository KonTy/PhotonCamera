package com.particlesdevs.photoncamera.ui.camera;

import android.os.Bundle;
import android.os.Build;
import android.widget.TextView;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import java.util.Observer;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard;
import com.particlesdevs.photoncamera.databinding.LayoutBottombuttonsBinding;
import com.particlesdevs.photoncamera.databinding.LayoutMainTopbarBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SavedCameraModeCapture;
import com.particlesdevs.photoncamera.settings.SavedCameraModeStore;
import com.particlesdevs.photoncamera.settings.SavedCameraMode;
import com.particlesdevs.photoncamera.settings.SavedCameraModePreferences;
import com.particlesdevs.photoncamera.settings.SavedCameraModeManualSupport;
import com.particlesdevs.photoncamera.settings.SavedCameraModeManualRestore;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.settings.annotations.Tunable;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.ui.widget.MorphShapeDrawable;
import com.particlesdevs.photoncamera.ui.widget.RecordButtonDrawable;
import com.particlesdevs.photoncamera.util.Utilities;


import static androidx.constraintlayout.widget.ConstraintSet.GONE;

/**
 * This Class is a dumb 'View' which contains view components visible in the main Camera User Interface
 * <p>
 * It gets instantiated in {@link CameraFragment#onViewCreated(View, Bundle)}
 */
public class CameraUIViewImpl implements CameraUIView {
    private static final String TAG = "CameraUIView";

    @Tunable(
            title = "Enable Quad Resolution",
            description = "Show Quad Resolution toggle in camera controls. When off, Quad Res is forced disabled.",
            category = "UI",
            min = 0.0f,
            max = 1.0f,
            defaultValue = 0.0f,
            step = 1.0f
    )
    boolean enableQuadRes = false;

    private final CameraFragment cameraFragment;
    private final ProgressBar mCaptureProgressBar;
    private final ImageButton mShutterButton;
    private final ProgressBar mProcessingProgressBar;
    private final HorizontalPicker mModePicker;
    private final TextView mVideoRecordingInfo;
    private final MorphShapeDrawable mShutterMorph;
    private final RecordButtonDrawable mRecordDrawable;
    private LayoutMainTopbarBinding topbar;
    private LayoutBottombuttonsBinding bottombuttons;
    private CameraUIEventsListener uiEventsListener;
    private CameraModeState currentState;
    private volatile long mShutterRecordingGeneration;
    private volatile boolean mShutterRecording;
    private CameraMode mShutterDescriptionMode;
    private QuickModeOrder mQuickModes;
    private java.util.List<String> mDisplayedQuickModes;
    private MoreModesScreen mMoreModes;
    private SavedCameraModeStore mSavedModes;
    private SavedCameraModePreferences mSavedModePreferences;
    private CaptureModeOverrides mCaptureModeOverrides;
    private CaptureModeOverrides.Checkpoint mRecallCaptureModeCheckpoint;
    private SavedCameraMode mRecallMode;
    private long mRecallTicket;
    private boolean mRecallRebinding;
    private boolean mRecallRouting;
    private SavedCameraMode mRecallOriginal;
    private SavedCameraMode mSavedUndo;
    private String mSelectedSavedMode;
    private boolean mBurstLocked;
    private boolean mDestroyed;
    private CameraMode mLastPhotoMode = CameraMode.PHOTO;
    private CameraMode mLastVideoMode = CameraMode.VIDEO;
    private CameraQuickSettings mQuickSettings;
    private CameraQuickControlsView mQuickControls;
    private TextView mConfigurationHud;
    private View mAutoButton;
    private CameraControlsController mControls;
    private ManualParamModel mAutoParams;
    private Observer mAutoObserver;

    CameraUIViewImpl(CameraFragment cameraFragment) {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_UI_CONSTRUCTOR_BEGIN);
        this.cameraFragment = cameraFragment;
        this.topbar = cameraFragment.cameraFragmentBinding.layoutTopbar;
        this.bottombuttons = cameraFragment.cameraFragmentBinding.layoutBottombar.bottomButtons;
        this.mCaptureProgressBar = cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar;
        this.mProcessingProgressBar = bottombuttons.processingProgressBar;
        this.mShutterButton = bottombuttons.shutterButton;
        this.mShutterButton.setOnLongClickListener(v -> startVideoFromHold());
        this.mShutterButton.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_UP || action == android.view.MotionEvent.ACTION_CANCEL)
            {
                releaseHold();
                returnFromHoldVideo();
            }
            return false;
        });
        this.mShutterMorph = MorphShapeDrawable.shutter(cameraFragment.requireContext());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_SHUTTER_MORPH_READY);
        this.mRecordDrawable = new RecordButtonDrawable(cameraFragment.requireContext());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_RECORD_DRAWABLE_READY);
        this.mModePicker = cameraFragment.cameraFragmentBinding.layoutBottombar.modeSwitcher.modePickerView;
        this.mVideoRecordingInfo = cameraFragment.cameraFragmentBinding.getRoot().findViewById(R.id.video_recording_info);
        android.content.SharedPreferences savedModes = cameraFragment.requireContext()
                .getSharedPreferences("saved_camera_modes", android.content.Context.MODE_PRIVATE);
        mSavedModes = new SavedCameraModeStore(savedModes);
        mSelectedSavedMode = mSavedModes.selectedPreset();
        if (SavedCameraModePreferences.needsRecovery(savedModes)) {
            mSavedModePreferences = new SavedCameraModePreferences(
                    PhotonCamera.getSettingsManagerStatic().getDefaultPreferences(), savedModes);
            if (mSavedModePreferences.recover()) PhotonCamera.getSettings().loadCache();
        }
        if (savedModes.contains(CaptureModeOverrides.JOURNAL)) {
            mCaptureModeOverrides = new CaptureModeOverrides(
                    PhotonCamera.getSettingsManagerStatic().getDefaultPreferences(), savedModes);
            CaptureController camera = cameraFragment.captureController;
            if (camera != null) {
                synchronized (camera.getPreviewRequestLock()) {
                    if (!camera.hasOwnedVideoAttempt() && !camera.hasIntervalCapture()) {
                        mCaptureModeOverrides.recover();
                        PhotonCamera.getSettings().loadCache();
                        camera.setScreenOffRecordingRequested(PreferenceKeys.isVideoScreenOffRecording());
                    }
                }
            }
        }
        this.initListeners();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_LISTENERS_READY);
        this.initModeSwitcher();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_MODE_PICKER_READY);
        this.currentState = new PhotoMotionModeState(); //init mode
        initModeState(sessionMode());
        View root = cameraFragment.cameraFragmentBinding.getRoot();
        mAutoButton = root.findViewById(R.id.capture_auto_button);
        if (mAutoButton != null) {
            var console = cameraFragment.getManualModeConsole();
            if (console == null) throw new IllegalStateException("Auto control has no manual console");
            mAutoParams = console.getManualParamModel();
            mAutoObserver = (observable, value) -> refreshAutoControl();
            mAutoParams.addObserver(mAutoObserver);
            mAutoButton.setOnClickListener(view -> selectAutoControls());
            refreshAutoControl();
        }
        mQuickControls = root.findViewById(R.id.capture_quick_controls);
        mConfigurationHud = root.findViewById(R.id.capture_configuration_hud);
        // Overlay chips replace the textual HUD; it stays laid out as the quick-controls anchor.
        if (mConfigurationHud != null) mConfigurationHud.setVisibility(View.INVISIBLE);
        if (mQuickControls != null && mConfigurationHud != null) {
            mQuickSettings = new CameraQuickSettings(cameraFragment, this);
            mQuickControls.bind(mQuickSettings, this::closeQuickControls);
            View.OnClickListener toggleQuick = v -> {
                if (mQuickControls.getVisibility() == View.VISIBLE) closeQuickControls();
                else if (allowModeManagement()) {
                    mQuickControls.show();
                    cameraFragment.onQuickControlsVisibilityChanged();
                }
            };
            View colorButton = root.findViewById(R.id.color_profile_button);
            if (colorButton != null) colorButton.setOnClickListener(toggleQuick);
            if (cameraFragment.getManualModeConsole() != null) {
                mControls = new CameraControlsController(cameraFragment,
                        cameraFragment.getManualModeConsole().getManualParamModel(), mQuickSettings,
                        () -> toggleQuick.onClick(null), this::selectAutoControls);
                mControls.setOnAdjusterChanged(cameraFragment::onQuickControlsVisibilityChanged);
                mControls.setModeSource(this::sessionMode);
                mControls.setMode(sessionMode());
            }
            refreshQuickControls();
        }
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_MODE_STATE_READY);
    }

    void initModeState(CameraMode mode) {
        switch (mode) {
            case VIDEO:
                currentState = new VideoModeState();
                break;
            case UNLIMITED:
            case RAWVIDEO:
                currentState = new UnlimitedModeState();
                break;
            case NIGHT:
                currentState = new NightModeState();
                break;
            case PANORAMA:
                currentState = new PanoramaModeState();
                break;
            default:
                currentState = new PhotoMotionModeState();
                break;
        }
        currentState.reConfigureModeViews(mode);
        if (mControls != null) mControls.setMode(mode);
        syncShutterDescription(mode);
        syncFpsButton(mode);
    }

    void enterExternalCaptureMode() {
        if (mDestroyed) return;
        rememberFamilyMode(CameraMode.PHOTO);
        initModeState(CameraMode.PHOTO);
        mModePicker.setEnabled(false);
        rebuildModePicker();
        refresh(CaptureController.isProcessing);
    }

    private void initListeners() {
        TunableInjector.inject(this);
        if (!enableQuadRes) {
            PreferenceKeys.setQuadBayer(false);
        }
        this.topbar.setTopBarClickListener(v -> this.uiEventsListener.onClick(v));
        this.bottombuttons.setBottomBarClickListener(v -> this.uiEventsListener.onClick(v));
        this.topbar.setQuadAvailable(enableQuadRes);
        this.topbar.setQuadVisible(enableQuadRes);
    }

    private void initModeSwitcher() {
        String saved = null;
        boolean migrate = false;
        CameraMode selected = sessionMode();
        rememberFamilyMode(selected);
        try {
            saved = PreferenceKeys.getQuickModes();
            mQuickModes = QuickModeOrder.load(saved, selected);
            migrate = saved != null && (saved.startsWith("v1:") || saved.startsWith("v2:"));
        } catch (IllegalArgumentException | ClassCastException error) {
            Log.e(TAG, "Invalid saved quick modes", error);
            PhotonCamera.showToast(R.string.mode_management_invalid);
            mQuickModes = QuickModeOrder.load(null, selected);
        }
        if (migrate) storeQuickModes(mQuickModes);
        this.mModePicker.setSaveEnabled(false);
        this.mModePicker.setOverScrollMode(View.OVER_SCROLL_NEVER);
        this.mModePicker.setOnItemSelectedListener(this::selectQuickMode);
        this.mModePicker.setEnabled(!externalImageCaptureSession());
        rebuildModePicker();
    }

    QuickModeOrder quickModes() { return mQuickModes; }

    void saveCurrentMode(String name) {
        if (!allowModeManagement())
            throw new IllegalStateException("Capture owns the current camera configuration");
        var console = cameraFragment.getManualModeConsole();
        if (console == null)
            throw new IllegalStateException("Current camera controls are unavailable");
        var snapshot = SavedCameraModeCapture.capture(name, sessionMode(),
                cameraFragment.captureController, console.getManualParamModel());
        if (mSavedModes == null) {
            mSavedModes = new SavedCameraModeStore(cameraFragment.requireContext()
                    .getSharedPreferences("saved_camera_modes", android.content.Context.MODE_PRIVATE));
        }
        mSavedModes.save(snapshot);
        PhotonCamera.showToast(R.string.saved_mode_saved);
    }

    java.util.List<SavedCameraMode> savedModes() {
        return mSavedModes == null ? java.util.Collections.emptyList() : mSavedModes.list();
    }

    private java.util.List<SavedCameraMode> pinnedSavedModes() {
        java.util.List<SavedCameraMode> pinned = new java.util.ArrayList<>();
        for (SavedCameraMode mode : savedModes()) if (mode.pinned()) pinned.add(mode);
        return pinned;
    }

    boolean pinSavedMode(String id, boolean pinned) {
        if (!allowModeManagement()) return false;
        try {
            mSavedModes.pin(id, pinned);
            rebuildModePicker();
            return true;
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException error) {
            Log.e(TAG, "Unable to pin saved mode", error);
            modeManagementError(error.getMessage(), R.string.saved_mode_error);
            return false;
        }
    }

    boolean selectSavedMode(String id) {
        return recallMode(id, null);
    }

    private String recallPresetId;
    private String appliedPresetLens;

    private SavedCameraMode onSelectedLens(SavedCameraMode preset) {
        if (preset == null || preset.baseMode() != CameraMode.VIDEO) return preset;
        String id = PreferenceKeys.getCameraID();
        var lenses = cameraFragment.mCameraLensDataMap;
        if (lenses == null || id == null || id.equals(preset.cameraId())) return preset;
        var from = lenses.get(preset.cameraId());
        var to = lenses.get(id);
        if (from == null || to == null || from.getFacing() != to.getFacing()
                || to.getFacing() != android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK
                || !Float.isFinite(to.getZoomFactor()) || to.getZoomFactor() <= 0) return preset;
        return preset.videoOnLens(id, to.getZoomFactor());
    }

    private boolean recallMode(String id, SavedCameraMode workingCopy) {
        if (workingCopy == null) {
            // A preset tap: it replaces whatever was still waiting.
            holdReturn().cancel();
            String key = "saved:" + id;
            pendingSwitch().cancelOthers(key);
            if (busyForNow() && pendingSwitch().retryLater(key,
                    () -> { if (!mDestroyed) recallMode(id, null); })) return true;
        }
        if (!allowModeManagement()) return false;
        CaptureController camera = cameraFragment.captureController;
        CameraMode target = null;
        try {
            SavedCameraMode mode = workingCopy == null ? onSelectedLens(mSavedModes.find(id)) : workingCopy;
            target = mode.baseMode();
            if (workingCopy == null) {
                SavedCameraMode usable = usableRemembered(mode);
                if (usable == null) {
                    openWithDefaults(target, "Saved settings do not fit this lens");
                    return false;
                }
                mode = usable;
            }
            recallPresetId = workingCopy == null ? id : null;
            java.util.Map<String, String> values = SavedCameraModePreferences.prepare(mode);
            new SavedCameraModeManualRestore(mode);
            requireSavedSensor(mode);
            if (mSavedModePreferences == null) {
                mSavedModePreferences = new SavedCameraModePreferences(
                        PhotonCamera.getSettingsManagerStatic().getDefaultPreferences(),
                        cameraFragment.requireContext().getSharedPreferences(
                                "saved_camera_modes", android.content.Context.MODE_PRIVATE));
            }
            synchronized (camera.getPreviewRequestLock()) {
                var console = cameraFragment.getManualModeConsole();
                if (console == null) throw new IllegalStateException("Current console is unavailable");
                mRecallOriginal = SavedCameraModeCapture.capture("Previous settings", sessionMode(),
                        camera, console.getManualParamModel());
                mSavedModes.remember(activeModeIdentity(), mRecallOriginal);
                if (needsCaptureModeOverrides(QuickModeOrder.idFor(sessionMode()))) {
                    CaptureModeOverrides overrides = captureModeOverrides();
                    mRecallCaptureModeCheckpoint = overrides.checkpoint();
                    overrides.stage(QuickModeOrder.idFor(sessionMode()));
                    overrides.finish(QuickModeOrder.idFor(sessionMode()));
                    camera.setScreenOffRecordingRequested(PreferenceKeys.isVideoScreenOffRecording());
                    PhotonCamera.getSettings().loadCache();
                }
                mModePicker.beginExternalSelection(workingCopy == null ? "saved:" + id : id);
                mRecallTicket = camera.beginSavedModeRecall(mode.cameraId(), mode.baseMode());
                mRecallMode = mode;
                if (workingCopy != null) {
                    // Built-in mode switches (Photo <-> Video <-> Night) stage all preferences
                    // upfront so the camera restarts ONCE instead of twice.
                    mSavedModePreferences.stage(values);
                    mRecallRebinding = true;
                } else {
                    mSavedModePreferences.preserve(values);
                }
                mRecallRouting = true;
                camera.beginSavedModePreviewCover();
                PreferenceKeys.setCameraID(mode.cameraId());
                PreferenceKeys.setCameraModeOrdinal(mode.baseMode().ordinal());
                PhotonCamera.getSettings().loadCache();
                if (workingCopy != null && mQuickSettings != null) mQuickSettings.settleBestSpec();
                mModePicker.setEnabled(false);
                camera.restartCamera();
                return true;
            }
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException error) {
            Log.e(TAG, "Unable to recall saved mode", error);
            cancelSavedRecall();
            // A remembered setup falls through to a plain switch in the caller.
            if (workingCopy == null && target != null) openWithDefaults(target, error.getMessage());
            else if (workingCopy == null) reportSavedModeRestoreError(error.getMessage());
            return false;
        } catch (android.hardware.camera2.CameraAccessException error) {
            Log.e(TAG, "Saved camera route is unavailable", error);
            cancelSavedRecall();
            // A remembered setup falls through to a plain switch in the caller.
            if (workingCopy == null && target != null) openWithDefaults(target, error.getMessage());
            else if (workingCopy == null) reportSavedModeRestoreError(error.getMessage());
            return false;
        }
    }

    private void requireSavedSensor(SavedCameraMode mode)
            throws android.hardware.camera2.CameraAccessException {
        if (CameraProviderRouteGuard.hasKnownProviderFailure(
                Build.FINGERPRINT, mode.cameraId())) {
            throw new IllegalArgumentException(
                    "Saved camera route is unavailable on this camera provider");
        }
        var lenses = cameraFragment.mCameraLensDataMap;
        var lens = lenses == null ? null : lenses.get(mode.cameraId());
        if (lens == null || !Float.isFinite(lens.getZoomFactor()) || lens.getZoomFactor() <= 0)
            throw new IllegalArgumentException("Saved camera lens is unavailable");
        int physical = com.particlesdevs.photoncamera.api.CameraManager2.physicalIdFrom(mode.cameraId());
        if (physical < 0) throw new IllegalArgumentException("Saved camera route is unsupported");
        android.hardware.camera2.CameraManager manager = cameraFragment.requireContext()
                .getSystemService(android.hardware.camera2.CameraManager.class);
        if (manager == null) throw new IllegalStateException("Camera manager is unavailable");
        var characteristics = manager.getCameraCharacteristics(Integer.toString(physical));
        java.util.List<String> unavailable = new java.util.ArrayList<>();
        try {
            SavedCameraModeManualSupport.requireSupported(mode, mode.cameraId(), characteristics);
        } catch (IllegalArgumentException error) {
            unavailable.add(error.getMessage() == null
                    ? "Saved manual controls are unavailable" : error.getMessage());
        }
        Float maximum = characteristics.get(
                android.hardware.camera2.CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        double digital = mode.zoom() / lens.getZoomFactor();
        if (maximum == null || !Float.isFinite(maximum) || digital < 1 - 1e-6
                || digital > maximum + 1e-6) {
            unavailable.add("Saved zoom " + mode.zoom() + "x is unavailable on this lens");
        }
        if (!unavailable.isEmpty())
            throw new IllegalArgumentException(String.join("; ", unavailable));
    }

    private boolean restoreOnResume = true;

    /** Automatically remembered settings must never block a mode switch: drop what this
     * lens cannot do, or forget them altogether. */
    private SavedCameraMode usableRemembered(SavedCameraMode remembered) {
        for (SavedCameraMode candidate : new SavedCameraMode[]{remembered, remembered.withoutManual()}) {
            try {
                requireSavedSensor(candidate);
                return candidate;
            } catch (IllegalArgumentException | IllegalStateException
                    | android.hardware.camera2.CameraAccessException error) {
                Log.w(TAG, "Remembered settings do not fit this lens", error);
            }
        }
        return null;
    }

    void rememberBeforePause() {
        if (mDestroyed || mRecallMode != null || mSavedModes == null || cameraFragment.captureController == null) return;
        CaptureController camera = cameraFragment.captureController;
        if (!camera.canEditCaptureConfiguration() || cameraFragment.getManualModeConsole() == null) return;
        try {
            SavedCameraMode current = SavedCameraModeCapture.capture("Last preview", sessionMode(), camera,
                    cameraFragment.getManualModeConsole().getManualParamModel());
            mSavedModes.remember(activeModeIdentity(), current);
            restoreOnResume = true;
        } catch (IllegalArgumentException | IllegalStateException error) {
            Log.w(TAG, "Unable to save the closing preview", error);
        }
    }

    private void restorePreviewControls(CaptureController camera, String identity, int retries) {
        if (!restoreOnResume || mDestroyed || mRecallMode != null || camera != cameraFragment.captureController
                || !identity.equals(activeModeIdentity()) || camera.hasOwnedVideoAttempt()) return;
        if (!camera.canEditCaptureConfiguration()) {
            if (retries > 0) mModePicker.postDelayed(() -> restorePreviewControls(camera, identity, retries-1), 16);
            return;
        }
        restoreOnResume = false;
        try {
            SavedCameraMode previous = identity.startsWith("saved:") ? onSelectedLens(mSavedModes.find(mSelectedSavedMode))
                    : mSavedModes.remembered(identity, PreferenceKeys.getCameraID());
            if (previous == null || previous.baseMode() != sessionMode()
                    || !previous.cameraId().equals(PreferenceKeys.getCameraID())) return;
            requireSavedSensor(previous);
            replaySavedManual(camera, previous);
            if (identity.startsWith("saved:")) appliedPresetLens = previous.cameraId();
            refreshCaptureSettings();
        } catch (IllegalArgumentException | IllegalStateException | android.hardware.camera2.CameraAccessException error) {
            Log.w(TAG, "Could not restore preview controls", error);
        }
    }

    public void onPreviewSessionReady() {
        if (mDestroyed) return;
        CaptureController camera = cameraFragment.captureController;
        if (mRecallMode == null) {
            if (mSelectedSavedMode != null && camera != null && !camera.hasOwnedVideoAttempt()
                    && !java.util.Objects.equals(appliedPresetLens, PreferenceKeys.getCameraID()))
                restoreOnResume = true;
            if (restoreOnResume && mSavedUndo == null && mSavedModes != null && camera != null && mQuickModes != null)
                restorePreviewControls(camera, activeModeIdentity(), 30);
            if (mSavedUndo != null) restoreSavedUndo(camera, mSavedUndo, 30);
            if (mQuickModes != null) rebuildModePicker();
            if (mMoreModes != null) mMoreModes.rebuild();
            // The slow-motion size follows the lens, which has only now finished opening.
            if (PreferenceKeys.isVideoLabSlowMotion()) refreshQuickControls();
            return;
        }
        continueSavedRecall(mRecallTicket, android.os.SystemClock.uptimeMillis() + 5000);
    }

    private void continueSavedRecall(long ticket, long deadline) {
        if (mDestroyed || mRecallMode == null || mRecallTicket != ticket) return;
        CaptureController camera = cameraFragment.captureController;
        if (camera == null || !camera.canApplySavedModeRecall(ticket)) {
            // onConfigured can precede the first rendered frame that makes this preview editable.
            if (android.os.SystemClock.uptimeMillis() >= deadline) {
                CameraMode target = mRecallMode.baseMode();
                cancelSavedRecall();
                openWithDefaults(target, "The camera preview did not settle");
            } else {
                mModePicker.postDelayed(() -> continueSavedRecall(ticket, deadline), 16);
            }
            return;
        }
        try {
            SavedCameraMode mode = mRecallMode;
            requireSavedSensor(mode);
            if (!mRecallRebinding) {
                camera.applySavedModeRecall(ticket, () ->
                        mSavedModePreferences.stage(SavedCameraModePreferences.prepare(mode)));
                PhotonCamera.getSettings().loadCache();
                if (mQuickSettings != null) mQuickSettings.settleBestSpec();
                mRecallRebinding = true;
                if (!camera.requestSavedModeRecallRebind(ticket))
                    throw new IllegalStateException("Saved structural settings lost their rebind owner");
                return;
            }
            camera.applySavedModeRecall(ticket, () -> {
                if (recallPresetId != null) {
                    try {
                        requireSavedConfiguration(mode);
                    } catch (IllegalArgumentException | IllegalStateException error) {
                        Log.w(TAG, "Saved settings adjusted", error);
                    }
                }
                // What a mode was left in is restored as far as it goes and never refused:
                // rejecting it strands the user in the other mode.
                try {
                    replaySavedManual(camera, mode);
                } catch (IllegalArgumentException | IllegalStateException error) {
                    Log.w(TAG, "Remembered manual controls not restored", error);
                }
            });
            mSavedModePreferences.restoreLensPolicy();
            mSavedModePreferences.accept();
            if (!camera.completeSavedModeRecall(ticket))
                throw new IllegalStateException("Saved mode lost its capture-session owner");
            mSavedModePreferences.finish();
            String frames = mode.settings().get(SavedCameraMode.Setting.STILL_FRAMES);
            String steady = mode.settings().get(SavedCameraMode.Setting.PHOTO_STEADY);
            if (frames != null) PreferenceKeys.setStillFrames(frames);
            if (steady != null) {
                PreferenceKeys.setPhotoStabilization(mode.baseMode(), steady);
                camera.applyPhotoStabilization();
            }
            mRecallCaptureModeCheckpoint = null;
            mSelectedSavedMode = recallPresetId;
            appliedPresetLens = recallPresetId == null ? null : mode.cameraId();
            restoreOnResume = false;
            mSavedModes.selectedPreset(mSelectedSavedMode);
            camera.setScreenOffRecordingRequested(PreferenceKeys.isVideoScreenOffRecording());
            mRecallMode = null;
            mRecallTicket = 0;
            mRecallRebinding = false;
            mRecallRouting = false;
            mRecallOriginal = null;
            mSavedUndo = null;
            rememberFamilyMode(mode.baseMode());
            initModeState(mode.baseMode());
            mModePicker.setEnabled(true);
            rebuildModePicker();
            refreshCaptureSettings();
            camera.finishSavedModePreviewCover();
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException
                 | android.hardware.camera2.CameraAccessException error) {
            Log.e(TAG, "Rebound saved mode could not be applied", error);
            CameraMode target = mRecallMode == null ? null : mRecallMode.baseMode();
            cancelSavedRecall();
            if (target != null) openWithDefaults(target, error.getMessage());
        }
    }

    /** A logical session names its lenses "logical#physical"; presets store the physical id. */
    private static boolean ownsLens(String activeLensId, String cameraId) {
        return activeLensId != null
                && (activeLensId.equals(cameraId) || activeLensId.endsWith("#" + cameraId));
    }

    private void replaySavedManual(CaptureController camera, SavedCameraMode mode) {
        synchronized (camera.getPreviewRequestLock()) {
            var console = cameraFragment.getManualModeConsole();
            if (console == null) throw new IllegalStateException("Rebound manual console is unavailable");
            new SavedCameraModeManualRestore(mode).apply(camera, console.getManualParamModel());
            boolean locked = camera.isLensSwitchLocked();
            camera.setLensSwitchLocked(true);
            try {
                // Presets saved before lens targets were rounded up hold e.g. 2.96x for a 3x lens.
                float zoom = (float) mode.zoom();
                float lensZoom = camera.zoomController.lensRatio(
                        camera.zoomController.getActiveLensId());
                if (zoom < lensZoom && lensZoom - zoom <= 0.02f * lensZoom) zoom = lensZoom;
                camera.setZoom(zoom, 0.5f, 0.5f, false);
                if (Math.abs(camera.getZoomRatio() - zoom) > 1e-5
                        || !ownsLens(camera.zoomController.getActiveLensId(), mode.cameraId()))
                    throw new IllegalStateException("Saved zoom was not applied to its owning lens");
            } finally {
                camera.setLensSwitchLocked(locked);
            }
        }
    }

    private Runnable mSavedUndoRetry;

    private void cancelSavedUndoRetry() {
        if (mSavedUndoRetry != null && mModePicker != null) mModePicker.removeCallbacks(mSavedUndoRetry);
        mSavedUndoRetry = null;
    }

    private void restoreSavedUndo(CaptureController camera, SavedCameraMode original, int retries) {
        cancelSavedUndoRetry();
        if (mDestroyed || camera == null || camera != cameraFragment.captureController
                || mSavedUndo != original || mRecallMode != null) return;
        // A recording session also delivers onPreviewSessionReady. Never replay old
        // manual controls over it or carry a failed undo into the next session.
        if (camera.hasOwnedVideoAttempt()
                || !original.cameraId().equals(PreferenceKeys.getCameraID())
                || original.baseMode().ordinal() != PreferenceKeys.getCameraModeOrdinal()) {
            mSavedUndo = null;
            return;
        }
        if (!camera.canEditCaptureConfiguration()) {
            if (retries > 0) {
                mSavedUndoRetry = () -> restoreSavedUndo(camera, original, retries - 1);
                mModePicker.postDelayed(mSavedUndoRetry, 16);
            } else mSavedUndo = null;
            return;
        }
        mSavedUndo = null;
        long ticket = 0;
        try {
            requireSavedSensor(original);
            ticket = camera.beginSavedModeRecall(original.cameraId(), original.baseMode());
            camera.applySavedModeRecall(ticket, () -> replaySavedManual(camera, original));
            if (!camera.completeSavedModeRecall(ticket))
                throw new IllegalStateException("Original manual controls lost their session owner");
            refreshCaptureSettings();
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException
                 | android.hardware.camera2.CameraAccessException error) {
            if (ticket != 0) camera.cancelSavedModeRecall(ticket);
            Log.e(TAG, "Original manual controls could not be recovered", error);
            reportSavedModeRestoreError(error.getMessage());
        }
    }

    private void requireSavedConfiguration(SavedCameraMode mode) {
        if ("1".equals(mode.settings().get(SavedCameraMode.Setting.SUPER_STEADY))
                && cameraFragment.captureController != null) {
            cameraFragment.captureController.requireSuperSteadyCaptureMode();
        }
        CameraQuickSettings controls = mQuickSettings == null
                ? new CameraQuickSettings(cameraFragment, this) : mQuickSettings;
        java.util.List<String> unavailable =
                controls.savedModeRestoreProblems(mode.baseMode());
        if (!unavailable.isEmpty())
            throw new IllegalArgumentException("Saved settings unavailable: "
                    + String.join("; ", unavailable));
    }

    public void onSavedModeRecallCancelled(long ticket, String reason) {
        if (ticket != mRecallTicket || mRecallMode == null) return;
        Log.w(TAG, "Saved mode retired: " + reason);
        CameraMode target = mRecallMode.baseMode();
        cancelSavedRecall();
        openWithDefaults(target, reason);
    }

    private void cancelSavedRecall() {
        long ticket = mRecallTicket;
        boolean routed = mRecallRouting;
        if (routed) mSavedUndo = mRecallOriginal;
        mRecallTicket = 0;
        mRecallMode = null;
        mRecallRebinding = false;
        mRecallRouting = false;
        mRecallOriginal = null;
        if (mSavedModePreferences != null) mSavedModePreferences.rollback();
        if (mRecallCaptureModeCheckpoint != null) {
            captureModeOverrides().rollback(mRecallCaptureModeCheckpoint);
            mRecallCaptureModeCheckpoint = null;
            if (cameraFragment.captureController != null)
                cameraFragment.captureController.setScreenOffRecordingRequested(
                        PreferenceKeys.isVideoScreenOffRecording());
        }
        if (ticket != 0 && cameraFragment.captureController != null)
            cameraFragment.captureController.cancelSavedModeRecall(ticket);
        if (PhotonCamera.getSettings() != null) PhotonCamera.getSettings().loadCache();
        if (routed && cameraFragment.captureController != null) {
            cameraFragment.captureController.finishSavedModePreviewCover();
        }
        if (!mDestroyed) {
            mModePicker.setEnabled(!externalImageCaptureSession());
            restoreModePickerSelection();
            if (routed && cameraFragment.captureController != null
                    && cameraFragment.captureController.canEditCaptureConfiguration())
                cameraFragment.captureController.restartCamera();
        }
    }

    String modeName(CameraMode mode) {
        return cameraFragment.getString(CameraMode.nameIds()[mode.ordinal()]);
    }

    String captureModeName(String id) {
        return switch (id) {
            case CaptureModeIds.TIMELAPSE -> cameraFragment.getString(R.string.capture_mode_timelapse);
            case CaptureModeIds.NIGHT_TIMELAPSE -> cameraFragment.getString(R.string.capture_mode_night_timelapse);
            case CaptureModeIds.SLOW_MOTION -> cameraFragment.getString(R.string.capture_mode_slow_motion);
            case CaptureModeIds.SCREEN_OFF_RECORDING -> cameraFragment.getString(R.string.quick_screen_off_recording);
            case CaptureModeIds.HYPERLAPSE -> cameraFragment.getString(R.string.capture_mode_hyperlapse);
            case CaptureModeIds.SUPER_STEADY -> cameraFragment.getString(R.string.capture_mode_super_steady);
            default -> modeName(QuickModeOrder.baseMode(id));
        };
    }

    String captureModeUnavailableReason(String id) {
        if (!QuickModeOrder.available(id))
            return cameraFragment.getString(R.string.capture_mode_unavailable);
        // The controller is created after this view; defer capability checks until it exists.
        if (cameraFragment.captureController == null) return null;
        if (CaptureModeIds.SLOW_MOTION.equals(id)) {
            var capability = cameraFragment.captureController.slowMotionCapability();
            return capability.available() ? null : capability.reason();
        }
        if (CaptureModeIds.NIGHT_TIMELAPSE.equals(id)) {
            var capability = cameraFragment.captureController.nightSkyTimelapseCapability();
            return capability.available() ? null : capability.reason();
        }
        return null;
    }

    private java.util.List<String> capabilityFilteredQuickModes() {
        java.util.List<String> modes = new java.util.ArrayList<>();
        for (String id : mQuickModes.ids()) {
            if (captureModeUnavailableReason(id) == null)
                modes.add(id);
        }
        return java.util.List.copyOf(modes);
    }

    private java.util.List<String> displayedQuickModes() {
        if (mDisplayedQuickModes == null) mDisplayedQuickModes = capabilityFilteredQuickModes();
        return mDisplayedQuickModes;
    }

    void onCaptureControllerReady() {
        rebuildModePicker();
    }

    private void rebuildModePicker() {
        if (mRecallMode != null) return;
        mDisplayedQuickModes = capabilityFilteredQuickModes();
        java.util.List<String> modes = displayedQuickModes();
        java.util.List<SavedCameraMode> saved = pinnedSavedModes();
        CharSequence[] labels = new CharSequence[modes.size() + saved.size() + 1];
        for (int index = 0; index < modes.size(); index++) labels[index] = captureModeName(modes.get(index));
        for (int index = 0; index < saved.size(); index++) labels[modes.size() + index] = saved.get(index).name();
        labels[labels.length - 1] = overflowLabel(modes, saved);
        mModePicker.setValues(labels);
        restoreModePickerSelection();
    }

    // The overflow pill shows the active mode's real name when that mode isn't on the rail.
    private CharSequence overflowLabel(java.util.List<String> modes,
                                       java.util.List<SavedCameraMode> pinned) {
        String active = activeModeIdentity();
        if (modes.contains(active)) return cameraFragment.getString(R.string.saved_mode_more);
        for (SavedCameraMode mode : pinned)
            if (("saved:" + mode.id()).equals(active))
                return cameraFragment.getString(R.string.saved_mode_more);
        if (active.startsWith("saved:")) {
            for (SavedCameraMode mode : savedModes())
                if (("saved:" + mode.id()).equals(active)) return mode.name();
            return cameraFragment.getString(R.string.saved_mode_more);
        }
        return captureModeName(active);
    }

    private void restoreModePickerSelection() {
        if (mRecallMode != null) return;
        java.util.List<String> modes = displayedQuickModes();
        java.util.List<SavedCameraMode> pinned = pinnedSavedModes();
        String active = activeModeIdentity();
        for (int index = 0; index < pinned.size(); index++) {
            if (("saved:" + pinned.get(index).id()).equals(active)) {
                mModePicker.setSelectedItem(modes.size() + index);
                return;
            }
        }
        int more = modes.size() + pinned.size();
        int index = modes.indexOf(active);
        if (index < 0) {
            CharSequence[] labels = new CharSequence[modes.size() + pinned.size() + 1];
            for (int i = 0; i < modes.size(); i++) labels[i] = captureModeName(modes.get(i));
            for (int i = 0; i < pinned.size(); i++) labels[modes.size() + i] = pinned.get(i).name();
            labels[labels.length - 1] = overflowLabel(modes, pinned);
            mModePicker.setValues(labels);
        }
        mModePicker.setSelectedItem(index < 0 ? more : index);
    }

    String activeModeIdentity() {
        if (mSelectedSavedMode != null) {
            for (SavedCameraMode mode : savedModes()) {
                if (mode.id().equals(mSelectedSavedMode) && mode.baseMode() == sessionMode()
                        && onSelectedLens(mode).cameraId().equals(PreferenceKeys.getCameraID()))
                    return "saved:" + mode.id();
            }
            mSelectedSavedMode = null;
        }
        CameraMode mode = sessionMode();
        if (PreferenceKeys.isTimelapseMovie() && PreferenceKeys.getIntervalCaptureCount() > 1) {
            if (mode == CameraMode.PHOTO) return CaptureModeIds.TIMELAPSE;
            if (mode == CameraMode.NIGHT) return CaptureModeIds.NIGHT_TIMELAPSE;
        }
        if (mode == CameraMode.VIDEO) {
            if (PreferenceKeys.isHyperlapse()) return CaptureModeIds.HYPERLAPSE;
            if (PreferenceKeys.isSuperSteady()) return CaptureModeIds.SUPER_STEADY;
            if (PreferenceKeys.isVideoLabSlowMotion()) return CaptureModeIds.SLOW_MOTION;
            if (PreferenceKeys.isVideoScreenOffRecording()) return CaptureModeIds.SCREEN_OFF_RECORDING;
        }
        return QuickModeOrder.idFor(mode);
    }

    void selectQuickMode(int index) {
        java.util.List<String> modes = displayedQuickModes();
        java.util.List<SavedCameraMode> saved = pinnedSavedModes();
        if (index == modes.size() + saved.size()) {
            restoreModePickerSelection();
            if (busyForNow() || allowModeManagement()) {
                if (mMoreModes == null)
                    mMoreModes = new MoreModesScreen(this, cameraFragment.requireContext());
                mMoreModes.show();
            }
            return;
        }
        if (index >= modes.size() && index < modes.size() + saved.size()) {
            selectSavedMode(saved.get(index - modes.size()).id());
            return;
        }
        if (index < 0 || index >= modes.size()) {
            restoreModePickerSelection();
            modeManagementError("Invalid displayed mode index " + index);
            return;
        }
        String selected = modes.get(index);
        CameraMode base = QuickModeOrder.baseMode(selected);
        // Stable built-in IDs are destinations, not family shortcuts. Replaying
        // the last family backend makes the permanent Video tile resolve to
        // RAWVIDEO (and the permanent Photo tile can similarly resolve to Night).
        switchToMode(selected, base, mModePicker.getSelectionRequestId());
    }

    static boolean videoFamily(CameraMode mode) {
        return mode == CameraMode.VIDEO || mode == CameraMode.RAWVIDEO;
    }

    private void rememberFamilyMode(CameraMode mode) {
        if (videoFamily(mode)) mLastVideoMode = mode;
        else mLastPhotoMode = mode;
    }

    private boolean captureOwnsModeChanges() {
        return modeInputUnavailable() || cameraFragment.captureController.hasOwnedVideoAttempt();
    }

    private boolean modeInputUnavailable() {
        return cameraFragment.captureController == null || cameraFragment.captureController.onUnlimited
                || cameraFragment.captureController.hasIntervalCapture()
                || cameraFragment.captureController.hasPanoramaCapture()
                || cameraFragment.captureController.hasHyperlapseRender()
                || cameraFragment.captureController.hasSuperSteadyRender()
                || cameraFragment.captureController.processingHoldsCamera() || mBurstLocked || mDestroyed || mRecallTicket != 0
                || cameraFragment.captureController.isSavedModeRecallPending()
                || com.particlesdevs.photoncamera.capture.RawCaptureOwner.busy();
    }

    boolean allowModeManagement() {
        if (externalImageCaptureSession()) return false;
        if (captureOwnsModeChanges() || uiEventsListener == null) {
            if (cameraFragment.captureController != null
                    && cameraFragment.captureController.hasOwnedVideoAttempt()) {
                cameraFragment.captureController.allowCameraChange(PreferenceKeys.getCameraID());
            }
            modeManagementError("Capture owns mode management or UI is unavailable");
            return false;
        }
        return true;
    }

    void modeManagementError(String detail) {
        modeManagementError(detail, R.string.mode_management_unavailable);
    }

    void modeManagementError(String detail, @androidx.annotation.StringRes int message) {
        Log.w(TAG, "MODE_MORE rejected: " + detail);
        PhotonCamera.showToast(message);
    }

    private void reportSavedModeRestoreError(String detail) {
        if (detail == null || detail.trim().isEmpty()) {
            PhotonCamera.showToast(R.string.saved_mode_error);
            return;
        }
        String template = PhotonCamera.getStringStatic(R.string.saved_mode_restore_error);
        PhotonCamera.showToast(String.format(java.util.Locale.ROOT, template, detail));
    }

    boolean customizeQuickModes(QuickModeOrder next) {
        if (!allowModeManagement()) return false;
        if (!storeQuickModes(next)) return false;
        mQuickModes = next;
        rebuildModePicker();
        return true;
    }

    private boolean storeQuickModes(QuickModeOrder next) {
        PreferenceKeys.setQuickModes(next.save());
        if (!next.save().equals(PreferenceKeys.getQuickModes())) {
            modeManagementError("Quick mode preference did not retain customization",
                    R.string.mode_management_save_error);
            return false;
        }
        return true;
    }

    private static final long HOLD_VIDEO_WAIT_MS = 6000L;
    private final HoldRecordGate mHoldGate = new HoldRecordGate();
    private Runnable mHoldPoll;

    @Override
    public void cancelHoldVideo() {
        // Stops a bound hold recording before pause retention can leave it without a release owner.
        releaseHold();
        mHoldFromPhoto = false;
        holdReturn().cancel();
        pendingSwitch().cancel();
    }

    private static final long MODE_BUSY_WAIT_MS = 60000L;
    private String mDefaultsOnlyModeId;
    private boolean mHoldFromPhoto;
    // Created on first use; read through the accessors below.
    private DeferredAction mPendingSwitchAction, mHoldReturnAction;

    /** The one mode or preset tap waiting for the camera; the latest one wins. */
    private DeferredAction pendingSwitch() {
        if (mPendingSwitchAction == null) mPendingSwitchAction = deferred();
        return mPendingSwitchAction;
    }

    /** The way back to Photo after a hold recording. */
    private DeferredAction holdReturn() {
        if (mHoldReturnAction == null) mHoldReturnAction = deferred();
        return mHoldReturnAction;
    }

    private DeferredAction deferred() {
        return new DeferredAction(new DeferredAction.Host() {
            @Override public long now() { return android.os.SystemClock.uptimeMillis(); }
            @Override public void postDelayed(Runnable r, long delayMillis) {
                mShutterButton.postDelayed(r, delayMillis);
            }
            @Override public void remove(Runnable r) { mShutterButton.removeCallbacks(r); }
        }, MODE_BUSY_WAIT_MS);
    }

    /** Retries a mode switch once the camera is free, instead of failing it. False when out of time. */
    private boolean deferModeSwitch(String id, CameraMode mode, long request) {
        return pendingSwitch().retryLater(id, () -> {
            if (!mDestroyed) switchToMode(id, mode, request);
        });
    }

    /** Saving or reopening the camera: it frees itself, so a mode tap waits instead of failing. */
    private boolean busyForNow() {
        CaptureController camera = cameraFragment.captureController;
        return !externalImageCaptureSession() && camera != null && modeInputUnavailable()
                && !camera.hasOwnedVideoAttempt() && !camera.onUnlimited
                && !camera.hasIntervalCapture() && !camera.hasPanoramaCapture() && !mDestroyed;
    }

    /** A mode is never refused because its remembered or saved settings did not work out. */
    private void openWithDefaults(CameraMode mode, String reason) {
        Log.w(TAG, "MODE_FALLBACK mode=" + mode + " " + reason);
        if (mDestroyed) return;
        String id = QuickModeOrder.idFor(mode);
        mDefaultsOnlyModeId = id;
        mModePicker.post(() -> { if (!mDestroyed) selectCaptureMode(id); });
    }

    /** A hold borrowed Video from Photo; go back once the clip has been closed. */
    private void returnFromHoldVideo() {
        if (!mHoldFromPhoto) return;
        mHoldFromPhoto = false;
        String videoId = QuickModeOrder.idFor(CameraMode.VIDEO);
        if (pendingSwitch().pending(videoId)) {
            // Let go before Video could open: stay in Photo.
            pendingSwitch().cancel();
            restoreModePickerSelection();
            return;
        }
        // Posted, so that pausing the camera can still take it back.
        holdReturn().retryLater(CaptureModeIds.PHOTO, this::returnToPhotoWhenIdle);
    }

    private void returnToPhotoWhenIdle() {
        CaptureController camera = cameraFragment.captureController;
        if (mDestroyed || camera == null) return;
        // A quick release can land while Video is still being set up.
        if (sessionMode() != CameraMode.VIDEO || captureOwnsModeChanges()
                || !camera.canEditCaptureConfiguration()) {
            holdReturn().retryLater(CaptureModeIds.PHOTO, this::returnToPhotoWhenIdle);
        } else {
            selectCaptureMode(CaptureModeIds.PHOTO);
        }
    }

    /** Release ends the recording this press admitted, matched by attempt generation; nothing else. */
    private void releaseHold() {
        int owned = mHoldGate.release();
        CaptureController camera = cameraFragment.captureController;
        if (owned == 0 || mDestroyed || camera == null) return;
        if (camera.stopVideoIfGeneration(owned)) {
            mShutterButton.setActivated(true);
            setShutterRecording(false);
        }
    }

    boolean startHardwareHold() {
        return mShutterButton.isClickable() && startVideoFromHold();
    }

    void endHardwareHold() {
        releaseHold();
        returnFromHoldVideo();
    }

    /** Holding the Photo shutter switches to Video and starts recording once the new session is ready. */
    private boolean startVideoFromHold() {
        if (mDestroyed || sessionMode() != CameraMode.PHOTO) return false;
        // Consume the press even if the switch is refused: letting go must not take a photo.
        if (!selectCaptureMode(CaptureModeIds.VIDEO)) return true;
        mHoldFromPhoto = true;
        final int token = mHoldGate.begin();
        mShutterButton.removeCallbacks(mHoldPoll);
        long deadline = android.os.SystemClock.uptimeMillis() + HOLD_VIDEO_WAIT_MS;
        Runnable start = new Runnable() {
            int stable;
            @Override public void run() {
                CaptureController camera = cameraFragment.captureController;
                if (mDestroyed || camera == null || camera.mIsRecordingVideo || !mHoldGate.mayStart(token))
                    return;
                // Two consecutive ready polls so the mode-switch reconfigure has really begun and finished.
                stable = sessionMode() == CameraMode.VIDEO && camera.isVideoStartReady() ? stable + 1 : 0;
                if (stable >= 3) {
                    int generation = camera.VideoStartHold();
                    mHoldGate.bindAttempt(token, generation);
                    mShutterButton.setActivated(generation == 0);
                    setShutterRecording(generation != 0);
                } else if (android.os.SystemClock.uptimeMillis() < deadline) {
                    mShutterButton.postDelayed(this, 150);
                }
            }
        };
        mHoldPoll = start;
        mShutterButton.postDelayed(start, 300);
        return true;
    }

    boolean selectMoreMode(CameraMode mode) {
        return selectCaptureMode(QuickModeOrder.idFor(mode));
    }

    boolean selectCaptureMode(String id) {
        if (!busyForNow() && !allowModeManagement()) return false;
        // Cancel picker posts before a mode not displayed in the quick bar is admitted.
        restoreModePickerSelection();
        long request = mModePicker.beginExternalSelection(id);
        return switchToMode(id, QuickModeOrder.baseMode(id), request);
    }

    int uiRotationDegrees() {
        return cameraFragment.uiRotationDegrees();
    }

    void onUiRotation(int degrees) {
        if (mMoreModes != null) mMoreModes.applyRotation(degrees);
        if (mControls != null) mControls.onUiRotation(degrees);
    }

    void moreModesClosed(MoreModesScreen screen) {
        if (mMoreModes == screen) mMoreModes = null;
    }

    boolean selectAutoControls() {
        if (mDestroyed) return false;
        if (cameraFragment.captureController == null) {
            cameraFragment.showSnackBar(cameraFragment.getString(R.string.quick_busy));
            return false;
        }
        try {
            cameraFragment.captureController.applyAutoControls();
        } catch (IllegalStateException error) {
            Log.w(TAG, "Auto controls unavailable", error);
            cameraFragment.showSnackBar(cameraFragment.getString(R.string.quick_busy));
            return false;
        }
        refreshCaptureSettings();
        refreshAutoControl();
        return true;
    }

    private void refreshAutoControl() {
        if (mDestroyed || mAutoButton == null || mAutoParams == null) return;
        mAutoButton.post(() -> {
            if (mDestroyed) return;
            boolean auto = !mAutoParams.isManualMode();
            mAutoButton.setSelected(auto);
            mAutoButton.setContentDescription(cameraFragment.getString(
                    auto ? R.string.quick_auto_active : R.string.quick_auto_reset));
        });
    }

    @Override
    public void activateShutterButton(boolean status) {
        this.mShutterButton.post(() -> {
            CaptureController camera = cameraFragment.captureController;
            boolean intervalActive = camera != null && camera.isIntervalCaptureActive();
            boolean retiring = camera != null && camera.hasIntervalCapture() && !intervalActive;
            boolean panoramaActive = camera != null && camera.isPanoramaCaptureActive();
            boolean panoramaOwned = camera != null && camera.hasPanoramaCapture();
            boolean hyperlapseOwned = camera != null && camera.hasHyperlapseRender();
            boolean superSteadyOwned = camera != null && camera.hasSuperSteadyRender();
            this.mShutterButton.setActivated(intervalActive || panoramaActive
                    || (status && !retiring && !panoramaOwned && !hyperlapseOwned
                    && !superSteadyOwned));
            // A late controls/preview refresh may gate Start, but must never gate Stop.
            this.mShutterButton.setClickable((camera != null && camera.mIsRecordingVideo)
                    || intervalActive || panoramaActive
                    || (status && !retiring && !panoramaOwned && !hyperlapseOwned
                    && !superSteadyOwned));
        });
    }

    @Override
    public void setShutterRecording(boolean recording) {
        if (recording) mSavedUndo = null;
        long generation = ++mShutterRecordingGeneration;
        mShutterRecording = recording;
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        if (mode == CameraMode.RAWVIDEO && !recording) {
            setVideoRecordingInfoVisible(false);
        }
        if (mRecordDrawable != null) {
            mRecordDrawable.setRecording(recording);
        }
        if (mShutterButton != null) {
            ImageButton button = mShutterButton;
            button.post(() -> {
                if (generation != mShutterRecordingGeneration
                        || PhotonCamera.getSettings().selectedMode != mode) return;
                if (mode == CameraMode.VIDEO || mode == CameraMode.PANORAMA) {
                    button.setActivated(!recording);
                    button.setClickable(true);
                }
                if (mode == mShutterDescriptionMode) {
                    updateShutterDescription(mode, recording);
                }
            });
        }
    }

    private void syncShutterDescription(CameraMode mode) {
        mShutterDescriptionMode = mode;
        if (mShutterButton != null) {
            boolean recording = cameraFragment.captureController != null
                    && (cameraFragment.captureController.mIsRecordingVideo
                            || cameraFragment.captureController.onUnlimited
                            || cameraFragment.captureController.hasPanoramaCapture());
            updateShutterDescription(mode, recording);
        }
    }

    private void updateShutterDescription(CameraMode mode, boolean recording) {
        boolean still = mode == CameraMode.PHOTO || mode == CameraMode.MOTION
                || mode == CameraMode.NIGHT;
        int description = mode == CameraMode.PANORAMA
                ? recording ? R.string.finish_panorama_desc : R.string.start_panorama_desc
                : mode == CameraMode.VIDEO && PreferenceKeys.isHyperlapse()
                ? recording ? R.string.stop_recording_desc : R.string.start_hyperlapse_desc
                : mode == CameraMode.VIDEO && PreferenceKeys.isSuperSteady()
                ? recording ? R.string.stop_recording_desc : R.string.start_super_steady_desc
                : still ? R.string.take_photo_desc
                : recording ? R.string.stop_recording_desc : R.string.record_video_desc;
        mShutterButton.setContentDescription(cameraFragment.getString(description));
    }

    /**
     * Attaches the shared record-button drawable (popping the dot in on
     * first attach) and syncs it with the live capture state so refreshes
     * during a recording don't reset it to idle.
     */
    private void attachRecordButton() {
        if (mShutterButton.getBackground() != mRecordDrawable) {
            mShutterButton.setBackground(mRecordDrawable);
            mRecordDrawable.rewindEntry();
        }
        mRecordDrawable.refreshColors(cameraFragment.requireContext());
        boolean recording = cameraFragment.captureController != null
                && (cameraFragment.captureController.mIsRecordingVideo
                        || cameraFragment.captureController.onUnlimited
                        || cameraFragment.captureController.hasPanoramaCapture());
        setShutterRecording(recording);
    }


    private CaptureModeOverrides captureModeOverrides() {
        if (mCaptureModeOverrides == null) {
            mCaptureModeOverrides = new CaptureModeOverrides(
                    PhotonCamera.getSettingsManagerStatic().getDefaultPreferences(),
                    cameraFragment.requireContext().getSharedPreferences(
                            "saved_camera_modes", android.content.Context.MODE_PRIVATE));
        }
        return mCaptureModeOverrides;
    }

    private boolean needsCaptureModeOverrides(String id) {
        return CaptureModeOverrides.advanced(id) || PreferenceKeys.isTimelapseMovie()
                || PreferenceKeys.isHyperlapse()
                || PreferenceKeys.isSuperSteady()
                || PreferenceKeys.isVideoLabSlowMotion() || PreferenceKeys.isVideoScreenOffRecording()
                || (mCaptureModeOverrides != null && mCaptureModeOverrides.pending());
    }

    private boolean switchToMode(String id, CameraMode cameraMode, long request) {
        pendingSwitch().cancelOthers(id);
        // Choosing a mode overrides the way back from a hold recording; the hold's own switch does not.
        if (!(mHoldFromPhoto && QuickModeOrder.idFor(CameraMode.VIDEO).equals(id))) holdReturn().cancel();
        if (externalImageCaptureSession()) {
            restoreModePickerSelection();
            return false;
        }
        if (!QuickModeOrder.available(id)) {
            restoreModePickerSelection();
            modeManagementError("Capture source is not wired: " + id, R.string.capture_mode_unavailable);
            return false;
        }
        if (CaptureModeIds.TIMELAPSE.equals(id) || CaptureModeIds.NIGHT_TIMELAPSE.equals(id)) {
            var plan = com.particlesdevs.photoncamera.ui.camera.data.TimelapseModeGate.plan(
                    cameraFragment.mCameraLensDataMap, PreferenceKeys.getCameraID(),
                    PreferenceKeys.isSaveRaw() == 2);
            if (!plan.isEmpty()) {
                restoreModePickerSelection();
                boolean[] applied = {false};
                ConflictConfirm.ask(plan.message(), "Switch", () -> {
                    if (plan.lensId != null) {
                        PreferenceKeys.setCameraID(plan.lensId);
                        CameraFragment.sActiveBackCamId = plan.lensId;
                    }
                    if (plan.switchFormat) PreferenceKeys.setSaveRaw(1);
                    applied[0] = selectCaptureMode(id);
                });
                return applied[0];
            }
        }
        int previous = PreferenceKeys.getCameraModeOrdinal();
        boolean owned = cameraFragment.captureController != null
                && cameraFragment.captureController.hasOwnedVideoAttempt();
        Log.d(TAG, "MODE_PICKER guard request=" + request + " target=" + cameraMode.ordinal()
                + " saved=" + previous + " owned=" + owned);
        if (owned) {
            cameraFragment.captureController.allowCameraChange(PreferenceKeys.getCameraID());
            restoreModePickerSelection();
            Log.d(TAG, "MODE_PICKER result request=" + request + " result=REJECT_OWNED");
            return false;
        }
        if (busyForNow() && deferModeSwitch(id, cameraMode, request)) return true;
        if (modeInputUnavailable() || uiEventsListener == null) {
            restoreModePickerSelection();
            modeManagementError("Mode selection is unavailable");
            Log.w(TAG, "MODE_PICKER result request=" + request + " result=REJECT_UNAVAILABLE");
            return false;
        }
        String previousSavedMode = mSelectedSavedMode;
        if (mSavedModes != null && !id.equals(activeModeIdentity()) && !id.equals(mDefaultsOnlyModeId)) {
            try {
                // Video comes back as it was last left, on the lens now selected. Stills
                // keep their resolution and format per lens.
                SavedCameraMode remembered = cameraMode == CameraMode.VIDEO
                        ? onSelectedLens(mSavedModes.remembered(id, ""))
                        : mSavedModes.remembered(id, PreferenceKeys.getCameraID());
                if (remembered != null && remembered.baseMode() == cameraMode)
                    remembered = usableRemembered(remembered);
                if (remembered != null && remembered.baseMode() == cameraMode) {
                    CaptureController camera = cameraFragment.captureController;
                    if (camera != null && !camera.canEditCaptureConfiguration()
                            && deferModeSwitch(id, cameraMode, request)) return true;
                    pendingSwitch().cancel();
                    // if recalling fails, still switch to the mode that was asked for
                    if (recallMode(id, remembered)) return true;
                }
                var console = cameraFragment.getManualModeConsole();
                if (console != null && cameraFragment.captureController.canEditCaptureConfiguration()) {
                    mSavedModes.remember(activeModeIdentity(), SavedCameraModeCapture.capture(
                            "Previous settings", sessionMode(), cameraFragment.captureController,
                            console.getManualParamModel()));
                }
            } catch (RuntimeException error) {
                Log.w(TAG, "Cannot snapshot current mode", error);
            }
        }
        SavedCameraMode previousUndo = mSavedUndo;
        Log.d(TAG, "Current Mode:" + cameraMode.name());
        initModeState(cameraMode);
        CaptureModeOverrides.Checkpoint checkpoint = null;
        Object configurationLock = needsCaptureModeOverrides(id)
                ? cameraFragment.captureController.getPreviewRequestLock() : this;
        synchronized (configurationLock) {
            try {
                boolean overrides = needsCaptureModeOverrides(id);
                if (overrides) {
                    CaptureController camera = cameraFragment.captureController;
                    if (!camera.canEditCaptureConfiguration())
                        throw new IllegalStateException("Capture owns recipe configuration");
                    var slowMotion = CaptureModeIds.SLOW_MOTION.equals(id)
                            ? camera.slowMotionCapability() : null;
                    if (slowMotion != null && !slowMotion.available())
                        throw new IllegalStateException(slowMotion.reason());
                    var nightSky = CaptureModeIds.NIGHT_TIMELAPSE.equals(id)
                            ? camera.nightSkyTimelapseCapability() : null;
                    if (nightSky != null && !nightSky.available())
                        throw new IllegalStateException(nightSky.reason());
                    checkpoint = captureModeOverrides().checkpoint();
                    captureModeOverrides().stage(id, slowMotion, nightSky);
                    if (CaptureModeIds.SUPER_STEADY.equals(id))
                        camera.requireSuperSteadyCaptureMode();
                    if (CaptureModeIds.TIMELAPSE.equals(id) || CaptureModeIds.NIGHT_TIMELAPSE.equals(id))
                        CameraUIController.timelapseSpec(cameraMode);
                    PhotonCamera.getSettings().loadCache();
                    camera.setScreenOffRecordingRequested(PreferenceKeys.isVideoScreenOffRecording());
                    camera.beginPreviewModeChange();
                }
                if (!uiEventsListener.onCameraModeChanged(cameraMode)) {
                    if (checkpoint != null) {
                        captureModeOverrides().rollback(checkpoint);
                        PhotonCamera.getSettings().loadCache();
                        cameraFragment.captureController.setScreenOffRecordingRequested(
                                PreferenceKeys.isVideoScreenOffRecording());
                    }
                    int retained = sessionMode().ordinal();
                    initModeState(CameraMode.valueOf(retained));
                    restoreModePickerSelection();
                    Log.w(TAG, "MODE_PICKER result request=" + request + " result=REJECT_CONTROLLER");
                    return false;
                }
                if (overrides) {
                    if (previous == cameraMode.ordinal())
                        cameraFragment.captureController.restartCamera();
                    captureModeOverrides().finish(id);
                }
            } catch (IllegalArgumentException | IllegalStateException | ClassCastException | ArithmeticException error) {
                if (checkpoint != null) {
                    captureModeOverrides().rollback(checkpoint);
                    PreferenceKeys.setCameraModeOrdinal(previous);
                    PhotonCamera.getSettings().loadCache();
                    cameraFragment.captureController.setScreenOffRecordingRequested(
                            PreferenceKeys.isVideoScreenOffRecording());
                }
                mSelectedSavedMode = previousSavedMode;
                mSavedUndo = previousUndo;
                int retained = sessionMode().ordinal();
                initModeState(CameraMode.valueOf(retained));
                restoreModePickerSelection();
                Log.e(TAG, "Capture recipe could not be applied: " + id, error);
                modeManagementError(error.getMessage(), R.string.capture_mode_apply_failed);
                Log.w(TAG, "MODE_PICKER result request=" + request + " result=REJECT_UNAVAILABLE");
                return false;
            }
            pendingSwitch().cancel();
            mDefaultsOnlyModeId = null;
            mSelectedSavedMode = null;
            if (mSavedModes != null) mSavedModes.selectedPreset(null);
            mSavedUndo = null;
            rememberFamilyMode(cameraMode);
            rebuildModePicker();
            refreshQuickControls();
            Log.d(TAG, "MODE_PICKER commit request=" + request + " mode="
                    + PreferenceKeys.getCameraModeOrdinal() + " result="
                    + (previous == cameraMode.ordinal() ? "MODE_RETAINED" : "PREFERENCE_COMMIT"));
            return true;
        }
    }

    private void toggleConstraints(CameraMode mode) {
        // The viewport and control anchors follow the saved photo format, not a
        // temporary VIDEO selection. Its full image fits inside that viewport.
        boolean widePhoto = PhotonCamera.getSettings().aspect169;
        cameraFragment.cameraFragmentBinding.getUimodel().setViewfinderAspectRatio(
                widePhoto || mode == CameraMode.RAWVIDEO ? "9:16" : "3:4");
        if (mode == CameraMode.VIDEO) {
            if (widePhoto) setVideoDummyAspect();
            else cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
        }
        // Taller displays already put the container below the adjusted topbar.
        if (cameraFragment.displayAspectRatio <= 16f / 9f) {
            CameraLayout holder = cameraFragment.cameraFragmentBinding.textureHolder;
            if (holder.isLandscapeLayout()) {
                holder.rememberPortraitContainerAnchor(mode == CameraMode.RAWVIDEO ? R.id.textureHolder : -1,
                        mode == CameraMode.RAWVIDEO ? -1 : R.id.layout_topbar);
                return;
            }
            ConstraintLayout.LayoutParams camera_containerLP =
                    (ConstraintLayout.LayoutParams) cameraFragment.cameraFragmentBinding
                            .textureHolder
                            .findViewById(R.id.camera_container)
                            .getLayoutParams();
            switch (mode) {
                case RAWVIDEO:
                    camera_containerLP.topToTop = R.id.textureHolder;
                    camera_containerLP.topToBottom = -1;
                    break;
                case UNLIMITED:
                case PHOTO:
                case VIDEO:
                case MOTION:
                case NIGHT:
                case PANORAMA:
                    camera_containerLP.topToTop = -1;
                    camera_containerLP.topToBottom = R.id.layout_topbar;
            }

        }

    }

    /**
     * Bottom chrome for 16:9/video layouts: no scrim behind the button row
     * so the viewfinder shows through between the buttons; the mode
     * selector's own background follows the viewfinder background option
     * (black for none, theme gradient for gradient, transparent for blurred
     * edges). Photo 4:3 layouts clear the selector and float over the themed
     * root instead.
     */
    private void applyBottomChrome(boolean scrimmed) {
        android.view.View buttons =
                cameraFragment.cameraFragmentBinding.layoutBottombar.bottomButtons.getRoot();
        android.view.View selector =
                cameraFragment.cameraFragmentBinding.layoutBottombar.modeSwitcher.getRoot();
        buttons.setBackground(null);
        if (scrimmed) {
            String bg = PreferenceKeys.getViewfinderBackground();
            if (PreferenceKeys.VIEWFINDER_BACKGROUND_GRADIENT.equals(bg)) {
                selector.setBackgroundResource(R.drawable.gradient_vector);
            } else if (PreferenceKeys.VIEWFINDER_BACKGROUND_BLUR.equals(bg)) {
                selector.setBackground(null);
            } else {
                selector.setBackgroundColor(0xFF000000);
            }
        } else {
            selector.setBackground(null);
        }
    }

    /**
     * Anchors the bottom bar below the 16:9 finder in video modes. This is the
     * same geometry the aspect169 photo mode uses; the indirection exists so
     * the intent ("16:9 video layout") reads at the call site instead of a
     * magic ratio string.
     */
    private void setVideoDummyAspect() {
        if (cameraFragment.displayAspectRatio <= 16f / 9f)
            cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
        else {
            float avg = ((4f / 3f) + (16f / 9f)) / 2f;
            cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio(String.valueOf(1.0f / avg));
        }
    }

    @Override
    public void refresh(boolean processing) {
        if (mRecallMode != null) return;
        TunableInjector.inject(this);
        if (!enableQuadRes) {
            PreferenceKeys.setQuadBayer(false);
        }
        this.topbar.setQuadAvailable(enableQuadRes);
        this.topbar.setQuadVisible(enableQuadRes);
        cameraFragment.cameraFragmentBinding.invalidateAll();
        CameraMode mode = sessionMode();
        rememberFamilyMode(mode);
        rebuildModePicker();
        currentState.reConfigureModeViews(mode);
        syncShutterDescription(mode);
        syncFpsButton(mode);
        refreshQuickControls();
        this.resetCaptureProgressBar();
        if (!processing) {
            this.activateShutterButton(true);
            this.setProcessingProgressBarIndeterminate(false);
            this.lockUIForBurst(false);
        } else if (cameraFragment.captureController != null
                && cameraFragment.captureController.hasIntervalCapture()) {
            this.activateShutterButton(false);
            this.lockUIForBurst(false);
        }
    }

    @Override
    public void setProcessingProgressBarIndeterminate(boolean indeterminate) {
        this.mProcessingProgressBar.post(() -> this.mProcessingProgressBar.setIndeterminate(indeterminate));
    }

    @Override
    public void setProcessingProgress(int progress) {
        this.mProcessingProgressBar.post(() -> {
            this.mProcessingProgressBar.setIndeterminate(false);
            this.mProcessingProgressBar.setProgress(Math.max(0, Math.min(100, progress)));
        });
    }

    @Override
    public void incrementCaptureProgressBar(int step) {
        this.mCaptureProgressBar.post(() -> this.mCaptureProgressBar.incrementProgressBy(step));
    }

    @Override
    public void resetCaptureProgressBar() {
        this.mCaptureProgressBar.post(() -> this.mCaptureProgressBar.setProgress(0));
        this.setCaptureProgressBarOpacity(0);
    }

    @Override
    public void setCaptureProgressBarOpacity(float alpha) {
        this.mCaptureProgressBar.post(() -> this.mCaptureProgressBar.setAlpha(alpha));
    }

    @Override
    public void setCaptureProgressMax(int max) {
        this.mCaptureProgressBar.post(() -> this.mCaptureProgressBar.setMax(max));
    }

    @Override
    public void showFlashButton(boolean flashAvailable) {
        this.topbar.setFlashVisible(flashAvailable);
        cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.flash_entry_layout, flashAvailable ? View.VISIBLE : GONE);
    }

    @Override
    public void lockUIForBurst(boolean requested) {
        final boolean locked = requested || (cameraFragment.captureController != null
                && (cameraFragment.captureController.hasIntervalCapture()
                || cameraFragment.captureController.hasPanoramaCapture()
                || cameraFragment.captureController.hasHyperlapseRender()
                || cameraFragment.captureController.hasSuperSteadyRender()));
        mBurstLocked = locked;
        if (cameraFragment.cameraFragmentBinding != null) {
            CameraLayout layout = cameraFragment.cameraFragmentBinding.textureHolder;
            layout.post(() -> layout.setIntervalCaptureInputLocked(cameraFragment.captureController != null
                    && cameraFragment.captureController.hasIntervalCapture()));
        }
        if (locked && mMoreModes != null) mMoreModes.close();
        if (locked) closeQuickControls();

        // Lock/unlock bottom bar buttons (except shutter button)
        if (this.bottombuttons != null) {
                this.bottombuttons.galleryImageButton.post(() -> this.bottombuttons.galleryImageButton.setEnabled(!locked));
            // Note: shutter button remains enabled for burst control
        }

        // Lock/unlock mode picker
        if (this.mModePicker != null) {
            this.mModePicker.post(() -> this.mModePicker.setEnabled(!locked));
        }

        // Lock/unlock aux buttons container - disable touch events
        if (cameraFragment.cameraFragmentBinding != null) {
            cameraFragment.cameraFragmentBinding.auxButtonsContainer.post(() -> {
                cameraFragment.cameraFragmentBinding.auxButtonsContainer.setEnabled(!locked);
                cameraFragment.auxButtonsViewModel.setEnabled(!locked);
            });
        }

        // Lock/unlock settings bar - disable touch events and reduce alpha
        if (cameraFragment.cameraFragmentBinding != null) {
            cameraFragment.cameraFragmentBinding.settingsBar.post(() -> {
                cameraFragment.cameraFragmentBinding.settingsBar.setEnabled(!locked);
            });
        }

        // Lock/unlock manual mode console - disable swipe gestures
        if (cameraFragment.cameraFragmentBinding != null) {
            cameraFragment.cameraFragmentBinding.manualMode.post(() -> {
                cameraFragment.cameraFragmentBinding.manualMode.setEnabled(!locked);
            });
        }

        // Lock/unlock touch focus by disabling the swipe controls
        if (cameraFragment.textureView != null) {
            // Disable touch events on the texture view to prevent focus/swipe during burst
            cameraFragment.textureView.post(() -> cameraFragment.textureView.setEnabled(!locked));
        }
    }

    @Override
    public void setCameraUIEventsListener(CameraUIEventsListener cameraUIEventsListener) {
        this.uiEventsListener = cameraUIEventsListener;
    }

    @Override
    public void updateVideoRecordingInfo(long elapsedMs, long estimatedBytes, long availableBytes) {
        if (mVideoRecordingInfo == null) return;
        long generation = mShutterRecordingGeneration;
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        long totalSeconds = elapsedMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        double estimatedGiB = estimatedBytes / 1_073_741_824.0;
        double availableGiB = availableBytes / 1_073_741_824.0;
        var resources = mVideoRecordingInfo.getResources();
        String text = resources.getString(R.string.video_recording_badge, minutes, seconds,
                estimatedGiB, availableGiB);
        String description = resources.getString(R.string.video_recording_badge_description,
                minutes, seconds, estimatedGiB, availableGiB);
        mVideoRecordingInfo.post(() -> {
            if (mDestroyed || generation != mShutterRecordingGeneration
                    || mode != PhotonCamera.getSettings().selectedMode
                    || (mode == CameraMode.RAWVIDEO && !mShutterRecording)) return;
            mVideoRecordingInfo.setText(text);
            mVideoRecordingInfo.setContentDescription(description);
            showRecordingBadge(true);
        });
    }

    @Override
    public void setVideoRecordingInfoVisible(boolean visible) {
        if (mVideoRecordingInfo == null) return;
        mVideoRecordingInfo.post(() -> {
            if (!mDestroyed) showRecordingBadge(visible);
        });
    }

    private void showRecordingBadge(boolean visible) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (mVideoRecordingInfo.getVisibility() == visibility) return;
        mVideoRecordingInfo.setVisibility(visibility);
    }

    @Override
    public void destroy() {
        mDestroyed = true;
        mHoldGate.cancel();
        if (mHoldPoll != null) mShutterButton.removeCallbacks(mHoldPoll);
        mHoldPoll = null;
        cancelSavedRecall();
        cancelSavedUndoRetry();
        if (mAutoParams != null && mAutoObserver != null) mAutoParams.deleteObserver(mAutoObserver);
        if (mControls != null) mControls.destroy();
        closeQuickControls();
        restoreModePickerSelection();
        if (mMoreModes != null) mMoreModes.close();
        topbar = null;
        bottombuttons = null;
    }

    void refreshCaptureSettings() {
        if (mDestroyed) return;
        cameraFragment.refreshCaptureSettingsEntries();
        syncFpsButton(sessionMode());
        refreshQuickControls();
    }

    private boolean externalImageCaptureSession() {
        return cameraFragment.activity instanceof CameraActivity
                && ((CameraActivity) cameraFragment.activity).isExternalImageCaptureRequest();
    }

    private CameraMode sessionMode() {
        return externalImageCaptureSession()
                ? CameraMode.PHOTO
                : CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
    }

    void refreshQuickControls() {
        if (mDestroyed || mQuickSettings == null) return;
        mQuickSettings.applyBestDefaults();
        mQuickControls.refresh();
        if (mControls != null) mControls.refresh();
        updateConfigurationHud(null);
    }

    @Override
    public void closeQuickControls() {
        if (mQuickControls != null) mQuickControls.setVisibility(View.GONE);
        cameraFragment.onQuickControlsVisibilityChanged();
    }

    @Override
    public boolean isControlAdjusterOpen() { return mControls != null && mControls.isAdjusterOpen(); }

    @Override
    public void closeControlAdjuster() { if (mControls != null) mControls.closeAdjuster(); }

    @Override
    public boolean areQuickControlsVisible() {
        return mQuickControls != null && mQuickControls.getVisibility() == View.VISIBLE;
    }

    @Override
    public void updateConfigurationHud(android.hardware.camera2.CaptureResult result) {
        if (!mDestroyed && mQuickSettings != null)
            mConfigurationHud.setText(mQuickSettings.configurationLabel(result));
    }

    private void syncFpsButton(CameraMode mode) {
        try {
            if (mode == CameraMode.VIDEO && PreferenceKeys.isVideoLab()) {
                cameraFragment.cameraFragmentBinding.layoutTopbar.fpsToggleButton
                        .setVideoLabFpsState(PreferenceKeys.getVideoLabFps());
                cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                        R.id.fps_entry_layout, View.GONE);
            } else {
                cameraFragment.cameraFragmentBinding.layoutTopbar.fpsToggleButton
                        .setFpsModeState(mode != CameraMode.VIDEO && PreferenceKeys.getFpsMode() >= 4
                                ? 0 : PreferenceKeys.getFpsMode());
                if (mode == CameraMode.VIDEO) {
                    cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                            R.id.fps_entry_layout, View.VISIBLE);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "syncFpsButton failed", e);
        }
    }

    public class VideoModeState implements CameraModeState {
        @Override
        public void reConfigureModeViews(CameraMode mode) {
            boolean hyperlapse = PreferenceKeys.isHyperlapse();
            topbar.setEisVisible(!hyperlapse);
            // cameraUIView.cameraFragmentBinding.textureHolder.setBackgroundResource(R.drawable.gradient_vector_video);
            // Frame rate shares the timer slot; optional Quad keeps its space.
            topbar.setQuadVisible(false);
            topbar.setFpsVisible(true);
            topbar.setTimerVisible(false);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.timer_entry_layout, View.GONE);
            // Video mode: RAW, Quad Bayer, Battery Saver and Exposure bracketing do not apply.
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.saveraw_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.quad_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.batterysaver_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.bracketing_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.eis_entry_layout, hyperlapse ? View.GONE : View.VISIBLE);
            attachRecordButton();
            // VIDEO has its own REC badge (video_recording_info); the photo
            // countdown timer and burst progress ring do not apply here.
            cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.GONE);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar.setVisibility(View.GONE);
            setVideoRecordingInfoVisible(false);
            applyBottomChrome(true);
            cameraFragment.cameraFragmentBinding.getRoot().setBackgroundResource(R.drawable.gradient_vector_video);

            toggleConstraints(mode);
        }
    }

    //
    public class UnlimitedModeState implements CameraModeState {
        @Override
        public void reConfigureModeViews(CameraMode mode) {
            topbar.setFpsVisible(false);
            topbar.setTimerVisible(false);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.timer_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.saveraw_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.batterysaver_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.bracketing_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.quad_entry_layout, enableQuadRes ? View.VISIBLE : View.GONE);
            attachRecordButton();
            if (mode == CameraMode.RAWVIDEO) {
                cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.GONE);
                cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar.setVisibility(View.GONE);
            } else {
                cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.VISIBLE);
                cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar.setVisibility(View.VISIBLE);
                setVideoRecordingInfoVisible(false);
            }
            if(PhotonCamera.getSettings().aspect169 || mode == CameraMode.RAWVIDEO) {
                // 16:9 video-style layout; see setVideoDummyAspect().
                setVideoDummyAspect();
                applyBottomChrome(true);
                cameraFragment.cameraFragmentBinding.getRoot().setBackgroundResource(R.drawable.gradient_vector_video);
            } else {
                cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
                applyBottomChrome(false);
                cameraFragment.cameraFragmentBinding.getRoot().setBackground(Utilities.resolveDrawable(cameraFragment.requireActivity(), R.attr.cameraFragmentBackground));
            }
            toggleConstraints(mode);
        }
    }

    //
    public class PhotoMotionModeState implements CameraModeState {
        @Override
        public void reConfigureModeViews(CameraMode mode) {
            topbar.setEisVisible(true);
            topbar.setQuadVisible(enableQuadRes);
            topbar.setFpsVisible(false);
            topbar.setTimerVisible(true);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.VISIBLE);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar.setVisibility(View.VISIBLE);
            setVideoRecordingInfoVisible(false);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.eis_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.timer_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.hdrx_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.saveraw_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.batterysaver_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.bracketing_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.quad_entry_layout, enableQuadRes ? View.VISIBLE : View.GONE);
            mShutterButton.setBackground(mShutterMorph);
            //cameraFragment.cameraFragmentBinding.layoutBottombar.layoutBottombar.setBackground(null);
            //cameraFragment.cameraFragmentBinding.getRoot().setBackground(Utilities.resolveDrawable(cameraFragment.requireActivity(), R.attr.cameraFragmentBackground));

            if(PhotonCamera.getSettings().aspect169) {
                // Set the dummy view's aspect ratio to 16:9
                if(cameraFragment.displayAspectRatio <= 16f / 9f)
                    cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
                else {
                    float avg = ((4f/3f) + (16f / 9f)) / 2f;
                    cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio(String.valueOf(1.0f/avg));
                    //cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("0.580");
                }
                applyBottomChrome(true);
                cameraFragment.cameraFragmentBinding.getRoot().setBackgroundResource(R.drawable.gradient_vector_video);
            } else {
                cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
                applyBottomChrome(false);
                cameraFragment.cameraFragmentBinding.getRoot().setBackground(Utilities.resolveDrawable(cameraFragment.requireActivity(), R.attr.cameraFragmentBackground));
            }

            toggleConstraints(mode);
        }
    }

    public class NightModeState implements CameraModeState {
        @Override
        public void reConfigureModeViews(CameraMode mode) {
            topbar.setEisVisible(false);
            topbar.setFpsVisible(false);
            topbar.setTimerVisible(true);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.VISIBLE);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar.setVisibility(View.VISIBLE);
            setVideoRecordingInfoVisible(false);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.eis_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.fps_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.timer_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.saveraw_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.batterysaver_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.bracketing_entry_layout, View.VISIBLE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(R.id.quad_entry_layout, enableQuadRes ? View.VISIBLE : View.GONE);
            mShutterButton.setBackground(mShutterMorph);
            if(PhotonCamera.getSettings().aspect169) {
                // Set the dummy view's aspect ratio to 16:9
                if(cameraFragment.displayAspectRatio <= 16f / 9f)
                    cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
                else {
                    float avg = ((4f/3f) + (16f / 9f)) / 2f;
                    cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio(String.valueOf(1.0f/avg));
                    //cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("0.580");
                }
                applyBottomChrome(true);
                cameraFragment.cameraFragmentBinding.getRoot().setBackgroundResource(R.drawable.gradient_vector_video);
            } else {
                cameraFragment.cameraFragmentBinding.getUimodel().setDummyAspectRatio("3:4");
                applyBottomChrome(false);
                cameraFragment.cameraFragmentBinding.getRoot().setBackground(Utilities.resolveDrawable(cameraFragment.requireActivity(), R.attr.cameraFragmentBackground));
            }

            toggleConstraints(mode);
        }
    }

    public class PanoramaModeState extends PhotoMotionModeState {
        @Override
        public void reConfigureModeViews(CameraMode mode) {
            super.reConfigureModeViews(mode);
            topbar.setTimerVisible(false);
            topbar.setQuadVisible(false);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.frameTimer.setVisibility(View.GONE);
            cameraFragment.cameraFragmentBinding.layoutViewfinder.panoramaGuide.setVisibility(View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.timer_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.saveraw_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.bracketing_entry_layout, View.GONE);
            cameraFragment.cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.quad_entry_layout, View.GONE);
            attachRecordButton();
            toggleConstraints(mode);
        }
    }

}
