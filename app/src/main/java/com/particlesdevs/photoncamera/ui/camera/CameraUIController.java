package com.particlesdevs.photoncamera.ui.camera;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.CountDownTimer;
import android.util.Size;

import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.util.Log;
import android.view.View;

import androidx.lifecycle.Observer;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.DiagnosticWriteScope;
import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;
import com.particlesdevs.photoncamera.circularbarlib.util.Motion;
import com.particlesdevs.photoncamera.control.CountdownTimer;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingType;
import com.particlesdevs.photoncamera.ui.camera.model.TopBarSettingsData;
import com.particlesdevs.photoncamera.ui.camera.views.AuxButtonsLayout;
import com.particlesdevs.photoncamera.ui.camera.views.FlashButton;
import com.particlesdevs.photoncamera.ui.camera.views.TimerButton;

/**
 * Implementation of {@link CameraUIEventsListener}
 * <p>
 * Responsible for converting user inputs into actions
 */
final class CameraUIController implements CameraUIEventsListener,
        Observer<TopBarSettingsData<?, ?>>, AuxButtonsLayout.AuxButtonListener {
    private static final String TAG = "CameraUIController";
    private final CameraFragment cameraFragment;
    private CountDownTimer countdownTimer;
    private View shutterButton;

    public CameraUIController(CameraFragment cameraFragment) {
        this.cameraFragment = cameraFragment;
    }

    @SuppressLint("NonConstantResourceId")
    @Override
    public void onClick(View view) {
        // The recorder owns Stop even if a mode change or controls refresh is in flight.
        if (view.getId() == R.id.shutter_button && cameraFragment.captureController != null
                && cameraFragment.captureController.mIsRecordingVideo) {
            shutterButton = view;
            cameraFragment.captureController.VideoEnd();
            view.setActivated(true);
            setShutterRecording(false);
            return;
        }
        if (view.getId() == R.id.shutter_button
                && cameraFragment.captureController != null
                && cameraFragment.captureController.hasPanoramaCapture()) {
            if (cameraFragment.captureController.isPanoramaCaptureActive()) {
                cameraFragment.captureController.finishPanoramaCapture();
            } else {
                cameraFragment.showSnackBar(cameraFragment.getString(R.string.quick_busy));
            }
            return;
        }
        if (view.getId() == R.id.shutter_button
                && cameraFragment.captureController != null
                && cameraFragment.captureController.hasHyperlapseRender()) {
            cameraFragment.captureController.cancelHyperlapseRender();
            return;
        }
        if (view.getId() == R.id.shutter_button
                && cameraFragment.captureController != null
                && cameraFragment.captureController.hasSuperSteadyRender()) {
            cameraFragment.captureController.cancelSuperSteadyRender();
            return;
        }
        if (cameraFragment.captureController != null && cameraFragment.captureController.hasIntervalCapture()) {
            if (view.getId() == R.id.shutter_button
                    && cameraFragment.captureController.isIntervalCaptureActive()) {
                stopIntervalCapture();
            } else cameraFragment.showSnackBar(cameraFragment.getString(R.string.interval_capture_busy));
            return;
        }
        if (DiagnosticWriteScope.blocksSetup() && view.getId() != R.id.shutter_button) {
            Log.w(TAG, "UNKNOWN: competing diagnostic UI change rejected");
            return;
        }
        switch (view.getId()) {
            case R.id.shutter_button:
                shutterButton = view;
                Log.d(TAG, "shutter tap, countdown pending=" + view.isHovered());
                switch (PhotonCamera.getSettings().selectedMode) {
                    case PHOTO:
                    case MOTION:
                    case NIGHT:
                        if (view.isHovered()) resetTimer();
                        else startTimer();
                        break;
                    case PANORAMA:
                        try {
                            boolean accepted = cameraFragment.captureController.startPanoramaCapture();
                            view.setActivated(!accepted);
                            setShutterRecording(accepted);
                        } catch (IllegalArgumentException | IllegalStateException error) {
                            Log.e(TAG, "Panorama could not start", error);
                            cameraFragment.showSnackBar(error.getMessage() == null
                                    ? cameraFragment.getString(R.string.quick_busy)
                                    : error.getMessage());
                            view.setActivated(true);
                            setShutterRecording(false);
                        }
                        break;
                    case UNLIMITED:
                    case RAWVIDEO:
                        if (!cameraFragment.captureController.onUnlimited) {
                            boolean accepted = cameraFragment.captureController.callUnlimitedStart();
                            view.setActivated(!accepted);
                            setShutterRecording(accepted);
                        } else {
                            cameraFragment.captureController.callUnlimitedEnd();
                            view.setActivated(true);
                            setShutterRecording(false);
                        }
                        break;
                    case VIDEO:
                        boolean accepted = cameraFragment.captureController.VideoStart();
                        view.setActivated(!accepted);
                        setShutterRecording(accepted);
                        break;
                }
                break;
            case R.id.settings_button:
                cameraFragment.launchSettings();
                break;

            case R.id.hdrx_toggle_button:
                PreferenceKeys.setHdrX(!PreferenceKeys.isHdrXOn());
                if (PreferenceKeys.isHdrXOn())
                    CaptureController.setTargetFormat(CaptureController.RAW_FORMAT);
                else
                    CaptureController.setTargetFormat(CaptureController.YUV_FORMAT);
                cameraFragment.showSnackBar(cameraFragment.getString(R.string.hdrx) + ':' + onOff(PreferenceKeys.isHdrXOn()));
                this.restartCamera();
                break;

            case R.id.gallery_image_button:
                cameraFragment.launchGallery();
                break;

            case R.id.eis_toggle_button:
                if (PreferenceKeys.isHyperlapse()) {
                    cameraFragment.showSnackBar(
                            cameraFragment.getString(R.string.hyperlapse_eis_required));
                    return;
                }
                PreferenceKeys.setVideoStabilization((PreferenceKeys.getVideoStabilization() + 1) % PreferenceKeys.STABILIZATION_AUTO_FRAME);
                cameraFragment.showSnackBar(cameraFragment.getString(R.string.eis_toggle_text) + ':'
                        + cameraFragment.getString(stabilizationLabel(PreferenceKeys.getVideoStabilization())));
                if (PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO) {
                    cameraFragment.captureController.applyVideoStabilization();
                }
                cameraFragment.updateSettingsBar();
                break;

            case R.id.fps_toggle_button:
                if (rejectVideoLabFpsChange()) return;
                PreferenceKeys.setFpsMode(PreferenceKeys.getFpsMode() >= 3
                        ? 0 : PreferenceKeys.getFpsMode() + 1);
                cameraFragment.captureController.applyFpsRange();
                cameraFragment.cameraFragmentBinding.layoutTopbar.fpsToggleButton
                        .setFpsModeState(PreferenceKeys.getFpsMode());
                cameraFragment.updateSettingsBar();
                break;

            case R.id.quad_res_toggle_button:
                if (!cameraFragment.captureController.allowCameraChange(PreferenceKeys.getCameraID())) return;
                PreferenceKeys.setQuadBayer(!PreferenceKeys.isQuadBayerOn());
                cameraFragment.showSnackBar(cameraFragment.getString(R.string.quad_bayer_toggle_text) + ':' + onOff(PreferenceKeys.isQuadBayerOn()));
                this.restartCamera();
                cameraFragment.updateSettingsBar();
                break;

            case R.id.flip_camera_button:
                String flipTarget = cameraFragment.cycler(PreferenceKeys.getCameraID());
                if (!cameraFragment.captureController.allowCameraChange(flipTarget)) return;
                view.animate().rotationBy(180).setDuration(Motion.durationLong1(view.getContext()))
                        .setInterpolator(Motion.emphasized(view.getContext())).start();
                //cameraFragment.textureView.animate().rotationBy(360).setDuration(450).start();
                //PreferenceKeys.setCameraID(cycler(PreferenceKeys.getCameraID()));
                resetManualToAuto("lens switch");
                setID(flipTarget);
                this.restartCamera();
                break;
            case R.id.grid_toggle_button:
                PreferenceKeys.setGridValue((PreferenceKeys.getGridValue() + 1) % view.getResources().getStringArray(R.array.vf_grid_entryvalues).length);
                view.setSelected(PreferenceKeys.getGridValue() != 0);
                cameraFragment.invalidateSurfaceView();
                cameraFragment.updateSettingsBar();
                break;

            case R.id.flash_button:
                PreferenceKeys.setAeMode((PreferenceKeys.getAeMode() + 1) % 2); //cycles in 0 (torch), 1 (off)
                ((FlashButton) view).setFlashValueState(PreferenceKeys.getAeMode());
                cameraFragment.captureController.setPreviewAEModeRebuild(PreferenceKeys.getAeMode());
                cameraFragment.updateSettingsBar();
                break;

            case R.id.countdown_timer_button:
                PreferenceKeys.setCountdownTimerIndex((PreferenceKeys.getCountdownTimerIndex() + 1) % view.getResources().getIntArray(R.array.countdowntimer_entryvalues).length);
                ((TimerButton) view).setTimerIconState(PreferenceKeys.getCountdownTimerIndex());
                cameraFragment.updateSettingsBar();
                break;
        }
    }

    private int getTimerValue(Context context) {
        int[] timerValues = context.getResources().getIntArray(R.array.countdowntimer_entryvalues);
        return timerValues[PreferenceKeys.getCountdownTimerIndex()];
    }

    private void startTimer() {
        if (this.shutterButton != null) {
            this.shutterButton.setHovered(true);
            this.countdownTimer = new CountdownTimer(
                    cameraFragment.findViewById(R.id.frameTimer),
                    getTimerValue(this.shutterButton.getContext()) * 1000L, 1000,
                    this::onTimerFinished).start();
        }
    }

    private void resetTimer() {
        if (this.countdownTimer != null) this.countdownTimer.cancel();
        if (this.shutterButton != null) this.shutterButton.setHovered(false);
    }

    @Override
    public boolean onAuxButtonClicked(String id) {
        Log.d(TAG, "onAuxButtonClicked() called with: id = [" + id + "]");
        var camera = cameraFragment.captureController;
        if (camera != null && camera.mIsRecordingVideo) {
            float ratio = camera.zoomController.lensRatio(id);
            if (!Float.isFinite(ratio) || ratio < camera.getMinZoom() || ratio > camera.getMaxZoom()) {
                cameraFragment.showSnackBar("Outside the current recording zoom range. Stop before changing cameras.");
            } else {
                camera.rampRecordingZoom(ratio);
                if (!camera.isVideoLogicalActive() && !id.equals(camera.zoomController.getActiveLensId()))
                    com.particlesdevs.photoncamera.util.UserMessages.info("Digital zoom on the current recording lens");
            }
            return false; // A ratio request is not proof of a physical lens change.
        }
        if (cameraFragment.captureController == null
                || !cameraFragment.captureController.allowCameraChange(id)) return false;
        if (id != null
                && com.particlesdevs.photoncamera.api.LogicalCameraResolver.isMemberId(id)
                && cameraFragment.captureController != null
                && cameraFragment.captureController.isVideoLogicalActive()) {
            // Logical member tap: seamless zoom on the open device, no reopen.
            cameraFragment.captureController.zoomToLogicalMember(id);
            return true;
        }
        setID(id);
        this.restartCamera();
        return true;
    }

    private void setID(String input) {
        PreferenceKeys.setCameraID(String.valueOf(input));
    }

    @Override
    public boolean onCameraModeChanged(CameraMode cameraMode) {
        if (cameraFragment.captureController.hasPanoramaCapture()
                || cameraFragment.captureController.hasHyperlapseRender()
                || cameraFragment.captureController.hasSuperSteadyRender()
                || cameraFragment.captureController.hasIntervalCapture()) {
            cameraFragment.showSnackBar(cameraFragment.getString(R.string.interval_capture_busy));
            return false;
        }
        if (cameraFragment.captureController.hasOwnedVideoAttempt()) {
            cameraFragment.captureController.allowCameraChange(PreferenceKeys.getCameraID());
            return false;
        }
        int previousMode = PreferenceKeys.getCameraModeOrdinal();
        if (previousMode == cameraMode.ordinal()) return true;
        cameraFragment.captureController.blackoutNow();
        saveManual(previousMode);
        resetManualToAuto("mode switch");
        boolean lensChanged = false;
        if (cameraMode == CameraMode.NIGHT) {
            String cur = PreferenceKeys.getCameraID();
            String main = com.particlesdevs.photoncamera.ui.camera.data.NightMainLens
                    .forNight(cameraFragment.mCameraLensDataMap, cur);
            if (!main.equals(cur)) {
                PreferenceKeys.setCameraID(main);
                com.particlesdevs.photoncamera.ui.camera.CameraFragment.sActiveBackCamId = main;
                lensChanged = true;
            }
        }
        PreferenceKeys.setCameraModeOrdinal(cameraMode.ordinal());
        Log.d(TAG, "onCameraModeChanged() called with: cameraMode = [" + cameraMode + "]");
        switch (cameraMode) {
            case PHOTO:
            case MOTION:
            case NIGHT:
            case UNLIMITED:
            case RAWVIDEO:
            case PANORAMA:
            default:
                break;
            case VIDEO:
                PreferenceKeys.setCameraModeOrdinal(CameraMode.VIDEO.ordinal());
                break;
        }
        if (!lensChanged && cameraFragment.captureController.trySwitchIdlePreview(
                CameraMode.valueOf(previousMode), cameraMode)) {
            resetTimer();
            restoreManual(cameraMode);
            return PreferenceKeys.getCameraModeOrdinal() == cameraMode.ordinal();
        }
        if (previousMode == CameraMode.VIDEO.ordinal() || cameraMode == CameraMode.VIDEO) {
            cameraFragment.captureController.beginPreviewModeChange();
        }
        this.restartCamera();
        restoreManual(cameraMode);
        boolean committed = PreferenceKeys.getCameraModeOrdinal() == cameraMode.ordinal();
        if (!committed) Log.e(TAG, "Mode preference did not retain requested " + cameraMode.name());
        return committed;
    }

    @Override
    public void onPause() {
        this.resetTimer();
        if (cameraFragment.captureController != null) {
            if (cameraFragment.captureController.hasPanoramaCapture())
                cameraFragment.captureController.cancelPanoramaCapture();
            if (cameraFragment.captureController.hasHyperlapseRender())
                cameraFragment.captureController.cancelHyperlapseRender();
            if (cameraFragment.captureController.hasSuperSteadyRender())
                cameraFragment.captureController.cancelSuperSteadyRender();
            stopIntervalCapture();
        }
    }

    private final com.particlesdevs.photoncamera.ui.camera.controls.ManualMemory manualMemory =
            new com.particlesdevs.photoncamera.ui.camera.controls.ManualMemory();

    private com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel manualModel() {
        var console = cameraFragment.getManualModeConsole();
        return console == null ? null : console.getManualParamModel();
    }

    private void saveManual(int modeOrdinal) {
        var model = manualModel();
        if (model == null) return;
        manualMemory.save(CameraControlsController.toMode(CameraMode.valueOf(modeOrdinal)),
                model.getCurrentEvValue(), model.getCurrentISOValue(), model.getCurrentExposureValue(),
                model.getCurrentWbValue(), model.getCurrentFocusValue(), model.isManualMode());
    }

    private void restoreManual(CameraMode mode) {
        var model = manualModel();
        double[] v = manualMemory.recall(CameraControlsController.toMode(mode));
        if (model == null || v == null) return;
        Log.d(TAG, "Manual values restored for " + mode);
        model.setCurrentEvValue(v[0]);
        model.setCurrentISOValue(v[1]);
        model.setCurrentExposureValue(v[2]);
        model.setCurrentWbValue(v[3]);
        model.setCurrentFocusValue(v[4]);
    }

    /** Manual focus/ISO/shutter must not leak into Auto after a mode or lens change. */
    private void resetManualToAuto(String reason) {
        var console = cameraFragment.getManualModeConsole();
        if (console == null) return;
        var model = console.getManualParamModel();
        if (model == null || !model.isManualMode()) return;
        Log.d(TAG, "Auto restored (" + reason + "): dropping manual focus/ISO/shutter");
        model.reset(true);
    }

    private void restartCamera() {
        this.resetTimer();
        cameraFragment.captureController.restartCamera();
    }

    private String onOff(boolean value) {
        return value ? "On" : "Off";
    }

    private static int stabilizationLabel(int mode) {
        return mode == PreferenceKeys.STABILIZATION_OPTICAL ? R.string.eis_optical
                : mode == PreferenceKeys.STABILIZATION_AUTO_FRAME ? R.string.eis_auto_frame
                : mode == PreferenceKeys.STABILIZATION_HORIZON ? R.string.eis_horizon_lock
                : mode == PreferenceKeys.STABILIZATION_SUPER ? R.string.eis_super_steady
                : mode == PreferenceKeys.STABILIZATION_STANDARD ? R.string.eis_standard : R.string.off;
    }

    private void setShutterRecording(boolean recording) {
        if (cameraFragment.getCameraUIView() != null) {
            cameraFragment.getCameraUIView().setShutterRecording(recording);
        }
    }

    private void onTimerFinished() {
        this.shutterButton.setHovered(false);
        this.shutterButton.setActivated(false);
        this.shutterButton.setClickable(false);
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        try {
            if ((mode == CameraMode.PHOTO || mode == CameraMode.NIGHT)
                    && PreferenceKeys.getIntervalCaptureCount() != 1) {
                if (PreferenceKeys.isTimelapseMovie())
                    cameraFragment.captureController.startTimelapseCapture(timelapseSpec(mode));
                else
                    cameraFragment.captureController.startIntervalCapture(
                            PreferenceKeys.getIntervalCaptureCount(),
                            PreferenceKeys.getIntervalCapturePeriodMillis());
                return;
            }
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException | ClassCastException error) {
            Log.e(TAG, "Interval capture could not start", error);
            cameraFragment.showSnackBar(cameraFragment.getString(R.string.interval_capture_failed));
            cameraFragment.getCameraUIView().activateShutterButton(true);
            return;
        }
        cameraFragment.captureController.takePicture();
    }

    /** Lapse movies cap the encoder bitrate; a higher video bitrate (e.g. Auto 300 Mbit/s) is clamped, not rejected. */
    static int lapseBitrateBps(int bitrateMbps) {
        return Math.min(Math.multiplyExact(bitrateMbps, 1_000_000), TimelapseCaptureSpec.MAX_BITRATE_BPS);
    }

    static TimelapseCaptureSpec timelapseSpec(CameraMode mode) {
        if (mode != CameraMode.PHOTO && mode != CameraMode.NIGHT)
            throw new IllegalStateException("Timelapse requires Photo or Night");
        Size output = Size.parseSize(PreferenceKeys.getVideoResolution());
        int fps = PreferenceKeys.isVideoLab()
                ? Integer.parseInt(PreferenceKeys.getVideoLabFps())
                : VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode());
        if (fps == 0) fps = 30;
        int bitrateMbps = PreferenceKeys.isVideoLab()
                ? Integer.parseInt(PreferenceKeys.getVideoLabBitrate())
                : PreferenceKeys.getVideoBitrateMbps();
        int bitrate = lapseBitrateBps(bitrateMbps);
        int count = PreferenceKeys.getIntervalCaptureCount();
        long interval = PreferenceKeys.getIntervalCapturePeriodMillis();
        return mode == CameraMode.NIGHT
                ? TimelapseCaptureSpec.nightSky(count,
                TimelapseCaptureSpec.nightSkyAdmissionInterval(interval), output.getWidth(),
                output.getHeight(), fps, bitrate, PreferenceKeys.isVideoHevc())
                : TimelapseCaptureSpec.normal(count, interval, output.getWidth(),
                output.getHeight(), fps, bitrate, PreferenceKeys.isVideoHevc());
    }

    private void stopIntervalCapture() {
        CaptureController camera = cameraFragment.captureController;
        if (camera == null) return;
        if (camera.hasPanoramaCapture()) {
            camera.cancelPanoramaCapture();
            return;
        }
        var timelapse = camera.getTimelapseCaptureState();
        if (timelapse != null && timelapse.active()) camera.stopTimelapseCapture();
        else camera.stopIntervalCapture();
    }

    @Override
    public void onChanged(TopBarSettingsData<?, ?> topBarSettingsData) {
        if (DiagnosticWriteScope.readOnly()) {
            Log.w(TAG, "UNKNOWN: diagnostic status/preference UI change rejected");
            return;
        }
        if (topBarSettingsData != null && topBarSettingsData.getType() != null && topBarSettingsData.getValue() != null) {
            if (topBarSettingsData.getType() instanceof SettingType) {
                SettingType type = (SettingType) topBarSettingsData.getType();
                Object value = topBarSettingsData.getValue();
                switch (type) {
                    case FLASH:
                        PreferenceKeys.setAeMode((Integer) value); //cycles in 0,1,2,3
                        cameraFragment.captureController.setPreviewAEModeRebuild(PreferenceKeys.getAeMode());
                        cameraFragment.cameraFragmentBinding.layoutTopbar.flashButton.setFlashValueState((Integer) value);
                        break;
                    case HDRX:
                        PreferenceKeys.setHdrX(value.equals(1));
                        if (value.equals(1))
                            CaptureController.setTargetFormat(CaptureController.RAW_FORMAT);
                        else
                            CaptureController.setTargetFormat(CaptureController.YUV_FORMAT);
                        this.restartCamera();
                        break;
                    case QUAD:
                        PreferenceKeys.setQuadBayer(value.equals(1));
                        this.restartCamera();
                        break;
                    case GRID:
                        PreferenceKeys.setGridValue((Integer) value);
                        cameraFragment.invalidateSurfaceView();
                        break;
                    case FPS_60:
                        if (rejectVideoLabFpsChange()) return;
                        PreferenceKeys.setFpsMode((Integer) value);
                        cameraFragment.captureController.applyFpsRange();
                        cameraFragment.cameraFragmentBinding.layoutTopbar.fpsToggleButton
                                .setFpsModeState((Integer) value);
                        break;
                    case TIMER:
                        PreferenceKeys.setCountdownTimerIndex((Integer) value);
                        cameraFragment.cameraFragmentBinding.layoutTopbar.countdownTimerButton.setTimerIconState((Integer) value);
                        break;
                    case EIS:
                        if (PreferenceKeys.isHyperlapse()) {
                            cameraFragment.showSnackBar(
                                    cameraFragment.getString(R.string.hyperlapse_eis_required));
                            break;
                        }
                        PreferenceKeys.setVideoStabilization((Integer) value);
                        if (PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO) {
                            cameraFragment.captureController.applyVideoStabilization();
                        }
                        break;
                    case RAW:
                        PreferenceKeys.setSaveRaw((Integer) value);
                        break;
                    case BATTERY_SAVER:
                        PreferenceKeys.setBatterySaver(value.equals(1));
                        break;
                    case BRACKETING:
                        PreferenceKeys.setBracketingMode((Integer) value);
                        // Update HDR class to use the new bracketing mode
                        IsoExpoSelector.HDR = (Integer) value > 0;
                        break;
                    case AE_METERING_STD:
                        PreferenceKeys.setAeMeteringStd((Integer) value);
                        cameraFragment.captureController.applyAeMetering();
                        break;

                }
                cameraFragment.cameraFragmentBinding.layoutTopbar.invalidateAll();
            }
        }

    }

    private boolean rejectVideoLabFpsChange() {
        if (PreferenceKeys.getCameraModeOrdinal() != CameraMode.VIDEO.ordinal() || !PreferenceKeys.isVideoLab()) {
            return false;
        }
        cameraFragment.showSnackBar(cameraFragment.getString(
                R.string.video_lab_fps_settings_indicator, PreferenceKeys.getVideoLabFps()));
        return true;
    }
}
