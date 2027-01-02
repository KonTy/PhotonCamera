package com.particlesdevs.photoncamera.api;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.capture.CaptureEventsListener;
import com.particlesdevs.photoncamera.capture.PanoramaCaptureSession;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;

import java.io.File;

/**
 * Class primarily responsible for interfacing between camera/capture/processing related events and the UI
 */
public abstract class CameraEventsListener implements CaptureEventsListener, ProcessingEventsListener {
    protected String TAG = "CameraEventsListener";

    protected void logD(String msg) {
        Log.d(TAG, msg);
    }

    protected void logE(String msg) {
        Log.e(TAG, msg);
    }

    public abstract void onOpenCamera(CameraManager cameraManager);

    public abstract void onCameraRestarted();

    public abstract void onCharacteristicsUpdated(CameraCharacteristics characteristics);

    public abstract void onError(Object o);

    public abstract void onFatalError(String errorMsg);

    public abstract void onRequestTriggerMediaScanner(Uri f);

    /** Fired when MediaRecorder video capture actually starts. */
    public void onVideoRecordingStarted() {}

    /** Periodic (~2Hz) progress while a MediaRecorder video is running. */
    public void onVideoRecordingTick(long elapsedMs, long estimatedBytes, long availableBytes) {}

    /** Fired when MediaRecorder video capture stops. */
    public void onVideoRecordingStopped() {}

    /** A stable preview session is ready after the latest route/session generation. */
    public void onPreviewSessionReady() {}

    /** A pending saved-mode recall retired before validated completion. */
    public void onSavedModeRecallCancelled(long ticket, String reason) {}

    /** A continuous RAW/unlimited attempt failed before its saver started. */
    public void onContinuousCaptureStartFailed(String message) {
        onProcessingError(message);
    }

    /** Fired when a seamless logical-member switch is applied (no reopen). */
    public void onLogicalMemberChanged(String memberId) {}

    /** Fired per tick while a smooth logical zoom animates (ratio rendered). */
    public void onLogicalZoomProgress(float ratio) {}

    /** The zoom of a running take changed; the lens model stays as it is. */
    public void onRecordingZoom(float ratio) {}

    /** A still is under way and the shutter may be tapped again. */
    public void onShutterFree() {}

    /** Fired when the fps mode was corrected (e.g. unsupported 60fps -> 30). */
    public void onFpsModeCorrected() {}

    public void onIntervalCaptureChanged() {}

    /** Current guided-sweep state; {@code null} means the sweep has retired. */
    public void onPanoramaGuide(PanoramaCaptureSession.Guide guide) {}
}
