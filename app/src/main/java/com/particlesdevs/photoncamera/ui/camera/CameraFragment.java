/*
 *
 *  PhotonCamera
 *  CameraFragment.java
 *  Copyright (C) 2020 - 2021  Eszdman
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 */

package com.particlesdevs.photoncamera.ui.camera;
import com.particlesdevs.photoncamera.util.UserMessages;
import android.graphics.Bitmap;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.RectF;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;

import com.particlesdevs.photoncamera.ui.camera.views.PanoramaGuideView;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.HorizonIndicatorView;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderHudView;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.manual.ParamController;
import android.util.Size;
import android.util.SizeF;
import android.view.LayoutInflater;
import android.view.View;
import android.animation.LayoutTransition;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.BackEventCompat;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.databinding.DataBindingUtil;
import androidx.databinding.Observable;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.particlesdevs.photoncamera.BR;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CameraReflectionApi;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.DiagnosticWriteScope;
import com.particlesdevs.photoncamera.capture.CaptureEventsListener;
import com.particlesdevs.photoncamera.capture.PanoramaCaptureSession;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualInstanceProvider;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;
import com.particlesdevs.photoncamera.circularbarlib.model.ManualModeModel;
import com.particlesdevs.photoncamera.circularbarlib.ui.Binding;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.ManualPaletteBackground;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.KnobView;
import com.particlesdevs.photoncamera.circularbarlib.util.Motion;
import com.particlesdevs.photoncamera.control.Swipe;
import com.particlesdevs.photoncamera.control.AutoFocusStateLabel;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.gallery.ui.GalleryActivity;
import com.particlesdevs.photoncamera.pro.SupportedDevice;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.parameters.ColorTemperatureConverter;
import com.particlesdevs.photoncamera.processing.parameters.ExposureIndex;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.ui.camera.binding.CustomBinding;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.*;
import com.particlesdevs.photoncamera.ui.camera.views.LensZoomBarController;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderEdgeBlurController;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.MainRenderer;
import com.particlesdevs.photoncamera.ui.camera.views.settingsbar.SettingsBarLayout;
import com.particlesdevs.photoncamera.util.BlurSupport;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.SurfaceViewOverViewfinder;
import com.particlesdevs.photoncamera.ui.settings.SettingsActivity;
import com.particlesdevs.photoncamera.util.SecureCameraHelper;
import com.particlesdevs.photoncamera.util.SystemBarsHelper;
import com.particlesdevs.photoncamera.util.log.Logger;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Observer;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class CameraFragment extends Fragment {
    public static final int REQUEST_CAMERA_PERMISSION = 1;
    /** Request code for the lockscreen gallery device-credential confirmation. */
    private static final int REQUEST_UNLOCK_GALLERY = 9001;
    public static final String FRAGMENT_DIALOG = "dialog";
    /**
     * Tag for the {@link Log}.
     */
    private static final String TAG = CameraFragment.class.getSimpleName();
    private static final String ACTIVE_BACKCAM_ID = "ACTIVE_BACKCAM_ID"; //key for savedInstanceState
    private static final String ACTIVE_FRONTCAM_ID = "ACTIVE_FRONTCAM_ID"; //key for savedInstanceState
    private static final String NOTIFICATION_CHANNEL_ID = "NOTIFICATION_CHANNEL_ID";
    /**
     * sActiveBackCamId is either
     * = 0 or camera_id stored in SharedPreferences in case of fresh application Start; or
     * = camera id set from {@link CameraFragment#onViewStateRestored(Bundle)} if Activity re-created due to configuration change.
     * it will NEVER be = 1 *assuming* that 1 is the id of Front Camera on most devices
     */
    public static String sActiveBackCamId = "0";
    public static String sActiveFrontCamId = "1";
    public static CameraMode mSelectedMode;
    private final Field[] metadataFields = CameraReflectionApi.getAllMetadataFields();
    private final int NOTIFICATION_ID = 1;
    /*
    private final ExecutorService processExecutorService = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ProcessingThread");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });*/
    private final ExecutorService processExecutorService = Executors.newFixedThreadPool(2);
    public SurfaceViewOverViewfinder surfaceView;
    public Map<String, CameraLensData> mCameraLensDataMap;
    /** Logical members driving the pill/zoom in video logical mode (empty when inactive). */
    private List<com.particlesdevs.photoncamera.api.LogicalCameraResolver.Member> mVideoLogicalMembers =
            new ArrayList<>();
    public Activity activity;
    private TimerFrameCountViewModel timerFrameCountViewModel;
    private CameraUIView mCameraUIView;
    private CameraUIController mCameraUIEventsListener;
    private Bitmap panoramaLiveFrame;
    private boolean panoramaLiveBusy;

    public CameraUIView getCameraUIView() {
        return mCameraUIView;
    }    public CaptureController captureController;
    private CameraFragmentViewModel cameraFragmentViewModel;
    public AuxButtonsViewModel auxButtonsViewModel;
    public CameraFragmentBinding cameraFragmentBinding;
    private TouchFocus mTouchFocus;
    public Swipe mSwipe;
    private LensZoomBarController lensZoomBarController;
    private ViewfinderEdgeBlurController edgeBlurController;
    // Created on an AsyncTask thread in onResume and consumed from the camera
    // callback threads; volatile + local-copy access keeps them consistent.
    private volatile MediaPlayer burstPlayer;
    private volatile MediaPlayer endPlayer;
    public GLPreview textureView;
    private NotificationManagerCompat notificationManager;
    private SettingsManager settingsManager;
    private SupportedDevice supportedDevice;
    private SettingsBarEntryProvider settingsBarEntryProvider;
    private ManualModeConsole manualModeConsole;
    public float displayAspectRatio;
    private HorizonIndicatorView mHorizonIndicatorView;
    private ViewfinderHudView mViewfinderHudView;
    /**
     * True while running over the keyguard. Gallery shows no pre-lock content and
     * settings entry points are disabled until {@link #onSecureSessionChanged(boolean)}
     * clears it after unlock.
     */
    private boolean secureSession = false;

    public CameraFragment() {
        Log.v(TAG, "fragment created");
    }

    public static CameraFragment newInstance() {
        return new CameraFragment();
    }

    public TouchFocus getTouchFocus() {
        return mTouchFocus;
    }

    boolean startHardwareHold() {
        return mCameraUIView instanceof CameraUIViewImpl ui && ui.startHardwareHold();
    }

    void endHardwareHold() {
        if (mCameraUIView instanceof CameraUIViewImpl ui) ui.endHardwareHold();
    }

    /** One zoom step from a hardware key, with a tick where a lens starts. */
    void stepHardwareZoom(int direction) {
        if (captureController == null || lensZoomBarController == null
                || captureController.processingHoldsCamera()
                || (manualModeConsole != null && manualModeConsole.isPanelVisible())) return;
        float from = captureController.getZoomRatio();
        float to = HardwareZoomStep.next(from, direction, captureController.getNativeZooms(),
                captureController.getMinZoom(), captureController.getMaxZoom());
        if (to == from) return;
        captureController.setZoom(to, 0.5f, 0.5f, false);
        float ratio = captureController.getZoomRatio();
        cameraFragmentViewModel.setZoomRatio(ratio);
        cameraFragmentViewModel.setZoomOffNative(!captureController.isZoomOnNative(ratio));
        lensZoomBarController.onPinchGesture();
        if (captureController.isZoomOnNative(ratio) && getView() != null) {
            getView().performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    public boolean processHardwareFocus() {
        return mTouchFocus != null && mTouchFocus.processHardwareFocus();
    }

    public CaptureController getCaptureController() {
        return captureController;
    }

    public ManualModeConsole getManualModeConsole() {
        return manualModeConsole;
    }

    private void installManualLabelGestures() {
        if (!(manualModeConsole instanceof ManualModeConsoleImpl console)) {
            throw new IllegalStateException("Manual console has no parameter reset support");
        }
        for (int id : new int[]{R.id.focus_option_tv, R.id.exposure_option_tv, R.id.iso_option_tv,
                R.id.ev_option_tv, R.id.wb_option_tv}) {
            View label = cameraFragmentBinding.manualMode.findViewById(id);
            if (label == null) throw new IllegalStateException("Manual parameter label is missing");
            ManualLabelGesture.install(label, () -> console.supportsAutoReset(id));
        }
    }

    public CameraFragmentViewModel getCameraFragmentViewModel() {
        return cameraFragmentViewModel;
    }

    private final UiOrientation uiOrientation = new UiOrientation();
    private final WindowOrientationPolicy windowOrientation = new WindowOrientationPolicy();
    private ContentRotator contentRotator;
    private int uiDisplayRotation = -1;
    private android.view.OrientationEventListener uiOrientationListener;
    // Test hook: `am broadcast -a <action> --ei degrees N` stands in for the sensor, -1 returns control to it.
    private static final String UI_ORIENTATION_TEST_ACTION = "com.particlesdevs.photoncamera.UI_ORIENTATION_TEST";
    private android.content.BroadcastReceiver uiOrientationTestReceiver;
    private boolean uiOrientationOverride;

    int uiRotationDegrees() {
        return uiOrientation.viewRotation();
    }

    private int currentDisplayRotation() {
        return activity.getWindowManager().getDefaultDisplay().getRotation();
    }

    /** Pushes the in-place control rotation to the views and overlays that follow it. */
    private void applyUiRotation(boolean animate) {
        if (cameraFragmentBinding == null || cameraFragmentViewModel == null) return;
        int degrees = uiOrientation.viewRotation();
        android.util.Log.i("PhotonUiOrientation", "labels rotation=" + degrees + " deviceQuarter="
                + uiOrientation.deviceQuarter() + " display=" + currentDisplayRotation()
                + " windowReverse=" + windowOrientation.isReverse());
        if (activity instanceof CameraActivity host) host.excludeUprightBottomEdge(degrees);
        CameraFragmentModel model = cameraFragmentViewModel.getCameraFragmentModel();
        model.setDuration(animate ? 220 : 0);
        model.setOrientation(degrees);
        cameraFragmentBinding.executePendingBindings();
        if (contentRotator == null) contentRotator = new ContentRotator(cameraFragmentBinding.getRoot());
        contentRotator.setRotation(degrees, animate);
        if (mViewfinderHudView != null) mViewfinderHudView.setOrientation(degrees);
        if (mTouchFocus != null) mTouchFocus.setOrientation(degrees);
        if (mCameraUIView instanceof CameraUIViewImpl implementation) implementation.onUiRotation(degrees);
    }

    private void startUiOrientation() {
        uiOrientationOverride = false;
        if (uiOrientationListener == null) {
            uiOrientationListener = new android.view.OrientationEventListener(activity) {
                @Override
                public void onOrientationChanged(int degrees) {
                    if (activity == null || uiOrientationOverride) return;
                    if (windowOrientation.update(degrees) && activity instanceof CameraActivity) {
                        ((CameraActivity) activity).setWindowReverse(windowOrientation.isReverse());
                    }
                    if (uiOrientation.update(degrees, currentDisplayRotation())) applyUiRotation(true);
                }
            };
        }
        if (uiOrientationListener.canDetectOrientation()) uiOrientationListener.enable();
        if (uiOrientationTestReceiver == null) {
            uiOrientationTestReceiver = new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(android.content.Context context, Intent intent) {
                    int degrees = intent.getIntExtra("degrees", -1);
                    uiOrientationOverride = degrees >= 0;
                    if (uiOrientationOverride && uiOrientation.update(degrees, currentDisplayRotation())) {
                        applyUiRotation(true);
                    }
                }
            };
            ContextCompat.registerReceiver(activity, uiOrientationTestReceiver,
                    new android.content.IntentFilter(UI_ORIENTATION_TEST_ACTION), ContextCompat.RECEIVER_EXPORTED);
        }
    }

    private void stopUiOrientation() {
        if (uiOrientationListener != null) uiOrientationListener.disable();
        if (uiOrientationTestReceiver != null) {
            activity.unregisterReceiver(uiOrientationTestReceiver);
            uiOrientationTestReceiver = null;
        }
    }

    public void onDisplayRotationChanged() {
        if (getView() == null || cameraFragmentBinding == null || captureController == null
                || cameraFragmentViewModel == null) return;
        int display = currentDisplayRotation();
        // The window keeps the controls upright when it rotates, so only the remaining device turn is applied.
        if (uiDisplayRotation >= 0 && uiDisplayRotation != display) {
            uiOrientation.onDisplayRotationChanged(uiDisplayRotation, display);
        }
        uiDisplayRotation = display;
        applyUiRotation(false);
        cameraFragmentBinding.textureHolder.requestLayout();
        captureController.onDisplayRotationChanged();
        if (mHorizonIndicatorView != null) {
            mHorizonIndicatorView.updateDisplayRotation(activity.getWindowManager().getDefaultDisplay().getRotation());
        }
    }
    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activity = getActivity();
        assert activity != null;
        if (activity instanceof CameraActivity) {
            secureSession = ((CameraActivity) activity).isSecureSession();
        }
        notificationManager = NotificationManagerCompat.from(activity);
        settingsManager = Objects.requireNonNull(PhotonCamera.getInstance(activity)).getSettingsManager();
        supportedDevice = Objects.requireNonNull(PhotonCamera.getInstance(activity)).getSupportedDevice();
    }
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        //create the ui binding
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_FRAGMENT_BINDING_BEGIN);
        this.cameraFragmentBinding = DataBindingUtil.inflate(inflater, R.layout.camera_fragment, container, false);
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_FRAGMENT_BINDING_READY);
        Log.d(TAG, "onCreateView: ");
        initMembers();
        setModelsToLayout();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_FRAGMENT_MODELS_READY);
        return cameraFragmentBinding.getRoot();
    }
    private void initMembers() {
        //create the viewmodel which updates the model
        cameraFragmentViewModel = new ViewModelProvider(this).get(CameraFragmentViewModel.class);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        logDisplayProperties(dm);
        displayAspectRatio = (float) Math.max(dm.heightPixels, dm.widthPixels) / Math.min(dm.heightPixels, dm.widthPixels);
        cameraFragmentViewModel.setScreenAspectRatio(displayAspectRatio);

        timerFrameCountViewModel = new ViewModelProvider(this).get(TimerFrameCountViewModel.class);
        manualModeConsole = ManualInstanceProvider.getNewManualModeConsole();
        manualPanelObserver = (observable, arg) -> {
            if (arg == ManualModeModel.ManualModelFields.PANEL_VISIBILITY) {
                updateBackIntercept();
            }
        };
        ((ManualModeConsoleImpl) manualModeConsole).getManualModeModel().addObserver(manualPanelObserver);
        settingsBarEntryProvider = new ViewModelProvider(this).get(SettingsBarEntryProvider.class);
        auxButtonsViewModel = new ViewModelProvider(this).get(AuxButtonsViewModel.class);
        surfaceView = cameraFragmentBinding.layoutViewfinder.surfaceView;
        textureView = cameraFragmentBinding.texture;
        mViewfinderHudView = cameraFragmentBinding.layoutViewfinder.viewfinderHudView;
    }

    private android.widget.TextView nightPresetChip, lapseBadge;

    private void installLapseBadge() {
        if (mViewfinderHudView == null || !(mViewfinderHudView.getParent() instanceof androidx.constraintlayout.widget.ConstraintLayout)) return;
        androidx.constraintlayout.widget.ConstraintLayout parent =
                (androidx.constraintlayout.widget.ConstraintLayout) mViewfinderHudView.getParent();
        float d = getResources().getDisplayMetrics().density;
        android.widget.TextView badge = new android.widget.TextView(requireContext());
        badge.setTextColor(0xFFFFFFFF);
        badge.setTextSize(11);
        badge.setPadding((int) (8 * d), (int) (3 * d), (int) (8 * d), (int) (3 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFF1A5FB4);
        bg.setCornerRadius(10 * d);
        badge.setBackground(bg);
        badge.setVisibility(View.GONE);
        badge.setOnClickListener(v -> com.particlesdevs.photoncamera.ui.settings.LapseProcessingDialog.show(requireActivity()));
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams lp =
                new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT,
                        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT);
        lp.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        lp.startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        lp.topMargin = (int) (96 * d);
        lp.setMarginStart((int) (16 * d));
        badge.setId(View.generateViewId());
        parent.addView(badge, lp);
        lapseBadge = badge;
        com.particlesdevs.photoncamera.app.LapseRenderService.onQueueChanged = () -> {
            android.app.Activity activity = getActivity();
            if (activity != null && isAdded()) activity.runOnUiThread(this::refreshLapseBadge);
        };
    }

    private void refreshLapseBadge() {
        if (lapseBadge == null || cameraFragmentBinding == null) return;
        int pending = PreferenceKeys.isHyperlapse()
                ? com.particlesdevs.photoncamera.app.LapseRenderService.pendingCount(requireContext()) : 0;
        lapseBadge.setText(pending + " to process");
        lapseBadge.setVisibility(pending > 0 ? View.VISIBLE : View.GONE);
    }

    private void installNightPresetChip() {
        if (mViewfinderHudView == null || !(mViewfinderHudView.getParent() instanceof androidx.constraintlayout.widget.ConstraintLayout)) return;
        androidx.constraintlayout.widget.ConstraintLayout parent =
                (androidx.constraintlayout.widget.ConstraintLayout) mViewfinderHudView.getParent();
        android.widget.TextView chip = new android.widget.TextView(requireContext());
        float d = getResources().getDisplayMetrics().density;
        chip.setTextColor(0xFFFFFFFF);
        chip.setTextSize(12);
        chip.setPadding((int) (12 * d), (int) (6 * d), (int) (12 * d), (int) (6 * d));
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFF1E1E1E);
        bg.setCornerRadius(16 * d);
        chip.setBackground(bg);
        chip.setVisibility(View.GONE);
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams lp =
                new androidx.constraintlayout.widget.ConstraintLayout.LayoutParams(
                        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT,
                        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.WRAP_CONTENT);
        lp.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        lp.startToStart = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        lp.endToEnd = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID;
        lp.topMargin = (int) (96 * d);
        chip.setOnClickListener(v -> {
            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.Preset next =
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.next(
                            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.preset());
            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.savePreset(next);
            chip.setText(com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.label(next));
        });
        if (chip.getId() == View.NO_ID) chip.setId(View.generateViewId());
        parent.addView(chip, lp);
        nightPresetChip = chip;
    }

    private void refreshNightPresetChip() {
        if (nightPresetChip == null) return;
        boolean night = PreferenceKeys.getCameraModeOrdinal() == CameraMode.NIGHT.ordinal();
        nightPresetChip.setVisibility(night ? View.VISIBLE : View.GONE);
        if (night) {
            boolean still = PhotonCamera.getGyro() != null && PhotonCamera.getGyro().getTripod();
            nightPresetChip.setText(com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.chipLabel(
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.preset(), still,
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.longStack(),
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.longStackFrames(
                            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.memoryBudgetBytes())));
        }
    }

    private void setModelsToLayout() {
        //bind the model to the ui, it applies changes when the model values get changed
        cameraFragmentBinding.setUimodel(cameraFragmentViewModel.getCameraFragmentModel());
        cameraFragmentBinding.layoutTopbar.setUimodel(cameraFragmentViewModel.getCameraFragmentModel());
        cameraFragmentBinding.layoutBottombar.bottomButtons.setUimodel(cameraFragmentViewModel.getCameraFragmentModel());
        // associating timer model with layouts
        cameraFragmentBinding.layoutBottombar.bottomButtons.setTimermodel(timerFrameCountViewModel.getTimerFrameCountModel());
        cameraFragmentBinding.layoutViewfinder.setTimermodel(timerFrameCountViewModel.getTimerFrameCountModel());
        // associating AuxButtonsModel with layout
        cameraFragmentBinding.setAuxmodel(auxButtonsViewModel.getAuxButtonsModel());
    }

    void onExternalImageCaptureRequested() {
        PhotonCamera.getSettings().selectedMode = CameraMode.PHOTO;
        if (mCameraUIView instanceof CameraUIViewImpl implementation) {
            implementation.enterExternalCaptureMode();
        }
        if (captureController != null) captureController.restartCamera();
    }

    /**
     * Applies the same default layout configuration that the data-binding pipeline
     * applies at runtime via {@link #setModelsToLayout()} and the adapters in
     * {@link CustomBinding}:
     * <ul>
     * <li>{@code uimodel.dummyAspectRatio} -&gt; {@code dummy_reference_view} aspect ratio</li>
     * <li>{@code uimodel.settingsBarVisibility == false} -&gt; settings bar hidden</li>
     * <li>{@code uimodel.screenAspectRatio} -&gt; topbar notch margin and camera container anchor</li>
     * </ul>
     * The layout editor preview never runs fragments, viewmodels or data binding,
     * so {@link com.particlesdevs.photoncamera.ui.camera.CameraLayout} invokes this
     * during inflation to render the same UI. No logic is duplicated; it reuses the
     * exact binding adapters used at runtime.
     *
     * @param rootLayout the inflated camera_fragment root view
     */
    static void preparePreviewLayout(View rootLayout) {
        // The bottom-bar anchor uses a portrait 3:4 ratio in photo mode (CameraUIViewImpl).
        CustomBinding.setAspectRatio(rootLayout.findViewById(R.id.dummy_reference_view), "3:4");
        // The viewfinder is a 3:4 portrait block on the phone; the layout editor can't
        // measure it from the camera, so give it the same ratio for the preview.
        View viewfinder = rootLayout.findViewById(R.id.layout_viewfinder);
        if (viewfinder != null && viewfinder.getLayoutParams() instanceof ConstraintLayout.LayoutParams) {
            ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) viewfinder.getLayoutParams();
            params.height = 0;
            params.dimensionRatio = "3:4";
            viewfinder.setLayoutParams(params);
        }
        // settingsBarVisibility defaults to false -> the settings bar is hidden
        View settingsBar = rootLayout.findViewById(R.id.settings_bar);
        if (settingsBar != null) {
            settingsBar.setVisibility(View.INVISIBLE);
        }
        // screenAspectRatio (the device display ratio) drives the topbar notch
        // margin and the camera container's top anchor via the same binding
        // adapters used at runtime. The layout editor exposes the preview device
        // metrics, so compute it the same way as CameraFragment#onViewCreated.
        DisplayMetrics dm = rootLayout.getResources().getDisplayMetrics();
        float displayAspectRatio = (float) Math.max(dm.heightPixels, dm.widthPixels)
                / Math.min(dm.heightPixels, dm.widthPixels);
        CustomBinding.adjustTopBar(rootLayout.findViewById(R.id.layout_topbar), displayAspectRatio);
        CustomBinding.adjustCameraContainer(rootLayout.findViewById(R.id.camera_container), displayAspectRatio);
    }
    @Override
    public void onViewCreated(@NonNull final View view, Bundle savedInstanceState) {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_CREATED_BEGIN);
        // System back closes any in-fragment surface; otherwise the dispatcher falls
        // through to the default behaviour (predictive-back compatible).
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), cameraBackCallback);
        updateBackIntercept();
        // Keep the shutter/mode bottom bar above the transparent navigation bar.
        // The viewfinder itself stays full-bleed behind it.
        View bottomBar = view.findViewById(R.id.layout_bottombar);
        if (bottomBar != null) {
            // Side insets are applied as margins by CameraLayout; padding them here pushed the landscape column inward.
            int initialBottom = bottomBar.getPaddingBottom();
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(bottomBar, (v, insets) -> {
                int navBottom = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars()).bottom;
                v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), initialBottom + navBottom);
                return insets;
            });
        }
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_INSETS_READY);
        this.mCameraUIView = new CameraUIViewImpl(this);
        this.mCameraUIEventsListener = new CameraUIController(this);
        this.mCameraUIView.setCameraUIEventsListener(mCameraUIEventsListener);
        com.particlesdevs.photoncamera.util.CameraBootTiming.markView(
                com.particlesdevs.photoncamera.util.CameraBootTiming.VIEW_CONTROLLERS_READY);
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_CONTROLLER_BEGIN);
        this.captureController = new CaptureController(activity, processExecutorService, new CameraEventsListenerImpl());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_CONTROLLER_READY);
        this.captureController.setManualModeConsole(manualModeConsole);
        this.manualModeConsole.addParamObserver(captureController.getParamController());
        this.textureView.setManualModeConsole(manualModeConsole);
        PhotonCamera.setCaptureController(captureController);
        ((CameraUIViewImpl) this.mCameraUIView).onCaptureControllerReady();
        captureController.isDualSession = supportedDevice.specific.specificSetting.isDualSessionSupported;
        mHorizonIndicatorView = cameraFragmentBinding.layoutViewfinder.horizonIndicatorView;
        this.mSwipe = new Swipe(this);
        this.lensZoomBarController = new LensZoomBarController(
                cameraFragmentBinding.cameraContainer,
                cameraFragmentBinding.lensZoomBar,
                cameraFragmentBinding.auxButtonsContainer,
                cameraFragmentBinding.zoomSliderContainer,
                cameraFragmentBinding.zoomSlider,
                cameraFragmentBinding.zoomLockPill,
                cameraFragmentBinding.zoomLockButton,
                captureController,
                cameraFragmentViewModel);
        lensZoomBarController.init();
        cameraFragmentBinding.textureHolder.setOrientationLayoutChanged(landscape ->
                lensZoomBarController.setLandscape(landscape));
        // The surface follows the stable outer viewport, or the full root for blur.
        this.edgeBlurController = new ViewfinderEdgeBlurController(
                cameraFragmentBinding.textureHolder,
                cameraFragmentBinding.texture,
                cameraFragmentBinding.layoutViewfinder.getRoot(),
                cameraFragmentBinding.layoutViewfinder.viewfinderFrame);
        cameraFragmentBinding.textureHolder.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> edgeBlurController.update());
        cameraFragmentBinding.layoutViewfinder.viewfinderFrame.addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> edgeBlurController.update());
        cameraFragmentBinding.layoutViewfinder.getRoot().addOnLayoutChangeListener(
                (v, l, t, r, b, ol, ot, or, ob) -> edgeBlurController.update());
        edgeBlurController.setEnabled(PreferenceKeys.isBlurViewfinderEdgesOn());
        textureView.setRoundCorners(PreferenceKeys.isRoundEdgeOn());
        mSwipe.setZoomGestureListener(lensZoomBarController::onPinchGesture);
        cameraFragmentViewModel.getCameraFragmentModel().addOnPropertyChangedCallback(
                new Observable.OnPropertyChangedCallback() {
                    @Override
                    public void onPropertyChanged(Observable sender, int propertyId) {
                        if (lensZoomBarController == null) return;
                        CameraFragmentModel model = (CameraFragmentModel) sender;
                        if (propertyId == BR._all || propertyId == BR.zoomRatio) {
                            lensZoomBarController.onZoomChanged(model.getZoomRatio());
                            updateLensHighlight();
                        }
                        if (propertyId == BR._all || propertyId == BR.settingsBarVisibility) {
                            lensZoomBarController.setSettingsHidden(model.isSettingsBarVisibility());
                            scheduleManualDomeHeight();
                            updateBackIntercept();
                        }
                    }
                });
        var gyro = PhotonCamera.getGyro();
        if ((mHorizonIndicatorView != null) && (gyro != null)) {
            mHorizonIndicatorView.updateDisplayRotation(activity.getWindowManager().getDefaultDisplay().getRotation());
            mHorizonIndicatorView.setGyro(gyro);
        }
        if (mHorizonIndicatorView != null) {
            mHorizonIndicatorView.setVisible(PreferenceKeys.isHorizonOn());
        }
        manualPanelRoot = view.findViewById(R.id.manual_mode);
        manualPanelBar = view.findViewById(R.id.buttons_container);
        manualKnobContainer = view.findViewById(R.id.knobViewContainer);
        manualKnobView = view.findViewById(R.id.knobView);
        manualToggle = view.findViewById(R.id.open_close_manual);
        // The burst ring and the frame timer hide through their alpha, which
        // capture callbacks manage. The viewfinder root's layout transition
        // would fade a reappearing child (returning from a video/raw-video
        // mode, where the mode state sets it GONE) up to alpha 1 and leave
        // the idle ring stuck visible; photo-to-photo switches change
        // nothing, so it then "heals". Disable only the appearing leg — the
        // disappearing fade the container was given stays intact.
        if (cameraFragmentBinding.layoutViewfinder.getRoot() instanceof ViewGroup) {
            LayoutTransition viewfinderTransitions =
                    ((ViewGroup) cameraFragmentBinding.layoutViewfinder.getRoot()).getLayoutTransition();
            if (viewfinderTransitions != null) {
                viewfinderTransitions.disableTransitionType(LayoutTransition.APPEARING);
            }
        }
        camPanelCornerPx = getResources().getDimension(R.dimen.cam_panel_corner_radius);
        camPanelBlurPx = getResources().getDimension(R.dimen.cam_panel_blur_radius);
        if (manualPanelBar != null) {
            // One drawable owns the palette silhouette — the bubble with the
            // wheel's dome grown out of it — so the wheel inflates from the
            // bubble as a single shape. Geometry is mirrored in
            // shaders/preview/panel_blur_fs.glsl for the frosted blur.
            manualPanelBar.setBackground(new ManualPaletteBackground(
                    ContextCompat.getColor(requireContext(), R.color.cam_panel_scrim),
                    camPanelCornerPx,
                    getResources().getDimension(com.particlesdevs.photoncamera.circularbarlib.R.dimen.manual_knob_height)));
            // The bar's bounds include the dome zone; keep the reveal/predictive
            // back scale pivoted on the visible bubble.
            manualPanelBar.post(() -> Binding.pinOptionBarPivot(manualPanelBar));
        }
        // The dome tracks the preview area so the disc reads as ~1/3 of the
        // viewfinder on every device and mode (the dummy view's height is the
        // visible preview above the bottom bar).
        cameraFragmentBinding.dummyReferenceView.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                        scheduleManualDomeHeight());
        cameraFragmentBinding.settingsBar.addOnLayoutChangeListener(
                (v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                        scheduleManualDomeHeight());
        scheduleManualDomeHeight();
        textureView.postOnAnimation(panelBlurTracker);
        view.getViewTreeObserver().addOnPreDrawListener(lensOffsetCorrection);
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_SETTINGS_BAR_BEGIN);
        initSettingsBar();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_SETTINGS_BAR_READY);
        applySecureSessionUI();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_FRAGMENT_VIEW_READY);
    }

    /** While video runs on one camera for several lens buttons, the highlight follows the zoom. */
    private void updateLensHighlight() {
        CaptureController camera = captureController;
        if (camera == null || cameraFragmentBinding == null || cameraFragmentViewModel == null
                || cameraFragmentViewModel.getCameraFragmentModel() == null) return;
        // Camera open callbacks and model changes also arrive on background threads.
        if (!android.os.Looper.getMainLooper().isCurrentThread()) {
            cameraFragmentBinding.auxButtonsContainer.post(this::updateLensHighlight);
            return;
        }
        boolean follow = camera.isVideoLogicalActive() || camera.mIsRecordingVideo;
        cameraFragmentBinding.auxButtonsContainer.followZoom(
                cameraFragmentViewModel.getCameraFragmentModel().getZoomRatio(),
                follow ? camera.zoomController::lensRatio : null);
    }

    private void initSettingsBar() {
        settingsBarEntryProvider.createEntries();
        settingsBarEntryProvider.addObserver(mCameraUIEventsListener);
        settingsBarEntryProvider.addEntries(cameraFragmentBinding.settingsBar);
    }

    public void updateSettingsBar(){
        settingsBarEntryProvider.updateAllEntries();
        if (lapseBadge == null) installLapseBadge();
        refreshLapseBadge();
        settingsBarEntryProvider.addEntries(cameraFragmentBinding.settingsBar);
        this.mCameraUIView.refresh(CaptureController.isProcessing);
    }

    void refreshCaptureSettingsEntries() {
        if (lapseBadge == null) installLapseBadge();
        refreshLapseBadge();
        settingsBarEntryProvider.refreshEntries(cameraFragmentBinding.settingsBar);
        cameraFragmentBinding.invalidateAll();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(ACTIVE_BACKCAM_ID, sActiveBackCamId);
        outState.putString(ACTIVE_FRONTCAM_ID, sActiveFrontCamId);
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        if (PhotonCamera.DEBUG)
            Log.d("FragmentMonitor", "[" + getClass().getSimpleName() + "] : onViewStateRestored(), savedInstanceState = [" + savedInstanceState + "]");
        if (savedInstanceState != null) {
            sActiveBackCamId = savedInstanceState.getString(ACTIVE_BACKCAM_ID);
            sActiveFrontCamId = savedInstanceState.getString(ACTIVE_FRONTCAM_ID);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.length != 1 || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                showErrorDialog(R.string.request_permission);
            }
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }
    @Override
    public void onResume() {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_RESUME_BEGIN);
        super.onResume();
        ConflictConfirm.setHandler(new ConflictConfirm.Handler() {
            @Override public void ask(String message, String yesLabel, Runnable yes) {
                Activity a = getActivity();
                if (a != null && !a.isFinishing()) dialog(a, message, yesLabel, yes).show();
            }

            @Override public void askOnce(String topic, String message, Runnable yes) {
                if (PreferenceKeys.isNoticeHidden(topic)) {
                    yes.run();
                    return;
                }
                Activity a = getActivity();
                if (a == null || a.isFinishing()) return;
                android.widget.CheckBox hide = new android.widget.CheckBox(a);
                hide.setText(R.string.eight_k_preview_warning_hide);
                dialog(a, message, null, () -> {
                    if (hide.isChecked()) PreferenceKeys.hideNotice(topic);
                    yes.run();
                }).setView(hide).show();
            }

            private android.app.AlertDialog.Builder dialog(Activity a, String message, String yesLabel, Runnable yes) {
                return new android.app.AlertDialog.Builder(a)
                        .setMessage(message)
                        .setPositiveButton(yesLabel != null ? yesLabel : getString(android.R.string.yes),
                                (d, w) -> yes.run())
                        .setNegativeButton(android.R.string.no, null);
            }
        });
        final int resourceGeneration = ++resumeResourceGeneration;
        updateSettingsBar();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_RESUME_SETTINGS_BAR_READY);
        lensZoomBarController.applyPosition(PreferenceKeys.getLensBarPosition(), true);
        edgeBlurController.setEnabled(PreferenceKeys.isBlurViewfinderEdgesOn());
        textureView.setRoundCorners(PreferenceKeys.isRoundEdgeOn());
        mSwipe.init();
        this.mCameraUIView.refresh(CaptureController.isProcessing);
        manualModeConsole.getManualParamModel().setDialHaptics(PreferenceKeys.isDialHaptics());
        final boolean lockedAtResume = secureSession;
        if (lockedAtResume) {
            // Never expose pre-lock library content on the gallery button while locked.
            cameraFragmentViewModel.clearGalleryThumb();
        }
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_RESUME_UI_READY);
        PhotonCamera.getGyro().register();
        PhotonCamera.getGravity().register();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_RESUME_SENSORS_READY);
        final Activity resourceOwner = activity;
        AsyncTask.execute(() -> {
            loadResumePlayers(resourceOwner, resourceGeneration);
            if (!lockedAtResume) cameraFragmentViewModel.updateGalleryThumb(null);
        });
        cameraFragmentViewModel.onResume();
        auxButtonsViewModel.setAuxButtonListener(mCameraUIEventsListener);
        if (mHorizonIndicatorView != null) {
            mHorizonIndicatorView.setVisible(PreferenceKeys.isHorizonOn());
        }
        captureController.startBackgroundThread();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_RESUME_WORKERS_READY);
        textureView.getStartupTiming().begin();
        textureView.onResume();
        captureController.resumeCamera();
        initTouchFocus();
        manualModeConsole.onResume();
        onDisplayRotationChanged();
        startUiOrientation();
    }

    private void initTouchFocus() {
        if (cameraFragmentBinding != null && captureController != null) {
            View focusCircle = cameraFragmentBinding.layoutViewfinder.touchFocus;
            captureController.setTrackBox(cameraFragmentBinding.layoutViewfinder.trackBox);
            captureController.setFaceBox(cameraFragmentBinding.layoutViewfinder.faceBox);
            View spotWbIndicator = cameraFragmentBinding.layoutViewfinder.spotWbIndicator;
            View viewfinderFrame = cameraFragmentBinding.layoutViewfinder.viewfinderFrame;
            textureView.post(() -> {
                mTouchFocus = new TouchFocus(captureController, focusCircle, spotWbIndicator, viewfinderFrame);
                captureController.mTouchFocus = mTouchFocus;
            });
        }
    }

    @Override
    public void onPause() {
        galleryRequest++;
        DiagnosticWriteScope.submitRetiring(Runnable::run, this::pauseOwnedCamera);
    }

    private void pauseOwnedCamera() {
        if (mCameraUIView instanceof CameraUIViewImpl ui) ui.rememberBeforePause();
        ++resumeResourceGeneration;
        if (mCameraUIView != null) {
            mCameraUIView.cancelHoldVideo();
            mCameraUIView.closeQuickControls();
        }
        textureView.getStartupTiming().end();
        stopUiOrientation();
        PhotonCamera.getGravity().unregister();
        PhotonCamera.getGyro().unregister();
        if (DiagnosticWriteScope.allowStatusWrite("CameraFragment.onPause.saveID")) {
            PhotonCamera.getSettings().saveID();
        }
        boolean retainScreenOffRecording = captureController.pauseForScreenOffRecording();
        if (!retainScreenOffRecording) captureController.closeCamera();
        // A retained hike take keeps its preview texture so the finder returns after wake.
        if (!captureController.retainsHikeRecording()) textureView.onPause();
        surfaceView.clear();
        if (mViewfinderHudView != null) mViewfinderHudView.clear();
//        stopBackgroundThread();
        cameraFragmentViewModel.onPause();
        mCameraUIEventsListener.onPause();
        if (lensZoomBarController != null) lensZoomBarController.onPause();
        auxButtonsViewModel.setAuxButtonListener(null);
        // The players are created asynchronously in onResume, so they may still
        // be null when the app is backgrounded again quickly.
        MediaPlayer burst = burstPlayer;
        if (burst != null) {
            burst.release();
            burstPlayer = null;
        }
        MediaPlayer end = endPlayer;
        if (end != null) {
            end.release();
            endPlayer = null;
        }
        mSwipe.SwipeDown();
        manualModeConsole.onPause();
        super.onPause();
    }

    private int resumeResourceGeneration;

    private void loadResumePlayers(Activity owner, int generation) {
        MediaPlayer burst = null;
        MediaPlayer end = null;
        boolean posted = false;
        try {
            burst = MediaPlayer.create(owner, R.raw.sound_burst2);
            end = MediaPlayer.create(owner, R.raw.sound_end);
            final MediaPlayer createdBurst = burst;
            final MediaPlayer createdEnd = end;
            posted = PhotonCamera.getMainHandler().post(
                    () -> publishResumePlayers(owner, generation, createdBurst, createdEnd));
            if (!posted) Log.e(TAG, "Camera resume resource publication rejected");
        } finally {
            if (!posted) {
                if (burst != null) burst.release();
                if (end != null) end.release();
            }
        }
    }

    private void publishResumePlayers(Activity owner, int generation, MediaPlayer burst, MediaPlayer end) {
        if (generation != resumeResourceGeneration || activity != owner || !isResumed()) {
            if (burst != null) burst.release();
            if (end != null) end.release();
            return;
        }
        if (burstPlayer != null) burstPlayer.release();
        if (endPlayer != null) endPlayer.release();
        burstPlayer = burst;
        endPlayer = end;
        if (burst == null || end == null) Log.e(TAG, "Camera resume sound initialization failed");
    }

    /** Corner radius of the rounded panels (settings bar, manual bar), cached. */
    private float camPanelCornerPx;
    /** Blur kernel radius shared by every panel, cached. */
    private float camPanelBlurPx;
    /** Manual-console hierarchy that carries a blurred backdrop while visible. */
    private View manualPanelRoot;
    private View manualPanelBar;
    private View manualToggle;
    private boolean manualToggleGeometryErrorReported;
    private final Runnable manualDomeResize = this::applyManualDomeHeight;
    private View manualKnobContainer;
    private KnobView manualKnobView;
    /** Applied manual wheel dome height in px, -1 until the first layout. */
    private float manualDomeHeightPx = -1f;
    /** Current translation applied to the lens cluster to offset layout jumps. */
    private float lensClusterOffset = Float.NaN;

    /**
     * Re-asserts the lens cluster offset after layout, so the drawn frame can
     * never show the offset from the pre-layout pass (which briefly dips the
     * cluster when the selector's space is removed on close).
     */
    private final ViewTreeObserver.OnPreDrawListener lensOffsetCorrection =
            new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (syncLensClusterOffset()) {
                        updatePanelBlurSpecs();
                    }
                    return !cameraFragmentBinding.textureHolder.syncQuickControlsViewport();
                }
            };
    /** Scratch/applied spec lists so the renderer only receives real changes. */
    private final List<MainRenderer.PanelBlurSpec> scratchBlurSpecs = new ArrayList<>(8);
    private List<MainRenderer.PanelBlurSpec> appliedBlurSpecs;
    private boolean settingsBarScrimActive;

    /**
     * Keeps the preview's live blur regions aligned with every visible panel
     * (settings bar, lens/zoom pills, manual bar, knob wheel). Panels are
     * scaled/translated/rotated by their show-hide animations, the orientation
     * listener and predictive-back progress, so geometry is recomputed per frame.
     */
    private final Runnable panelBlurTracker = new Runnable() {
        @Override
        public void run() {
            if (getView() == null || textureView == null) {
                return;
            }
            updatePanelBlurSpecs();
            textureView.postOnAnimation(panelBlurTracker);
        }
    };

    private static final int[] BAR_IDS = {R.id.controls_overlay_host, R.id.controls_r4_host, R.id.layout_bottombar,
            R.id.lens_zoom_bar};
    private BarStyle.Mode appliedBarMode;
    private View barGap;
    private final int[] gapRect = new int[4];

    /** Letterbox space between the preview and the bars is one more bar surface: same BarStyle tint and blur. */
    private void syncBarGap() {
        ViewGroup container = cameraFragmentBinding.cameraContainer;
        View frame = cameraFragmentBinding.layoutViewfinder.viewfinderFrame;
        View bar = cameraFragmentBinding.layoutBottombar.getRoot();
        if (frame.getWidth() == 0 || bar.getWidth() == 0) return;
        if (barGap == null) {
            barGap = new View(container.getContext());
            barGap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            barGap.setLayoutParams(new ConstraintLayout.LayoutParams(0, 0));
            barGap.setId(View.generateViewId());
            container.addView(barGap, 0);
            BarStyle.apply(barGap);
        }
        boolean landscape = cameraFragmentBinding.textureHolder.isLandscapeLayout();
        int left, top, right, bottom;
        if (landscape) {
            int edge = bar.getLeft();
            for (View other : new View[]{cameraFragmentBinding.lensZoomBar,
                    container.findViewById(R.id.controls_r4_host)}) {
                if (other != null && other.getVisibility() == View.VISIBLE && other.getAlpha() > 0.5f) {
                    edge = Math.min(edge, other.getLeft());
                }
            }
            left = frame.getRight();
            right = edge;
            top = 0;
            bottom = container.getHeight();
        } else {
            left = 0;
            right = container.getWidth();
            top = frame.getBottom();
            bottom = bar.getTop();
        }
        boolean show = right - left > 1 && bottom - top > 1;
        barGap.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show || (gapRect[0] == left && gapRect[1] == top && gapRect[2] == right && gapRect[3] == bottom)) return;
        gapRect[0] = left; gapRect[1] = top; gapRect[2] = right; gapRect[3] = bottom;
        ConstraintLayout.LayoutParams params = new ConstraintLayout.LayoutParams(right - left, bottom - top);
        params.topToTop = params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID;
        params.leftMargin = left;
        params.topMargin = top;
        barGap.setLayoutParams(params);
    }

    /** Every bar background comes from BarStyle; blur regions are added per frame while BLUR. */
    private void applyBarBackgrounds(BarStyle.Mode mode) {
        appliedBarMode = mode;
        View root = cameraFragmentBinding.getRoot();
        for (int id : BAR_IDS) {
            BarStyle.apply(root.findViewById(id));
        }
        // The top row spans the preview and the letterbox strip; a translucent tint would be darker over the strip.
        View topRow = root.findViewById(R.id.controls_overlay_host);
        if (topRow != null) topRow.setBackgroundColor(BarStyle.topRowColor(mode));
        BarStyle.apply(barGap);
        appliedBlurSpecs = null;
    }

    private void updatePanelBlurSpecs() {
        if (camPanelCornerPx == 0f) {
            camPanelCornerPx = getResources().getDimension(R.dimen.cam_panel_corner_radius);
            camPanelBlurPx = getResources().getDimension(R.dimen.cam_panel_blur_radius);
        }
        scratchBlurSpecs.clear();
        syncLensClusterOffset();
        // Without a live preview there is nothing to blur: the opaque panels stay,
        // and the next ticks keep polling so blur returns if the preview restarts.
        BarStyle.Mode barMode = BarStyle.current();
        if (barMode != appliedBarMode) {
            applyBarBackgrounds(barMode);
        }
        syncBarGap();
        if (textureView.isAvailable() && BarStyle.blurs(barMode)) {
            addRoundedBlurSpec(barGap, 0f, 1f);
            for (int id : BAR_IDS) {
                if (id == R.id.controls_overlay_host) continue;
                addRoundedBlurSpec(cameraFragmentBinding.getRoot().findViewById(id), 0f, 1f);
            }
        }
        if (textureView.isAvailable()) {
            addRoundedBlurSpec(cameraFragmentBinding.settingsBar, camPanelCornerPx,
                    cameraFragmentBinding.settingsBar.getAlpha());
            addPillBlurSpec(cameraFragmentBinding.zoomSliderContainer);
            addPillBlurSpec(cameraFragmentBinding.zoomIndicator);
            addPillBlurSpec(cameraFragmentBinding.zoomLockPill);
            // The manual hierarchy carries its own alpha/transform on the root
            // (show/hide slides it down and fades it out, leaving children's
            // visibility untouched), so the region gates on the root too. One
            // region covers the merged bubble+dome the palette background
            // draws, dome included whenever it is grown.
            if (manualPanelRoot != null && manualPanelRoot.getVisibility() == View.VISIBLE) {
                float manualAlpha = manualPanelRoot.getAlpha();
                addPaletteBlurSpec(manualPanelBar, manualAlpha);
            }
        }
        boolean settingsScrim = textureView.isAvailable()
                && cameraFragmentBinding.settingsBar.getVisibility() == View.VISIBLE;
        if (settingsBarScrimActive != settingsScrim) {
            cameraFragmentBinding.settingsBar.setBlurActive(settingsScrim);
            settingsBarScrimActive = settingsScrim;
        }
        if (sameBlurSpecs(scratchBlurSpecs, appliedBlurSpecs)) {
            return;
        }
        if (scratchBlurSpecs.isEmpty()) {
            appliedBlurSpecs = null;
            textureView.setPanelBlur(null);
        } else {
            appliedBlurSpecs = new ArrayList<>(scratchBlurSpecs);
            textureView.setPanelBlur(appliedBlurSpecs);
        }
    }

    /**
     * Lifts the lens cluster clear of the manual panel. The cluster is anchored
     * to the bottom bar (its layout never moves with the panel), so the whole
     * motion is this explicit translation: it follows the panel's own reveal
     * alpha — gliding on the same M3E curve as the panel — and the wheel's
     * alpha once the panel is fully in. Keeping the layout still means the
     * container's layout transition never animates the cluster, so there is no
     * second movement to fight. The blur specs read the translation, so the
     * pills' backdrops follow along.
     */
    private boolean syncLensClusterOffset() {
        float offset = 0f;
        if (manualPanelRoot != null && manualPanelRoot.getVisibility() == View.VISIBLE) {
            float panelHeight = manualPanelRoot.getHeight();
            if (panelHeight > 0f) {
                float knobArea = manualKnobContainer != null ? manualKnobContainer.getHeight() : 0f;
                float knobAlpha = manualKnobView != null && manualKnobView.getVisibility() == View.VISIBLE
                        ? clampAlpha(manualKnobView.getAlpha()) : 0f;
                float barArea = Math.max(0f, panelHeight - knobArea);
                offset = -(barArea + knobArea * knobAlpha) * clampAlpha(manualPanelRoot.getAlpha());
            }
        }
        if (!Float.isNaN(lensClusterOffset) && Math.abs(offset - lensClusterOffset) < 0.25f) {
            return syncManualTogglePosition();
        }
        lensClusterOffset = offset;
        cameraFragmentBinding.lensZoomBar.setTranslationY(offset);
        cameraFragmentBinding.zoomLockPill.setTranslationY(offset);
        cameraFragmentBinding.zoomSliderContainer.setTranslationY(offset);
        cameraFragmentBinding.zoomIndicator.setTranslationY(offset);
        syncManualTogglePosition();
        return true;
    }

    private boolean syncManualTogglePosition() {
        if (manualToggle == null || manualToggle.getHeight() == 0
                || !(manualToggle.getParent() instanceof View parent) || parent.getHeight() == 0) return false;
        float ceiling = cameraFragmentBinding.textureHolder.isLandscapeLayout() ? parent.getHeight()
                : cameraFragmentBinding.layoutBottombar.getRoot().getTop();
        try {
            ceiling = manualToggleCeiling(ceiling, manualPanelRoot);
            ceiling = manualToggleCeiling(ceiling, cameraFragmentBinding.lensZoomBar);
            ceiling = manualToggleCeiling(ceiling, cameraFragmentBinding.zoomLockPill);
            ceiling = manualToggleCeiling(ceiling, cameraFragmentBinding.zoomSliderContainer);
            ceiling = manualToggleCeiling(ceiling, cameraFragmentBinding.zoomIndicator);
            float margin = manualToggle.getLayoutParams() instanceof ViewGroup.MarginLayoutParams params
                    ? params.bottomMargin : 0;
            float offset = ManualToggleGeometry.translationY(manualToggle.getTop(), manualToggle.getHeight(),
                    parent.getHeight(), ceiling, margin);
            if (Math.abs(offset - manualToggle.getTranslationY()) < 0.25f) return false;
            manualToggle.setTranslationY(offset);
            return true;
        } catch (IllegalArgumentException error) {
            if (!manualToggleGeometryErrorReported) {
                manualToggleGeometryErrorReported = true;
                Log.w(TAG, "Manual toggle geometry unavailable", error);
            }
            return false;
        }
    }

    private float manualToggleCeiling(float ceiling, View chrome) {
        if (chrome == null || chrome.getVisibility() != View.VISIBLE || chrome.getWidth() == 0) return ceiling;
        if (chrome.getParent() != manualToggle.getParent()) {
            throw new IllegalArgumentException("Manual/chrome coordinate parents differ");
        }
        return ManualToggleGeometry.aboveOverlappingChrome(ceiling, manualToggle.getX(), manualToggle.getWidth(),
                chrome.getX(), chrome.getWidth(), chrome.getY());
    }

    private void scheduleManualDomeHeight() {
        if (manualPanelRoot != null) ManualPaletteLayout.schedule(manualPanelRoot, manualDomeResize);
    }

    private static float clampAlpha(float alpha) {
        return Math.min(1f, Math.max(0f, alpha));
    }

    /**
     * Sizes the manual palette's wheel dome to ~1/3 of the preview area, so
     * the disc is proportionally the same on every device and mode. The
     * palette's reserved dome zone, the wheel's container and the bubble
     * background all take the same height; the blur region and the
     * lens-cluster lift read them back.
     */
    private void applyManualDomeHeight() {
        if (manualPanelBar == null || manualKnobContainer == null) {
            return;
        }
        int previewHeight = cameraFragmentBinding.dummyReferenceView.getHeight();
        if (previewHeight <= 0) {
            return;
        }
        // The quick settings bar overlays the preview from the bottom; while it
        // is open the disc must fit the viewfinder that stays visible above it,
        // otherwise it reads ~1/4 taller than a third of what is on screen.
        if (cameraFragmentBinding.getUimodel() != null
                && cameraFragmentBinding.getUimodel().isSettingsBarVisibility()) {
            int visibleTop = cameraFragmentBinding.settingsBar.getTop();
            if (visibleTop > 0 && visibleTop < previewHeight) {
                previewHeight = visibleTop;
            }
        }
        float domePx = Math.max(previewHeight / 5.75f,
                getResources().getDimension(R.dimen.manual_dome_min_height));
        if (Math.abs(domePx - manualDomeHeightPx) < 1f) {
            return;
        }
        ManualPaletteLayout.resize(manualPanelBar, manualKnobContainer, domePx);
        manualDomeHeightPx = domePx;
    }

    /** Adds a rounded-rect blur region for {@code view}, or nothing when hidden/empty. */
    private void addRoundedBlurSpec(View view, float cornerRadiusPx, float alpha) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        addBlurSpec(view, alpha, cornerRadiusPx, false);
    }

    /** Pill-shaped region (corner radius = half its smaller extent). */
    private void addPillBlurSpec(View view) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        addBlurSpec(view, view.getAlpha(),
                Math.min(view.getWidth() * view.getScaleX(),
                        view.getHeight() * view.getScaleY()) / 2f, true);
    }

    /**
     * One region for the manual palette's merged bubble+dome silhouette. The
     * pill top line is the reserved dome zone (it never moves), and the dome
     * height follows the palette background's inflation so the frosted region
     * grows with the shape; zero collapses it to the plain bubble — never the
     * empty dome zone above it.
     */
    private void addPaletteBlurSpec(View bar, float parentAlpha) {
        if (bar == null || bar.getVisibility() != View.VISIBLE
                || !(bar.getBackground() instanceof ManualPaletteBackground)) {
            return;
        }
        ManualPaletteBackground palette = (ManualPaletteBackground) bar.getBackground();
        addBlurSpec(bar, parentAlpha, palette.getCornerRadiusPx(), false,
                palette.getDomeHeightPx(), palette.getEffectiveDomeHeightPx(),
                palette.getEffectiveShoulderRadiusPx());
    }

    /**
     * Computes the panel's on-screen geometry and stores one blur region.
     * {@code cornerRadiusPx} is unscaled unless {@code radiusIsScaled} is set.
     */
    private void addBlurSpec(View view, float alpha, float cornerRadiusPx,
                             boolean radiusIsScaled) {
        addBlurSpec(view, alpha, cornerRadiusPx, radiusIsScaled, 0f, 0f, 0f);
    }

    /**
     * As above, optionally shaping the region like the palette background's
     * bubble whose top line sits {@code pillTopPx} below the panel's top, with
     * a dome of {@code domeHeightPx} blended in through shoulder arcs of
     * {@code shoulderRadiusPx} (all unscaled; zero pillTop disables the mode).
     */
    private void addBlurSpec(View view, float alpha, float cornerRadiusPx,
                             boolean radiusIsScaled, float pillTopPx,
                             float domeHeightPx, float shoulderRadiusPx) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0 || alpha <= 0.02f) {
            return;
        }
        View parent = view.getParent() instanceof View ? (View) view.getParent() : null;
        if (parent == null) {
            return;
        }
        int[] parentLocation = new int[2];
        parent.getLocationOnScreen(parentLocation);
        int[] previewLocation = new int[2];
        textureView.getLocationOnScreen(previewLocation);
        float scaleX = Math.max(0.0001f, view.getScaleX());
        float scaleY = Math.max(0.0001f, view.getScaleY());
        // The visible centre is the local centre transformed about the view's
        // pivot (scale then rotation) plus its translation, so off-centre
        // pivots (the lock pill scales about the lens pill) stay aligned.
        float pivotX = view.getPivotX();
        float pivotY = view.getPivotY();
        float dx = (view.getWidth() / 2f - pivotX) * scaleX;
        float dy = (view.getHeight() / 2f - pivotY) * scaleY;
        double rotationRad = Math.toRadians(view.getRotation());
        float cos = (float) Math.cos(rotationRad);
        float sin = (float) Math.sin(rotationRad);
        float centerX = parentLocation[0] + view.getLeft() + pivotX + dx * cos - dy * sin
                + view.getTranslationX() - previewLocation[0];
        float centerY = parentLocation[1] + view.getTop() + pivotY + dx * sin + dy * cos
                + view.getTranslationY() - previewLocation[1];
        float halfW = view.getWidth() * scaleX / 2f;
        float halfH = view.getHeight() * scaleY / 2f;
        scratchBlurSpecs.add(new MainRenderer.PanelBlurSpec(true,
                centerX, centerY, halfW, halfH, view.getRotation(),
                radiusIsScaled ? cornerRadiusPx : cornerRadiusPx * scaleX,
                camPanelBlurPx, alpha,
                pillTopPx * scaleY, domeHeightPx * scaleY,
                shoulderRadiusPx * Math.min(scaleX, scaleY)));
    }

    private static boolean sameBlurSpecs(List<MainRenderer.PanelBlurSpec> a,
                                         List<MainRenderer.PanelBlurSpec> b) {
        if (b == null) {
            return a.isEmpty();
        }
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            MainRenderer.PanelBlurSpec s = a.get(i);
            MainRenderer.PanelBlurSpec t = b.get(i);
            if (changed(s.centerX, t.centerX) || changed(s.centerY, t.centerY)
                    || changed(s.halfW, t.halfW) || changed(s.halfH, t.halfH)
                    || changed(s.angle, t.angle) || changed(s.cornerRadius, t.cornerRadius)
                    || changedAlpha(s.alpha, t.alpha)
                    || changed(s.pillTop, t.pillTop)
                    || changed(s.domeHeight, t.domeHeight)
                    || changed(s.shoulderRadius, t.shoulderRadius)) {
                return false;
            }
        }
        return true;
    }

    private static boolean changed(float a, float b) {
        return Math.abs(a - b) > 0.25f;
    }

    /** Alpha needs a finer threshold so the backdrop fades smoothly with the panel. */
    private static boolean changedAlpha(float a, float b) {
        return Math.abs(a - b) > 0.02f;
    }

    /**
     * System-back handling for an active panorama or an open in-fragment
     * surface; otherwise the dispatcher falls through to the activity.
     */
    private static final int BACK_TARGET_NONE = 0;
    private static final int BACK_TARGET_SETTINGS_BAR = 1;
    private static final int BACK_TARGET_MANUAL_PANEL = 2;

    private int backProgressTarget = BACK_TARGET_NONE;

    private final OnBackPressedCallback cameraBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackStarted(@NonNull BackEventCompat backEvent) {
            // API 34+: remember which surface the gesture started on.
            backProgressTarget = BACK_TARGET_NONE;
            if (mCameraUIView != null && (mCameraUIView.areQuickControlsVisible()
                    || mCameraUIView.isControlAdjusterOpen())) return;
            if (cameraFragmentViewModel != null && cameraFragmentViewModel.isSettingsBarVisible()) {
                backProgressTarget = BACK_TARGET_SETTINGS_BAR;
            } else if (manualModeConsole != null && manualModeConsole.isPanelVisible()) {
                backProgressTarget = BACK_TARGET_MANUAL_PANEL;
            }
        }

        @Override
        public void handleOnBackProgressed(@NonNull BackEventCompat backEvent) {
            // API 34+: drive the dismiss transform without committing any state.
            float progress = Math.min(1f, Math.max(0f, backEvent.getProgress()));
            View target = backTargetView();
            if (target == null) {
                return;
            }
            if (backProgressTarget == BACK_TARGET_SETTINGS_BAR && target instanceof SettingsBarLayout) {
                ((SettingsBarLayout) target).setBackProgress(progress);
            } else if (backProgressTarget == BACK_TARGET_MANUAL_PANEL) {
                // Map the gesture onto the same reveal/hide transform as the
                // panel animation: fade + slide + option-bar collapse.
                float slide = target.getResources().getDimension(R.dimen.manual_panel_slide);
                target.setTranslationY(slide * progress);
                target.setAlpha(1f - progress);
                if (manualPanelBar != null) {
                    manualPanelBar.setScaleX(1f - progress);
                    manualPanelBar.setScaleY(1f - progress);
                }
            }
        }

        @Override
        public void handleOnBackCancelled() {
            // API 34+: restore the fully-open transform.
            View target = backTargetView();
            if (target instanceof SettingsBarLayout && backProgressTarget == BACK_TARGET_SETTINGS_BAR) {
                ((SettingsBarLayout) target).cancelBackProgress();
            } else if (target != null && backProgressTarget == BACK_TARGET_MANUAL_PANEL) {
                target.animate().setDuration(Motion.durationMedium2(target.getContext()))
                        .setInterpolator(Motion.emphasized(target.getContext()))
                        .alpha(1f).translationY(0f).start();
                if (manualPanelBar != null) {
                    manualPanelBar.animate().scaleX(1f).scaleY(1f)
                            .setDuration(Motion.durationMedium2(manualPanelBar.getContext()))
                            .setInterpolator(Motion.emphasized(manualPanelBar.getContext()))
                            .start();
                }
            }
            backProgressTarget = BACK_TARGET_NONE;
        }

        @Override
        public void handleOnBackPressed() {
            backProgressTarget = BACK_TARGET_NONE;
            if (captureController != null && captureController.isPanoramaBackOwned()) {
                captureController.cancelPanoramaCapture();
                return;
            }
            if (captureController != null && captureController.isHyperlapseBackOwned()) {
                captureController.cancelHyperlapseRender();
                updateBackIntercept();
                return;
            }
            if (captureController != null && captureController.isSuperSteadyBackOwned()) {
                captureController.cancelSuperSteadyRender();
                updateBackIntercept();
                return;
            }
            if (mCameraUIView != null && mCameraUIView.isControlAdjusterOpen()) {
                mCameraUIView.closeControlAdjuster();
                return;
            }
            if (mCameraUIView != null && mCameraUIView.areQuickControlsVisible()) {
                mCameraUIView.closeQuickControls();
                return;
            }
            if (cameraFragmentViewModel != null && cameraFragmentViewModel.isSettingsBarVisible()) {
                cameraFragmentViewModel.setSettingsBarVisible(false);
            }
            if (manualModeConsole != null && mSwipe != null && manualModeConsole.isPanelVisible()) {
                mSwipe.SwipeDown();
                return;
            }
            refuseWhileRecording();
        }
    };

    private View backTargetView() {
        if (cameraFragmentBinding == null) {
            return null;
        }
        if (backProgressTarget == BACK_TARGET_SETTINGS_BAR) {
            return cameraFragmentBinding.settingsBar;
        }
        if (backProgressTarget == BACK_TARGET_MANUAL_PANEL) {
            return cameraFragmentBinding.manualMode;
        }
        return null;
    }

    /** Enabled-state mirrors active panorama or open in-fragment surfaces. */
    private void updateBackIntercept() {
        boolean intercept = (captureController != null && captureController.hasOwnedVideoAttempt())
                || (captureController != null && captureController.isPanoramaBackOwned())
                || (captureController != null && captureController.isHyperlapseBackOwned())
                || (captureController != null && captureController.isSuperSteadyBackOwned())
                || (mCameraUIView != null && mCameraUIView.areQuickControlsVisible())
                || (mCameraUIView != null && mCameraUIView.isControlAdjusterOpen())
                || (cameraFragmentViewModel != null && cameraFragmentViewModel.isSettingsBarVisible())
                || (manualModeConsole != null && manualModeConsole.isPanelVisible());
        if (cameraBackCallback != null) cameraBackCallback.setEnabled(intercept);
    }

    void onQuickControlsVisibilityChanged() {
        if (cameraFragmentBinding != null) {
            View overlay = cameraFragmentBinding.layoutViewfinder.getRoot();
            overlay.setTranslationZ(mCameraUIView != null && mCameraUIView.areQuickControlsVisible()
                    ? 8f * overlay.getResources().getDisplayMetrics().density : 0f);
        }
        updateBackIntercept();
    }

    private Observer manualPanelObserver;

    @Override
    public void onDestroyView() {
        ConflictConfirm.setHandler(null);
        if (cameraFragmentBinding != null) cameraFragmentBinding.textureHolder.setOrientationLayoutChanged(null);
        if (manualPanelRoot != null) manualPanelRoot.removeCallbacks(manualDomeResize);
        manualPanelRoot = null;
        manualPanelBar = null;
        manualToggle = null;
        manualKnobContainer = null;
        manualKnobView = null;
        manualDomeHeightPx = -1f;
        manualToggleGeometryErrorReported = false;
        lensClusterOffset = Float.NaN;
        if (textureView != null) {
            textureView.removeCallbacks(panelBlurTracker);
            textureView.setPanelBlur(null);
        }
        if (getView() != null) {
            getView().getViewTreeObserver().removeOnPreDrawListener(lensOffsetCorrection);
        }
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        DiagnosticWriteScope.submitRetiring(Runnable::run, this::destroyOwnedCamera);
    }

    private void destroyOwnedCamera() {
        super.onDestroy();
        final CaptureController retiringController = captureController;
        if (DiagnosticWriteScope.ownedBy(retiringController)) retiringController.closeCamera();
//        Log.d(TAG, "onDestroy() called");
        try {
            captureController.stopBackgroundThread();
        } catch (Exception e) {
            e.printStackTrace();
        }
        // Bounded wait: an unbounded get() on the main thread can hang teardown (ANR) behind a stuck task.
        final long taskDeadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
        for (Future<?> taskResult : new java.util.ArrayList<>(captureController.taskResults)) {
            try {
                taskResult.get(Math.max(1L, taskDeadline - System.nanoTime()),
                        java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.TimeoutException timeout) {
                taskResult.cancel(true);
            } catch (ExecutionException ignored) {
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        settingsBarEntryProvider.removeObserver(mCameraUIEventsListener);
        if (manualModeConsole != null && manualPanelObserver != null) {
            ((ManualModeConsoleImpl) manualModeConsole).getManualModeModel().deleteObserver(manualPanelObserver);
            manualPanelObserver = null;
        }
        if (contentRotator != null) {
            contentRotator.detach();
            contentRotator = null;
        }
        cameraFragmentBinding = null;
        mCameraUIView.destroy();
        mCameraUIView = null;
        mCameraUIEventsListener = null;
        manualModeConsole.onDestroy();

        // Only clear global controller reference if it still points to this dying fragment instance
        if (PhotonCamera.getCaptureController() == this.captureController) {
            PhotonCamera.setCaptureController(null);
        }
        this.captureController = null;

        final java.util.concurrent.ExecutorService retiringExecutor = processExecutorService;
        if (!retiringController.deferDiagnosticTeardown(() -> {
            retiringExecutor.shutdown();
            try {
                if (!retiringExecutor.awaitTermination(retiringController.diagnosticRemainingNanos(),
                        java.util.concurrent.TimeUnit.NANOSECONDS)) {
                    throw new IllegalStateException("UNKNOWN: retiring executor has not terminated");
                }
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("UNKNOWN: retiring executor teardown interrupted", error);
            }
        })) {
            processExecutorService.shutdown();
        }
        Log.d(TAG, "onDestroy() finished");
    }

    private void postDiagnosticUi(View view, Runnable task) {
        if (DiagnosticWriteScope.readOnly() && (view == null || getView() == null)) {
            Log.w(TAG, "Retiring diagnostic UI submission rejected");
            return;
        }
        DiagnosticWriteScope.submit(command -> {
            if (!view.post(command)) throw new IllegalStateException("UNKNOWN: UI post rejected");
        }, () -> {
            if (DiagnosticWriteScope.readOnly() && getView() == null) {
                Log.w(TAG, "Retiring diagnostic UI continuation rejected");
                return;
            }
            task.run();
        });
    }

    @SuppressLint("DefaultLocale")
    private void updateScreenLog(CaptureResult result) {
        postDiagnosticUi(surfaceView, () -> {
            if (captureController == null || !captureController.isCurrentPreviewObservation(result)) return;
            if (mCameraUIView != null) mCameraUIView.updateConfigurationHud(result);
            refreshNightPresetChip();
            int orientation = getCameraFragmentViewModel().getCameraFragmentModel().getOrientation();
            if (mHorizonIndicatorView != null) {
                mHorizonIndicatorView.updateDisplayRotation(activity.getWindowManager().getDefaultDisplay().getRotation());
            }
            if (mViewfinderHudView != null) {
                mViewfinderHudView.setOrientation(orientation);
            }
            if (mTouchFocus != null) {
                mTouchFocus.setOrientation(orientation);
                mTouchFocus.setState(result.get(CaptureResult.CONTROL_AF_STATE));
            }
            int afDataMode = PreferenceKeys.getAfDataValue();
            if (mViewfinderHudView != null) {
                mViewfinderHudView.setHudMode(afDataMode);
            }
            if (afDataMode == 1 || afDataMode == 2) {
                // Mode 1: HUD, Mode 2: HUD + Histogram
                updateViewfinderHud(result, afDataMode);
            } else if (afDataMode == 3) {
                // Mode 3: Full Raw Debug Mode
                boolean isZsl = (captureController != null && captureController.isZslMode());
                String exposureStr;
                String isoStr;
                if (isZsl) {
                    Long expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    Integer isoVal = result.get(CaptureResult.SENSOR_SENSITIVITY);
                    long expTime = (expNs != null) ? expNs : (captureController != null ? captureController.mPreviewExposureTime : 10000000L);
                    int iso = (isoVal != null) ? isoVal : (captureController != null ? captureController.mPreviewIso : 100);
                    exposureStr = ExposureIndex.sec2string(ExposureIndex.time2sec(expTime)) + "s";
                    isoStr = String.valueOf(iso);
                } else {
                    IsoExpoSelector.ExpoPair expoPair = IsoExpoSelector.GenerateExpoPair(-1, captureController);
                    exposureStr = expoPair.ExposureString() + "s";
                    if (expoPair.isShutterTripodBypassed) {
                        exposureStr += " · UNLMT";
                    } else if (expoPair.isShutterLimited) {
                        exposureStr += " · LMT";
                    } else if (expoPair.isShutterManualOverLimit) {
                        exposureStr += " · >LMT";
                    }

                    isoStr = String.valueOf(expoPair.iso);
                    if (expoPair.isIsoLimited) {
                        isoStr += " · LMT";
                    } else if (expoPair.isIsoManualOverLimit) {
                        isoStr += " · >LMT";
                    }
                }

                LinkedHashMap<String, String> stringMap = new LinkedHashMap<>();
                stringMap.put("AF_MODE", getResultFieldName("CONTROL_AF_MODE_", result.get(CaptureResult.CONTROL_AF_MODE)));
                stringMap.put("AF_TRIGGER", getResultFieldName("CONTROL_AF_TRIGGER_", result.get(CaptureResult.CONTROL_AF_TRIGGER)));
                stringMap.put("AF_STATE", getResultFieldName("CONTROL_AF_STATE_", result.get(CaptureResult.CONTROL_AF_STATE)));
                stringMap.put("AE_MODE", getResultFieldName("CONTROL_AE_MODE_", result.get(CaptureResult.CONTROL_AE_MODE)));
                stringMap.put("FLASH_MODE", getResultFieldName("FLASH_MODE_", result.get(CaptureResult.FLASH_MODE)));
                stringMap.put("FOCUS_DISTANCE", String.valueOf(result.get(CaptureResult.LENS_FOCUS_DISTANCE)));
                stringMap.put("EXPOSURE_TIME", exposureStr);
                stringMap.put("ISO", isoStr);
                stringMap.put("Shakiness", String.valueOf(PhotonCamera.getGyro().getShakiness()));
                stringMap.put("TripodShakiness", String.valueOf(PhotonCamera.getGyro().tripodShakiness));
                stringMap.put("Tripod", String.valueOf(PhotonCamera.getGyro().getTripod()));
                stringMap.put("FrameNumber", String.valueOf(result.getFrameNumber()));
                float[] temp = new float[3];
                temp[0] = captureController.mPreviewTemp[0].floatValue();
                temp[1] = captureController.mPreviewTemp[1].floatValue();
                temp[2] = captureController.mPreviewTemp[2].floatValue();
                stringMap.put("White Point", String.format("%.3f %.3f %.3f", temp[0], temp[1], temp[2]));
                MeteringRectangle[] afRect = result.get(CaptureResult.CONTROL_AF_REGIONS);
                stringMap.put("AF_RECT", Arrays.deepToString(afRect));
                if (afRect != null && afRect.length > 0) {
                    RectF rect = getScreenRectFromMeteringRect(afRect[0]);
                    stringMap.put("AF_RECT(px)", rect.toString());
                    surfaceView.setAFRect(rect);
                } else {
                    surfaceView.setAFRect(null);
                }
                MeteringRectangle[] aeRect = result.get(CaptureResult.CONTROL_AE_REGIONS);
                stringMap.put("AE_RECT", Arrays.deepToString(aeRect));
                if (aeRect != null && aeRect.length > 0) {
                    RectF rect = getScreenRectFromMeteringRect(aeRect[0]);
                    stringMap.put("AE_RECT(px)", rect.toString());
                    surfaceView.setAERect(rect);
                } else {
                    surfaceView.setAERect(null);
                }
                surfaceView.setDebugText(Logger.createTextFrom(stringMap));
                surfaceView.refresh();
            } else {
                if (surfaceView.isCanvasDrawn) {
                    surfaceView.clear();
                }
                if (mViewfinderHudView != null) {
                    mViewfinderHudView.clear();
                }
            }
        });
    }

    private long lastHudUpdateTime = 0;
    private static final long HUD_UPDATE_INTERVAL_MS = 150; // Smooth 6.6 Hz update rate to eliminate jitter
    private long lastScreenLogMs = 0;

    private void updateViewfinderHud(CaptureResult result, int afDataMode) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastHudUpdateTime < HUD_UPDATE_INTERVAL_MS) {
            return; // Damping: skip intermediate frame fluctuations to keep HUD rock-steady
        }
        lastHudUpdateTime = now;

        String exposureStr;
        String isoStr;

        // In ZSL mode (Motion without HDR), frames are sourced from live preview stream (hardware AE).
        // In non-ZSL modes (Photo, Night, HDR), frames are shot using IsoExpoSelector's manual calculation.
        boolean isZsl = (captureController != null && captureController.isZslMode());

        if (isZsl) {
            Long expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer isoVal = result.get(CaptureResult.SENSOR_SENSITIVITY);
            long expTime = (expNs != null) ? expNs : (captureController != null ? captureController.mPreviewExposureTime : 10000000L);
            int iso = (isoVal != null) ? isoVal : (captureController != null ? captureController.mPreviewIso : 100);

            exposureStr = ExposureIndex.sec2string(ExposureIndex.time2sec(expTime)) + "s";
            isoStr = "ISO " + iso;
        } else {
            IsoExpoSelector.ExpoPair expoPair = IsoExpoSelector.GenerateExpoPair(-1, captureController);
            exposureStr = expoPair.ExposureString() + "s";
            if (expoPair.isShutterTripodBypassed) {
                exposureStr += " · UNLMT";
            } else if (expoPair.isShutterLimited) {
                exposureStr += " · LMT";
            } else if (expoPair.isShutterManualOverLimit) {
                exposureStr += " · >LMT";
            }

            isoStr = "ISO " + expoPair.iso;
            if (expoPair.isIsoLimited) {
                isoStr += " · LMT";
            } else if (expoPair.isIsoManualOverLimit) {
                isoStr += " · >LMT";
            }
        }

        // 35mm equivalent focal length & aperture calculation (Lens specs)
        int eqFocalLength = 24;
        float aperture = 1.8f;
        CameraCharacteristics chars = CaptureController.mCameraCharacteristics;
        if (chars != null) {
            float[] focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            SizeF sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            float fl = (focalLengths != null && focalLengths.length > 0) ? focalLengths[0] : 4.75f;
            float zoom = 1.0f;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Float zr = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
                if (zr != null) zoom = zr;
            } else {
                Rect crop = result.get(CaptureResult.SCALER_CROP_REGION);
                Rect activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                if (crop != null && activeArray != null && crop.width() > 0) {
                    zoom = (float) activeArray.width() / crop.width();
                }
            }
            if (sensorSize != null && sensorSize.getWidth() > 0) {
                eqFocalLength = Math.round((36.0f / sensorSize.getWidth()) * fl * zoom);
            }

            Float apVal = result.get(CaptureResult.LENS_APERTURE);
            if (apVal != null && apVal > 0.0f) {
                aperture = apVal;
            } else {
                float[] apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
                if (apertures != null && apertures.length > 0) {
                    aperture = apertures[0];
                }
            }
        }
        String lensStr = eqFocalLength + "mm · f/" + String.format(Locale.ROOT, "%.1f", aperture);

        // Focus mode, dynamic AF state & manual distance
        String focusStr;
        Integer afMode = result.get(CaptureResult.CONTROL_AF_MODE);
        Integer afState = result.get(CaptureResult.CONTROL_AF_STATE);
        Float focusDist = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
        boolean isManual = (manualModeConsole != null && manualModeConsole.isManualFocusModeActive())
                || (afMode != null && afMode == CaptureRequest.CONTROL_AF_MODE_OFF);

        if (isManual) {
            if (focusDist == null || focusDist == 0.0f) {
                focusStr = "MF · ∞";
            } else {
                float meters = 1.0f / focusDist;
                focusStr = String.format(Locale.ROOT, "MF · %.1fm", meters);
            }
        } else {
            String modePrefix;
            if (afMode != null && afMode == CaptureRequest.CONTROL_AF_MODE_AUTO) {
                modePrefix = "AF-S";
            } else if (afMode != null && afMode == CaptureRequest.CONTROL_AF_MODE_MACRO) {
                modePrefix = "AF-Macro";
            } else {
                modePrefix = "AF-C";
            }

            String stateLabel = AutoFocusStateLabel.of(afState);
            focusStr = stateLabel.isEmpty() ? modePrefix : modePrefix + " · " + stateLabel;
        }

        // White Balance / CCT in Kelvin
        String wbStr = calculateWhitebalanceString(result);

        // Tripod indicator
        boolean isTripod = PhotonCamera.getGyro() != null && PhotonCamera.getGyro().getTripod();

        // OIS hardware & runtime active status
        boolean oisSupported = false;
        boolean oisActive = true;
        if (chars != null) {
            int[] stabModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION);
            oisSupported = (stabModes != null && stabModes.length > 1);
            if (oisSupported && captureController != null) {
                int oisMode = captureController.getOisMode();
                if (oisMode == 2) {
                    oisActive = false;
                } else if (oisMode == 1) {
                    CameraMode curMode = PhotonCamera.getSettings().selectedMode;
                    boolean isContinuous = (curMode == CameraMode.UNLIMITED);
                    oisActive = !(isTripod || isContinuous);
                } else {
                    oisActive = true;
                }
            }
        }

        if (mViewfinderHudView != null) {
            mViewfinderHudView.setHudData(exposureStr, isoStr, lensStr, focusStr, wbStr, isTripod, oisSupported, oisActive);
        }

        // Trigger live histogram sampling if mode 2 (HUD + Histogram) is active
        if (afDataMode == 2) {
            requestLiveHistogram();
        }
    }

    private String calculateWhitebalanceString(CaptureResult result) {
        ParamController paramController = (captureController != null)
                ? captureController.getParamController() : null;
        int wbVal = (paramController != null) ? paramController.WB : 0;

        // 1. Spot White Balance (SWB) with live Tint indicator (e.g. "SWB · 4400K · G+1.2")
        if (paramController != null && paramController.isSpotWb && wbVal >= 2000) {
            String tint = paramController.spotTintStr;
            return "SWB · " + wbVal + "K" + (tint.isEmpty() ? "" : " · " + tint);
        }

        // 2. Manual Kelvin (MWB) dialed via knob
        if (wbVal >= 2000) {
            return "MWB · " + wbVal + "K";
        }

        // 3. Dynamic Auto White Balance (AWB) from live sensor neutral point
        android.util.Rational[] neutralPoint = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);
        if (neutralPoint == null || neutralPoint.length < 3) {
            if (captureController != null) {
                neutralPoint = captureController.mPreviewTemp;
            }
        }

        if (neutralPoint != null && neutralPoint.length >= 3) {
            int liveKelvin = ColorTemperatureConverter.neutralPointToKelvin(neutralPoint);
            return "AWB · " + liveKelvin + "K";
        }

        return "AWB";
    }

    private Bitmap mHistBitmap = null;
    private long lastHistTime = 0;
    private static final long HIST_INTERVAL_MS = 120; // 8.3 Hz sampling rate for zero CPU load
    private final int[] mHistPixels = new int[128 * 96];
    private final int[][] mHistData = new int[3][64];

    private void requestLiveHistogram() {
        if (textureView == null || surfaceView == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastHistTime < HIST_INTERVAL_MS) {
            return;
        }
        lastHistTime = now;

        if (mHistBitmap == null) {
            mHistBitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                android.view.PixelCopy.request(textureView, mHistBitmap, copyResult -> {
                    if (copyResult == android.view.PixelCopy.SUCCESS) {
                        DiagnosticWriteScope.submit(processExecutorService, this::processHistogramData);
                    }
                }, surfaceView.getHandler() != null ? surfaceView.getHandler() : new android.os.Handler(android.os.Looper.getMainLooper()));
            } catch (Exception ignored) {
            }
        }
    }

    private void processHistogramData() {
        if (mHistBitmap == null || mHistBitmap.isRecycled()) return;
        int w = mHistBitmap.getWidth();
        int h = mHistBitmap.getHeight();
        int size = 64;
        mHistBitmap.getPixels(mHistPixels, 0, w, 0, 0, w, h);

        // Clear previous histogram bins
        for (int i = 0; i < 3; i++) {
            Arrays.fill(mHistData[i], 0);
        }

        int total = w * h;
        for (int i = 0; i < total; i += 2) { // 2x subsampling for maximum performance
            int c = mHistPixels[i];
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;

            // Mathematically neutralize artificial magenta focus peaking boost (delta added equally to R and B)
            int delta = Math.max(0, Math.min(r - g, b - g));
            int cleanR = r - delta;
            int cleanB = b - delta;

            mHistData[0][cleanR * size / 256]++;
            mHistData[1][g * size / 256]++;
            mHistData[2][cleanB * size / 256]++;
        }

        // Square-root compression as in original Histogram.java
        int maxY = 1;
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < size; j++) {
                mHistData[i][j] = (int) Math.sqrt(mHistData[i][j]);
                if (mHistData[i][j] > maxY) {
                    maxY = mHistData[i][j];
                }
            }
        }

        final int calculatedMaxY = maxY;
        if (mViewfinderHudView != null) {
            postDiagnosticUi(mViewfinderHudView, () -> {
                mViewfinderHudView.setHistogramData(mHistData, calculatedMaxY, size);
            });
        }
    }

    private RectF getScreenRectFromMeteringRect(MeteringRectangle meteringRectangle) {
        if (captureController.mImageReaderPreview == null) return new RectF();
        Size size = CaptureController.mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
        if (size == null) {
            size = new Size(captureController.mImageReaderPreview.getWidth(), captureController.mImageReaderPreview.getHeight());
        }
        // The viewfinder frame is the visible preview rect regardless of whether
        // the preview surface is frame-sized or full-bleed.
        View frame = cameraFragmentBinding.layoutViewfinder.viewfinderFrame;
        int frameW = frame != null ? frame.getWidth() : textureView.getWidth();
        int frameH = frame != null ? frame.getHeight() : textureView.getHeight();
        float left = (((float) meteringRectangle.getY() / size.getHeight()) * (frameW));
        float top = (((float) meteringRectangle.getX() / size.getWidth()) * (frameH));
        float width = (((float) meteringRectangle.getHeight() / size.getHeight()) * (frameW));
        float height = (((float) meteringRectangle.getWidth() / size.getWidth()) * (frameH));
        return new RectF(
                frameW - left - width,//Right
                top,  //Top
                frameW - left,
                top + height //Bottom
        );
    }

    private String getResultFieldName(String prefix, Integer value) {
        if(value == null) return "";
        for (Field f : this.metadataFields)
            if (f.getName().startsWith(prefix)) {
                try {
                    if (f.getInt(f) == value)
                        return f.getName().replace(prefix, "").concat("(" + value + ")");
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        return "";
    }

    /**
     * Shows a {@link Toast} on the UI thread.
     *
     * @param text The message to show
     */
    public void showToast(final String text) {
        if (activity != null) {
            UserMessages.show(activity, text, Toast.LENGTH_SHORT);
        }
    }

    public void showSnackBar(final String text) {
        final View v = getView();
        if (v != null) {
            v.post(() -> Snackbar.make(v, text, Snackbar.LENGTH_SHORT).show());
        }
    }

    /**
     * Returns the ConstraintLayout object after adjusting the LayoutParams of Views contained in it.
     * Adjusts the relative position of layout_top-bar and camera_container (= viewfinder + rest of the buttons excluding layout_topbar)
     * depending on the aspect ratio of device.
     * This is done in order to re-organise the camera layout for long displays (having aspect ratio > 16:9)
     *
     * @param aspectRatio     the aspect ratio of device display given by (height in pixels / width in pixels)
     * @param activity_layout here, the layout of activity_main
     * @return Object of {@param activity_layout} after adjustments.
     */
    private ConstraintLayout getAdjustedLayout(float aspectRatio, ConstraintLayout activity_layout) {
        ConstraintLayout camera_container = activity_layout.findViewById(R.id.camera_container);
        ConstraintLayout.LayoutParams camera_containerLP = (ConstraintLayout.LayoutParams) camera_container.getLayoutParams();
        if (aspectRatio > 16f / 9f) {
            DisplayMetrics displayMetrics = activity.getResources().getDisplayMetrics();
            float dpHeight = displayMetrics.heightPixels / displayMetrics.density;
            float dpWidth = displayMetrics.widthPixels / displayMetrics.density;

            float dpmargin = (dpHeight - (dpWidth / 9f * 16f));
            ConstraintLayout.LayoutParams layout_topbarLP = ((ConstraintLayout.LayoutParams) activity_layout.findViewById(R.id.layout_topbar).getLayoutParams());

            layout_topbarLP.topMargin = (int) dpmargin;
            camera_containerLP.bottomMargin = (int) dpmargin;
            camera_containerLP.topToTop = -1;
            camera_containerLP.topToBottom = R.id.layout_topbar;
        }
        return activity_layout;
    }

    /**
     * Logs the device display properties
     *
     * @param dm Object of {@link DisplayMetrics} obtained from Fragment
     */
    private void logDisplayProperties(DisplayMetrics dm) {
        String TAG = "DisplayProps";
        Log.i(TAG, "ScreenResolution = " + Math.max(dm.heightPixels, dm.widthPixels) + "x" + Math.min(dm.heightPixels, dm.widthPixels));
        Log.i(TAG, "AspectRatio = " + ((float) Math.max(dm.heightPixels, dm.widthPixels) / Math.min(dm.heightPixels, dm.widthPixels)));
        Log.i(TAG, "SmallestWidth = " + (int) (Math.min(dm.heightPixels, dm.widthPixels) / (dm.densityDpi / 160f)) + "dp");
    }

    public void initCameraIDLists(CameraManager cameraManager) {
        CameraManager2 manager2 = new CameraManager2(cameraManager, settingsManager);
        this.mCameraLensDataMap = manager2.getCameraLensDataMap();
        // Re-anchor sActiveBackCamId / sActiveFrontCamId to real cameras.
        // The static defaults ("0" / "1") may not exist on every device (e.g. devices
        // whose camera IDs start at 1).  After a full process restart there is no
        // savedInstanceState to restore them, so we must derive them from the map here.
        if (!mCameraLensDataMap.containsKey(sActiveBackCamId)) {
            for (Map.Entry<String, CameraLensData> entry : mCameraLensDataMap.entrySet()) {
                if (entry.getValue().getFacing() == CameraCharacteristics.LENS_FACING_BACK) {
                    sActiveBackCamId = entry.getKey();
                    break;
                }
            }
        }
        if (!mCameraLensDataMap.containsKey(sActiveFrontCamId)) {
            for (Map.Entry<String, CameraLensData> entry : mCameraLensDataMap.entrySet()) {
                if (entry.getValue().getFacing() == CameraCharacteristics.LENS_FACING_FRONT) {
                    sActiveFrontCamId = entry.getKey();
                    break;
                }
            }
        }
    }

    public String cycler(String savedCameraID) {
        CameraLensData selected = mCameraLensDataMap.get(savedCameraID);
        if (selected == null) {
            Log.w(TAG, "Selected camera is absent from the lens roster; flip selects an available lens");
            return mCameraLensDataMap.containsKey(sActiveBackCamId) ? sActiveBackCamId : sActiveFrontCamId;
        }
        if (selected.getFacing() == CameraCharacteristics.LENS_FACING_BACK) {
            sActiveBackCamId = savedCameraID;
            return sActiveFrontCamId;
        } else {
            sActiveFrontCamId = savedCameraID;
            return sActiveBackCamId;
        }
    }

    public void triggerMediaScanner(Uri imageUri) {
        Intent mediaScanIntent = new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE);
//        Bitmap bitmap = BitmapDecoder.from(Uri.fromFile(imageToSave)).scaleBy(0.1f).decode();
        mediaScanIntent.setData(imageUri);
        if (activity != null)
            activity.sendBroadcast(mediaScanIntent);
    }

    /** Leaving the viewfinder ends the take, so in-app navigation waits for Stop. */
    private boolean refuseWhileRecording() {
        if (captureController == null || !captureController.hasOwnedVideoAttempt()) return false;
        showSnackBar("Recording. Press stop first.");
        return true;
    }

    public void launchGallery() {
        if (refuseWhileRecording()) return;
        if (secureSession) {
            promptUnlockForGallery();
            return;
        }
        launchGalleryInternal(false);
    }

    private int galleryRequest;

    private void launchGalleryInternal(boolean unlockedJustNow) {
        if (activity == null || processExecutorService.isShutdown()) return;
        var host = activity;
        int request = ++galleryRequest;
        processExecutorService.execute(() -> {
            Intent viewIntent = buildExternalMediaViewIntent(host.getContentResolver());
            host.runOnUiThread(() -> {
                if (activity != host || !isResumed() || request != galleryRequest
                        || host.getSystemService(android.app.KeyguardManager.class).isDeviceLocked()) return;
                openViewer(viewIntent, unlockedJustNow);
            });
        });
    }

    private void openViewer(Intent viewIntent, boolean unlockedJustNow) {
        if (viewIntent != null) {
            try {
                startActivity(viewIntent);
                return;
            } catch (android.content.ActivityNotFoundException | SecurityException error) {
                Log.w(TAG, "Cannot open media viewer", error);
                if (viewIntent.getType() != null && viewIntent.getType().startsWith("video/")) {
                    showSnackBar(getString(R.string.video_viewer_missing));
                    return;
                }
            }
        }
        try {
            Intent galleryApp = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY);
            galleryApp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(galleryApp);
            return;
        } catch (android.content.ActivityNotFoundException ignored) {
        }
        Intent galleryIntent = new Intent(activity, GalleryActivity.class);
        galleryIntent.putExtra("CameraFragment", true);
        if (unlockedJustNow) {
            galleryIntent.putExtra(SecureCameraHelper.EXTRA_UNLOCKED_JUST_NOW, true);
        }
        startActivity(galleryIntent, null);
    }

    /** Opens the newest DCIM/Camera photo or video via Android's MIME-configured viewer app. */
    @Nullable
    private static Intent buildExternalMediaViewIntent(android.content.ContentResolver cr) {
        android.net.Uri filesUri = android.provider.MediaStore.Files.getContentUri("external");
        String[] proj = {
                android.provider.MediaStore.Files.FileColumns._ID,
                android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE,
                android.provider.MediaStore.Files.FileColumns.MIME_TYPE
        };
        String sel = "(" + android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
                + " OR " + android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE + "="
                + android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO + ")";
        if (android.os.Build.VERSION.SDK_INT >= 29) sel += " AND relative_path='DCIM/Camera/' AND is_pending=0";
        else sel += " AND _data LIKE '%/DCIM/Camera/%'";
        String sort = android.provider.MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC, _id DESC";
        try (android.database.Cursor c = cr.query(filesUri, proj, sel, null, sort)) {
            if (c != null && c.moveToFirst()) {
                long id = c.getLong(0);
                int type = c.getInt(1);
                String mime = c.getString(2);
                boolean isVideo = type == android.provider.MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
                android.net.Uri contentUri = android.content.ContentUris.withAppendedId(
                        isVideo ? android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                                : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        id);
                if (mime == null || mime.isEmpty()) mime = isVideo ? "video/*" : "image/*";
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setDataAndType(contentUri, mime);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                return intent;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "External gallery query failed", e);
        }
        return null;
    }

    /**
     * Lockscreen behavior: the gallery button requires device credentials.
     * Prefer {@code requestDismissKeyguard} (leaves the device genuinely unlocked
     * on success); fall back to the confirm-credential activity on older APIs or
     * dismiss errors.
     */
    private void promptUnlockForGallery() {
        if (activity != null) {
            boolean requested = SecureCameraHelper.requestDismissKeyguard(activity,
                    new SecureCameraHelper.DismissCallback() {
                        @Override
                        public void onDismissSucceeded() {
                            activity.runOnUiThread(() -> launchGalleryInternal(false));
                        }

                        @Override
                        public void onDismissCancelled() {
                            // Stay on the viewfinder; nothing to do.
                        }

                        @Override
                        public void onDismissError() {
                            activity.runOnUiThread(() -> fallbackToConfirmCredential());
                        }
                    });
            if (requested) return;
        }
        fallbackToConfirmCredential();
    }

    private void fallbackToConfirmCredential() {
        boolean launched = SecureCameraHelper.promptUnlock(this, REQUEST_UNLOCK_GALLERY,
                getString(R.string.secure_camera_unlock_title),
                getString(R.string.secure_camera_unlock_gallery_message));
        if (!launched) {
            // No secure lock enrolled: nothing to protect, open directly.
            launchGalleryInternal(true);
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_UNLOCK_GALLERY && resultCode == Activity.RESULT_OK) {
            launchGalleryInternal(true);
        }
    }

    /**
     * Called by {@link CameraActivity} when the secure session starts or ends
     * (device unlocked). Updates gated UI and the gallery thumbnail without restart.
     */
    public void onSecureSessionChanged(boolean secure) {
        secureSession = secure;
        if (!isAdded()) return;
        applySecureSessionUI();
        if (cameraFragmentViewModel != null) {
            if (secure) {
                cameraFragmentViewModel.clearGalleryThumb();
            } else {
                cameraFragmentViewModel.updateGalleryThumb(null);
            }
        }
    }

    /**
     * Hides/disables settings entry points while locked. The gallery button stays
     * visible so users can authenticate from it.
     */
    private void applySecureSessionUI() {
        if (cameraFragmentBinding == null) return;
        View settingsButton = findViewById(R.id.settings_button);
        if (settingsButton != null) {
            settingsButton.setVisibility(secureSession ? View.GONE : View.VISIBLE);
            settingsButton.setEnabled(!secureSession);
        }
        if (cameraFragmentBinding.settingsBar != null) {
            cameraFragmentBinding.settingsBar.setChildVisibility(
                    R.id.settings_bar_settings_button_container,
                    secureSession ? View.GONE : View.VISIBLE);
        }
    }

    public void launchSettings() {
        if (refuseWhileRecording()) return;
        if (secureSession) {
            showSnackBar(getString(R.string.secure_camera_settings_locked));
            return;
        }
        Intent settingsIntent = new Intent(activity, SettingsActivity.class);
        // Pass current camera mode to settings
        settingsIntent.putExtra("camera_mode", PreferenceKeys.getCameraModeOrdinal());
        startActivity(settingsIntent);
    }

    public <T extends View> T findViewById(@IdRes int id) {
        return activity.findViewById(id);
    }

    public void showErrorDialog(String errorMsg) {
        ErrorDialog.newInstance(errorMsg).show(getChildFragmentManager(), FRAGMENT_DIALOG);
    }

    public void showErrorDialog(@StringRes int stringRes) {
        try {
            ErrorDialog.newInstance(getString(stringRes)).show(getChildFragmentManager(), FRAGMENT_DIALOG);
        } catch (Resources.NotFoundException e) {
            showErrorDialog(String.valueOf(stringRes));
        }
    }

    public void invalidateSurfaceView() {
        if (surfaceView != null) {
            surfaceView.invalidate();
        }
    }

    private void showNotification(String processName) {
        NotificationCompat.Builder notificationBuilder = new NotificationCompat.Builder(activity, NOTIFICATION_CHANNEL_ID);
        NotificationChannel channel = new NotificationChannel
                (NOTIFICATION_CHANNEL_ID, "NotificationChannel", NotificationManager.IMPORTANCE_LOW);
        notificationManager.createNotificationChannel(channel);
        notificationBuilder
                .setSmallIcon(R.drawable.ic_round_photo_camera_24)
                .setContentTitle(activity.getString(R.string.app_name))
                .setContentText(activity.getString(R.string.processing_processname, processName))
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setProgress(0, 0, true);
        notificationManager.notify(NOTIFICATION_ID, notificationBuilder.build());
    }

    /** Shows a small preview copy on the gallery button right after the shutter; the saved image replaces it. */
    private void grabQuickThumb() {
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        if (mode == CameraMode.VIDEO || mode == CameraMode.RAWVIDEO || captureController == null) return;
        if (activity instanceof CameraActivity && ((CameraActivity) activity).isExternalImageCaptureRequest()) return;
        android.view.View v = captureController.previewSurface();
        if (!(v instanceof android.opengl.GLSurfaceView) || v.getWidth() <= 0 || v.getHeight() <= 0
                || !((android.opengl.GLSurfaceView) v).getHolder().getSurface().isValid()) return;
        float scale = 200f / Math.max(v.getWidth(), v.getHeight());
        final android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                Math.max(1, Math.round(v.getWidth() * scale)), Math.max(1, Math.round(v.getHeight() * scale)),
                android.graphics.Bitmap.Config.ARGB_8888);
        cameraFragmentViewModel.beginShot();
        try {
            android.view.PixelCopy.request((android.opengl.GLSurfaceView) v, bmp, result -> {
                if (result == android.view.PixelCopy.SUCCESS) cameraFragmentViewModel.showQuickThumb(bmp);
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
        } catch (RuntimeException ignored) {
        }
    }

    private void updateNotification(com.particlesdevs.photoncamera.processing.ProcessingStage st) {
        if (activity == null || notificationManager == null) return;
        notificationManager.notify(NOTIFICATION_ID,
                new NotificationCompat.Builder(activity, NOTIFICATION_CHANNEL_ID)
                        .setSmallIcon(R.drawable.ic_round_photo_camera_24)
                        .setContentTitle(activity.getString(R.string.app_name))
                        .setContentText(st.label)
                        .setOngoing(true)
                        .setOnlyAlertOnce(true)
                        .setPriority(NotificationCompat.PRIORITY_LOW)
                        .setProgress(100, st.percent, false)
                        .build());
    }

    private void stopNotification() {
        notificationManager.cancel(NOTIFICATION_ID);
    }

    //*****************************************************************************************************************
    //**************************************ErrorDialog****************************************************************
    //*****************************************************************************************************************

    /**
     * Shows an error message dialog.
     */
    public static class ErrorDialog extends DialogFragment {

        private static final String ARG_MESSAGE = "message";

        public static ErrorDialog newInstance(String message) {
            ErrorDialog dialog = new ErrorDialog();
            Bundle args = new Bundle();
            args.putString(ARG_MESSAGE, message);
            dialog.setArguments(args);
            return dialog;
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            final Activity activity = getActivity();
            assert getArguments() != null;
            AlertDialog dialog = new MaterialAlertDialogBuilder(activity)
                    .setMessage(getArguments().getString(ARG_MESSAGE))
                    .setPositiveButton(android.R.string.ok, (dialogInterface, i) -> {
                        if (activity != null) {
                            activity.finish();
                        }
                    })
                    .create();
            BlurSupport.blurBehindOnShow(dialog);
            return dialog;
        }
    }

    //*****************************************************************************************************************
    //**************************************CameraEventsListenerImpl***************************************************
    //*****************************************************************************************************************

    void handleSavedStill(boolean saved, Path savedFilePath) {
        boolean externalCapture = activity instanceof CameraActivity
                && ((CameraActivity) activity).isExternalImageCaptureRequest();
        if (saved) {
            Uri imageUri = null;
            if (!externalCapture && savedFilePath != null) {
                triggerMediaScanner(imageUri = Uri.fromFile(savedFilePath.toFile()));
                Log.d(TAG, "ImageSaved: " + savedFilePath);
            }
            if (!externalCapture && getView() != null && mCameraUIView != null)
                cameraFragmentViewModel.updateGalleryThumb(imageUri);
            if (activity instanceof CameraActivity) {
                ((CameraActivity) activity).onStillImageSaved(savedFilePath);
            }
        } else {
            Log.e(TAG, "ImageSavingError");
            if (!externalCapture) showSnackBar("ImageSavingError");
            if (activity instanceof CameraActivity) {
                ((CameraActivity) activity).onStillImageSaveFailed(savedFilePath);
            }
        }
    }

    private class CameraEventsListenerImpl extends CameraEventsListener {
        /**
         * Implementation of {@link ProcessingEventsListener}
         */
        @Override
        public void onProcessingStarted(String processName) {
            logD("onProcessingStarted: " + processName + " Processing Started");
            if (activity != null) activity.runOnUiThread(() -> {
                if (getView() == null || mCameraUIView == null) return;
                mCameraUIView.setProcessingProgressBarIndeterminate(true);
                mCameraUIView.activateShutterButton(true);
                mCameraUIView.lockUIForBurst(false);
            });
            showNotification(processName);
        }

        @Override
        public void onProcessingChanged(Object obj) {
            if (PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO
                    && obj instanceof com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor.RawVideoStats) {
                com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor.RawVideoStats stats =
                        (com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor.RawVideoStats) obj;
                timerFrameCountViewModel.setFrameTimeCnt(
                        new TimerFrameCountViewModel.FrameCntTime(stats.pendingWrites, 0, 0));
                mCameraUIView.updateVideoRecordingInfo(stats.elapsedMs, stats.estimatedBytes, stats.availableBytes);
            } else if (PhotonCamera.getSettings().selectedMode == CameraMode.PANORAMA
                    && obj instanceof Integer) {
                mCameraUIView.setProcessingProgress((Integer) obj);
            } else if (obj instanceof com.particlesdevs.photoncamera.processing.ProcessingStage) {
                com.particlesdevs.photoncamera.processing.ProcessingStage st =
                        (com.particlesdevs.photoncamera.processing.ProcessingStage) obj;
                if (mCameraUIView != null) mCameraUIView.setProcessingProgress(st.percent);
                updateNotification(st);
            }
        }

        @Override
        public void onVideoRecordingStarted() {
            if (mCameraUIView != null) {
                mCameraUIView.setVideoRecordingInfoVisible(true);
            }
            // A recording can also start without a shutter press, after another mode failed.
            if (activity != null) activity.runOnUiThread(() -> {
                if (getView() != null) updateBackIntercept();
                if (getView() != null && mCameraUIView != null && captureController != null
                        && captureController.mIsRecordingVideo) mCameraUIView.setShutterRecording(true);
                if (getView() != null && captureController != null
                        && captureController.isRecorderOnlyEightKRecording()) {
                    // Never cover the Stop button with a dialog during an active take.
                    com.particlesdevs.photoncamera.util.UserMessages.info("8K recording • preview paused until Stop");
                }
            });
        }

        @Override
        public void onVideoRecordingTick(long elapsedMs, long estimatedBytes, long availableBytes) {
            if (mCameraUIView != null) {
                mCameraUIView.updateVideoRecordingInfo(elapsedMs, estimatedBytes, availableBytes);
            }
        }

        @Override
        public void onVideoRecordingStopped() {
            // Posted: the attempt is still owned until finalization returns.
            if (cameraFragmentBinding != null)
                cameraFragmentBinding.getRoot().post(CameraFragment.this::updateBackIntercept);
            if (mCameraUIView != null) {
                mCameraUIView.setVideoRecordingInfoVisible(false);
                if (PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO) {
                    mCameraUIView.setShutterRecording(false);
                }
            }
        }

        @Override
        public void onContinuousCaptureStartFailed(String message) {
            showToast(message);
            CameraMode mode = PhotonCamera.getSettings().selectedMode;
            if (mCameraUIView != null && captureController != null && !captureController.onUnlimited
                    && (mode == CameraMode.RAWVIDEO || mode == CameraMode.UNLIMITED)) {
                mCameraUIView.setShutterRecording(false);
                mCameraUIView.activateShutterButton(true);
                mCameraUIView.lockUIForBurst(false);
                mCameraUIView.setVideoRecordingInfoVisible(false);
            }
        }

        @Override
        public void onLogicalMemberChanged(String memberId) {
            if (memberId != null) {
                auxButtonsViewModel.setActiveId(memberId);
            }
        }

        @Override
        public void onLogicalZoomProgress(float ratio) {
            if (cameraFragmentViewModel != null) {
                cameraFragmentViewModel.setZoomRatio(ratio);
                if (captureController != null) {
                    cameraFragmentViewModel.setZoomOffNative(
                            !captureController.isZoomOnNative(ratio));
                }
            }
        }

        @Override
        public void onFpsModeCorrected() {
            // The fps pref was corrected (e.g. 60 -> 30): refresh the top-bar
            // icon and quick-settings entries to the actual mode.
            try {
                if (activity != null) {
                    activity.runOnUiThread(() -> updateSettingsBar());
                } else {
                    updateSettingsBar();
                }
            } catch (Exception e) {
                Log.e(TAG, "onFpsModeCorrected sync failed", e);
            }
        }

        @Override
        public void onIntervalCaptureChanged() {
            if (!com.particlesdevs.photoncamera.control.IntervalCaptureSequence.processBusy())
                stopNotification();
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                if (getView() == null || mCameraUIView == null || captureController == null) return;
                com.particlesdevs.photoncamera.control.IntervalCaptureSequence.State state =
                        captureController.getIntervalCaptureState();
                boolean panorama = captureController.hasPanoramaCapture();
                mCameraUIView.setShutterRecording(panorama || state.active());
                mCameraUIView.activateShutterButton(!state.pending());
                mCameraUIView.lockUIForBurst(false);
                timerFrameCountViewModel.setTimerText(state.active()
                        ? getString(R.string.interval_capture_progress, state.completed(), state.total())
                        : state.pending() ? getString(R.string.interval_capture_retiring) : "");
                View shutter = findViewById(R.id.shutter_button);
                if (shutter != null) shutter.post(() -> {
                    if (getView() == null || mCameraUIView == null || captureController == null) return;
                    shutter.setContentDescription(getString(
                            captureController.hasPanoramaCapture()
                                    ? R.string.finish_panorama_desc
                                    : captureController.isIntervalCaptureActive()
                                    ? R.string.interval_capture_stop : R.string.take_photo_desc));
                });
            });
        }

        @Override
        public void onPanoramaGuide(PanoramaCaptureSession.Guide guide) {
            if (activity == null) return;
            activity.runOnUiThread(() -> {
                updateBackIntercept();
                if (getView() == null || cameraFragmentBinding == null
                        || captureController == null || mCameraUIView == null) return;
                TextView guideView = cameraFragmentBinding.layoutViewfinder.panoramaGuide;
                PanoramaGuideView overlay = cameraFragmentBinding.layoutViewfinder.panoramaGuideOverlay;
                if (guide == null) {
                    overlay.setLiveFrame(null);
                    overlay.setState(null);
                    guideView.setVisibility(View.GONE);
                    mCameraUIView.setShutterRecording(false);
                    mCameraUIView.activateShutterButton(false);
                    mCameraUIView.lockUIForBurst(captureController.hasPanoramaCapture());
                    return;
                }
                PanoramaCaptureSession.State state = captureController.getPanoramaCaptureState();
                overlay.setUiRotation(uiOrientation.viewRotation());
                overlay.setThumbnails(captureController.getPanoramaThumbnails());
                overlay.setState(captureController.getPanoramaGuideState(guide));
                refreshPanoramaLive(overlay);
                int message = switch (guide.reason()) {
                    case "first_frame" -> R.string.panorama_guide_first;
                    case "overlap_ready" -> R.string.panorama_guide_ready;
                    case "hold_still" -> R.string.panorama_guide_hold;
                    case "too_fast" -> R.string.panorama_guide_fast;
                    case "pitch_drift" -> R.string.panorama_guide_pitch;
                    case "roll_drift" -> R.string.panorama_guide_roll;
                    case "overlap_exceeded" -> R.string.panorama_guide_overlap;
                    case "wrong_direction" -> R.string.panorama_guide_direction;
                    case "yaw_drift" -> R.string.panorama_guide_sideways;
                    case "detecting_direction" -> R.string.panorama_guide_detect;
                    case "ambiguous_diagonal" -> R.string.panorama_guide_diagonal;
                    default -> R.string.panorama_guide_move;
                };
                String text = getString(R.string.panorama_guide_status,
                        state.frames(), state.frameLimit(), getString(message));
                guideView.setText(text);
                guideView.setContentDescription(text);
                // Only real handling problems are red; waiting for the next frame is progress.
                boolean bad = switch (guide.reason()) {
                    case "too_fast", "pitch_drift", "roll_drift", "wrong_direction", "yaw_drift" -> true;
                    default -> false;
                };
                guideView.setTextColor(bad ? 0xFFFF4040 : 0xFFFFFFFF);
                guideView.setVisibility(View.VISIBLE);
                mCameraUIView.setShutterRecording(true);
                mCameraUIView.activateShutterButton(true);
                mCameraUIView.lockUIForBurst(true);
            });
        }

        private void refreshPanoramaLive(PanoramaGuideView overlay) {
            if (panoramaLiveBusy || cameraFragmentBinding == null) return;
            android.view.View texture = cameraFragmentBinding.texture;
            if (!(texture instanceof android.opengl.GLSurfaceView view)
                    || view.getWidth() <= 0 || view.getHolder().getSurface() == null
                    || !view.getHolder().getSurface().isValid()) return;
            int w = Math.max(2, view.getWidth() / 6);
            int h = Math.max(2, view.getHeight() / 6);
            if (panoramaLiveFrame == null || panoramaLiveFrame.getWidth() != w
                    || panoramaLiveFrame.getHeight() != h) {
                panoramaLiveFrame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            }
            panoramaLiveBusy = true;
            Bitmap target = panoramaLiveFrame;
            try {
                android.view.PixelCopy.request(view, target, result -> {
                    panoramaLiveBusy = false;
                    if (result == android.view.PixelCopy.SUCCESS && overlay.getVisibility() == View.VISIBLE)
                        overlay.setLiveFrame(target);
                }, new android.os.Handler(android.os.Looper.getMainLooper()));
            } catch (RuntimeException error) {
                panoramaLiveBusy = false;
                logD("panorama live preview skipped: " + error);
            }
        }

        @Override
        public void onProcessingFinished(Object obj) {
            logD("onProcessingFinished: " + obj);
            String timing = com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.finish("saved", android.os.SystemClock.elapsedRealtime());
            if (timing != null) logD("ShutterTimeline " + timing);
            stopNotification();
            if (activity != null) activity.runOnUiThread(() -> {
                updateBackIntercept();
                if (getView() == null || mCameraUIView == null) return;
                mCameraUIView.setProcessingProgressBarIndeterminate(false);
                mCameraUIView.activateShutterButton(true);
                mCameraUIView.lockUIForBurst(false);
            });

        }

        @Override
        public void notifyImageSavedStatus(boolean saved, Path savedFilePath) {
            handleSavedStill(saved, savedFilePath);
        }

        @Override
        public void onIntervalCaptureFailed() {
            activity.runOnUiThread(() -> ConflictConfirm.ask(
                    "Interval and timelapse capture are only supported with RAW output on a RAW-capable"
                            + " back camera.\nSwitch the output format to RAW + JPEG?"
                            + " (Pick the main back camera if it still fails.)",
                    () -> {
                        PreferenceKeys.setSaveRaw(1);
                        com.particlesdevs.photoncamera.util.UserMessages.info("Adjusted: output format set to RAW + JPEG");
                    }));
        }

        @Override
        public void onProcessingError(Object obj) {
            if (obj instanceof String)
                showToast((String) obj);
            if (activity instanceof CameraActivity) {
                ((CameraActivity) activity).onStillImageSaveFailed(null);
            }
            onProcessingFinished("Processing Finished Unexpectedly!!");
        }

        //*****************************************************************************************************************

        /**
         * Implementation of {@link CaptureEventsListener}
         */
        @Override
        public void onFrameCountSet(int frameCount) {
            mCameraUIView.setCaptureProgressMax(frameCount);
        }

        @Override
        public void onCaptureStillPictureStarted(Object o) {
            if (PhotonCamera.getSettings().selectedMode != CameraMode.RAWVIDEO) {
                mCameraUIView.setCaptureProgressBarOpacity(1.0f);
                mCameraUIView.lockUIForBurst(true);
                if (textureView != null) {
                    textureView.post(() -> {
                        textureView.animate().cancel();
                        textureView.setAlpha(0.35f);
                        textureView.animate().alpha(1f).setDuration(140).start();
                    });
                }
            }
        }

        private long prevPlayTime = 0;
        @Override
        public void onFrameCaptureStarted(Object o) {
            long seekDelay = 50;
            if(prevPlayTime + seekDelay < System.currentTimeMillis()){
                prevPlayTime = System.currentTimeMillis();
                MediaPlayer player = burstPlayer;
                if (player != null) {
                    player.seekTo(0);
                }
            }
        }

        @Override
        public void onBurstPrepared(Object o) {
        }
        @Override
        public void onFrameCaptureProgressed(Object o) {
        }

        @Override
        public void onFrameCaptureCompleted(Object o) {
            if (PhotonCamera.getSettings().selectedMode != CameraMode.RAWVIDEO) {
                mCameraUIView.incrementCaptureProgressBar(1);
                if (o instanceof TimerFrameCountViewModel.FrameCntTime) {
                    timerFrameCountViewModel.setFrameTimeCnt((TimerFrameCountViewModel.FrameCntTime) o);
                }
            }
        }

        @Override
        public void onCaptureSequenceCompleted(Object o) {
            if (PreferenceKeys.isCameraSoundsOn()) {
                MediaPlayer player = endPlayer;
                if (player != null) {
                    player.start();
                }
            }
            timerFrameCountViewModel.clearFrameTimeCnt();
            mCameraUIView.resetCaptureProgressBar();
            mCameraUIView.lockUIForBurst(false);
            // The frames are in: take the next photo now, even while this one waits to be saved.
            var settings = PhotonCamera.getSettings();
            if (settings != null && (settings.selectedMode == CameraMode.PHOTO
                    || settings.selectedMode == CameraMode.MOTION)) {
                mCameraUIView.activateShutterButton(true);
            }
            mCameraUIView.setVideoRecordingInfoVisible(false);
            textureView.post(() -> textureView.setAlpha(1f));
        }

        @Override
        public void onPreviewCaptureCompleted(CaptureResult captureResult) {
            if (DiagnosticWriteScope.readOnly() && (getView() == null || captureController == null)) {
                Log.w(TAG, "Retiring preview UI callback rejected");
                return;
            }
            // While recording, the per-frame UI post (orientation, AF state,
            // HUD) runs at sensor rate for no visible benefit and pressures
            // the UI queue/GC at 30/60fps: throttle to the HUD interval.
            if (captureController != null && captureController.mIsRecordingVideo) {
                long now = android.os.SystemClock.uptimeMillis();
                if (now - lastScreenLogMs < HUD_UPDATE_INTERVAL_MS) return;
                lastScreenLogMs = now;
            }
            updateScreenLog(captureResult);
        }

        /**
         * Implementation of abstract methods of {@link CameraEventsListener}
         */

        @Override
        public void onOpenCamera(CameraManager cameraManager) {
            initCameraIDLists(cameraManager);
            refreshLensPillAndZoomModel();
            updateLensHighlight();
        }

        @Override
        public void onShutterFree() {
            if (mCameraUIView != null) mCameraUIView.activateShutterButton(true);
        }

        @Override
        public void onRecordingZoom(float ratio) {
            if (cameraFragmentViewModel != null) cameraFragmentViewModel.setZoomRatio(ratio);
        }

        /**
         * Rebuilds the lens pill and the zoom-controller lens model for the
         * current mode: logical members in video logical mode, physical
         * lenses otherwise. Runs on cold open and on every restart-driven
         * open (e.g. photo&lt;-&gt;video mode switches), so neither side
         * keeps the other's stale pill. Idempotent while the target is
         * unchanged.
         */
        private void refreshLensPillAndZoomModel() {
            mVideoLogicalMembers = captureController != null
                    ? captureController.getEffectiveLogicalMembers()
                    : new ArrayList<>();
            if (!mVideoLogicalMembers.isEmpty()) {
                auxButtonsViewModel.showLogicalMembers(
                        com.particlesdevs.photoncamera.api.LogicalCameraResolver
                                .toCameraLensData(mVideoLogicalMembers));
            } else {
                auxButtonsViewModel.rebuildCameraLists(mCameraLensDataMap);
            }
            // Feed the lens model into the zoom controller so pinch can
            // switch lenses and zoom below 1.0x (ultra-wide).
            updateZoomLensModel();
        }

        private void updateZoomLensModel() {
            if (captureController == null || mCameraLensDataMap == null) return;
            if (!mVideoLogicalMembers.isEmpty()) {
                String anchor = captureController.configureLogicalZoomLenses(mVideoLogicalMembers);
                auxButtonsViewModel.setActiveId(anchor);
                return;
            }
            CameraLensData active = mCameraLensDataMap.get(PreferenceKeys.getCameraID());
            int facing = active != null
                    ? active.getFacing()
                    : CameraCharacteristics.LENS_FACING_BACK;
            captureController.configureZoomLenses(mCameraLensDataMap, facing);
            auxButtonsViewModel.setActiveId(PreferenceKeys.getCameraID());
        }

        @Override
        public void onCameraRestarted() {
            // Same-sensor ISZ transitions keep the overlay (grid/HUD stay
            // valid); everything else wipes it for a fresh lens.
            if (!CameraManager2.isIszVirtual(PhotonCamera.getSettings().mCameraID)) {
                surfaceView.clear();
                if (mViewfinderHudView != null) mViewfinderHudView.clear();
            }
            mCameraUIView.refresh(CaptureController.isProcessing);
            mTouchFocus.resetFocusCircle();
        }

        @Override
        public void onCharacteristicsUpdated(CameraCharacteristics characteristics) {
            if (getView() == null || captureController == null || mCameraUIView == null) {
                Log.w(TAG, "Retiring characteristics UI callback rejected");
                return;
            }
            boolean preserveIntervalManual = captureController.consumeIntervalManualRecovery(manualModeConsole, getView());
            // See onCameraRestarted: the overlay survives same-sensor ISZ entry.
            if (!CameraManager2.isIszVirtual(PhotonCamera.getSettings().mCameraID)) {
                surfaceView.clear();
                if (mViewfinderHudView != null) mViewfinderHudView.clear();
            }
            // Authoritative per-open refresh: mode-switch restarts bypass
            // onOpenCamera, so the pill/zoom model is rebuilt here too.
            refreshLensPillAndZoomModel();
            if (captureController != null) {
                if (captureController.isZoomDrivenLensSwitch()) {
                    // The zoom target changed because a lens switch occurred. Preserve
                    // the effective zoom so the new lens continues where the user left
                    // off, re-expressing any crop on the new sensor.
                    captureController.clearZoomDrivenLensSwitch();
                } else if (!preserveIntervalManual) {
                    // A manual lens/camera switch invalidates the existing crop.
                    captureController.resetZoom();
                }
                cameraFragmentViewModel.setZoomRatio(captureController.getZoomRatio());
                updateLensHighlight();
                cameraFragmentViewModel.setZoomOffNative(
                        !captureController.isZoomOnNative(captureController.getZoomRatio()));
                if (lensZoomBarController != null) lensZoomBarController.refreshZoomRange();
            }
            Boolean flashAvailable = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            mCameraUIView.showFlashButton(flashAvailable != null && flashAvailable);
            manualModeConsole.setPreserveManualWb(PreferenceKeys.isPreserveManualWbOn());
            try (var trace = captureController.traceStartupInitialManualUi()) {
                try {
                    com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops.setVideoFps(
                            captureController.isVideoMode()
                                    ? (PreferenceKeys.isVideoLab() ? Integer.parseInt(PreferenceKeys.getVideoLabFps())
                                    : com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode()))
                                    : 0);
                    if (!preserveIntervalManual) manualModeConsole.init(activity, characteristics);
                } finally {
                    captureController.traceStartupManualUiEnd();
                }
            }
            installManualLabelGestures();
            captureController.setManualModeConsole(manualModeConsole);
            manualModeConsole.onResume();
        }

        @Override
        public void onPreviewSessionReady() {
            CameraUIView ui = getCameraUIView();
            if (ui instanceof CameraUIViewImpl) {
                ((CameraUIViewImpl) ui).onPreviewSessionReady();
            }
        }

        @Override
        public void onSavedModeRecallCancelled(long ticket, String reason) {
            CameraUIView ui = getCameraUIView();
            if (ui instanceof CameraUIViewImpl) {
                ((CameraUIViewImpl) ui).onSavedModeRecallCancelled(ticket, reason);
            }
        }

        @Override
        public void onError(Object o) {
            if (o instanceof String) {
                showErrorDialog(o.toString());
            }
            if (o instanceof Integer) {
                showErrorDialog((Integer) o);
            }
        }

        @Override
        public void onFatalError(String errorMsg) {
            logE("onFatalError: " + errorMsg);
            activity.finish();
        }

        @Override
        public void onRequestTriggerMediaScanner(Uri fileUri) {
            triggerMediaScanner(fileUri);
        }
    }


}
