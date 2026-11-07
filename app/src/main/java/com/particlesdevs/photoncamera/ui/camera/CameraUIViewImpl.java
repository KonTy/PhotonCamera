package com.particlesdevs.photoncamera.ui.camera;

import android.os.Bundle;
import android.widget.TextView;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.Log;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.databinding.LayoutBottombuttonsBinding;
import com.particlesdevs.photoncamera.databinding.LayoutMainTopbarBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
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
    private long mShutterRecordingGeneration;
    private CameraMode mShutterDescriptionMode;
    private QuickModeOrder mQuickModes;
    private MoreModesScreen mMoreModes;
    private boolean mBurstLocked;
    private boolean mDestroyed;
    private CameraMode mLastPhotoMode = CameraMode.PHOTO;
    private CameraMode mLastVideoMode = CameraMode.VIDEO;
    private CameraQuickSettings mQuickSettings;
    private CameraQuickControlsView mQuickControls;
    private TextView mConfigurationHud;

    CameraUIViewImpl(CameraFragment cameraFragment) {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_UI_CONSTRUCTOR_BEGIN);
        this.cameraFragment = cameraFragment;
        this.topbar = cameraFragment.cameraFragmentBinding.layoutTopbar;
        this.bottombuttons = cameraFragment.cameraFragmentBinding.layoutBottombar.bottomButtons;
        this.mCaptureProgressBar = cameraFragment.cameraFragmentBinding.layoutViewfinder.captureProgressBar;
        this.mProcessingProgressBar = bottombuttons.processingProgressBar;
        this.mShutterButton = bottombuttons.shutterButton;
        this.mShutterMorph = MorphShapeDrawable.shutter(cameraFragment.requireContext());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_SHUTTER_MORPH_READY);
        this.mRecordDrawable = new RecordButtonDrawable(cameraFragment.requireContext());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_RECORD_DRAWABLE_READY);
        this.mModePicker = cameraFragment.cameraFragmentBinding.layoutBottombar.modeSwitcher.modePickerView;
        this.mVideoRecordingInfo = cameraFragment.cameraFragmentBinding.getRoot().findViewById(R.id.video_recording_info);
        this.initListeners();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_LISTENERS_READY);
        this.initModeSwitcher();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_MODE_PICKER_READY);
        this.currentState = new PhotoMotionModeState(); //init mode
        initModeState(CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal()));
        View root = cameraFragment.cameraFragmentBinding.getRoot();
        mQuickControls = root.findViewById(R.id.capture_quick_controls);
        mConfigurationHud = root.findViewById(R.id.capture_configuration_hud);
        if (mQuickControls != null && mConfigurationHud != null) {
            mQuickSettings = new CameraQuickSettings(cameraFragment, this);
            mQuickControls.bind(mQuickSettings, this::closeQuickControls);
            root.findViewById(R.id.capture_fn_button).setOnClickListener(v -> {
                if (mQuickControls.getVisibility() == View.VISIBLE) closeQuickControls();
                else if (allowModeManagement()) {
                    mQuickControls.show();
                    cameraFragment.onQuickControlsVisibilityChanged();
                }
            });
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
            default:
                currentState = new PhotoMotionModeState();
                break;
        }
        currentState.reConfigureModeViews(mode);
        syncShutterDescription(mode);
        syncFpsButton(mode);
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
        CameraMode selected = CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
        rememberFamilyMode(selected);
        try {
            saved = PreferenceKeys.getQuickModes();
            mQuickModes = QuickModeOrder.load(saved, selected);
        } catch (IllegalArgumentException | ClassCastException error) {
            Log.e(TAG, "Invalid saved quick modes", error);
            PhotonCamera.showToast(R.string.mode_management_invalid);
            mQuickModes = QuickModeOrder.load(null, selected);
        }
        this.mModePicker.setSaveEnabled(false);
        this.mModePicker.setOverScrollMode(View.OVER_SCROLL_NEVER);
        this.mModePicker.setOnItemSelectedListener(this::selectQuickMode);
        rebuildModePicker();
    }

    QuickModeOrder quickModes() { return mQuickModes; }

    String modeName(CameraMode mode) {
        return cameraFragment.getString(CameraMode.nameIds()[mode.ordinal()]);
    }

    private void rebuildModePicker() {
        mModePicker.setValues(new CharSequence[]{modeName(CameraMode.PHOTO), modeName(CameraMode.VIDEO)});
        restoreModePickerSelection();
    }

    private void restoreModePickerSelection() {
        mModePicker.setSelectedItem(videoFamily(CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal())) ? 1 : 0);
    }

    void selectQuickMode(int index) {
        if (index == 0 || index == 1) {
            switchToMode(index == 0 ? mLastPhotoMode : mLastVideoMode);
        } else {
            restoreModePickerSelection();
            modeManagementError("Invalid displayed mode index " + index);
        }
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
                || CaptureController.isProcessing || mBurstLocked || mDestroyed
                || com.particlesdevs.photoncamera.capture.RawCaptureOwner.busy();
    }

    boolean allowModeManagement() {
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

    boolean selectMoreMode(CameraMode mode) {
        if (!allowModeManagement()) return false;
        // Cancel picker posts before a mode not displayed in the quick bar is admitted.
        restoreModePickerSelection();
        long request = mModePicker.beginExternalSelection(mode.name());
        return switchToMode(mode, request);
    }

    void moreModesClosed(MoreModesScreen screen) {
        if (mMoreModes == screen) mMoreModes = null;
    }

    @Override
    public void activateShutterButton(boolean status) {
        this.mShutterButton.post(() -> {
            CaptureController camera = cameraFragment.captureController;
            boolean active = camera != null && camera.isIntervalCaptureActive();
            boolean retiring = camera != null && camera.hasIntervalCapture() && !active;
            this.mShutterButton.setActivated(active || (status && !retiring));
            this.mShutterButton.setClickable(active || (status && !retiring));
        });
    }

    @Override
    public void setShutterRecording(boolean recording) {
        long generation = ++mShutterRecordingGeneration;
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        if (mRecordDrawable != null) {
            mRecordDrawable.setRecording(recording);
        }
        if (mShutterButton != null) {
            ImageButton button = mShutterButton;
            button.post(() -> {
                if (generation != mShutterRecordingGeneration
                        || PhotonCamera.getSettings().selectedMode != mode) return;
                if (mode == CameraMode.VIDEO) {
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
                            || cameraFragment.captureController.onUnlimited);
            updateShutterDescription(mode, recording);
        }
    }

    private void updateShutterDescription(CameraMode mode, boolean recording) {
        boolean still = mode == CameraMode.PHOTO || mode == CameraMode.MOTION
                || mode == CameraMode.NIGHT;
        mShutterButton.setContentDescription(cameraFragment.getString(still
                ? R.string.take_photo_desc
                : recording ? R.string.stop_recording_desc : R.string.record_video_desc));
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
                        || cameraFragment.captureController.onUnlimited);
        setShutterRecording(recording);
    }


    private boolean switchToMode(CameraMode cameraMode) {
        return switchToMode(cameraMode, mModePicker.getSelectionRequestId());
    }

    private boolean switchToMode(CameraMode cameraMode, long request) {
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
        if (modeInputUnavailable() || uiEventsListener == null) {
            restoreModePickerSelection();
            modeManagementError("Mode selection is unavailable");
            Log.w(TAG, "MODE_PICKER result request=" + request + " result=REJECT_UNAVAILABLE");
            return false;
        }
        Log.d(TAG, "Current Mode:" + cameraMode.name());
        initModeState(cameraMode);
        if (!uiEventsListener.onCameraModeChanged(cameraMode)) {
            int retained = PreferenceKeys.getCameraModeOrdinal();
            initModeState(CameraMode.valueOf(retained));
            restoreModePickerSelection();
            Log.w(TAG, "MODE_PICKER result request=" + request + " result=REJECT_CONTROLLER");
            return false;
        }
        rememberFamilyMode(cameraMode);
        rebuildModePicker();
        refreshQuickControls();
        Log.d(TAG, "MODE_PICKER commit request=" + request + " mode="
                + PreferenceKeys.getCameraModeOrdinal() + " result="
                + (previous == cameraMode.ordinal() ? "MODE_RETAINED" : "PREFERENCE_COMMIT"));
        return true;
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
        TunableInjector.inject(this);
        if (!enableQuadRes) {
            PreferenceKeys.setQuadBayer(false);
        }
        this.topbar.setQuadAvailable(enableQuadRes);
        this.topbar.setQuadVisible(enableQuadRes);
        cameraFragment.cameraFragmentBinding.invalidateAll();
        CameraMode mode = CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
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
                && cameraFragment.captureController.hasIntervalCapture());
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
                // Also set alpha to visually indicate disabled state
                cameraFragment.cameraFragmentBinding.auxButtonsContainer.setAlpha(locked ? 0.5f : 1.0f);
                cameraFragment.auxButtonsViewModel.setEnabled(!locked);
            });
        }

        // Lock/unlock settings bar - disable touch events and reduce alpha
        if (cameraFragment.cameraFragmentBinding != null) {
            cameraFragment.cameraFragmentBinding.settingsBar.post(() -> {
                cameraFragment.cameraFragmentBinding.settingsBar.setEnabled(!locked);
                cameraFragment.cameraFragmentBinding.settingsBar.setAlpha(locked ? 0.5f : 1.0f);
            });
        }

        // Lock/unlock manual mode console - disable swipe gestures
        if (cameraFragment.cameraFragmentBinding != null) {
            cameraFragment.cameraFragmentBinding.manualMode.post(() -> {
                cameraFragment.cameraFragmentBinding.manualMode.setEnabled(!locked);
                cameraFragment.cameraFragmentBinding.manualMode.setAlpha(locked ? 0.5f : 1.0f);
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
    @android.annotation.SuppressLint("DefaultLocale")
    public void updateVideoRecordingInfo(long elapsedMs, long estimatedBytes, long availableBytes) {
        if (mVideoRecordingInfo == null) return;
        long totalSeconds = elapsedMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        double estimatedGB = estimatedBytes / 1_073_741_824.0;
        double availableGB = availableBytes / 1_073_741_824.0;
        String text = String.format("● REC %02d:%02d  %.2f/%.1f GB", minutes, seconds, estimatedGB, availableGB);
        mVideoRecordingInfo.post(() -> {
            mVideoRecordingInfo.setText(text);
            mVideoRecordingInfo.setVisibility(View.VISIBLE);
        });
    }

    @Override
    public void setVideoRecordingInfoVisible(boolean visible) {
        if (mVideoRecordingInfo == null) return;
        mVideoRecordingInfo.post(() ->
                mVideoRecordingInfo.setVisibility(visible ? View.VISIBLE : View.GONE));
    }

    @Override
    public void destroy() {
        mDestroyed = true;
        closeQuickControls();
        restoreModePickerSelection();
        if (mMoreModes != null) mMoreModes.close();
        topbar = null;
        bottombuttons = null;
    }

    void refreshCaptureSettings() {
        if (mDestroyed) return;
        cameraFragment.refreshCaptureSettingsEntries();
        syncFpsButton(CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal()));
        refreshQuickControls();
    }

    void refreshQuickControls() {
        if (mDestroyed || mQuickSettings == null) return;
        mQuickControls.refresh();
        updateConfigurationHud(null);
    }

    @Override
    public void closeQuickControls() {
        if (mQuickControls != null) mQuickControls.setVisibility(View.GONE);
        cameraFragment.onQuickControlsVisibilityChanged();
    }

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
                        .setFpsModeState(PreferenceKeys.getFpsMode());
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
            topbar.setEisVisible(true);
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

}
