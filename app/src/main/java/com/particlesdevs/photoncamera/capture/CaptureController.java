package com.particlesdevs.photoncamera.capture;
/*
 * Copyright 2020 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import com.particlesdevs.photoncamera.util.UserMessages;
import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import com.particlesdevs.photoncamera.tracking.Box;
import com.particlesdevs.photoncamera.tracking.SubjectTracker;
import com.particlesdevs.photoncamera.tracking.SubjectTrackingService;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.MeteringRectangle;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.CamcorderProfile;
import android.media.ImageReader;
import android.media.MediaRecorder;
import com.particlesdevs.photoncamera.processing.encoder.VideoFraming;
import com.particlesdevs.photoncamera.processing.encoder.VideoTrial;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import com.particlesdevs.photoncamera.util.Allocator;
import com.particlesdevs.photoncamera.util.CameraRequestTiming;
import com.particlesdevs.photoncamera.util.CameraBootTiming;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;
import com.particlesdevs.photoncamera.util.Log;
import android.util.Range;
import android.util.Rational;
import android.util.Size;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.api.Camera2ApiAutoFix;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.processing.render.SpecificSettingSensor;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CameraReflectionApi;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.api.VendorTagUtils;
import com.particlesdevs.photoncamera.api.LogicalCameraResolver;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingGuard;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingLease;
import com.particlesdevs.photoncamera.circularbarlib.util.Motion;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;
import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.control.IntervalCaptureSequence;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.debugclient.DebugSender;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.manual.FocusDistance;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.HdrRawMerge;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.PanoramaStitcher;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;
import com.particlesdevs.photoncamera.processing.StillCaptureCompletion;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseGyroPath;
import com.particlesdevs.photoncamera.processing.hyperlapse.LapseSegments;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyFrameTiming;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyGuardrails;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyMotion;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyMoviePipeline;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyRuntimeState;
import com.particlesdevs.photoncamera.processing.eis.EisCapture;
import com.particlesdevs.photoncamera.processing.autoframe.AutoFrameGlRenderer;
import com.particlesdevs.photoncamera.processing.autoframe.AutoFramePath;
import com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig;
import com.particlesdevs.photoncamera.processing.encoder.TimelapseMovieEncoder;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Combo;
import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;
import com.particlesdevs.photoncamera.processing.encoder.VideoRules;
import com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor;
import com.particlesdevs.photoncamera.processing.parameters.EvBracket;
import com.particlesdevs.photoncamera.processing.parameters.ExposureIndex;
import com.particlesdevs.photoncamera.processing.parameters.FrameNumberSelector;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.processing.parameters.ResolutionSolution;
import com.particlesdevs.photoncamera.processing.parameters.ColorTemperatureConverter;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.FocusSettings;
import com.particlesdevs.photoncamera.app.LapseRenderService;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.settings.annotations.SensorConfig;
import com.particlesdevs.photoncamera.ui.camera.CameraFragment;
import com.particlesdevs.photoncamera.ui.camera.CameraActivity;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.TimerFrameCountViewModel;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.AutoFitPreviewView;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.PreviewBlackout;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView;
import com.particlesdevs.photoncamera.util.log.Logger;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.TestOnly;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import android.media.Image;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import com.particlesdevs.photoncamera.processing.ImageFrame;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import com.particlesdevs.photoncamera.processing.MultiCellCfa;
import com.particlesdevs.photoncamera.processing.opengl.remosaic.RemosaicEngine;
import com.particlesdevs.photoncamera.processing.ImageSaverSelector;
import com.particlesdevs.photoncamera.processing.StillMemory;
import com.particlesdevs.photoncamera.processing.SaverImplementation;
import com.particlesdevs.photoncamera.processing.ShotSettings;

import static android.hardware.camera2.CameraMetadata.CONTROL_AE_MODE_ON;
import static android.hardware.camera2.CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO;
import static android.hardware.camera2.CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON;
import static android.hardware.camera2.CameraMetadata.FLASH_MODE_TORCH;
import static android.hardware.camera2.CaptureRequest.COLOR_CORRECTION_MODE;
import static android.hardware.camera2.CaptureRequest.CONTROL_AE_MODE;
import static android.hardware.camera2.CaptureRequest.CONTROL_AE_REGIONS;
import static android.hardware.camera2.CaptureRequest.CONTROL_AF_MODE;
import static android.hardware.camera2.CaptureRequest.CONTROL_AF_REGIONS;
import static android.hardware.camera2.CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE;
import static android.hardware.camera2.CaptureRequest.FLASH_MODE;

/**
 * Class responsible for image capture and sending images for subsequent processing
 * <p>
 * All relevant events are notified to cameraEventsListener
 * <p>
 * Constructor {@link CaptureController#CaptureController(Activity, ExecutorService, CameraEventsListener)}
 */
public class CaptureController implements MediaRecorder.OnInfoListener {
    public static final int RAW_FORMAT = ImageFormat.RAW_SENSOR;
    public static final int YUV_FORMAT = ImageFormat.YUV_420_888;
    /** Legacy vendor-private RAW buffer usage retained by the qualified camera route. */
    private static final long RAW_IMAGE_READER_VENDOR_USAGE = 0x00100000L;
    // Depth of the RAW ImageReader in RAW video mode.
    private static final int RAW_VIDEO_MAX_IMAGES = 16;
    private static final String TAG = CaptureController.class.getSimpleName();
    public List<Future<?>> taskResults = new ArrayList<>();
    private final ExecutorService processExecutor;
    /**
     * Camera state: Showing camera preview.
     */
    private static final int STATE_PREVIEW = 0;
    /**
     * Camera state: Waiting for the focus to be locked.
     */
    private static final int STATE_WAITING_LOCK = 1;
    /**
     * Camera state: Waiting for the exposure to be precapture state.
     */
    private static final int STATE_WAITING_PRECAPTURE = 2;
    /**
     * Camera state: Waiting for the exposure state to be something other than precapture.
     */
    private static final int STATE_WAITING_NON_PRECAPTURE = 3;
    /**
     * Camera state: Picture was taken.
     */
    private static final int STATE_PICTURE_TAKEN = 4;
    private static final int STATE_CLOSED = 5;
    /**
     * Max preview width that is guaranteed by Camera2 API
     */
    private static final int MAX_PREVIEW_WIDTH = 1920;
    /**
     * Max preview height that is guaranteed by Camera2 API
     */
    private static final int MAX_PREVIEW_HEIGHT = 1080;
    /**
     * Timeout for the pre-capture sequence.
     */
    private static final long PRECAPTURE_TIMEOUT_MS = 100;
    private static final int SENSOR_ORIENTATION_DEFAULT_DEGREES = 90;
    private static final int SENSOR_ORIENTATION_INVERSE_DEGREES = 270;
    /**
     * Conversion from screen rotation to JPEG orientation.
     */
    private static final SparseIntArray ORIENTATIONS = new SparseIntArray();
    private static final SparseIntArray DEFAULT_ORIENTATIONS = new SparseIntArray();
    private static final SparseIntArray INVERSE_ORIENTATIONS = new SparseIntArray();

    private boolean useMaximumResolutionKey = false;

    static {
        ORIENTATIONS.append(Surface.ROTATION_0, 90);
        ORIENTATIONS.append(Surface.ROTATION_90, 0);
        ORIENTATIONS.append(Surface.ROTATION_180, 270);
        ORIENTATIONS.append(Surface.ROTATION_270, 180);
    }

    static {
        DEFAULT_ORIENTATIONS.append(Surface.ROTATION_0, 90);
        DEFAULT_ORIENTATIONS.append(Surface.ROTATION_90, 0);
        DEFAULT_ORIENTATIONS.append(Surface.ROTATION_180, 270);
        DEFAULT_ORIENTATIONS.append(Surface.ROTATION_270, 180);
    }

    static {
        INVERSE_ORIENTATIONS.append(Surface.ROTATION_0, 270);
        INVERSE_ORIENTATIONS.append(Surface.ROTATION_90, 180);
        INVERSE_ORIENTATIONS.append(Surface.ROTATION_180, 90);
        INVERSE_ORIENTATIONS.append(Surface.ROTATION_270, 0);
    }

    private Map<String, CameraCharacteristics> mCameraCharacteristicsMap = new HashMap<>();
    public static CameraCharacteristics mCameraCharacteristics;
    public static CaptureResult mCaptureResult;
    public static CaptureRequest mCaptureRequest;

    public static CaptureResult mPreviewCaptureResult;
    public static CaptureRequest mPreviewCaptureRequest;
    public static int mPreviewTargetFormat = ImageFormat.JPEG;
    public boolean isDualSession = false;

    @SensorConfig(title = "Session Type",
            defaultValue = 0, min = 0, max = 65535, step = 0,
            description = "Camera capture session type (0 = regular)")
    public int sessionType = 0;

    /** Legacy OIS code (0 on, 1 auto, 2 off) of the current still mode's STEADY chip, which replaces the per-sensor OIS config. */
    public int getOisMode() {
        return PhotoStabilization.legacyCode(
                PreferenceKeys.getPhotoStabilization(PhotonCamera.getSettings().selectedMode));
    }

    @SensorConfig(
            title = "Exposure Balance",
            description = "Shift balance between shutter speed and ISO. Photo and Night modes only",
            entries = {
                    "0.25x (Max SNR Bias)",
                    "0.35x (High SNR Bias)",
                    "0.50x (Medium SNR Bias)",
                    "0.71x (Slight SNR Bias)",
                    "1.00x (Balanced / Default)",
                    "1.41x (Slight Speed Bias)",
                    "2.00x (Medium Speed Bias)",
                    "2.83x (High Speed Bias)",
                    "4.00x (Max Speed Bias)"
            },
            entryValues = {"0.25", "0.35", "0.5", "0.71", "1.0", "1.41", "2.0", "2.83", "4.0"},
            defaultValue = 1.0f
    )
    public float exposureBalanceMultiplier = 1.0f;

    @SensorConfig(
            title = "ISO Limit",
            description = "Limit the maximum sensitivity allowed",
            entries = {"400", "800", "1600", "3200", "6400", "12800", "Max Analog ISO / 4", "Max Analog ISO / 2", "Max Analog ISO", "Sensor Max ISO"},
            entryValues = {"400", "800", "1600", "3200", "6400", "12800", "-4", "-3", "-2", "-1"},
            defaultValue = -1
    )
    public int exposureBalanceIsoLimit = -1;

    @SensorConfig(
            title = "Shutter Limit",
            description = "Limit the maximum exposure duration allowed",
            entries = {
                    "1/500", "1/250", "1/125", "1/90", "1/60", "1/45", "1/30", "1/20", 
                    "1/15", "1/10", "1/8", "1/6", "1/4", 
                    "1/3", "1/2", "1.0", "2.0", "Auto Safe (Lens Reciprocal)", "Sensor Max Time"
            },
            entryValues = {
                    "0.002", "0.004", "0.008", "0.0111", "0.0167", "0.0222", "0.0333", "0.05", 
                    "0.0667", "0.1", "0.125", "0.1667", "0.25", 
                    "0.3333", "0.5", "1.0", "2.0", "-2", "-1"
            },
            defaultValue = -1.0f
    )
    public float exposureBalanceShutterLimit = -1.0f;

    private static int mTargetFormat = RAW_FORMAT;
    private ManualModeConsole manualModeConsole;
    private final ParamController paramController;
    public TouchFocus mTouchFocus;
    private final SubjectAutoFocus mSubjectFocus = createSubjectFocus();
    private int[] mAppearancePixels;
    private int mAppearanceW, mAppearanceH;
    private long mAppearanceAt;

    private SubjectAutoFocus createSubjectFocus() {
        SubjectAutoFocus focus = new SubjectAutoFocus();
        focus.setSampler(this::sampleAppearance);
        return focus;
    }

    private final com.particlesdevs.photoncamera.control.LumaTracker mObjectTracker =
            new com.particlesdevs.photoncamera.control.LumaTracker();
    private float[] mObjectTap;
    private volatile boolean mObjectLoop;
    private boolean mObjectHadBox;
    private volatile long trackGeneration;
    private int mObjectTicks;
    private float mObjectOffX, mObjectOffY;
    private final com.particlesdevs.photoncamera.control.ObjectFocusGate mObjectGate =
            new com.particlesdevs.photoncamera.control.ObjectFocusGate();

    /**
     * Tap-to-subject: people and faces go to the shared SubjectTracker (re-acquired after occlusion);
     * anything else falls back to the luma patch tracker below.
     */
    public boolean isObjectTracking() { return mTrackedByService || mObjectLoop; }

    public void startObjectTrack(float x, float y, View frame) {
        if (mTextureView == null || frame == null) return;
        long generation = ++trackGeneration;
        var indicator = mTrackBox;
        if (indicator != null) indicator.post(() -> {
            if (generation == trackGeneration && indicator == mTrackBox) indicator.beginTap(x, y);
        });
        int[] fl = new int[2], sl = new int[2];
        frame.getLocationInWindow(fl);
        mTextureView.getLocationInWindow(sl);
        SubjectTrackingService svc = tracking();
        if (svc.available()) {
            mObjectOffX = fl[0] - sl[0]; mObjectOffY = fl[1] - sl[1];
            mTrackedByService = true;
            mServiceHadBox = false;
            mObjectGate.reset();
            svc.tap(x + fl[0] - sl[0], y + fl[1] - sl[1]);
            return;
        }
        startLumaObjectTrack(x, y, frame);
    }

    public View previewSurface() { return mTextureView; }

    private SubjectTrackingService mTracking;
    private volatile boolean mTrackedByService, mServiceHadBox;

    private SubjectTrackingService tracking() {
        if (mTracking == null) mTracking = new SubjectTrackingService(activity, () -> mTextureView,
                new SubjectTrackingService.Listener() {
                    @Override public void onFrame(SubjectTracker.Target t, java.util.List<Box> faces, int vw, int vh) {
                        onSubjectFrame(t, faces, vw, vh);
                    }
                    @Override public void onTapMiss(float x, float y) {
                        if (!mTrackedByService) return;
                        mTrackedByService = false;
                        if (mTextureView != null) startLumaAtSurface(x, y, mObjectOffX, mObjectOffY);
                    }
                });
        return mTracking;
    }

    /** Tracking thread: draw the subject/face boxes and steer AF at the eye, else the face, else the body. */
    private void onSubjectFrame(SubjectTracker.Target t, java.util.List<Box> faces, int vw, int vh) {
        final GLPreview view = mTextureView;
        if (view == null) return;
        boolean tapMode = mTrackedByService;
        boolean personAf = PreferenceKeys.isPersonAf();
        int[] o = new int[2];
        view.getLocationInWindow(o);
        if (tapMode && mTrackedByService && mTrackBox != null) {
            long generation = trackGeneration;
            final com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView tb = mTrackBox;
            final int state; final float[] r;
            if (t == null) { state = com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView.LOST; r = null; }
            else {
                state = t.state == SubjectTracker.LockState.TRACKING
                        ? com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView.LOCKED
                        : com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView.SEARCHING;
                r = new float[]{(float) t.box.left * vw + o[0], (float) t.box.top * vh + o[1],
                        (float) t.box.right * vw + o[0], (float) t.box.bottom * vh + o[1]};
            }
            tb.post(() -> {
                if (generation == trackGeneration && mTrackedByService && (r != null || mServiceHadBox)) tb.update(state, r);
            });
        }
        if (!tapMode && personAf && mFaceBox != null) {
            final com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView fb = mFaceBox;
            int n = 0;
            final float[] rects = new float[com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView.MAX * 4];
            Box primary = t != null && t.faceBox != null ? t.faceBox : null;
            if (primary != null) {
                n = putRect(rects, n, primary, vw, vh, o);
            }
            for (Box f : faces) {
                if (n >= com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView.MAX) break;
                if (primary != null && f.iou(primary) > 0.7) continue;
                n = putRect(rects, n, f, vw, vh, o);
            }
            final int count = n;
            final float[] eyeBox = t != null && t.eye != null && t.eyeBox != null && t.state == SubjectTracker.LockState.TRACKING
                    ? new float[]{(float) t.eye[0] * vw + o[0], (float) t.eye[1] * vh + o[1],
                    Math.max(10f, (float) t.eyeBox.width() * vw / 2f)} : null;
            mFaceShown = n > 0;
            fb.post(() -> fb.update(count, rects, eyeBox));
        }
        if (t == null || t.state != SubjectTracker.LockState.TRACKING) {
            if (tapMode && mServiceHadBox && t == null) {
                mServiceHadBox = false;
                mTrackedByService = false;
                if (mTouchFocus != null) mTouchFocus.releaseObject();
            }
            if (!tapMode && personAf && mFaceAfActive && SystemClock.elapsedRealtime() - mFaceSeenAt > 700) clearFaceAf();
            return;
        }
        mFaceSeenAt = SystemClock.elapsedRealtime();
        if (tapMode && (mObjectTap != null || mObjectTracker.active())) {
            synchronized (this) { mObjectTracker.reset(); mObjectTap = null; }
            publishObjectBox(null);
        }
        double fx, fy;
        com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target part = PreferenceKeys.getSubjectFocusTarget();
        boolean wantEye = part.usesEye(), wantFace = part.name().endsWith("FACE") || wantEye;
        Box body = t.personBox != null ? t.personBox : t.box;
        if (wantEye && t.eye != null) { fx = t.eye[0]; fy = t.eye[1]; }
        else if (wantFace && t.faceBox != null) { fx = t.faceBox.cx(); fy = t.faceBox.cy(); }
        else {
            fx = body.cx(); fy = body.top + body.height() * (wantFace ? 0.2 : 0.35);
            if (wantFace && !part.automatic()) subjectPartHint(wantEye && t.faceBox != null ? "Eye not resolved - following face"
                    : "Face too small - following body");
        }
        if (tapMode && mTrackedByService) {
            float cx = (float) fx * vw - mObjectOffX, cy = (float) fy * vh - mObjectOffY;
            if (mObjectGate.accept(SystemClock.elapsedRealtime(), cx, cy, vw)) {
                try { mTouchFocus.followObject(cx, cy); } catch (RuntimeException e) { Log.w(TAG, "subject follow skipped", e); }
            }
            mServiceHadBox = true;
        } else if (!tapMode && personAf) {
            drivePersonAf((float) fx * vw, (float) fy * vh, t.eye != null, vw, SystemClock.elapsedRealtime());
        }
    }

    private long mPartHintAt;

    private void subjectPartHint(String msg) {
        long now = SystemClock.elapsedRealtime();
        if (now - mPartHintAt < 4000) return;
        mPartHintAt = now;
        showToast(msg);
    }

    private static int putRect(float[] out, int n, Box b, int vw, int vh, int[] o) {
        out[n * 4] = (float) b.left * vw + o[0]; out[n * 4 + 1] = (float) b.top * vh + o[1];
        out[n * 4 + 2] = (float) b.right * vw + o[0]; out[n * 4 + 3] = (float) b.bottom * vh + o[1];
        return n + 1;
    }

    private float mPersonAfX = Float.NaN, mPersonAfY;

    private void drivePersonAf(float x, float y, boolean eye, int vw, long now) {
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        TouchFocus tf = mTouchFocus;
        if (builder == null || tf == null || burst || tf.isTouchFocus || isSubjectFocusActive()
                || mCameraCharacteristics == null) return;
        Integer maximum = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        if (maximum == null || maximum <= 0) return;
        float moved = Float.isNaN(mPersonAfX) ? Float.MAX_VALUE : (float) Math.hypot(x - mPersonAfX, y - mPersonAfY);
        if (mFaceAfActive && (moved < 0.03f * vw || now - mFaceAfAt < 250)) return;
        android.hardware.camera2.params.MeteringRectangle region = tf.subjectRegion(x, y, eye ? 0.5f : 1f);
        if (region == null) return;
        mPreviewMeteringAF = new MeteringRectangle[]{region};
        builder.set(CONTROL_AF_REGIONS, mPreviewMeteringAF);
        meterArea(builder, mPreviewMeteringAF);
        mFaceAfActive = true; mPersonAfX = x; mPersonAfY = y; mFaceAfAt = now;
        try { rebuildPreviewBuilder(); } catch (RuntimeException e) { Log.w(TAG, "person AF update skipped", e); }
    }

    /** Luma patch tracker for non-person objects. */
    private void startLumaObjectTrack(float x, float y, View frame) {
        if (mTextureView == null || frame == null) return;
        int[] fl = new int[2], sl = new int[2];
        frame.getLocationInWindow(fl);
        mTextureView.getLocationInWindow(sl);
        int dx = fl[0] - sl[0], dy = fl[1] - sl[1];
        startLumaAtSurface(x + dx, y + dy, dx, dy);
    }

    private void startLumaAtSurface(float x, float y, float dx, float dy) {
        synchronized (this) {
            mObjectTracker.reset();
            mObjectTap = new float[]{x, y};
            mObjectOffX = dx; mObjectOffY = dy;
            mObjectHadBox = false; mObjectGate.reset();
            if (mObjectLoop) return;
            mObjectLoop = true;
        }
        if (!scheduleObjectTick(0)) {
            synchronized (this) { mObjectLoop = false; }
        }
    }

    /**
     * Posts the next tracker tick on the current background handler. Returns false (and ends the
     * loop) when the handler was retired by a session teardown, so a late callback never touches null.
     */
    private boolean scheduleObjectTick(long delayMs) {
        Handler handler = mBackgroundHandler;
        boolean posted = handler != null && handler.getLooper().getThread().isAlive()
                && handler.postDelayed(this::objectTick, delayMs);
        if (!posted) {
            synchronized (this) { mObjectLoop = false; }
        }
        return posted;
    }

    public void stopObjectTrack() {
        long generation = ++trackGeneration;
        mTrackedByService = false;
        if (mTracking != null) mTracking.release();
        final com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView tb = mTrackBox;
        if (tb != null && mSubjectFocus != null && !mSubjectFocus.active())
            tb.post(() -> {
                if (generation == trackGeneration) tb.update(com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView.NONE, null);
            });
        synchronized (this) { mObjectTracker.reset(); mObjectTap = null; }
    }

    private android.graphics.Bitmap mObjBmp;
    private int[] mObjPx;
    private byte[] mObjLuma;

    private void objectTick() {
        final android.opengl.GLSurfaceView view = mTextureView;
        synchronized (this) {
            if (view == null || (mObjectTap == null && !mObjectTracker.active())) { mObjectLoop = false; return; }
        }
        if (view.getWidth() <= 0 || !view.getHolder().getSurface().isValid()) {
            scheduleObjectTick(200);
            return;
        }
        final Handler tickHandler = mBackgroundHandler;
        final long generation = trackGeneration;
        if (tickHandler == null) {
            synchronized (this) { mObjectLoop = false; }
            return;
        }
        final int w = Math.max(1, view.getWidth() / 6), h = Math.max(1, view.getHeight() / 6);
        if (mObjBmp == null || mObjBmp.getWidth() != w || mObjBmp.getHeight() != h) {
            mObjBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            mObjPx = new int[w * h];
            mObjLuma = new byte[w * h];
        }
        final android.graphics.Bitmap bmp = mObjBmp;
        final int[] px = mObjPx;
        final byte[] luma = mObjLuma;
        try {
            android.view.PixelCopy.request(view, bmp, result -> {
                if (generation != trackGeneration) { scheduleObjectTick(0); return; }
                float[] box = null;
                synchronized (CaptureController.this) {
                    if (result == android.view.PixelCopy.SUCCESS && (mObjectTap != null || mObjectTracker.active())) {
                        long t0 = SystemClock.elapsedRealtimeNanos();
                        bmp.getPixels(px, 0, w, 0, 0, w, h);
                        for (int i = 0; i < px.length; i++) {
                            int c = px[i];
                            luma[i] = (byte) (((c >> 16 & 255) * 77 + (c >> 8 & 255) * 150 + (c & 255) * 29) >> 8);
                        }
                        if (mObjectTap != null) {
                            int size = Math.max(8, Math.min(w, h) / 6);
                            if (mObjectTracker.start(luma, w, h, (int) (mObjectTap[0] * w / view.getWidth()),
                                    (int) (mObjectTap[1] * h / view.getHeight()), size)) Log.d("ObjectTrack", "start ok " + w + "x" + h);
                            else Log.d("ObjectTrack", "start rejected (flat patch or out of frame)");
                            mObjectTap = null;
                        } else {
                            mObjectTracker.update(luma, w, h);
                            float[] lb = mObjectTracker.box();
                            Log.v("ObjectTrack", "state=" + mObjectTracker.state() + " score=" + mObjectTracker.score()
                                    + (lb == null ? "" : " box=" + (int) lb[0] + "," + (int) lb[1]));
                            if (++mObjectTicks % 30 == 0) Log.d("ObjectTrack", "cpu ms/frame="
                                    + (SystemClock.elapsedRealtimeNanos() - t0) / 1e6 + " " + w + "x" + h);
                        }
                        float[] b = mObjectTracker.box();
                        if (b != null) box = new float[]{b[0] * view.getWidth() / w, b[1] * view.getHeight() / h,
                                b[2] * view.getWidth() / w, b[3] * view.getHeight() / h};
                    }
                }
                if (tickHandler != mBackgroundHandler) {
                    synchronized (CaptureController.this) { mObjectLoop = false; }
                    return;
                }
                publishObjectBox(box);
                try {
                    driveObjectFocus(box, view.getWidth());
                } catch (RuntimeException e) {
                    Log.w("ObjectTrack", "focus follow skipped, session is changing", e);
                }
                scheduleObjectTick(66);
            }, tickHandler);
        } catch (RuntimeException e) {
            scheduleObjectTick(200);
        }
    }

    private void driveObjectFocus(float[] box, int viewWidth) {
        TouchFocus tf = mTouchFocus;
        if (tf == null) return;
        if (box != null) {
            float cx = (box[0] + box[2]) / 2f - mObjectOffX, cy = (box[1] + box[3]) / 2f - mObjectOffY;
            boolean first = !mObjectHadBox && mObjectGate.accept(SystemClock.elapsedRealtime(), cx, cy, viewWidth);
            if (first || (mObjectHadBox && mObjectGate.accept(SystemClock.elapsedRealtime(), cx, cy, viewWidth)))
                tf.followObject(cx, cy);
            mObjectHadBox = true;
        } else if (mObjectHadBox) {
            mObjectHadBox = false;
            mObjectGate.reset();
            tf.releaseObject();
        }
    }

    private void publishObjectBox(float[] r) {
        final long generation = trackGeneration;
        com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView box = mTrackBox;
        final android.opengl.GLSurfaceView view = mTextureView;
        if (box == null || view == null || mSubjectFocus.active()) return;
        box.post(() -> {
            if (generation != trackGeneration) return;
            float[] o = null;
            if (r != null) {
                int[] l = new int[2];
                view.getLocationInWindow(l);
                o = new float[]{r[0] + l[0], r[1] + l[1], r[2] + l[0], r[3] + l[1]};
            }
            box.update(r == null ? SubjectAutoFocus.TrackSnapshot.NONE : SubjectAutoFocus.TrackSnapshot.LOCKED, o);
        });
    }

    private boolean mAppearanceCopying;

    /** At most ~3 Hz: PixelCopy of the preview into a quarter-size bitmap, no extra camera stream. */
    private synchronized float[] sampleAppearance(float[] r) {
        final android.opengl.GLSurfaceView view = mTextureView;
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0
                || view.getHolder().getSurface() == null || !view.getHolder().getSurface().isValid()) return null;
        long now = android.os.SystemClock.elapsedRealtime();
        if (!mAppearanceCopying && now - mAppearanceAt > 330) {
            mAppearanceCopying = true;
            mAppearanceAt = now;
            final int w = Math.max(1, view.getWidth() / 4), h = Math.max(1, view.getHeight() / 4);
            final android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            final Handler copyHandler = mBackgroundHandler;
            if (copyHandler == null) {
                mAppearanceCopying = false;
                bmp.recycle();
                return null;
            }
            try {
                android.view.PixelCopy.request(view, bmp, result -> {
                    synchronized (CaptureController.this) {
                        mAppearanceCopying = false;
                        if (result == android.view.PixelCopy.SUCCESS) {
                            int[] px = new int[w * h];
                            bmp.getPixels(px, 0, w, 0, 0, w, h);
                            mAppearanceW = w; mAppearanceH = h; mAppearancePixels = px;
                        }
                    }
                    bmp.recycle();
                }, copyHandler);
            } catch (RuntimeException e) {
                mAppearanceCopying = false;
                bmp.recycle();
            }
        }
        if (mAppearancePixels == null) return null;
        float sx = (float) mAppearanceW / view.getWidth(), sy = (float) mAppearanceH / view.getHeight();
        return com.particlesdevs.photoncamera.control.AppearanceHistogram.compute(mAppearancePixels,
                mAppearanceW, mAppearanceH, new float[]{r[0] * sx, r[1] * sy, r[2] * sx, r[3] * sy});
    }
    private SubjectAutoFocus.Status mReportedSubjectStatus = SubjectAutoFocus.Status.OFF;
    private long mSubjectNoticeEpoch = -1;
    private static final java.util.Set<Integer> SUBJECT_ONCE_SHOWN = new java.util.HashSet<>();
    private boolean mSubjectEyeReported, mSubjectFaceReported;
    private CameraCaptureSession mSubjectSession;
    private CaptureRequest.Builder mSubjectSessionBuilder;
    private int mSubjectSessionToken = -1;
    private long mPreviewImageChangeGeneration;
    private int mPreviewImageChangeToken = -1;
    private int mPreviewImageChangeAfterToken = -1;
    private boolean mPreviewImageTimestampErrorReported;
    private boolean mPreviewImageHandoffDiagnosticReported;
    private Surface mIdlePhotoSurface, mIdleVideoSurface;
    private Size mIdlePhotoSize, mIdleVideoSize;
    private CameraCaptureSession mIdleDualSession;
    private int mIdleDualToken = -1, mIdleDualRejectedToken = -1;
    private boolean mBuildingIdleDual;
    private boolean mIdleDualHasResult;
    private boolean mIdleBaselineReady, mLiveModeCommitted;
    private long mIdleBaselineGeneration, mPreviewRequestSerial;
    private int mIdleBaselineTraceCount;
    private volatile Size mConfiguredRawSize;
    private long mLiveModeGeneration;
    private int mLiveTraceRecords, mLiveTraceSwitches, mLiveDrawSamples, mLiveResultSamples,
            mLivePendingDrawSamples, mLiveSessionAttempts, mLiveResizes, mLiveTeardowns;
    private int mLiveStartSessionAttempts, mLiveStartResizes;
    private int mLiveStartTeardowns;
    private boolean mLiveTimestampErrorReported;
    private long mLiveStartBlackDraws;
    private long mLiveBeginNs;
    private CameraDevice mLiveDevice;
    private CameraCaptureSession mLiveSession;
    private SurfaceTexture mLivePhotoConsumer, mLiveVideoConsumer;
    private int mLiveOuterWidth, mLiveOuterHeight;
    private final long[] mLiveTimestamps = new long[16], mLiveRevisions = new long[16];
    private final long[] mLiveResultTimes = new long[16];
    private final int[] mLiveSequences = new int[16];
    private int mLiveTimestampNext;
    private boolean mSubjectClosing;
    private final PreviewRequestProvenance mPreviewProvenance = new PreviewRequestProvenance();
    private long startupRun;
    private int startupOpenToken;
    private final CameraRequestTiming startupRequests = new CameraRequestTiming();
    private final ThreadLocal<InitialVideoRequestBatch> initialVideoRequestBatch = new ThreadLocal<>();

    private static final class InitialVideoRequestBatch {
        final int token;
        final CameraDevice device;
        final CameraCaptureSession session;
        final CaptureRequest.Builder builder;
        final Surface preview;
        final long targetRevision;
        CaptureRequest pending;
        boolean failed, ordinary;

        InitialVideoRequestBatch(int token, CameraDevice device, CameraCaptureSession session,
                                 CaptureRequest.Builder builder, Surface preview, long targetRevision) {
            this.token = token;
            this.device = device;
            this.session = session;
            this.builder = builder;
            this.preview = preview;
            this.targetRevision = targetRevision;
        }
    }

    private boolean initialVideoBatchOwnerCurrent(InitialVideoRequestBatch batch) {
        return isCameraResumed && !mSubjectClosing && batch.token == openToken.get()
                && batch.device == mCameraDevice && batch.session == mCaptureSession
                && batch.builder == mPreviewRequestBuilder && batch.session.getDevice() == batch.device
                && batch.preview == surface && batch.targetRevision == mPreviewProvenance.targetRevision()
                && isVideoMode() && !burst && !isProcessing && !mIsRecordingVideo
                && videoStartSlotAvailable() && !cycleStartScheduled
                && !mHighSpeedRecording && !DiagnosticWriteScope.readOnly()
                && (mLogQualification == null || !mLogQualification.ledger.active())
                && !mSubjectFocus.active() && (mTouchFocus == null || !mTouchFocus.isTouchFocus);
    }

    void dispatchCharacteristicsUpdated(CameraCharacteristics characteristics, int initialOpenToken) {
        if (!BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH) {
            cameraEventsListener.onCharacteristicsUpdated(characteristics);
            return;
        }
        InitialVideoRequestBatch previous = initialVideoRequestBatch.get();
        if (previous != null) {
            previous.ordinary = true;
            cameraEventsListener.onCharacteristicsUpdated(characteristics);
            return;
        }
        InitialVideoRequestBatch batch = null;
        synchronized (mVideoLock) {
            if (initialOpenToken >= 0 && mCameraDevice != null && mCaptureSession != null
                    && mPreviewRequestBuilder != null
                    && !(mCaptureSession instanceof CameraConstrainedHighSpeedCaptureSession)) {
                InitialVideoRequestBatch candidate = new InitialVideoRequestBatch(initialOpenToken,
                        mCameraDevice, mCaptureSession, mPreviewRequestBuilder, surface,
                        mPreviewProvenance.targetRevision());
                if (initialVideoBatchOwnerCurrent(candidate) && subjectTargetsQualified()) batch = candidate;
            }
        }
        if (batch == null) {
            cameraEventsListener.onCharacteristicsUpdated(characteristics);
            return;
        }
        initialVideoRequestBatch.set(batch);
        try {
            cameraEventsListener.onCharacteristicsUpdated(characteristics);
        } finally {
            initialVideoRequestBatch.remove();
        }
        synchronized (mVideoLock) {
            if (batch.failed) {
                Log.e(TAG, "Initial VIDEO preview update failed; partial repeating state not submitted");
            } else if (batch.pending != null) {
                if (initialVideoBatchOwnerCurrent(batch) && mPreviewInputRequest == batch.pending) {
                    // Build after all synchronous UI/model restoration, never replay a partial snapshot.
                    rebuildPreviewBuilder();
                } else {
                    Log.d(TAG, "Superseded or retired initial VIDEO preview update not submitted");
                }
            }
        }
    }

    private boolean deferInitialVideoRepeating(CaptureRequest request) {
        if (!BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH) return false;
        InitialVideoRequestBatch batch = initialVideoRequestBatch.get();
        if (batch == null || batch.ordinary) return false;
        synchronized (mVideoLock) {
            if (!initialVideoBatchOwnerCurrent(batch) || mPreviewInputRequest != request) return false;
            batch.pending = request;
            return true;
        }
    }

    private void failInitialVideoBatch() {
        if (!BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH) return;
        InitialVideoRequestBatch batch = initialVideoRequestBatch.get();
        if (batch != null) batch.failed = true;
    }

    private CameraRequestTiming.Scope startupRequestScope(int reason) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return CameraRequestTiming.Scope.NONE;
        CameraRequestTiming.Origin origin = startupRequests.origin();
        return startupRequests.scope(reason, origin == null ? startupRun : origin.run,
                origin == null ? startupOpenToken : origin.open);
    }

    public CameraRequestTiming.Scope traceStartupInitialManualUi() {
        CameraRequestTiming.Scope scope = startupRequestScope(CameraRequestTiming.INITIAL_MANUAL_UI);
        recordStartupRequest(CameraRequestTiming.MANUAL_BEGIN, null, null, -1);
        return scope;
    }

    public void traceStartupManualUiEnd() {
        recordStartupRequest(CameraRequestTiming.MANUAL_END, null, null, -1);
    }

    public CameraRequestTiming.Scope traceStartupManualReset() {
        CameraRequestTiming.Origin origin = startupRequests.origin();
        int reason = origin != null && origin.reason == CameraRequestTiming.INITIAL_MANUAL_UI
                ? CameraRequestTiming.INITIAL_MANUAL_UI : CameraRequestTiming.NON_INITIAL_MANUAL_RESET;
        CameraRequestTiming.Scope scope = startupRequestScope(reason);
        recordStartupRequest(CameraRequestTiming.MODEL_RESET, null, null, -1);
        return scope;
    }

    private void recordStartupRequest(int event, CaptureRequest request,
                                      CameraCaptureSession session, int sequence) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || mTextureView == null) return;
        synchronized (mVideoLock) {
            if (request == null) request = mPreviewInputRequest;
            if (session == null) session = mCaptureSession;
            CameraRequestTiming.Origin origin = startupRequests.origin();
            if (origin == null && event >= CameraRequestTiming.BUILT
                    && event != CameraRequestTiming.ONE_SHOT) {
                origin = startupRequests.originFor(request);
            }
            int gate = (isCameraResumed ? 1 : 0)
                    | (startupOpenToken == openToken.get() ? 2 : 0)
                    | (session != null && session == mCaptureSession ? 4 : 0)
                    | (request != null && request == mPreviewInputRequest ? 8 : 0)
                    | (session != null && mCameraDevice != null
                    && session.getDevice() == mCameraDevice ? 16 : 0);
            if (request != null && session != null && mCameraDevice != null
                    && subjectTargetsQualified()) gate |= 32;
            Integer latest = session == null ? null : mRepeatingSequenceIds.get(session);
            mTextureView.getStartupTiming().recordRequest(startupRun, event,
                    origin == null ? CameraRequestTiming.UNKNOWN : origin.reason,
                    origin == null ? 0 : origin.run, origin == null ? -1 : origin.open,
                    openToken.get(), startupRequests.revision(request),
                    startupRequests.revision(mPreviewInputRequest), sequence,
                    latest == null ? -1 : latest, gate, mState);
        }
    }

    private static final class Still3aContext {
        final CameraStartupTiming.Still3a values;
        final CameraCaptureSession originSession;
        final CaptureRequest originRequest;

        Still3aContext(CameraStartupTiming.Still3a values,
                       CameraCaptureSession originSession,
                       CaptureRequest originRequest) {
            this.values = values;
            this.originSession = originSession;
            this.originRequest = originRequest;
        }
    }

    private static final class Still3aSubmission {
        final Still3aContext context;
        final CameraCaptureSession session;
        final CaptureRequest request;
        int sequence = -1;
        boolean terminal;

        Still3aSubmission(Still3aContext context, CameraCaptureSession session,
                          CaptureRequest request) {
            this.context = context;
            this.session = session;
            this.request = request;
        }
    }

    @Nullable
    private Still3aContext still3aTrace(
            CameraCaptureSession session, CaptureRequest request,
            CaptureResult result, Integer afState, Integer aeState,
            boolean timedOut) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || mTextureView == null) return null;
        CameraStartupTiming timing = mTextureView.getStartupTiming();
        long run = timing == null ? 0 : timing.currentRun();
        if (run == 0) return null;
        int requestId = request == null ? 0 : System.identityHashCode(request);
        int callbackSequence = result.getSequenceId();
        long callbackFrame = result.getFrameNumber();
        int currentOpenToken = openToken.get();
        int callbackId = 0x31f2a109;
        callbackId = callbackId * 31 + currentOpenToken;
        callbackId = callbackId * 31 + callbackSequence;
        callbackId = callbackId * 31 + (int) callbackFrame;
        callbackId = callbackId * 31 + (int) (callbackFrame >>> 32);
        callbackId = (callbackId * 31 + requestId) & 0x7fffffff;
        int gate = (session != null && session == mCaptureSession ? 1 : 0)
                | (request != null && request == mPreviewInputRequest ? 2 : 0)
                | (mRawCaptureOwner != null ? 4 : 0)
                | (intervalShot != 0 ? 8 : 0);
        int revision = startupRequests.revision(request);
        if (revision > 0) gate |= 16;
        long waitMs = mCaptureTimer == 0
                ? -1 : Math.max(0, SystemClock.elapsedRealtime() - mCaptureTimer);
        boolean locked = afState != null
                && (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                || afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED);
        if (!locked || aeState == null
                || (timedOut && aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED))
            return null;
        CameraMode mode = PhotonCamera.getSettings().selectedMode;
        CameraStartupTiming.Still3a values = new CameraStartupTiming.Still3a(
                run, callbackId, callbackSequence, callbackFrame,
                afState == null ? -1 : afState, aeState == null ? -1 : aeState,
                waitMs, revision, requestId, gate, mState,
                mode == null ? -1 : mode.ordinal(), currentOpenToken);
        return new Still3aContext(values, session, request);
    }

    private boolean recordStill3a(String event,
                                  @Nullable Still3aContext trace,
                                  @Nullable CameraCaptureSession eventSession,
                                  @Nullable CaptureRequest eventRequest,
                                  int submittedSequence, int observedSequence,
                                  boolean originEvent) {
        if (trace == null || !BuildConfig.CAMERA_STARTUP_TIMING || mTextureView == null)
            return false;
        CameraStartupTiming timing = mTextureView.getStartupTiming();
        if (timing == null || timing.currentRun() != trace.values.run()
                || openToken.get() != trace.values.openToken()
                || trace.originSession != mCaptureSession
                || trace.originSession != eventSession
                || eventRequest == null
                || (originEvent && trace.originRequest != eventRequest))
            return false;
        return timing.recordStill3a(trace.values.run(), event, trace.values,
                submittedSequence, observedSequence,
                System.identityHashCode(eventSession),
                System.identityHashCode(eventRequest), mState);
    }

    private void markStartup(int phase) {
        if (BuildConfig.CAMERA_STARTUP_TIMING && mTextureView != null) {
            mTextureView.getStartupTiming().mark(startupRun, phase);
        }
    }

    private void replaceCaptureSession(@Nullable CameraCaptureSession session) {
        CameraCaptureSession previous = mCaptureSession;
        if (previous != null && previous != session) {
            pendingStill3aTrace = null;
            mRepeatingSequenceIds.remove(previous);
            previewFrameWatchdog.cancel();
            if (mTextureView != null) mTextureView.setFirstPreviewFrameListener(null);
        }
        mCaptureSession = session;
    }

    private int startupPrerequisiteMask() {
        return (mPreviewRequestBuilder != null ? 1 : 0)
                | (!isProcessing ? 2 : 0)
                | (!burst ? 4 : 0)
                | (mState == STATE_PREVIEW ? 8 : 0)
                | (mVideoAttempt == null ? 16 : 0)
                | (activeNightSaver == null || !activeNightSaver.hasPendingNightCapture() ? 32 : 0);
    }

    private boolean subjectTargetsQualified() {
        VideoAttempt attempt = mVideoAttempt;
        if (attempt != null && (attempt.recorderSurface == null
                || attempt.recorderSurface != mVideoRecorderSurface)) return false;
        if (attempt == null && mIsRecordingVideo) return false;
        if (attempt == null && mIdleDualSession == mCaptureSession && mIdleDualToken == openToken.get()) {
            return mPreviewProvenance.qualifiesIdlePair(mCaptureSession, mPreviewRequestBuilder,
                    mPreviewInputRequest, openToken.get(), mRepeatingSequenceIds.get(mCaptureSession),
                    surface, mIdlePhotoSurface, mIdleVideoSurface);
        }
        return mPreviewProvenance.qualifies(mCaptureSession, mPreviewRequestBuilder, mPreviewInputRequest,
                openToken.get(), mRepeatingSequenceIds.get(mCaptureSession), surface,
                attempt == null ? null : attempt.recorderSurface, isVideoMode());
    }

    private void addPreviewTarget(Surface target) {
        synchronized (mVideoLock) {
            mPreviewProvenance.beforeSubmission();
            boolean completed = false;
            try {
                mPreviewRequestBuilder.addTarget(target);
                mPreviewProvenance.added(mPreviewRequestBuilder, target);
                completed = true;
            } finally {
                if (!completed) mPreviewProvenance.invalidate();
            }
        }
    }

    private void removePreviewTarget(Surface target) {
        synchronized (mVideoLock) {
            mPreviewProvenance.beforeSubmission();
            boolean completed = false;
            try {
                VideoAttempt attempt = mVideoAttempt;
                if (attempt != null && !attempt.input.qualification && target == attempt.cadenceRecorderTarget
                        && mPreviewRequestBuilder == attempt.cadenceBuilder)
                    attempt.cadenceBuilder = null;
                mPreviewRequestBuilder.removeTarget(target);
                mPreviewProvenance.removed(mPreviewRequestBuilder, target);
                completed = true;
            } finally {
                if (!completed) mPreviewProvenance.invalidate();
            }
        }
    }

    private CaptureRequest buildPreviewRequest() {
        synchronized (mVideoLock) {
            if (mTextureView != null) {
                if (mLiveModeGeneration != 0 && !mLiveModeCommitted)
                    mTextureView.invalidateLivePreviewAdmission(mLiveModeGeneration);
                else if (mIdleBaselineGeneration != 0 && !mIdleBaselineReady)
                    mTextureView.invalidateLivePreviewAdmission(mIdleBaselineGeneration);
            }
            CaptureRequest request = buildVideoCadenceRequest(mPreviewRequestBuilder);
            mPreviewProvenance.built(mPreviewRequestBuilder, request);
            mPreviewRequestSerial++;
            startupRequests.register(request);
            recordStartupRequest(CameraRequestTiming.BUILT, request, null, -1);
            return request;
        }
    }

    private boolean subjectFocusAdmitted() {
        if (safePreviewWithoutRaw) return false;
        if (mTextureView != null && mTextureView.isLivePreviewChangePending()) return false;
        if (!isCameraResumed || mSubjectClosing || mCameraDevice == null || mCaptureSession == null
                || mCaptureSession != mSubjectSession || mPreviewRequestBuilder != mSubjectSessionBuilder
                || openToken.get() != mSubjectSessionToken
                || mCameraCharacteristics == null
                || mPreviewRequestBuilder == null || mCaptureSession.getDevice() != mCameraDevice
                || !mRepeatingSequenceIds.containsKey(mCaptureSession) || !subjectTargetsQualified()
                || mCameraOpening.get() || cycleStartScheduled || isProcessing
                || mHighSpeedRecording || mCaptureSession instanceof CameraConstrainedHighSpeedCaptureSession
                || PhotonCamera.getSettings() == null
                || (PhotonCamera.getSettings().selectedMode != CameraMode.PHOTO
                    && PhotonCamera.getSettings().selectedMode != CameraMode.PANORAMA
                    && PhotonCamera.getSettings().selectedMode != CameraMode.VIDEO)
                || (PhotonCamera.getSettings().selectedMode == CameraMode.PANORAMA
                    && panoramaCapture != null)) return false;
        VideoAttempt attempt = mVideoAttempt;
        return attempt == null || (ownsVideoLocked(attempt) && attempt.started && !attempt.closing
                && !attempt.input.qualification && !attempt.input.lab && attempt.session == mCaptureSession);
    }

    private void subjectWrite(String operation, Runnable work) {
        DiagnosticWriteScope.submit(Runnable::run, () -> {
            if (!DiagnosticWriteScope.allowStatusWrite(operation)) return;
            synchronized (mVideoLock) {
                if (!subjectFocusAdmitted()) {
                    if (mTextureView != null) mTextureView.setSubjectMappingEnabled(false);
                    if (PreferenceKeys.isTappedSubjectFocus()) {
                        mSubjectFocus.suspend(SubjectAutoFocus.Status.UNSUPPORTED);
                        reportSubjectStatus();
                    } else mSubjectFocus.suspend(SubjectAutoFocus.Status.OFF);
                    return;
                }
                work.run();
                reportSubjectStatus();
                publishTrackBox();
            }
        });
    }

    private com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView mTrackBox;
    private com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView mFaceBox;
    private boolean mFaceDetectByUs, mFaceAfActive;
    private long mFacePostedAt, mFaceSeenAt, mFaceAfAt;
    private int mFaceAfX = Integer.MIN_VALUE, mFaceAfY;
    private final float[] mFaceView = new float[com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView.MAX * 4];
    private final float[] mFaceTmp = new float[4], mFaceEye = new float[3], mFaceEyeBox = new float[3];
    private final int[] mFaceOrigin = new int[2];

    public void setTrackBox(com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView view) {
        mTrackBox = view;
    }

    public void setFaceBox(com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView view) {
        mFaceBox = view;
    }

    /** Person AF policy: draws Camera2 face-detect boxes (eye lock when landmarks exist) and aims AF at the primary face. */
    private void processFaceOverlay(TotalCaptureResult result) {
        final com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView fb = mFaceBox;
        final GLPreview view = mTextureView;
        if (fb == null || view == null) return;
        if (!PreferenceKeys.isPersonAf()) {
            if (mTracking != null && !mTrackedByService) mTracking.setAutoLock(false);
            if (mFaceShown) { mFaceShown = false; fb.post(() -> fb.update(0, null, null)); }
            if (mFaceAfActive) clearFaceAf();
            return;
        }
        SubjectTrackingService svc = tracking();
        if (svc.available()) {
            svc.setAutoLock(true);
            if (svc.hasSubject()) return;
        }
        long now = SystemClock.elapsedRealtime();
        android.hardware.camera2.params.Face[] faces = result.get(CaptureResult.STATISTICS_FACES);
        Rect crop = result.getRequest().get(CaptureRequest.SCALER_CROP_REGION);
        if (crop == null && mCameraCharacteristics != null)
            crop = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (crop != null && mBufferSize != null)
            crop = centeredPreviewCrop(crop, mBufferSize.getHeight(), mBufferSize.getWidth());
        int vw = view.getWidth(), vh = view.getHeight();
        int n = 0, best = -1, bestArea = 0;
        Integer facing = mCameraCharacteristics == null ? null : mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING);
        boolean mirrored = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
        int rot = 90;
        try {
            android.view.Display d = view.getDisplay();
            if (d != null) rot = com.particlesdevs.photoncamera.control.Gravity.rotationForDisplay(d.getRotation());
        } catch (RuntimeException ignored) { }
        if (faces != null && crop != null && vw > 0) {
            for (int i = 0; i < faces.length && n < com.particlesdevs.photoncamera.ui.camera.views.FaceBoxView.MAX; i++) {
                if (faces[i].getScore() < 30) continue;
                Rect fr = faces[i].getBounds();
                if (!com.particlesdevs.photoncamera.control.FaceMapping.sensorToView(fr.left, fr.top, fr.right,
                        fr.bottom, crop.left, crop.top, crop.width(), crop.height(), vw, vh, mSensorOrientation,
                        rot, mirrored, mFaceTmp)) continue;
                System.arraycopy(mFaceTmp, 0, mFaceView, n * 4, 4);
                int area = fr.width() * fr.height();
                if (area > bestArea) { bestArea = area; best = n; }
                n++;
            }
        }
        if (best > 0) { // primary face first
            float[] t = new float[4];
            System.arraycopy(mFaceView, 0, t, 0, 4);
            System.arraycopy(mFaceView, best * 4, mFaceView, 0, 4);
            System.arraycopy(t, 0, mFaceView, best * 4, 4);
        }
        boolean eyeLock = false;
        boolean fallbackFace = false;
        if (n == 0 && vw > 0) {
            float[] ff = mFrameFace;
            if (ff != null && now - mFrameFaceAt < 800) {
                System.arraycopy(ff, 0, mFaceView, 0, 4);
                mFaceEyeBox[0] = ff[4]; mFaceEyeBox[1] = ff[5]; mFaceEyeBox[2] = ff[6];
                n = 1; best = 0; fallbackFace = true;
            }
            scheduleFrameFace(view);
        }
        if (n > 0) {
            mFaceSeenAt = now;
            android.hardware.camera2.params.Face primary = null;
            int idx = 0;
            if (fallbackFace) eyeLock = true;
            for (int i = 0, k = 0; faces != null && i < faces.length && k < n; i++) {
                if (faces[i].getScore() < 30) continue;
                if (k == best) { primary = faces[i]; }
                k++;
            }
            float fw = mFaceView[2] - mFaceView[0];
            if (!fallbackFace) mFaceEyeBox[2] = Math.max(10f, fw * 0.11f);
            Point le = primary == null ? null : primary.getLeftEyePosition();
            Point re = primary == null ? null : primary.getRightEyePosition();
            float cxv = vw / 2f, bestDist = Float.MAX_VALUE;
            Point lockedEye = null;
            for (int e = 0; e < 2 && crop != null; e++) {
                Point pt = e == 0 ? le : re;
                if (pt == null || !com.particlesdevs.photoncamera.control.FaceMapping.sensorToView(pt.x, pt.y,
                        pt.x, pt.y, crop.left, crop.top, crop.width(), crop.height(), vw, vh,
                        mSensorOrientation, rot, mirrored, mFaceTmp)) continue;
                float dist = Math.abs(mFaceTmp[0] - cxv);
                if (dist < bestDist) { bestDist = dist; mFaceEyeBox[0] = mFaceTmp[0]; mFaceEyeBox[1] = mFaceTmp[1]; lockedEye = pt; }
            }
            eyeLock = fallbackFace || lockedEye != null;
            if (!eyeLock && primary != null && n > 0) {
                // SIMPLE detection reports no landmarks: estimate the eye inside the face box.
                float[] fr = new float[]{mFaceView[0], mFaceView[1], mFaceView[2], mFaceView[3]};
                com.particlesdevs.photoncamera.control.FaceMapping.estimateEye(fr, true, mFaceEye);
                mFaceEyeBox[0] = mFaceEye[0]; mFaceEyeBox[1] = mFaceEye[1];
            }
            if (primary != null) driveFaceAf(primary, lockedEye, crop, now);
        } else if (mFaceAfActive && now - mFaceSeenAt > 700) {
            clearFaceAf();
        }
        if (now - mFacePostedAt < 33 && n > 0) return;
        if (n == 0 && !mFaceShown) return;
        mFacePostedAt = now;
        mFaceShown = n > 0;
        final int count = n;
        final boolean lock = eyeLock;
        view.getLocationInWindow(mFaceOrigin);
        final float[] rects = new float[n * 4];
        for (int i = 0; i < n; i++) {
            rects[i * 4] = mFaceView[i * 4] + mFaceOrigin[0]; rects[i * 4 + 1] = mFaceView[i * 4 + 1] + mFaceOrigin[1];
            rects[i * 4 + 2] = mFaceView[i * 4 + 2] + mFaceOrigin[0]; rects[i * 4 + 3] = mFaceView[i * 4 + 3] + mFaceOrigin[1];
        }
        final float[] eyeBox = lock ? new float[]{mFaceEyeBox[0] + mFaceOrigin[0], mFaceEyeBox[1] + mFaceOrigin[1], mFaceEyeBox[2]} : null;
        fb.post(() -> fb.update(count, rects, eyeBox));
    }
    private boolean mFaceShown;

    // Framework FaceDetector on a downscaled preview frame; only runs for Person AF while Camera2 reports no face.
    private volatile float[] mFrameFace;
    private volatile long mFrameFaceAt;
    private boolean mFrameFaceBusy;
    private long mFrameFaceNextAt;
    private android.graphics.Bitmap mFrameFaceBmp, mFrameFace565;
    private android.media.FaceDetector mFrameDetector;
    private final android.media.FaceDetector.Face[] mFrameFaces = new android.media.FaceDetector.Face[1];
    private final float[] mFrameFaceFace = new float[4], mFrameFaceEye = new float[3];

    private void scheduleFrameFace(final GLPreview view) {
        long now = SystemClock.elapsedRealtime();
        final Handler handler = mBackgroundHandler;
        synchronized (this) {
            if (mFrameFaceBusy || now < mFrameFaceNextAt || handler == null || !view.getHolder().getSurface().isValid()) return;
            mFrameFaceBusy = true;
            mFrameFaceNextAt = now + 400;
        }
        final int w = Math.max(2, view.getWidth() / 8 & ~1), h = Math.max(2, view.getHeight() / 8 & ~1);
        if (mFrameFaceBmp == null || mFrameFaceBmp.getWidth() != w || mFrameFaceBmp.getHeight() != h) {
            mFrameFaceBmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            mFrameFace565 = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.RGB_565);
            mFrameDetector = new android.media.FaceDetector(w, h, 1);
        }
        final android.graphics.Bitmap bmp = mFrameFaceBmp, b565 = mFrameFace565;
        final android.media.FaceDetector det = mFrameDetector;
        try {
            android.view.PixelCopy.request(view, bmp, result -> {
                float[] out = null;
                try {
                    if (result == android.view.PixelCopy.SUCCESS && PreferenceKeys.isPersonAf()) {
                        new android.graphics.Canvas(b565).drawBitmap(bmp, 0, 0, null);
                        mFrameFaces[0] = null;
                        if (det.findFaces(b565, mFrameFaces) > 0 && mFrameFaces[0] != null) {
                            android.media.FaceDetector.Face f = mFrameFaces[0];
                            android.graphics.PointF mid = new android.graphics.PointF();
                            f.getMidPoint(mid);
                            if (f.confidence() > 0.4f && com.particlesdevs.photoncamera.control.EyeFaceBoxes.derive(
                                    mid.x, mid.y, f.eyesDistance(), w, h, mFrameFaceFace, mFrameFaceEye)) {
                                float sx = view.getWidth() / (float) w, sy = view.getHeight() / (float) h;
                                out = new float[]{mFrameFaceFace[0] * sx, mFrameFaceFace[1] * sy, mFrameFaceFace[2] * sx,
                                        mFrameFaceFace[3] * sy, mFrameFaceEye[0] * sx, mFrameFaceEye[1] * sy, mFrameFaceEye[2] * sx};
                            }
                        }
                    }
                } catch (RuntimeException e) {
                    Log.w(TAG, "frame face detect skipped", e);
                }
                mFrameFace = out;
                if (out != null) mFrameFaceAt = SystemClock.elapsedRealtime();
                synchronized (CaptureController.this) { mFrameFaceBusy = false; }
            }, handler);
        } catch (RuntimeException e) {
            synchronized (this) { mFrameFaceBusy = false; }
        }
    }

    private void driveFaceAf(android.hardware.camera2.params.Face face, Point eye, Rect crop, long now) {
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        TouchFocus tf = mTouchFocus;
        if (builder == null || crop == null || burst || (tf != null && tf.isTouchFocus) || isSubjectFocusActive()
                || mCameraCharacteristics == null) return;
        Integer maximum = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        if (maximum == null || maximum <= 0) return;
        Rect b = face.getBounds();
        int cx = eye != null ? eye.x : b.centerX(), cy = eye != null ? eye.y : b.centerY();
        int side = eye != null ? Math.max(8, b.width() / 4) : Math.max(8, Math.min(b.width(), b.height()));
        int moved = Math.max(Math.abs(cx - mFaceAfX), Math.abs(cy - mFaceAfY));
        if (mFaceAfActive && (moved < side / 3 || now - mFaceAfAt < 250)) return;
        Rect area = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (area == null) area = crop;
        int x = Math.max(area.left, Math.min(cx - side / 2, area.right - side));
        int y = Math.max(area.top, Math.min(cy - side / 2, area.bottom - side));
        MeteringRectangle[] region = {new MeteringRectangle(x, y, side, side, MeteringRectangle.METERING_WEIGHT_MAX)};
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, region);
        meterArea(builder, region);
        mPreviewMeteringAF = region;
        mFaceAfActive = true; mFaceAfX = cx; mFaceAfY = cy; mFaceAfAt = now;
        try { rebuildPreviewBuilder(); } catch (RuntimeException e) { Log.w(TAG, "face AF update skipped", e); }
    }

    private void clearFaceAf() {
        mFaceAfActive = false; mFaceAfX = Integer.MIN_VALUE; mPersonAfX = Float.NaN;
        if (mTouchFocus != null && mTouchFocus.isTouchFocus) return;
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        if (builder == null || mCameraCharacteristics == null) return;
        Integer maximum = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        if (maximum != null && maximum > 0) builder.set(CaptureRequest.CONTROL_AF_REGIONS, null);
        mPreviewMeteringAF = null;
        resetAreaMetering(builder);
        try { rebuildPreviewBuilder(); } catch (RuntimeException e) { Log.w(TAG, "face AF clear skipped", e); }
    }

    private void publishTrackBox() {
        final long generation = trackGeneration;
        com.particlesdevs.photoncamera.ui.camera.views.TrackBoxView box = mTrackBox;
        if (box == null || mTextureView == null || mObjectLoop || mTrackedByService) return;
        SubjectAutoFocus.TrackSnapshot s = mSubjectFocus.snapshot(
                mBufferSize == null ? 0 : mBufferSize.getHeight(), mBufferSize == null ? 0 : mBufferSize.getWidth());
        final String area = s.state == 0 && mPreviewMeteringAF != null && !PreferenceKeys.isPersonAf()
                && (mTouchFocus == null || !mTouchFocus.isTouchFocus)
                ? PreferenceKeys.getAfRegionPolicy() : null;
        final boolean drawArea = FocusSettings.divisor(area) > 0 && mPreviewMeteringAF != null
                && mPreviewMeteringAF.length == focusRegionCount(area);
        box.post(() -> {
            if (box != mTrackBox || mTextureView == null || generation != trackGeneration || isObjectTracking()) return;
            float[] r = s.rect;
            int state = s.state;
            if (r != null) {
                int[] o = new int[2];
                mTextureView.getLocationInWindow(o);
                r = new float[]{r[0] + o[0], r[1] + o[1], r[2] + o[0], r[3] + o[1]};
            } else if (drawArea) {
                boolean zone = "zone".equals(area);
                box.showArea(area, zone ? zoneX : .5f, zone ? zoneY : .5f);
                return;
            }
            box.update(state, r);
        });
    }

    /** Fraction of the preview covered by a fixed AF area; mirrors the regions written by applyAfRegionPolicy. 0 = none. */
    static float fixedAfAreaFraction(String policy) {
        int divisor = FocusSettings.divisor(policy);
        return divisor == 0 ? 0f : 1f / divisor;
    }

    public boolean isSubjectFocusActive() {
        synchronized (mVideoLock) { return mSubjectFocus.active(); }
    }

    public int getSubjectFocusUnavailableReason() {
        synchronized (mVideoLock) {
            if (!canEditCaptureConfiguration() || !subjectFocusAdmitted())
                return R.string.quick_busy;
            if (Build.VERSION.SDK_INT < 31 || mCameraCharacteristics == null
                    || !mCameraDevice.getId().equals(physicalID)
                    || !mCameraDevice.getId().equals(getSessionStreamPhysicalId())
                    || isVideoLogicalActive() || useMaximumResolutionKey)
                return R.string.subject_focus_unsupported;
            Float minimum = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            Integer regions = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
            int[] modes = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
            int continuous = isVideoMode() ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
            boolean supported = false;
            if (modes != null) for (int mode : modes) if (mode == continuous) supported = true;
            if (!supported || minimum == null || !Float.isFinite(minimum) || minimum <= 0
                    || regions == null || regions <= 0 || SubjectAutoFocus.detectionMode(
                    mCameraCharacteristics.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)) == 0)
                return R.string.subject_focus_unsupported;
            Integer af = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_MODE);
            if (af == null || af == CaptureRequest.CONTROL_AF_MODE_OFF || af == CaptureRequest.CONTROL_AF_MODE_EDOF
                    || (isVideoMode() && af != continuous))
                return R.string.subject_focus_controls_af_required;
            if (!Integer.valueOf(0).equals(mPreviewRequestBuilder.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE))
                    || !Integer.valueOf(0).equals(mPreviewRequestBuilder.get(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE)))
                return R.string.subject_focus_controls_geometry;
            Float zoom = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_ZOOM_RATIO);
            if (zoom != null && zoom != 1f) return R.string.subject_focus_controls_geometry;
            CaptureResult observation = mPreviewCaptureResult;
            if (observation == null || !isCurrentPreviewObservation(observation)
                    || !Integer.valueOf(0).equals(observation.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE))
                    || !Integer.valueOf(0).equals(observation.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE)))
                return R.string.subject_focus_controls_geometry;
            Float actualZoom = observation.get(CaptureResult.CONTROL_ZOOM_RATIO);
            if (actualZoom != null && actualZoom != 1f) return R.string.subject_focus_controls_geometry;
            return 0;
        }
    }

    public void applySubjectFocusConfiguration() {
        synchronized (mVideoLock) {
            if (!canEditCaptureConfiguration())
                throw new IllegalStateException("Subject controls have no current idle owner");
            // Fail open: routes without HAL subject tracking keep app-side tracking and ordinary focus.
            if (PreferenceKeys.isTappedSubjectFocus() && getSubjectFocusUnavailableReason() != 0) return;
            boolean[] applied = {false};
            subjectWrite("subjectFocus.policy", () -> {
                boolean changed = mSubjectFocus.setPolicy(PreferenceKeys.getSubjectFocusTarget(),
                        PreferenceKeys.getSubjectFocusResponse());
                changed |= mSubjectFocus.configure(mCaptureSession, mPreviewRequestBuilder,
                        mCameraCharacteristics, PreferenceKeys.isTappedSubjectFocus(), isVideoMode());
                if (changed) rebuildPreviewBuilder();
                applied[0] = true;
            });
            if (!applied[0] && PreferenceKeys.isTappedSubjectFocus())
                throw new IllegalStateException("Subject policy admission changed");
        }
    }

    /** Called before another focus/zoom owner writes; never restores over an external AF write. */
    public void clearSubjectFocusOwnership() {
        synchronized (mVideoLock) {
            if (!mSubjectFocus.active()) { mSubjectFocus.forgetPerson(); return; }
        }
        subjectWrite("subjectFocus.clear", () -> {
            if (burst || mState != STATE_PREVIEW) {
                mSubjectFocus.cancel(SubjectAutoFocus.Status.OWNER_CHANGED, false);
                mSubjectFocus.clearHistory();
                return;
            }
            boolean changed = mSubjectFocus.cancel(SubjectAutoFocus.Status.OFF, true);
            mSubjectFocus.clearHistory();
            if (changed) rebuildPreviewBuilder();
        });
    }

    public boolean trySelectSubjectFocus(float x, float y, View frame, boolean ordinaryTapOwned) {
        boolean[] selected = {false};
        subjectWrite("subjectFocus.tap", () -> {
            if (!PreferenceKeys.isTappedSubjectFocus()) return;
            if (burst || mState != STATE_PREVIEW) return;
            com.particlesdevs.photoncamera.control.SubjectFrameMapping mapping =
                    mTextureView == null ? null : mTextureView.getSubjectFrameMapping();
            if (mapping == null || !subjectViewMappingQualified(frame) || !subjectViewMappingQualified(mTextureView)
                    || frame.getWindowToken() != mTextureView.getWindowToken()
                    || mapping.surfaceWidth != mTextureView.getWidth()
                    || mapping.surfaceHeight != mTextureView.getHeight()) {
                if (mSubjectFocus.status() != SubjectAutoFocus.Status.UNSUPPORTED
                        && mSubjectFocus.cancel(SubjectAutoFocus.Status.MAPPING_UNKNOWN, true)) rebuildPreviewBuilder();
                return;
            }
            int[] frameLocation = new int[2], surfaceLocation = new int[2];
            frame.getLocationInWindow(frameLocation);
            mTextureView.getLocationInWindow(surfaceLocation);
            selected[0] = mSubjectFocus.select(mapping, x + frameLocation[0] - surfaceLocation[0],
                    y + frameLocation[1] - surfaceLocation[1], SystemClock.elapsedRealtimeNanos(),
                    mBufferSize == null ? 0 : mBufferSize.getHeight(),
                    mBufferSize == null ? 0 : mBufferSize.getWidth(), ordinaryTapOwned);
            if (selected[0]) {
                rebuildPreviewBuilder();
                scheduleSubjectExpiry(mSubjectFocus.epoch(), mCaptureSession, mPreviewRequestBuilder);
            } else if (mSubjectFocus.active()) {
                if (mSubjectFocus.cancel(SubjectAutoFocus.Status.MAPPING_UNKNOWN, true)) rebuildPreviewBuilder();
            }
        });
        return selected[0];
    }

    private static boolean subjectViewMappingQualified(View view) {
        if (view == null || !view.isAttachedToWindow()) return false;
        for (View current = view; current != null;) {
            if (current.getRotation() != 0 || current.getRotationX() != 0 || current.getRotationY() != 0
                    || current.getScaleX() != 1 || current.getScaleY() != 1) return false;
            android.view.ViewParent parent = current.getParent();
            current = parent instanceof View ? (View) parent : null;
        }
        return true;
    }

    private void processSubjectResult(CameraCaptureSession session, CaptureRequest request,
                                      TotalCaptureResult result) {
        subjectWrite("subjectFocus.result", () -> {
            if (burst || mState != STATE_PREVIEW) return;
            if (session != mCaptureSession || request != mPreviewInputRequest || result.getRequest() != request)
                return;
            boolean enabled = PreferenceKeys.isTappedSubjectFocus();
            boolean routeQualified = mCameraDevice.getId().equals(physicalID)
                    && mCameraDevice.getId().equals(getSessionStreamPhysicalId())
                    && !isVideoLogicalActive() && !useMaximumResolutionKey;
            if (mTextureView != null) mTextureView.setSubjectMappingEnabled(enabled && routeQualified);
            if (enabled && !routeQualified) {
                boolean changed = mSubjectFocus.cancel(SubjectAutoFocus.Status.UNSUPPORTED, true);
                mSubjectFocus.suspend(SubjectAutoFocus.Status.UNSUPPORTED);
                if (changed) rebuildPreviewBuilder();
                return;
            }
            boolean policyChanged = enabled && mSubjectFocus.setPolicy(
                    PreferenceKeys.getSubjectFocusTarget(), PreferenceKeys.getSubjectFocusResponse());
            if (mSubjectFocus.configure(session, mPreviewRequestBuilder, mCameraCharacteristics,
                    enabled, isVideoMode()) | policyChanged) {
                rebuildPreviewBuilder();
                return;
            }
            boolean wasActive = mSubjectFocus.active();
            boolean changed = mSubjectFocus.observe(
                    request, result, SystemClock.elapsedRealtimeNanos(), routeQualified,
                    mBufferSize == null ? 0 : mBufferSize.getHeight(),
                    mBufferSize == null ? 0 : mBufferSize.getWidth(),
                    mTextureView == null ? null : mTextureView.getSubjectFrameMapping());
            if (changed) {
                if (!wasActive && mSubjectFocus.active())
                    scheduleSubjectExpiry(mSubjectFocus.epoch(), mCaptureSession,
                            mPreviewRequestBuilder);
                rebuildPreviewBuilder();
            }
        });
    }

    private void scheduleSubjectExpiry(long epoch, CameraCaptureSession session, CaptureRequest.Builder builder) {
        long remaining = com.particlesdevs.photoncamera.control.TappedSubjectTracker.MAX_GAP_NS
                - (SystemClock.elapsedRealtimeNanos() - mSubjectFocus.lastReceived());
        long delayMs = Math.max(1L, (remaining + 999_999L) / 1_000_000L);
        DiagnosticWriteScope.submit(task -> {
            if (!mMainHandler.postDelayed(task, delayMs))
                throw new IllegalStateException("UNKNOWN: subject expiry continuation not admitted");
        }, () ->
                subjectWrite("subjectFocus.expiry", () -> {
                    if (session != mCaptureSession || builder != mPreviewRequestBuilder
                            || epoch != mSubjectFocus.epoch() || !mSubjectFocus.active()) return;
                    if (burst || mState != STATE_PREVIEW) {
                        mSubjectFocus.suspend(SubjectAutoFocus.Status.LOST);
                        return;
                    }
                    if (mSubjectFocus.expire(epoch, SystemClock.elapsedRealtimeNanos())) rebuildPreviewBuilder();
                    else scheduleSubjectExpiry(epoch, session, builder);
                }));
    }

    /** Capability warnings describe the route, not a state change: show each once per process. */
    static boolean firstSubjectNotice(int message) {
        synchronized (SUBJECT_ONCE_SHOWN) { return SUBJECT_ONCE_SHOWN.add(message); }
    }

    private void reportSubjectStatus() {
        SubjectAutoFocus.Status status = mSubjectFocus.status();
        if (mSubjectNoticeEpoch != mSubjectFocus.epoch()) {
            mSubjectNoticeEpoch = mSubjectFocus.epoch();
            mSubjectEyeReported = mSubjectFaceReported = false;
            mReportedSubjectStatus = SubjectAutoFocus.Status.OFF;
        }
        if (status == mReportedSubjectStatus) return;
        mReportedSubjectStatus = status;
        if (status == SubjectAutoFocus.Status.EYE) {
            if (mSubjectEyeReported) return;
            mSubjectEyeReported = true;
        }
        if (status == SubjectAutoFocus.Status.FACE || status == SubjectAutoFocus.Status.FACE_SELECTED) {
            if (mSubjectFaceReported) return;
            mSubjectFaceReported = true;
        }
        int message = 0;
        switch (status) {
            case EYE: message = R.string.subject_focus_eye; break;
            case FACE: message = R.string.subject_focus_face; break;
            case FACE_SELECTED: message = R.string.subject_focus_face_selected; break;
            case LOST: message = R.string.subject_focus_lost; break;
            case AMBIGUOUS: message = R.string.subject_focus_ambiguous; break;
            case UNSUPPORTED: message = R.string.subject_focus_unsupported; break;
            case MAPPING_UNKNOWN: message = R.string.subject_focus_mapping_unknown; break;
            case OWNER_CHANGED: message = R.string.subject_focus_owner_changed; break;
            case CONTINUOUS_REQUIRED: message = R.string.subject_focus_continuous_required; break;
            default: break;
        }
        if ((message == R.string.subject_focus_unsupported || message == R.string.subject_focus_mapping_unknown)
                && !firstSubjectNotice(message)) message = 0;
        if (message != 0 && activity != null) {
            final int resource = message;
            final long epoch = mSubjectFocus.epoch();
            final CameraCaptureSession session = mCaptureSession;
            DiagnosticWriteScope.submit(activity::runOnUiThread, () -> {
                if (!DiagnosticWriteScope.allowStatusWrite("subjectFocus.notice")) return;
                synchronized (mVideoLock) {
                    if (session != mCaptureSession || epoch != mSubjectFocus.epoch()
                            || status != mSubjectFocus.status() || !isCameraResumed) return;
                    if (resource == R.string.subject_focus_unsupported
                            || resource == R.string.subject_focus_mapping_unknown)
                        UserMessages.info(activity.getString(resource));
                    else UserMessages.show(activity, resource, Toast.LENGTH_SHORT);
                }
            });
        }
    }

    public final boolean mFlashEnabled = false;
    private CameraEventsListener cameraEventsListener;
    /**
     * A {@link Semaphore} to prevent the app from exiting before closing the camera.
     */
    private final Semaphore mCameraOpenCloseLock = new Semaphore(1);
    /**
     * Guards {@link #openCamera(int, int)} against duplicate concurrent opens.
     * Held from the moment an open is requested until the device is closed
     * again (see {@link #closeCamera()} and the {@link CameraDevice} callbacks).
     */
    private final AtomicBoolean mCameraOpening = new AtomicBoolean(false);
    /**
     * Serializes lens-switch close/open cycles and coalesces the bursts of
     * requests produced by a fast pinch sweeping across lens thresholds. Only
     * one cycle may be in flight; requests made meanwhile update a pending
     * target consumed when the cycle settles.
     */
    private final LensSwitchScheduler lensSwitchScheduler = new LensSwitchScheduler();
    /** Main-thread handler for deferred opens, settle delays and retries. */
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    /**
     * Minimum time between closing a camera device and opening the next one.
     * Some vendor HALs crash the camera service when a device is reopened
     * immediately after close, which is exactly what a fast pinch produces.
     * Only back-to-back switches pay this delay; an isolated switch after idle
     * opens immediately.
     */
    private static final long LENS_SWITCH_SETTLE_MS = 250L;
    /** Poll interval while waiting for an in-flight cold open before switching. */
    private static final long CYCLE_WAIT_MS = 50L;
    /** Give up on starting a switch if the camera stays busy this long. */
    private static final long CYCLE_WAIT_TIMEOUT_MS = 2000L;
    /** Base backoff for retrying a failed open (300/600/1200 ms). */
    private static final long OPEN_RETRY_BASE_MS = 300L;
    /** Base backoff for reopening after an unexpected device disconnect. */
    private static final long DISCONNECT_RETRY_BASE_MS = 500L;
    /** Automatic recoveries after unexpected disconnects before giving up. */
    private static final int MAX_DISCONNECT_RECOVERIES = 2;
    /**
     * Base backoff for reopening after the camera device/service died. The
     * HAL usually needs seconds to come back (the camera id disappears from
     * the manager meanwhile), so this budget is longer than a disconnect's.
     */
    private static final long DEVICE_RECOVERY_BASE_MS = 1000L;
    /** One retry for a fatal device/service crash; persistent failures must not crash-loop the HAL. */
    private static final int MAX_DEVICE_RECOVERIES = 1;
    /** Timestamp ({@link SystemClock#elapsedRealtime()}) of the last device close. */
    private volatile long lastCameraCloseMs = 0L;
    /** Invalidation token for in-flight {@link CameraDevice.StateCallback}s. */
    private final AtomicInteger openToken = new AtomicInteger(0);
    private boolean cycleStartScheduled = false;
    private long cycleStartRequestedMs = 0L;
    private final AtomicInteger disconnectRecoveries = new AtomicInteger(0);
    /**
     * True only while the camera fragment is foregrounded (between
     * {@link #resumeCamera()} and the next {@link #closeCamera()}). Open
     * requests and onOpened() deliveries that arrive after backgrounding are
     * dropped so a hidden app never grabs or holds the camera device.
     */
    private volatile boolean isCameraResumed = false;
    private CameraManager mCameraManager;
    private CameraManager2 mCameraManager2;
    private Activity activity;
    /** Latest auto-exposure/AWB readout shown by the pro controls; updated at most 5 Hz. */
    public static volatile int liveIso;
    public static volatile long liveExposureNs;
    public static volatile int liveCct;
    public static volatile float liveFocusDiopter = -1f;
    public static volatile Runnable liveValuesListener;
    private static long liveValuesMs;

    /** Rough CCT from the AWB gains: warm light needs a high blue/red gain ratio. */
    public static int estimateCct(float red, float blue) {
        if (red <= 0f || blue <= 0f) return 0;
        double cct = 6500.0 * Math.pow(0.8 / (blue / red), 0.75);
        return (int) Math.round(Math.max(2000.0, Math.min(10000.0, cct)) / 100.0) * 100;
    }

    private void publishLiveAutoValues(TotalCaptureResult result) {
        long now = SystemClock.elapsedRealtime();
        if (now - liveValuesMs < 200L) return;
        liveValuesMs = now;
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        android.hardware.camera2.params.RggbChannelVector gains =
                result.get(CaptureResult.COLOR_CORRECTION_GAINS);
        int cct = gains == null ? 0 : estimateCct(gains.getRed(), gains.getBlue());
        boolean changed = (iso != null && iso != liveIso)
                || (exposure != null && exposure != liveExposureNs) || cct != liveCct;
        if (iso != null) liveIso = iso;
        if (exposure != null) liveExposureNs = exposure;
        liveCct = cct;
        Float focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
        float fd = focus == null ? -1f : focus;
        changed |= Math.abs(fd - liveFocusDiopter) > 0.05f;
        liveFocusDiopter = fd;
        Runnable listener = liveValuesListener;
        if (changed && listener != null) listener.run();
    }

    public long mPreviewExposureTime;
    /**
     * ID of the current {@link CameraDevice}.
     */
    public int mPreviewIso;
    public Rational[] mPreviewTemp = {
            new Rational(101, 100), new Rational(101, 100), new Rational(101, 100)};
    public ColorSpaceTransform mColorSpaceTransform;
    /**
     * A reference to the opened {@link CameraDevice}.
     */
    public CameraDevice mCameraDevice;
    /*A {@link Handler} for running tasks in the background.*/
    public Handler mBackgroundHandler;
    /*An {@link ImageReader} that handles still image capture.*/
    public ImageReader mImageReaderPreview;
    /** Maximum-resolution JPEG reader, present only while a "max:" photo resolution is active. */
    private ImageReader mImageReaderHiRes;
    private String mHiResFailedFor;
    public volatile ImageReader mImageReaderRaw;

    /**
     * Capacity (maxImages) of the raw ImageReader. Raw video recording uses
     * this to bound the number of Images it may hold open simultaneously.
     */
    public int getRawImageReaderMaxImages() {
        return mImageReaderRaw != null ? mImageReaderRaw.getMaxImages() : 3;
    }

    static int rawVideoReaderCapacity(String container) {
        // Keep one acquisition slot available while the APV writer owns its two images.
        return PreferenceKeys.CONTAINER_APV.equals(container)
                ? RawVideoProcessor.APV_MAX_PENDING_IMAGES + 1 : RAW_VIDEO_MAX_IMAGES;
    }

    /*{@link CaptureRequest.Builder} for the camera preview*/
    public CaptureRequest.Builder mPreviewRequestBuilder;
    public CaptureRequest mPreviewInputRequest;
    /** Digital zoom source of truth; drives both the preview and the captured crop. */
    public final ZoomController zoomController = new ZoomController();
    /** True when the camera is (re)opening because of a zoom-driven lens switch. */
    private boolean zoomDrivenLensSwitch = false;
    /**
     * The current state of camera state for taking pictures.
     */
    public int mState = STATE_PREVIEW;
    /**
     * Orientation of the camera sensor
     */
    public int mSensorOrientation;
    public int cameraRotation;
    public volatile boolean onUnlimited = false;
    public volatile boolean unlimitedStarted = false;
    private volatile RawCaptureOwner mRawCaptureOwner;
    private volatile RawStartOwnership mRawStartOwnership;
    private volatile RawCaptureOwner mRawStoppingOwner;
    private int mRawCaptureSequenceId = -1;
    private Runnable mRawStopDeadline;

    private static final class RawStartOwnership {
        final RawCaptureOwner owner;
        final CameraDevice device;
        final CameraCaptureSession session;
        final CaptureRequest.Builder builder;
        final int token;
        volatile CaptureRequest repeating, af, ae;

        RawStartOwnership(RawCaptureOwner owner, CameraDevice device, CameraCaptureSession session,
                          CaptureRequest.Builder builder, int token) {
            this.owner = owner;
            this.device = device;
            this.session = session;
            this.builder = builder;
            this.token = token;
        }

        boolean accepts(CaptureRequest request) {
            return request != null && (request == repeating || request == af || request == ae);
        }
    }
    public boolean mFlashed = false;
    public ArrayList<GyroBurst> BurstShakiness;
    /**
     * This a callback object for the {@link ImageReader}. "onImageAvailable" will be called when a
     * still image is ready to be saved.
     */
    public ImageSaver mImageSaver;
    private volatile ImageSaver activeNightSaver;
    private final IntervalCaptureSequence intervalCapture = new IntervalCaptureSequence();
    private final Runnable intervalNext = this::advanceIntervalCapture;
    private volatile long intervalShot;
    private ImageSaver intervalSaver;
    private StillCaptureCompletion intervalCompletionObserver;
    private ImageReader intervalReader, retiringIntervalReader;
    private volatile ImageReader.OnImageAvailableListener intervalRawListener;
    private boolean intervalRetiring;
    /** The preview stream is stopped between long-interval shots to save power. */
    private boolean intervalStreamIdle;
    /** The camera device is closed between long-interval shots; the sequence itself stays alive. */
    private boolean intervalDeviceClosed;
    private boolean intervalKeepAcrossClose;
    private static final long INTERVAL_IDLE_MIN_DELAY_MS = 10_000L;
    private IntervalManualRecovery intervalManualRecovery;
    private boolean applyingSessionControls;
    private int intervalOpenToken;
    private CameraMode intervalMode;
    private long intervalReadyDeadline;
    private TimelapseCaptureSession timelapseCapture;
    private HyperlapseRenderJob hyperlapseRender;
    private SuperSteadyRenderJob superSteadyRender;
    private PanoramaCaptureSession panoramaCapture;
    private PanoramaCaptureSession panoramaRetiring;
    private PanoramaCaptureSession panoramaRendering;
    private int panoramaCaptureOpenToken = -1;
    private PanoramaMotion pendingPanoramaMotion;
    private boolean panoramaFinishRequested;
    private final Map<PanoramaCaptureSession, Path> panoramaWorkspaces = new IdentityHashMap<>();
    private int panoramaFrameSequence;
    private boolean panoramaLensSwitchWasLocked;
    private Boolean panoramaPreviousAeLock;
    private Boolean panoramaPreviousAwbLock;
    private Integer panoramaPreviousAfMode;
    private Float panoramaPreviousFocusDistance;
    private Float panoramaLockedFocusDistance;
    private Long panoramaLockedExposureNs;
    private Integer panoramaLockedIso;
    private final Runnable panoramaAdvance = this::advancePanoramaCapture;
    private boolean panoramaAdvanceScheduled;
    private int panoramaFrameFailures;
    private PanoramaFrameQuality panoramaQuality = new PanoramaFrameQuality();
    private PanoramaDiagnostics panoramaDiagnostics;
    private PanoramaFrameStream panoramaStream;
    private final PanoramaOrientation panoramaOrientation = new PanoramaOrientation();
    private boolean panoramaStreamTarget;
    private int panoramaStreamRotation;
    private int panoramaRetakes;
    private final PanoramaStreamWatchdog panoramaWatchdog = new PanoramaStreamWatchdog();
    private final SweepTracker panoramaTracker = new SweepTracker();
    private record SweepCandidate(android.media.Image image, PanoramaMotion pose, double travel,
                                  double detail) {}
    private SweepCandidate sweepCandidate;
    private long sweepDeadlineNs;
    private int sweepSamples;

    private void discardSweepCandidate() {
        if (sweepCandidate != null) sweepCandidate.image().close();
        sweepCandidate = null;
        sweepSamples = 0;
    }

    /**
     * True when this session is panorama's: preview plus the YUV frame stream. The stream is
     * (re)created here so its size follows the camera; a failure leaves the old preview path.
     */
    private boolean panoramaStreamSession(boolean isBurstSession) {
        if (isBurstSession || mIsRecordingVideo || mBuildingIdleDual
                || PhotonCamera.getSettings().selectedMode != CameraMode.PANORAMA) return false;
        try {
            CameraCharacteristics characteristics = mCameraCharacteristics;
            android.util.Size size = characteristics == null ? null : PanoramaFrameStream.choose(
                    characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP));
            if (size == null) return false;
            if (panoramaStream == null || !panoramaStream.size().equals(size)) {
                if (panoramaStream != null) panoramaStream.close();
                panoramaStream = new PanoramaFrameStream(size);
            }
            return true;
        } catch (RuntimeException error) {
            Log.w(TAG, "Panorama frame stream unavailable", error);
            return false;
        }
    }

    /** Clockwise degrees that turn a sensor-oriented YUV frame upright for how the phone is held. */
    private int panoramaStreamUprightRotation() {
        int display = 0;
        try {
            android.view.Display d = mTextureView == null ? null : mTextureView.getDisplay();
            if (d != null) display = d.getRotation();
        } catch (RuntimeException ignored) {
        }
        var gravity = PhotonCamera.getGravity();
        float[] g = gravity == null ? null : gravity.mGravity;
        int held = g == null || g.length < 2 ? -1 : PanoramaFrameGeometry.heldRotation(g[0], g[1]);
        if (held < 0) held = display;  // lying flat: assume the hold matches the UI
        Integer facing = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING);
        return PanoramaFrameGeometry.streamRotation(mSensorOrientation, held,
                facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT);
    }
    private final CameraProviderProbe providerProbe;
    private final PreviewFrameWatchdog previewFrameWatchdog =
            new PreviewFrameWatchdog();
    private static final long PREVIEW_FIRST_FRAME_TIMEOUT_MS = 4_000L;
    private static final long RECONFIGURE_TIMEOUT_MS = 5_000L;
    private final PreviewFrameWatchdog reconfigureWatchdog = new PreviewFrameWatchdog();
    private final PreviewFallbackLatch previewFallbackLatch =
            new PreviewFallbackLatch();
    private boolean simulatedBlackPreviewPending;
    private long savedModeRecallSerial;
    private SavedModeRecall savedModeRecall;
    private long savedModeRecallApplyTicket;

    private static final class SavedModeRecall {
        final long ticket;
        final String cameraId;
        final CameraMode mode;

        SavedModeRecall(long ticket, String cameraId, CameraMode mode) {
            this.ticket = ticket;
            this.cameraId = cameraId;
            this.mode = mode;
        }
    }
    public HashMap<Long, Double> mExposures = new HashMap<>();

    private final ArrayDeque<Image> mZslRingBuffer = new ArrayDeque<>();
    private final Object mZslBufferLock = new Object();
    private volatile boolean mZslCapturing = false;

    public interface RawFrameCallback {
        void onRawFrameAvailable(@NonNull Image image, CaptureResult result);
    }
    private volatile RawFrameCallback mPendingRawMeteringCallback = null;

    private final ImageReader.OnImageAvailableListener mOnYuvImageAvailableListener
            = new ImageReader.OnImageAvailableListener() {
        @Override
        public void onImageAvailable(ImageReader reader) {
            SafePreviewCapture safeCapture = safePreviewCapture;
            if (safeCapture != null && reader == mImageReaderPreview) {
                synchronized (mVideoLock) {
                    if (safePreviewCapture != safeCapture) return;
                    safePreviewCapture = null;
                }
                if (safeCapture.token != openToken.get() || safeCapture.device != mCameraDevice) {
                    Image stale = reader.acquireNextImage();
                    if (stale != null) stale.close();
                    safeCapture.saver.abortPendingStillCapture();
                    return;
                }
                try {
                    safeCapture.saver.initProcess(reader);
                } catch (RuntimeException error) {
                    Log.e(TAG, "RAW-less recovery capture could not consume "
                            + safeCapture.format, error);
                    safeCapture.saver.abortPendingStillCapture();
                }
                return;
            }
            if (hasIntervalCapture()) {
                Image image = reader.acquireNextImage();
                if (image != null) image.close();
                return;
            }
            //mImageSaver.mImage = reader.acquireNextImage();
            //mImageSaver.initProcess(reader);
//            Message msg = new Message();
//            msg.obj = reader;
//            mImageSaver.processingHandler.sendMessage(msg);
            //processExecutor.execute(() -> mImageSaver.initProcess(reader));
            mImageSaver.initProcess(reader);
        }
    };
    private final ImageReader.OnImageAvailableListener mOnRawImageAvailableListener
            = new ImageReader.OnImageAvailableListener() {

        @Override
        public void onImageAvailable(ImageReader reader) {
            if (reader != mImageReaderRaw) return;
            if (intervalRawListener != null || intervalCapture.anotherProcessOwner()) return;
            if (intervalCapture.busy()) {
                synchronized (mVideoLock) {
                    if (intervalRawListener == null && reader == mImageReaderRaw) {
                        Image image = reader.acquireNextImage();
                        if (image != null) image.close();
                    }
                }
                return;
            }
            RawCaptureOwner rawOwner = mRawCaptureOwner;
            if (rawOwner != null && rawOwner.ownsReader(reader)
                    && (rawOwner.state() != RawCaptureOwner.State.RECORDING || !onUnlimited
                    || mRawStoppingOwner == rawOwner)) {
                Image image = reader.acquireNextImage();
                if (image != null) image.close();
                return;
            }
            RawFrameCallback cb = mPendingRawMeteringCallback;
            if (cb != null) {
                mPendingRawMeteringCallback = null;
                Image img = reader.acquireNextImage();
                if (img != null) {
                    cb.onRawFrameAvailable(img, mPreviewCaptureResult);
                }
                return;
            }
            //dequeueAndSaveImage(mRawResultQueue, mRawImageReader);
            //mImageSaver.mImage = reader.acquireNextImage();
//            Message msg = new Message();
//            msg.obj = reader;
//            mImageSaver.processingHandler.sendMessage(msg);
            if (isZslMode()) {
                Image img = reader.acquireNextImage();
                if (img == null) return;
                if (mZslCapturing) {
                    img.close();
                    return;
                }
                synchronized (mZslBufferLock) {
                    mZslRingBuffer.addLast(img);
                    int maxFrames = Math.min(burstCapacity(), 37);
                    while (mZslRingBuffer.size() > maxFrames) {
                        Image old = mZslRingBuffer.pollFirst();
                        if (old != null) old.close();
                    }
                }
                return;
            }
            if (onUnlimited && !unlimitedStarted) {
                return;
            }

            //This code creates single frame bugs
            //taskResults.removeIf(Future::isDone); //remove already completed results
            //Future<?> result = processExecutor.submit(() -> mImageSaver.initProcess(reader));
            //taskResults.add(result);
            if(PhotonCamera.getSettings().frameCount != 1) {
                //taskResults.removeIf(Future::isDone); //remove already completed results
                //Future<?> result = processExecutor.submit(() -> mImageSaver.initProcess(reader));
                //taskResults.add(result);
                //processExecutor.execute(() -> mImageSaver.initProcess(reader));
                mImageSaver.initProcess(reader);
                //mBackgroundHandler.post(() -> mImageSaver.initProcess(reader));
                //AsyncTask.execute(() -> mImageSaver.initProcess(reader));
            }
            else {
                final ImageSaver saver = mImageSaver;
                Handler bgH = mBackgroundHandler;
                if (bgH == null) return;
                bgH.post(() -> {
                    synchronized (mVideoLock) {
                        // A later shot may own mImageSaver by now; the saver routes by timestamp.
                        if (!hasIntervalCapture() && reader == mImageReaderRaw)
                            saver.initProcess(reader);
                    }
                });
                //mImageSaver.initProcess(reader);
                //processExecutor.execute(() -> mImageSaver.initProcess(reader));
            }
        }

    };
    private Range<Integer> FpsRangeAuto;
    private int[] mCameraAfModes;
    private int mPreviewWidth;
    private int mPreviewHeight;
    private ArrayList<CaptureRequest> captures;
    private CameraCaptureSession.CaptureCallback CaptureCallback;

    private abstract static class StillCaptureCallback extends CameraCaptureSession.CaptureCallback {
        abstract void submissionFailed(Exception failure, boolean configuration);
    }
    private final Object mVideoLock = new Object();
    private volatile VideoAttempt mVideoAttempt;
    private final AtomicInteger mVideoGeneration = new AtomicInteger();
    private volatile VideoLogQualification mLogQualification;
    private final Map<CameraCaptureSession, VideoLogQualification> mRetiringLogSessions =
            java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
    private final Map<CameraCaptureSession, Integer> mRepeatingSequenceIds =
            java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());
    /** One bounded provider recovery that keeps both preview and still capture off RAW/PDAF. */
    private volatile boolean safePreviewWithoutRaw;
    /** Camera route currently owned by the process-local RAW-less recovery. */
    private volatile String rawlessProviderCameraId;
    /** Exact routes must not re-enter a provider already shown to fail after RAW-less recovery. */
    private final Set<String> providerUnavailableCameraIds = new HashSet<>();
    private static final class SafePreviewCapture {
        final ImageSaver saver;
        final int format;
        final CameraDevice device;
        final int token;

        SafePreviewCapture(ImageSaver saver, int format, CameraDevice device, int token) {
            this.saver = saver;
            this.format = format;
            this.device = device;
            this.token = token;
        }
    }
    private volatile SafePreviewCapture safePreviewCapture;

    public boolean isRawlessProviderRecovery() {
        return safePreviewWithoutRaw;
    }

    private boolean physicalProviderProbeActive() {
        return providerProbe != null && providerProbe.physicalTwoRequestProbe();
    }

    private void applyRawlessProviderAutofocus(CaptureRequest.Builder builder) {
        if (!safePreviewWithoutRaw || builder == null
                || physicalProviderProbeActive()) return;
        // Recovery must never leave the image unfocused: keep continuous AF.
        int[] modes = mCameraAfModes;
        boolean cont = false;
        if (modes != null) for (int m : modes)
            if (m == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) cont = true;
        int af = cont ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                : CaptureRequest.CONTROL_AF_MODE_AUTO;
        builder.set(CaptureRequest.CONTROL_AF_MODE, af);
        builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE,
                CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF);
        mPreviewAFMode = af;
    }

    private void activateSafePreviewWithoutRaw() {
        String cameraId = PhotonCamera.getSettings().mCameraID;
        synchronized (mVideoLock) {
            if (safePreviewWithoutRaw && Objects.equals(rawlessProviderCameraId, cameraId)) return;
            safePreviewWithoutRaw = true;
            rawlessProviderCameraId = cameraId;
        }
        // HEIC/unknown preview readers are not Camera2 recovery capture inputs.
        // The next output setup keeps an existing YUV reader or recreates JPEG.
        if (mPreviewTargetFormat != ImageFormat.YUV_420_888)
            mPreviewTargetFormat = ImageFormat.JPEG;
        Log.w(TAG, "RAW-less provider recovery enabled format=" + mPreviewTargetFormat);
    }

    private int preferredPreviewTargetFormat() {
        int configured = PhotonCamera.getSettings().previewFormat;
        return configured != 0 ? configured : ImageFormat.JPEG;
    }

    private void prepareProviderRecoveryForCamera(String cameraId) {
        boolean leavingRawlessRoute;
        synchronized (mVideoLock) {
            leavingRawlessRoute = safePreviewWithoutRaw
                    && !Objects.equals(rawlessProviderCameraId, cameraId);
            if (leavingRawlessRoute) {
                safePreviewWithoutRaw = false;
                rawlessProviderCameraId = null;
            }
        }
        if (leavingRawlessRoute) {
            abandonSafePreviewCapture(null);
            mPreviewTargetFormat = preferredPreviewTargetFormat();
        }
    }

    private void blockProviderCameraAfterRawlessFailure(String reason) {
        String cameraId;
        synchronized (mVideoLock) {
            if (!safePreviewWithoutRaw) return;
            cameraId = rawlessProviderCameraId != null
                    ? rawlessProviderCameraId : PhotonCamera.getSettings().mCameraID;
            if (cameraId == null || cameraId.isEmpty()) return;
            if (providerUnavailableCameraIds != null) providerUnavailableCameraIds.add(cameraId);
        }
        Log.e(TAG, "Provider camera " + cameraId
                + " blocked for this process after RAW-less recovery failed: " + reason);
    }

    private boolean rejectProviderUnavailableCamera(String cameraId) {
        boolean knownFailure = CameraProviderRouteGuard.hasKnownProviderFailure(
                Build.FINGERPRINT, cameraId);
        if (knownFailure && physicalProviderProbeActive()
                && providerProbe.admitsKnownRoute(cameraId)) return false;
        boolean processFailure;
        synchronized (mVideoLock) {
            processFailure = providerUnavailableCameraIds != null
                    && providerUnavailableCameraIds.contains(cameraId);
        }
        if (!knownFailure && !processFailure) return false;
        Log.e(TAG, "Provider camera " + cameraId
                + " refused: " + (knownFailure
                ? "known vendor provider crash route"
                : "RAW-less recovery failed in this process"));
        showCameraMessage(R.string.provider_camera_route_unavailable);
        return true;
    }

    private String redirectKnownProviderRoute(String cameraId) {
        if (physicalProviderProbeActive()) return cameraId;
        String fallback = CameraProviderRouteGuard.safeColdOpenFallback(
                Build.FINGERPRINT, cameraId);
        if (fallback == null || fallback.equals(cameraId)) return cameraId;
        Log.e(TAG, "Cold-open camera " + cameraId
                + " redirected from known vendor-crash route to " + fallback);
        PreferenceKeys.setCameraID(fallback);
        PhotonCamera.getSettings().mCameraID = fallback;
        return fallback;
    }

    private boolean recoverPreviewToSafeCamera(
            String failedCameraId, String reason) {
        String fallback = CameraProviderRouteGuard.safeColdOpenFallback(
                Build.FINGERPRINT, failedCameraId);
        if (fallback == null || fallback.equals(failedCameraId)) return false;
        if (!previewFallbackLatch.begin(failedCameraId, fallback)) return true;
        synchronized (mVideoLock) {
            if (providerUnavailableCameraIds != null) {
                providerUnavailableCameraIds.add(failedCameraId);
            }
        }
        previewFrameWatchdog.cancel();
        if (mTextureView != null) mTextureView.setFirstPreviewFrameListener(null);
        lensSwitchScheduler.cancel();
        if (physicalProviderProbeActive()) providerProbe.fail();
        Log.e(TAG, "Preview failed camera=" + failedCameraId
                + " reason=" + reason + "; one-way fallback=" + fallback);
        showToast("Preview failed on this lens; switching to0.6x");
        runOnMain(() -> {
            if (!isCameraResumed) return;
            enqueueLensSwitch(fallback, false);
        });
        return true;
    }

    private void armPreviewFrameWatchdog(
            int token, CameraCaptureSession session, String cameraId) {
        if (mMainHandler == null || session == null || cameraId == null
                || cameraId.isEmpty() || mTextureView == null) return;
        if (providerProbe != null && providerProbe.consumeBlackSimulation()) {
            simulatedBlackPreviewPending = true;
            previewFrameWatchdog.arm(
                    mMainHandler,
                    PREVIEW_FIRST_FRAME_TIMEOUT_MS,
                    () -> previewFrameTimedOut(token, session, "2"));
            Log.w(TAG, "Provider black-screen simulation armed; source remains camera="
                    + cameraId);
            return;
        }
        GLPreview.FirstPreviewFrameListener firstFrameListener =
                new GLPreview.FirstPreviewFrameListener() {
                    @Override public void onFrame(long timestamp) {
                        observeFirstPreviewFrame(token, session, timestamp, this);
                    }
                };
        mTextureView.setFirstPreviewFrameListener(firstFrameListener);
        previewFrameWatchdog.arm(
                mMainHandler,
                PREVIEW_FIRST_FRAME_TIMEOUT_MS,
                () -> previewFrameTimedOut(token, session, cameraId));
        Log.d(TAG, "Preview watchdog armed camera=" + cameraId
                + " token=" + token);
    }

    private void observeFirstPreviewFrame(
            int token, CameraCaptureSession session, long timestamp,
            GLPreview.FirstPreviewFrameListener expectedListener) {
        if (timestamp <= 0L || simulatedBlackPreviewPending) return;
        synchronized (mVideoLock) {
            if (token != openToken.get() || session != mCaptureSession
                    || !isCameraResumed || mSubjectClosing) return;
            previewFrameWatchdog.frameObserved();
            previewFallbackLatch.frameObserved();
            if (previewBlackout != null) previewBlackout.onFrame();
            Log.d(TAG, "Rendered preview frame camera=" + physicalID
                    + " token=" + token + " textureTimestamp=" + timestamp);
        }
        if (mTextureView != null)
            mTextureView.clearFirstPreviewFrameListener(expectedListener);
    }

    private void previewFrameTimedOut(
            int token, CameraCaptureSession session, String cameraId) {
        synchronized (mVideoLock) {
            if (token != openToken.get() || session != mCaptureSession
                    || !isCameraResumed || mSubjectClosing) return;
        }
        Log.e(TAG, "Preview first-frame timeout camera=" + cameraId
                + " token=" + token);
        if (!recoverPreviewToSafeCamera(cameraId, "first frame timeout")) {
            showToast("Preview did not deliver a frame; camera retained");
        }
        simulatedBlackPreviewPending = false;
    }

    private void abandonSafePreviewCapture(SafePreviewCapture expected) {
        SafePreviewCapture pending = null;
        synchronized (mVideoLock) {
            if (expected == null || safePreviewCapture == expected) {
                pending = expected == null ? safePreviewCapture : expected;
                safePreviewCapture = null;
            }
        }
        if (pending != null) pending.saver.abortPendingStillCapture();
        burst = false;
    }

    private SafePreviewCapture armSafePreviewCapture(ImageSaver saver, int format,
                                                     CameraDevice device, int token) {
        SafePreviewCapture capture = new SafePreviewCapture(saver, format, device, token);
        synchronized (mVideoLock) {
            if (safePreviewCapture != null)
                throw new IllegalStateException("RAW-less recovery capture is already armed");
            safePreviewCapture = capture;
        }
        return capture;
    }

    private static final class VideoInput {
        final boolean qualification;
        final boolean lab;
        final String resolution;
        final boolean forcedEightK;
        final boolean eightK;
        final boolean hevc;
        final boolean apv;
        final VideoTrial trial;
        final boolean hdr;
        final String transfer;
        final String colorRange;
        final int bitrateMbps;
        final int audioKbps;
        final boolean stereo;
        final int fpsMode;
        final String sdrSession;
        final String hdrSession;
        final int sessionFallback;
        final int audioSource;
        final int orientation;
        final CamcorderProfile profile;
        final Size size;
        final Range<Integer> autoFps;
        final VideoCodecSupport.SurfaceEncoder encoder;
        final VideoLab.Request labRequest;
        final VideoLab.Candidate labCandidate;
        final Range<Integer> highSpeedFps;
        final boolean screenOffRecordOnly;
        final boolean hyperlapse;
        final boolean hike;
        final HyperlapseCaptureSpec hyperlapseSpec;
        final boolean superSteady;
        final boolean autoFrame;
        final Size recordSize;
        final SuperSteadyCaptureSpec superSteadySpec;
        final SuperSteadyMotion.SensorGeometry superSteadyGeometry;
        final String superSteadyTimestampDomain;

        boolean exact() {
            return !apv && (qualification || eightK || lab || superSteady || fpsMode >= 4);
        }

        boolean recordOnly() {
            return screenOffRecordOnly || (lab && labRequest.recordOnly);
        }

        boolean hasAudio() {
            return !hyperlapse && !(lab && labRequest.slowMotion);
        }

        VideoInput(CaptureController owner) {
            this(owner, false);
        }

        VideoInput(CaptureController owner, boolean qualification) {
            this(owner, qualification, null);
        }

        VideoInput(CaptureController owner, boolean qualification, VideoTrial trial) {
            this.trial = trial;
            this.qualification = qualification;
            hyperlapse = !qualification && PreferenceKeys.isHyperlapse();
            hike = hyperlapse && HyperlapseCaptureSpec.isHikeSpeed(PreferenceKeys.getHyperlapseSpeed());
            superSteady = !qualification && !hyperlapse && PreferenceKeys.isSuperSteady();
            if (hyperlapse && PreferenceKeys.isSuperSteady())
                throw new IllegalArgumentException("Hyperlapse and Super Steady are mutually exclusive");
            screenOffRecordOnly = !qualification && !superSteady && !hyperlapse
                    && owner.screenOffRecordingRequested
                    && PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO;
            boolean slowMotion = trial == null && PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoLabSlowMotion();
            boolean apvChosen = !qualification && !hyperlapse && !superSteady && !slowMotion && PreferenceKeys.isVideoApv()
                    && com.particlesdevs.photoncamera.processing.encoder.ApvRecorder.isAvailable();
            // The ordinary recorder has no 10-bit 8K path.
            boolean exactHdr = trial == null && !qualification && !hyperlapse && !superSteady && !apvChosen
                    && !PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoHevc() && PreferenceKeys.isVideoHdr()
                    && VideoCodecSupport.EIGHT_K_OUTPUT.equals(PreferenceKeys.getVideoResolution());
            lab = trial != null || exactHdr || (!qualification && !hyperlapse && !superSteady && PreferenceKeys.isVideoLab());
            resolution = trial != null ? trial.size() : qualification
                    ? "1920x1080"
                    : hyperlapse
                    ? PreferenceKeys.getLapseResolution()
                    : superSteady
                    ? new SuperSteadyCaptureSpec(
                            PreferenceKeys.getSuperSteadyPreset(),
                            SuperSteadyCaptureSpec.DEFAULT_BITRATE_BPS).sourceResolution()
                    : PreferenceKeys.getVideoResolution();
            forcedEightK = VideoCodecSupport.FORCED_EIGHT_K_OUTPUT.equals(resolution);
            eightK = VideoCodecSupport.isEightKOutput(resolution);
            hevc = trial != null || (!qualification && (superSteady || PreferenceKeys.isVideoHevc()));
            apv = trial != null ? "apv".equals(trial.codec()) : apvChosen;
            // An exact request carries its own color.
            hdr = !qualification && !hyperlapse && !superSteady && !apv && !lab && PreferenceKeys.isVideoHdr();
            if (apv && !lab && !qualification && !hyperlapse && !superSteady && PreferenceKeys.isVideoHdr())
                owner.showToast("Recording APV SDR. For HDR choose APV HDR10 PQ in CODEC.");
            transfer = qualification ? "sdr" : PreferenceKeys.getVideoHdrTransfer();
            colorRange = qualification ? "limited" : PreferenceKeys.getVideoColorRange();
            bitrateMbps = trial != null ? trial.mbps() : qualification ? 20 : hyperlapse
                    ? Math.min(PreferenceKeys.getVideoBitrateMbps(), HyperlapseCaptureSpec.sourceCapMbps(
                            PreferenceKeys.getHyperlapseSpeed(), LapseResolution.width(resolution),
                            LapseResolution.height(resolution)))
                    : PreferenceKeys.getVideoBitrateMbps();
            audioKbps = PreferenceKeys.getAudioBitrateKbps();
            stereo = PreferenceKeys.isAudioStereo();
            fpsMode = trial != null ? VideoModeSupport.modeForFps(trial.fps()) : qualification || hyperlapse || superSteady
                    ? 2 : eightK && PhotonCamera.getSettings().fpsMode == 0
                    ? VideoModeSupport.modeForFps(VideoProfile.current().defaultFps()) : PhotonCamera.getSettings().fpsMode;
            superSteadySpec = superSteady
                    ? new SuperSteadyCaptureSpec(
                    PreferenceKeys.getSuperSteadyPreset(),
                    Math.multiplyExact(bitrateMbps, 1_000_000))
                    : null;
            // Exact and 8K recordings are only known to work in a regular session.
            sdrSession = qualification || lab || eightK ? "0" : PreferenceKeys.getVideoSdrSessionType();
            hdrSession = lab ? "0" : PreferenceKeys.getVideoHdrSessionType();
            sessionFallback = owner.sessionType;
            String source = PreferenceKeys.getAudioSource();
            if (exact() && !"camcorder".equalsIgnoreCase(source)
                    && !"mic".equalsIgnoreCase(source) && !"unprocessed".equalsIgnoreCase(source)) {
                throw new IllegalArgumentException("Exact video audio source is invalid");
            }
            audioSource = exact()
                    ? ("mic".equalsIgnoreCase(source) ? MediaRecorder.AudioSource.MIC
                            : "unprocessed".equalsIgnoreCase(source)
                                    ? MediaRecorder.AudioSource.UNPROCESSED
                                    : MediaRecorder.AudioSource.CAMCORDER)
                    : owner.resolveAudioSource();
            orientation = PhotonCamera.getGravity().getCameraRotation(owner.mSensorOrientation);
            autoFrame = !qualification && !hyperlapse && !superSteady && !apv && !lab && eightK && !forcedEightK
                    && PreferenceKeys.isAutoFrame();
            autoFps = owner.FpsRangeAuto;
            if (lab) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    throw new IllegalArgumentException("Video Lab requires Android 10 or later");
                }
                String labSize = resolution, labMbps = PreferenceKeys.getVideoLabBitrate();
                if (slowMotion && !PreferenceKeys.isVideoLabRegularSlowMotion()) {
                    // The slow-motion choice is a frame rate; its size is whatever this lens records.
                    VideoModeSupport.HighSpeedRange route = VideoModeSupport.slowMotionRoute(
                            VideoModeSupport.constrainedHighSpeedRanges(owner.getVideoModeCharacteristics()),
                            Integer.parseInt(PreferenceKeys.getVideoLabFps()));
                    if (route != null) {
                        labSize = route.size().toString();
                        labMbps = Integer.toString(VideoModeSupport.slowMotionMbps(route.size()));
                    }
                }
                if (trial != null) labRequest = trial.request();
                else {
                    Combo wanted = requestedVideoCombo();
                    boolean recordOnly = slowMotion ? PreferenceKeys.isVideoLabRecordOnlyHdr()
                            : VideoRules.hdr(wanted.color) && (PreferenceKeys.isVideoLabRecordOnlyHdr()
                                    || owner.videoRules().evaluate(wanted).recordOnly());
                    labRequest = new VideoLab.Request(labSize, Integer.toString(slowMotion
                            ? Integer.parseInt(PreferenceKeys.getVideoLabFps()) : wanted.fps),
                            labMbps, slowMotion ? PreferenceKeys.getVideoLabColor() : wanted.color, hevc || apv,
                            recordOnly, slowMotion, slowMotion && PreferenceKeys.isVideoLabRegularSlowMotion());
                }
                if (labRequest.hdr() && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    throw new IllegalArgumentException("Video Lab HDR input requires Android 13 or later");
                }
                labCandidate = apv ? null : VideoLab.inspect(labRequest);
                encoder = null;
            } else if (eightK && !apv) {
                labRequest = null;
                labCandidate = null;
                if (forcedEightK) {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                        throw new IllegalArgumentException("Forced 8K requires Android 10 or later");
                    }
                    encoder = VideoCodecSupport.requireForcedEightKSurfaceEncoder(
                            7680, 4320, 30, bitrateMbps * 1_000_000);
                } else {
                    int eightKFps = VideoModeSupport.fpsForMode(fpsMode);
                    encoder = eightKEncoder(eightKFps, bitrateMbps);
                }
            } else {
                labRequest = null;
                labCandidate = null;
                encoder = null;
            }
            if (qualification) {
                if (!CamcorderProfile.hasProfile(owner.parseVideoCameraId(), CamcorderProfile.QUALITY_1080P)) {
                    throw new IllegalStateException("UNKNOWN: ordinary 1080p profile absent");
                }
                profile = CamcorderProfile.get(owner.parseVideoCameraId(), CamcorderProfile.QUALITY_1080P);
                size = new Size(1920, 1080);
                android.hardware.camera2.params.StreamConfigurationMap map = owner.mCameraCharacteristics.get(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                Size[] outputs = map == null ? null : map.getOutputSizes(MediaRecorder.class);
                Range<Integer>[] fps = owner.mCameraCharacteristics.get(
                        CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                if (outputs == null || !Arrays.asList(outputs).contains(size)
                        || fps == null || !Arrays.asList(fps).contains(new Range<>(30, 30))
                        || profile.videoFrameWidth != 1920 || profile.videoFrameHeight != 1080
                        || profile.videoFrameRate != 30) {
                    throw new IllegalStateException("UNKNOWN: conservative ordinary 1080p30 input not advertised");
                }
                superSteadyGeometry = null;
                superSteadyTimestampDomain = null;
            } else {
                profile = lab ? CamcorderProfile.get(owner.parseVideoCameraId(), CamcorderProfile.QUALITY_HIGH)
                        : owner.resolveVideoProfile(owner.parseVideoCameraId(), resolution);
                size = lab ? labRequest.size : owner.resolveVideoSize(resolution, profile);
                superSteadyGeometry = superSteady
                        ? owner.superSteadySensorGeometry()
                        : null;
                superSteadyTimestampDomain = superSteady
                        ? owner.superSteadyTimestampDomain()
                        : null;
            }
            boolean quarterTurn = orientation == 90 || orientation == 270;
            recordSize = autoFrame
                    ? new Size(quarterTurn ? size.getHeight() / 2 : size.getWidth() / 2,
                            quarterTurn ? size.getWidth() / 2 : size.getHeight() / 2)
                    : size;
            // CHS is the default slow-motion route unless a regular-session trial was selected.
            highSpeedFps = lab && labRequest.slowMotion && !labRequest.regularSlowMotion
                    ? VideoModeSupport.requireConstrainedHighSpeedRoute(
                            owner.getVideoModeCharacteristics(), size, labRequest.fps)
                    : !qualification && !lab && !eightK && fpsMode >= 3
                    ? VideoModeSupport.cameraRoute(owner.getVideoModeCharacteristics(), size,
                            requestedVideoFps(this), hdr) : null;
            if (fpsMode >= 4 && VideoModeSupport.fpsForMode(fpsMode) > VideoProfile.current().regularMax() && !lab && !qualification && !eightK) {
                if (!size.equals(Size.parseSize(resolution))) {
                    throw new IllegalArgumentException("High-rate video requires the exact selected dimensions");
                }
                if (hdr) throw new IllegalArgumentException("High-rate HDR requires explicit Video Lab admission");
                if (!VideoCodecSupport.advertisesQuickVideoFormat(size.getWidth(), size.getHeight(),
                        requestedVideoFps(this), Math.multiplyExact(bitrateMbps, 1_000_000), hevc, false, true)) {
                    throw new IllegalArgumentException("No hardware encoder advertises the exact high-rate video format");
                }
            }
            if (highSpeedFps != null
                    && !Objects.equals(owner.getOpenDeviceId(), owner.getSessionStreamPhysicalId())) {
                throw new IllegalArgumentException("High-speed recording requires opening the selected camera directly");
            }
            if (hyperlapse) {
                if (!PreferenceKeys.isEisPhotoOn())
                    throw new IllegalArgumentException(
                            "Hyperlapse requires electronic video stabilization");
                Size requiredSize = new Size(LapseResolution.width(resolution),
                        LapseResolution.height(resolution));
                if (!requiredSize.equals(size))
                    throw new IllegalArgumentException("Hyperlapse " + LapseResolution.label(resolution)
                            + " is not offered by this camera; pick a lower Lapse resolution in Settings");
                int[] stabilization = owner.mCameraCharacteristics.get(
                        CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
                if (!hyperlapseStabilizationAvailable(stabilization)) {
                    throw new IllegalArgumentException("Hyperlapse requires video stabilization");
                }
                int bitrate;
                try {
                    bitrate = Math.min(Math.multiplyExact(bitrateMbps, 1_000_000),
                            TimelapseCaptureSpec.MAX_BITRATE_BPS);
                } catch (ArithmeticException error) {
                    throw new IllegalArgumentException("Hyperlapse bitrate is invalid", error);
                }
                hyperlapseSpec = new HyperlapseCaptureSpec(
                        PreferenceKeys.getHyperlapseSpeed(), requestedVideoFps(this),
                        size.getWidth(), size.getHeight(), bitrate, hevc);
            } else {
                hyperlapseSpec = null;
            }
            if (superSteady) {
                String physicalProducer = owner.getSessionStreamPhysicalId();
                if (Math.abs(owner.zoomController.getDigitalZoom() - 1f) > 1e-4f)
                    throw new IllegalArgumentException(
                            "Super Steady requires the physical camera's native zoom");
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
                    throw new IllegalArgumentException(
                            "Super Steady requires Android 10 or later thermal telemetry");
                if (PreferenceKeys.getVideoStabilization() != PreferenceKeys.STABILIZATION_OFF
                        || PreferenceKeys.isVideoOisOn())
                    throw new IllegalArgumentException(
                            "Super Steady owns stabilization and requires device EIS/OIS off");
                SuperSteadyCaptureSpec verified = Objects.requireNonNull(
                        superSteadySpec, "superSteadySpec");
                if (!size.equals(new Size(
                        verified.sourceSize().width, verified.sourceSize().height)))
                    throw new IllegalArgumentException(
                            "Super Steady requires the exact 3840x2160 source");
                if (requestedVideoFps(this) != verified.framesPerSecond())
                    throw new IllegalArgumentException(
                            "Super Steady requires the exact 30 fps source");
                if (!VideoCodecSupport.advertisesQuickVideoFormat(
                        size.getWidth(), size.getHeight(), verified.framesPerSecond(),
                        verified.bitrateBps(), true, false, true))
                    throw new IllegalArgumentException(
                            "Super Steady has no exact HEVC camera/encoder combination");
            }
        }
    }

    private static VideoCodecSupport.SurfaceEncoder eightKEncoder(int fps, int mbps) {
        try {
            return VideoCodecSupport.requireHevcMainSurfaceEncoder(7680, 4320, fps, mbps * 1_000_000);
        } catch (IllegalArgumentException strict) {
            Log.w(TAG, "8K strict admission failed; lenient encoder: " + strict.getMessage());
            return VideoCodecSupport.lenientEightKHevcEncoder();
        }
    }

    private static int requestedVideoFps(VideoInput input) {
        if (input.hike) return HyperlapseCaptureSpec.HIKE_SOURCE_FPS;
        if (input.lab) return input.labRequest.fps;
        int fixed = VideoModeSupport.fpsForMode(input.fpsMode);
        return fixed != 0 ? fixed : input.autoFps != null ? input.autoFps.getUpper() : 30;
    }

    private SuperSteadyMotion.SensorGeometry superSteadySensorGeometry() {
        CameraCharacteristics characteristics = getVideoModeCharacteristics();
        if (characteristics == null)
            throw new IllegalStateException("Super Steady camera characteristics are unavailable");
        android.util.SizeF physical =
                characteristics.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        float[] focalLengths =
                characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        Integer sensorOrientation =
                characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
        Integer facing =
                characteristics.get(CameraCharacteristics.LENS_FACING);
        if (physical == null || physical.getWidth() <= 0f || physical.getHeight() <= 0f
                || focalLengths == null || focalLengths.length == 0
                || !Float.isFinite(focalLengths[0]) || focalLengths[0] <= 0f
                || sensorOrientation == null || facing == null) {
            throw new IllegalStateException(
                    "Super Steady camera intrinsics and orientation are unavailable");
        }
        double physicalAspect = physical.getWidth() / physical.getHeight();
        double sourceAspect = (double) SuperSteadyCaptureSpec.SOURCE_SIZE.width
                / SuperSteadyCaptureSpec.SOURCE_SIZE.height;
        double cropWidth = physical.getWidth();
        double cropHeight = physical.getHeight();
        if (physicalAspect > sourceAspect) cropWidth = cropHeight * sourceAspect;
        else cropHeight = cropWidth / sourceAspect;
        double horizontal = 2.0 * Math.atan(cropWidth / (2.0 * focalLengths[0]));
        double vertical = 2.0 * Math.atan(cropHeight / (2.0 * focalLengths[0]));
        String axisMap = "android-camera-axis-v1/facing=" + facing
                + "/sensor-orientation=" + sensorOrientation;
        String calibration = Build.FINGERPRINT + "/camera=" + getVideoModeCameraId()
                + "/focal=" + focalLengths[0];
        return new SuperSteadyMotion.SensorGeometry(
                horizontal, vertical, calibration, axisMap);
    }

    private String superSteadyTimestampDomain() {
        CameraCharacteristics characteristics = getVideoModeCharacteristics();
        Integer timestampSource = characteristics == null ? null
                : characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        if (timestampSource == null
                || timestampSource
                != CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) {
            throw new IllegalStateException(
                    "Super Steady requires the Camera2 elapsed-realtime sensor clock");
        }
        return SuperSteadyCaptureSpec.TIMESTAMP_DOMAIN;
    }

    static boolean hyperlapseStabilizationAvailable(int[] modes) {
        if (modes == null) return false;
        for (int mode : modes)
            if (mode == CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON) return true;
        return false;
    }

    private static final class VideoAttempt {
        final int generation;
        final int openToken;
        final CameraDevice device;
        final VideoInput input;
        final MediaRecorder recorder;
        final VideoCaptureCadence cadence = new VideoCaptureCadence();
        final List<HyperlapseGyroPath.Sample> hyperlapseGyro = new ArrayList<>();
        /** Set while "process while recording" rolls the recording over into 5 minute segments. */
        String lapseSession;
        int lapseSegment;
        /** Parts are rendered while recording; otherwise they only exist to stay under 4 GB. */
        boolean lapseLive;
        long lapseSegmentStartUs;
        File lapseNextFile;
        final List<SuperSteadyFrameTiming> superSteadyFrames = new ArrayList<>();
        final SuperSteadyGuardrails superSteadyGuardrails =
                SuperSteadyGuardrails.runningDefaults();
        SuperSteadyGuardrails.RuntimeState superSteadyCaptureRuntime;
        long superSteadyRuntimeSampleMs = Long.MIN_VALUE;
        Gyro.SuperSteadyMotionData superSteadyMotion;
        VideoCaptureCadence.SlowMotionEvidence slowMotionCadence;
        int highSpeedCaptureFailures;
        final com.particlesdevs.photoncamera.processing.encoder.RecordingHealth health =
                new com.particlesdevs.photoncamera.processing.encoder.RecordingHealth(
                        PreferenceKeys.isStopWhenBlack());
        long lastFrameMs;
        String superSteadyCameraId;
        String superSteadyPhysicalId;
        /** Physical stream target the recording was admitted for. */
        String streamId;
        File output;
        Path publicationDestination;
        Surface recorderSurface;
        EisCapture eis;
        AutoFrameGlRenderer autoFrame;
        CaptureRequest.Builder cadenceBuilder;
        Surface cadenceRecorderTarget;
        CaptureRequest[] cadenceRequests;
        CaptureRequest cadenceRepeatingRequest;
        List<CaptureRequest> cadenceHighSpeedRequests;
        List<CaptureRequest> cadencePreviousHighSpeedRequests;
        int cadenceNextRequest;
        CameraCaptureSession session;
        boolean configurationPending;
        boolean closing;
        boolean prepared;
        boolean started;
        boolean stopAttempted;
        long startedMs, elapsedMs;
        boolean trackWarning;
        boolean cleanupFailed;
        boolean hdrActive;
        boolean successful;
        boolean deviceClosed;
        boolean rebuildPreview = true;
        boolean retainedInBackground;
        boolean configureFailed;
        /** Settings this recording stands for, or null when nothing else may be tried instead. */
        Combo wanted;
        /** Recorded instead of the wanted settings. */
        VideoTrial instead;
        boolean fallingBack;
        com.particlesdevs.photoncamera.processing.encoder.ApvRecorder apvRecorder;

        VideoAttempt(int generation, int openToken, CameraDevice device,
                     VideoInput input, MediaRecorder recorder) {
            this.generation = generation;
            this.openToken = openToken;
            this.device = device;
            this.input = input;
            this.recorder = recorder;
        }
    }

    private static final class HyperlapseRenderJob {
        private static final int STATE_ACTIVE = 0;
        private static final int STATE_PUBLISHED = 1;
        private static final int STATE_CANCELLED = 2;
        final Path source;
        final Path output;
        final Path scratch;
        final HyperlapseCaptureSpec spec;
        final AtomicInteger state = new AtomicInteger(STATE_ACTIVE);
        final List<HyperlapseGyroPath.Sample> gyro;

        HyperlapseRenderJob(Path source, Path output, Path scratch,
                            HyperlapseCaptureSpec spec,
                            List<HyperlapseGyroPath.Sample> gyro) {
            this.source = Objects.requireNonNull(source);
            this.output = Objects.requireNonNull(output);
            this.scratch = Objects.requireNonNull(scratch);
            this.spec = Objects.requireNonNull(spec);
            this.gyro = List.copyOf(gyro);
        }

        boolean cancelled() {
            return state.get() == STATE_CANCELLED;
        }

        void cancel() {
            state.compareAndSet(STATE_ACTIVE, STATE_CANCELLED);
        }

        boolean claimPublication() {
            return state.compareAndSet(STATE_ACTIVE, STATE_PUBLISHED);
        }
    }

    /** Opaque capture-owned route/file/timing snapshot for the movie pipeline. */
    public static final class SuperSteadyProducerSource {
        private final Path recorderSource;
        private final List<SuperSteadyFrameTiming> frameTimings;
        private final String deviceFingerprint;
        private final String cameraId;
        private final String physicalProducerId;
        private final int sourceWidth;
        private final int sourceHeight;
        private final String timestampDomain;

        private SuperSteadyProducerSource(
                Path recorderSource,
                List<SuperSteadyFrameTiming> frameTimings,
                String deviceFingerprint,
                String cameraId,
                String physicalProducerId,
                int sourceWidth,
                int sourceHeight,
                String timestampDomain) {
            this.recorderSource = Objects.requireNonNull(
                    recorderSource, "recorderSource")
                    .toAbsolutePath()
                    .normalize();
            this.frameTimings = List.copyOf(frameTimings);
            this.deviceFingerprint = requireProducerText(
                    deviceFingerprint, "deviceFingerprint");
            this.cameraId = requireProducerText(cameraId, "cameraId");
            this.physicalProducerId = requireProducerText(
                    physicalProducerId, "physicalProducerId");
            if (sourceWidth <= 0 || sourceHeight <= 0)
                throw new IllegalArgumentException(
                        "Super Steady recorder source dimensions are invalid");
            this.sourceWidth = sourceWidth;
            this.sourceHeight = sourceHeight;
            this.timestampDomain = requireProducerText(
                    timestampDomain, "timestampDomain");
        }

        public boolean ownsRecorderSource(Path source) {
            return recorderSource.equals(
                    Objects.requireNonNull(source, "source")
                            .toAbsolutePath()
                            .normalize());
        }

        public List<SuperSteadyFrameTiming> frameTimings() {
            return frameTimings;
        }

        public String deviceFingerprint() {
            return deviceFingerprint;
        }

        public String cameraId() {
            return cameraId;
        }

        public String physicalProducerId() {
            return physicalProducerId;
        }

        public int sourceWidth() {
            return sourceWidth;
        }

        public int sourceHeight() {
            return sourceHeight;
        }

        public String timestampDomain() {
            return timestampDomain;
        }

        private static String requireProducerText(String value, String name) {
            if (value == null || value.trim().isEmpty())
                throw new IllegalArgumentException(name + " is required");
            return value;
        }
    }

    private static final class SuperSteadyRenderJob {
        private static final int STATE_ACTIVE = 0;
        private static final int STATE_PUBLISHED = 1;
        private static final int STATE_CANCELLED = 2;
        final Context context;
        final Path source;
        final Path output;
        final SuperSteadyCaptureSpec spec;
        final Gyro.SuperSteadyMotionData motion;
        final SuperSteadyProducerSource producerSource;
        final SuperSteadyMotion.SensorGeometry geometry;
        final int orientationHint;
        final AtomicInteger state = new AtomicInteger(STATE_ACTIVE);

        SuperSteadyRenderJob(
                Context context,
                Path source,
                Path output,
                SuperSteadyCaptureSpec spec,
                Gyro.SuperSteadyMotionData motion,
                SuperSteadyProducerSource producerSource,
                SuperSteadyMotion.SensorGeometry geometry,
                int orientationHint) {
            this.context = Objects.requireNonNull(context, "context");
            this.source = Objects.requireNonNull(source, "source");
            this.output = Objects.requireNonNull(output, "output");
            this.spec = Objects.requireNonNull(spec, "spec");
            this.motion = Objects.requireNonNull(motion, "motion");
            this.producerSource =
                    Objects.requireNonNull(producerSource, "producerSource");
            this.geometry = Objects.requireNonNull(geometry, "geometry");
            this.orientationHint = orientationHint;
        }

        boolean cancelled() {
            return state.get() == STATE_CANCELLED;
        }

        void cancel() {
            state.compareAndSet(STATE_ACTIVE, STATE_CANCELLED);
        }

        boolean claimPublication() {
            return state.compareAndSet(STATE_ACTIVE, STATE_PUBLISHED);
        }
    }

    private VideoAttempt videoCadenceOwnerLocked(CameraCaptureSession session) {
        VideoAttempt attempt = mVideoAttempt;
        if (attempt == null || attempt.input.qualification || attempt.session != session
                || attempt.device != session.getDevice()
                || (!attempt.closing && !ownsVideoLocked(attempt))) return null;
        return attempt;
    }

    private VideoAttempt videoCadenceAttemptLocked(CameraCaptureSession session, CaptureRequest request) {
        VideoAttempt attempt = videoCadenceOwnerLocked(session);
        if (attempt == null) return null;
        if (hasVideoCadenceRequestProofLocked(attempt, request)) return attempt;
        attempt.cadence.unprovenRequest();
        return null;
    }

    private boolean hasVideoCadenceRequestProofLocked(VideoAttempt attempt, CaptureRequest request) {
        if (attempt.recorderSurface != null && attempt.recorderSurface == attempt.cadenceRecorderTarget
                && attempt.cadenceRequests != null && request != null) {
            if (request == attempt.cadenceRepeatingRequest) return true;
            if (attempt.cadenceHighSpeedRequests != null)
                for (CaptureRequest owned : attempt.cadenceHighSpeedRequests) if (request == owned) return true;
            if (attempt.cadencePreviousHighSpeedRequests != null)
                for (CaptureRequest owned : attempt.cadencePreviousHighSpeedRequests) if (request == owned) return true;
            for (CaptureRequest owned : attempt.cadenceRequests) {
                if (owned == request) return true;
            }
        }
        return false;
    }

    private void addVideoLabRecordingTargetsLocked(VideoAttempt attempt) {
        attempt.cadenceBuilder = null;
        mPreviewProvenance.invalidate();
        if (attempt.input.lab && !attempt.input.screenOffRecordOnly) {
            VideoLab.addRecordingTargets(attempt.input.labRequest, mPreviewRequestBuilder,
                    surface, attempt.recorderSurface);
        } else {
            addPreviewTarget(attempt.recorderSurface);
        }
        attempt.cadenceRequests = new CaptureRequest[8];
        attempt.cadenceRepeatingRequest = null;
        attempt.cadenceNextRequest = 0;
        attempt.cadenceRecorderTarget = attempt.recorderSurface;
        attempt.cadenceBuilder = mPreviewRequestBuilder;
    }

    private CaptureRequest buildVideoCadenceRequest(CaptureRequest.Builder builder) {
        applyRawlessProviderAutofocus(builder);
        VideoAttempt candidate = mVideoAttempt;
        if (candidate == null || candidate.cadenceBuilder != builder
                || candidate.cadenceRecorderTarget == null) return builder.build();
        synchronized (mVideoLock) {
            CaptureRequest request = builder.build();
            VideoAttempt attempt = mVideoAttempt;
            if (attempt != null && !attempt.input.qualification && attempt.cadenceBuilder == builder
                    && attempt.cadenceRecorderTarget != null
                    && attempt.cadenceRecorderTarget == attempt.recorderSurface) {
                // Bounded target provenance does not consume autofocus's request tag.
                attempt.cadenceRequests[attempt.cadenceNextRequest] = request;
                attempt.cadenceNextRequest = (attempt.cadenceNextRequest + 1) % attempt.cadenceRequests.length;
            }
            return request;
        }
    }

    public int mMeasuredFrameCnt;
    public static boolean isProcessing;
    /**
     * An {@link AutoFitPreviewView} for camera preview.
     */
    private GLPreview mTextureView;
    private PreviewBlackout previewBlackout;
    /**
     * A {@link CameraCaptureSession } for camera preview.
     */
    private CameraCaptureSession mCaptureSession;
    /**
     * MediaRecorder
     */
    /**
     * Whether the app is recording video now
     */
    public boolean mIsRecordingVideo;
    private volatile boolean screenOffRecordingRequested;
    private volatile boolean cameraDisplayActive = true;
    /** True when the current MediaRecorder setup requested 10-bit HDR (Main10). */
    private boolean mVideoHdrActive = false;
    /** Configured video+audio bitrates and frame rate of the current recording setup. */
    private int mVideoBitrateBps = 0;
    private int mAudioBitrateBps = 0;
    /** Audio source used by the current setup + one-shot MIC retry override. */
    private int mAudioSourceUsed = MediaRecorder.AudioSource.CAMCORDER;
    private int mVideoFrameRate = 30;
    /** Actual size passed to setVideoSize() for the current recording setup. */
    private android.util.Size mVideoSize;
    /** True while recording through an advertised constrained high-speed session. */
    private boolean mHighSpeedRecording;
    /** Fixed high-speed AE range (e.g. [60,60]) for the current HS recording. */
    private Range<Integer> mHighSpeedFpsRange;
    /** Recording start (elapsedRealtime) + UI ticker for the REC badge. */
    private long mVideoRecordStartMs = 0;
    private HikeGyroLogger mHikeGyro;
    private android.os.Handler mVideoRecTickHandler;
    private Runnable mVideoRecTickRunnable;
    private Size target;
    public float mFocus;
    private volatile Integer mPreviewAfState;
    public int mPreviewAFMode;
    public int mPreviewAEMode;
    public MeteringRectangle[] mPreviewMeteringAF;
    public MeteringRectangle[] mPreviewMeteringAE;
    private MeteringRectangle[] mInitialMeteringAF;
    private MeteringRectangle[] mInitialMeteringAE;
    /**
     * The {@link Size} of camera preview.
     */
    public Size mPreviewSize;
    public Size mBufferSize;
    /*An additional thread for running tasks that shouldn't block the UI.*/
    private HandlerThread mBackgroundThread;
    private volatile HandlerThread mRawCallbackOwner;
    /**
     * Timer to use with pre-capture sequence to ensure a timely capture if 3A convergence is
     * taking too long.
     */
    private long mCaptureTimer;
    private Still3aContext pendingStill3aTrace;
    /**
     * Whether the current camera device supports Flash or not.
     */
    private boolean mFlashSupported;
    /**
     * Creates a new {@link CameraCaptureSession} for camera preview.
     */
    public static boolean burst = false;
    /**
     * A {@link CameraCaptureSession.CaptureCallback} that handles events related to JPEG capture.
     */
    public ProcessCallbacks debugCallback = new ProcessCallbacks();
    private final CameraCaptureSession.CaptureCallback mCaptureCallback = new CameraCaptureSession.CaptureCallback() {

        private void process(CameraCaptureSession session, CaptureRequest request, CaptureResult result) {
            synchronized (mVideoLock) {
                RawStartOwnership raw = mRawStartOwnership;
                if (raw != null && (!ownsRawStart(raw) || session != raw.session || !raw.accepts(request))) return;
                if (mRawCaptureOwner != null && (!isCameraResumed || mSubjectClosing || session != mCaptureSession)) return;
                processState(session, request, result);
            }
        }

        private void processState(CameraCaptureSession session, CaptureRequest request,
                                  CaptureResult result) {
            debugCallback.process();
            switch (mState) {
                case STATE_PREVIEW:
                    previewProcess();
                    break;
                case STATE_WAITING_LOCK:
                    waitingLockProcess(session, request, result);
                    break;
                case STATE_WAITING_PRECAPTURE:
                    waitingPrecaptureProcess(result);
                    break;
                case STATE_WAITING_NON_PRECAPTURE:
                    waitingNonPrecaptureProcess(result);
                    break;
            }
        }

        private void previewProcess() {
            // We have nothing to do when the camera preview is working normally.
            //Log.v(TAG, "PREVIEW");
        }

        private void waitingLockProcess(CameraCaptureSession session, CaptureRequest request,
                                        CaptureResult result) {
            //Log.v(TAG, "WAITING_LOCK");
            Integer afState = result.get(CaptureResult.CONTROL_AF_STATE);
            boolean locked = afState != null
                    && (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    || afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED);
            boolean timedOut = hitTimeoutLocked();
            Integer aeState = locked && (!timedOut || BuildConfig.CAMERA_STARTUP_TIMING)
                    ? result.get(CaptureResult.CONTROL_AE_STATE) : null;
            Still3aContext trace =
                    still3aTrace(session, request, result, afState, aeState, timedOut);
            String startEvent = trace == null ? null
                    : timedOut ? "LOCK_TIMEOUT_START"
                    : aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED
                    ? "LOCK_DIRECT_START" : "LOCK_AE_START";
            boolean traceStarted = startEvent != null
                    && recordStill3a(startEvent, trace, session, request,
                    -1, -1, true);
            // If we haven't finished the pre-capture sequence but have hit our maximum
            // wait timeout, too bad! Begin capture anyway.
            try {
                if (timedOut) {
                    Log.w(TAG, "Timed out waiting for pre-capture sequence to complete.");
                    mState = STATE_PICTURE_TAKEN;
                    captureStillPicture(trace);
                    return;
                }
                if (afState == null) {
                    mState = STATE_PICTURE_TAKEN;
                    captureStillPicture();
                } else if (locked) {
                    // CONTROL_AE_STATE can be null on some devices.
                    if (aeState == null ||
                            aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED) {
                        mState = STATE_PICTURE_TAKEN;
                        captureStillPicture(trace);
                    } else {
                        runPreCaptureSequence(trace);
                    }
                }
            } finally {
                if (traceStarted)
                    recordStill3a(startEvent.replace("START", "END"), trace,
                            session, request, -1, -1, true);
            }
        }

        private void waitingPrecaptureProcess(CaptureResult result) {
            Log.v(TAG, "WAITING_PRECAPTURE");
            RawStartOwnership raw = mRawStartOwnership;
            if (raw != null && hitTimeoutLocked()) {
                pendingStill3aTrace = null;
                failRawStartSubmission(raw, new IllegalStateException("RAW AE precapture did not acknowledge"));
                return;
            }
            // CONTROL_AE_STATE can be null on some devices
            Integer aeState = result.get(CaptureResult.CONTROL_AE_STATE);
            if (aeState == null ||
                    aeState == CaptureResult.CONTROL_AE_STATE_PRECAPTURE ||
                    aeState == CaptureRequest.CONTROL_AE_STATE_FLASH_REQUIRED) {
                mState = STATE_WAITING_NON_PRECAPTURE;
            }
            if (paramController.isManualMode())
                mState = STATE_WAITING_NON_PRECAPTURE;
        }

        private void waitingNonPrecaptureProcess(CaptureResult result) {
            // CONTROL_AE_STATE can be null on some devices
            Integer aeState = result.get(CaptureResult.CONTROL_AE_STATE);
            if (aeState == null || aeState != CaptureResult.CONTROL_AE_STATE_PRECAPTURE) {
                Still3aContext trace = pendingStill3aTrace;
                pendingStill3aTrace = null;
                mState = STATE_PICTURE_TAKEN;
                captureStillPicture(trace);
            }
        }

        @Override
        public void onCaptureProgressed(@NonNull CameraCaptureSession session,
                                        @NonNull CaptureRequest request,
                                        @NonNull CaptureResult partialResult) {
            if (session != mCaptureSession) return;
            DiagnosticWriteScope.submit(Runnable::run, () -> {
                process(session, request, partialResult);
                processTouchFocusResult(session, partialResult);
            });
        }

        @Override
        public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                       @NonNull CaptureRequest request,
                                       @NonNull TotalCaptureResult result) {
            Long gapTs = result.get(CaptureResult.SENSOR_TIMESTAMP);
            if (gapTs != null) timelapseEncodeFrameGaps.onFrame(gapTs);
            if (gapTs != null) onZoomFrame(result, gapTs);
            DiagnosticWriteScope.submit(Runnable::run, () -> processCompleted(session, request, result));
        }

        private void processCompleted(CameraCaptureSession session, CaptureRequest request,
                                      TotalCaptureResult result) {
            final Long resultExposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            final Long resultTimestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
            final Long resultSkew = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
            com.particlesdevs.photoncamera.circularbarlib.control.models.ShutterModel
                    .reportActual(resultExposure);
            VideoAttempt recording = mVideoAttempt;
            if (recording != null && !recording.input.qualification) {
                synchronized (mVideoLock) {
                    VideoAttempt attempt = videoCadenceAttemptLocked(session, request);
                    if (attempt != null) {
                        if (attempt.started) attempt.lastFrameMs = SystemClock.elapsedRealtime();
                        Integer repeating = mRepeatingSequenceIds.get(session);
                        attempt.cadence.completed(attempt.started, attempt.closing,
                                repeating != null && repeating == result.getSequenceId(),
                                requestedVideoFps(attempt.input), result.getFrameNumber(),
                                resultTimestamp,
                                result.get(CaptureResult.SENSOR_FRAME_DURATION));
                        EisCapture eis = attempt.eis;
                        if (eis != null && attempt.started && !attempt.closing && resultTimestamp != null) {
                            eis.onFrame(resultTimestamp, resultExposure, resultSkew);
                        }
                        if (attempt.input.hyperlapse && !(attempt.input.hike && mHikeGyro != null) && attempt.started) {
                            var gyro = PhotonCamera.getGyro();
                            if (gyro != null && attempt.hyperlapseGyro.size()
                                    < 30 * 3600 * 4) {
                                long elapsedUs = Math.max(0L,
                                        (SystemClock.elapsedRealtime() - mVideoRecordStartMs) * 1000L);
                                attempt.hyperlapseGyro.add(new HyperlapseGyroPath.Sample(
                                        elapsedUs, Math.toRadians(gyro.getRoll())));
                            }
                        }
                        if (attempt.input.superSteady
                                && attempt.started && !attempt.closing) {
                            long now = SystemClock.elapsedRealtime();
                            if (attempt.superSteadyCaptureRuntime == null
                                    || now - attempt.superSteadyRuntimeSampleMs >= 1000L) {
                                if (activity == null)
                                    throw new IllegalStateException(
                                            "Super Steady runtime state context is unavailable");
                                attempt.superSteadyCaptureRuntime =
                                        SuperSteadyRuntimeState.sample(
                                                activity.getApplicationContext());
                                attempt.superSteadyRuntimeSampleMs = now;
                            }
                            SuperSteadyGuardrails.Decision runtimeDecision =
                                    attempt.superSteadyGuardrails.evaluate(
                                            attempt.superSteadyCaptureRuntime);
                            if (!runtimeDecision.mayContinue()) {
                                finishVideoLocked(
                                        attempt, false,
                                        "Super Steady guardrail: " + runtimeDecision);
                                showToast("Super Steady stopped: " + runtimeDecision);
                                return;
                            }
                            Long sensorTimestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
                            if (sensorTimestamp == null) {
                                finishVideoLocked(
                                        attempt, false,
                                        "Super Steady CaptureResult has no sensor timestamp");
                                return;
                            }
                            Long readout = result.get(
                                    CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                            attempt.superSteadyFrames.add(new SuperSteadyFrameTiming(
                                    attempt.superSteadyFrames.size(),
                                    result.getFrameNumber(),
                                    sensorTimestamp,
                                    readout == null ? -1L : readout,
                                    attempt.superSteadyCaptureRuntime));
                        }
                    }
                }
            }
            if (recording != null && recording.input.qualification && recording.session == session) {
                try {
                    mLogQualification.frameObserved(mLogQualification.requestedValue(request),
                            result.getFrameNumber(), result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                            result.get(CaptureResult.SENSOR_SENSITIVITY));
                } catch (IllegalStateException error) {
                    Log.e(TAG, "UNKNOWN: delivered diagnostic request shape", error);
                    synchronized (mVideoLock) {
                        finishVideoLocked(recording, false, "UNKNOWN delivered request shape");
                    }
                    return;
                }
            }
            if (session != mCaptureSession) return;
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                recordStartupRequest(CameraRequestTiming.RESULT_ENTER,
                        request, session, result.getSequenceId());
            }
            Object exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Object iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
            Object focus = result.get(CaptureResult.LENS_FOCUS_DISTANCE);
            Rational[] mTemp = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);
            if (exposure != null) mPreviewExposureTime = (long) exposure;
            if (mTextureView != null && mEisPreviewActive) {
                Long skew = result.get(CaptureResult.SENSOR_ROLLING_SHUTTER_SKEW);
                mTextureView.eisMidpoint((mPreviewExposureTime + (skew == null ? 0 : skew)) / 2);
            }
            if (iso != null) mPreviewIso = (int) iso;
            if (focus != null) mFocus = (float) focus;
            publishLiveAutoValues(result);
            mPreviewAfState = result.get(CaptureResult.CONTROL_AF_STATE);
            if (mTemp != null) mPreviewTemp = mTemp;
            mColorSpaceTransform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
            Integer state = result.get(CaptureResult.FLASH_STATE);
            mFlashed = state != null && (state == CaptureResult.FLASH_STATE_PARTIAL
                    || state == CaptureResult.FLASH_STATE_FIRED);
            mPreviewCaptureResult = result;
            mPreviewCaptureRequest = request;

            RggbChannelVector halGains = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
            ColorSpaceTransform halTransform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
            Integer halAwb = result.get(CaptureResult.CONTROL_AWB_MODE);
            Integer halColorMode = result.get(CaptureResult.COLOR_CORRECTION_MODE);
            Rational[] halNeutralPoint = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);

            /** Spawning dozens of temp arrays and strings 60 fps puts a lot of pressure on the Android GC, 
                and on weaker chips it can cause viewfinder hiccups over time.
                
            int estimatedKelvin = ColorTemperatureConverter.neutralPointToKelvin(halNeutralPoint);

            if (paramController == null || paramController.WB == 0) {
                Log.d("WB_COMPARE_DEBUG", "[AUTO AWB] Scene Estimated K=" + estimatedKelvin
                        + " | GAINS=" + halGains
                        + " | TRANSFORM=" + halTransform
                        + " | NEUTRAL_POINT=" + Arrays.toString(halNeutralPoint));
            } else {
                Log.d("WB_COMPARE_DEBUG", "[MANUAL WB Target=" + paramController.WB + "K] (HAL Measured K=" + estimatedKelvin + ")"
                        + " | GAINS=" + halGains
                        + " | TRANSFORM=" + halTransform
                        + " | NEUTRAL_POINT=" + Arrays.toString(halNeutralPoint));
            }
            */

            VendorTagUtils.resultSessionApply(result, getTunablePhysicalId());
            process(session, request, result);
            processTouchFocusResult(session, result);
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                recordStartupRequest(CameraRequestTiming.RESULT_BEFORE_SUBJECT,
                        request, session, result.getSequenceId());
            }
            try (var trace = startupRequestScope(CameraRequestTiming.SUBJECT_RESULT)) {
                processSubjectResult(session, request, result);
            }
            try { processFaceOverlay(result); } catch (RuntimeException e) { Log.w(TAG, "face overlay skipped", e); }
            admitPreviewImageResult(session, request, result);
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                recordStartupRequest(CameraRequestTiming.RESULT_AFTER_SUBJECT,
                        request, session, result.getSequenceId());
                synchronized (mVideoLock) {
                    if (isCameraResumed && startupOpenToken == openToken.get()
                            && session == mCaptureSession && request == mPreviewInputRequest
                            && mCameraDevice != null && session.getDevice() == mCameraDevice
                            && subjectTargetsQualified()) {
                        markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.REPEATING_RESULT);
                        int mask = startupPrerequisiteMask();
                        CameraMode mode = PhotonCamera.getSettings().selectedMode;
                        mTextureView.getStartupTiming().recordGuard(startupRun, mask, mState,
                                mode.ordinal());
                        if (mask == 63) {
                            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.SHUTTER_PREREQUISITES);
                        }
                        if (mode == CameraMode.VIDEO && !DiagnosticWriteScope.blocksSetup()
                                && (mLogQualification == null || !mLogQualification.ledger.active())
                                && videoStartSlotAvailable()) {
                            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.VIDEO_START_PREREQUISITES);
                        }
                    }
                }
            }
            cameraEventsListener.onPreviewCaptureCompleted(result);
            resetRecoveryAfterPreviewFrame(session, request, result);
            VideoLogQualification qualification = mLogQualification;
            if (qualification != null && qualification.ledger.active()
                    && qualification.restorationOpening && session == mCaptureSession
                    && session.getDevice() == qualification.restorationDevice
                    && openToken.get() == qualification.restorationToken
                    && !qualification.restorationFrameSeen) {
                qualification.restorationFrameSeen = true;
                runOnDiagnosticUi(() -> completeDiagnosticRestoration(
                        qualification, "ACTUAL_MATCHING_ORDINARY_PREVIEW_FRAME_AND_UI_CONTINUATION"));
            }
        }

        @Override public void onCaptureFailed(@NonNull CameraCaptureSession session,
                                              @NonNull CaptureRequest request,
                                              @NonNull CaptureFailure failure) {
            VideoAttempt recording = mVideoAttempt;
            if (recording == null || recording.input.qualification) return;
            synchronized (mVideoLock) {
                VideoAttempt attempt = videoCadenceAttemptLocked(session, request);
                if (attempt != null) {
                    attempt.cadence.failed(attempt.started && !attempt.closing);
                    Log.w(TAG, "VIDEO_CAPTURE_FAILED attempt=" + attempt.generation
                            + " frame=" + failure.getFrameNumber() + " reason=" + failure.getReason());
                    if (attempt.started && !attempt.closing && isSlowMotionInput(attempt.input)
                            && ++attempt.highSpeedCaptureFailures == HIGH_SPEED_FAILURE_LIMIT) {
                        // The HFR pipeline keeps rejecting requests: stop once with one message
                        // instead of letting error callbacks and recovery retries stream toasts.
                        boolean retry120 = attempt.input.labRequest != null
                                && attempt.input.labRequest.fps == VideoModeSupport.SLOW_MOTION_CAPTURE_FPS;
                        if (retry120) VideoModeSupport.markSlowMotion240Failed();
                        showToast(retry120
                                ? "240 fps slow motion failed; next recording uses 120 fps"
                                : "Slow motion is not supported by this camera pipeline");
                        stopRecordingFromForegroundService();
                    }
                }
            }
        }

        @Override public void onCaptureBufferLost(@NonNull CameraCaptureSession session,
                                                  @NonNull CaptureRequest request,
                                                  @NonNull Surface target, long frameNumber) {
            VideoAttempt recording = mVideoAttempt;
            if (recording == null || recording.input.qualification) return;
            synchronized (mVideoLock) {
                VideoAttempt attempt = videoCadenceAttemptLocked(session, request);
                if (attempt != null && target == attempt.recorderSurface) {
                    attempt.cadence.bufferLost(attempt.started && !attempt.closing, frameNumber);
                    Log.w(TAG, "VIDEO_BUFFER_LOST attempt=" + attempt.generation
                            + " frame=" + frameNumber);
                }
            }
        }

        @Override public void onCaptureSequenceCompleted(@NonNull CameraCaptureSession session,
                                                         int sequenceId, long frameNumber) {
            VideoLogQualification qualification = diagnosticForSession(session);
            if (qualification != null) qualification.ledger.callback(
                    () -> qualification.sequenceEnded(session, sequenceId, false));
        }

        @Override public void onCaptureSequenceAborted(@NonNull CameraCaptureSession session, int sequenceId) {
            VideoAttempt recording = mVideoAttempt;
            if (recording != null && !recording.input.qualification) {
                synchronized (mVideoLock) {
                    VideoAttempt attempt = videoCadenceOwnerLocked(session);
                    Integer repeating = mRepeatingSequenceIds.get(session);
                    if (attempt != null && repeating != null && repeating == sequenceId) {
                        attempt.cadence.repeatingAborted(attempt.started && !attempt.closing);
                    }
                }
            }
            VideoLogQualification qualification = diagnosticForSession(session);
            if (qualification != null) qualification.ledger.callback(
                    () -> qualification.sequenceEnded(session, sequenceId, true));
        }
    };
    /**
     * Creates a {@link CameraDevice.StateCallback} bound to the {@link #openToken}
     * it was issued with. Callbacks of a superseded open are ignored (apart from
     * releasing the open/close permit they hold), so a slow device can never
     * clobber the state of a newer one.
     */
    private CameraDevice.StateCallback makeStateCallback(final int token) {
        return makeStateCallback(token, null, null, null);
    }

    private CameraDevice.StateCallback makeStateCallback(final int token,
            VideoLogQualification qualification, DiagnosticDrainOwner.Obligation opening, Object identity) {
        return new CameraDevice.StateCallback() {
            private boolean openTerminal;
            private boolean terminalFailure;
            private void openingCompleted(CameraDevice device) {
                if (qualification == null || openTerminal) return;
                qualification.restorationDevice = device;
                qualification.ledger.completed(opening, DiagnosticDrainOwner.Kind.OPEN_CALLBACK, identity);
                openTerminal = true;
            }
            private synchronized boolean beginTerminalFailure() {
                if (terminalFailure) return false;
                terminalFailure = true;
                return true;
            }

            @Override
            public void onOpened(@NonNull CameraDevice cameraDevice) {
                try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                        CameraBootTiming.CAMERA_OPEN_CALLBACK, token)) {
                    openingCompleted(cameraDevice);
                    handleCameraOpened(cameraDevice, token);
                    boundary.complete();
                }
            }

            @Override
            public void onDisconnected(@NonNull CameraDevice cameraDevice) {
                if (!beginTerminalFailure()) return;
                openingCompleted(cameraDevice);
                handleCameraDisconnected(cameraDevice, token);
            }

            @Override
            public void onError(@NonNull CameraDevice cameraDevice, int error) {
                if (!beginTerminalFailure()) return;
                openingCompleted(cameraDevice);
                handleCameraError(cameraDevice, token, error);
            }

            @Override
            public void onClosed(@NonNull CameraDevice cameraDevice) {
                synchronized (mVideoLock) {
                    DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(CaptureController.this);
                    if (diagnostic != null && diagnostic.active() && diagnostic.pending(cameraDevice) != null) {
                        diagnostic.deviceClosed(cameraDevice);
                    }
                    VideoAttempt attempt = mVideoAttempt;
                    if (attempt != null && attempt.device == cameraDevice) {
                        attempt.deviceClosed = true;
                        attempt.configurationPending = false;
                        attempt.session = null;
                        finishVideoLocked(attempt, attempt.input.qualification
                                && attempt.closing && attempt.successful, "camera closed");
                    }
                    VideoLogQualification qualification = mLogQualification;
                    if (qualification != null && qualification.ledger.active()) {
                        if (mCameraDevice == cameraDevice) mCameraDevice = null;
                        if (mCaptureSession != null && mCaptureSession.getDevice() == cameraDevice) {
                            replaceCaptureSession(null);
                        }
                        if (cameraDevice == qualification.device) diagnosticDeviceDrained(qualification);
                        else if (!isCameraResumed || qualification.ledger.retired()) {
                            completeDiagnosticRestoration(qualification, "ACTUAL_PAUSED_RESTORATION_DEVICE_DRAIN");
                        } else {
                            Log.e(TAG, "UNKNOWN: restoring device closed without successful preview handoff");
                        }
                    }
                }
            }
        };
    }

    private void handleCameraOpened(@NonNull CameraDevice cameraDevice, int token) {
        mCameraOpenCloseLock.release();
        if (token != openToken.get() || !isCameraResumed) {
            // The app was backgrounded (or the open was superseded) while this
            // open was in flight; a hidden/stale open must not hold the device.
            Log.d(TAG, "onOpened(): stale or backgrounded open, closing device");
            registerDiagnosticDeviceClose(cameraDevice);
            cameraDevice.close();
            return;
        }
        mCameraOpening.set(false);
        // A newer lens was queued while this open was in flight: drop this
        // device without building a preview session and switch right away.
        LensSwitchScheduler.Request superseding = lensSwitchScheduler.pollSuperseding();
        if (superseding != null) {
            Log.d(TAG, "onOpened(): superseded by " + superseding.cameraId + ", reopening");
            cameraDevice.close();
            runOnMain(() -> runLensSwitchCycle(superseding));
            return;
        }
        mCameraDevice = cameraDevice;
        if (token == startupOpenToken) {
            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.OPENED);
        }
        mImageSaver = new ImageSaver(cameraEventsListener);
        createCameraPreviewSession(false);
    }

    private void handleCameraDisconnected(@NonNull CameraDevice cameraDevice, int token) {
        cancelSavedModeRecallOnSessionFailure("camera disconnected");
        mCameraOpenCloseLock.release();
        registerDiagnosticDeviceClose(cameraDevice);
        cameraDevice.close();
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic != null && diagnostic.active()) {
            diagnostic.beginRestoration(VideoQualificationContext.Reason.ABORT);
            unwindVideoRecording("UNKNOWN diagnostic camera disconnected");
            mCameraOpening.set(false);
            if (mCameraDevice == cameraDevice) mCameraDevice = null;
            showToast("Diagnostic camera disconnected; waiting for actual cleanup");
            return;
        }
        if (token != openToken.get()) return;
        retireRawCapture();
        failVideoForCameraDevice(cameraDevice, token, "camera disconnected");
        abortPendingNightCapture("Night camera disconnected");
        mCameraOpening.set(false);
        if (mCameraDevice == cameraDevice) mCameraDevice = null;
        if (recoverPreviewToSafeCamera(
                cameraDevice.getId(), "camera disconnected")) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe camera disconnected; no retry admitted");
            return;
        }
        if (!isCameraResumed) return;
        if (lensSwitchScheduler.isActive()) {
            // The device dropped while a lens-switch cycle owned it: fail the
            // cycle so it retries instead of leaving the pipeline active
            // forever with no session.
            Log.w(TAG, "onDisconnected(): in-flight lens switch dropped, retrying");
            handleOpenFailure(token);
        } else {
            Log.w(TAG, "onDisconnected(): camera device dropped, scheduling recovery");
            scheduleCameraRecovery();
        }
    }

    private void handleCameraError(@NonNull CameraDevice cameraDevice, int token, int error) {
        cancelSavedModeRecallOnSessionFailure("camera error " + error);
        mCameraOpenCloseLock.release();
        registerDiagnosticDeviceClose(cameraDevice);
        cameraDevice.close();
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic != null && diagnostic.active()) {
            diagnostic.beginRestoration(VideoQualificationContext.Reason.ABORT);
            unwindVideoRecording("UNKNOWN diagnostic camera error " + error);
            mCameraOpening.set(false);
            if (mCameraDevice == cameraDevice) mCameraDevice = null;
            showToast("Diagnostic camera error; waiting for actual cleanup");
            return;
        }
        if (token != openToken.get()) return;
        retireRawCapture();
        abortPendingNightCapture("Night camera error: " + error);
        mCameraOpening.set(false);
        if (mCameraDevice == cameraDevice) mCameraDevice = null;
        Log.e(TAG, "onError(): cameraDevice = [" + cameraDevice + "], error = [" + error + "]");
        if (recoverPreviewToSafeCamera(
                cameraDevice.getId(), "camera error " + error)) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe camera error=" + error + "; no retry admitted");
            return;
        }
        if (!isCameraResumed) return;
        // A device error while recording must not leave the UI stuck in a
        // recording state; unwind the recorder before recovering.
        boolean slowMotionFault;
        synchronized (mVideoLock) {
            VideoAttempt failing = mVideoAttempt;
            slowMotionFault = failing != null && failing.device == cameraDevice
                    && isSlowMotionInput(failing.input);
            if (slowMotionFault && failing.input.labRequest != null
                    && failing.input.labRequest.fps == VideoModeSupport.SLOW_MOTION_CAPTURE_FPS) {
                VideoModeSupport.markSlowMotion240Failed();
                showToast("240 fps slow motion failed; next recording uses 120 fps");
            }
        }
        failVideoForCameraDevice(cameraDevice, token, "camera error " + error);
        boolean deviceVanished = error == CameraDevice.StateCallback.ERROR_CAMERA_DEVICE
                || error == CameraDevice.StateCallback.ERROR_CAMERA_SERVICE;
        // A slow-motion HFR pipeline fault is not a provider crash: the main camera still
        // supports RAW, so Photo/Night must not be left on the RAW-less JPEG path.
        if (deviceVanished && !slowMotionFault) {
            activateSafePreviewWithoutRaw();
            lensSwitchScheduler.cancel();
        }
        if (lensSwitchScheduler.isActive()) {
            // The failure belongs to an in-flight lens-switch open: retry it.
            handleOpenFailure(token);
        } else {
            // The active preview device failed; reopen it with backoff.
            scheduleCameraRecovery(error);
        }
    }

    private void unwindVideoRecording(String reason) {
        synchronized (mVideoLock) {
            if (mVideoAttempt != null) finishVideoLocked(mVideoAttempt, false, reason);
        }
    }

    /** A camera fault during an accepted unverified Lab recording puts the earlier settings back. */
    private void restoreLabRollback() {
        try {
            android.content.SharedPreferences store = PhotonCamera.getAppContext().getSharedPreferences(
                    com.particlesdevs.photoncamera.settings.LabRollback.FILE, Context.MODE_PRIVATE);
            if (PreferenceKeys.isVideoLab() && com.particlesdevs.photoncamera.settings.LabRollback.restore(
                    PhotonCamera.getSettingsManagerStatic().getDefaultPreferences(), store)) {
                PhotonCamera.getSettings().loadCache();
                PhotonCamera.showToast("Lab combination failed: previous video settings restored");
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Lab rollback failed", e);
        }
    }

    private void failVideoForCameraDevice(CameraDevice device, int token, String reason) {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            if (attempt == null || attempt.closing || attempt.device != device
                    || attempt.openToken != token || attempt.generation != mVideoGeneration.get()) return;
            attempt.fallingBack = (attempt.startedMs == 0
                    || SystemClock.elapsedRealtime() - attempt.startedMs < EARLY_CAMERA_FAULT_MS)
                    && scheduleVideoFallback(attempt.wanted, reason);
            finishVideoLocked(attempt, false, reason);
            if (attempt.fallingBack) return;
            PhotonCamera.showToast(R.string.video_camera_stopped);
            restoreLabRollback();
        }
    }

    /** Generation of the live recording attempt, or 0 when none is recording. */
    public int activeVideoGeneration() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && mIsRecordingVideo && !attempt.closing ? attempt.generation : 0;
        }
    }

    /** Stops the recording only if it is still the attempt with this generation; never a blind toggle. */
    public boolean stopVideoIfGeneration(int generation) {
        synchronized (mVideoLock) {
            if (generation == 0 || activeVideoGeneration() != generation) return false;
            cancelLogicalZoom();
            stopRecordingVideo();
            return true;
        }
    }

    public boolean hasOwnedVideoAttempt() {
        synchronized (mVideoLock) {
            return mVideoAttempt != null || DiagnosticWriteScope.blocksSetup();
        }
    }

    public boolean hasPendingScreenOffForegroundOwner() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && attempt.input.screenOffRecordOnly
                    && !attempt.cleanupFailed;
        }
    }

    public boolean deferDiagnosticTeardown(Runnable teardown) {
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic == null || !diagnostic.active()) return false;
        diagnostic.retire(done -> {
            if (!mMainHandler.post(() -> {
                try {
                    diagnostic.callback(teardown);
                    done.run();
                } catch (RuntimeException error) {
                    Log.e(TAG, "UNKNOWN: retiring cleanup failed; diagnostic owner retained", error);
                    showToast("Diagnostic cleanup is still pending");
                }
            })) {
                throw new IllegalStateException("UNKNOWN: retiring teardown task was not accepted");
            }
        });
        return true;
    }

    public long diagnosticRemainingNanos() {
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        return diagnostic == null ? 0L : diagnostic.remainingNanos();
    }

    private void runOnDiagnosticUi(Runnable task) {
        DiagnosticWriteScope.submit(activity::runOnUiThread, task);
    }

    private VideoLogQualification diagnosticForSession(CameraCaptureSession session) {
        synchronized (mVideoLock) { return mRetiringLogSessions.get(session); }
    }

    private static java.util.concurrent.Executor handlerExecutor(Handler handler) {
        return task -> {
            if (handler == null || !handler.post(task)) {
                throw new IllegalStateException("UNKNOWN: callback handler rejected submission");
            }
        };
    }

    public boolean isDiagnosticActivityOwner(android.app.Activity owner) {
        return activity == owner;
    }

    public void dumpLogQualification(java.io.PrintWriter writer, String command) {
        if (!com.particlesdevs.photoncamera.BuildConfig.DEBUG
                || !"manualPhoto".equals(com.particlesdevs.photoncamera.BuildConfig.BUILD_TYPE)) {
            writer.println("UNKNOWN: diagnostic requires DEBUG/manualPhoto");
            return;
        }
        if ("inspect-descriptor".equals(command)) {
            inspectLogDescriptor(writer);
            return;
        }
        if ("status".equals(command)) {
            VideoLogQualification current = mLogQualification;
            writer.println(current == null ? "UNARMED effect=UNKNOWN"
                    : "phase=" + current.ledger.context().phase()
                            + " pending=" + current.ledger.pendingCount() + " effect=UNKNOWN");
            if (current != null && current.ledger.active() && current.ledger.remainingNanos() == 0) {
                writer.println("UNKNOWN: diagnostic deadline exhausted; no drain or release inferred");
            }
            return;
        }
        if ("stop".equals(command)) {
            if (mLogQualification == null || !mLogQualification.ledger.active()) {
                writer.println("UNKNOWN: no diagnostic owner");
            } else {
                VideoEnd();
                writer.println("STOP_REQUESTED effect=UNKNOWN");
            }
            return;
        }
        if (!"arm-next-video2".equals(command)) {
            writer.println("UNKNOWN: unsupported diagnostic command");
            return;
        }
        synchronized (mVideoLock) {
            try {
                Integer sequence = requireQuietOrdinaryVideo2(false);
                VideoQualificationContext.OriginalState staged = diagnosticMemoryState();
                VideoLogQualification qualification = new VideoLogQualification(this, mCameraDevice,
                        openToken.get(), staged, mCameraManager.getCameraCharacteristics(mCameraDevice.getId()),
                        message -> Log.w(TAG, "VIDEO_LOG_QUALIFICATION " + message));
                mLogQualification = qualification;
                final int originalVideoBitrate = mVideoBitrateBps, originalAudioBitrate = mAudioBitrateBps,
                        originalAudioSource = mAudioSourceUsed, originalFrameRate = mVideoFrameRate;
                final Size originalVideoSize = mVideoSize;
                final boolean originalHighSpeed = mHighSpeedRecording;
                final Range<Integer> originalHighSpeedRange = mHighSpeedFpsRange;
                qualification.restoreInputMemory = () -> {
                    mVideoBitrateBps = originalVideoBitrate;
                    mAudioBitrateBps = originalAudioBitrate;
                    mAudioSourceUsed = originalAudioSource;
                    mVideoFrameRate = originalFrameRate;
                    mVideoSize = originalVideoSize;
                    mHighSpeedRecording = originalHighSpeed;
                    mHighSpeedFpsRange = originalHighSpeedRange;
                };
                if (surface != null) qualification.ledger.expect(
                        DiagnosticDrainOwner.Kind.SURFACE_RELEASE, surface, null);
                qualification.ledger.expect(DiagnosticDrainOwner.Kind.SESSION_CLOSE,
                        mCaptureSession, mCameraDevice);
                VideoLogQualification.Sequence oldSequence =
                        qualification.beforeSequence(mCaptureSession, mCameraDevice);
                qualification.sequenceReturned(oldSequence, sequence);
                mRetiringLogSessions.put(mCaptureSession, qualification);
                mLogQualification = qualification;
                writer.println("ARMED one_next_ordinary_VIDEO2_attempt supplied_count=1 requested=2"
                        + " cardinality=UNKNOWN_ABSENT_DEFAULT effect=UNKNOWN");
            } catch (CameraAccessException | IllegalStateException error) {
                Log.e(TAG, "UNKNOWN: diagnostic arm rejected", error);
                writer.println("UNKNOWN: arm rejected: " + error.getMessage());
            }
        }
    }

    private Integer requireQuietOrdinaryVideo2(boolean readOnlyInspection) {
        if (diagnosticApiLevel() < Build.VERSION_CODES.P || mLogQualification != null
                || !isVideoMode() || !isCameraResumed || mVideoAttempt != null
                || mCameraDevice == null || mCaptureSession == null
                || mCameraOpening.get() || lensSwitchScheduler.isActive()
                || mState != STATE_PREVIEW || isProcessing
                || !"2".equals(mCameraDevice.getId()) || !"2".equals(logicalID)
                || !"2".equals(physicalID) || !"2".equals(PreferenceKeys.getCameraID())
                || (readOnlyInspection ? !hasReadOnlyRegularVideoPreferences() : resolveVideoSessionType() != 0)) {
            throw new IllegalStateException("UNKNOWN: quiet parent-staged ordinary regular VIDEO2 required");
        }
        Integer sequence = mRepeatingSequenceIds.get(mCaptureSession);
        if (sequence == null) throw new IllegalStateException("UNKNOWN: actual preview sequence id absent");
        for (Future<?> task : taskResults) {
            if (!task.isDone()) throw new IllegalStateException("UNKNOWN: pre-existing producer not drained");
        }
        return sequence;
    }

    private boolean hasReadOnlyRegularVideoPreferences() {
        com.particlesdevs.photoncamera.settings.SettingsManager manager =
                PhotonCamera.getSettingsManagerStatic();
        if (manager == null || manager.getDefaultPreferences() == null) return false;
        Map<String, ?> values = manager.getDefaultPreferences().getAll();
        String hdr = diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_HDR);
        String lab = diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_LAB);
        String sdr = diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_SDR_SESSION_TYPE);
        if (hdr == null || lab == null || sdr == null || hdr.isEmpty() || lab.isEmpty() || sdr.isEmpty()
                || hdr.equals(lab) || hdr.equals(sdr) || lab.equals(sdr)) return false;
        return values != null && VideoLogQualification.permitsReadOnlyRegularContext(
                values.get(hdr), values.get(lab), values.get(sdr));
    }

    int diagnosticApiLevel() {
        return Build.VERSION.SDK_INT;
    }

    String diagnosticPreferenceName(PreferenceKeys.Key key) {
        return key.mValue;
    }

    private void inspectLogDescriptor(java.io.PrintWriter writer) {
        synchronized (mVideoLock) {
            final CameraDevice device;
            final CameraCaptureSession session;
            final int token;
            try {
                requireQuietOrdinaryVideo2(true);
                if (PhotonCamera.getCaptureController() != this || !DiagnosticWriteScope.isOrdinaryIdle()
                        || mIsRecordingVideo || mVideoRecorderSurface != null
                        || mCaptureSession.getDevice() != mCameraDevice) {
                    writer.println("DESCRIPTOR_INSPECTION_REJECTED reason=QUIET_VIDEO2_REQUIRED effect=UNKNOWN");
                    return;
                }
                device = mCameraDevice;
                session = mCaptureSession;
                token = openToken.get();
            } catch (RuntimeException error) {
                writer.println("DESCRIPTOR_INSPECTION_REJECTED reason=QUIET_VIDEO2_REQUIRED effect=UNKNOWN");
                return;
            }
            try {
                CameraCharacteristics current = mCameraManager.getCameraCharacteristics(device.getId());
                VideoLogQualification.inspectReturnedKey(current);
            } catch (CameraAccessException error) {
                writer.println("DESCRIPTOR_INSPECTION_UNKNOWN reason=CHARACTERISTICS_ACCESS effect=UNKNOWN");
                return;
            } catch (VideoLogQualification.DescriptorFailure error) {
                writer.println("DESCRIPTOR_INSPECTION_UNKNOWN reason=" + error.boundary.name()
                        + "_" + error.step.name() + " effect=UNKNOWN");
                return;
            } catch (RuntimeException | LinkageError error) {
                writer.println("DESCRIPTOR_INSPECTION_UNKNOWN reason=DESCRIPTOR_ACCESS_OR_SHAPE effect=UNKNOWN");
                return;
            }
            try {
                requireQuietOrdinaryVideo2(true);
                if (device != mCameraDevice || session != mCaptureSession || token != openToken.get()
                        || PhotonCamera.getCaptureController() != this || !DiagnosticWriteScope.isOrdinaryIdle()
                        || mIsRecordingVideo || mVideoRecorderSurface != null || session.getDevice() != device) {
                    writer.println("DESCRIPTOR_INSPECTION_REJECTED reason=LIFECYCLE_CHANGED effect=UNKNOWN");
                    return;
                }
            } catch (RuntimeException error) {
                writer.println("DESCRIPTOR_INSPECTION_REJECTED reason=LIFECYCLE_CHANGED effect=UNKNOWN");
                return;
            }
            writer.println("DESCRIPTOR_INSPECTION_PASS declared=[I vendor_id=-7904541554371515455"
                    + " tag_unsigned=2165899749 native=TYPE_INT32 request_member=true session_member=true"
                    + " cardinality=UNKNOWN effect=UNKNOWN");
        }
    }

    private VideoQualificationContext.OriginalState diagnosticMemoryState() {
        return new VideoQualificationContext.OriginalState(PhotonCamera.getSettings().selectedMode,
                PreferenceKeys.getCameraID(), logicalID, physicalID, sessionType);
    }

    private void diagnosticDeviceDrained(VideoLogQualification qualification) {
        if (!qualification.ledger.deviceWasClosed(qualification.device) || mVideoAttempt != null
                || qualification.restorationScheduled) return;
        qualification.restorationScheduled = true;
        runOnDiagnosticUi(() -> {
            if (surface != null) {
                DiagnosticDrainOwner.Obligation ticket = qualification.ledger.pending(surface);
                if (ticket != null && ticket.kind == DiagnosticDrainOwner.Kind.SURFACE_RELEASE) {
                    surface.release();
                    releaseIdlePreviewExtras(surface);
                    qualification.ledger.completed(ticket, ticket.kind, surface);
                    surface = null;
                }
            }
            qualification.restoreInputMemory.run();
            if (!isCameraResumed || qualification.ledger.retired()) {
                completeDiagnosticRestoration(qualification, "ACTUAL_PAUSED_DEVICE_DRAIN");
                return;
            }
            if (!"2".equals(PreferenceKeys.getCameraID()) || !isVideoMode()) {
                Log.e(TAG, "UNKNOWN: staged memory changed during diagnostic ownership");
                return;
            }
            qualification.restorationOpening = true;
            qualification.restorationToken = openToken.incrementAndGet();
            openCameraDevice(qualification.restorationToken, PreferenceKeys.getCameraID(), false);
        });
    }

    private void completeDiagnosticRestoration(VideoLogQualification qualification, String witness) {
        if (!qualification.ledger.active() || qualification.ledger.submissionsSealed()) return;
        if (mVideoAttempt != null || !qualification.ledger.deviceWasClosed(qualification.device)) {
            Log.e(TAG, "UNKNOWN: restoration requested before owning recording/device cleanup");
            return;
        }
        if (isCameraResumed && !qualification.ledger.retired() && (!qualification.restorationFrameSeen
                || mCameraDevice != qualification.restorationDevice || mCaptureSession == null
                || mCaptureSession.getDevice() != qualification.restorationDevice)) {
            Log.e(TAG, "UNKNOWN: matching ordinary restoration preview witness absent");
            return;
        }
        qualification.restoreInputMemory.run();
        if (surface != null) {
            DiagnosticDrainOwner.Obligation handoff = qualification.ledger.pending(surface);
            if (handoff != null && handoff.kind == DiagnosticDrainOwner.Kind.ORDINARY_SURFACE_HANDOFF) {
                qualification.ledger.completed(handoff, handoff.kind, surface);
            }
        }
        qualification.ledger.beginRestoration(VideoQualificationContext.Reason.STOP);
        qualification.ledger.restorationComplete(diagnosticMemoryState());
        qualification.ledger.completed(qualification.restoration,
                DiagnosticDrainOwner.Kind.RESTORATION, qualification.restorationIdentity);
        qualification.ledger.sealProducers();
        Log.w(TAG, "VIDEO_LOG_QUALIFICATION RESTORE witness=" + witness + " effect=UNKNOWN");
    }

    /** A logical session names a lens "logical#physical"; saved modes store the physical id. */
    static boolean isSameLens(String savedId, String cameraId) {
        return savedId != null && cameraId != null
                && (cameraId.equals(savedId) || cameraId.endsWith("#" + savedId));
    }

    public boolean allowCameraChange(String cameraId) {
        synchronized (mVideoLock) {
            if (rejectProviderUnavailableCamera(cameraId)) return false;
            if (savedModeRecall != null
                    && !isSameLens(savedModeRecall.cameraId, cameraId)) {
                cancelSavedModeRecallLocked(savedModeRecall.ticket,
                        "different camera intent");
                Log.w(TAG, "Saved mode recall cancelled by a new camera selection " + cameraId);
                return false;
            }
            if (hasIntervalCapture()) {
                showToast(PhotonCamera.getStringStatic(R.string.interval_capture_busy));
                return false;
            }
            if (RawCaptureOwner.busy()) {
                showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_busy));
                return false;
            }
            if (DiagnosticWriteScope.blocksSetup()) {
                Log.w(TAG, "UNKNOWN: competing camera setup rejected while diagnostic owner drains");
                showToast("Diagnostic cleanup is still pending; camera retained");
                return false;
            }
            if (mVideoAttempt != null) {
                showToast("Stop recording and wait for cleanup before changing lens or camera");
                return false;
            }
            if (panoramaCapture != null || panoramaRendering != null) {
                showToast("Finish or cancel the panorama before changing lens");
                return false;
            }
            if (superSteadyRender != null) {
                showToast("Wait for Super Steady rendering or cancel it before changing lens");
                return false;
            }
            if (cameraId == null || cameraId.isEmpty()) {
                showToast("Camera target is unavailable; current lens retained");
                return false;
            }
            if (rejectDepthOnlyCamera(cameraId)) return false;
            return true;
        }
    }

    private boolean rejectDepthOnlyCamera(String cameraId) {
        String[] memberId = LogicalCameraResolver.splitMemberId(cameraId);
        boolean depthOnly;
        if (memberId == null) {
            depthOnly = mCameraManager2.isDepthOnlyCamera(cameraId);
        } else {
            depthOnly = mCameraManager2.isDepthOnlyCamera(memberId[0]);
            LogicalCameraResolver.Member member = LogicalCameraResolver.findMember(
                    getEffectiveLogicalMembers(), cameraId);
            if (member != null && !member.synthetic) {
                depthOnly |= mCameraManager2.isDepthOnlyCamera(member.physicalId);
            }
        }
        if (!depthOnly) return false;
        Log.w(TAG, "Depth-only camera selection rejected before photo/video setup: " + cameraId);
        showToast(PhotonCamera.getStringStatic(R.string.depth_only_camera_unavailable));
        return true;
    }

    private boolean ownsVideoLocked(VideoAttempt attempt) {
        return mVideoAttempt == attempt && !attempt.closing
                && mVideoGeneration.get() == attempt.generation
                && attempt.openToken == openToken.get() && mCameraDevice == attempt.device
                && isVideoMode();
    }

    private void onVideoSessionClosed(VideoAttempt attempt, CameraCaptureSession closed) {
        synchronized (mVideoLock) {
            if (mVideoAttempt == attempt && attempt.session == closed) {
                Log.d(TAG, "owned video session.onClosed received");
                attempt.session = null;
                if (mCaptureSession == closed) replaceCaptureSession(null);
                finishVideoLocked(attempt, attempt.closing && attempt.successful,
                        "owned session closed");
            }
        }
        acknowledgeDiagnosticSessionClosed(closed);
    }

    private void onVideoConfigureFailed(VideoAttempt attempt, CameraCaptureSession failed) {
        synchronized (mVideoLock) {
            DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
            if (diagnostic != null && diagnostic.active()
                    && mVideoAttempt == attempt && failed.getDevice() == attempt.device) {
                diagnostic.beginRestoration(VideoQualificationContext.Reason.ABORT);
                registerDiagnosticSessionClose(failed);
                diagnostic.failedConfigurationSession(failed);
                attempt.session = failed;
                attempt.configurationPending = false;
                registerDiagnosticDeviceClose(attempt.device);
                // AOSP failed configurations need not emit session.onClosed.
                // Only the real owning-device acknowledgement may retire that lease.
                attempt.device.close();
                finishVideoLocked(attempt, false, "UNKNOWN diagnostic configuration failure");
                showToast("Diagnostic configuration failed; awaiting actual device cleanup");
                return;
            }
            if (mVideoAttempt != attempt || failed.getDevice() != attempt.device) {
                try {
                    failed.close();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Stale failed video session could not close", e);
                    showToast("Stale video session cleanup failed");
                }
                return;
            }
            attempt.session = failed;
            attempt.configurationPending = false;
            if (attempt.closing) {
                try {
                    failed.close();
                } catch (RuntimeException e) {
                    Log.e(TAG, "Cancelled video configuration close failed; retaining ownership", e);
                    showToast("Video cleanup is still pending");
                }
                return;
            }
            attempt.configureFailed = true;
            finishVideoLocked(attempt, false, "record session rejected");
            if (!attempt.fallingBack) showToast(usesPrivateVideoOutput(attempt.input)
                    ? "Video output was rejected; private temporary cleanup started"
                    : "Video output with current preview/settings was rejected; output retained");
        }
    }

    /** These calls hang with a hung camera service, so finalization must not wait on them for long. */
    private void closeVideoSession(CameraCaptureSession session) {
        FutureTask<Void> close = new FutureTask<>(() -> {
            try {
                session.stopRepeating();
                Log.d(TAG, "video stopRepeating returned");
            } catch (CameraAccessException | IllegalStateException e) {
                Log.w(TAG, "Video stopRepeating failed; closing owned session", e);
            }
            try {
                session.close();
                Log.d(TAG, "video session.close returned; awaiting actual close callback");
            } catch (RuntimeException e) {
                Log.e(TAG, "Owned video session close failed; awaiting device closure", e);
                showToast("Video session cleanup failed");
            }
        }, null);
        new Thread(close, "VideoSessionClose").start();
        try {
            close.get(1, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            Log.e(TAG, "Camera is not responding to stop");
        } catch (ExecutionException e) {
            Log.e(TAG, "Video session close failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final ScheduledExecutorService CLOSE_DEADLINE =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "VideoCloseDeadline");
                thread.setDaemon(true);
                return thread;
            });
    private long mCloseDeadlineMs = 3000;
    /** A session that never configured need not report its close; the camera itself is fine. */
    private static final long FAILED_SESSION_CLOSE_MS = 300;

    private void armCloseDeadline(VideoAttempt attempt) {
        CLOSE_DEADLINE.schedule(() -> finishWithoutCloseCallback(attempt),
                attempt.configureFailed ? Math.min(FAILED_SESSION_CLOSE_MS, mCloseDeadlineMs) : mCloseDeadlineMs,
                TimeUnit.MILLISECONDS);
    }

    /** Stops the recorder when the camera has not reported its session closed, then resets it. */
    private void finishWithoutCloseCallback(VideoAttempt attempt) {
        CameraDevice wedged;
        synchronized (mVideoLock) {
            if (mVideoAttempt != attempt || attempt.cleanupFailed
                    || (attempt.session == null && !attempt.configurationPending)) return;
            Log.e(TAG, "Camera did not confirm close; finalizing the recording without it");
            if (attempt.session != null && mCaptureSession == attempt.session) replaceCaptureSession(null);
            attempt.session = null;
            attempt.configurationPending = false;
            if (attempt.configureFailed) {
                finishVideoLocked(attempt, false, "failed session closed");
                return;
            }
            attempt.deviceClosed = true;
            wedged = attempt.device;
            finishVideoLocked(attempt, attempt.successful, "close deadline");
        }
        // The file is finished; closing a hung camera may block and no longer matters to it.
        try {
            wedged.close();
        } catch (RuntimeException e) {
            Log.e(TAG, "Unresponsive camera close failed", e);
        }
        if (isCameraResumed) restartCamera();
    }

    private void discardPrivateVideoTemporary(VideoAttempt attempt) {
        if (attempt == null || !usesPrivateVideoOutput(attempt.input) || attempt.output == null)
            return;
        Path temporary = attempt.output.toPath();
        if (attempt.output.length() > 0) {
            try {
                if (attempt.publicationDestination == null) throw new IOException("No destination");
                SharedMediaOutput.publish(temporary, attempt.publicationDestination);
                attempt.output = attempt.publicationDestination.toFile();
                showToast("Recording did not finish cleanly; the partial file was kept");
            } catch (IOException error) {
                Log.e(TAG, "Keeping unpublished recording " + temporary, error);
                showToast("Recording did not finish cleanly; the file is kept in app storage");
            }
            return;
        }
        IOException failure = null;
        try {
            SharedMediaOutput.deleteIfOwned(temporary);
        } catch (IOException error) {
            failure = error;
        }
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        if (Files.exists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            attempt.cleanupFailed = true;
            if (failure != null)
                Log.e(TAG, "Private video temporary cleanup is incomplete", failure);
            else
                Log.e(TAG, "Private video temporary cleanup is incomplete");
            showToast("Video recording cleanup is still pending");
        }
    }

    private boolean appendSlowMotionMetadata(VideoAttempt attempt) {
        if (attempt == null || !isSlowMotionInput(attempt.input)
                || attempt.input.labRequest == null || attempt.output == null
                || attempt.slowMotionCadence == null) {
            Log.e(TAG, "Slow-motion output timing evidence is incomplete");
            return false;
        }
        try {
            SlowMotionMp4Metadata.append(
                    attempt.output.toPath(),
                    attempt.input.labRequest,
                    attempt.input.highSpeedFps != null
                            ? "CAMERA2_CONSTRAINED_HIGH_SPEED"
                            : "CAMERA2_REGULAR_SESSION",
                    attempt.slowMotionCadence);
            return true;
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Slow-motion MP4 timing metadata failed", error);
            return false;
        }
    }

    private void finishVideoLocked(VideoAttempt attempt, boolean success, String reason) {
        if (mVideoAttempt != attempt || attempt.cleanupFailed) return;
        if (!attempt.closing) {
            Log.w(TAG, "Finishing video attempt " + attempt.generation + ": " + reason);
            attempt.closing = true;
            if (!success && !attempt.fallingBack && VIDEO_START_FAILURES.contains(reason))
                attempt.fallingBack = scheduleVideoFallback(attempt.wanted, reason);
            if (attempt.startedMs != 0 && !attempt.fallingBack && ("camera paused".equals(reason)
                    || "camera resources replaced".equals(reason) || "camera unavailable".equals(reason)
                    || "record request failed".equals(reason)))
                showToast("Recording stopped: " + reason);
            if (attempt.startedMs != 0) attempt.elapsedMs = SystemClock.elapsedRealtime() - attempt.startedMs;
            attempt.successful = success;
            if (success) {
                com.particlesdevs.photoncamera.settings.LabRollback.clear(
                        PhotonCamera.getAppContext().getSharedPreferences(
                                com.particlesdevs.photoncamera.settings.LabRollback.FILE, Context.MODE_PRIVATE));
            }
            mVideoGeneration.incrementAndGet();
            mIsRecordingVideo = false;
            mHighSpeedRecording = false;
            mHighSpeedFpsRange = null;
            stopVideoRecTicker();
            if (!attempt.input.qualification) armCloseDeadline(attempt);
            runOnDiagnosticUi(() -> {
                if (mVideoAttempt == attempt || mVideoAttempt == null) {
                    cameraEventsListener.onVideoRecordingStopped();
                }
            });
            if (attempt.session != null) {
                registerDiagnosticSessionClose(attempt.session);
                closeVideoSession(attempt.session);
            }
        } else if (!success) {
            attempt.successful = false;
        }
        if (attempt.input.qualification && !attempt.deviceClosed) {
            registerDiagnosticDeviceClose(attempt.device);
            attempt.device.close();
            return;
        }
        if (attempt.session != null || attempt.configurationPending) return;
        if (attempt.input.superSteady && attempt.superSteadyMotion == null) {
            Gyro gyro = PhotonCamera.getGyro();
            attempt.superSteadyMotion = gyro == null
                    ? null : gyro.stopSuperSteadyMotionCapture();
        }
        if (attempt.input.superSteady) logSuperSteadyCaptureEvidence(attempt);
        VideoLogQualification qualification = attempt.input.qualification ? mLogQualification : null;
        if (qualification != null && qualification.sequencesPending()
                && !qualification.ledger.deviceWasClosed(attempt.device)) {
            registerDiagnosticDeviceClose(attempt.device);
            attempt.device.close();
            return;
        }
        boolean finalized = false;
        boolean mediaFinalized = false;
        boolean stopFailed = false;
        try {
            stopSuperSteadyEis(attempt);
            stopAutoFrame(attempt);
            if (attempt.started && !attempt.stopAttempted) {
                attempt.stopAttempted = true;
                Object ticket = new Object();
                if (attempt.startedMs != 0) com.particlesdevs.photoncamera.util.UserMessages.videoFinalizing(ticket, true);
                try {
                    if (attempt.apvRecorder != null) attempt.apvRecorder.stop();
                    else attempt.recorder.stop();
                } finally {
                    if (attempt.startedMs != 0) com.particlesdevs.photoncamera.util.UserMessages.videoFinalizing(ticket, false);
                }
                mediaFinalized = true;
                finalized = attempt.successful;
                Log.d(TAG, "video recorder.stop returned");
                if (qualification != null) Log.w(TAG, "VIDEO_LOG_QUALIFICATION STOP returned=true"
                        + " accepted_frame_count=" + qualification.observedFrames()
                        + " finalized_request=" + finalized + " decodable_clip=UNKNOWN effect=UNKNOWN");
            }
        } catch (RuntimeException e) {
            if (com.particlesdevs.photoncamera.processing.encoder.PlayableMovie.check(attempt.output)) {
                mediaFinalized = true;
                finalized = attempt.successful;
                Log.w(TAG, "video recorder.stop failed but the file is complete", e);
            } else {
                stopFailed = true;
                Log.e(TAG, "Video finalization failed; retaining owned media for cleanup", e);
                if (qualification != null) Log.e(TAG, "VIDEO_LOG_QUALIFICATION STOP UNKNOWN effect=UNKNOWN", e);
                String why = e.getMessage() != null && e.getMessage().contains("-1007")
                        ? " (no valid frames: recording too short or camera stalled)" : "";
                showToast((isSlowMotionInput(attempt.input)
                        ? "Slow motion finalization failed"
                        : "Video finalization failed; check the retained file before recording again") + why);
            }
        }
        boolean warnCadence = finalized && !attempt.input.qualification
                && attempt.input.highSpeedFps == null && attempt.cadence.hasSignificantCadenceLoss();
        if (!attempt.input.qualification) {
            if (isSlowMotionInput(attempt.input))
                attempt.slowMotionCadence = attempt.cadence.slowMotionEvidence();
            Log.w(TAG, (attempt.input.lab ? "VIDEO_LAB_CADENCE" : "VIDEO_CADENCE")
                    + " attempt=" + attempt.generation
                    + " open_token=" + attempt.openToken
                    + " callback_domain=" + (attempt.input.highSpeedFps == null
                            ? "CAMERA2_CAPTURE_RESULTS" : attempt.cadence.callbackDomain())
                    + " " + attempt.cadence.finish(finalized));
        }
        try {
            DiagnosticDrainOwner.Obligation recorderRelease = registerDiagnosticRelease(
                    DiagnosticDrainOwner.Kind.RECORDER_RELEASE, attempt.recorder);
            if (attempt.apvRecorder != null) attempt.apvRecorder.release();
            attempt.recorder.release();
            acknowledgeDiagnosticRelease(recorderRelease, attempt.recorder);
            Log.d(TAG, "owned video recorder.release returned");
        } catch (RuntimeException e) {
            Log.e(TAG, "Owned video recorder release failed", e);
            attempt.cleanupFailed = true;
            discardPrivateVideoTemporary(attempt);
            showToast("Video recorder cleanup failed");
            return;
        }
        if (attempt.recorderSurface != null) {
            try {
                DiagnosticDrainOwner.Obligation surfaceRelease = registerDiagnosticRelease(
                        DiagnosticDrainOwner.Kind.SURFACE_RELEASE, attempt.recorderSurface);
                attempt.recorderSurface.release();
                acknowledgeDiagnosticRelease(surfaceRelease, attempt.recorderSurface);
            } catch (RuntimeException e) {
                attempt.cleanupFailed = true;
                Log.e(TAG, "Owned video Surface release failed", e);
                discardPrivateVideoTemporary(attempt);
                showToast("Video Surface cleanup failed");
                return;
            }

            attempt.recorderSurface = null;
        }
        if (finalized && !attempt.input.lab && attempt.hdrActive && "full".equalsIgnoreCase(attempt.input.colorRange)
                && attempt.output != null && attempt.output.length() > 0) {
            try {
                Log.d(TAG, "video color range: "
                        + com.particlesdevs.photoncamera.processing.encoder.Mp4ColorRange
                                .applyFullRange(attempt.output,
                                        "pq".equalsIgnoreCase(attempt.input.transfer)));
            } catch (RuntimeException e) {
                Log.e(TAG, "video HDR color range patch failed", e);
                showToast("Video saved; HDR color range correction failed");
            }
        }
        if (usesPrivateVideoOutput(attempt.input) && attempt.output != null) {
            Path temporary = attempt.output.toPath();
            boolean keepPartial = false;
            if ((stopFailed || (mediaFinalized && !finalized)) && attempt.publicationDestination != null && attempt.output.length() > 0
                    && !isSlowMotionInput(attempt.input)) {
                // Never lose a clip: recover the partial file instead of deleting it.
                keepPartial = true;
                try {
                    SharedMediaOutput.publish(temporary, attempt.publicationDestination);
                    attempt.output = attempt.publicationDestination.toFile();
                    Log.w(TAG, "video stop failed; partial clip recovered at " + attempt.output);
                    showToast("Video finalization failed; partial clip saved");
                } catch (IOException error) {
                    Log.e(TAG, "video partial recovery failed; keeping temporary file", error);
                    showToast("Video finalization failed; partial clip kept in app storage");
                }
            } else if (finalized) {
                if (attempt.publicationDestination == null) {
                    finalized = false;
                    attempt.successful = false;
                    Log.e(TAG, "Owned private video has no publication destination");
                } else if (isSlowMotionInput(attempt.input)
                        && !appendSlowMotionMetadata(attempt)) {
                    finalized = false;
                    attempt.successful = false;
                } else {
                    try {
                        SharedMediaOutput.publish(temporary, attempt.publicationDestination);
                        attempt.output = attempt.publicationDestination.toFile();
                    } catch (IOException error) {
                        finalized = false;
                        attempt.successful = false;
                        keepPartial = !isSlowMotionInput(attempt.input);
                        Log.e(TAG, "Owned private video publication failed", error);
                    }
                }
                if (!finalized) {
                    showToast(isSlowMotionInput(attempt.input)
                            ? "Slow motion could not publish a complete file"
                            : "Screen-off recording could not publish a complete file");
                }
            }
            if (!finalized && !keepPartial) {
                discardPrivateVideoTemporary(attempt);
            }
        }
        screenOffDetached = false;
        screenOffPreviewSurface = null;
        mVideoAttempt = null;
        mVideoRecorderSurface = null;
        mVideoHdrActive = false;
        if (warnCadence && finalized)
            PhotonCamera.showToast(R.string.video_frame_cadence_warning);
        // Whatever ended the take (pause, error, call), a stopped recorder left a complete file.
        boolean renderHyperlapse = HyperlapseRules.renders(attempt.input.hyperlapse, mediaFinalized)
                && attempt.input.hyperlapseSpec != null && attempt.output != null;
        List<HyperlapseGyroPath.Sample> renderGyro = attempt.hyperlapseGyro;
        HikeGyroLogger hikeGyro = mHikeGyro;
        mHikeGyro = null;
        if (hikeGyro != null) {
            List<HyperlapseGyroPath.Sample> batched = hikeGyro.stop();
            if (batched.size() > 1) renderGyro = batched;
        }
        if (attempt.lapseSession != null) {
            com.particlesdevs.photoncamera.app.LapseRenderService.recordingSession = null;
            File unused = attempt.lapseNextFile;
            attempt.lapseNextFile = null;
            if (unused != null && unused.length() == 0) unused.delete();
            if (!renderGyro.isEmpty() && HyperlapseRules.parted(attempt.lapseLive, attempt.lapseSegment)) {
                long endUs = renderGyro.isEmpty() ? 0 : renderGyro.get(renderGyro.size() - 1).timestampUs();
                renderGyro = LapseSegments.slice(renderGyro, attempt.lapseSegmentStartUs,
                        Math.max(endUs, attempt.lapseSegmentStartUs + 1));
            }
        }
        if (renderHyperlapse) {
            try {
                boolean enqueued = attempt.lapseSession != null
                        && HyperlapseRules.parted(attempt.lapseLive, attempt.lapseSegment)
                        ? enqueueHyperlapse(attempt.output.toPath(), attempt.input.hyperlapseSpec, renderGyro,
                                attempt.lapseSession, attempt.lapseSegment, true,
                                !attempt.lapseLive && PreferenceKeys.isLapseFinishLater())
                        : enqueueHyperlapse(attempt.output.toPath(), attempt.input.hyperlapseSpec, renderGyro);
                if (!enqueued) {
                    startHyperlapseRender(attempt.output.toPath(), attempt.input.hyperlapseSpec,
                            renderGyro);
                } else {
                    renderHyperlapse = false;
                }
            } catch (RuntimeException error) {
                Log.e(TAG, "Hyperlapse render admission failed", error);
                renderHyperlapse = false;
                cameraEventsListener.onProcessingError(
                        "Hyperlapse render could not start; original video retained: "
                                + error.getMessage());
            }
        }
        if ((attempt.input.screenOffRecordOnly || screenOffLease) && !attempt.cleanupFailed) {
            screenOffLease = false;
            ScreenOffRecordingLease.stop(activity);
        }
        releaseHikeHold(attempt);
        boolean renderSuperSteady = finalized && attempt.input.superSteady
                && attempt.input.superSteadySpec != null && attempt.output != null;
        if (renderSuperSteady) {
            try {
                startSuperSteadyRender(attempt);
            } catch (RuntimeException error) {
                Log.e(TAG, "Super Steady render admission failed", error);
                renderSuperSteady = false;
                cameraEventsListener.onProcessingError(
                        "Super Steady render could not start; original video retained: "
                                + error.getMessage());
            }
        }
        final boolean scan = (finalized
                || (mediaFinalized && (attempt.input.superSteady || attempt.input.hyperlapse))
                || (stopFailed && attempt.input.hyperlapse))
                && !renderHyperlapse && !renderSuperSteady;
        if (mediaFinalized && attempt.startedMs != 0 && attempt.output != null
                && !attempt.input.qualification && !attempt.input.hyperlapse && !isSlowMotionInput(attempt.input)) {
            verifyFinishedMovie(attempt.output, attempt.input.hasAudio(), attempt.elapsedMs);
        }
        runOnDiagnosticUi(() -> {
            if (scan && attempt.output != null) {
                cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(attempt.output));
            }
            if (qualification == null && attempt.rebuildPreview && !attempt.deviceClosed && isCameraResumed
                    && cameraDisplayActive && mVideoAttempt == null && mCameraDevice == attempt.device
                    && openToken.get() == attempt.openToken) {
                createCameraPreviewSession(false);
            }
        });
        if (qualification != null) {
            if (surface != null) {
                DiagnosticDrainOwner.Obligation previewRelease = registerDiagnosticRelease(
                        DiagnosticDrainOwner.Kind.SURFACE_RELEASE, surface);
                surface.release();
                releaseIdlePreviewExtras(surface);
                acknowledgeDiagnosticRelease(previewRelease, surface);
                surface = null;
            }
            if (!qualification.ledger.deviceWasClosed(attempt.device)) {
                registerDiagnosticDeviceClose(attempt.device);
                attempt.device.close();
            } else diagnosticDeviceDrained(qualification);
        }
    }
    private static final class MovieChecks {
        static final ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor(
                r -> new Thread(r, "MovieChecks"));
    }

    private static void verifyFinishedMovie(File file, boolean audio, long elapsedMs) {
        MovieChecks.worker.execute(() -> {
            try {
                com.particlesdevs.photoncamera.processing.encoder.Mp4RecordingCheck.verify(file, audio, elapsedMs);
                Log.i(TAG, "MP4_TIMELINE_OK " + file.getName() + " elapsedMs=" + elapsedMs);
            } catch (IOException | RuntimeException error) {
                Log.e(TAG, "MP4_TIMELINE_ERROR " + file.getName(), error);
                PhotonCamera.showToast("Check recording: " + file.getName() + " — " + error.getMessage()
                        + ". Keep the original for recovery.");
            }
        });
    }

    private void logSuperSteadyCaptureEvidence(VideoAttempt attempt) {
        if (attempt == null || !attempt.input.superSteady) return;
        Gyro.SuperSteadyMotionData motion = attempt.superSteadyMotion;
        Log.w(TAG,
                "SUPER_STEADY_CAPTURE source=MediaRecorder"
                        + " run=" + attempt.generation
                        + " camera=" + attempt.superSteadyCameraId
                        + " physical=" + attempt.superSteadyPhysicalId
                        + " source_size=" + attempt.input.size
                        + " requested_fps=" + requestedVideoFps(attempt.input)
                        + " bitrate_bps=" + attempt.input.superSteadySpec.bitrateBps()
                        + " frames=" + attempt.superSteadyFrames.size()
                        + " gyro_samples=" + (motion == null ? -1 : motion.gyroCount)
                        + " rotation_samples=" + (motion == null ? -1 : motion.rotationCount)
                        + " motion_overflow=" + (motion != null && motion.overflowed)
                        + " clock_domain=" + (motion == null ? "none" : motion.timestampDomain)
                        + " axis_map=" + (motion == null ? "none" : motion.sensorAxisMapId));
        for (SuperSteadyFrameTiming frame : attempt.superSteadyFrames) {
            SuperSteadyGuardrails.RuntimeState runtime =
                    frame.captureRuntimeState();
            Log.w(TAG,
                    "SUPER_STEADY_FRAME source_sequence=" + frame.sequenceNumber()
                            + " camera_frame=" + frame.cameraFrameNumber()
                            + " sensor_timestamp_ns=" + frame.sensorTimestampNs()
                            + " readout_ns=" + frame.rollingShutterSkewNs()
                            + " thermal=" + runtime.thermalLevel
                            + " battery=" + runtime.batteryPercent
                            + " charging=" + runtime.charging
                            + " power_saver=" + runtime.powerSaverActive);
        }
    }

    private void registerDiagnosticDeviceClose(CameraDevice device) {
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic != null && diagnostic.active() && !diagnostic.deviceWasClosed(device)
                && diagnostic.pending(device) == null) {
            diagnostic.expectRetiringClose(DiagnosticDrainOwner.Kind.DEVICE_CLOSE, device, device);
        }
    }

    private void registerDiagnosticSessionClose(CameraCaptureSession session) {
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic != null && diagnostic.active()
                && !diagnostic.deviceWasClosed(session.getDevice())
                && diagnostic.pending(session) == null) {
            diagnostic.expectRetiringClose(DiagnosticDrainOwner.Kind.SESSION_CLOSE, session, session.getDevice());
        }
    }

    private void acknowledgeDiagnosticSessionClosed(CameraCaptureSession session) {
        mRepeatingSequenceIds.remove(session);
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic == null || !diagnostic.active()) return;
        DiagnosticDrainOwner.Obligation ticket = diagnostic.pending(session);
        if (ticket != null) diagnostic.completed(ticket, DiagnosticDrainOwner.Kind.SESSION_CLOSE, session);
    }

    private DiagnosticDrainOwner.Obligation registerDiagnosticRelease(
            DiagnosticDrainOwner.Kind kind, Object resource) {
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic == null || !diagnostic.active()) return null;
        DiagnosticDrainOwner.Obligation existing = diagnostic.pending(resource);
        if (existing != null) {
            if (existing.kind != kind) throw new IllegalStateException("UNKNOWN: resource release kind mismatch");
            return existing;
        }
        return diagnostic.expect(kind, resource, null);
    }

    private void acknowledgeDiagnosticRelease(DiagnosticDrainOwner.Obligation ticket, Object resource) {
        if (ticket == null) return;
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic == null) throw new IllegalStateException("UNKNOWN: retiring release lost its owner");
        diagnostic.completed(ticket, ticket.kind, resource);
    }

    /**
     * {@link TextureView.SurfaceTextureListener} handles several lifecycle events on a
     * {@link TextureView}.
     */
    public final TextureView.SurfaceTextureListener mSurfaceTextureListener
            = new TextureView.SurfaceTextureListener() {

        @Override
        public void onSurfaceTextureAvailable(@NonNull SurfaceTexture texture, int width, int height) {
            // The availability callback is delivered through the main-thread
            // handler; if the GL surface was recreated in the meantime, verify
            // against an already active texture before dropping the request.
            SurfaceTexture currentTexture = (mTextureView != null) ? mTextureView.getSurfaceTexture() : null;
            if (currentTexture != null && texture != currentTexture) {
                Log.d(TAG, "onSurfaceTextureAvailable(): stale texture ignored");
                return;
            }
            try {
                String curID = redirectKnownProviderRoute(
                        PhotonCamera.getSettings().mCameraID);
                if (rejectDepthOnlyCamera(curID)) {
                    cameraEventsListener.onOpenCamera(mCameraManager);
                    return;
                }
                parseCameraIds(curID);

                Log.d(TAG, "ID:" + mCameraCharacteristicsMap.get(physicalID));
                // list available characteristics ids
                for (String id : mCameraCharacteristicsMap.keySet()) {
                    Log.d(TAG, "Available camera ID: " + id);
                }
                CameraCharacteristics chars = mCameraCharacteristicsMap.get(physicalID);
                if (chars == null) {
                    Log.e(TAG, "No characteristics for physicalID=" + physicalID
                            + " (mCameraID=" + PhotonCamera.getSettings().mCameraID + "). Falling back to first available.");
                    if (!mCameraCharacteristicsMap.isEmpty()) {
                        Map.Entry<String, CameraCharacteristics> first = mCameraCharacteristicsMap.entrySet().iterator().next();
                        physicalID = first.getKey();
                        logicalID = physicalID;
                        PhotonCamera.getSettings().mCameraID = physicalID;
                        chars = first.getValue();
                    } else {
                        showToast("No cameras available");
                        return;
                    }
                }
                Size optimal = getPreviewOutputSize(getSafeDisplay(), chars,
                        PhotonCamera.getSettings().selectedMode);
                openCamera(optimal.getWidth(), optimal.getHeight());
            } catch (Exception e){
                Log.e(TAG,Log.getStackTraceString(e));
                showToast("Error onSurfaceTextureAvailable:"+e.getLocalizedMessage());
            }
        }

        @Override
        public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture texture, int width, int height) {
            Log.d(TAG, " CHANGED SIZE:" + width + ' ' + height);
            configureTransform(width, height);
        }

        @Override

        public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture texture) {
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(@NonNull SurfaceTexture texture) {
        }

    };
    public CaptureController(Activity activity, ExecutorService processExecutor, CameraEventsListener cameraEventsListener) {
        providerProbe = CameraProviderProbe.from(activity);
        if(PhotonCamera.getSettings().previewFormat != 0) {
            mPreviewTargetFormat = PhotonCamera.getSettings().previewFormat;
        } else {
            mPreviewTargetFormat = ImageFormat.JPEG;
        }
        this.activity = activity;
        this.cameraEventsListener = cameraEventsListener;
        sCurrentController = new java.lang.ref.WeakReference<>(this);
        this.screenOffRecordingRequested = PreferenceKeys.isVideoScreenOffRecording();
        this.mTextureView = activity.findViewById(R.id.texture);
        this.previewBlackout = activity.findViewById(R.id.preview_blackout);
        if (previewBlackout != null) previewBlackout.setSource(mTextureView);
        this.mCameraManager = (CameraManager) activity.getSystemService(Context.CAMERA_SERVICE);
        this.mCameraManager2 = new CameraManager2(mCameraManager, PhotonCamera.getInstance(activity).getSettingsManager());
        PreferenceKeys.addIds(mCameraManager2.getCameraIdList());

        this.processExecutor = processExecutor;
        this.paramController = new ParamController(this);

        this.fillInCameraCharacteristics();
    }

    /**
     * Fills in {@link CaptureController#mCameraCharacteristicsMap} that is used in
     * {@link CaptureController#UpdateCameraCharacteristics}.
     */
    private void fillInCameraCharacteristics() {
        try {
            String[] cameraIds = mCameraManager2.getCameraIdList();
            for (String cameraId : cameraIds) {
                String physicalID = cameraId;
                if(cameraId.contains("-")){
                    physicalID = cameraId.split("-")[1];
                }
                mCameraCharacteristicsMap.put(physicalID, mCameraManager.getCameraCharacteristics(physicalID));
            }
        } catch (CameraAccessException cameraAccessException) {
            // Should not be possible to get here but anyway
            cameraAccessException.printStackTrace();
            showToast("Failed to fetch camera characteristics: " + cameraAccessException.getLocalizedMessage());
        }

    }

    public ManualModeConsole getManualModeConsole() {
        return manualModeConsole;
    }

    public void setManualModeConsole(ManualModeConsole manualModeConsole) {
        this.manualModeConsole = manualModeConsole;
    }

    public ParamController getParamController() {
        return paramController;
    }

    public static int getTargetFormat() {
        return mTargetFormat;
    }

    public static void setTargetFormat(int targetFormat) {
        mTargetFormat = targetFormat;
    }

    /**
     * Given {@code choices} of {@code Size}s supported by a camera, choose the smallest one that
     * is at least as large as the respective texture view size, and that is at most as large as the
     * respective max size, and whose aspect ratio matches with the specified value. If such size
     * doesn't exist, choose the largest one that is at most as large as the respective max size,
     * and whose aspect ratio matches with the specified value.
     *
     * @param choices           The list of sizes that the camera supports for the intended output
     *                          class
     * @param textureViewWidth  The width of the texture view relative to sensor coordinate
     * @param textureViewHeight The height of the texture view relative to sensor coordinate
     * @param maxWidth          The maximum width that can be chosen
     * @param maxHeight         The maximum height that can be chosen
     * @param aspectRatio       The aspect ratio
     * @return The optimal {@code Size}, or an arbitrary one if none were big enough
     */
    private static Size chooseOptimalSize(Size[] choices, int textureViewWidth,
                                          int textureViewHeight, int maxWidth, int maxHeight, Size aspectRatio) {

        // Collect the supported resolutions that are at least as big as the preview Surface
        List<Size> bigEnough = new ArrayList<>();
        // Collect the supported resolutions that are smaller than the preview Surface
        List<Size> notBigEnough = new ArrayList<>();
        int targetWidth = aspectRatio.getWidth();
        int targetHeight = aspectRatio.getHeight();
        for (Size option : choices) {
            int width = option.getWidth();
            int height = option.getHeight();
            boolean isAspectRatioMatching = (height * targetWidth == width * targetHeight);

            if (width <= maxWidth && height <= maxHeight && isAspectRatioMatching) {
                if (width >= textureViewWidth && height >= textureViewHeight) {
                    bigEnough.add(option);
                } else {
                    notBigEnough.add(option);
                }
            }
        }

        // Pick the smallest of those big enough.
        // If there is no one big enough, pick the largest of those not big enough.
        if (!bigEnough.isEmpty()) {
            return Collections.min(bigEnough, new CompareSizesByArea());
        } else if (!notBigEnough.isEmpty()) {
            return Collections.max(notBigEnough, new CompareSizesByArea());
        } else {
            Log.e(TAG, "Couldn't find any suitable preview size");
            return choices[0];
        }
    }

    private static Size largestOrNull(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return null;
        Size best = null;
        for (Size z : sizes) {
            if (z != null && (best == null
                    || (long) z.getWidth() * z.getHeight() > (long) best.getWidth() * best.getHeight())) best = z;
        }
        return best;
    }

    private Size getCameraOutputSize(Size[] sizes) {
        if (sizes != null) {
            if (sizes.length > 0) {
                Arrays.sort(sizes, new CompareSizesByArea());

                int largestSizeIdx = sizes.length - 1;
                int largestSizeArea = sizes[largestSizeIdx].getWidth() * sizes[largestSizeIdx].getHeight();

                if (largestSizeArea <= ResolutionSolution.highRes) {
                    target = sizes[largestSizeIdx];
                    return target;
                } else if (sizes.length > 1) {
                    target = sizes[largestSizeIdx - 1];
                    return target;
                }
            }
        }
        return null;
    }

    /**
     * For test method {@link CaptureController#getCameraOutputSize(Size[])}
     */
    @TestOnly
    private static Size getCameraOutputSizeTest(Size[] sizes) {
        if (sizes != null) {
            if (sizes.length > 0) {
                Arrays.sort(sizes, new CompareSizesByArea());

                int largestSizeIdx = sizes.length - 1;
                int largestSizeArea = sizes[largestSizeIdx].getWidth() * sizes[largestSizeIdx].getHeight();

                if (largestSizeArea <= ResolutionSolution.highRes) {
                    return sizes[largestSizeIdx];
                } else if (sizes.length > 1) {
                    return sizes[largestSizeIdx - 1];
                }
            }
        }
        return null;
    }

    private Size getCameraOutputSize(Size[] sizes, Size previewSize) {
        if (sizes == null || sizes.length == 0) return previewSize;

        Arrays.sort(sizes, new CompareSizesByArea());
        int largestSizeIdx = sizes.length - 1;
        int largestSizeArea = sizes[largestSizeIdx].getWidth() * sizes[largestSizeIdx].getHeight();

        if (PhotonCamera.getSettings().QuadBayer) {
            target = sizes[largestSizeIdx];
            Rect preCorrectionActiveArraySize = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
            Rect activeArraySize = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
            if (preCorrectionActiveArraySize != null && activeArraySize != null) {
                double k = (double) (target.getHeight()) / activeArraySize.bottom;
                mul(preCorrectionActiveArraySize, k);
                mul(activeArraySize, k);
                CameraReflectionApi.set(mCameraCharacteristics, CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, activeArraySize);
                CameraReflectionApi.set(mCameraCharacteristics, CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, preCorrectionActiveArraySize);
            }
            return target;
        }

        var sensorSpecifics = PhotonCamera.getSpecificSensor();
        int[] preferred = sensorSpecifics == null || sensorSpecifics.selectedSensorSpecifics == null
                ? null : sensorSpecifics.selectedSensorSpecifics.preferredResolution;
        if (preferred != null && preferred.length >= 2) {
            for (Size size : sizes) {
                if (size.getWidth() == preferred[0] && size.getHeight() == preferred[1]) {
                    target = size;
                    return target;
                }
            }
        }

        if (largestSizeArea <= ResolutionSolution.highRes) {
            target = sizes[largestSizeIdx];
            return target;
        } else if (sizes.length > 1) {
            target = sizes[largestSizeIdx - 1];
            return target;
        }
        return previewSize;
    }

    /**
     * For test method {@link CaptureController#getCameraOutputSize(Size[], Size)}
     */
    @TestOnly
    private static Size getCameraOutputSizeTest(Size[] sizes, Size previewSize) {
        if (sizes == null || sizes.length == 0) return previewSize;

        Size temp = null;

        Arrays.sort(sizes, new CompareSizesByArea());
        int largestSizeIdx = sizes.length - 1;
        int largestSizeArea = sizes[largestSizeIdx].getWidth() * sizes[largestSizeIdx].getHeight();

        if (largestSizeArea <= ResolutionSolution.highRes || PhotonCamera.getSettings().QuadBayer) {
            temp = sizes[largestSizeIdx];
            if (PhotonCamera.getSettings().QuadBayer) {
                Rect preCorrectionActiveArraySize = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
                Rect activeArraySize = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);

                if (preCorrectionActiveArraySize != null && activeArraySize != null) {
                    double k = (double) (temp.getHeight()) / activeArraySize.bottom;
                    mulForTest(preCorrectionActiveArraySize, k);
                    mulForTest(activeArraySize, k);
                    CameraReflectionApi.set(mCameraCharacteristics, CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, activeArraySize);
                    CameraReflectionApi.set(mCameraCharacteristics, CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE, preCorrectionActiveArraySize);
                }
            }
            return temp;
        } else if (sizes.length > 1) {
            temp = sizes[largestSizeIdx - 1];
            return temp;
        }
        return previewSize;
    }

    /**
     * Sets up member variables related to camera.
     *
     * @param width  The width of available size for camera preview
     * @param height The height of available size for camera preview
     */
    private boolean setUpCameraOutputs(int width, int height, int initialOpenToken) {
        return setUpCameraOutputs(width, height, initialOpenToken, initialOpenToken);
    }

    private boolean setUpCameraOutputs(int width, int height, int initialOpenToken, int previewOpenToken) {
        try {
            mPreviewWidth = width;
            mPreviewHeight = height;
            String curID = PhotonCamera.getSettings().mCameraID;
            parseCameraIds(curID);

            updateCameraCharacteristics(physicalID, initialOpenToken, previewOpenToken);
            if (mCameraCharacteristics == null) {
                throw new IllegalStateException(
                        "Camera characteristics unavailable for logical=" + logicalID
                                + " physical=" + physicalID);
            }
            //Thread thr = new Thread(mImageSaver);
            //thr.start();
            return true;
        } catch (Exception e) {
            Log.e(TAG, Log.getStackTraceString(e));
            showCameraMessage(R.string.camera_service_unavailable);
            return false;
        }
    }

    /**
     * Closes the current {@link CameraDevice}.
     */
    public void closeCamera() {
        if (mTextureView != null) mTextureView.configureEis(null, false);
        mEisPreviewActive = false;
        synchronized (mVideoLock) {
            clearIntervalManualRecovery();
            if (savedModeRecall != null)
                cancelSavedModeRecallLocked(savedModeRecall.ticket, "camera closed/backgrounded");
        }
        cancelPanoramaCapture();
        if (isObjectTracking()) stopObjectTrack();
        if (mTracking != null) { mTrackedByService = false; mTracking.stop(); }
        cancelHyperlapseRender();
        cancelSuperSteadyRender();
        retireIntervalCapture();
        retireRawCapture();
        retireIdlePreview();
        synchronized (mVideoLock) {
            mSubjectClosing = true;
            mSubjectSession = null;
            mSubjectSessionBuilder = null;
            mSubjectFocus.invalidate();
            mPreviewProvenance.invalidate();
        }
        DiagnosticDrainOwner diagnostic = DiagnosticWriteScope.ledgerFor(this);
        if (diagnostic != null && diagnostic.active()) {
            diagnostic.beginRestoration(VideoQualificationContext.Reason.PAUSE);
        }
        abortPendingNightCapture("Night camera closed");
        synchronized (mVideoLock) {
            if (mVideoAttempt != null) {
                mVideoAttempt.rebuildPreview = false;
                finishVideoLocked(mVideoAttempt, false, "camera paused");
            }
        }
        mCameraOpening.set(false);
        isCameraResumed = false;
        if (previewBlackout != null && !lensSwitchScheduler.isActive()) previewBlackout.reset();
        cancelLogicalZoom();
        mLogicalRenderRatio = 0f;
        // Cancel any queued/delayed lens switch and invalidate in-flight
        // callbacks so a pending open cannot resurrect the camera while paused.
        lensSwitchScheduler.cancel();
        cycleStartScheduled = false;
        cycleStartRequestedMs = 0L;
        disconnectRecoveries.set(0);
        openToken.incrementAndGet();
        final boolean diagnosticClose = diagnostic != null && diagnostic.active();
        boolean diagnosticLockAcquired = false;
        try {
            if (diagnosticClose) {
                diagnosticLockAcquired = mCameraOpenCloseLock.tryAcquire(
                        diagnostic.remainingNanos(), TimeUnit.NANOSECONDS);
                if (!diagnosticLockAcquired) {
                    Log.e(TAG, "UNKNOWN: diagnostic close lock budget exhausted; ownership retained");
                    return;
                }
            } else {
                // Bounded: an unbounded acquire() here blocks the UI thread behind a stuck open/close.
                diagnosticLockAcquired = mCameraOpenCloseLock.tryAcquire(5000, TimeUnit.MILLISECONDS);
                if (!diagnosticLockAcquired) {
                    Log.e(TAG, "closeCamera(): open/close lock timeout; close skipped");
                    return;
                }
            }
            if (null != mCaptureSession) {
                registerDiagnosticSessionClose(mCaptureSession);
                mCaptureSession.close();
                replaceCaptureSession(null);
            }
            if (null != mCameraDevice) {
                registerDiagnosticDeviceClose(mCameraDevice);
                mCameraDevice.close();
                mCameraDevice = null;
            }
            if (null != mImageReaderPreview) {
                if (!processingHoldsCamera()) {
                    mImageReaderPreview.close();
                    mImageReaderPreview = null;
                }
            }
            closeHiResReader();
            if (null != mImageReaderRaw) {
                if (!processingHoldsCamera() || intervalCapture.pending()) {
                    closeRawReader();
                }
            }
            if (surface != null) {
                DiagnosticDrainOwner.Obligation surfaceEnd = diagnostic == null ? null : diagnostic.pending(surface);
                if (diagnostic != null && diagnostic.active() && surfaceEnd == null) {
                    surfaceEnd = diagnostic.expectRetiringClose(
                            DiagnosticDrainOwner.Kind.SURFACE_RELEASE, surface, null);
                }
                surface.release();
                releaseIdlePreviewExtras(surface);
                if (surfaceEnd != null) diagnostic.completed(surfaceEnd, surfaceEnd.kind, surface);
                surface = null;
            } else releaseIdlePreviewExtras(null);
            mState = STATE_CLOSED;
        } catch (InterruptedException e) {
            Log.e(TAG, Log.getStackTraceString(e));
            Thread.currentThread().interrupt();
        } finally {
            if (diagnosticLockAcquired) mCameraOpenCloseLock.release();
        }
    }

    /**
     * Starts a background thread and its {@link Handler}.
     */
    public void startBackgroundThread() {
        if (mBackgroundThread == null) {
            mBackgroundThread = new HandlerThread("CameraBackground");
            mBackgroundThread.start();
            mBackgroundHandler = new Handler(mBackgroundThread.getLooper());
            Log.d(TAG, "startBackgroundThread() called from \"" + Thread.currentThread().getName() + "\" Thread");
        }
        //mBackgroundHandler.post(mImageSaver);
    }

    /**
     * Stops the background thread and its {@link Handler}.
     */
    public void stopBackgroundThread() {
        if (deferDiagnosticTeardown(this::stopBackgroundThreadAfterDiagnosticDrain)) return;
        HandlerThread retiring = mBackgroundThread;
        if (retiring == null) return;
        boolean rawRetirement = mRawCallbackOwner == retiring || RawCaptureOwner.busy();
        mBackgroundThread = null;
        mBackgroundHandler = null;
        synchronized (this) { mObjectLoop = false; }
        if (mRawCallbackOwner == retiring) mRawCallbackOwner = null;
        retiring.quitSafely();
        if (!rawRetirement) return;
        new Thread(() -> {
            boolean interrupted = false;
            while (retiring.isAlive()) {
                try {
                    retiring.join(5000);
                    if (retiring.isAlive()) Log.w(TAG, "RAW camera callbacks still retiring");
                } catch (InterruptedException error) {
                    interrupted = true;
                    Log.w(TAG, "RAW callback retirement interrupted; still awaiting completion");
                }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }, "RawCameraCallbacks").start();
    }

    private void stopBackgroundThreadAfterDiagnosticDrain() {
        HandlerThread retiring = mBackgroundThread;
        if (retiring == null) return;
        if (Thread.currentThread() == retiring) {
            throw new IllegalStateException("UNKNOWN: cannot join the retiring callback thread from itself");
        }
        retiring.quitSafely();
        try {
            long remaining = diagnosticRemainingNanos();
            if (remaining > 0L) {
                retiring.join(Math.max(1L, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(remaining)));
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("UNKNOWN: callback thread teardown interrupted", error);
        }
        if (retiring.isAlive()) throw new IllegalStateException("UNKNOWN: callback thread is still alive");
        if (mBackgroundThread == retiring) {
            mBackgroundThread = null;
            mBackgroundHandler = null;
        }
    }

//    public void rebuildPreview() {
//        try {
////            mCaptureSession.stopRepeating();
//            mCaptureSession.setRepeatingRequest(mPreviewRequest, mCaptureCallback, mBackgroundHandler);
//        } catch (CameraAccessException e) {
//            Log.e(TAG, Log.getStackTraceString(e));
//        }
//    }

    /**
     * Frame rate requested by the user. Fixed selections are returned
     * verbatim in every mode: vendor HALs accept rates their advertised
     * {@code CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES} table omits (e.g. 60fps
     * on OPlus cameras), and validating against that table silently turned
     * the photo-mode 24/30/60 selection into auto.
     */
    private Range<Integer> getSelectedFpsRange() {
        if (mHighSpeedRecording && mIsRecordingVideo && mHighSpeedFpsRange != null) {
            return mHighSpeedFpsRange;
        }
        VideoAttempt attempt = mVideoAttempt;
        if (mIsRecordingVideo && attempt != null && attempt.input.lab) {
            int fps = attempt.input.labRequest.fps;
            return new Range<>(fps, fps);
        }
        if (mIsRecordingVideo && attempt != null && attempt.input.hike) {
            Range<Integer>[] advertised = mCameraCharacteristics == null ? null
                    : mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            return LowFpsRange.choose(advertised, HyperlapseCaptureSpec.HIKE_SOURCE_FPS,
                    HyperlapseCaptureSpec.HIKE_SOURCE_FPS);
        }
        if (IdleDebug.idleCapFps(PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO,
                mIsRecordingVideo, PhotonCamera.getSettings().fpsMode) == 30) return new Range<>(30, 30);
        if (PreviewFpsPolicy.useAutoRange(PhotonCamera.getSettings().selectedMode, mIsRecordingVideo)
                && FpsRangeAuto != null) return FpsRangeAuto;
        int fpsMode = mIsRecordingVideo && attempt != null
                ? attempt.input.fpsMode : PhotonCamera.getSettings().fpsMode;
        Range<Integer> autoRange = mIsRecordingVideo && attempt != null
                ? attempt.input.autoFps : FpsRangeAuto;
        switch (fpsMode) {
            case 1: return new Range<>(24, 24);
            case 2: return new Range<>(30, 30);
            case 3: return new Range<>(60, 60);
            default:
                if (fpsMode >= 4 && mIsRecordingVideo) {
                    int fps = VideoModeSupport.fpsForMode(fpsMode);
                    return new Range<>(fps, fps);
                }
                return autoRange != null ? autoRange : new Range<>(14, 30);
        }
    }

    /**
     * Finds a fixed high-speed AE range for the given recording size and frame
     * rate (e.g. [60,60] for 1080p60), or null when the HAL does not advertise
     * constrained high-speed video for it. Constrained high-speed sessions are
     * built through SessionConfiguration, so API 28+ only.
     */
    private Range<Integer> findHighSpeedRange(android.util.Size videoSize, int fps) {
        Range<Integer>[] ranges = queryHighSpeedRanges(videoSize);
        if (ranges == null) return null;
        StringBuilder rangesLog = new StringBuilder();
        for (Range<Integer> r : ranges) {
            if (r == null) continue;
            if (rangesLog.length() > 0) rangesLog.append(",");
            rangesLog.append("[").append(r.getLower()).append(",").append(r.getUpper()).append("]");
            if (r.getLower() == fps && r.getUpper() == fps) {
                Log.d(TAG, "findHighSpeedRange: fixed " + r + " for "
                        + videoSize.getWidth() + "x" + videoSize.getHeight());
                return r;
            }
        }
        Log.w(TAG, "findHighSpeedRange: no fixed [" + fps + "," + fps + "] in [" + rangesLog
                + "] for " + videoSize.getWidth() + "x" + videoSize.getHeight());
        return null;
    }

    /**
     * High-speed fps ranges advertised for a recording size, or null. All
     * lookup failures are logged with the requested size and, on mismatch,
     * the advertised size list.
     */
    private Range<Integer>[] queryHighSpeedRanges(android.util.Size videoSize) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            Log.w(TAG, "queryHighSpeedRanges: high-speed sessions need API 28+");
            return null;
        }
        if (videoSize == null) {
            Log.w(TAG, "queryHighSpeedRanges: null request size");
            return null;
        }
        CameraCharacteristics chars = getOpenDeviceCharacteristics();
        if (chars == null) {
            Log.w(TAG, "queryHighSpeedRanges: no characteristics for " + videoSize.getWidth()
                    + "x" + videoSize.getHeight() + ", cannot probe high-speed support");
            return null;
        }
        try {
            StreamConfigurationMap map = chars.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) {
                Log.w(TAG, "queryHighSpeedRanges: no stream configuration map");
                return null;
            }
            boolean sizeOk = false;
            StringBuilder hsSizesLog = new StringBuilder();
            try {
                android.util.Size[] hsSizes = map.getHighSpeedVideoSizes();
                if (hsSizes != null) {
                    for (android.util.Size s : hsSizes) {
                        if (s == null) continue;
                        if (hsSizesLog.length() > 0) hsSizesLog.append(",");
                        hsSizesLog.append(s.getWidth()).append("x").append(s.getHeight());
                        if (s.getWidth() == videoSize.getWidth()
                                && s.getHeight() == videoSize.getHeight()) {
                            sizeOk = true;
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "high-speed sizes query failed", e);
                return null;
            }
            if (!sizeOk) {
                Log.w(TAG, "queryHighSpeedRanges: " + videoSize.getWidth() + "x" + videoSize.getHeight()
                        + " not in high-speed sizes [" + hsSizesLog + "]");
                return null;
            }
            try {
                return map.getHighSpeedVideoFpsRangesFor(
                        new android.util.Size(videoSize.getWidth(), videoSize.getHeight()));
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "queryHighSpeedRanges: HAL rejected fps-ranges query for "
                        + videoSize.getWidth() + "x" + videoSize.getHeight(), e);
                return null;
            }
        } catch (Exception e) {
            Log.w(TAG, "queryHighSpeedRanges failed", e);
            return null;
        }
    }

    /** Tap sequences and preview-owner replacement share this single reentrant monitor. */
    public Object getPreviewRequestLock() {
        return mVideoLock;
    }

    /** True when no still, burst, or processing owns the preview, so a tap lock may be released. */
    public boolean isPreviewIdleForFocusRelease() {
        return mState == STATE_PREVIEW && !isProcessing && !burst && !isVideoMode()
                && !mIsRecordingVideo;
    }

    private void processTouchFocusResult(CameraCaptureSession session, CaptureResult result) {
        synchronized (mVideoLock) {
            if (safePreviewWithoutRaw) return;
            if (isCameraResumed && !mSubjectClosing && session == mCaptureSession && mTouchFocus != null)
                mTouchFocus.onCaptureResult(result);
        }
    }

    public void rebuildPreviewBuilder() {
        if(burst || applyingSessionControls) return;
        if (mPreviewRequestBuilder == null || mCaptureSession == null) {
            return;
        }
        RawStartOwnership raw = mRawStartOwnership;
        try {
//            mCaptureSession.stopRepeating();
            mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                    CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            if ((mTouchFocus == null || !mTouchFocus.isTouchFocus) && !isSubjectFocusActive())
                applyAfRegionPolicy(mPreviewRequestBuilder, false);
            CaptureRequest next = buildPreviewRequest();
            mPreviewInputRequest = next;
            if (raw != null && ownsRawStart(raw)) raw.repeating = next;
            recordStartupRequest(CameraRequestTiming.PUBLISHED, next, null, -1);
            if (!deferInitialVideoRepeating(next)) submitVideoRepeating();
            if (mTrackBox != null) publishTrackBox();
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException e) {
            failInitialVideoBatch();
            failRawStartSubmission(raw, e);
            Logger.warnShort(TAG, "Cannot rebuildPreviewBuilder()!", e);
        } catch (CameraAccessException e) {
            failInitialVideoBatch();
            failRawStartSubmission(raw, e);
            Log.e(TAG, Log.getStackTraceString(e));
        }
    }

    /**
     * Submits the repeating preview/request stream. Inside a constrained
     * high-speed recording session, plain setRepeatingRequest is illegal:
     * the request list must be generated from the builder and burst instead.
     */
    private void submitVideoRepeating() throws CameraAccessException {
        synchronized (mVideoLock) { submitVideoRepeatingLocked(); }
    }

    private void submitVideoRepeatingLocked() throws CameraAccessException {
        mPreviewProvenance.beforeSubmission();
        VideoLogQualification qualification = diagnosticForSession(mCaptureSession);
        VideoLogQualification.Sequence sequence = qualification == null ? null
                : qualification.beforeSequence(mCaptureSession, mCaptureSession.getDevice());
        VideoAttempt submittedAttempt = mVideoAttempt;
        boolean highSpeedSubmission = mHighSpeedRecording && mIsRecordingVideo
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && mCaptureSession instanceof CameraConstrainedHighSpeedCaptureSession;
        if (highSpeedSubmission && (submittedAttempt == null
                || submittedAttempt.input.qualification
                || submittedAttempt.session != mCaptureSession
                || !ownsVideoLocked(submittedAttempt)
                || !hasVideoCadenceRequestProofLocked(submittedAttempt, mPreviewInputRequest))) {
            throw new IllegalStateException(
                    "High-speed repeating request lacks owned recorder-target provenance");
        }
        int sequenceId;
        if (highSpeedSubmission) {
            if (mHighSpeedFpsRange == null || !mHighSpeedFpsRange.equals(
                    mPreviewInputRequest.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE))) {
                throw new IllegalStateException("High-speed request does not match the owned fixed frame rate");
            }
            List<CaptureRequest> hsList =
                    ((CameraConstrainedHighSpeedCaptureSession) mCaptureSession)
                            .createHighSpeedRequestList(mPreviewInputRequest);
            if (hsList == null || hsList.isEmpty() || hsList.size() > 32)
                throw new IllegalStateException("Invalid high-speed request batch");
            submittedAttempt.cadencePreviousHighSpeedRequests = submittedAttempt.cadenceHighSpeedRequests;
            submittedAttempt.cadenceHighSpeedRequests = new ArrayList<>(hsList);
            int[] targetCounts = new int[hsList.size()];
            int[] recorderCounts = new int[hsList.size()];
            VideoInput input = submittedAttempt.input;
            boolean recorderOnly = input.screenOffRecordOnly
                    || (input.lab && input.labRequest != null && input.labRequest.recordOnly);
            for (int index = 0; index < hsList.size(); index++) {
                targetCounts[index] = recorderOnly || index > 0 ? 1 : 2;
                recorderCounts[index] = 1;
            }
            submittedAttempt.cadence.highSpeedBatch(mHighSpeedFpsRange.getUpper(),
                    targetCounts, recorderCounts);
            HighSpeedVideoCallback callback =
                    new HighSpeedVideoCallback(mCaptureSession, hsList, mCaptureCallback);
            sequenceId = mCaptureSession.setRepeatingBurst(hsList, callback, mBackgroundHandler);
            callback.submitted(sequenceId);
        } else if (qualification != null) {
            sequenceId = mCaptureSession.setSingleRepeatingRequest(mPreviewInputRequest,
                    qualification.callbackExecutor(handlerExecutor(mBackgroundHandler), false), mCaptureCallback);
        } else {
            sequenceId = mCaptureSession.setRepeatingRequest(mPreviewInputRequest, mCaptureCallback, mBackgroundHandler);
        }
        synchronized (mVideoLock) {
            mRepeatingSequenceIds.put(mCaptureSession, sequenceId);
            VideoAttempt attempt = mVideoAttempt;
            if (attempt != null && !attempt.input.qualification && attempt.session == mCaptureSession
                    && hasVideoCadenceRequestProofLocked(attempt, mPreviewInputRequest))
                attempt.cadenceRepeatingRequest = mPreviewInputRequest;
            if (qualification == null && !mHighSpeedRecording)
                mPreviewProvenance.submitted(mCaptureSession, mPreviewRequestBuilder, mPreviewInputRequest,
                        openToken.get(), sequenceId);
            if (qualification != null) qualification.sequenceReturned(sequence, sequenceId);
            recordStartupRequest(CameraRequestTiming.SUBMITTED, mPreviewInputRequest,
                    mCaptureSession, sequenceId);
        }
    }

    public void rebuildPreviewBuilderOneShot() {
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        if (builder == null) return;
        RawStartOwnership raw = mRawStartOwnership;
        try {
            if (burst || mCaptureSession == null || !previewAfCanTrigger()) return;
            if (mCaptureSession instanceof CameraConstrainedHighSpeedCaptureSession) {
                // Constrained high-speed sessions only accept request lists; the repeating update carries the tap.
                Log.w(TAG, "rebuildPreviewBuilderOneShot: skipped on high-speed session");
                return;
            }
            if (mHighSpeedRecording && mIsRecordingVideo) {
                // Single-shot captures are illegal in constrained high-speed sessions.
                Log.w(TAG, "rebuildPreviewBuilderOneShot: skipped during high-speed recording");
                return;
            }
            Log.d(TAG, "rebuildPreviewBuilderOneShot: " + mCaptureSession + " " + mPreviewRequestBuilder + " " + mCaptureCallback + " " + mBackgroundHandler);
            CaptureRequest request = buildVideoCadenceRequest(builder);
            if (raw != null && ownsRawStart(raw)) raw.af = request;
            int sequenceId = mCaptureSession.capture(request, mCaptureCallback, mBackgroundHandler);
            recordStartupRequest(CameraRequestTiming.ONE_SHOT, null, mCaptureSession, sequenceId);
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException e) {
            failRawStartSubmission(raw, e);
            Logger.warnShort(TAG, "Cannot rebuildPreviewBuilderOneShot()!", e);
        } catch (CameraAccessException e) {
            failRawStartSubmission(raw, e);
            Log.e(TAG, Log.getStackTraceString(e));
        } finally {
            // A trigger is an event, never persistent builder state, even on failure/skip.
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        }
    }

    private boolean previewAfCanTrigger() {
        if (safePreviewWithoutRaw) return false;
        if (mPreviewRequestBuilder == null || mCameraAfModes == null) return false;
        Integer mode = mPreviewRequestBuilder.get(CONTROL_AF_MODE);
        if (mode == null || mode == CaptureRequest.CONTROL_AF_MODE_OFF
                || mode == CaptureRequest.CONTROL_AF_MODE_EDOF) return false;
        Float minimum = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        if (minimum != null && minimum <= 0f) return false;
        for (int supported : mCameraAfModes) if (supported == mode) return true;
        return false;
    }

    /** Acquire once on entry/re-entry to single-sweep AUTO; taps own their own protocol. */
    public void startPreviewAutoFocus() {
        if (safePreviewWithoutRaw || burst || mCaptureSession == null
                || mIsRecordingVideo || mHighSpeedRecording
                || isVideoMode() || (mTouchFocus != null && mTouchFocus.isTouchFocus)
                || !previewAfCanTrigger()
                || !Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_AUTO).equals(
                        mPreviewRequestBuilder.get(CONTROL_AF_MODE))) return;
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_START);
        rebuildPreviewBuilderOneShot();
    }

    /**
     * Applies the current zoom ratio to a capture request builder so the
     * viewfinder (and any replay of the request) matches the crop that will be
     * taken out of the stored RAW buffer. Centered zoom uses the advertised
     * ratio control with an identity crop; other routes use a sensor crop.
     *
     * @param builder the request builder to modify (preview or still capture)
     */
    public void applyZoom(CaptureRequest.Builder builder) {
        applyZoom(builder, true);
    }

    public void applyZoom(CaptureRequest.Builder builder, boolean isPreview) {
        if (builder == null) return;
        if (!isPreview) {
            return;
        }
        CameraCharacteristics chars = mCameraCharacteristics;
        if (chars == null) return;
        Rect activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null) return;
        try {
            if (isVideoLogicalActive()
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Member switching rides CONTROL_ZOOM_RATIO on the open
                // logical device: identity crop, continuous ratio. A digital
                // crop here would double-zoom.
                applyZoomLogical(builder, zoomController.getZoomRatio());
                return;
            }
            Range<Float> ratioRange = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) : null;
            float digitalZoom = zoomController.getDigitalZoom();
            if (ratioRange != null && ratioRange.contains(digitalZoom)
                    && zoomController.getFocusX() == 0.5f && zoomController.getFocusY() == 0.5f) {
                // Ratio zoom uses post-zoom coordinates for crop and metering.
                // Do not also submit a windowboxed sensor crop.
                builder.set(CaptureRequest.SCALER_CROP_REGION, new Rect(activeArray));
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, digitalZoom);
                return;
            }
            builder.set(CaptureRequest.SCALER_CROP_REGION, zoomController.computeSensorCrop(activeArray));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, 1f);
            }
        } catch (IllegalArgumentException e) {
            Log.d(TAG, "applyZoom: key not supported, skipping. " + e.getLocalizedMessage());
        }
    }

    /**
     * Logical-mode zoom apply with an explicit ratio (used by the smooth-zoom
     * animator for intermediate values). Identity crop; the ratio carries the
     * zoom. Also records the last submitted ratio for animation seeding.
     */
    private void applyZoomLogical(CaptureRequest.Builder builder, float ratio) {
        if (builder == null) return;
        CameraCharacteristics chars = mCameraCharacteristics;
        if (chars == null) return;
        Rect activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null) return;
        try {
            builder.set(CaptureRequest.SCALER_CROP_REGION, new Rect(activeArray));
            try {
                android.util.Range<Float> range =
                        LogicalCameraResolver.getLogicalZoomRatioRange(
                                activity, PreferenceKeys.getVideoLogicalId());
                if (range != null) {
                    ratio = Math.max(range.getLower(), Math.min(range.getUpper(), ratio));
                }
            } catch (Exception ignored) {
            }
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, ratio);
            mLogicalRenderRatio = ratio;
        } catch (IllegalArgumentException e) {
            Log.d(TAG, "applyZoomLogical: key not supported, skipping. " + e.getLocalizedMessage());
        }
    }

    /**
     * Updates the effective zoom (and pinch focus point), then re-submits the
     * repeating preview request so the change is applied live. If the target
     * crosses a physical-lens threshold, the lens switch is triggered and the
     * preview update is deferred until the new lens reopens. The pinch gesture
     * uses the sticky path.
     *
     * @param ratio  target effective zoom ratio (may be &lt; 1.0 for ultra-wide)
     * @param focusX normalized pinch focus X in [0,1]
     * @param focusY normalized pinch focus Y in [0,1]
     */
    public void setZoom(float ratio, float focusX, float focusY) {
        setZoom(ratio, focusX, focusY, true);
    }

    /**
     * Updates the effective zoom with explicit control over lens stickiness,
     * then re-submits the repeating preview request so the change is applied
     * live. If the target crosses a physical-lens threshold, the lens switch
     * is triggered and the preview update is deferred until the new lens
     * reopens.
     *
     * @param ratio  target effective zoom ratio (may be &lt; 1.0 for ultra-wide)
     * @param focusX normalized focus X in [0,1]
     * @param focusY normalized focus Y in [0,1]
     * @param sticky true for detent snap + hysteresis (pinch), false for smooth zoom (slider).
     *               Stickiness is always bypassed in video mode.
     */
    public void setZoom(float ratio, float focusX, float focusY, boolean sticky) {
        if (mVideoAttempt != null && mIsRecordingVideo) {
            cancelLogicalZoom();
            applyRecordingZoom(ratio, focusX, focusY);
            return;
        }
        // A saved-mode recall zooms away from the lens now active; checking that lens would
        // cancel the recall itself. The target lens is still checked by setTargetZoom below.
        if (isVideoLogicalActive() && !isSavedModeRecallPending()
                && !allowCameraChange(zoomController.getActiveLensId())) return;
        float previousRatio = zoomController.getZoomRatio();
        cancelLogicalZoom();
        String switchTo = zoomController.setTargetZoom(ratio, focusX, focusY, sticky && !isVideoMode(),
                this::allowCameraChange);
        if (switchTo != null) {
            requestLensSwitch(switchTo);
            return;
        }
        if (previousRatio != zoomController.getZoomRatio()) clearSubjectFocusOwnership();
        if (mPreviewRequestBuilder != null) {
            applyZoom(mPreviewRequestBuilder);
            rebuildPreviewBuilder();
        }
    }

    /** Called by the UI thread and, during a glide or pull, by the frame thread. */
    private void applyRecordingZoom(float ratio, float focusX, float focusY) {
        synchronized (mVideoLock) {
            applyRecordingZoomLocked(ratio, focusX, focusY);
        }
    }

    private void applyRecordingZoomLocked(float ratio, float focusX, float focusY) {
        VideoAttempt recording = mVideoAttempt;
        if (recording == null || !mIsRecordingVideo || !recording.started || recording.closing
                || recording.input.qualification || recording.session != mCaptureSession
                || mPreviewRequestBuilder == null) return;
        float before = zoomController.getZoomRatio();
        zoomController.recordingZoom(ratio, focusX, focusY, recordingLogicalZoom());
        if (zoomController.getZoomRatio() != before) {
            clearSubjectFocusOwnership();
            applyZoom(mPreviewRequestBuilder);
            rebuildPreviewBuilder();
            float after = zoomController.getZoomRatio();
            mMainHandler.post(() -> cameraEventsListener.onRecordingZoom(after));
        }
    }

    /**
     * Glides a running take to a ratio. Interpolating the logarithm keeps the apparent zoom
     * speed even, so 1x to 2x takes as long as 4x to 8x.
     */
    public void rampRecordingZoom(float ratio) {
        cancelLogicalZoom();
        float to = Math.max(getMinZoom(), Math.min(getMaxZoom(), ratio));
        float from = zoomController.getZoomRatio();
        if (!(from > 0f) || !(to > 0f) || Math.abs(to - from) < 1e-4f) return;
        startZoomRamp(from, to, value -> applyRecordingZoom(value, 0.5f, 0.5f), null);
    }

    /** Drives zoom glides and pulls. */
    private void onZoomFrame(TotalCaptureResult result, long timestampNs) {
        mPullGate.frame(timestampNs);
        Runnable pull = mNextZoomFrame.getAndSet(null);
        if (pull != null) pull.run();
        ZoomRamp ramp = mZoomRamp;
        if (ramp != null) stepZoomRamp(ramp, timestampNs);
    }

    /** Clock for a zoom pull: it advances with delivered frames. */
    public long zoomPullClockNanos() {
        return mPullGate.clockNanos();
    }

    /** Runs a zoom pull step on the frame thread after the next delivered frame. */
    public void onNextZoomFrame(Runnable step) {
        mNextZoomFrame.set(step);
    }

    /** One step of a zoom pull. A take is updated at once; the preview goes through the UI thread. */
    public void pullZoom(float ratio) {
        if (ratio == zoomController.getZoomRatio()) return;
        if (mVideoAttempt != null && mIsRecordingVideo) applyRecordingZoom(ratio, 0.5f, 0.5f);
        else mMainHandler.post(() -> setZoom(ratio, 0.5f, 0.5f, false));
    }

    private void startZoomRamp(float from, float to, java.util.function.Consumer<Float> step,
                               Runnable end) {
        mZoomRampStep = step;
        mZoomRampEnd = end;
        mZoomRamp = new ZoomRamp(from, to, zoomRampMillis(from, to));
    }

    /** Runs on the frame thread: a hop to the UI thread makes frames repeat a zoom, then leap. */
    private void stepZoomRamp(ZoomRamp ramp, long timestampNs) {
        synchronized (mVideoLock) {
            // A cancel cannot land between this check and the step.
            if (mZoomRamp != ramp) return;
            mZoomRampStep.accept(ramp.advance(timestampNs));
            if (mZoomRamp == ramp && ramp.done()) {
                mZoomRamp = null;
                if (mZoomRampEnd != null) mMainHandler.post(mZoomRampEnd);
            }
        }
    }

    /** About 600 ms per doubling, within 300 ms to 2.2 s. */
    static long zoomRampMillis(float from, float to) {
        double doublings = Math.abs(Math.log(to / from) / Math.log(2));
        return Math.max(300L, Math.min(2_200L, Math.round(600 * doublings)));
    }

    /** Effective zoom (what the indicator and pinch gesture operate on). */
    public float getZoomRatio() {
        return zoomController.getZoomRatio();
    }

    /**
     * True when the ratio sits exactly on a lens native zoom (within epsilon)
     * and the indicator should hide: any physical lens native, or any logical
     * member native in video logical mode.
     */
    public boolean isZoomOnNative(float ratio) {
        try {
            if (isVideoLogicalActive()) {
                List<LogicalCameraResolver.Member> members = getEffectiveLogicalMembers();
                if (members != null && !members.isEmpty()) {
                    for (LogicalCameraResolver.Member m : members) {
                        if (m != null && Math.abs(m.zoomFactor - ratio) <= 1e-4f) return true;
                    }
                    return false;
                }
            }
            return zoomController.isNativeZoom(ratio);
        } catch (Exception e) {
            return false;
        }
    }

    /** Native ratio of each lens of the active facing, widest first. */
    public float[] getNativeZooms() {
        return zoomController.nativeZooms();
    }

    /** Minimum effective zoom of the active facing's lens set. */
    public float getMinZoom() {
        if (mIsRecordingVideo) return zoomController.recordingMin(recordingLogicalZoom());
        return zoomController.getMinZoom();
    }

    /** Maximum effective zoom of the active facing's lens set. */
    public float getMaxZoom() {
        if (mIsRecordingVideo) return zoomController.recordingMax(recordingLogicalZoom());
        return zoomController.getMaxZoom();
    }

    private boolean recordingLogicalZoom() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && isVideoLogicalActive();
    }

    /** True when zoom is locked to the current lens (no auto lens-switch on zoom). */
    public boolean isLensSwitchLocked() {
        return zoomController.isLensSwitchLocked();
    }

    public void setLensSwitchLocked(boolean locked) {
        zoomController.setLensSwitchLocked(locked);
    }

    public void resetZoom() {
        clearSubjectFocusOwnership();
        cancelLogicalZoom();
        zoomController.resetToActiveLensNative();
        if (mPreviewRequestBuilder != null) {
            applyZoom(mPreviewRequestBuilder);
            rebuildPreviewBuilder();
        }
    }

    /**
     * Builds the physical-lens model for the zoom controller from the lens data
     * map, restricted to a single facing, and marks the currently open lens.
     *
     * @param lensDataMap  cameraId -> CameraLensData (all facing lens metadata)
     * @param activeFacing the LENS_FACING_* of the currently open camera
     */
    public void configureZoomLenses(Map<String, CameraLensData> lensDataMap, int activeFacing) {
        cancelLogicalZoom();
        mLogicalRenderRatio = 0f;
        mLogicalMemberPhysical = null;
        mActiveLogicalMemberId = null;
        List<ZoomController.LensEntry> entries = new ArrayList<>();
        if (lensDataMap != null) {
            for (Map.Entry<String, CameraLensData> e : lensDataMap.entrySet()) {
                CameraLensData lens = e.getValue();
                if (lens.getFacing() != activeFacing) continue;
                entries.add(new ZoomController.LensEntry(
                        e.getKey(), lens.getZoomFactor(), readMaxDigitalZoom(e.getKey())));
            }
        }
        zoomController.setLenses(entries);
        zoomController.setActiveLens(PhotonCamera.getSettings().mCameraID);
    }

    /**
     * Applies the In-Sensor Zoom (ISZ) CaptureRequest key when the currently
     * active camera id is an ISZ virtual lens. The key makes the physical sensor
     * perform the zoom in-sensor; the zoom ratio is informational only (it only
     * composes the displayed zoom factor) so no crop is applied here.
     *
     * @param builder    the request builder being configured (preview or capture)
     * @param physicalID the physical camera id for the session
     */
    private void applyIszIfActive(CaptureRequest.Builder builder, String physicalID) {
        try {
            String cameraId = PhotonCamera.getSettings().mCameraID;
            if (builder == null || cameraId == null || !CameraManager2.isIszVirtual(cameraId)) return;
            int sensorId = -1;
            try {
                sensorId = Integer.parseInt(physicalID);
            } catch (NumberFormatException ignored) {
                return;
            }
            SpecificSettingSensor isz = PhotonCamera.getSpecificSensor().getIszForSensor(sensorId);
            if (isz == null || isz.iszKey == null) return;
            // Apply a copy so the shared SensorSpecifics config is not mutated.
            VendorTagUtils.TunableKey key = new VendorTagUtils.TunableKey(
                    isz.iszKey.type, isz.iszKey.name, VendorTagUtils.TunableKey.classForValueType(isz.iszKey.valueType), isz.iszKey.parseValue());
            Log.d(TAG, "Applying ISZ key " + key.name + " = " + key.value + " (" + key.valueType + ") for sensor " + sensorId);
            VendorTagUtils.applyTunableKeys(builder, Collections.singletonList(key), physicalID);
        } catch (Exception e) {
            Log.d(TAG, "applyIszIfActive: " + Log.getStackTraceString(e));
        }
    }

    /** Reads the max digital zoom for a (possibly composite) camera id. */
    private float readMaxDigitalZoom(String cameraId) {
        String physical = cameraId;
        if (cameraId != null && cameraId.contains("-")) {
            physical = cameraId.split("-")[1];
        }
        CameraCharacteristics chars = mCameraCharacteristicsMap.get(physical);
        if (chars == null) return 1f;
        Float max = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM);
        if (max == null || !Float.isFinite(max) || max < 1f) {
            Log.w(TAG, "Missing valid digital zoom limit for camera " + cameraId + "; native zoom only");
            return 1f;
        }
        return max;
    }

    /** Manual focus/ISO/shutter must not leak into Auto on a zoom-driven lens change. */
    private void resetManualForLensChange() {
        ManualModeConsole console = manualModeConsole;
        var model = console == null ? null : console.getManualParamModel();
        if (model == null || !model.isManualMode()) return;
        Log.d(TAG, "Auto restored (zoom lens switch): dropping manual focus/ISO/shutter");
        runOnMain(() -> model.reset(true));
    }

    /** Handles a physical lens switch requested by the zoom controller. */
    private void requestLensSwitch(String cameraId) {
        if (!allowCameraChange(cameraId)) return;
        clearSubjectFocusOwnership();
        resetManualForLensChange();
        cancelLogicalZoom();
        if (cameraId != null && LogicalCameraResolver.isMemberId(cameraId) && isVideoLogicalActive()) {
            applyLogicalMemberSwitch(cameraId);
            return;
        }
        Log.d(TAG, "requestLensSwitch -> " + cameraId);
        enqueueLensSwitch(cameraId, true);
    }

    /**
     * Masks the physical sensor's readout-mode switch when changing onto an
     * ISZ virtual lens: the presented frame stays frozen while newly arrived
     * frames are latched-and-dropped on the GL thread until the sensor has
     * settled, then live rendering resumes on its own. The pipeline is never
     * gated, so this mask cannot stall or wedge the preview; a tracking flag
     * left over with no frames is inert and reset by the next arm.
     *
     * <p>Arms only for genuine lens changes onto a virtual lens (zoom-driven
     * or manual). Everything else leaves any in-flight tracking to finish (or
     * reset) on its own.
     */
    private void armOrCancelIszTransition() {
        String targetId = PhotonCamera.getSettings().mCameraID;
        boolean switchingLens = zoomDrivenLensSwitch
                || (targetId != null && !targetId.equals(zoomController.getActiveLensId()));
        if (targetId != null && CameraManager2.isIszVirtual(targetId) && switchingLens && mTextureView != null) {
            mTextureView.beginPreviewSettleTracking();
        }
    }

    public boolean isZoomDrivenLensSwitch() {
        return zoomDrivenLensSwitch;
    }

    public void clearZoomDrivenLensSwitch() {
        zoomDrivenLensSwitch = false;
    }

    /**
     * Configures the necessary {@link Matrix} transformation to `mTextureView`.
     * This method should be called after the camera preview size is determined in
     * setUpCameraOutputs and also the size of `mTextureView` is fixed.
     *
     * @param viewWidth  The width of `mTextureView`
     * @param viewHeight The height of `mTextureView`
     */
    private void configureTransform(int viewWidth, int viewHeight) {
        configureTransform(viewWidth, viewHeight, openToken.get());
    }

    private void configureTransform(int viewWidth, int viewHeight, int token) {
        if (null == mTextureView || null == mPreviewSize) {
            return;
        }
        updatePreviewTransform(token, true);
    }

    /** Presentation only: does not replace requests, consumers, recording or RAW owners. */
    public void onDisplayRotationChanged() {
        updatePreviewTransform(openToken.get(), false);
    }

    private void updatePreviewTransform(int token, boolean updateMirror) {
        final GLPreview preview = mTextureView;
        final Activity owner = activity;
        if (preview == null || owner == null) return;
        runOnMain(CameraBootTiming.asyncBoundary(CameraBootTiming.PREVIEW_UI_TRANSFORM, token, () -> {
            if (token != openToken.get() || !isCameraResumed || mSubjectClosing
                    || mTextureView != preview || activity != owner || owner.isDestroyed()) return;
            var windowManager = owner.getWindowManager();
            if (windowManager == null || windowManager.getDefaultDisplay() == null) return;
            int rotation = windowManager.getDefaultDisplay().getRotation();
            preview.setDisplayOrientation(mSensorOrientation, rotation);
            View frame = owner.findViewById(R.id.viewfinder_frame);
            if (frame != null) frame.requestLayout();
            if (updateMirror) updatePreviewMirror();
        }));
    }

    private void updatePreviewMirror() {
        if (mTextureView == null || mCameraCharacteristics == null) {
            return;
        }
        Integer facing = mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING);
        boolean mirror = facing != null && facing == CameraCharacteristics.LENS_FACING_FRONT;
        mTextureView.setMirror(mirror);
    }

    private ArrayList<Size> getAllTargets(){
        CameraCharacteristics characteristics =  this.mCameraCharacteristicsMap.get(physicalID);
        StreamConfigurationMap map = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        ArrayList<Size> allTargets = new ArrayList<>();

        Size[] targetSizes = map.getOutputSizes(mTargetFormat);
        if(targetSizes != null)
            allTargets.addAll(Arrays.asList(targetSizes));
        if(PhotonCamera.getSettings().QuadBayer) {
            useMaximumResolutionKey = false;
            int[] capabilities = characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            for (int capability : capabilities) {
                if (capability == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR) {
                    Size arraySize = null;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        arraySize = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION);
                    }
                    if(arraySize != null) {
                        useMaximumResolutionKey = true;
                        allTargets.add(arraySize);
                    }
                }
            }
            if(!useMaximumResolutionKey) {
                Size[] highResSizes = map.getHighResolutionOutputSizes(mTargetFormat);
                // Extend targetSizes with high resolution sizes
                if (highResSizes != null && highResSizes.length > 0) {
                    allTargets.addAll(Arrays.asList(highResSizes));
                }
                var keys = CameraReflectionApi.getCameraCharacteristicsKeys(characteristics, null, true);
                for (Object keyObj : keys) {
                    try {
                        if (keyObj instanceof CameraCharacteristics.Key<?>) {
                            CameraCharacteristics.Key<?> key = (CameraCharacteristics.Key<?>) keyObj;
                            if (key.getName().contains("StreamConfigurations")) {
                                Object res = characteristics.get(key);
                                int[] vals = (int[]) res;
                                for (int i = 0; i < vals.length; i += 4) {
                                    int format = vals[i];
                                    int width = vals[i + 1];
                                    int height = vals[i + 2];
                                    if (format == mTargetFormat) {
                                        allTargets.add(new Size(width, height));
                                        Log.d(TAG, "Added custom resolution(" + key.getName() + "):" + width + " " + height);
                                    }
                                }
                            }
                            if(key.getName().contains("raw.size")) {
                                Object res = characteristics.get(key);
                                if (res instanceof Size) {
                                    allTargets.add((Size) res);
                                    Log.d(TAG, "Added custom raw size(" + key.getName() + "):" + ((Size) res).getWidth() + " " + ((Size) res).getHeight());
                                }
                                if(res instanceof int[]) {
                                    int[] arr = (int[]) res;
                                    for(int i =0; i< arr.length; i+=2) {
                                        allTargets.add(new Size(arr[i], arr[i+1]));
                                        Log.d(TAG, "Added custom raw size(" + key.getName() + "):" + arr[i] + " " + arr[i+1]);
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        return allTargets;
    }
    /**
     * Requests a camera restart (manual lens pill/flip, settings or mode
     * change). Restarts are serialized and coalesced with zoom-driven lens
     * switches so a change made mid-pinch can never overlap an in-flight
     * close/open cycle.
     */
    public void restartCamera() {
        synchronized (mVideoLock) { clearIntervalManualRecovery(); }
        Log.d(TAG, "restartCamera() called from \"" + Thread.currentThread().getName() + "\" Thread");
        cancelLogicalZoom();
        enqueueLensSwitch(PhotonCamera.getSettings().mCameraID, false);
    }

    /** Covers the preview synchronously on the UI thread, before any camera work. */
    public void blackoutNow() {
        if (previewBlackout != null && mTextureView != null) {
            Log.d(TAG, "BLACKOUT_TAP uptime=" + SystemClock.uptimeMillis());
            previewBlackout.begin();
        }
    }

    public void beginSavedModePreviewCover() {
        if (previewBlackout != null) previewBlackout.beginSavedModeRecall();
    }

    public void finishSavedModePreviewCover() {
        if (previewBlackout != null) previewBlackout.finishSavedModeRecall();
    }

    public void beginPreviewModeChange() {
        blackoutNow();
        synchronized (mVideoLock) {
            if (mTextureView == null) return;
            mPreviewImageChangeGeneration = mTextureView.beginPreviewImageChange();
            mPreviewImageChangeToken = -1;
            mPreviewImageChangeAfterToken = openToken.get();
            mPreviewImageTimestampErrorReported = false;
            mPreviewImageHandoffDiagnosticReported = false;
        }
    }

    /** Which pipeline the running recording uses: hyperlapse, video, timelapse or none. */
    public String activeRecordPath() {
        VideoAttempt attempt = mVideoAttempt;
        if (attempt != null && mIsRecordingVideo) return attempt.input.hyperlapse ? "hyperlapse" : "video";
        if (getTimelapseCaptureState().active()) return "timelapse";
        return "none";
    }

    /** File name of the clip being recorded, for debug tooling that must delete exactly its own clip. */
    public String activeRecordOutputName() {
        VideoAttempt attempt = mVideoAttempt;
        File out = attempt == null || !mIsRecordingVideo ? null : attempt.output;
        return out == null ? null : out.getName();
    }

    /** True once a settled preview session exists, so a recording can start without racing a reconfigure. */
    public boolean isVideoStartReady() {
        return mCaptureSession != null && !mIsRecordingVideo && isCameraResumed
                && !mSubjectClosing && videoStartSlotAvailable()
                && !previewFrameWatchdog.active() && !reconfigureWatchdog.active();
    }

    public boolean isLivePreviewChangePending() {
        return mTextureView != null && mTextureView.isLivePreviewChangePending();
    }

    public Rect previewMeteringCrop(Rect crop) {
        synchronized (mVideoLock) {
            if (crop == null || mBufferSize == null || isLivePreviewChangePending()) return null;
            return centeredPreviewCrop(crop, mBufferSize.getHeight(), mBufferSize.getWidth());
        }
    }

    static Rect centeredPreviewCrop(Rect crop, int width, int height) {
        if (crop == null || crop.isEmpty() || width <= 0 || height <= 0) return null;
        int fittedWidth = (int) Math.min(crop.width(), (long) crop.height() * width / height);
        int fittedHeight = (int) Math.min(crop.height(), (long) crop.width() * height / width);
        int left = crop.left + (crop.width() - fittedWidth) / 2;
        int top = crop.top + (crop.height() - fittedHeight) / 2;
        return new Rect(left, top, left + fittedWidth, top + fittedHeight);
    }

    public boolean trySwitchIdlePreview(CameraMode previous, CameraMode targetMode) {
        if (!ordinaryIdleMode(previous) || !ordinaryIdleMode(targetMode) || previous == targetMode) return false;
        synchronized (mVideoLock) {
            // A saved still resolution must be backed by the reader for that resolution.
            if (mImageReaderHiRes != null) return false;
            if (targetMode == CameraMode.PHOTO) {
                var resolution = PhotoResolutionOptions.parse(PreferenceKeys.getPhotoResolution());
                Size expected = resolution.width > 0 && !resolution.maxRes
                        ? new Size(resolution.width, resolution.height) : getAutomaticRawSize();
                if (resolution.maxRes || !Objects.equals(expected, getConfiguredRawSize())) return false;
            }
            if (!isCameraResumed || mSubjectClosing || mCameraDevice == null
                    || mCaptureSession == null || mCaptureSession != mIdleDualSession
                    || !mIdleDualHasResult || !mIdleBaselineReady
                    || mTextureView == null || !mTextureView.canSwitchLivePreview()
                    || mIdleDualToken != openToken.get() || mVideoAttempt != null
                    || mCameraOpening.get() || lensSwitchScheduler.isActive()
                    || (mPreviewImageChangeGeneration != 0
                    && mTextureView.isPreviewImageChangePending(mPreviewImageChangeGeneration))
                    || isProcessing || burst || onUnlimited || RawCaptureOwner.busy()
                    || IntervalCaptureSequence.processBusy()
                    || (activeNightSaver != null && activeNightSaver.hasPendingNightCapture())) {
                Log.w(TAG, "LIVE_MODE fallback reason=1");
                return false;
            }
            try {
                if (mLiveModeGeneration != 0 && isLivePreviewChangePending())
                    traceLiveMode(7, 0, 0, -1, false);
                mLiveBeginNs = SystemClock.elapsedRealtimeNanos();
                if (previewBlackout != null && mTextureView != null) {
                    previewBlackout.begin();
                    previewBlackout.endIn(1000);
                }
                PhotonCamera.getSettings().selectedMode = targetMode;
                CameraFragment.mSelectedMode = targetMode;
                boolean video = targetMode == CameraMode.VIDEO;
                mBufferSize = video ? mIdleVideoSize : mIdlePhotoSize;
                surface = video ? mIdleVideoSurface : mIdlePhotoSurface;
                mPreviewSize = getTextureOutputSize(getSafeDisplay(), targetMode);
                mLiveModeGeneration = mTextureView.beginLivePreviewChange(video ? 1 : 0,
                        mPreviewSize.getHeight(), mPreviewSize.getWidth());
                if (mLiveModeGeneration == 0) throw new IllegalStateException("Live renderer is unavailable");
                mLiveModeCommitted = false;
                mPreviewImageChangeGeneration = 0;
                rememberLiveOwners();
                mLiveTraceSwitches++;
                mLiveTraceRecords = mLiveDrawSamples = mLiveTimestampNext = mLiveResultSamples
                        = mLivePendingDrawSamples = 0;
                mLiveTimestampErrorReported = false;
                java.util.Arrays.fill(mLiveTimestamps, 0);
                traceLiveMode(1, 0, 0, -1, false);
                View frame = activity.findViewById(R.id.viewfinder_frame);
                if (frame instanceof ViewfinderFrameView) {
                    // Hide only scene annotations while the old feed stays live in its old fit.
                    frame.setAlpha(0f);
                    ((ViewfinderFrameView) frame).setAspectRatio(
                            mPreviewSize.getHeight(), mPreviewSize.getWidth());
                }
                if (mTouchFocus != null) mTouchFocus.onPreviewModeChanged();
                setCaptureRequestBuilder();
                mSubjectSession = mCaptureSession;
                mSubjectSessionBuilder = mPreviewRequestBuilder;
                mSubjectSessionToken = openToken.get();
                configureRepeatingPreviewBuilder(false);
                mPreviewInputRequest = buildPreviewRequest();
                submitVideoRepeating();
                if (!video) unlockFocus();
                if (paramController != null) paramController.setupPreview();
                return true;
            } catch (CameraAccessException | IllegalStateException | IllegalArgumentException error) {
                Log.e(TAG, "LIVE_MODE fallback reason=2", error);
                retireIdlePreview();
                return false;
            }
        }
    }

    private static boolean ordinaryIdleMode(CameraMode mode) {
        return mode == CameraMode.PHOTO || mode == CameraMode.VIDEO;
    }

    private void rememberLiveOwners() {
        mLiveDevice = mCameraDevice;
        mLiveSession = mCaptureSession;
        mLivePhotoConsumer = mTextureView.getSurfaceTexture();
        mLiveVideoConsumer = mTextureView.getSecondarySurfaceTexture();
        mLiveOuterWidth = mTextureView.getWidth();
        mLiveOuterHeight = mTextureView.getHeight();
        mLiveStartSessionAttempts = mLiveSessionAttempts;
        mLiveStartResizes = mLiveResizes;
        mLiveStartTeardowns = mLiveTeardowns;
        mLiveStartBlackDraws = mTextureView.getBlackPreviewDraws();
    }

    private void configureRepeatingPreviewBuilder(boolean strict) {
        if (physicalProviderProbeActive()) {
            providerProbe.apply(mPreviewRequestBuilder);
            return;
        }
        resetPreviewAEMode();
        applyAeMeteringRegions(mPreviewRequestBuilder);
        Camera2ApiAutoFix.applyPrev(mPreviewRequestBuilder);
        VendorTagUtils.builderSessionApply(mPreviewRequestBuilder, false,
                useMaximumResolutionKey && !mHighSpeedRecording, getTunablePhysicalId());
        try {
            if (isVideoMode()) com.particlesdevs.photoncamera.settings.TunableKeyManager
                    .applyVideoTunableKeys(mPreviewRequestBuilder, getTunablePhysicalId(),
                            mVideoHdrActive && mIsRecordingVideo);
        } catch (Exception error) {
            if (strict) throw DiagnosticWriteScope.unsupportedRead("configured.videoTunables", error);
            Log.w(TAG, "video tunable keys failed", error);
        }
        applyIszIfActive(mPreviewRequestBuilder, physicalID);
        if (!mIsRecordingVideo && !isVideoMode()) {
            try {
                mPreviewRequestBuilder.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
                        CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON);
            } catch (Exception error) {
                Log.d(TAG, "Failed to set LENS_SHADING_MAP_MODE_ON for ZSL mode:" + Log.getStackTraceString(error));
            }
        }
        applyOisMode(mPreviewRequestBuilder, false);
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, getSelectedFpsRange());
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        applyRawlessProviderAutofocus(mPreviewRequestBuilder);
    }

    private void onLivePreviewDraw(long generation, long timestamp, boolean committed, boolean fresh,
                                   long revision, int sequence, long resultNs, long drawNs) {
        synchronized (mVideoLock) {
            boolean baseline = mLiveModeGeneration == 0 && generation == mIdleBaselineGeneration
                    && !mIdleBaselineReady;
            if (generation == 0 || (!baseline && generation != mLiveModeGeneration) || !isCameraResumed
                    || mSubjectClosing || mIdleDualSession != mCaptureSession
                    || mIdleDualToken != openToken.get()) return;
            if (!committed) {
                for (int i = 0; i < mLiveTimestamps.length; i++) {
                    if (mLiveTimestamps[i] == timestamp) {
                        revision = mLiveRevisions[i];
                        sequence = mLiveSequences[i];
                        resultNs = mLiveResultTimes[i];
                        break;
                    }
                }
            }
            boolean current = revision > 0 && revision == mPreviewRequestSerial && resultNs > 0
                    && resultNs <= drawNs && Objects.equals(sequence, mRepeatingSequenceIds.get(mCaptureSession))
                    && subjectTargetsQualified();
            if (baseline) {
                if (!current || isLivePreviewChangePending()) return;
                mIdleBaselineReady = true;
                if (mIdleBaselineTraceCount++ < 16) {
                    traceLiveMode(2, timestamp, revision, sequence, false, resultNs, drawNs);
                    traceLiveMode(0, timestamp, revision, sequence, fresh, resultNs, drawNs);
                }
                return;
            }
            if (committed) {
                if (!current || isLivePreviewChangePending()) return;
                mLiveModeCommitted = true;
                if (previewBlackout != null) previewBlackout.onFrame();
                final int token = openToken.get();
                runOnMain(() -> {
                    synchronized (mVideoLock) {
                        if (!isCameraResumed || token != openToken.get()
                                || generation != mLiveModeGeneration || isLivePreviewChangePending()) return;
                        View frame = activity.findViewById(R.id.viewfinder_frame);
                        if (frame != null) frame.setAlpha(1f);
                    }
                });
            }
            if (committed) {
                mLiveDrawSamples = 1;
                traceLiveMode(2, timestamp, revision, sequence, false, resultNs, drawNs);
                traceLiveMode(3, timestamp, revision, sequence, fresh, resultNs, drawNs);
            } else if (fresh && isLivePreviewChangePending()) {
                if (mLivePendingDrawSamples++ < 2)
                    traceLiveMode(6, timestamp, revision, sequence, true, resultNs, drawNs);
            } else if (fresh && current && mLiveDrawSamples++ < 4) {
                traceLiveMode(4, timestamp, revision, sequence, true, resultNs, drawNs);
            }
        }
    }

    private void traceLiveMode(int event, long timestamp, long revision, int sequence, boolean fresh) {
        traceLiveMode(event, timestamp, revision, sequence, fresh, 0, 0);
    }

    private void traceLiveMode(int event, long timestamp, long revision, int sequence, boolean fresh,
                               long resultNs, long drawNs) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || mLiveTraceSwitches > 16 || mLiveTraceRecords++ >= 12) return;
        android.util.Log.i("PhotonSwitch", "g=" + (mLiveModeGeneration == 0
                ? mIdleBaselineGeneration : mLiveModeGeneration) + " e=" + event
                + " run=" + startupRun
                + " mode=" + PhotonCamera.getSettings().selectedMode.ordinal()
                + " open=" + openToken.get() + " same_device=" + (mLiveDevice == mCameraDevice ? 1 : 0)
                + " same_session=" + (mLiveSession == mCaptureSession ? 1 : 0)
                + " same_consumer=" + (mLivePhotoConsumer == mTextureView.getSurfaceTexture()
                && mLiveVideoConsumer == mTextureView.getSecondarySurfaceTexture() ? 1 : 0)
                + " same_outer=" + (mLiveOuterWidth == mTextureView.getWidth()
                && mLiveOuterHeight == mTextureView.getHeight() ? 1 : 0)
                + " sessions=" + (mLiveSessionAttempts - mLiveStartSessionAttempts)
                + " resizes=" + (mLiveResizes - mLiveStartResizes)
                + " teardown=" + (mLiveTeardowns - mLiveStartTeardowns)
                + " black=" + (mTextureView.getBlackPreviewDraws() - mLiveStartBlackDraws)
                + " ts=" + timestamp + " rev=" + revision + " seq=" + sequence
                + " fresh=" + (fresh ? 1 : 0) + " start_ns=" + mLiveBeginNs
                + " result_ns=" + resultNs + " draw_ns=" + drawNs
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    private void retireIdlePreview() {
        synchronized (mVideoLock) {
            if (mIdleDualSession != null) mLiveTeardowns++;
            if (mLiveModeGeneration != 0 && mTextureView != null) traceLiveMode(5, 0, 0, -1, false);
            mLiveModeGeneration = 0;
            mIdleDualSession = null;
            mIdleDualHasResult = false;
            mIdleBaselineGeneration = 0;
            mIdleBaselineReady = mLiveModeCommitted = false;
            mLiveBeginNs = 0;
            mIdleDualToken = -1;
            if (mTextureView != null) {
                mTextureView.retireLivePreview();
                mTextureView.setLivePreviewListener(null);
            }
            runOnMain(() -> {
                synchronized (mVideoLock) {
                    if (mLiveModeGeneration != 0) return;
                    View frame = activity.findViewById(R.id.viewfinder_frame);
                    if (frame != null) frame.setAlpha(1f);
                }
            });
            mLiveDevice = null;
            mLiveSession = null;
            mLivePhotoConsumer = mLiveVideoConsumer = null;
        }
    }

    private void releaseIdlePreviewExtras(Surface released) {
        retireIdlePreview();
        if (mIdlePhotoSurface != null && mIdlePhotoSurface != released) mIdlePhotoSurface.release();
        if (mIdleVideoSurface != null && mIdleVideoSurface != released) mIdleVideoSurface.release();
        mIdlePhotoSurface = mIdleVideoSurface = null;
        mBuildingIdleDual = false;
    }

    private void fallbackIdleDual(int token, int reason) {
        Log.w(TAG, "LIVE_MODE fallback reason=" + reason);
        mIdleDualRejectedToken = token;
        Surface retiring = surface;
        if (retiring != null) retiring.release();
        releaseIdlePreviewExtras(retiring);
        surface = null;
        mTextureView.activateDualPreview(false, 0);
        createCameraPreviewSessionLocked(false);
    }

    /**
     * Queues a camera (re)start. Only one close/open cycle runs at a time;
     * requests arriving mid-cycle update a pending target (last request wins).
     *
     * @param cameraId   target (possibly composite) camera id
     * @param zoomDriven true for a zoom-driven lens switch; false for a manual
     *                   restart (which must re-run the setup path even when
     *                   the lens id is unchanged)
     */
    private void enqueueLensSwitch(String cameraId, boolean zoomDriven) {
        enqueueLensSwitch(cameraId, zoomDriven, false);
    }

    private void enqueueLensSwitch(String cameraId, boolean zoomDriven, boolean intervalRecovery) {
        boolean start;
        synchronized (mVideoLock) {
            if (!allowCameraChange(cameraId)) return;
            if (!intervalRecovery) clearIntervalManualRecovery();
            cancelLogicalZoom();
            start = lensSwitchScheduler.request(cameraId, zoomDriven);
        }
        if (start) {
            scheduleCycleStart();
        }
    }

    private void runOnMain(Runnable r) {
        DiagnosticWriteScope.submit(task -> {
            // Restart teardown can join callbacks that need this monitor.
            if (Looper.myLooper() == Looper.getMainLooper() && !Thread.holdsLock(mVideoLock)) task.run();
            else handlerExecutor(mMainHandler).execute(task);
        }, r);
    }

    /**
     * Starts a queued cycle once no other open is in flight. A cold open issued
     * by {@link #openCamera(int, int)} temporarily owns the device slot; the
     * cycle waits (briefly) for it to complete instead of opening a second
     * device on top of it, which is what crashes the camera service.
     */
    private void scheduleCycleStart() {
        runOnMain(() -> {
            if (!isCameraResumed) {
                lensSwitchScheduler.cancel();
                return;
            }
            if (mCameraOpening.get()) {
                if (cycleStartRequestedMs == 0L) {
                    cycleStartRequestedMs = SystemClock.elapsedRealtime();
                }
                if (SystemClock.elapsedRealtime() - cycleStartRequestedMs > CYCLE_WAIT_TIMEOUT_MS) {
                    // The in-flight open is taking too long. Stop polling but
                    // keep the request queued: if the open ever completes, its
                    // callback promotes the request; if it fails, the error
                    // path does. This avoids dropping a pinch and leaving the
                    // zoom state anchored to a lens that never opened.
                    Log.w(TAG, "scheduleCycleStart(): in-flight open still busy, deferring to its callback");
                    cycleStartRequestedMs = 0L;
                    cycleStartScheduled = false;
                    return;
                }
                if (!cycleStartScheduled) {
                    cycleStartScheduled = true;
                    mMainHandler.postDelayed(() -> {
                        cycleStartScheduled = false;
                        scheduleCycleStart();
                    }, CYCLE_WAIT_MS);
                }
                return;
            }
            cycleStartScheduled = false;
            cycleStartRequestedMs = 0L;
            LensSwitchScheduler.Request req = lensSwitchScheduler.beginNext();
            if (req != null) runLensSwitchCycle(req);
        });
    }

    /**
     * Closes the current session/device and schedules the open of {@code req}
     * after the HAL settle delay. Runs on the main thread; only one such cycle
     * can be active because the scheduler only promotes a request when idle.
     */
    @SuppressLint("MissingPermission")
    private void runLensSwitchCycle(LensSwitchScheduler.Request req) {
        Log.d(TAG, "runLensSwitchCycle(" + req + ") from \"" + Thread.currentThread().getName() + "\"");
        if (!isCameraResumed) {
            lensSwitchScheduler.cancel();
            return;
        }
        if (!allowCameraChange(req.cameraId)) {
            lensSwitchScheduler.cancel();
            return;
        }
        if (previewBlackout != null && mTextureView != null && !req.zoomDriven)
            previewBlackout.begin();
        prepareProviderRecoveryForCamera(req.cameraId);
        mHiResFailedFor = null;
        PreferenceKeys.setCameraID(req.cameraId);
        zoomDrivenLensSwitch = req.zoomDriven;
        armOrCancelIszTransition();
        CameraFragment.mSelectedMode = PhotonCamera.getSettings().selectedMode;
        boolean preserveInterval;
        synchronized (mVideoLock) {
            preserveInterval = intervalManualRecovery != null && req.attempt == 0
                && PhotonCamera.getCaptureController() == this
                && intervalManualRecovery.bind(manualModeConsole, activity.findViewById(R.id.textureHolder),
                        req.cameraId, PhotonCamera.getSettings().selectedMode,
                        openToken.get(), lensSwitchScheduler.generation());
            if (!preserveInterval) clearIntervalManualRecovery();
        }
        if (paramController != null && !preserveInterval) {
            paramController.onCameraChanged();
        }
        final int token = openToken.incrementAndGet(); // invalidate callbacks of any previous open
        mCameraOpening.set(false); // the device is closed below before reopening
        boolean locked = false;
        try {
            locked = mCameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS);
            if (!locked) {
                // Never block the UI thread forever on a stuck open/close lock:
                // abort this cycle and let the scheduler idle out.
                Log.e(TAG, "runLensSwitchCycle(): lock timeout, aborting cycle");
                lensSwitchScheduler.cancel();
                return;
            }
            closeCameraResourcesLocked();
            // Ordinary switches already invalidate the old session via openToken.
            // Keep its callback looper alive for Camera2's asynchronous onClosed.
            if (mRawCallbackOwner != null || RawCaptureOwner.busy() || DiagnosticWriteScope.blocksSetup()) {
                stopBackgroundThread();
            } else {
                synchronized (this) { mObjectLoop = false; }
            }
            lastCameraCloseMs = SystemClock.elapsedRealtime();
            cameraEventsListener.onCameraRestarted();
        } catch (Exception e) {
            Log.e(TAG, Log.getStackTraceString(e));
            // Do not crash on a lock hiccup: abort and let the next request retry.
            lensSwitchScheduler.cancel();
            return;
        } finally {
            if (locked) {
                try {
                    mCameraOpenCloseLock.release();
                } catch (Exception ignored) {
                    showToast("Failed to release camera");
                }
            }
        }
        startBackgroundThread();
        postDelayedOpen(token, req);
    }

    /** Closes the session, device, readers and surfaces. Caller holds the lock. */
    private void closeCameraResourcesLocked() {
        previewFrameWatchdog.cancel();
        simulatedBlackPreviewPending = false;
        if (mTextureView != null) mTextureView.setFirstPreviewFrameListener(null);
        abandonSafePreviewCapture(null);
        if (!intervalKeepAcrossClose) retireIntervalCapture();
        retireRawCapture();
        abortPendingNightCapture("Night camera resources replaced");
        synchronized (mVideoLock) {
            mSubjectFocus.invalidate();
            mPreviewProvenance.invalidate();
            mSubjectSession = null;
            mSubjectSessionBuilder = null;
            if (mVideoAttempt != null) {
                mVideoAttempt.rebuildPreview = false;
                finishVideoLocked(mVideoAttempt, false, "camera resources replaced");
            }
        }
        if (mCaptureSession != null) {
            mCaptureSession.close();
            replaceCaptureSession(null);
        }
        if (null != mCameraDevice) {
            mCameraDevice.close();
            mCameraDevice = null;
        }
        if (null != mImageReaderPreview) {
            if (!processingHoldsCamera()) {
                mImageReaderPreview.close();
                mImageReaderPreview = null;
            }
        }
        closeHiResReader();
        if (null != mImageReaderRaw) {
            if (!processingHoldsCamera() || intervalCapture.pending()) {
                closeRawReader();
            }
        }
        if (null != mPreviewRequestBuilder) {
            mPreviewRequestBuilder = null;
        }
        if (surface != null) {
            surface.release();
            releaseIdlePreviewExtras(surface);
            surface = null;
        } else releaseIdlePreviewExtras(null);
    }

    /**
     * Opens the queued target after a minimal settle delay. Zoom-driven sweeps keep
     * a short debounce window; explicit mode switches reopen immediately for fast response.
     */
    private void postDelayedOpen(final int token, final LensSwitchScheduler.Request req) {
        long elapsed = SystemClock.elapsedRealtime() - lastCameraCloseMs;
        long settleMs = req.zoomDriven ? 120L : 20L;
        long delay = Math.max(0L, settleMs - elapsed);
        if (delay > 0) {
            Log.d(TAG, "postDelayedOpen(" + req.cameraId + "): settling for " + delay + "ms");
        }
        final int generation = lensSwitchScheduler.generation();
        mMainHandler.postDelayed(() -> {
            if (token != openToken.get() || generation != lensSwitchScheduler.generation() || !isCameraResumed) {
                return;
            }
            issueLensSwitchOpen(token, req);
        }, delay);
    }

    private void issueLensSwitchOpen(final int token, final LensSwitchScheduler.Request req) {
        if (token != openToken.get() || !isCameraResumed) return;
        LensSwitchScheduler.Request next = lensSwitchScheduler.pollSuperseding();
        if (next != null) {
            // A newer target arrived during the settle window; skip this open.
            runLensSwitchCycle(next);
            return;
        }
        openCameraDevice(token, req.cameraId, req.zoomDriven);
    }

    @SuppressLint("MissingPermission")
    private void openCameraDevice(final int token, String cameraId, boolean zoomDriven) {
        if (DiagnosticWriteScope.blocksSetup()) {
            VideoLogQualification qualification = mLogQualification;
            if (qualification == null || !qualification.restorationOpening
                    || qualification.restorationToken != token
                    || !qualification.ledger.deviceWasClosed(qualification.device)) {
                Log.w(TAG, "UNKNOWN: diagnostic owner has not handed off camera-open ownership");
                showToast("Diagnostic camera cleanup is still pending");
                return;
            }
        }
        if (token != openToken.get() || !isCameraResumed) return;
        if (rejectProviderUnavailableCamera(cameraId)) {
            synchronized (mVideoLock) {
                if (token == openToken.get()) mCameraOpening.set(false);
            }
            lensSwitchScheduler.cancel();
            return;
        }
        final VideoLogQualification restoring = mLogQualification != null
                && mLogQualification.ledger.active() && mLogQualification.restorationOpening
                && mLogQualification.restorationToken == token ? mLogQualification : null;
        if (hasOwnedVideoAttempt() && restoring == null) {
            allowCameraChange(cameraId);
            return;
        }
        if (rejectDepthOnlyCamera(cameraId)) {
            synchronized (mVideoLock) {
                if (token == openToken.get()) {
                    mCameraOpening.set(false);
                    lensSwitchScheduler.cancel();
                }
            }
            return;
        }
        if (restoring == null) PreferenceKeys.setCameraID(cameraId);
        else if (!Objects.equals(cameraId, PreferenceKeys.getCameraID())) {
            throw new IllegalStateException("UNKNOWN: restoring ordinary selection mismatch");
        }
        prepareProviderRecoveryForCamera(cameraId);
        zoomDrivenLensSwitch = zoomDriven;
        armOrCancelIszTransition();
        parseCameraIds(cameraId);
        // Recreate the ImageReaders / preview sizing before the device is
        // opened. onOpened() runs on the camera background thread and builds
        // the preview session from them, so doing this after openCamera()
        // races the callback and can hand it null readers, which used to abort
        // session creation and strand the whole switch pipeline.
        if (!setUpOutputsAfterOpen(token)) {
            handleOpenFailure(token);
            return;
        }
        boolean acquired = false;
        boolean issued = false;
        try {
            if (!mCameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                Log.e(TAG, "openCameraDevice(): lock timeout");
            } else {
                acquired = true;
                mCameraOpening.set(true);
                if (restoring == null) {
                    this.mCameraManager.openCamera(logicalID, makeStateCallback(token), mBackgroundHandler);
                } else {
                    Object openingIdentity = new Object();
                    DiagnosticDrainOwner.Obligation opening = restoring.ledger.expect(
                            DiagnosticDrainOwner.Kind.OPEN_CALLBACK, openingIdentity, null);
                    this.mCameraManager.openCamera(logicalID,
                            restoring.callbackExecutor(handlerExecutor(mBackgroundHandler), true),
                            makeStateCallback(token, restoring, opening, openingIdentity));
                }
                issued = true;
            }
        } catch (CameraAccessException e) {
            mCameraOpening.set(false);
            Log.e(TAG, Log.getStackTraceString(e));
        } catch (InterruptedException e) {
            mCameraOpening.set(false);
            Log.e(TAG, Log.getStackTraceString(e));
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            mCameraOpening.set(false);
            Log.e(TAG, Log.getStackTraceString(e));
        } finally {
            // On success the open callback owns the permit; a failed issuance
            // must return it here or the leaked permit blocks every later cycle.
            if (acquired && !issued) {
                mCameraOpenCloseLock.release();
            }
        }
        if (!issued) {
            handleOpenFailure(token);
        }
    }

    /** Splits a composite {@code logical-physical} camera id into its parts. */
    private void parseCameraIds(String cameraId) {
        String effective = cameraId;
        if (effective != null && !LogicalCameraResolver.isMemberId(effective) && isVideoLogicalActive()) {
            // Video logical mode: open the logical device regardless of the
            // selected physical lens. Prefs keep the physical id; only the
            // parsed open ids are overridden here.
            String logical = PreferenceKeys.getVideoLogicalId();
            if (logical != null && !logical.trim().isEmpty()) effective = logical.trim();
        }
        if (effective != null && effective.contains("-")) {
            String[] ids = effective.split("-");
            logicalID = ids[0];
            physicalID = ids[1];
        } else {
            logicalID = effective;
            physicalID = effective;
        }
        if (isVideoLogicalActive() && logicalID != null && !logicalID.isEmpty()) {
            // Stream sizing, orientation, FPS and HDR must come from the
            // logical camera; per-sensor features keep using the member id
            // via getTunablePhysicalId().
            ensureLogicalCharacteristics(logicalID);
            if (mCameraCharacteristicsMap != null) {
                CameraCharacteristics logicalChars = mCameraCharacteristicsMap.get(logicalID);
                if (logicalChars != null) mCameraCharacteristics = logicalChars;
            }
        }
    }

    /**
     * Caches characteristics for a logical camera (plus any missing members)
     * so physical-keyed lookups keep working after the logical override.
     * No-op once cached.
     */
    private void ensureLogicalCharacteristics(String logicalId) {
        try {
            if (logicalId == null || logicalId.isEmpty() || mCameraManager == null) return;
            if (mCameraCharacteristicsMap != null && mCameraCharacteristicsMap.containsKey(logicalId)) {
                return;
            }
            CameraCharacteristics chars = mCameraManager.getCameraCharacteristics(logicalId);
            if (chars == null) return;
            if (mCameraCharacteristicsMap == null) mCameraCharacteristicsMap = new HashMap<>();
            mCameraCharacteristicsMap.put(logicalId, chars);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                try {
                    for (String pid : chars.getPhysicalCameraIds()) {
                        if (pid != null && !mCameraCharacteristicsMap.containsKey(pid)) {
                            try {
                                CameraCharacteristics member =
                                        mCameraManager.getCameraCharacteristics(pid);
                                if (member != null) mCameraCharacteristicsMap.put(pid, member);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            Log.d(TAG, "logical characteristics cached for " + logicalId);
        } catch (Exception e) {
            Log.w(TAG, "ensureLogicalCharacteristics failed", e);
        }
    }

    /**
     * Physical id for per-sensor features (tunables, OIS, sensor specifics):
     * the active logical member in video logical mode, else the session
     * physical id.
     */
    private String getTunablePhysicalId() {
        try {
            if (isVideoLogicalActive() && mLogicalMemberPhysical != null
                    && !mLogicalMemberPhysical.isEmpty()) {
                return mLogicalMemberPhysical;
            }
        } catch (Exception ignored) {
        }
        return physicalID;
    }

    /**
     * Id of the actually-open device: the logical id in video logical mode,
     * else the session physical id. Used for capability queries (FPS ranges,
     * high-speed sizes, stream maps) so they never run against the wrong
     * camera. Logs which id backs the result.
     */
    private String getOpenDeviceId() {
        try {
            if (isVideoLogicalActive() && logicalID != null && !logicalID.isEmpty()) {
                return logicalID;
            }
        } catch (Exception ignored) {
        }
        return physicalID;
    }

    /**
     * Characteristics of the actually-open device, with the same fallback
     * chain everywhere (open-device map entry, then cached field, then
     * physical map entry). Never throws; returns null when unavailable.
     */
    public CameraCharacteristics getVideoModeCharacteristics() {
        String output = getSessionStreamPhysicalId();
        return mCameraCharacteristicsMap == null ? mCameraCharacteristics : mCameraCharacteristicsMap.get(output);
    }

    public boolean isDirectVideoCameraRoute() {
        return Objects.equals(getOpenDeviceId(), getSessionStreamPhysicalId());
    }

    /**
     * The lens whose measured video limits apply. The combined camera used for seamless lens
     * changes records through one member lens, so that lens's results hold there too.
     * Null unless recording goes through that combined camera.
     */
    public String seamlessVideoLensId() {
        if (!isVideoLogicalActive()) return null;
        String active = zoomController.getActiveLensId();
        return active == null ? null : active.substring(active.indexOf('#') + 1);
    }

    public String getVideoModeCameraId() {
        return getSessionStreamPhysicalId();
    }

    private CameraCharacteristics getOpenDeviceCharacteristics() {
        String openId = null;
        try {
            openId = getOpenDeviceId();
            if (openId != null && !openId.isEmpty() && mCameraCharacteristicsMap != null) {
                CameraCharacteristics chars = mCameraCharacteristicsMap.get(openId);
                if (chars != null) {
                    Log.d(TAG, "open-device characteristics: camera " + openId);
                    return chars;
                }
                Log.w(TAG, "open-device characteristics: camera " + openId + " not in map");
            }
        } catch (Exception e) {
            Log.w(TAG, "open-device characteristics lookup failed for " + openId, e);
        }
        if (mCameraCharacteristics != null) {
            Log.d(TAG, "open-device characteristics: falling back to cached field");
            return mCameraCharacteristics;
        }
        try {
            if (mCameraCharacteristicsMap != null && physicalID != null) {
                CameraCharacteristics chars = mCameraCharacteristicsMap.get(physicalID);
                if (chars != null) {
                    Log.d(TAG, "open-device characteristics: falling back to physical " + physicalID);
                    return chars;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "open-device characteristics physical fallback failed", e);
        }
        Log.w(TAG, "open-device characteristics unavailable");
        return null;
    }

    /** Post-open characteristic/output setup (mirrors the old restart tail). */
    private boolean setUpOutputsAfterOpen(int token) {
        try {
            if (mCameraCharacteristics == null) {
                if (mCameraCharacteristicsMap == null || mCameraCharacteristicsMap.isEmpty()) {
                    fillInCameraCharacteristics();
                }
                mCameraCharacteristics = mCameraCharacteristicsMap.get(physicalID);
            }
            Size optimal = getPreviewOutputSize(getSafeDisplay(), mCameraCharacteristics, CameraFragment.mSelectedMode);
            // Warm ownership must not make this an initial request-batching scope.
            if (!setUpCameraOutputs(optimal.getWidth(), optimal.getHeight(), -1, token)) return false;
            configureTransform(optimal.getWidth(), optimal.getHeight(), token);
            return true;
        } catch (Exception e) {
            Log.e(TAG, Log.getStackTraceString(e));
            return false;
        }
    }

    /** Schedules a bounded retry after an open attempt failed. */
    private void handleOpenFailure(final int token) {
        if (token != openToken.get()) return;
        if (recoverPreviewToSafeCamera(
                PhotonCamera.getSettings().mCameraID,
                "camera open failed")) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe open failed; no retry admitted");
            return;
        }
        LensSwitchScheduler.Request retry = lensSwitchScheduler.onFailure();
        if (retry == null) {
            cancelSavedModeRecallOnSessionFailure("camera open retries exhausted");
            Log.e(TAG, "handleOpenFailure(): open retries exhausted");
            blockProviderCameraAfterRawlessFailure("open retries exhausted");
            showCameraMessage(R.string.camera_service_unavailable);
            return;
        }
        long delay = OPEN_RETRY_BASE_MS << Math.min(retry.attempt - 1, 3);
        Log.d(TAG, "handleOpenFailure(): retrying " + retry.cameraId + " in " + delay + "ms");
        mMainHandler.postDelayed(() -> {
            if (token != openToken.get() || !isCameraResumed) return;
            issueLensSwitchOpen(token, retry);
        }, delay);
    }

    /**
     * Reopens the camera after an unexpected disconnect (e.g. the camera
     * service restarted). Bounded so a persistently failing HAL cannot loop.
     */
    private void scheduleCameraRecovery() {
        scheduleCameraRecovery(0);
    }

    private void resetRecoveryAfterPreviewFrame(CameraCaptureSession session, CaptureRequest request,
                                                TotalCaptureResult result) {
        int failures = disconnectRecoveries.get();
        if (failures == 0) return;
        synchronized (mVideoLock) {
            if (!isCameraResumed || mSubjectClosing || mSubjectSessionToken != openToken.get()
                    || session != mCaptureSession || request != mPreviewInputRequest
                    || mCameraDevice == null || session.getDevice() != mCameraDevice) return;
            Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
            if (timestamp != null && timestamp > 0) disconnectRecoveries.compareAndSet(failures, 0);
        }
    }

    /**
     * Reopens the camera after an error. Device/service deaths get a longer
     * backoff budget because the camera id disappears from the manager while
     * the HAL restarts; a plain disconnect retries quickly like before.
     */
    private void scheduleCameraRecovery(int error) {
        if (recoverPreviewToSafeCamera(
                PhotonCamera.getSettings().mCameraID,
                "camera recovery requested " + error)) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe recovery suppressed");
            return;
        }
        if (!isCameraResumed) return;
        boolean deviceVanished = error == CameraDevice.StateCallback.ERROR_CAMERA_DEVICE
                || error == CameraDevice.StateCallback.ERROR_CAMERA_SERVICE;
        final int attempt = disconnectRecoveries.incrementAndGet();
        int maxAttempts = deviceVanished ? MAX_DEVICE_RECOVERIES : MAX_DISCONNECT_RECOVERIES;
        if (attempt > maxAttempts) {
            Log.e(TAG, "scheduleCameraRecovery(): recovery attempts exhausted");
            if (deviceVanished) blockProviderCameraAfterRawlessFailure("recovery budget exhausted");
            showCameraMessage(deviceVanished
                    ? R.string.camera_service_unavailable : R.string.camera_error);
            return;
        }
        final String target = PhotonCamera.getSettings().mCameraID;
        final int token = openToken.get();
        long delay = (deviceVanished ? DEVICE_RECOVERY_BASE_MS
                : DISCONNECT_RETRY_BASE_MS) * attempt;
        Log.d(TAG, "scheduleCameraRecovery(): attempt " + attempt + " for " + target
                + " in " + delay + "ms (error=" + error + ")");
        mMainHandler.postDelayed(() -> {
            if (token != openToken.get() || !isCameraResumed) return;
            enqueueLensSwitch(target, true);
        }, delay);
    }

    private void showCameraMessage(int resource) {
        if (activity == null) return;
        String message = activity.getString(resource);
        if (message != null) showToast(message);
    }

    private void retryProviderPreview(int token) {
        if (token != openToken.get()) return;
        if (!isCameraResumed) {
            lensSwitchScheduler.cancel();
            return;
        }
        if (lensSwitchScheduler.isActive()) {
            LensSwitchScheduler.Request retry = lensSwitchScheduler.onFailure();
            if (retry == null) {
                Log.e(TAG, "Provider preview recovery retries exhausted");
                showCameraMessage(R.string.camera_service_unavailable);
                return;
            }
            runOnMain(() -> runLensSwitchCycle(retry));
            return;
        }
        // A cold open owns no LensSwitchScheduler Request. Route the RAW-less
        // retry through the bounded disconnect recovery path instead of merely
        // showing a toast and stranding the camera.
        scheduleCameraRecovery(CameraDevice.StateCallback.ERROR_CAMERA_SERVICE);
    }

    /** Called when the preview session configured for the current open. */
    public void onPreviewConfigured(int token) {
        DiagnosticWriteScope.submit(handlerExecutor(mMainHandler), () -> {
            if (token != openToken.get()) return;
            LensSwitchScheduler.Request next = lensSwitchScheduler.onSettled();
            if (next != null) runLensSwitchCycle(next);
            else cameraEventsListener.onPreviewSessionReady();
        });
    }

    /** Called when the preview session failed to configure. */
    public void onPreviewConfigureFailed(int token) {
        onPreviewConfigureFailed(token, false);
    }

    private void onPreviewConfigureFailed(int token, boolean captureSession) {
        if (token != openToken.get()) return;
        if (recoverPreviewToSafeCamera(
                PhotonCamera.getSettings().mCameraID,
                captureSession ? "capture configuration failed"
                        : "preview configuration failed")) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe configure failed; no retry admitted");
            return;
        }
        cancelSavedModeRecallOnSessionFailure(
                captureSession ? "capture configuration failed" : "preview configuration failed");
        if (mIsRecordingVideo) {
            // The record session could not be built; do not leave the UI
            // stuck in a recording state. Unwind and rebuild an idle preview.
            Log.w(TAG, "record session configure failed, returning to preview");
            unwindVideoRecording("session configure failed");
            showToast("Video recording failed");
            createCameraPreviewSession(false);
            return;
        }
        if (captureSession) {
            Log.w(TAG, "RAW-less/capture session configuration failed; restoring preview");
            createCameraPreviewSession(false);
            return;
        }
        if (safePreviewWithoutRaw) {
            lensSwitchScheduler.cancel();
            blockProviderCameraAfterRawlessFailure("preview configuration failed");
            Log.e(TAG, "RAW-less provider recovery session also failed");
            showCameraMessage(R.string.camera_service_unavailable);
            return;
        }
        activateSafePreviewWithoutRaw();
        retryProviderPreview(token);
    }

    /**
     * Reports that the session for the current open could not be built at all
     * (missing surface, missing outputs or a session-creation error). Without
     * this the scheduler would stay active forever and silently swallow every
     * later lens switch. In-flight cycles are retried through the scheduler;
     * a failed cold open falls back to the disconnect recovery loop.
     */
    public void onPreviewSessionFailed(int token) {
        onPreviewSessionFailed(token, false);
    }

    private void onPreviewSessionFailed(int token, boolean captureSession) {
        if (token != openToken.get()) return;
        if (recoverPreviewToSafeCamera(
                PhotonCamera.getSettings().mCameraID,
                captureSession ? "capture session setup failed"
                        : "preview session setup failed")) {
            return;
        }
        if (physicalProviderProbeActive()) {
            providerProbe.fail();
            lensSwitchScheduler.cancel();
            Log.e(TAG, "Provider probe session failed; no retry admitted");
            return;
        }
        cancelSavedModeRecallOnSessionFailure(
                captureSession ? "capture session setup failed" : "preview session setup failed");
        if (captureSession) {
            Log.w(TAG, "RAW-less/capture session setup failed; restoring preview");
            createCameraPreviewSession(false);
            return;
        }
        if (safePreviewWithoutRaw) {
            lensSwitchScheduler.cancel();
            blockProviderCameraAfterRawlessFailure("preview session setup failed");
            showCameraMessage(R.string.camera_service_unavailable);
            return;
        }
        activateSafePreviewWithoutRaw();
        retryProviderPreview(token);
    }
    private Size getAspect(CameraMode targetMode){
        Size aspectRatio;
        if (targetMode == CameraMode.VIDEO && !VideoCodecSupport.isEightKOutput(effectiveVideoResolution())) {
            Size size = Size.parseSize(effectiveVideoResolution());
            return new Size(size.getHeight(), size.getWidth());
        }
        if (targetMode == CameraMode.VIDEO || targetMode == CameraMode.RAWVIDEO || PhotonCamera.getSettings().aspect169) {
            aspectRatio = new Size(9, 16);
        } else {
            aspectRatio = new Size(3, 4);
        }
        return aspectRatio;
    }

    private Display getSafeDisplay() {
        if (mTextureView != null) {
            Display d = mTextureView.getDisplay();
            if (d != null) return d;
        }
        //noinspection deprecation
        return activity.getWindowManager().getDefaultDisplay();
    }

    //Size for preview drawing
    private Size getTextureOutputSize(
            Display display,
            CameraMode targetMode
    ) {
        Size aspectRatio = getAspect(targetMode);
        Point displayPoint = new Point();
        display.getRealSize(displayPoint);
        int shortSide = Math.min(displayPoint.x, displayPoint.y);
        int longSide = shortSide * aspectRatio.getHeight() / aspectRatio.getWidth();

        return new Size(longSide, shortSide);
    }

    //Size for preview buffer
    private Size getPreviewOutputSize(
            Display display,
            CameraCharacteristics characteristics,
            CameraMode targetMode
    ) {
        if (characteristics == null) {
            if (mCameraCharacteristicsMap == null || mCameraCharacteristicsMap.isEmpty()) {
                fillInCameraCharacteristics();
            }
            if (mCameraCharacteristicsMap != null && mCameraCharacteristicsMap.containsKey(physicalID)) {
                characteristics = mCameraCharacteristicsMap.get(physicalID);
                mCameraCharacteristics = characteristics;
            }
        }

        Size aspectRatio = getAspect(targetMode);
        Point displayPoint = new Point();
        display.getRealSize(displayPoint);
        int shortSide = Math.min(displayPoint.x, displayPoint.y);
        int longSide = shortSide / aspectRatio.getWidth() * aspectRatio.getHeight();

        if (characteristics == null) {
            return new Size(800, 600);
        }

        // If image format is provided, use it to determine supported sizes; else use target class
        StreamConfigurationMap config = characteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);

        if (config == null) {
            return new Size(800, 600);
        }

        Size[] allSizes = config.getOutputSizes(SurfaceTexture.class);
        if (allSizes == null || allSizes.length == 0) {
            return new Size(800, 600);
        }

        if (targetMode == CameraMode.VIDEO) {
            Size matched = matchVideoPreviewSize(allSizes);
            if (matched != null) return matched;
        }

        Size retsize = null;
        for (Size size : allSizes) {
            int sizeShort = Math.min(size.getHeight(), size.getWidth());
            int sizeLong = Math.max(size.getHeight(), size.getWidth());
            if (sizeLong % aspectRatio.getHeight() == 0 &&
                    sizeShort == aspectRatio.getWidth() * sizeLong / aspectRatio.getHeight() &&
                    sizeShort * sizeLong <= ResolutionSolution.previewRes) {
                retsize = new Size(sizeShort, sizeLong);
                break;
            }
            /*if (sizeShort <= shortSide && sizeLong <= longSide) {
                retsize = new Size(sizeShort, sizeLong);
                break;
            }*/
        }
        if (retsize == null) {
            retsize = new Size(800, 600);
        }
        return retsize;
    }

    /**
     * Max preview-buffer area for video recording. The finder keeps the
     * recording's field of view but rarely needs recording resolution:
     * capping at 1080p removes roughly 3/4 of the preview pixel load on 4K
     * recordings (encoder + HAL + GPU), which is where frame drops come from.
     */
    private static final long VIDEO_PREVIEW_MAX_AREA = 1920L * 1080L;

    /** Modes such as Super steady and Hyperlapse override the resolution without touching the user's pref. */
    static String effectiveVideoResolution() {
        if (PreferenceKeys.isHyperlapse()) return PreferenceKeys.getLapseResolution();
        if (PreferenceKeys.isSuperSteady()) return new SuperSteadyCaptureSpec(
                PreferenceKeys.getSuperSteadyPreset(), SuperSteadyCaptureSpec.DEFAULT_BITRATE_BPS).sourceResolution();
        return PreferenceKeys.getVideoResolution();
    }

    private Size matchVideoPreviewSize(Size[] allSizes) {
        try {
            int idInt = parseVideoCameraId();
            String videoResolution = effectiveVideoResolution();
            CamcorderProfile profile = resolveVideoProfile(idInt, videoResolution);
            android.util.Size videoSize = resolveVideoSize(videoResolution, profile, false);
            long targetArea = (long) videoSize.getWidth() * (long) videoSize.getHeight();
            if (targetArea <= 0) return null;
            long cap = Math.min(VIDEO_PREVIEW_MAX_AREA,
                    Math.max((long) ResolutionSolution.previewRes, targetArea));
            Size best = VideoFraming.preview(allSizes, videoSize, cap);
            if (best != null) {
                Log.d(TAG, "video preview matched to recording "
                        + videoSize.getWidth() + "x" + videoSize.getHeight()
                        + " -> " + best.getWidth() + "x" + best.getHeight());
            }
            return best;
        } catch (Exception e) {
            Log.w(TAG, "matchVideoPreviewSize failed", e);
            return null;
        }
    }

    /**
     * Lock the focus as the first step for a still image capture.
     */
    private void lockFocus() {
        if(burst) return;
        if (mPreviewRequestBuilder == null || mCaptureSession == null) {
            Log.w(TAG, "lockFocus(): camera not ready (builder=" + mPreviewRequestBuilder + " session=" + mCaptureSession + ")");
            return;
        }
        startTimerLocked();
        pendingStill3aTrace = null;
        boolean canTrigger = previewAfCanTrigger();
        mState = canTrigger ? STATE_WAITING_LOCK : STATE_WAITING_NON_PRECAPTURE;
        RawStartOwnership raw = mRawStartOwnership;
        rebuildPreviewBuilder();
        if (raw != null && !ownsRawStart(raw)) return;
        if (canTrigger && (mTouchFocus == null || !mTouchFocus.isTouchFocus)) {
            mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                    CameraMetadata.CONTROL_AF_TRIGGER_START);
            rebuildPreviewBuilderOneShot();
        }
    }

    /**
     * Run the precapture sequence for capturing a still image. This method should be called when
     * we get a response in {@link #mCaptureCallback} from {@link #lockFocus()}.
     */
    private void runPreCaptureSequence(
            @Nullable Still3aContext trace) {
        if(burst) return;
        if (mPreviewRequestBuilder == null || mCaptureSession == null) {
            return;
        }
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        RawStartOwnership raw = mRawStartOwnership;
        try {
            // This is how to tell the camera to trigger.
            builder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                    CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START);
            // Tell #mCaptureCallback to wait for the precapture sequence to be set.
            mState = STATE_WAITING_PRECAPTURE;
            CaptureRequest request = buildVideoCadenceRequest(builder);
            if (raw != null && ownsRawStart(raw)) raw.ae = request;
            int sequenceId = mCaptureSession.capture(request, mCaptureCallback, mBackgroundHandler);
            pendingStill3aTrace = trace;
            recordStill3a("AE_PRECAPTURE_SUBMIT", trace, mCaptureSession, request,
                    sequenceId, -1, false);
        } catch (CameraAccessException | IllegalStateException | IllegalArgumentException e) {
            failRawStartSubmission(raw, e);
            Log.e(TAG, Log.getStackTraceString(e));
        } finally {
            builder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER,
                    CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_IDLE);
        }
    }

    private String physicalID = "";
    private String logicalID = "";

    /**
     * Opens the camera specified by {@link Settings#mCameraID}.
     */
    public void openCamera(int width, int height) {
        String cameraId = PhotonCamera.getSettings().mCameraID;
        if (physicalProviderProbeActive()) {
            cameraId = providerProbe.cameraId();
            PhotonCamera.getSettings().mCameraID = cameraId;
            safePreviewWithoutRaw = true;
            rawlessProviderCameraId = cameraId;
            mPreviewTargetFormat = ImageFormat.JPEG;
            Log.w(TAG, "Provider probe cold open variant=" + providerProbe.variant()
                    + " camera=" + cameraId);
        }
        cameraId = redirectKnownProviderRoute(cameraId);
        prepareProviderRecoveryForCamera(cameraId);
        final int token;
        final long traceRun;
        synchronized (mVideoLock) {
            if (!isCameraResumed) {
                Log.d(TAG, "openCamera(): paused owner, skipping");
                return;
            }
            if (mVideoAttempt != null) {
                // Waking the screen during a screen-off take asks again; the take already owns the camera.
                if (mVideoAttempt.input.screenOffRecordOnly && !mVideoAttempt.closing) return;
                showToast("Wait for owned video cleanup before reopening the camera");
                return;
            }
            if (rejectProviderUnavailableCamera(cameraId)) {
                lensSwitchScheduler.cancel();
                return;
            }
            // Both the SurfaceTexture listener and resumeCamera() can request an
            // open for the same surface lifecycle event; a second open while one is
            // in flight fails with CAMERA_IN_USE and kills the preview.
            if (!mCameraOpening.compareAndSet(false, true)) {
                Log.d(TAG, "openCamera(): an open is already in flight, skipping");
                return;
            }
            // A cold open owns the device slot; drop any queued lens switch that
            // would otherwise race with it. A pinch made during the open is queued
            // again and picked up by handleCameraOpened().
            lensSwitchScheduler.cancel();
            token = openToken.incrementAndGet();
            if (BuildConfig.CAMERA_STARTUP_TIMING && mTextureView != null) {
                startupRun = mTextureView.getStartupTiming().currentRun();
                startupOpenToken = token;
            }
            traceRun = startupRun;
        }
        //Open camera in non ui thread
        processExecutor.execute(CameraBootTiming.asyncBoundary(CameraBootTiming.CAMERA_OPEN_WORK, token, () -> {
            if (abandonStaleOpen(token)) return;
            CameraFragment.mSelectedMode = PhotonCamera.getSettings().selectedMode;
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED) {
                //requestCameraPermission();
                synchronized (mVideoLock) {
                    if (token == openToken.get()) mCameraOpening.set(false);
                }
                return;
            }
            if (abandonStaleOpen(token)) return;
            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.CAMERA_ENUMERATION_BEGIN);
            try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                    CameraBootTiming.CAMERA_ENUMERATION, token)) {
                cameraEventsListener.onOpenCamera(this.mCameraManager);
                boundary.complete();
            }
            if (rejectDepthOnlyCamera(PhotonCamera.getSettings().mCameraID)) {
                synchronized (mVideoLock) {
                    if (token == openToken.get()) mCameraOpening.set(false);
                }
                return;
            }
            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.OUTPUTS_BEGIN);
            try (var trace = startupRequests.scope(CameraRequestTiming.OUTPUT_SETUP, traceRun, token)) {
                try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                        CameraBootTiming.CAMERA_OUTPUT_SETUP, token)) {
                    if (!setUpCameraOutputs(width, height, token)) {
                        recoverCurrentOpen(token);
                        return;
                    }
                    boundary.complete();
                }
            }
            configureTransform(width, height, token);
            markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.OUTPUTS_READY);
            if (abandonStaleOpen(token)) return;
            boolean acquired = false;
            boolean issued = false;
            try {
                if (!mCameraOpenCloseLock.tryAcquire(1000, TimeUnit.MILLISECONDS)) {
                    Log.e(TAG, "openCamera(): lock timeout");
                    recoverCurrentOpen(token);
                    return;
                }
                acquired = true;
                if (abandonStaleOpen(token)) return;
                // Split x-y, x - logical, y - physical
                parseCameraIds(PhotonCamera.getSettings().mCameraID);
                try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                        CameraBootTiming.CAMERA_OPEN_API, token)) {
                    this.mCameraManager.openCamera(logicalID, makeStateCallback(token), mBackgroundHandler);
                    boundary.complete();
                }
                markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.OPEN_ISSUED);
                issued = true;
            } catch (CameraAccessException e) {
                Log.e(TAG, Log.getStackTraceString(e));
                recoverCurrentOpen(token);
            } catch (InterruptedException e) {
                Log.e(TAG, Log.getStackTraceString(e));
                Thread.currentThread().interrupt();
                recoverCurrentOpen(token);
            } catch (Exception e) {
                Log.e(TAG, Log.getStackTraceString(e));
                recoverCurrentOpen(token);
            } finally {
                // On success the open callback owns the permit; a failed
                // issuance must return it here or it leaks and blocks the next
                // restart/close on the UI thread.
                if (acquired && !issued) {
                    mCameraOpenCloseLock.release();
                }
            }
    }));
    }

    private boolean abandonStaleOpen(int token) {
        synchronized (mVideoLock) {
            if (token == openToken.get() && isCameraResumed) return false;
            if (token == openToken.get()) mCameraOpening.set(false);
            Log.d(TAG, "openCamera(): retired open request, skipping");
            return true;
        }
    }

    private void recoverCurrentOpen(int token) {
        synchronized (mVideoLock) {
            if (token != openToken.get()) return;
            mCameraOpening.set(false);
            scheduleCameraRecovery();
        }
    }
    public void UpdateCameraCharacteristics(String cameraId) {
        updateCameraCharacteristics(cameraId, -1, openToken.get());
    }

    private void updateCameraCharacteristics(String cameraId, int initialOpenToken, int previewOpenToken) {
        var sensorSpecifics = PhotonCamera.getSpecificSensor();
        if (isVideoLogicalActive() && mLogicalMemberPhysical != null
                && !mLogicalMemberPhysical.isEmpty()) {
            // Sensor specifics follow the active member stream; the logical
            // id itself has no sensor-specific tuning block.
            try {
                if (sensorSpecifics != null)
                    sensorSpecifics.selectSpecifics(Integer.parseInt(mLogicalMemberPhysical));
                else Log.w(TAG, "Sensor specifics unavailable for logical member "
                        + mLogicalMemberPhysical);
            } catch (NumberFormatException ignored) {
            }
        } else {
            if (sensorSpecifics != null) sensorSpecifics.selectSpecifics(Integer.parseInt(cameraId));
            else Log.w(TAG, "Sensor specifics unavailable for camera " + cameraId);
        }
        CameraCharacteristics characteristics = this.mCameraCharacteristicsMap.get(cameraId);
        mCameraCharacteristics = characteristics;
        if (paramController != null && !intervalManualRecoveryCurrent()) {
            paramController.onCameraChanged();
        }
        // Re-anchor the active lens choice; the lens/facing model itself is fed
        // from the lens-data map by CameraFragment on reopen. Skipped in video
        // logical mode, where the fragment owns member anchoring.
        if (!isVideoLogicalActive()) {
            zoomController.setActiveLens(PhotonCamera.getSettings().mCameraID);
        }
        //Integer facing = characteristics.get(CameraCharacteristics.LENS_FACING);

        StreamConfigurationMap map = null;
        if (mCameraCharacteristics != null) {
            map = mCameraCharacteristics.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        }
        if (map == null) {
            return;
        }
        ArrayList<Size> allTargets = getAllTargets();

        Size preview = getCameraOutputSize(map.getOutputSizes(mPreviewTargetFormat));
        if (preview == null) preview = largestOrNull(map.getOutputSizes(mPreviewTargetFormat));
        if (preview == null) preview = largestOrNull(map.getOutputSizes(ImageFormat.YUV_420_888));
        if (preview == null) preview = largestOrNull(map.getOutputSizes(SurfaceTexture.class));
        if (preview == null) {
            Log.e(TAG, "No preview size available for format " + mPreviewTargetFormat);
            return;
        }

        int maxjpg = 3;
        // Non-APV RAW writers retain their deeper pool for encoder/file I/O stalls.
        if (PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO)
            maxjpg = rawVideoReaderCapacity(PreferenceKeys.getRawVideoContainer());
        if (mTargetFormat == mPreviewTargetFormat && isDualSession)
            maxjpg = PhotonCamera.getSettings().frameCount + 3;
        if (isZslMode())
            maxjpg = Math.min(burstCapacity() + 3, 40);
        Size target = getCameraOutputSize(allTargets.toArray(new Size[0]), preview);
        if (target == null) target = preview;
        CameraMode outputMode = PhotonCamera.getSettings().selectedMode;
        if (outputMode != CameraMode.RAWVIDEO && outputMode != CameraMode.UNLIMITED) {
            mAutomaticRawSize = target;
            target = selectedPhotoOutputSize(target, map.getOutputSizes(mTargetFormat));
        }
        // The still reader is not the video finder; do not synthesize unsupported YUV sizes.
        Size aspect = outputMode == CameraMode.VIDEO ? new Size(9, 16) : getAspect(outputMode);
        if(preview.getWidth() > preview.getHeight())
            preview = new Size(preview.getWidth(),preview.getWidth()*aspect.getWidth()/aspect.getHeight());
        else {
            preview = new Size(preview.getHeight()*aspect.getWidth()/aspect.getHeight(),preview.getHeight());
        }
        if(mImageReaderPreview != null)
            mImageReaderPreview.close();

        mImageReaderPreview = ImageReader.newInstance(preview.getWidth(), preview.getHeight(), mPreviewTargetFormat, maxjpg);
        mImageReaderPreview.setOnImageAvailableListener(mOnYuvImageAvailableListener, mBackgroundHandler);
        setUpHiResReader(characteristics);
            mBufferSize = getPreviewOutputSize(getSafeDisplay(),characteristics,PhotonCamera.getSettings().selectedMode);

        if(mImageReaderRaw != null) closeRawReader();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && (PhotonCamera.getSettings().QuadBayer
                || !(Build.BRAND.equalsIgnoreCase("oppo")
                || Build.BRAND.equalsIgnoreCase("vivo")
                || Build.BRAND.equalsIgnoreCase("oneplus")
                || Build.BRAND.equalsIgnoreCase("realme")
                || Build.BRAND.equalsIgnoreCase("iqoo")
                || Build.BRAND.equalsIgnoreCase("nothing")
                || Build.BRAND.equalsIgnoreCase("google")
        ))
        ) {
            mImageReaderRaw = createRawImageReaderWithVendorUsage(target, maxjpg);
        } else {
            mImageReaderRaw = ImageReader.newInstance(target.getWidth(), target.getHeight(), mTargetFormat, maxjpg);
        }
        mImageReaderRaw.setOnImageAvailableListener(mOnRawImageAvailableListener, mBackgroundHandler);
        if (PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO
                && PreferenceKeys.CONTAINER_APV.equals(PreferenceKeys.getRawVideoContainer())) {
            Log.d(TAG, "RAW APV readers: rawMaxImages=" + mImageReaderRaw.getMaxImages()
                    + " previewMaxImages=" + mImageReaderPreview.getMaxImages());
        }
        mConfiguredRawSize = target;
        // Find out if we need to swap dimension to get the preview size relative to sensor
        // coordinate.
        int displayRotation = PhotonCamera.getGravity().getRotation();
        mSensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION);
        populateFpsRanges(characteristics);

        /*boolean swappedDimensions = false;
        switch (displayRotation) {
            case 0:
            case 180:
                if (mSensorOrientation == 90 || mSensorOrientation == 270) {
                    swappedDimensions = true;
                }
                break;
            case 90:
            case 270:
                if (mSensorOrientation == 0 || mSensorOrientation == 180) {
                    swappedDimensions = true;
                }
                break;
            default:
                Log.e(TAG, "Display rotation is invalid: " + displayRotation);
        }*/

        mCameraAfModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);

        /*Point displaySize = new Point();
        activity.getWindowManager().getDefaultDisplay().getSize(displaySize);
        int rotatedPreviewWidth = mPreviewWidth;
        int rotatedPreviewHeight = mPreviewHeight;

        mPreviewWidth = Math.max(rotatedPreviewHeight, rotatedPreviewWidth);
        mPreviewHeight = Math.min(rotatedPreviewHeight, rotatedPreviewWidth);*/




        /*mPreviewSize = chooseOptimalSize(map.getOutputSizes(SurfaceTexture.class),
                rotatedPreviewWidth, rotatedPreviewHeight, maxPreviewWidth*2,
                maxPreviewHeight*2, target);*/
        //mPreviewSize = new Size(mPreviewWidth, mPreviewHeight);


        // Danger, W.R.! Attempting to use too large a preview size could  exceed the camera
        //        // bus' bandwidth limitation, resulting in gorgeous previews but the storage of
        //        // garbage capture data.



        // We fit the aspect ratio of TextureView to the size of preview we picked.
        /*
        int orientation = activity.getResources().getConfiguration().orientation;

        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            mTextureView.setAspectRatio(
                    mPreviewSize.getWidth(), mPreviewSize.getHeight());
            mTextureView.cameraSize = new Point(mPreviewSize.getWidth(), mPreviewSize.getHeight());
        } else {
            mTextureView.setAspectRatio(
                    mPreviewSize.getHeight(), mPreviewSize.getWidth());
            mTextureView.cameraSize = new Point(mPreviewSize.getHeight(), mPreviewSize.getWidth());
        }*/


        // Check if the flash is supported.
        Boolean available = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
        mFlashSupported = available != null && available;
        Camera2ApiAutoFix.Init();
        CameraRequestTiming.Origin traceOrigin = startupRequests.origin();
        final long traceRun = traceOrigin == null ? 0 : traceOrigin.run;
        final int traceOpen = traceOrigin == null ? -1 : traceOrigin.open;
        runOnDiagnosticUi(() -> {
            try (var trace = startupRequests.scope(CameraRequestTiming.CHARACTERISTICS_UI, traceRun, traceOpen)) {
                recordStartupRequest(CameraRequestTiming.UI_BEGIN, null, null, -1);
                try {
                    //Preview drawing size changing
                    mPreviewSize = getTextureOutputSize(getSafeDisplay(), PhotonCamera.getSettings().selectedMode);
                    applyPreviewAspect(previewOpenToken);
                    updatePreviewMirror();
                    dispatchCharacteristicsUpdated(characteristics, initialOpenToken);
                    if (PhotonCamera.getSettings().DebugData)
                        showToast("preview:" + new Point(mPreviewWidth, mPreviewHeight));
                } finally {
                    recordStartupRequest(CameraRequestTiming.UI_END, null, null, -1);
                }
            }
        });
        //activity.runOnUiThread(() -> cameraEventsListener.onCharacteristicsUpdated(characteristics));
    }

    @SuppressLint({"WrongConstant", "NewApi"})
    private ImageReader createRawImageReaderWithVendorUsage(Size target, int maxImages) {
        return ImageReader.newInstance(target.getWidth(), target.getHeight(), mTargetFormat,
                maxImages, RAW_IMAGE_READER_VENDOR_USAGE);
    }

    /**
     * Sizes the viewfinder frame to the preview aspect. The frame anchors the HUD
     * and defines the sharp rect the renderer letterboxes into; the preview
     * surface itself (ViewfinderEdgeBlurController) fills the layout or outer viewport.
     */
    private void applyPreviewAspect(int token) {
        if (mPreviewSize == null) {
            return;
        }
        View frame = activity.findViewById(R.id.viewfinder_frame);
        if (frame instanceof ViewfinderFrameView) {
            synchronized (mVideoLock) {
                if (!isCameraResumed || token != openToken.get()
                        || token == mPreviewImageChangeAfterToken) return;
                ViewfinderFrameView finder = (ViewfinderFrameView) frame;
                if (finder.getRatioWidth() != mPreviewSize.getHeight()
                        || finder.getRatioHeight() != mPreviewSize.getWidth()
                        || (mPreviewImageChangeGeneration != 0 && mPreviewImageChangeToken != token)) {
                    mPreviewImageChangeGeneration = mTextureView.beginPreviewImageChange(
                            mPreviewSize.getHeight(), mPreviewSize.getWidth());
                    mPreviewImageChangeToken = token;
                    mPreviewImageChangeAfterToken = -1;
                    mPreviewImageTimestampErrorReported = false;
                    mPreviewImageHandoffDiagnosticReported = false;
                }
                finder.setAspectRatio(mPreviewSize.getHeight(), mPreviewSize.getWidth());
            }
        }
    }

    private void admitPreviewImageResult(CameraCaptureSession session, CaptureRequest request,
                                         TotalCaptureResult result) {
        synchronized (mVideoLock) {
            boolean live = mLiveModeGeneration != 0 && mIdleDualSession == mCaptureSession
                    && mIdleDualToken == openToken.get();
            boolean initial = mPreviewImageChangeGeneration != 0
                    && mPreviewImageChangeToken == openToken.get();
            if ((!live && !initial && mIdleDualSession != session)
                    || !isCameraResumed || mSubjectClosing
                    || mSubjectSessionToken != openToken.get()
                    || session == null || session != mCaptureSession || session != mSubjectSession
                    || request != mPreviewInputRequest || mCameraDevice == null
                    || session.getDevice() != mCameraDevice || !subjectTargetsQualified()) return;
            if (mIdleDualSession == session
                    && !Objects.equals(result.getSequenceId(), mRepeatingSequenceIds.get(session))) return;
            if (mIdleDualSession == session) mIdleDualHasResult = true;
            boolean baseline = mIdleDualSession == session && !mIdleBaselineReady
                    && mIdleBaselineGeneration != 0;
            if (!live && !initial && !baseline) return;
            if (live || baseline) {
                if (!mTextureView.isLivePreviewChangePending()
                        && !baseline && (!BuildConfig.CAMERA_STARTUP_TIMING || mLiveDrawSamples >= 4)) return;
                Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
                if (timestamp == null || timestamp <= 0) {
                    if (!mLiveTimestampErrorReported) {
                        mLiveTimestampErrorReported = true;
                        Log.e(TAG, "LIVE_MODE current result has no timestamp");
                    }
                    return;
                }
                int index = mLiveTimestampNext;
                mLiveTimestamps[index] = timestamp;
                mLiveRevisions[index] = mPreviewRequestSerial;
                mLiveSequences[index] = result.getSequenceId();
                mLiveResultTimes[index] = SystemClock.elapsedRealtimeNanos();
                mLiveTimestampNext = (index + 1) % mLiveTimestamps.length;
                mTextureView.admitLivePreviewImage(live ? mLiveModeGeneration : mIdleBaselineGeneration,
                        timestamp, mLiveRevisions[index], result.getSequenceId(), mLiveResultTimes[index]);
                if (live && mLiveResultSamples++ < 3)
                    traceLiveMode(2, timestamp, mLiveRevisions[index], result.getSequenceId(), false,
                            mLiveResultTimes[index], 0);
                if (live || !initial) return;
            }
            if (!mTextureView.isPreviewImageChangePending(mPreviewImageChangeGeneration)) {
                mPreviewImageChangeGeneration = 0;
                return;
            }
            Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
            if (timestamp == null || timestamp <= 0) {
                if (!mPreviewImageTimestampErrorReported) {
                    mPreviewImageTimestampErrorReported = true;
                    Log.e(TAG, "Preview aspect change is waiting for a valid current-frame timestamp");
                }
                return;
            }
            if (!mPreviewImageHandoffDiagnosticReported) {
                mPreviewImageHandoffDiagnosticReported = true;
                Log.d(TAG, "Preview result handoff camera=" + physicalID
                        + " generation=" + mPreviewImageChangeGeneration
                        + " token=" + openToken.get() + " sensorTimestamp=" + timestamp);
            }
            mTextureView.admitPreviewImageTimestamp(mPreviewImageChangeGeneration, timestamp);
            mTextureView.admitCurrentPreviewImage(mPreviewImageChangeGeneration);
        }
    }

    Surface surface;

    /** True when the characteristics advertise the given stream use case (API 33+). */
    private static boolean isUseCaseSupported(CameraCharacteristics chars, long useCase) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || chars == null) return false;
        try {
            long[] available = chars.get(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES);
            if (available == null) return false;
            for (long c : available) {
                if (c == useCase) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Tags video output surfaces with their stream use case while recording
     * (recorder = VIDEO_RECORD, viewfinder = PREVIEW) when the HAL advertises
     * them, helping vendor HALs pick the right sensor mode for high-fps/HDR
     * recording. Unsupported HALs are unaffected.
     */
    private void applyVideoStreamUseCases(OutputConfiguration config, Surface outputSurface) {
        if (!mIsRecordingVideo || mHighSpeedRecording
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return;
        try {
            if (mVideoRecorderSurface != null && outputSurface == mVideoRecorderSurface
                    && isUseCaseSupported(mCameraCharacteristics,
                            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD)) {
                config.setStreamUseCase(
                        CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_VIDEO_RECORD);
            } else if (outputSurface == surface
                    && isUseCaseSupported(mCameraCharacteristics,
                            CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW)) {
                config.setStreamUseCase(CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW);
            }
        } catch (Exception e) {
            Log.w(TAG, "stream use case not applied", e);
        }
    }

    private boolean idleDualCandidate(boolean isBurstSession) {
        if (mImageReaderHiRes != null) return false;
        if (safePreviewWithoutRaw || isBurstSession || mIsRecordingVideo || mVideoAttempt != null
                || Build.VERSION.SDK_INT < 29 || mTextureView == null
                || mTextureView.getSecondarySurfaceTexture() == null
                || mIdleDualRejectedToken == openToken.get()) return false;
        Settings settings = PhotonCamera.getSettings();
        if (settings == null || !ordinaryIdleMode(settings.selectedMode)) return false;
        if (settings.previewFormat != 0 || settings.QuadBayer || isDualSession
                || isVideoLogicalActive() || useMaximumResolutionKey
                || !Objects.equals(logicalID, physicalID) || mLogQualification != null
                || resolveVideoSessionType() != SessionConfiguration.SESSION_REGULAR) {
            Log.w(TAG, "LIVE_MODE fallback reason=3");
            return false;
        }
        try {
            android.content.SharedPreferences prefs = PhotonCamera.getSettingsManagerStatic()
                    .getDefaultPreferences();
            for (String id : new String[]{getTunablePhysicalId(), "video"}) {
                String json = prefs.getString("pref_sensorconfig_" + id + "_tunablekeys", "[]");
                com.google.gson.JsonElement value = com.google.gson.JsonParser.parseString(json);
                if (!value.isJsonArray() || value.getAsJsonArray().size() != 0) {
                    Log.w(TAG, "LIVE_MODE fallback reason=5");
                    return false;
                }
            }
        } catch (com.google.gson.JsonParseException | IllegalStateException
                 | ClassCastException error) {
            Log.w(TAG, "LIVE_MODE unsupported tuning profile", error);
            return false;
        }
        return true;
    }

    private void prepareIdleDualPreview() {
        mIdlePhotoSize = getPreviewOutputSize(getSafeDisplay(), mCameraCharacteristics, CameraMode.PHOTO);
        mIdleVideoSize = getPreviewOutputSize(getSafeDisplay(), mCameraCharacteristics, CameraMode.VIDEO);
        if (mIdlePhotoSurface == null || mIdleVideoSurface == null) {
            SurfaceTexture photo = mTextureView.getSurfaceTexture();
            SurfaceTexture video = mTextureView.getSecondarySurfaceTexture();
            if (photo == null || video == null) throw new IllegalStateException("Native preview consumers unavailable");
            photo.setDefaultBufferSize(mIdlePhotoSize.getHeight(), mIdlePhotoSize.getWidth());
            video.setDefaultBufferSize(mIdleVideoSize.getHeight(), mIdleVideoSize.getWidth());
            mLiveResizes += 2;
            if (surface != null) {
                surface.release();
                surface = null;
            }
            mIdlePhotoSurface = new Surface(photo);
            mIdleVideoSurface = new Surface(video);
        }
        boolean videoMode = isVideoMode();
        surface = videoMode ? mIdleVideoSurface : mIdlePhotoSurface;
        mBufferSize = videoMode ? mIdleVideoSize : mIdlePhotoSize;
        mTextureView.activateDualPreview(true, videoMode ? 1 : 0);
        // The camera callback can beat the UI's posted aspect update on a cold video open.
        Size textureSize = getTextureOutputSize(getSafeDisplay(), videoMode ? CameraMode.VIDEO : CameraMode.PHOTO);
        mIdleBaselineGeneration = mTextureView.beginLivePreviewChange(videoMode ? 1 : 0,
                textureSize.getHeight(), textureSize.getWidth());
        mIdleBaselineReady = false;
        mLiveTimestampNext = 0;
        java.util.Arrays.fill(mLiveTimestamps, 0);
        mBuildingIdleDual = true;
    }

    private boolean idleDualSupported(SessionConfiguration actual,
                                      List<OutputConfiguration> outputs,
                                      CameraCaptureSession.StateCallback callback) {
        try {
            android.hardware.camera2.CameraDevice.CameraDeviceSetup setup = null;
            if (Build.VERSION.SDK_INT >= 35 && mCameraManager.isCameraDeviceSetupSupported(logicalID))
                setup = mCameraManager.getCameraDeviceSetup(logicalID);
            if (!(setup == null ? mCameraDevice.isSessionConfigurationSupported(actual)
                    : setup.isSessionConfigurationSupported(actual))) return false;
            for (boolean video : new boolean[]{false, true}) {
                SessionConfiguration desired = new SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR, outputs, processExecutor, callback);
                CaptureRequest.Builder request = mCameraDevice.createCaptureRequest(
                        video ? CameraDevice.TEMPLATE_RECORD : CameraDevice.TEMPLATE_PREVIEW);
                request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, getSelectedFpsRange());
                if (video) request.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        videoStabilizationRequestMode());
                desired.setSessionParameters(request.build());
                if (!(setup == null ? mCameraDevice.isSessionConfigurationSupported(desired)
                        : setup.isSessionConfigurationSupported(desired))) return false;
            }
            Log.d(TAG, "LIVE_MODE tuple_supported actual=1 photo_request=1 video_request=1");
            return true;
        } catch (CameraAccessException | IllegalArgumentException | IllegalStateException
                 | UnsupportedOperationException error) {
            Log.w(TAG, "LIVE_MODE exact tuple query unavailable", error);
            return false;
        }
    }

    public void createCameraPreviewSession(boolean isBurstSession) {
        synchronized (mVideoLock) {
            createCameraPreviewSessionLocked(isBurstSession);
        }
    }

    private void createCameraPreviewSessionLocked(boolean isBurstSession) {
        mLiveSessionAttempts++;
        final int videoGeneration = mVideoGeneration.get();
        final VideoAttempt recordingAttempt = mIsRecordingVideo ? mVideoAttempt : null;
        final VideoLogQualification qualification = mLogQualification != null
                && mLogQualification.ledger.active() ? mLogQualification : null;
        if (qualification != null && recordingAttempt == null && !qualification.restorationOpening) {
            Log.e(TAG, "UNKNOWN: competing preview setup held by diagnostic owner");
            return;
        }
        if (recordingAttempt != null && (recordingAttempt.prepared
                || recordingAttempt.configurationPending || recordingAttempt.session != null)) {
            Log.w(TAG, "Keeping the owned recording configuration/settings");
            return;
        }
        final boolean rebuildingForCapture = isBurstSession
                && (isDualSession || safePreviewWithoutRaw);
        final CameraCaptureSession.CaptureCallback burstSubmissionCallback =
                rebuildingForCapture ? CaptureCallback : null;
        final StillCaptureCallback burstCallback = burstSubmissionCallback
                instanceof StillCaptureCallback still
                && CaptureCallback instanceof StillCaptureCallback
                ? still : null;
        final ImageSaver burstSaver = activeNightSaver;
        final boolean nightBurst = burstCallback != null && burstSaver != null
                && burstSaver.hasPendingNightCapture();
        final RawCaptureOwner rawBurstOwner = isBurstSession && !safePreviewWithoutRaw
                && PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO ? mRawCaptureOwner : null;
        final List<CaptureRequest> burstRequests = nightBurst || rawBurstOwner != null
                ? new ArrayList<>(captures) : null;
        final CameraDevice burstDevice = mCameraDevice;
        if (mCameraDevice == null) {
            // The device is gone (error or disconnect). Recovery reopens it and
            // rebuilds the session; continuing here would only NPE.
            Log.w(TAG, "createCameraPreviewSession: no camera device, skipping");
            if (burstCallback != null)
                burstCallback.submissionFailed(null, true);
            if (recordingAttempt != null) {
                if (mVideoAttempt != recordingAttempt) return;
                finishVideoLocked(recordingAttempt, false, "camera unavailable");
                return;
            }
            return;
        }
        final int sessionToken = openToken.get();
        cancelLogicalZoom();
        try {
            SensorConfigInjector.applyToSensor(getTunablePhysicalId(), this);
            mBuildingIdleDual = false;
            if (mIdleDualSession != null || recordingAttempt != null || isBurstSession) retireIdlePreview();
            if (idleDualCandidate(isBurstSession)) prepareIdleDualPreview();
            SurfaceTexture texture = mTextureView.getActiveSurfaceTexture();
            if (texture == null) texture = mTextureView.getSurfaceTexture();
            if (texture == null) {
                if (recordingAttempt != null) {
                    throw new IllegalStateException("Video preview SurfaceTexture is not ready");
                }
                Log.w(TAG, "createCameraPreviewSession(): SurfaceTexture not ready, waiting for surface");
                mTextureView.setSurfaceTextureListener(mSurfaceTextureListener);
                // Report the missing session so a lens-switch cycle cannot stay
                // active forever with no preview.
                if (burstCallback != null) burstCallback.submissionFailed(null, true);
                onPreviewSessionFailed(sessionToken, isBurstSession);
                return;
            }
            // We configure the size of default buffer to be the size of camera preview we want.
            Log.d(TAG, "createCameraPreviewSession() mTextureView:" + mTextureView);
            Log.d(TAG, "createCameraPreviewSession() Texture:" + texture);
            Log.d(TAG, "bufferSize:" + mBufferSize);
            Log.d(TAG, "previewSize:" + mPreviewSize);
            Log.d(TAG, "ID:" + PhotonCamera.getSettings().mCameraID + " deviceID:" + mCameraDevice.getId() + " logicalID:" + logicalID + " physicalID:" + physicalID);

            //Camera output
            if (!mBuildingIdleDual) {
                if (recordingAttempt != null && recordingAttempt.input.highSpeedFps != null) {
                    texture.setDefaultBufferSize(recordingAttempt.input.size.getWidth(),
                            recordingAttempt.input.size.getHeight());
                } else {
                    texture.setDefaultBufferSize(mBufferSize.getHeight(), mBufferSize.getWidth());
                }
                mLiveResizes++;
            }

            // This is the output Surface we need to start preview.
            if(surface == null) {
                DiagnosticDrainOwner.Obligation previewSurface = qualification == null ? null
                        : qualification.ledger.expect(recordingAttempt == null
                                ? DiagnosticDrainOwner.Kind.ORDINARY_SURFACE_HANDOFF
                                : DiagnosticDrainOwner.Kind.SURFACE_RELEASE,
                                new Object(), null);
                surface = new Surface(texture);
                if (qualification != null) qualification.ledger.bindResource(previewSurface, surface);
            }
            // We set up a CaptureRequest.Builder with the output Surface.
            setCaptureRequestBuilder(isBurstSession);

            // Here, we create a CameraCaptureSession for camera preview.
            List<Surface> surfaces = configureSurfaces(isBurstSession);
            Log.d(TAG, "createCameraPreviewSession() surfaces:" + Arrays.toString(surfaces.toArray()));
            ArrayList<OutputConfiguration> outputConfigurations = new ArrayList<>();
            long videoDynamicRange = android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            boolean wantVideoHdrSession = mIsRecordingVideo && mVideoHdrActive
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
            if (wantVideoHdrSession) {
                // Resolved in configureSurfaces() before the encoder was
                // prepared, so both already agree; just consume it here.
                videoDynamicRange = mPendingVideoDynamicRange;
                if (videoDynamicRange
                        == android.hardware.camera2.params.DynamicRangeProfiles.STANDARD) {
                    wantVideoHdrSession = false;
                    mVideoHdrActive = false;
                }
            }
            boolean hdrApplyFailed = false;
            String streamPhysicalId = getSessionStreamPhysicalId();
            final ImageReader hiResReader = recordingAttempt == null && !mIsRecordingVideo
                    && !panoramaStreamSession(isBurstSession) ? mImageReaderHiRes : null;
            final boolean hiResInSession = hiResReader != null;
            if (hiResInSession) {
                surfaces = new ArrayList<>(surfaces);
                surfaces.add(hiResReader.getSurface());
            }
            for (Surface surfacei : surfaces) {
                var config = new OutputConfiguration(surfacei);
                if(!Objects.equals(streamPhysicalId, logicalID) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P){
                    config.setPhysicalCameraId(streamPhysicalId);
                }
                if (hiResInSession && surfacei == hiResReader.getSurface()
                        && !isUltraHdrReader(hiResReader)
                        && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    config.addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
                }
                if (wantVideoHdrSession
                        && videoDynamicRange
                                != android.hardware.camera2.params.DynamicRangeProfiles.STANDARD) {
                    try {
                        if (mVideoRecorderSurface != null && surfacei == mVideoRecorderSurface) {
                            config.setDynamicRangeProfile(videoDynamicRange);
                            Log.d(TAG, "video HDR dynamic range profile=" + videoDynamicRange
                                    + " requested_transfer=" + (recordingAttempt == null
                                            ? "UNKNOWN" : videoTransfer(recordingAttempt.input)));
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "HDR dynamic range profile not applied", e);
                        hdrApplyFailed = true;
                    }
                }
                applyVideoStreamUseCases(config, surfacei);
                outputConfigurations.add(config);
            }
            if (hdrApplyFailed && mVideoHdrActive && mIsRecordingVideo) {
                if (recordingAttempt != null && recordingAttempt.input.lab) {
                    throw new IllegalStateException("Video Lab exact HDR output profile rejected");
                }
                // The HAL rejected the 10-bit output: re-prepare a consistent
                // SDR encoder instead of writing Main10 with SDR transfer.
                Log.w(TAG, "HDR output rejected, re-preparing SDR encoder");
                showToast("HDR output unsupported, recording SDR");
                try {
                    mVideoHdrActive = false;
                    mPendingVideoDynamicRange =
                            android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
                    if (mVideoRecorderSurface != null) {
                        removePreviewTarget(mVideoRecorderSurface);
                        mRecorderTargetAdded = false;
                    }
                    setUpMediaRecorder(false);
                    mVideoRecorderSurface = recorderSurfaceOf(recordingAttempt);
                    recordingAttempt.recorderSurface = mVideoRecorderSurface;
                    surfaces = recordingAttempt.input.recordOnly()
                            ? Collections.singletonList(mVideoRecorderSurface)
                            : Arrays.asList(surface, mVideoRecorderSurface);
                    if (!mRecorderTargetAdded) {
                        addPreviewTarget(mVideoRecorderSurface);
                        mRecorderTargetAdded = true;
                    }
                    outputConfigurations.clear();
                    String retryStreamPhysicalId = getSessionStreamPhysicalId();
                    for (Surface surfacei : surfaces) {
                        var config = new OutputConfiguration(surfacei);
                        if (!Objects.equals(retryStreamPhysicalId, logicalID)
                                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            config.setPhysicalCameraId(retryStreamPhysicalId);
                        }
                        applyVideoStreamUseCases(config, surfacei);
                        outputConfigurations.add(config);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "SDR fallback re-prepare failed: " + Log.getStackTraceString(e));
                    throw new IllegalStateException("SDR re-prepare failed", e);
                }
            }

            boolean highSpeedSession = recordingAttempt != null
                    && recordingAttempt.input.highSpeedFps != null;
            CaptureRequest sessionParams = highSpeedSession
                    ? buildHighSpeedSessionParams(recordingAttempt.input.highSpeedFps)
                    : buildSessionParams();
            int exactFps = recordingAttempt != null ? requestedVideoFps(recordingAttempt.input) : 30;
            if (recordingAttempt != null && recordingAttempt.input.exact()
                    && (sessionParams == null || !new Range<>(exactFps, exactFps).equals(
                            sessionParams.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE)))) {
                throw new IllegalStateException("Exact fixed " + exactFps + " fps session parameters are unavailable");
            }
            if (recordingAttempt != null && !ownsVideoLocked(recordingAttempt)) {
                throw new IllegalStateException("Recording camera was superseded");
            }
            if (recordingAttempt != null && recordingAttempt.input.recordOnly()) {
                boolean slowMotion = recordingAttempt.input.lab
                        && recordingAttempt.input.labRequest.slowMotion;
                boolean expectedHighSpeed = slowMotion
                        && !recordingAttempt.input.labRequest.regularSlowMotion;
                if ((slowMotion && highSpeedSession != expectedHighSpeed)
                        || outputConfigurations.size() != 1
                        || mVideoRecorderSurface == null
                        || outputConfigurations.get(0).getSurface() != mVideoRecorderSurface) {
                    throw new IllegalStateException(
                            "Recorder-only session requires one owned recorder output");
                }
                Log.d(TAG, "recorder-only session outputs=1 type="
                        + (highSpeedSession ? "CHS" : "REGULAR"));
            }

            final Object configurationIdentity = new Object();
            final CaptureRequest.Builder configurationBuilder = mPreviewRequestBuilder;
            final boolean configuringIdleDual = mBuildingIdleDual;
            final Surface configuringPhotoSurface = mIdlePhotoSurface;
            final Surface configuringVideoSurface = mIdleVideoSurface;
            final DiagnosticDrainOwner.Obligation configurationTicket = qualification == null ? null
                    : qualification.ledger.expect(DiagnosticDrainOwner.Kind.CONFIGURATION,
                            configurationIdentity, burstDevice);
            final DiagnosticDrainOwner.Obligation sessionCloseTicket =
                    qualification == null || recordingAttempt == null ? null
                            : qualification.ledger.expect(DiagnosticDrainOwner.Kind.SESSION_CLOSE,
                                    new Object(), burstDevice);
            CameraCaptureSession.StateCallback stateCallback =
                    new CameraCaptureSession.StateCallback() {
                @Override
                public void onConfigured(@NonNull CameraCaptureSession cameraCaptureSession) {
                    try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                            CameraBootTiming.SESSION_CONFIGURED_CALLBACK, sessionToken)) {
                        synchronized (mVideoLock) {
                            configuredLocked(cameraCaptureSession);
                        }
                        boundary.complete();
                    }
                }

                private void configuredLocked(CameraCaptureSession cameraCaptureSession) {
                    if (qualification != null) {
                        qualification.ledger.completedCallback(configurationTicket,
                                DiagnosticDrainOwner.Kind.CONFIGURATION, configurationIdentity);
                        if (qualification.ledger.deviceWasClosed(burstDevice)) {
                            cameraCaptureSession.close();
                            return;
                        }
                        if (sessionCloseTicket != null) {
                            qualification.ledger.bindResource(sessionCloseTicket, cameraCaptureSession);
                            mRetiringLogSessions.put(cameraCaptureSession, qualification);
                            Log.w(TAG, "VIDEO_LOG_QUALIFICATION CONFIGURE actual_onConfigured=true"
                                    + " requested=2 effect=UNKNOWN");
                        }
                    }
                    Log.d(TAG, "CameraCaptureSession onConfigured():" + cameraCaptureSession);
                    reconfigureWatchdog.cancel();
                    if (recordingAttempt != null) {
                        if (cameraCaptureSession.getDevice() != recordingAttempt.device) {
                            cameraCaptureSession.close();
                            return;
                        }
                        recordingAttempt.configurationPending = false;
                        if (mVideoAttempt != recordingAttempt) {
                            cameraCaptureSession.close();
                            return;
                        }
                        recordingAttempt.session = cameraCaptureSession;
                        if (!ownsVideoLocked(recordingAttempt)) {
                            if (recordingAttempt.closing) cameraCaptureSession.close();
                            else finishVideoLocked(recordingAttempt, false, "stale session configured");
                            return;
                        }
                    } else if (videoGeneration != mVideoGeneration.get()
                            || openToken.get() != sessionToken || mCameraDevice != burstDevice
                            || cameraCaptureSession.getDevice() != burstDevice
                            || mPreviewRequestBuilder != configurationBuilder
                            || (configuringIdleDual && (mIdlePhotoSurface != configuringPhotoSurface
                            || mIdleVideoSurface != configuringVideoSurface))) {
                        cameraCaptureSession.close();
                        return;
                    }
                    if (nightBurst && (CaptureCallback != burstCallback || activeNightSaver != burstSaver
                            || !burstSaver.hasPendingNightCapture() || mCameraDevice != burstDevice
                            || openToken.get() != sessionToken || cameraCaptureSession.getDevice() != burstDevice)) {
                        cameraCaptureSession.close();
                        return;
                    }
                    if (rawBurstOwner != null && (mRawCaptureOwner != rawBurstOwner || !onUnlimited
                            || rawBurstOwner.state() != RawCaptureOwner.State.ARMED
                            || !isCameraResumed || mSubjectClosing || CaptureCallback != burstCallback)) {
                        cameraCaptureSession.close();
                        return;
                    }
                    // The camera is already closed
                    if (null == mCameraDevice) {
                        return;
                    }
                    // When the session is ready, we start displaying the preview.
                    replaceCaptureSession(cameraCaptureSession);
                    if (recordingAttempt == null && !isBurstSession) {
                        armPreviewFrameWatchdog(
                                sessionToken,
                                cameraCaptureSession,
                                getSessionStreamPhysicalId());
                    }
                    if (configuringIdleDual && configuringPhotoSurface != null && configuringVideoSurface != null
                            && !mIsRecordingVideo && sessionToken == openToken.get()) {
                        mIdleDualSession = cameraCaptureSession;
                        mIdleDualHasResult = false;
                        mIdleDualToken = sessionToken;
                        mLiveTraceRecords = 0;
                        rememberLiveOwners();
                        mTextureView.setLivePreviewListener(CaptureController.this::onLivePreviewDraw);
                        Log.d(TAG, "LIVE_MODE configured native_dual=1");
                    }
                    if (recordingAttempt == null && qualification == null && !isBurstSession
                            && isCameraResumed && sessionToken == startupOpenToken) {
                        markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.SESSION_CONFIGURED);
                    }
                    mSubjectSession = cameraCaptureSession;
                    mSubjectSessionBuilder = mPreviewRequestBuilder;
                    mSubjectSessionToken = sessionToken;
                    try {
                        configureRepeatingPreviewBuilder(qualification != null);
                        // Restore manual controls together before the first recovered repeating request.
                        boolean recoverInterval = intervalManualRecoveryCurrent() && intervalManualRecovery.needsPreview();
                        // Starting/stopping the encoder replaces the builder. Apply all manual
                        // controls before publishing its first frame, without intermediate submits.
                        boolean videoControls = isVideoMode() && qualification == null && !mHighSpeedRecording
                                && !safePreviewWithoutRaw && paramController != null && paramController.isManualMode();
                        if (recoverInterval || videoControls) {
                            applyingSessionControls = true;
                            try {
                                paramController.setupPreview();
                            } finally {
                                applyingSessionControls = false;
                            }
                        }
                        if (recoverInterval) {
                            intervalManualRecovery.previewApplied();
                            if (intervalManualRecovery.complete()) clearIntervalManualRecovery();
                        }
                        try (var trace = startupRequests.scope(CameraRequestTiming.CONFIGURED_PREVIEW,
                                startupRun, sessionToken)) {
                            CaptureRequest next = buildPreviewRequest();
                            mPreviewInputRequest = next;
                            recordStartupRequest(CameraRequestTiming.PUBLISHED, next, null, -1);
                            if (rebuildingForCapture) {
                                if (rawBurstOwner != null) {
                                    mRawCaptureSequenceId = mCaptureSession.setRepeatingRequest(
                                            burstRequests.get(0), burstSubmissionCallback, mBackgroundHandler);
                                } else if (nightBurst) {
                                    mCaptureSession.captureBurst(burstRequests, burstSubmissionCallback, mBackgroundHandler);
                                } else if (safePreviewWithoutRaw) {
                                    mCaptureSession.captureBurst(captures,
                                            burstSubmissionCallback, mBackgroundHandler);
                                } else switch (CameraFragment.mSelectedMode) {
                                    case NIGHT:
                                    case PHOTO:
                                    case MOTION:
                                        mCaptureSession.captureBurst(captures, burstSubmissionCallback, mBackgroundHandler);
                                        break;
                                    case VIDEO:
                                        // VIDEO never bursts: fall through to repeating preview.
                                        submitVideoRepeating();
                                        break;
                                    case UNLIMITED:
                                    case RAWVIDEO:
                                        mCaptureSession.setRepeatingBurst(captures, CaptureCallback, mBackgroundHandler);
                                        break;
                                }
                            } else {
                                //if(mSelectedMode != CameraMode.VIDEO)
                                submitVideoRepeating();
                                if (!isVideoMode()) {
                                    // Photo-mode AF trigger dance; in VIDEO it would
                                    // clobber CONTINUOUS_VIDEO back to the photo pref.
                                    unlockFocus();
                                }
                            }
                        }
                    } catch (Exception e) {
                        if (burstCallback != null) burstCallback.submissionFailed(e, false);
                        Log.e(TAG, Log.getStackTraceString(e));
                        if (recordingAttempt != null) {
                            finishVideoLocked(recordingAttempt, false, "record request failed");
                            if (!recordingAttempt.fallingBack) showToast("Video recording request failed");
                            return;
                        }
                        if (safePreviewWithoutRaw && isBurstSession) {
                            runOnMain(() -> createCameraPreviewSession(false));
                            return;
                        }
                    }
                    // A configured session completes the current switch cycle;
                    // a newer pending target (if any) starts from here.
                    onPreviewConfigured(sessionToken);
                    if (recordingAttempt != null)
                        runOnDiagnosticUi(() -> {
                            synchronized (mVideoLock) {
                                if (!ownsVideoLocked(recordingAttempt)
                                        || recordingAttempt.session != cameraCaptureSession
                                        || !recordingAttempt.prepared || recordingAttempt.started) return;
                                startVideoRecorder(recordingAttempt);
                            }
                        });
                }

                @Override
                public void onConfigureFailed(
                        @NonNull CameraCaptureSession cameraCaptureSession) {
                    Log.d(TAG, "CameraCaptureSession onConfigureFailed()");
                    reconfigureWatchdog.cancel();
                    synchronized (mVideoLock) {
                        if (hiResInSession && mImageReaderHiRes == hiResReader && recordingAttempt == null) {
                            cameraCaptureSession.close();
                            disableHiRes("session configuration failed");
                            if (videoGeneration == mVideoGeneration.get() && isCameraResumed
                                    && !mSubjectClosing && sessionToken == openToken.get()) {
                                createCameraPreviewSessionLocked(false);
                            }
                            return;
                        }
                        if (qualification != null) {
                            qualification.ledger.completedCallback(configurationTicket,
                                    DiagnosticDrainOwner.Kind.CONFIGURATION, configurationIdentity);
                            if (qualification.ledger.deviceWasClosed(burstDevice)) return;
                            if (sessionCloseTicket != null) {
                                qualification.ledger.bindResource(sessionCloseTicket, cameraCaptureSession);
                                mRetiringLogSessions.put(cameraCaptureSession, qualification);
                            } else {
                                qualification.ledger.beginRestoration(VideoQualificationContext.Reason.ABORT);
                                registerDiagnosticSessionClose(cameraCaptureSession);
                                qualification.ledger.failedConfigurationSession(cameraCaptureSession);
                                registerDiagnosticDeviceClose(burstDevice);
                                burstDevice.close();
                                Log.e(TAG, "UNKNOWN: ordinary diagnostic restoration configuration failed");
                                return;
                            }
                        }
                        if (recordingAttempt != null) {
                            onVideoConfigureFailed(recordingAttempt, cameraCaptureSession);
                            return;
                        }
                        if (videoGeneration != mVideoGeneration.get()) return;
                        if (configuringIdleDual && isCameraResumed && !mSubjectClosing
                                && sessionToken == openToken.get() && mCameraDevice == burstDevice
                                && mPreviewRequestBuilder == configurationBuilder
                                && mIdlePhotoSurface == configuringPhotoSurface
                                && mIdleVideoSurface == configuringVideoSurface) {
                            cameraCaptureSession.close();
                            fallbackIdleDual(sessionToken, 7);
                            return;
                        }
                    }
                    if (burstCallback != null) burstCallback.submissionFailed(null, true);
                    onPreviewConfigureFailed(sessionToken, isBurstSession);
                }

                @Override
                public void onClosed(@NonNull CameraCaptureSession closed) {
                    if (recordingAttempt != null) onVideoSessionClosed(recordingAttempt, closed);
                    else acknowledgeDiagnosticSessionClosed(closed);
                }
            };
            if (recordingAttempt == null && qualification == null && !isBurstSession
                    && isCameraResumed && sessionToken == startupOpenToken) {
                markStartup(com.particlesdevs.photoncamera.util.CameraStartupTiming.SESSION_REQUEST_BEGIN);
            }
            if (recordingAttempt == null && qualification == null && !isBurstSession && mMainHandler != null) {
                reconfigureWatchdog.arm(mMainHandler, RECONFIGURE_TIMEOUT_MS, () -> {
                    if (sessionToken != openToken.get() || !isCameraResumed || mSubjectClosing) return;
                    Log.e(TAG, "RECONFIGURE_WATCHDOG session configuration hung token=" + sessionToken
                            + "; restarting camera");
                    restartCamera();
                });
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                SessionConfiguration configuration = new SessionConfiguration(
                        resolveVideoSessionType(),
                        outputConfigurations,
                        qualification == null ? processExecutor
                                : qualification.callbackExecutor(processExecutor, recordingAttempt == null),
                        stateCallback
                );
                if (sessionParams != null) {
                    try {
                        configuration.setSessionParameters(sessionParams);
                    } catch (Exception e) {
                        if (recordingAttempt != null && recordingAttempt.input.exact()) {
                            throw new IllegalStateException("Exact video session parameters rejected", e);
                        }
                        Log.w(TAG, "setSessionParameters failed, continuing without", e);
                    }
                }
                if (configuringIdleDual && !idleDualSupported(configuration, outputConfigurations, stateCallback)) {
                    fallbackIdleDual(sessionToken, 4);
                    return;
                }
                if (hiResInSession && !mCameraDevice.isSessionConfigurationSupported(configuration)) {
                    throw new IllegalStateException("Camera provider rejected the maximum-resolution stream combination");
                }
                if (recordingAttempt != null) recordingAttempt.configurationPending = true;
                try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                        CameraBootTiming.SESSION_CREATE_API, sessionToken)) {
                    mCameraDevice.createCaptureSession(configuration);
                    boundary.complete();
                }
            } else {
                if (recordingAttempt != null) recordingAttempt.configurationPending = true;
                try (CameraBootTiming.Boundary boundary = CameraBootTiming.beginBoundary(
                        CameraBootTiming.SESSION_CREATE_API, sessionToken)) {
                    mCameraDevice.createCaptureSession(surfaces, stateCallback, mBackgroundHandler);
                    boundary.complete();
                }
            }
        } catch (Exception e) {
            if (burstCallback != null) burstCallback.submissionFailed(e, true);
            Log.e(TAG, Log.getStackTraceString(e));
            if (mImageReaderHiRes != null && recordingAttempt == null) {
                disableHiRes("session creation rejected: " + e);
                if (isCameraResumed && !mSubjectClosing && sessionToken == openToken.get()
                        && mCameraDevice == burstDevice) {
                    createCameraPreviewSessionLocked(false);
                    return;
                }
            }
            if (mBuildingIdleDual && recordingAttempt == null && !isBurstSession
                    && isCameraResumed && !mSubjectClosing && sessionToken == openToken.get()
                    && mCameraDevice == burstDevice) {
                fallbackIdleDual(sessionToken, 8);
                return;
            }
            if (recordingAttempt != null) {
                recordingAttempt.configurationPending = false;
                finishVideoLocked(recordingAttempt, false, "record setup failed");
                if (!recordingAttempt.fallingBack) showToast("Video recording unsupported: " + e.getMessage());
            } else {
                onPreviewSessionFailed(sessionToken, isBurstSession);
            }
        }
    }

    private CaptureRequest buildHighSpeedSessionParams(Range<Integer> range) throws CameraAccessException {
        if (range == null || range.getLower() < 60 || !range.getLower().equals(range.getUpper())) {
            throw new IllegalArgumentException("High-speed initialization requires the owned fixed FPS range");
        }
        CaptureRequest.Builder builder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        // Initialize the advertised session key before the HAL chooses its sensor mode.
        // Do not import regular-session tunable lists into constrained high-speed.
        builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
        applySlowMotionSessionStabilization(builder);
        applyRawlessProviderAutofocus(builder);
        Log.d(TAG, "high-speed session initialization fps=" + range);
        return builder.build();
    }

    private void applySlowMotionSessionStabilization(CaptureRequest.Builder builder) {
        VideoAttempt attempt = mVideoAttempt;
        if (attempt != null && attempt.input.lab && attempt.input.labRequest.slowMotion) {
            // The HFR pipeline (MCTFE node) faults with stabilization on; always request it off.
            builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF);
            Log.d(TAG, "slow-motion session stabilization eis="
                    + builder.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE)
                    + " ois=" + builder.get(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE));
        }
    }

    /**
     * Builds session parameters from session-init tunable keys (sensor list
     * for the current physical id, plus the active video SDR/HDR list in
     * VIDEO mode). Only keys the HAL advertises via available-session-keys
     * are included; anything else would fail session creation. Returns null
     * when there is nothing to apply. Support flags are persisted back so
     * the settings rows show honest green/red status.
     */
    private CaptureRequest buildSessionParams() {
        if (physicalProviderProbeActive()) {
            try {
                return providerProbe.buildSessionParameters(mCameraDevice);
            } catch (CameraAccessException error) {
                providerProbe.fail();
                Log.e(TAG, "Provider probe session request failed", error);
                throw new IllegalStateException("Provider probe session request failed", error);
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null;
        if (mCameraDevice == null) return null;
        android.content.Context context = PhotonCamera.getSettingsManagerStatic() != null
                ? PhotonCamera.getSettingsManagerStatic().getContext() : null;
        if (context == null) return null;
        String tunablePhysicalId = getTunablePhysicalId();
        List<VendorTagUtils.TunableKey> sensorFull =
                com.particlesdevs.photoncamera.settings.TunableKeyManager.loadKeys(
                        context, tunablePhysicalId);
        List<VendorTagUtils.TunableKey> sensorKeys =
                com.particlesdevs.photoncamera.settings.TunableKeyManager.sessionSubset(sensorFull);
        boolean videoMode = PhotonCamera.getSettings() != null
                && PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO;
        // Video session parameters carry the requested frame rate so the HAL
        // selects the sensor mode during configure, before streaming starts.
        Range<Integer> videoFpsRange = videoMode ? getSelectedFpsRange() : null;
        List<VendorTagUtils.TunableKey> videoFull = null;
        boolean videoListIsHdr = false;
        List<VendorTagUtils.TunableKey> videoKeys = new java.util.ArrayList<>();
        try {
            if (videoMode) {
                videoListIsHdr = mVideoHdrActive && mIsRecordingVideo;
                videoFull = videoListIsHdr
                        ? com.particlesdevs.photoncamera.settings.TunableKeyManager.loadVideoHdrKeys(context)
                        : com.particlesdevs.photoncamera.settings.TunableKeyManager.loadVideoKeys(context);
                videoKeys = com.particlesdevs.photoncamera.settings.TunableKeyManager.sessionSubset(videoFull);
            }
        } catch (Exception e) {
            if (DiagnosticWriteScope.readOnly()) throw DiagnosticWriteScope.unsupportedRead("session.videoList", e);
            Log.w(TAG, "buildSessionParams: video list load failed", e);
        }
        if (sensorKeys.isEmpty() && videoKeys.isEmpty() && videoFpsRange == null
                && !safePreviewWithoutRaw) return null;
        CaptureRequest.Builder builder;
        try {
            builder = mCameraDevice.createCaptureRequest(
                    (mIsRecordingVideo || videoMode)
                            ? CameraDevice.TEMPLATE_RECORD
                            : CameraDevice.TEMPLATE_PREVIEW);
        } catch (Exception e) {
            if (DiagnosticWriteScope.readOnly()) throw DiagnosticWriteScope.unsupportedRead("session.builder", e);
            Log.w(TAG, "buildSessionParams: request creation failed", e);
            return null;
        }
        int applied = 0;
        applied += setSessionKeys(builder, sensorKeys);
        applied += setSessionKeys(builder, videoKeys);
        if (videoFpsRange != null) {
            try {
                builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, videoFpsRange);
                builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                        videoStabilizationRequestMode());
                applied++;
                Log.d(TAG, "buildSessionParams: fps range=" + videoFpsRange);
            } catch (Exception e) {
                if (DiagnosticWriteScope.readOnly()) throw DiagnosticWriteScope.unsupportedRead("session.fps", e);
                Log.w(TAG, "buildSessionParams: fps range rejected", e);
            }
        }
        VideoAttempt qualificationAttempt = mVideoAttempt;
        if (qualificationAttempt != null && mIsRecordingVideo && qualificationAttempt.input.qualification) {
            mLogQualification.apply(builder, mCameraDevice);
            applied++;
        }
        if (safePreviewWithoutRaw) {
            applyRawlessProviderAutofocus(builder);
            applied++;
        }
        if (applied == 0) return null;
        try {
            com.particlesdevs.photoncamera.settings.TunableKeyManager.saveKeys(
                    context, tunablePhysicalId, sensorFull);
            if (videoFull != null) {
                if (videoListIsHdr) {
                    com.particlesdevs.photoncamera.settings.TunableKeyManager.saveVideoHdrKeys(
                            context, videoFull);
                } else {
                    com.particlesdevs.photoncamera.settings.TunableKeyManager.saveVideoKeys(
                            context, videoFull);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "buildSessionParams: status persist failed", e);
        }
        try {
            VideoAttempt attempt = mVideoAttempt;
            if (attempt != null && attempt.input.lab && attempt.input.labRequest.regularSlowMotion) {
                applySlowMotionSessionStabilization(builder);
            }
            Log.d(TAG, "buildSessionParams: applied " + applied + " session params");
            return builder.build();
        } catch (Exception e) {
            if (DiagnosticWriteScope.readOnly()) throw DiagnosticWriteScope.unsupportedRead("session.build", e);
            Log.w(TAG, "buildSessionParams: build failed", e);
            return null;
        }
    }

    /**
     * Sets session-init keys on a session-params builder (plain set only,
     * never physical duplication). Keys are attempted unconditionally:
     * vendor HALs commonly accept tags that
     * {@code getAvailableSessionKeys()} does not advertise (e.g. OPlus EIS
     * controls), so advertisement must not gate them. Support is recorded
     * from the actual set result, so the settings UI shows real red/green
     * feedback. Returns the number applied.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private int setSessionKeys(CaptureRequest.Builder builder,
            List<VendorTagUtils.TunableKey> keys) {
        int applied = 0;
        if (builder == null || keys == null) return 0;
        for (VendorTagUtils.TunableKey tunableKey : keys) {
            VendorTagUtils.validateDiagnosticTunable(tunableKey);
            if (tunableKey == null) continue;
            tunableKey.tested = true;
            if (!"CaptureRequest".equals(tunableKey.type)
                    || tunableKey.name == null || tunableKey.name.isEmpty()) {
                tunableKey.supported = false;
                continue;
            }
            try {
                CaptureRequest.Key<?> key = tunableKey.toCaptureRequestKey();
                Object parsedValue = tunableKey.parseValue();
                ((CaptureRequest.Builder) builder).set((CaptureRequest.Key) key, parsedValue);
                tunableKey.supported = true;
                applied++;
                Log.d(TAG, "Applied session key " + tunableKey.name + " = " + tunableKey.value);
            } catch (Exception e) {
                if (DiagnosticWriteScope.readOnly()) throw DiagnosticWriteScope.unsupportedRead("session.tunable", e);
                tunableKey.supported = false;
                Log.w(TAG, "session key rejected, not applied: " + tunableKey.name, e);
            }
        }
        return applied;
    }

    @NotNull
    private List<Surface> configureSurfaces(boolean isBurstSession) throws IOException {
        if (panoramaStreamSession(isBurstSession)) {
            // Panorama: preview + a ~2 MP YUV stream with sensor timestamps; no still outputs.
            return Arrays.asList(surface, panoramaStream.surface());
        }
        if (!isBurstSession && !mIsRecordingVideo && mImageReaderHiRes != null) {
            // Do not require a second, binned still output alongside the maximum-resolution stream.
            return Collections.singletonList(surface);
        }
        boolean rawRequired = !safePreviewWithoutRaw || mBuildingIdleDual;
        if (mImageReaderPreview == null || (rawRequired && mImageReaderRaw == null)) {
            throw new IllegalStateException("Preview/RAW ImageReader not ready (preview="
                    + mImageReaderPreview + ", raw=" + mImageReaderRaw + ")");
        }
        if (mBuildingIdleDual) return IdleDebug.noRaw()
                ? Arrays.asList(mIdlePhotoSurface, mIdleVideoSurface)
                : Arrays.asList(mIdlePhotoSurface, mIdleVideoSurface, mImageReaderRaw.getSurface());
        if (safePreviewWithoutRaw && !mIsRecordingVideo) {
            return isBurstSession
                    ? Arrays.asList(surface, mImageReaderPreview.getSurface())
                    : Collections.singletonList(surface);
        }
        List<Surface> surfaces = Arrays.asList(surface, mImageReaderPreview.getSurface());
        if (isDualSession) {
            if (isBurstSession) {
                surfaces = Arrays.asList(mImageReaderPreview.getSurface(), mImageReaderRaw.getSurface());
            }
            if (mTargetFormat == mPreviewTargetFormat) {
                surfaces = Arrays.asList(surface, mImageReaderPreview.getSurface());
            }
        } else {
           if("samsung".equalsIgnoreCase(Build.BRAND)){
                surfaces = Arrays.asList(surface, mImageReaderRaw.getSurface());
            } else {
                surfaces = Arrays.asList(surface, mImageReaderPreview.getSurface(), mImageReaderRaw.getSurface());
            }
           if(PhotonCamera.getSettings().previewFormat == 0) {
                surfaces = Arrays.asList(surface, mImageReaderRaw.getSurface());
           }
        }
        if (mIsRecordingVideo) {
            // Resolve the 10-bit session profile BEFORE preparing the encoder
            // so both degrade to SDR together when 10-bit output is
            // unavailable (otherwise the file ends up Main10 with SDR
            // transfer: BT.2020 primaries + BT.709 transfer).
            mPendingVideoDynamicRange = 0L;
            boolean allowHdr = true;
            VideoAttempt ownedAttempt = mVideoAttempt;
            if (ownedAttempt != null && ownedAttempt.input.lab) {
                VideoLab.Request request = ownedAttempt.input.labRequest;
                String characteristicsId = getSessionStreamPhysicalId();
                if (request.hdr()) {
                    if (mCameraDevice != ownedAttempt.device
                            || !Objects.equals(ownedAttempt.streamId, getSessionStreamPhysicalId())) {
                        throw new IllegalStateException("Video Lab actual routed camera changed after admission");
                    }
                    CameraCharacteristics chars = mCameraCharacteristicsMap == null ? null
                            : mCameraCharacteristicsMap.get(characteristicsId);
                    if (chars == null) {
                        throw new IllegalArgumentException("Video Lab routed camera characteristics unavailable");
                    }
                    try {
                        mPendingVideoDynamicRange = VideoLab.requireDynamicRange(request,
                                hasTenBitCapability(chars), chars.get(
                                        CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES));
                    } catch (IllegalArgumentException unlisted) {
                        // The session itself decides; a refusal falls back like any other failed start.
                        Log.w(TAG, "trying unlisted HDR input: " + unlisted.getMessage());
                        mPendingVideoDynamicRange = request.dynamicRange();
                    }
                }
                Log.w(TAG, "EXPERIMENTAL_VIDEO_LAB exact "
                        + (request.hdr() ? "HDR" : "SDR") + " input="
                        + mPendingVideoDynamicRange + ";routed_camera=" + characteristicsId
                        + ";record_only_hdr=" + request.recordOnlyHdr
                        + ";preview_during_record=" + !request.recordOnly
                        + ";record_only_capture=" + request.recordOnly);
                if (request.recordOnly && activity != null) UserMessages.info(request.slowMotion
                        ? activity.getString(R.string.video_lab_slow_motion_record_only_detail)
                        : "HDR recording • preview paused until Stop");
            } else if (isVideoHdrRequested()
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                try {
                    mPendingVideoDynamicRange = resolveVideoDynamicRangeProfile();
                } catch (Exception e) {
                    Log.w(TAG, "HDR dynamic range resolve failed, using SDR session", e);
                    mPendingVideoDynamicRange = 0L;
                }
                if (mPendingVideoDynamicRange
                        == android.hardware.camera2.params.DynamicRangeProfiles.STANDARD) {
                    allowHdr = false;
                    Log.w(TAG, "no 10-bit dynamic range profile, recording SDR");
                    showToast("HDR not available on this camera, recording SDR");
                }
            }
            setUpMediaRecorder(allowHdr);
            VideoAttempt attempt = mVideoAttempt;
            VideoLogQualification qualification = attempt.input.qualification ? mLogQualification : null;
            DiagnosticDrainOwner.Obligation surfaceCreation = qualification == null ? null
                    : qualification.ledger.expect(DiagnosticDrainOwner.Kind.SURFACE_RELEASE, new Object(), null);
            mVideoRecorderSurface = recorderSurfaceOf(attempt);
            if (qualification != null) qualification.ledger.bindResource(surfaceCreation, mVideoRecorderSurface);
            mVideoRecorderSurface = startAutoFrame(attempt, startSuperSteadyEis(attempt, mVideoRecorderSurface));
            attempt.recorderSurface = mVideoRecorderSurface;
            surfaces = attempt.input.recordOnly()
                    ? Collections.singletonList(mVideoRecorderSurface)
                    : Arrays.asList(surface, mVideoRecorderSurface);
            if (!mRecorderTargetAdded) {
                if (!attempt.input.qualification) {
                    synchronized (mVideoLock) { addVideoLabRecordingTargetsLocked(attempt); }
                } else {
                    addPreviewTarget(mVideoRecorderSurface);
                }
                mRecorderTargetAdded = true;
            }
        } else if (isVideoMode()) {
            // Idle VIDEO preview: record-ready session with the preview surface
            // only. Still ImageReaders stay out so no photo bandwidth is spent
            // and starting a recording needs no session rebuild.
            surfaces = Arrays.asList(surface);
        }
        return surfaces;
    }

    /** Recorder Surface captured at setup, for reliable OutputConfiguration matching. */
    private Surface mVideoRecorderSurface;
    /**
     * 10-bit session profile resolved before the encoder is prepared
     * ({@code 0} = STANDARD/SDR). Avoids referencing DynamicRangeProfiles in
     * an initializer so the class stays loadable below API 33.
     */
    private long mPendingVideoDynamicRange = 0L;
    /** Guards the recorder target against double-add on SDR-fallback retry. */
    private boolean mRecorderTargetAdded = false;

    /** True when the camera is in VIDEO mode (idling or recording). */
    public boolean isVideoMode() {
        try {
            return PhotonCamera.getSettings() != null
                    && PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO;
        } catch (Exception e) {
            return false;
        }
    }

    /** Physical id of the active logical member (null when synthetic/none). */
    private String mLogicalMemberPhysical;
    /** Pill id of the active logical member (e.g. "5#2"), or null. */
    private String mActiveLogicalMemberId;
    /** In-flight smooth-zoom animator for logical pill taps (null when idle). */
    private volatile ZoomRamp mZoomRamp;
    private final java.util.concurrent.atomic.AtomicReference<Runnable> mNextZoomFrame =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final ZoomGate mPullGate = new ZoomGate();
    private java.util.function.Consumer<Float> mZoomRampStep;
    private Runnable mZoomRampEnd;
    private String mLogicalAnchoredSelection;
    /** Last ratio actually submitted in logical mode (animation seed). */
    private float mLogicalRenderRatio;
    /** Smooth logical pill-tap zoom duration in ms. */

    /** Pill id of the active logical member, or null when not in logical mode. */
    public String getActiveLogicalMemberId() {
        return mActiveLogicalMemberId;
    }

    /** True when video logical-id mode is effectively active. */
    public boolean isVideoLogicalActive() {
        try {
            return LogicalCameraResolver.isVideoLogicalActive(activity);
        } catch (Exception e) {
            return false;
        }
    }

    /** Member list driving the pill/zoom in video logical mode (empty when inactive). */
    @NonNull
    public List<LogicalCameraResolver.Member> getEffectiveLogicalMembers() {
        try {
            if (!isVideoLogicalActive()) return Collections.emptyList();
            return LogicalCameraResolver.resolveEffectiveMembers(
                    activity, PreferenceKeys.getVideoLogicalId());
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * Physical id whose stream the session outputs should come from. In video
     * logical mode on API 30+ the logical HAL switches internally (untagged);
     * below API 30 (no zoom-ratio API) member streams are targeted explicitly.
     */
    private String getSessionStreamPhysicalId() {
        try {
            if (isVideoLogicalActive()
                    && Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                    && mLogicalMemberPhysical != null && !mLogicalMemberPhysical.isEmpty()) {
                return mLogicalMemberPhysical;
            }
        } catch (Exception ignored) {
        }
        return physicalID;
    }

    /**
     * Feeds logical member entries to the zoom controller and anchors the
     * member nearest the current target (preselect). Returns the anchor
     * member id for the pill highlight.
     */
    @NonNull
    public String configureLogicalZoomLenses(
            @NonNull List<LogicalCameraResolver.Member> members) {
        String anchor = "";
        try {
            cancelLogicalZoom();
            mLogicalRenderRatio = 0f;
            List<ZoomController.LensEntry> entries = new ArrayList<>();
            for (int i = 0; i < members.size(); i++) {
                LogicalCameraResolver.Member m = members.get(i);
                if (m == null) continue;
                float maxD = (i + 1 < members.size())
                        ? members.get(i + 1).zoomFactor / m.zoomFactor
                        : Math.max(1f, m.maxDigitalZoom);
                entries.add(new ZoomController.LensEntry(m.memberId,
                        ZoomController.handoverRatio(m.zoomFactor), maxD));
                if (anchor.isEmpty()) anchor = m.memberId;
            }
            zoomController.setLenses(entries);
            float target = zoomController.getZoomRatio();
            float best = Float.MAX_VALUE;
            for (LogicalCameraResolver.Member m : members) {
                if (m == null) continue;
                float d = Math.abs(m.zoomFactor - target);
                if (d < best) {
                    best = d;
                    anchor = m.memberId;
                }
            }
            String selected = PreferenceKeys.getCameraID();
            if (!selected.equals(mLogicalAnchoredSelection)) {
                for (LogicalCameraResolver.Member m : members) {
                    if (m != null && selected.equals(m.physicalId)) anchor = m.memberId;
                }
                zoomController.anchorTo(anchor);
                mLogicalAnchoredSelection = selected;
                if (mPreviewRequestBuilder != null && mVideoAttempt == null) {
                    applyZoom(mPreviewRequestBuilder);
                    rebuildPreviewBuilder();
                }
            } else {
                zoomController.setActiveLens(anchor);
            }
            mActiveLogicalMemberId = anchor;
            LogicalCameraResolver.Member anchored =
                    LogicalCameraResolver.findMember(members, anchor);
            mLogicalMemberPhysical =
                    (anchored != null && !anchored.synthetic) ? anchored.physicalId : null;
            Log.d(TAG, "logical zoom lenses=" + entries.size() + " anchor=" + anchor);
        } catch (Exception e) {
            Log.w(TAG, "configureLogicalZoomLenses failed", e);
        }
        return anchor;
    }

    /**
     * Pill tap on a logical member: smooth-zooms to the member native ratio
     * instead of jumping, without reopening the camera. Pre-R snaps (no
     * zoom-ratio API to animate through).
     */
    public void zoomToLogicalMember(@NonNull String memberId) {
        if (!allowCameraChange(memberId)) return;
        try {
            if (!isVideoLogicalActive()) return;
            List<LogicalCameraResolver.Member> members = getEffectiveLogicalMembers();
            LogicalCameraResolver.Member target =
                    LogicalCameraResolver.findMember(members, memberId);
            if (target == null) return;
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                // Video mode never uses detent snap + hysteresis (see setZoom).
                String switchTo = zoomController.setTargetZoom(target.zoomFactor, 0.5f, 0.5f, false);
                if (switchTo != null) {
                    requestLensSwitch(switchTo);
                } else if (mPreviewRequestBuilder != null) {
                    applyZoom(mPreviewRequestBuilder);
                    rebuildPreviewBuilder();
                }
                try {
                    cameraEventsListener.onLogicalZoomProgress(zoomController.getZoomRatio());
                } catch (Exception ignored) {
                }
                return;
            }
            startLogicalZoom(memberId, target.zoomFactor);
        } catch (Exception e) {
            Log.w(TAG, "zoomToLogicalMember failed", e);
        }
    }

    /**
     * Animates CONTROL_ZOOM_RATIO from the last rendered value to the target
     * through the seamless-apply path (no session churn), then commits the
     * zoom-controller state and member bookkeeping. Interruptible: any new
     * tap, gesture, mode/lens change or lifecycle event cancels first.
     */
    private void startLogicalZoom(@NonNull final String memberId, final float to) {
        if (!allowCameraChange(memberId)) return;
        try {
            cancelLogicalZoom();
            float from = mLogicalRenderRatio > 0f ? mLogicalRenderRatio : zoomController.getZoomRatio();
            if (Math.abs(to - from) < 1e-4f) {
                String switchTo = zoomController.setTargetZoom(to, 0.5f, 0.5f, false);
                if (switchTo != null) {
                    requestLensSwitch(switchTo);
                } else if (mPreviewRequestBuilder != null) {
                    applyZoom(mPreviewRequestBuilder);
                    rebuildPreviewBuilder();
                }
                try {
                    cameraEventsListener.onLogicalZoomProgress(to);
                } catch (Exception ignored) {
                }
                return;
            }
            mLogicalRenderRatio = from;
            startZoomRamp(from, to, value -> {
                try {
                    if (mVideoAttempt != null) return;
                    if (mPreviewRequestBuilder != null) {
                        applyZoomLogical(mPreviewRequestBuilder, value);
                        rebuildPreviewBuilder();
                    }
                    mMainHandler.post(() -> cameraEventsListener.onLogicalZoomProgress(value));
                } catch (Exception e) {
                    Log.w(TAG, "logical zoom tick failed", e);
                }
            }, () -> {
                if (!allowCameraChange(memberId)) return;
                try {
                    String switchTo = zoomController.setTargetZoom(to, 0.5f, 0.5f, false);
                    if (switchTo != null) {
                        requestLensSwitch(switchTo);
                    } else if (mPreviewRequestBuilder != null) {
                        applyZoom(mPreviewRequestBuilder);
                        rebuildPreviewBuilder();
                    }
                    try {
                        cameraEventsListener.onLogicalZoomProgress(to);
                    } catch (Exception ignored) {
                    }
                } catch (Exception e) {
                    Log.w(TAG, "logical zoom commit failed", e);
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "startLogicalZoom failed", e);
        }
    }

    /** Cancels any in-flight smooth logical zoom (safe from any thread). */
    private void cancelLogicalZoom() {
        try {
            if (Looper.myLooper() != Looper.getMainLooper()) {
                mMainHandler.post(this::cancelLogicalZoom);
                return;
            }
            synchronized (mVideoLock) {
                mZoomRamp = null;
            }
        } catch (Exception e) {
            Log.w(TAG, "cancelLogicalZoom failed", e);
        }
    }

    /** Seamless member switch on the open logical device (no reopen). */
    private void applyLogicalMemberSwitch(@NonNull String memberId) {
        if (!allowCameraChange(memberId)) return;
        try {
            List<LogicalCameraResolver.Member> members = getEffectiveLogicalMembers();
            LogicalCameraResolver.Member target =
                    LogicalCameraResolver.findMember(members, memberId);
            if (target == null) return;
            mActiveLogicalMemberId = memberId;
            mLogicalMemberPhysical = target.synthetic ? null : target.physicalId;
            // Per-sensor settings (including the OIS mode) follow the newly
            // active member instead of staying on the previous lens.
            try {
                SensorConfigInjector.applyToSensor(getTunablePhysicalId(), this);
            } catch (Exception e) {
                Log.w(TAG, "member sensor config refresh failed", e);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (mPreviewRequestBuilder != null) {
                    applyOisMode(mPreviewRequestBuilder, false);
                    applyZoom(mPreviewRequestBuilder);
                    rebuildPreviewBuilder();
                }
            } else {
                // Pre-R has no zoom-ratio API: rebuild the session on the
                // member's physical stream instead (brief freeze, no reopen).
                createCameraPreviewSession(false);
            }
            try {
                cameraEventsListener.onLogicalMemberChanged(memberId);
            } catch (Exception ignored) {
            }
            Log.d(TAG, "logical member switch -> " + memberId
                    + " ratio=" + zoomController.getZoomRatio());
        } catch (Exception e) {
            Log.w(TAG, "applyLogicalMemberSwitch failed", e);
        }
    }

    /**
     * Derives the auto-mode fallback range from the camera's advertised FPS
     * ranges: lowest supported lower bound up to 30fps.
     */
    private void populateFpsRanges(CameraCharacteristics characteristics) {
        try {
            if (characteristics == null) {
                Log.w(TAG, "populateFpsRanges: no characteristics, keeping previous range");
                return;
            }
            Range<Integer>[] ranges = characteristics.get(
                    CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (ranges == null) {
                ranges = new Range[1];
                ranges[0] = new Range<>(14, 30);
            }
            int minLower = Integer.MAX_VALUE;
            for (Range<Integer> range : ranges) {
                if (range != null && range.getLower() < minLower) {
                    minLower = range.getLower();
                }
            }
            if (minLower == Integer.MAX_VALUE) minLower = 14;
            // Clamp the auto upper bound to what the HAL actually offers.
            int maxUpper = 30;
            try {
                int supportedMax = Integer.MIN_VALUE;
                for (Range<Integer> range : ranges) {
                    if (range != null && range.getUpper() > supportedMax) {
                        supportedMax = range.getUpper();
                    }
                }
                if (supportedMax != Integer.MIN_VALUE) maxUpper = Math.min(30, supportedMax);
            } catch (Exception ignored) {
            }
            FpsRangeAuto = new Range<>(minLower, maxUpper);
            Log.d(TAG, "fps auto range=" + FpsRangeAuto + " from " + Arrays.toString(ranges));
        } catch (Exception e) {
            Log.w(TAG, "populateFpsRanges failed", e);
        }
    }

    private void setCaptureRequestBuilder() throws CameraAccessException {
        setCaptureRequestBuilder(false);
    }

    private void setCaptureRequestBuilder(boolean rawCaptureSession) throws CameraAccessException {
        mSubjectFocus.invalidate();
        synchronized (mVideoLock) { mPreviewProvenance.invalidate(); }
        if (mTouchFocus != null) mTouchFocus.clearFocusOwnership();
        mPreviewRequestBuilder = null;
        mVideoRecorderSurface = null;
        mRecorderTargetAdded = false;
        // Idle VIDEO and recording both use RECORD requests; encoder outputs
        // are still acquired/configured only when recording is actually started.
        int providerProbeTemplate = !physicalProviderProbeActive()
                ? -1 : providerProbe.requestTemplate();
        boolean recordTemplate = providerProbeTemplate == CameraDevice.TEMPLATE_RECORD
                || (!physicalProviderProbeActive()
                && (mIsRecordingVideo || isVideoMode()));
        if (recordTemplate) {
            mPreviewRequestBuilder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        } else {
            mPreviewRequestBuilder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        }
        synchronized (mVideoLock) { mPreviewProvenance.begin(mPreviewRequestBuilder); }

        VideoAttempt attempt = mVideoAttempt;
        boolean recordOnly = mIsRecordingVideo && attempt != null && attempt.input.recordOnly();
        if (attempt != null && mIsRecordingVideo && attempt.input.qualification) {
            mLogQualification.apply(mPreviewRequestBuilder, mCameraDevice);
        }
        if (!mIsRecordingVideo || attempt == null || !attempt.input.recordOnly()) {
            addPreviewTarget(surface);
        }
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
        synchronized (mZslBufferLock) {
            while (!mZslRingBuffer.isEmpty()) {
                Image img = mZslRingBuffer.pollFirst();
                if (img != null) img.close();
            }
        }
        // Drain any frames still queued in the RAW ImageReader to prevent them leaking
        // into the next non-ZSL capture's IMAGE_BUFFER
        if (mImageReaderRaw != null) {
            Image stale;
            try {
                while ((stale = mImageReaderRaw.acquireNextImage()) != null) stale.close();
            } catch (Exception ignored) {}
        }
        if (mImageReaderHiRes == null && isZslMode() && !recordOnly
                && (!safePreviewWithoutRaw || rawCaptureSession)) {
            addPreviewTarget(mImageReaderRaw.getSurface());
        }
        mInitialMeteringAF = mPreviewRequestBuilder.get(CONTROL_AF_REGIONS);
        mPreviewMeteringAF = mInitialMeteringAF;
        mPreviewAFMode = getPreferredAfMode();
        if (recordTemplate) {
            mPreviewRequestBuilder.set(CONTROL_AF_MODE, mPreviewAFMode);
            // Explicit ON/OFF: leaving the key unset would inherit whatever the
            // previous session left behind.
            // The vendor HFR pipeline cannot acquire its EIS node at 120/240 fps.
            mPreviewRequestBuilder.set(CONTROL_VIDEO_STABILIZATION_MODE,
                    videoStabilizationRequestMode());
        }
        mInitialMeteringAE = mPreviewRequestBuilder.get(CONTROL_AE_REGIONS);
        mPreviewMeteringAE = mInitialMeteringAE;
        mPreviewAEMode = mPreviewRequestBuilder.get(CONTROL_AE_MODE);
        applyZoom(mPreviewRequestBuilder);
        if (physicalProviderProbeActive()) {
            providerProbe.apply(mPreviewRequestBuilder);
        } else {
            applyAfRegionPolicy(mPreviewRequestBuilder, true);
        }
    }

    private static final int HIGH_SPEED_FAILURE_LIMIT = 3;

    private void showToast(String msg) {
        if (activity != null) {
            UserMessages.show(activity, msg, Toast.LENGTH_SHORT);
        }
    }

    public IntervalCaptureSequence.State getIntervalCaptureState() {
        return intervalCapture.processState();
    }

    public boolean hasIntervalCapture() {
        return intervalCapture.busy() || IntervalCaptureSequence.processBusy();
    }
    public boolean isIntervalCaptureActive() { return intervalCapture.active(); }

    public TimelapseCaptureSession.State getTimelapseCaptureState() {
        synchronized (mVideoLock) {
            return timelapseCapture == null
                    ? new TimelapseCaptureSession.State(false, false, 0, 0)
                    : timelapseCapture.state();
        }
    }

    public NightSkyTimelapseCapability nightSkyTimelapseCapability() {
        long minimumExposure = 0;
        long maximumExposure = 0;
        int minimumIso = 0;
        int maximumIso = 0;
        try {
            CameraCharacteristics characteristics = mCameraCharacteristics;
            if (characteristics == null)
                throw new IllegalStateException(
                        "Current camera characteristics are unavailable");
            Range<Long> exposure = characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            Range<Integer> iso = characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (exposure == null || exposure.getLower() <= 0 || exposure.getUpper() <= 0
                    || iso == null || iso.getLower() <= 0 || iso.getUpper() < iso.getLower())
                throw new IllegalStateException(
                        "Current sensor has no bounded manual exposure/ISO range");
            minimumExposure = exposure.getLower();
            maximumExposure = exposure.getUpper();
            minimumIso = iso.getLower();
            maximumIso = iso.getUpper();
            int[] capabilities = characteristics.get(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            boolean manualSensor = false;
            if (capabilities != null) {
                for (int capability : capabilities) {
                    if (capability == CameraCharacteristics
                            .REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) {
                        manualSensor = true;
                        break;
                    }
                }
            }
            if (!manualSensor)
                throw new IllegalStateException(
                        "Current camera does not advertise manual sensor controls");
            float[] focalLengths = characteristics.get(
                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            android.util.SizeF sensorSize = characteristics.get(
                    CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            if (focalLengths == null || focalLengths.length == 0
                    || !Float.isFinite(focalLengths[0]) || focalLengths[0] <= 0
                    || sensorSize == null || sensorSize.getWidth() <= 0)
                throw new IllegalStateException(
                        "Current camera has no finite focal/sensor bound for Astro exposure");
            int frameCount = Math.max(
                    TimelapseCaptureSpec.MIN_FRAMES,
                    PreferenceKeys.getIntervalCaptureCount());
            long intervalMillis = TimelapseCaptureSpec.nightSkyAdmissionInterval(
                    PreferenceKeys.getIntervalCapturePeriodMillis());
            Size nightOutput = Size.parseSize(PreferenceKeys.getVideoResolution());
            TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                    frameCount, intervalMillis, nightOutput.getWidth(), nightOutput.getHeight(), 30,
                    10_000_000, true);
            NightSkyTimelapsePlan plan = nightSkyTimelapsePlan(
                    spec, minimumExposure, maximumExposure, minimumIso, maximumIso);
            NightSkyTimelapseGuard.Admission resources =
                    NightSkyTimelapseGuard.evaluate(activity, frameCount);
            if (!resources.allowed())
                throw new IllegalStateException(resources.reason());
            return new NightSkyTimelapseCapability(
                    true, plan, frameCount, intervalMillis,
                    minimumExposure, maximumExposure, minimumIso, maximumIso,
                    "FIXED_MANUAL_FOCUS", "Available");
        } catch (IllegalArgumentException | IllegalStateException
                 | ArithmeticException error) {
            return new NightSkyTimelapseCapability(
                    false, null,
                    TimelapseCaptureSpec.MIN_FRAMES, 45_000L,
                    minimumExposure, maximumExposure, minimumIso, maximumIso,
                    "FIXED_MANUAL_FOCUS",
                    error.getMessage() == null
                            ? "Night-sky timelapse is unavailable"
                            : error.getMessage());
        }
    }

    private NightSkyTimelapsePlan nightSkyTimelapsePlan(
            TimelapseCaptureSpec spec,
            long minimumExposure,
            long maximumExposure,
            int minimumIso,
            int maximumIso) {
        if (manualModeConsole == null || manualModeConsole.getManualParamModel() == null)
            throw new IllegalStateException(
                    "Night-sky fixed manual focus is unavailable");
        ManualParamModel manual = manualModeConsole.getManualParamModel();
        double focus = manual.getCurrentFocusValue();
        Float minimumFocus = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(
                        CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        if (focus != ManualParamModel.FOCUS_AUTO
                && !FocusDistance.isValid((float) focus, minimumFocus))
            throw new IllegalStateException(
                    "Night-sky fixed focus is unsupported by the current lens");
        return new NightSkyTimelapsePlan(
                spec, minimumExposure, maximumExposure, minimumIso, maximumIso,
                focus,
                manual.getCurrentExposureValue() > 0
                        ? (long) manual.getCurrentExposureValue() : 0,
                manual.getCurrentISOValue() > 0
                        ? (int) manual.getCurrentISOValue() : 0,
                IsoExpoSelector.getEffectiveFocalLengthMm(), 0.18);
    }

    public PanoramaCaptureSession.State getPanoramaCaptureState() {
        synchronized (mVideoLock) {
            PanoramaCaptureSession owned = panoramaCapture != null
                    ? panoramaCapture : panoramaRendering;
            return owned == null
                    ? new PanoramaCaptureSession.State(
                    PanoramaCaptureSession.Status.CANCELLED, 0,
                    PanoramaCaptureSpec.MAX_FRAMES)
                    : owned.state();
        }
    }

    public PanoramaGuideState getPanoramaGuideState(PanoramaCaptureSession.Guide guide) {
        synchronized (mVideoLock) {
            PanoramaCaptureSession session = panoramaCapture;
            return session == null ? null : session.guideState(guide);
        }
    }

    public boolean isPanoramaCaptureActive() {
        synchronized (mVideoLock) {
            return panoramaCapture != null
                    && panoramaCapture.state().status() == PanoramaCaptureSession.Status.CAPTURING;
        }
    }

    public boolean hasPanoramaCapture() {
        synchronized (mVideoLock) {
            return panoramaCapture != null || panoramaRendering != null;
        }
    }

    public boolean isPanoramaBackOwned() {
        synchronized (mVideoLock) {
            return panoramaCapture != null
                    || panoramaRendering != null
                    && panoramaRendering.state().status()
                    == PanoramaCaptureSession.Status.STITCHING;
        }
    }

    public boolean startPanoramaCapture() {
        synchronized (mVideoLock) {
            if (PhotonCamera.getSettings().selectedMode != CameraMode.PANORAMA)
                throw new IllegalStateException("Panorama mode is not selected");
            if (!PanoramaStitcher.nativeSupported())
                throw new IllegalStateException(PhotonCamera.getStringStatic(
                        R.string.panorama_native_unavailable));
            if (hasPanoramaCapture())
                throw new IllegalStateException("A panorama is already active");
            if (timelapseCapture != null || hasIntervalCapture()
                    || (mVideoAttempt != null && mIsRecordingVideo))
                throw new IllegalStateException("Another capture owner is active");
            int reason = getIntervalCaptureUnavailableReason();
            if (reason != 0)
                throw new IllegalStateException(PhotonCamera.getStringStatic(reason));
            panoramaRotation = -1;
            panoramaRotation = panoramaUprightRotation();
            panoramaWatchdog.start(SystemClock.elapsedRealtimeNanos());
            discardSweepCandidate();
            panoramaTracker.reset();
            panoramaStreamTarget = false;
            if (panoramaStream != null && mPreviewRequestBuilder != null) {
                try {
                    addPreviewTarget(panoramaStream.surface());
                    panoramaStreamTarget = true;
                    panoramaStreamRotation = panoramaStreamUprightRotation();
                } catch (RuntimeException error) {
                    Log.w(TAG, "Panorama stream target rejected", error);
                }
            }
            Context sensorContext = activity;
            boolean gameVector = sensorContext != null && panoramaOrientation.start(
                    (android.hardware.SensorManager) sensorContext.getSystemService(Context.SENSOR_SERVICE));
            PanoramaCaptureSession session = new PanoramaCaptureSession(
                    PanoramaCaptureSpec.continuous(panoramaFieldOfViewDegrees(),
                            panoramaVerticalFieldOfViewDegrees()));
            createPanoramaWorkspace(session);
            if (!lockPanoramaExposure(true)) {
                dropPanoramaStreamTarget();
                panoramaOrientation.stop();
                cleanupPanoramaWorkspace(session);
                throw new IllegalStateException("Panorama exposure lock could not be applied");
            }
            panoramaPreviousLensLock();
            if (mTextureView != null) mTextureView.setSuppressPeaking(true);
            panoramaCapture = session;
            panoramaCaptureOpenToken = openToken.get();
            panoramaFinishRequested = false;
            pendingPanoramaMotion = null;
            panoramaGrabPending = false;
            panoramaFrameSequence = 0;
            panoramaFrameFailures = 0;
            panoramaRetakes = 0;
            panoramaQuality = new PanoramaFrameQuality();
            panoramaSmoothedSpeed = -1f;
            panoramaThumbs.clear();
            panoramaGuideLogKey = null;
            panoramaLog("start fov=" + session.spec().fieldOfViewDegrees()
                    + " vfov=" + session.spec().verticalFieldOfViewDegrees()
                    + " longside_fov=" + panoramaLongSideFieldOfView()
                    + " content=" + (mTextureView == null || mTextureView.cameraContentRect() == null
                    ? "none" : mTextureView.cameraContentRect().toShortString())
                    + " " + panoramaOrientationFacts() + " upright_rotation=" + panoramaRotation
                    + " stream=" + (panoramaStreamTarget ? panoramaStream.size() + " rot=" + panoramaStreamRotation
                    : "off (screen copy)") + " attitude=" + (gameVector
                    ? "game_rotation_vector " + panoramaOrientation.sensorName() : "rotation_vector"));
            notifyPanoramaGuide(session.consider(currentPanoramaMotion()));
            schedulePanoramaAdvance();
            return true;
        }
    }

    public boolean finishPanoramaCapture() {
        synchronized (mVideoLock) {
            PanoramaCaptureSession session = panoramaCapture;
            if (session == null) return false;
            panoramaFinishRequested = true;
            if (intervalShot != 0 || intervalCapture.pending() || panoramaGrabPending || sweepCandidate != null) {
                notifyPanoramaGuide(session.consider(currentPanoramaMotion()));
                return true;
            }
            if (session.frames().size() < PanoramaCaptureSpec.MIN_FRAMES) {
                panoramaLog("finish with " + session.frames().size() + " frame(s); cancelled");
                cancelPanoramaCapture();
                UserMessages.info("Panorama needs at least 2 frames; captured "
                        + session.frames().size() + ". Keep sweeping so the preview can grow");
                return false;
            }
            beginPanoramaStitch(session);
            return true;
        }
    }

    public void cancelPanoramaCapture() {
        synchronized (mVideoLock) {
            if (mBackgroundHandler != null) mBackgroundHandler.removeCallbacks(panoramaAdvance);
            panoramaAdvanceScheduled = false;
            PanoramaCaptureSession session = panoramaCapture;
            if (session == null) return;
            PanoramaCaptureSession.Status before = session.state().status();
            session.cancel();
            panoramaCapture = null;
            panoramaCaptureOpenToken = -1;
            panoramaFinishRequested = false;
            pendingPanoramaMotion = null;
            if (before == PanoramaCaptureSession.Status.CAPTURING)
                unlockPanoramaExposure();
            if (intervalShot != 0) panoramaRetiring = session;
            if (intervalCapture.busy()) stopIntervalCapture();
            if (intervalShot != 0 && (intervalSaver == null
                    || intervalSaver.abortPendingStillCapture())) {
                if (intervalCompletionObserver == null) finishIntervalShot(intervalShot, false);
                else intervalCompletionObserver.finish(false);
            } else if (intervalShot == 0 && before != PanoramaCaptureSession.Status.STITCHING) {
                cleanupPanoramaWorkspace(session);
            }
            cameraEventsListener.onPanoramaGuide(null);
            cameraEventsListener.onIntervalCaptureChanged();
        }
    }

    private void panoramaPreviousLensLock() {
        panoramaLensSwitchWasLocked = isLensSwitchLocked();
        setLensSwitchLocked(true);
    }

    private void createPanoramaWorkspace(PanoramaCaptureSession session) {
        Context context = PhotonCamera.getSettingsManagerStatic() == null
                ? null : PhotonCamera.getSettingsManagerStatic().getContext();
        if (context == null) throw new IllegalStateException("Panorama cache is unavailable");
        Path workspace = context.getCacheDir().toPath()
                .resolve("panorama")
                .resolve(UUID.randomUUID().toString());
        try {
            Files.createDirectories(workspace);
        } catch (IOException error) {
            throw new IllegalStateException("Panorama cache could not be created", error);
        }
        panoramaWorkspaces.put(session, workspace);
    }

    private Path nextPanoramaFrameOutput(PanoramaCaptureSession session) {
        Path workspace;
        synchronized (mVideoLock) {
            workspace = panoramaWorkspaces.get(session);
        }
        if (workspace == null)
            throw new IllegalStateException("Panorama cache is not owned by this session");
        return workspace.resolve(String.format(Locale.ROOT, "frame-%02d",
                panoramaFrameSequence++));
    }

    private void cleanupPanoramaWorkspace(PanoramaCaptureSession session) {
        Path workspace;
        synchronized (mVideoLock) {
            workspace = panoramaWorkspaces.get(session);
        }
        if (workspace == null) return;
        try {
            if (Files.isDirectory(workspace)) {
                List<Path> children = new ArrayList<>();
                try (var paths = Files.list(workspace)) {
                    paths.forEach(children::add);
                }
                children.sort(Comparator.reverseOrder());
                for (Path child : children) Files.deleteIfExists(child);
                Files.deleteIfExists(workspace);
            } else {
                Files.deleteIfExists(workspace);
            }
            synchronized (mVideoLock) {
                panoramaWorkspaces.remove(session);
                if (panoramaRetiring == session) panoramaRetiring = null;
            }
        } catch (IOException error) {
            Log.e(TAG, "Panorama cache cleanup failed: " + workspace, error);
        }
    }

    /** Field of view across the sensor dimension that ends up horizontal in the upright JPEG. */
    private double panoramaFieldOfViewDegrees() {
        return panoramaFieldOfView(true);
    }

    private double panoramaVerticalFieldOfViewDegrees() {
        return panoramaFieldOfView(false);
    }

    private double panoramaFieldOfView(boolean horizontal) {
        double longSide = panoramaLongSideFieldOfView();
        if (panoramaStreamTarget && panoramaStream != null) {
            android.util.Size size = panoramaStream.size();
            boolean turned = panoramaStreamRotation % 180 == 90;
            double[] fov = PanoramaFrameGeometry.fieldsOfView(longSide,
                    turned ? size.getHeight() : size.getWidth(), turned ? size.getWidth() : size.getHeight());
            return Math.max(horizontal ? 20d : 10d, Math.min(120d, horizontal ? fov[0] : fov[1]));
        }
        android.graphics.Rect content = mTextureView == null ? null : mTextureView.cameraContentRect();
        if (content == null) return horizontal ? longSide
                : PanoramaCaptureSpec.fourThirdsVerticalFieldOfView(longSide);
        boolean turned = panoramaUprightRotation() % 180 == 90;
        double[] fov = PanoramaFrameGeometry.fieldsOfView(longSide,
                turned ? content.height() : content.width(), turned ? content.width() : content.height());
        double degrees = horizontal ? fov[0] : fov[1];
        return Math.max(horizontal ? 20d : 10d, Math.min(120d, degrees));
    }

    /** Field of view across the sensor's long (active-array) side. */
    private double panoramaLongSideFieldOfView() {
        double fallback = 70d;
        CameraCharacteristics characteristics = mCameraCharacteristics;
        if (characteristics == null) return fallback;
        float[] focal = characteristics.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        android.util.SizeF physical = characteristics.get(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        if (focal == null || focal.length == 0 || physical == null || physical.getWidth() <= 0f)
            return fallback;
        Float active = mPreviewCaptureResult == null ? null
                : mPreviewCaptureResult.get(android.hardware.camera2.CaptureResult.LENS_FOCAL_LENGTH);
        float focalMm = active != null && active > 0f && Float.isFinite(active) ? active : focal[0];
        double sensorDimension = Math.max(physical.getWidth(), physical.getHeight());
        // The physical size covers the whole pixel array; the image only spans the active array.
        android.util.Size pixels = characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
        Rect activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (pixels != null && activeArray != null && pixels.getWidth() > 0) {
            double share = activeArray.width() / (double) pixels.getWidth();
            if (share > 0.5d && share <= 1d) sensorDimension *= share;
        }
        // Zoom or distortion correction crops the preview inside the active array.
        Rect crop = mPreviewCaptureResult == null ? null
                : mPreviewCaptureResult.get(CaptureResult.SCALER_CROP_REGION);
        if (crop != null && activeArray != null && activeArray.width() > 0) {
            double share = crop.width() / (double) activeArray.width();
            if (share > 0.2d && share < 1d) sensorDimension *= share;
        }
        double degrees = Math.toDegrees(2d * Math.atan(sensorDimension / (2d * focalMm)));
        return Double.isFinite(degrees) && degrees >= 20d && degrees <= 120d ? degrees : fallback;
    }

    private float panoramaSmoothedSpeed = -1f;
    private long panoramaSpeedNs;
    private final java.util.List<android.graphics.Bitmap> panoramaThumbs =
            new java.util.concurrent.CopyOnWriteArrayList<>();

    public java.util.List<android.graphics.Bitmap> getPanoramaThumbnails() {
        return panoramaThumbs;
    }

    private void addPanoramaThumbnail(Path still) {
        try {
            android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(still.toString(), bounds);
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            if (longest <= 0) return;
            android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
            opts.inSampleSize = Math.max(1, longest / 320);
            android.graphics.Bitmap thumb = android.graphics.BitmapFactory.decodeFile(still.toString(), opts);
            if (thumb == null) return;
            // Stream frames are stored sensor-oriented with an EXIF turn.
            int degrees = 0;
            try {
                degrees = new androidx.exifinterface.media.ExifInterface(still.toFile()).getRotationDegrees();
            } catch (IOException ignored) {
            }
            if (degrees != 0) {
                android.graphics.Matrix turn = new android.graphics.Matrix();
                turn.postRotate(degrees);
                android.graphics.Bitmap upright = android.graphics.Bitmap.createBitmap(thumb, 0, 0,
                        thumb.getWidth(), thumb.getHeight(), turn, true);
                if (upright != thumb) thumb.recycle();
                thumb = upright;
            }
            panoramaThumbs.add(thumb);
        } catch (RuntimeException ignored) {
        }
    }

    /** Low-passes the gyro speed so a single noisy sample cannot flag a slow sweep as too fast. */
    private float smoothedPanoramaSpeed(float raw, long timestampNs) {
        if (panoramaSmoothedSpeed < 0f || timestampNs <= panoramaSpeedNs) {
            panoramaSmoothedSpeed = raw;
        } else {
            float dt = (timestampNs - panoramaSpeedNs) * 1e-9f;
            float alpha = Math.min(1f, dt / 0.35f);
            panoramaSmoothedSpeed += alpha * (raw - panoramaSmoothedSpeed);
        }
        panoramaSpeedNs = timestampNs;
        return panoramaSmoothedSpeed;
    }

    private PanoramaMotion currentPanoramaMotion() {
        PanoramaMotion game = panoramaOrientation.active() ? panoramaOrientation.latest() : null;
        if (game != null) return game;
        var gyro = PhotonCamera.getGyro();
        com.particlesdevs.photoncamera.control.Gyro.OrientationSnapshot orientation =
                gyro == null ? null : gyro.getOrientationSnapshot();
        long timestamp = orientation == null ? 0L : orientation.timestampNs;
        if (timestamp <= 0L) timestamp = SystemClock.elapsedRealtimeNanos();
        if (timestamp <= 0L) timestamp = 1L;
        return new PanoramaMotion(timestamp,
                orientation == null ? 0d : orientation.yawDeg,
                orientation == null ? 0d : orientation.pitchDeg,
                orientation == null ? 0d : orientation.rollDeg,
                gyro == null ? 0d : smoothedPanoramaSpeed(gyro.getAngularSpeedDps(), timestamp));
    }

    private void panoramaLog(String event) {
        Log.i(TAG, "Panorama: " + event);
        PanoramaDiagnostics log = panoramaDiagnostics;
        if (log == null) {
            Context context = PhotonCamera.getSettingsManagerStatic() == null
                    ? null : PhotonCamera.getSettingsManagerStatic().getContext();
            if (context == null) return;
            log = panoramaDiagnostics = new PanoramaDiagnostics(
                    new java.io.File(com.particlesdevs.photoncamera.util.FileManager.sPHOTON_DIR, "panorama.log"));
        }
        log.log(event);
    }

    private String panoramaGuideLogKey;

    private void notifyPanoramaGuide(PanoramaCaptureSession.Guide guide) {
        // Log only when ready/reason/axis changes so a physical repro shows which gate held frame 2.
        String key = guide == null ? "none" : guide.ready() + "|" + guide.reason() + "|" + guide.axis();
        if (!key.equals(panoramaGuideLogKey)) {
            panoramaGuideLogKey = key;
            if (guide != null) {
                panoramaLog("guide ready=" + guide.ready() + " reason=" + guide.reason()
                        + " axis=" + guide.axis() + " step=" + Math.round(guide.stepDegrees())
                        + " yaw=" + Math.round(guide.yawDegrees())
                        + " pitch=" + Math.round(guide.pitchDegrees())
                        + " roll=" + Math.round(guide.rollDegrees()));
            }
        }
        cameraEventsListener.onPanoramaGuide(guide);
    }

    private void schedulePanoramaAdvance() {
        if (mBackgroundHandler == null || panoramaAdvanceScheduled || panoramaCapture == null)
            return;
        panoramaAdvanceScheduled = true;
        if (!mBackgroundHandler.postDelayed(panoramaAdvance, PANORAMA_POLL_MS)) {
            panoramaAdvanceScheduled = false;
            cameraEventsListener.onProcessingError("Panorama guidance callback could not be scheduled");
            cancelPanoramaCapture();
        }
    }

    private void advancePanoramaCapture() {
        synchronized (mVideoLock) {
            panoramaAdvanceScheduled = false;
            if (openToken.get() != panoramaCaptureOpenToken) {
                Log.w(TAG, "Stale panorama callback rejected after camera teardown");
                return;
            }
            PanoramaCaptureSession session = panoramaCapture;
            if (session == null || session.state().status()
                    != PanoramaCaptureSession.Status.CAPTURING) return;
            if (!isCameraResumed || mSubjectClosing || mCaptureSession == null) {
                schedulePanoramaAdvance();
                return;
            }
            if (intervalCapture.busy() || intervalShot != 0 || panoramaGrabPending) {
                schedulePanoramaAdvance();
                return;
            }
            if (session.frames().size() >= session.spec().frameLimit()) {
                panoramaFinishRequested = true;
                finishPanoramaCapture();
                return;
            }
            PanoramaMotion motion = currentPanoramaMotion();
            PanoramaCaptureSession.Guide guide = session.consider(motion);
            notifyPanoramaGuide(guide);
            try {
                // Drain the stream continuously. The UI pose can be several degrees ahead
                // of the sensor frame; never require both to cross the target together.
                if (panoramaStreamTarget && panoramaStream != null && !panoramaWatchdog.useScreenCopy()) {
                    takePanoramaStreamFrame(session);
                } else if (guide.ready()) {
                    pendingPanoramaMotion = motion;
                    startPanoramaPreviewGrab(session, motion);
                } else {
                    schedulePanoramaAdvance();
                }
            } catch (IllegalArgumentException | IllegalStateException error) {
                Log.e(TAG, "Panorama frame could not start", error);
                panoramaLog("frame start FAILED: " + PanoramaDiagnostics.describe(error));
                cameraEventsListener.onProcessingError(
                        "Panorama capture unavailable: " + error.getMessage());
                cancelPanoramaCapture();
            }
        }
    }

    /** Freezes the preview exposure so every sweep frame uses the same shutter and ISO. */
    private void capturePanoramaManualExposure() {
        panoramaLockedExposureNs = null;
        panoramaLockedIso = null;
        CaptureResult preview = mPreviewCaptureResult;
        if (preview == null) return;
        Long time = preview.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = preview.get(CaptureResult.SENSOR_SENSITIVITY);
        if (time == null || iso == null || time <= 0 || iso <= 0) return;
        int[] caps = mCameraCharacteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        android.util.Range<Long> times = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        if (times == null || caps == null || !Arrays.stream(caps).anyMatch(c ->
                c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)) return;
        long[] limited = PanoramaExposure.sweep(time, iso, times.getLower(), maxSensitivity());
        panoramaLockedExposureNs = limited[0];
        panoramaLockedIso = (int) limited[1];
        panoramaLog("sweep exposure request " + limited[0] + "ns iso=" + limited[1]);
    }

    private int maxSensitivity() {
        android.util.Range<Integer> range = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        return range == null ? Integer.MAX_VALUE : range.getUpper();
    }

    private boolean lockPanoramaExposure(boolean lock) {
        CaptureRequest.Builder builder = mPreviewRequestBuilder;
        CameraCaptureSession session = mCaptureSession;
        if (builder == null || session == null || mBackgroundHandler == null) return !lock;
        try {
            if (lock) {
                panoramaPreviousAeLock = builder.get(CaptureRequest.CONTROL_AE_LOCK);
                panoramaPreviousAwbLock = builder.get(CaptureRequest.CONTROL_AWB_LOCK);
                panoramaPreviousAfMode = builder.get(CaptureRequest.CONTROL_AF_MODE);
                panoramaPreviousFocusDistance = builder.get(
                        CaptureRequest.LENS_FOCUS_DISTANCE);
                panoramaLockedFocusDistance = Float.isFinite(mFocus) && mFocus >= 0f
                        ? mFocus : panoramaPreviousFocusDistance;
                capturePanoramaManualExposure();
                builder.set(CaptureRequest.CONTROL_AE_LOCK, true);
                builder.set(CaptureRequest.CONTROL_AWB_LOCK, true);
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
                if (panoramaLockedFocusDistance != null)
                    builder.set(CaptureRequest.LENS_FOCUS_DISTANCE,
                            panoramaLockedFocusDistance);
            } else {
                builder.set(CaptureRequest.CONTROL_AE_LOCK,
                        panoramaPreviousAeLock != null && panoramaPreviousAeLock);
                builder.set(CaptureRequest.CONTROL_AWB_LOCK,
                        panoramaPreviousAwbLock != null && panoramaPreviousAwbLock);
                builder.set(CaptureRequest.CONTROL_AF_MODE,
                        panoramaPreviousAfMode == null ? getPreferredAfMode()
                                : panoramaPreviousAfMode);
                builder.set(CaptureRequest.LENS_FOCUS_DISTANCE,
                        panoramaPreviousFocusDistance);
            }
            // The YUV reader consumes the repeating request, not the still builder.
            // Restore the shared builder immediately; the submitted request is immutable.
            if (lock && panoramaLockedExposureNs != null && panoramaLockedIso != null) {
                Integer ae = builder.get(CaptureRequest.CONTROL_AE_MODE);
                Long previousTime = builder.get(CaptureRequest.SENSOR_EXPOSURE_TIME);
                Integer previousIso = builder.get(CaptureRequest.SENSOR_SENSITIVITY);
                try {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF);
                    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, panoramaLockedExposureNs);
                    builder.set(CaptureRequest.SENSOR_SENSITIVITY, panoramaLockedIso);
                    mPreviewInputRequest = buildPreviewRequest();
                } finally {
                    builder.set(CaptureRequest.CONTROL_AE_MODE, ae);
                    builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, previousTime);
                    builder.set(CaptureRequest.SENSOR_SENSITIVITY, previousIso);
                }
            } else {
                mPreviewInputRequest = buildPreviewRequest();
            }
            session.setRepeatingRequest(mPreviewInputRequest, mCaptureCallback, mBackgroundHandler);
            if (!lock) {
                panoramaPreviousAeLock = null;
                panoramaPreviousAwbLock = null;
                panoramaPreviousAfMode = null;
                panoramaPreviousFocusDistance = null;
                panoramaLockedFocusDistance = null;
                panoramaLockedExposureNs = null;
                panoramaLockedIso = null;
            }
            return true;
        } catch (CameraAccessException | RuntimeException error) {
            Log.e(TAG, "Panorama exposure lock failed", error);
            if (lock) {
                builder.set(CaptureRequest.CONTROL_AE_LOCK, panoramaPreviousAeLock);
                builder.set(CaptureRequest.CONTROL_AWB_LOCK, panoramaPreviousAwbLock);
                builder.set(CaptureRequest.CONTROL_AF_MODE, panoramaPreviousAfMode);
                builder.set(CaptureRequest.LENS_FOCUS_DISTANCE,
                        panoramaPreviousFocusDistance);
                panoramaPreviousAeLock = null;
                panoramaPreviousAwbLock = null;
                panoramaPreviousAfMode = null;
                panoramaPreviousFocusDistance = null;
                panoramaLockedFocusDistance = null;
                panoramaLockedExposureNs = null;
                panoramaLockedIso = null;
            }
            return false;
        }
    }

    private void dropPanoramaStreamTarget() {
        discardSweepCandidate();
        if (!panoramaStreamTarget || panoramaStream == null) return;
        panoramaStreamTarget = false;
        try {
            removePreviewTarget(panoramaStream.surface());
        } catch (RuntimeException error) {
            Log.w(TAG, "Panorama stream target removal failed", error);
        }
        android.media.Image stale = panoramaStream.take();
        if (stale != null) stale.close();
    }

    private boolean unlockPanoramaExposure() {
        if (mTextureView != null) mTextureView.setSuppressPeaking(false);
        dropPanoramaStreamTarget();
        panoramaOrientation.stop();
        boolean unlocked = lockPanoramaExposure(false);
        setLensSwitchLocked(panoramaLensSwitchWasLocked);
        return unlocked;
    }

    private void beginPanoramaStitch(PanoramaCaptureSession session) {
        if (session == null || !session.beginStitching()) return;
        panoramaRendering = session;
        panoramaFinishRequested = false;
        if (mBackgroundHandler != null) mBackgroundHandler.removeCallbacks(panoramaAdvance);
        panoramaAdvanceScheduled = false;
        unlockPanoramaExposure();
        notifyPanoramaGuide(null);
        renderPanorama(session);
    }

    /** Debug-broadcast entry: runs the production stitch/cancel/cleanup path on a prepared session. */
    public boolean debugStartPanoramaStitch(PanoramaCaptureSession session, Path workspace) {
        synchronized (mVideoLock) {
            if (panoramaCapture != null || panoramaRendering != null || !session.beginStitching())
                return false;
            panoramaWorkspaces.put(session, workspace);
            // Same ownership the production sweep has while stitching, so Back/pause reach cancelPanoramaCapture.
            panoramaCapture = session;
            panoramaRendering = session;
        }
        renderPanorama(session);
        return true;
    }

    public boolean debugPanoramaRendering() {
        synchronized (mVideoLock) {
            return panoramaRendering != null;
        }
    }

    public void debugCancelPanoramaStitch() {
        PanoramaCaptureSession session;
        synchronized (mVideoLock) {
            session = panoramaRendering;
        }
        if (session != null) session.cancel();
    }

    private static final String[] PANORAMA_METHODS = {
            "features", "gyro-cameras", "gyro-registered-seam", "gyro-paste"};

    private Path panoramaDebugRoot() {
        Context context = activity;
        java.io.File base = context == null ? null : context.getExternalFilesDir(null);
        return base == null ? null : base.toPath().resolve("panorama-debug");
    }

    /** Copies the sweep's frames and manifest out of the cache before the workspace is deleted. */
    private void keepPanoramaDebug(PanoramaCaptureSession session, String status, String detail) {
        Path root = panoramaDebugRoot();
        if (root == null || session.frames().isEmpty()) return;
        try {
            Path kept = PanoramaDebugKeep.keep(root, session, status, detail, System.currentTimeMillis());
            panoramaLog("debug frames kept in " + kept);
        } catch (IOException | RuntimeException error) {
            panoramaLog("debug keep failed: " + PanoramaDiagnostics.describe(error));
        }
    }

    private void renderPanorama(PanoramaCaptureSession session) {
        cameraEventsListener.onProcessingStarted("Rendering panorama");
        Runnable render = () -> {
            Path output = null;
            Path manifest = null;
            boolean outputOwned = false;
            boolean manifestOwned = false;
            try {
                if (session.state().status() == PanoramaCaptureSession.Status.CANCELLED) {
                    retirePanoramaSession(session);
                    cameraEventsListener.onProcessingFinished("Panorama rendering cancelled");
                    return;
                }
                output = ImagePath.newPanoramaFilePath();
                panoramaLog(String.format(Locale.ROOT,
                        "stitch begin frames=%d swept=%.1f axis=%s dir=%d fov=%.1f angles=%s -> %s",
                        session.frames().size(), session.sweepDegrees(), session.sweepAxis(),
                        session.sweepDirection(), session.spec().fieldOfViewDegrees(session.sweepAxis()),
                        java.util.Arrays.toString(session.sweepAngles()), output));
                long stitchStart = SystemClock.elapsedRealtime();
                PanoramaStitcher.Result result = PanoramaStitcher.stitch(
                        session, output,
                        () -> session.state().status() == PanoramaCaptureSession.Status.CANCELLED,
                        progress -> cameraEventsListener.onProcessingChanged(progress));
                outputOwned = true;
                panoramaLog("stitch ok " + result.width() + "x" + result.height() + " in "
                        + (SystemClock.elapsedRealtime() - stitchStart) + "ms method="
                        + PANORAMA_METHODS[Math.max(0, Math.min(PANORAMA_METHODS.length - 1, result.method()))]);
                if (result.simplified() || PanoramaDebugKeep.keepAlways(panoramaDebugRoot()))
                    keepPanoramaDebug(session, result.simplified() ? "fallback" : "ok",
                            PANORAMA_METHODS[Math.max(0, Math.min(PANORAMA_METHODS.length - 1, result.method()))]);
                manifest = PanoramaManifest.write(session, result);
                manifestOwned = true;
                if (!session.finish())
                    throw new IllegalStateException("Panorama session could not finish");
                retirePanoramaSession(session);
                cameraEventsListener.notifyImageSavedStatus(true, output);
                cameraEventsListener.onProcessingFinished("Panorama saved");
                // A gyro fallback is still a saved panorama: same message, the method is logged.
                UserMessages.info("Panorama saved (" + result.width() + "x" + result.height() + ")");
            } catch (Throwable error) {
                boolean cancelled = session.state().status()
                        == PanoramaCaptureSession.Status.CANCELLED;
                panoramaLog("stitch stopped cancelled=" + cancelled);
                session.cancel();
                for (Path owned : new Path[]{
                        manifestOwned ? manifest : null,
                        outputOwned ? output : null}) {
                    if (owned == null) continue;
                    try {
                        SharedMediaOutput.deleteIfOwned(owned);
                    } catch (IOException cleanup) {
                        error.addSuppressed(cleanup);
                    }
                }
                retirePanoramaSession(session);
                if (cancelled || (error instanceof IllegalStateException
                        && "Panorama stitching cancelled".equals(error.getMessage()))) {
                    cameraEventsListener.onProcessingFinished("Panorama rendering cancelled");
                } else {
                    String reason = PanoramaDiagnostics.summary(error);
                    Log.e("Panorama", "stitch failed: " + reason, error);
                    panoramaLog("stitch FAILED: " + PanoramaDiagnostics.describe(error));
                    keepPanoramaDebug(session, "failed", PanoramaDiagnostics.describe(error));
                    cameraEventsListener.onProcessingError("Couldn't stitch this panorama");
                }
            } finally {
                cleanupPanoramaWorkspace(session);
                retirePanoramaSession(session);
            }
        };
        try {
            processExecutor.submit(render);
        } catch (RuntimeException error) {
            session.cancel();
            retirePanoramaSession(session);
            cleanupPanoramaWorkspace(session);
            cameraEventsListener.onProcessingError(
                    "Panorama could not be stitched: " + error.getMessage());
        }
    }

    private void retirePanoramaSession(PanoramaCaptureSession session) {
        synchronized (mVideoLock) {
            if (panoramaCapture == session) panoramaCapture = null;
            if (panoramaRendering == session) panoramaRendering = null;
        }
    }

    public boolean hasHyperlapseRender() {
        synchronized (mVideoLock) {
            return hyperlapseRender != null;
        }
    }

    public boolean isHyperlapseBackOwned() {
        synchronized (mVideoLock) {
            return hyperlapseRender != null
                    && hyperlapseRender.state.get() == HyperlapseRenderJob.STATE_ACTIVE;
        }
    }

    public void cancelHyperlapseRender() {
        synchronized (mVideoLock) {
            if (hyperlapseRender != null) hyperlapseRender.cancel();
        }
    }

    public boolean hasSuperSteadyRender() {
        synchronized (mVideoLock) {
            return superSteadyRender != null;
        }
    }

    public boolean isSuperSteadyBackOwned() {
        synchronized (mVideoLock) {
            return superSteadyRender != null
                    && superSteadyRender.state.get() == SuperSteadyRenderJob.STATE_ACTIVE;
        }
    }

    public void cancelSuperSteadyRender() {
        synchronized (mVideoLock) {
            if (superSteadyRender != null) superSteadyRender.cancel();
        }
    }

    private void startSuperSteadyRender(VideoAttempt attempt) {
        if (attempt == null || attempt.output == null
                || attempt.input.superSteadySpec == null
                || attempt.superSteadyMotion == null
                || attempt.input.superSteadyGeometry == null)
            throw new IllegalStateException("Super Steady capture evidence is incomplete");
        if (attempt.superSteadyCameraId == null
                || attempt.superSteadyPhysicalId == null)
            throw new IllegalStateException("Super Steady physical camera route is incomplete");
        if (!Files.isRegularFile(attempt.output.toPath()))
            throw new IllegalStateException("Super Steady source video is unavailable");
        if (activity == null)
            throw new IllegalStateException("Super Steady application context is unavailable");
        SuperSteadyRenderJob job = new SuperSteadyRenderJob(
                activity.getApplicationContext(),
                attempt.output.toPath(),
                ImagePath.newSuperSteadyFilePath(),
                attempt.input.superSteadySpec,
                attempt.superSteadyMotion,
                new SuperSteadyProducerSource(
                        attempt.output.toPath(),
                        attempt.superSteadyFrames,
                        Build.FINGERPRINT,
                        attempt.superSteadyCameraId,
                        attempt.superSteadyPhysicalId,
                        attempt.input.size.getWidth(),
                        attempt.input.size.getHeight(),
                        attempt.input.superSteadyTimestampDomain),
                attempt.input.superSteadyGeometry,
                attempt.input.orientation);
        synchronized (mVideoLock) {
            if (superSteadyRender != null)
                throw new IllegalStateException(
                        "Another Super Steady render owns the processing slot");
            superSteadyRender = job;
        }
        cameraEventsListener.onProcessingStarted("Rendering Super Steady video");
        try {
            processExecutor.submit(() -> renderSuperSteady(job));
        } catch (RuntimeException error) {
            synchronized (mVideoLock) {
                if (superSteadyRender == job) superSteadyRender = null;
            }
            throw error;
        }
    }

    private void renderSuperSteady(SuperSteadyRenderJob job) {
        boolean published = false;
        boolean outputOwned = false;
        try {
            Path encoded = SuperSteadyMoviePipeline.encode(
                    job.context,
                    job.source,
                    job.output,
                    job.spec,
                    job.motion,
                    job.producerSource,
                    job.geometry,
                    job.orientationHint,
                    job::cancelled);
            if (encoded == null || !encoded.equals(job.output)
                    || !Files.isRegularFile(encoded))
                throw new IllegalStateException("Super Steady encoder produced no final video");
            outputOwned = true;
            if (!job.claimPublication())
                throw new IllegalStateException("Super Steady rendering cancelled");
            published = true;
            scanSuperSteadyFallback(job.source);
            synchronized (mVideoLock) {
                if (superSteadyRender == job) superSteadyRender = null;
            }
            cameraEventsListener.onRequestTriggerMediaScanner(
                    Uri.fromFile(job.output.toFile()));
            cameraEventsListener.onProcessingFinished(
                    "Super Steady saved; original 4K source retained");
        } catch (Exception error) {
            synchronized (mVideoLock) {
                if (superSteadyRender == job) superSteadyRender = null;
            }
            scanSuperSteadyFallback(job.source);
            if (job.cancelled()) {
                cameraEventsListener.onProcessingFinished(
                        "Super Steady cancelled; original video saved");
            } else {
                Log.e(TAG, "Super Steady rendering failed", error);
                cameraEventsListener.onProcessingError(
                        "Super Steady rendering failed; original video saved: "
                                + error.getMessage());
            }
        } finally {
            if (!published && outputOwned) {
                try {
                    Files.deleteIfExists(job.output);
                    Files.deleteIfExists(job.output.resolveSibling(
                            job.output.getFileName().toString()
                                    + ".super-steady.json"));
                } catch (IOException cleanup) {
                    Log.e(TAG, "Super Steady output cleanup failed", cleanup);
                }
            }
            synchronized (mVideoLock) {
                if (superSteadyRender == job) superSteadyRender = null;
            }
        }
    }

    private void scanSuperSteadyFallback(Path source) {
        if (source != null && Files.isRegularFile(source))
            cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(source.toFile()));
    }

    /**
     * Hands the render to LapseRenderService through a persisted sidecar so the camera is free at once.
     * Returns false when the sidecar cannot be written, in which case the caller renders in-process.
     */
    private boolean enqueueHyperlapse(Path source, HyperlapseCaptureSpec spec,
                                      List<HyperlapseGyroPath.Sample> gyro) {
        return enqueueHyperlapse(source, spec, gyro, "", 0, true,
                PreferenceKeys.isLapseFinishLater());
    }

    private boolean enqueueHyperlapse(Path source, HyperlapseCaptureSpec spec,
                                      List<HyperlapseGyroPath.Sample> gyro,
                                      String session, int segment, boolean last,
                                      boolean deferred) {
        boolean live = !session.isEmpty();
        if (activity == null || source == null || spec == null) return false;
        Path dir;
        Path moved = null;
        try {
            dir = com.particlesdevs.photoncamera.app.LapseRenderService.sidecarDir(activity);
            moved = com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue.moveSource(
                    source, com.particlesdevs.photoncamera.app.LapseRenderService.sourceDir(),
                    ImagePath.lapseSourceName(spec.speed()) + (live ? "_part" + (segment + 1) : ""));
            String base = moved.getFileName().toString().replaceFirst("\\.mp4$", "");
            var entry = new com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue.Entry(
                    moved, spec.speed(), spec.sourceFps(), spec.width(), spec.height(),
                    spec.bitrateBps(), spec.hevc(), gyro, session, segment, last);
            com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue.embed(moved, entry);
            com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue.write(dir, base, entry);
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Hyperlapse sidecar could not be written", error);
            // The fallback render reads the recording where the recorder left it.
            if (moved != null) {
                try {
                    Files.move(moved, source);
                } catch (IOException restore) {
                    Log.e(TAG, "Hyperlapse source stays at " + moved, restore);
                }
            }
            return false;
        }
        cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(source.toFile()));
        cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(moved.toFile()));
        com.particlesdevs.photoncamera.app.LapseRenderService.queueChanged();
        if (deferred) {
            if (last) {
                PhotonCamera.showToast("Saved in DCIM/Camera to finish later");
                com.particlesdevs.photoncamera.app.LapseRenderService.notifySavedForLater(activity);
            }
        } else {
            com.particlesdevs.photoncamera.app.LapseRenderService.start(activity);
        }
        return true;
    }

    private void startHyperlapseRender(Path source, HyperlapseCaptureSpec spec,
                                       List<HyperlapseGyroPath.Sample> gyro) {
        if (source == null || spec == null || !Files.isRegularFile(source))
            throw new IllegalStateException("Hyperlapse source video is unavailable");
        Path scratch = activity == null ? null
                : activity.getCacheDir().toPath().resolve("hyperlapse");
        if (scratch == null)
            throw new IllegalStateException("Hyperlapse scratch cache is unavailable");
        HyperlapseRenderJob job = new HyperlapseRenderJob(
                source, ImagePath.newHyperlapseFilePath(spec.speed()), scratch, spec, gyro);
        synchronized (mVideoLock) {
            if (hyperlapseRender != null)
                throw new IllegalStateException("Another hyperlapse render owns the processing slot");
            hyperlapseRender = job;
        }
        cameraEventsListener.onProcessingStarted("Rendering hyperlapse");
        try {
            processExecutor.submit(() -> renderHyperlapse(job));
        } catch (RuntimeException error) {
            synchronized (mVideoLock) {
                if (hyperlapseRender == job) hyperlapseRender = null;
            }
            Log.e(TAG, "Hyperlapse rendering could not start", error);
            scanHyperlapseFallback(job.source);
            cameraEventsListener.onProcessingError(
                    "Hyperlapse rendering could not start: " + error.getMessage());
        }
    }

    private void renderHyperlapse(HyperlapseRenderJob job) {
        boolean published = false;
        try {
            Path encoded = HyperlapseMoviePipeline.encode(
                    job.source, job.output, job.scratch, job.spec.sampling(),
                    job.spec.planning(), job.spec.output(), job.gyro, job::cancelled);
            if (encoded == null || !encoded.equals(job.output)
                    || !Files.isRegularFile(encoded))
                throw new IllegalStateException("Hyperlapse encoder produced no final video");
            if (!job.claimPublication())
                throw new IllegalStateException("Hyperlapse rendering cancelled");
            published = true;
            scanHyperlapseFallback(job.source);
            synchronized (mVideoLock) {
                if (hyperlapseRender == job) hyperlapseRender = null;
            }
            cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(job.output.toFile()));
            cameraEventsListener.onProcessingFinished("Hyperlapse saved; original retained");
        } catch (Exception error) {
            synchronized (mVideoLock) {
                if (hyperlapseRender == job) hyperlapseRender = null;
            }
            scanHyperlapseFallback(job.source);
            if (job.cancelled()) {
                cameraEventsListener.onProcessingFinished(
                        "Hyperlapse cancelled; original video saved");
            } else {
                Log.e(TAG, "Hyperlapse rendering failed", error);
                cameraEventsListener.onProcessingError(
                        "Hyperlapse rendering failed; original video saved: "
                                + error.getMessage());
            }
        } finally {
            if (!published) {
                try {
                    Files.deleteIfExists(job.output);
                } catch (IOException cleanup) {
                    Log.e(TAG, "Hyperlapse output cleanup failed", cleanup);
                }
            }
            synchronized (mVideoLock) {
                if (hyperlapseRender == job) hyperlapseRender = null;
            }
        }
    }

    private void scanHyperlapseFallback(Path source) {
        if (source == null || !Files.isRegularFile(source)) return;
        cameraEventsListener.onRequestTriggerMediaScanner(Uri.fromFile(source.toFile()));
    }

    public void startTimelapseCapture(TimelapseCaptureSpec spec) {
        if (spec == null) throw new IllegalArgumentException("Timelapse spec is required");
        synchronized (mVideoLock) {
            if (timelapseCapture != null)
                throw new IllegalStateException("A timelapse is already active");
            CameraMode mode = PhotonCamera.getSettings().selectedMode;
            int saveMode = ImageFormatConfig.resolve(PhotonCamera.getSettings().rawSaver,
                    PhotonCamera.getSettings().isHeicSave());
            TimelapseAdmission.require(spec, mode, PhotonCamera.getSettings().frameCount,
                    ImageFormatConfig.isRawOnly(saveMode));
            Path privateWorkspace = null;
            NightSkyTimelapsePlan nightPlan = null;
            if (spec.nightSky()) {
                if (!PreferenceKeys.isAstrophotographyEnabled())
                    throw new IllegalStateException(
                            "Night-sky timelapse requires Astro exposure policy");
                NightSkyTimelapseCapability capability =
                        nightSkyTimelapseCapability();
                if (!capability.available())
                    throw new IllegalStateException(capability.reason());
                nightPlan = nightSkyTimelapsePlan(
                        spec,
                        capability.minimumExposureNs(),
                        capability.maximumExposureNs(),
                        capability.minimumIso(),
                        capability.maximumIso());
                NightSkyTimelapseGuard.Admission resources =
                        NightSkyTimelapseGuard.evaluate(
                                activity, spec.frameCount());
                if (!resources.allowed())
                    throw new IllegalStateException(resources.reason());
                try {
                    Path root = activity.getCacheDir().toPath()
                            .resolve("night-sky-timelapse");
                    Files.createDirectories(root);
                    privateWorkspace = Files.createTempDirectory(
                            root, "capture-");
                } catch (IOException error) {
                    throw new IllegalStateException(
                            "Night-sky private workspace is unavailable", error);
                }
            }
            long runBytes = LapseDiskBudget.estimateRunBytes(
                    LapseDiskBudget.estimateFrameBytes(spec.outputWidth(), spec.outputHeight()),
                    spec.frameCount(), spec.bitrateBps(), spec.outputFps());
            long freeBytes = lapseFreeBytes();
            Log.i(TAG, "Lapse disk budget: need~" + (runBytes >> 20) + " MiB free=" + (freeBytes >> 20) + " MiB");
            if (LapseDiskBudget.shouldWarn(freeBytes, runBytes))
                showToast("Low storage: this timelapse may need about " + (runBytes >> 20)
                        + " MiB; capture will stop cleanly if space runs short.");
            TimelapseCaptureSession session = new TimelapseCaptureSession(
                    spec, privateWorkspace, nightPlan);
            timelapseCapture = session;
            try {
                startIntervalCapture(spec.frameCount(), spec.intervalMillis());
            } catch (RuntimeException error) {
                timelapseCapture = null;
                session.cancel();
                try {
                    session.cleanupPrivateFrames();
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
                throw error;
            }
        }
    }

    public void stopTimelapseCapture() {
        synchronized (mVideoLock) {
            TimelapseCaptureSession session = timelapseCapture;
            if (session == null) return;
            session.cancel();
            stopIntervalCapture();
            if (intervalShot == 0 && !session.state().rendering()) {
                session.finish();
                reportNightSkyPrivateCleanup(
                        session, "Stopped Night-sky capture cleanup failed");
                timelapseCapture = null;
            }
            notifyIntervalCaptureChanged();
        }
    }

    public int getIntervalCaptureUnavailableReason() {
        synchronized (mVideoLock) {
            if (IntervalCaptureSequence.rawProcessingBusy() || mUnsavedStills.get() > 0) return R.string.quick_busy;
            if (!canEditCaptureConfiguration() || mState != STATE_PREVIEW || mBackgroundHandler == null
                    || mPendingRawMeteringCallback != null)
                return R.string.quick_busy;
            CameraMode mode = PhotonCamera.getSettings().selectedMode;
            boolean invalidFramePreference = mode != CameraMode.PANORAMA
                    && (PhotonCamera.getSettings().frameCount < 1
                    || PhotonCamera.getSettings().frameCount > 32);
            if ((mode != CameraMode.PHOTO && mode != CameraMode.PANORAMA
                    && mode != CameraMode.NIGHT)
                    || mTargetFormat != ImageFormat.RAW_SENSOR || isZslMode() || isDualSession
                    || mConfiguredRawSize == null
                    || (long) mConfiguredRawSize.getWidth() * mConfiguredRawSize.getHeight() > 16_000_000L
                    || PhotonCamera.getSettings().QuadBayer || PhotonCamera.getSettings().binning
                    || invalidFramePreference
                    || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(
                    mCameraCharacteristics == null ? null : mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING)))
                return R.string.interval_capture_unavailable;
            return 0;
        }
    }

    public void startIntervalCapture(int count, long intervalMillis) {
        synchronized (mVideoLock) {
            int reason = getIntervalCaptureUnavailableReason();
            if (reason != 0) throw new IllegalStateException(PhotonCamera.getStringStatic(reason));
            long now = SystemClock.elapsedRealtime();
            intervalCapture.start(count, intervalMillis, now);
            if (!intervalCapture.acquireProcess()) {
                intervalCapture.stop();
                throw new IllegalStateException(PhotonCamera.getStringStatic(R.string.interval_capture_busy));
            }
            intervalOpenToken = openToken.get();
            intervalRetiring = false;
            intervalMode = PhotonCamera.getSettings().selectedMode;
            intervalReadyDeadline = now + 10_000;
            notifyIntervalCaptureChanged();
            advanceIntervalCapture();
        }
    }

    /**
     * Stream frame: the newest YUV image, its pose read at its own SENSOR_TIMESTAMP and the
     * capture spacing refined by the actual movement in the image.
     */
    private void takePanoramaStreamFrame(PanoramaCaptureSession session) {
        long nowNs = SystemClock.elapsedRealtimeNanos();
        if (sweepCandidate != null && (panoramaFinishRequested || nowNs >= sweepDeadlineNs)) {
            saveSweepCandidate(session);
            return;
        }
        android.media.Image image = panoramaStream.take();
        if (image != null && !panoramaWatchdog.fresh(image.getTimestamp(), nowNs)) {
            panoramaLog("discard stale stream frame ageMs=" + (nowNs - image.getTimestamp()) / 1_000_000L);
            image.close();
            image = null;
        }
        if (image == null) {
            panoramaWatchdog.missed(SystemClock.elapsedRealtime());
            if (panoramaWatchdog.useScreenCopy())
                panoramaLog("stream delivered no frame for " + PanoramaStreamWatchdog.FALLBACK_MS
                        + "ms (last image " + panoramaStream.lastImageMs() + "); using screen copy");
            schedulePanoramaAdvance();
            return;
        }
        double travel = Double.NaN;
        try {
            long timestamp = image.getTimestamp();
            PanoramaMotion pose = panoramaOrientation.at(timestamp);
            if (pose == null && panoramaOrientation.active()) {
                // Do not mix in a later pose or a compass heading from another coordinate system.
                panoramaWatchdog.missed(SystemClock.elapsedRealtime());
                schedulePanoramaAdvance();
                return;
            }
            if (pose == null) pose = currentPanoramaMotion();
            panoramaWatchdog.delivered();
            android.media.Image.Plane luma = image.getPlanes()[0];
            panoramaTracker.sample(luma.getBuffer(), image.getWidth(), image.getHeight(),
                    luma.getRowStride(), luma.getPixelStride());
            if (session.sweepLatched()) {
                boolean vertical = session.sweepAxis() == PanoramaAxis.VERTICAL;
                travel = panoramaTracker.travel(vertical ^ (panoramaStreamRotation % 180 != 0));
            }
            PanoramaCaptureSession.Guide guide = session.consider(pose, travel);
            if (!guide.ready()) {
                schedulePanoramaAdvance();
                return;
            }
            double detail = PanoramaFrameQuality.detail(luma.getBuffer(), image.getWidth(),
                    image.getHeight(), luma.getRowStride(), luma.getPixelStride());
            if (sweepCandidate == null) sweepDeadlineNs = nowNs + 110_000_000L;
            sweepSamples++;
            if (sweepCandidate == null || detail > sweepCandidate.detail()) {
                if (sweepCandidate != null) sweepCandidate.image().close();
                sweepCandidate = new SweepCandidate(image, pose, travel, detail);
                image = null; // ownership transferred until the deadline, finish or cancel
            }
        } finally {
            if (image != null) image.close();
        }
        // Preserve immediate first-frame feedback and avoid overshoot on fast sweeps.
        if (session.state().frames() == 0 || sweepSamples >= 3 || sweepCandidate.pose().angularSpeedDps() > 25)
            saveSweepCandidate(session);
        else schedulePanoramaAdvance();
    }

    private void saveSweepCandidate(PanoramaCaptureSession session) {
        SweepCandidate best = sweepCandidate;
        Path frame = null;
        String failure = null;
        try {
            android.media.Image image = best.image();
            // The next displacement must be measured from the winner, not the last sample.
            android.media.Image.Plane y = image.getPlanes()[0];
            panoramaTracker.sample(y.getBuffer(), image.getWidth(), image.getHeight(),
                    y.getRowStride(), y.getPixelStride());
            Path base = nextPanoramaFrameOutput(session);
            frame = base.resolveSibling(base.getFileName() + ".jpg");
            long started = SystemClock.elapsedRealtime();
            PanoramaFrameStream.writeJpeg(image, panoramaStreamRotation, frame);
            panoramaLog("stream frame " + image.getWidth() + "x" + image.getHeight() + " rot="
                    + panoramaStreamRotation + " age=" + (SystemClock.elapsedRealtimeNanos() - image.getTimestamp()) / 1_000_000
                    + "ms written in " + (SystemClock.elapsedRealtime() - started) + "ms travel=" + best.travel()
                    + " samples=" + sweepSamples + " detail=" + best.detail()
                    + " previewNs=" + mPreviewExposureTime + " iso=" + mPreviewIso + " focus=" + mFocus);
        } catch (IOException | RuntimeException error) {
            failure = "stream frame not written: " + PanoramaDiagnostics.describe(error);
        } finally {
            discardSweepCandidate();
        }
        int before = session.state().frames();
        admitPanoramaFrame(session, best.pose(), frame, failure, best.travel(), best.detail());
        if (session.state().frames() > before) panoramaTracker.keep();
    }

    /** Gyro poll interval: at the 45 dps limit a frame overshoots its yaw step by under 2 degrees. */
    private static final long PANORAMA_POLL_MS = 40L;
    private boolean panoramaGrabPending;
    private android.graphics.Bitmap panoramaGrabBitmap;

    /**
     * Fast sweep frame: copies the locked-exposure preview surface (preview resolution, no ISP
     * still round trip) so frames keep up with a continuous sweep. The 200 MP still route took
     * seconds per frame, so the phone overshot the overlap window and only two frames were kept.
     */
    private void startPanoramaPreviewGrab(PanoramaCaptureSession session, PanoramaMotion motion) {
        final GLPreview view = mTextureView;
        final Handler handler = mBackgroundHandler;
        if (view == null || handler == null || view.getWidth() <= 0 || view.getHeight() <= 0
                || !view.getHolder().getSurface().isValid())
            throw new IllegalStateException("Preview surface is not ready");
        // Only the live camera pixels: no letterbox, blurred backdrop, rounded corners or UI.
        // The viewfinder is drawn upright for the UI orientation, which is how the user holds
        // the phone to frame the sweep, so the copy is stored as shown (no gravity rotation).
        final android.graphics.Rect content = view.cameraContentRect();
        if (content == null) throw new IllegalStateException("Preview content rect is unknown");
        final int w = content.width(), h = content.height();
        if (panoramaGrabBitmap == null || panoramaGrabBitmap.getWidth() != w
                || panoramaGrabBitmap.getHeight() != h)
            panoramaGrabBitmap = android.graphics.Bitmap.createBitmap(w, h,
                    android.graphics.Bitmap.Config.ARGB_8888);
        final android.graphics.Bitmap bitmap = panoramaGrabBitmap;
        final long started = SystemClock.elapsedRealtime();
        panoramaGrabPending = true;
        android.view.PixelCopy.request(view, content, bitmap, result -> {
            Path frame = null;
            String failure = null;
            if (result != android.view.PixelCopy.SUCCESS) failure = "preview copy failed (" + result + ")";
            else {
                try {
                    frame = writePanoramaGrab(session, bitmap);
                } catch (IOException | RuntimeException error) {
                    failure = "preview frame not written: " + PanoramaDiagnostics.describe(error);
                }
            }
            synchronized (mVideoLock) {
                panoramaGrabPending = false;
                if (session != panoramaCapture) {
                    pendingPanoramaMotion = null;
                    return;
                }
                panoramaLog("grab " + w + "x" + h + " rot=" + panoramaRotation + " from " + content.toShortString()
                        + " of " + view.getWidth() + "x" + view.getHeight() + " in "
                        + (SystemClock.elapsedRealtime() - started) + "ms");
                pendingPanoramaMotion = null;
                admitPanoramaFrame(session, motion, frame, failure);
            }
        }, handler);
    }

    /** Display rotation and raw gravity, logged so a sideways hold can be diagnosed. */
    private String panoramaOrientationFacts() {
        int display = -1;
        try {
            android.view.Display d = mTextureView == null ? null : mTextureView.getDisplay();
            if (d != null) display = d.getRotation();
        } catch (RuntimeException ignored) {
        }
        var gravity = PhotonCamera.getGravity();
        float[] g = gravity == null ? null : gravity.mGravity;
        return "display_rotation=" + display + " gravity="
                + (g == null || g.length < 3 ? "none" : String.format(Locale.ROOT,
                "%.1f,%.1f,%.1f", g[0], g[1], g[2]));
    }

    /** Sweep-wide upright rotation, fixed at start so every frame turns the same way. */
    private int panoramaRotation = -1;

    /** Clockwise degrees that make a copied frame world-upright for how the phone is held now. */
    private int panoramaUprightRotation() {
        if (panoramaRotation >= 0) return panoramaRotation;
        int display = 0;
        try {
            android.view.Display d = mTextureView == null ? null : mTextureView.getDisplay();
            if (d != null) display = d.getRotation();
        } catch (RuntimeException ignored) {
        }
        var gravity = PhotonCamera.getGravity();
        float[] g = gravity == null ? null : gravity.mGravity;
        int held = g == null || g.length < 2 ? -1 : PanoramaFrameGeometry.heldRotation(g[0], g[1]);
        return held < 0 ? 0 : PanoramaFrameGeometry.uprightRotation(held, display);
    }

    private Path writePanoramaGrab(PanoramaCaptureSession session, android.graphics.Bitmap bitmap)
            throws IOException {
        Path base = nextPanoramaFrameOutput(session);
        Path output = base.resolveSibling(base.getFileName() + ".jpg");
        int rotation = panoramaUprightRotation();
        android.graphics.Bitmap upright = bitmap;
        if (rotation != 0) {
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.postRotate(rotation);
            upright = android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(),
                    bitmap.getHeight(), matrix, true);
        }
        try (java.io.OutputStream out = Files.newOutputStream(output)) {
            if (!upright.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, out))
                throw new IOException("JPEG encode failed");
        } finally {
            if (upright != bitmap) upright.recycle();
        }
        return output;
    }

    private void startPanoramaStillCapture() {
        synchronized (mVideoLock) {
            int reason = getIntervalCaptureUnavailableReason();
            if (reason != 0) throw new IllegalStateException(PhotonCamera.getStringStatic(reason));
            long now = SystemClock.elapsedRealtime();
            intervalCapture.startOneShot(now);
            if (!intervalCapture.acquireProcess()) {
                intervalCapture.stop();
                throw new IllegalStateException(
                        PhotonCamera.getStringStatic(R.string.interval_capture_busy));
            }
            intervalOpenToken = openToken.get();
            intervalRetiring = false;
            intervalMode = CameraMode.PANORAMA;
            intervalReadyDeadline = now + 10_000;
            notifyIntervalCaptureChanged();
            advanceIntervalCapture();
        }
    }

    private long telemetryStartMs;
    private int telemetryStartPercent;

    private void logLapseTelemetry(long shot) {
        try {
            long now = SystemClock.elapsedRealtime();
            android.content.Intent i = activity.registerReceiver(null,
                    new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
            if (i == null) return;
            int level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
            int scale = Math.max(1, i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100));
            int pct = level < 0 ? -1 : level * 100 / scale;
            if (telemetryStartMs == 0L) {
                telemetryStartMs = now;
                telemetryStartPercent = pct;
            }
            long raw = 0L;
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.FileReader("/sys/class/thermal/thermal_zone0/temp"))) {
                raw = Long.parseLong(r.readLine().trim());
            } catch (Exception ignored) {
            }
            Log.i(TAG, LapseTelemetry.line(shot, now - telemetryStartMs, telemetryStartPercent, pct,
                    i.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0),
                    LapseTelemetry.zoneCelsius(raw),
                    i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0));
        } catch (RuntimeException e) {
            Log.w(TAG, "lapse telemetry failed", e);
        }
    }

    public void stopIntervalCapture() {
        synchronized (mVideoLock) {
            if (!intervalCapture.busy()) return;
            intervalCapture.stop();
            telemetryStartMs = 0L;
            if (intervalStreamIdle) {
                intervalStreamIdle = false;
                rebuildPreviewBuilder();
            }
            if (mBackgroundHandler != null) mBackgroundHandler.removeCallbacks(intervalNext);
            boolean closed = intervalDeviceClosed;
            intervalDeviceClosed = false;
            if (IdleClosePlanner.reopenOnStop(closed, isCameraResumed, mSubjectClosing))
                reopenCameraForInterval();
            notifyIntervalCaptureChanged();
        }
    }

    private void retireIntervalCapture() {
        synchronized (mVideoLock) {
            if (intervalCapture.busy() && timelapseCapture != null)
                timelapseCapture.cancel();
            intervalRetiring = true;
            stopIntervalCapture();
            if (intervalShot != 0 && (intervalSaver == null || intervalSaver.abortPendingStillCapture())) {
                if (intervalCompletionObserver == null) finishIntervalShot(intervalShot, false);
                else intervalCompletionObserver.finish(false);
            }
        }
    }

    private void bindIntervalRawInput(long ticket, ImageSaver saver, ImageReader reader, Handler handler) {
        intervalReader = reader;
        intervalRawListener = new ImageReader.OnImageAvailableListener() {
            @Override public void onImageAvailable(ImageReader input) {
                synchronized (mVideoLock) {
                    if (intervalRawListener != this || input != reader || intervalShot != ticket
                            || intervalSaver != saver) return;
                    try {
                        saver.initProcess(input);
                    } catch (RuntimeException error) {
                        failIntervalCapture(ticket, saver, "Interval RAW delivery failed: " + error.getMessage());
                    }
                }
            }
        };
        reader.setOnImageAvailableListener(intervalRawListener, handler);
    }

    private void failIntervalCapture(long ticket, ImageSaver saver, String reason) {
        synchronized (mVideoLock) {
            if (intervalShot != ticket || intervalSaver != saver) return;
            Log.e(TAG, reason);
            if (intervalCompletionObserver == null) cameraEventsListener.onProcessingError(reason);
            else intervalCompletionObserver.onProcessingError(reason);
            stopIntervalCapture();
            if (saver == null || saver.abortPendingStillCapture()) {
                burst = false;
                if (intervalCompletionObserver == null) finishIntervalShot(ticket, false);
                else intervalCompletionObserver.finish(false);
            }
        }
    }

    private void scheduleIntervalCapture(long delay) {
        if (mBackgroundHandler == null || !mBackgroundHandler.postDelayed(intervalNext, delay)) {
            intervalCapture.stop();
            Log.e(TAG, "Interval capture callback handler retired");
            cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_failed));
            notifyIntervalCaptureChanged();
        }
    }

    private void notifyIntervalCaptureChanged() {
        cameraEventsListener.onIntervalCaptureChanged();
        CaptureController current = PhotonCamera.getCaptureController();
        if (current != null && current != this) current.cameraEventsListener.onIntervalCaptureChanged();
    }

    private boolean closeCameraForInterval() {
        if (!isCameraResumed || mCameraDevice == null) return false;
        boolean locked = false;
        try {
            locked = mCameraOpenCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS);
            if (!locked) return false;
            intervalKeepAcrossClose = true;
            intervalOpenToken = openToken.incrementAndGet();
            mCameraOpening.set(false);
            closeCameraResourcesLocked();
            lastCameraCloseMs = SystemClock.elapsedRealtime();
            intervalDeviceClosed = true;
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Interval device close failed", e);
            return false;
        } finally {
            intervalKeepAcrossClose = false;
            if (locked) mCameraOpenCloseLock.release();
        }
    }

    private void reopenCameraForInterval() {
        final int token = openToken.incrementAndGet();
        intervalOpenToken = token;
        final String cameraId = PhotonCamera.getSettings().mCameraID;
        mMainHandler.post(() -> openCameraDevice(token, cameraId, false));
    }

    private void advanceIntervalCapture() {
        synchronized (mVideoLock) {
            if (!intervalCapture.active() || intervalCapture.pending()) return;
            TimelapseCaptureSession nightSky = timelapseCapture;
            if (nightSky != null && nightSky.spec().nightSky()) {
                NightSkyTimelapsePlan plan = nightSky.nightSkyPlan();
                if (plan == null || manualModeConsole == null
                        || manualModeConsole.getManualParamModel() == null
                        || Math.abs(
                                manualModeConsole.getManualParamModel()
                                        .getCurrentFocusValue()
                                - plan.fixedFocusDiopters()) > 1e-6) {
                    cameraEventsListener.onProcessingError(
                            "Night-sky fixed focus changed during capture");
                    stopTimelapseCapture();
                    return;
                }
                NightSkyTimelapseGuard.Admission resources =
                        NightSkyTimelapseGuard.evaluate(
                                activity, nightSky.spec().frameCount());
                if (!resources.allowed()) {
                    cameraEventsListener.onProcessingError(
                            "Night-sky timelapse stopped: " + resources.reason());
                    stopTimelapseCapture();
                    return;
                }
            }
            if (!isCameraResumed || mSubjectClosing || intervalOpenToken != openToken.get()
                    || intervalMode != PhotonCamera.getSettings().selectedMode) {
                stopIntervalCapture();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (intervalDeviceClosed) {
                intervalDeviceClosed = false;
                intervalStreamIdle = false;
                intervalReadyDeadline = now + 15_000L;
                Log.i(TAG, "Interval idle: reopening camera device");
                reopenCameraForInterval();
                scheduleIntervalCapture(200);
                return;
            }
            if (!captureConfigurationIdle() || mState != STATE_PREVIEW) {
                if (now < intervalReadyDeadline) scheduleIntervalCapture(50);
                else {
                    Log.e(TAG, "Interval capture preview did not retire to an idle owner");
                    stopIntervalCapture();
                    cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_failed));
                }
                return;
            }
            long delay = intervalCapture.delay(now);
            if (intervalStreamIdle) {
                intervalStreamIdle = false;
                Log.i(TAG, "Interval idle: waking stream, shot in " + delay + " ms");
                rebuildPreviewBuilder();
                if (delay > 0) {
                    scheduleIntervalCapture(Math.max(delay, 100));
                    return;
                }
            }
            long closedMs = IdleClosePlanner.closedMs(PreferenceKeys.isLapseCloseDevice(),
                    mIsRecordingVideo, delay);
            if (closedMs > 0 && closeCameraForInterval()) {
                Log.i(TAG, "Interval idle: camera device closed for " + closedMs + " ms");
                scheduleIntervalCapture(closedMs);
                return;
            }
            if (delay > 0) {
                long sleep = delay >= INTERVAL_IDLE_MIN_DELAY_MS ? IdleShotPlanner.sleepMs(delay) : 0L;
                if (sleep > 0 && mCaptureSession != null && !mIsRecordingVideo) {
                    try {
                        mCaptureSession.stopRepeating();
                        intervalStreamIdle = true;
                        Log.i(TAG, "Interval idle: stream stopped for " + sleep + " ms");
                        scheduleIntervalCapture(sleep);
                        return;
                    } catch (CameraAccessException | IllegalStateException error) {
                        Log.w(TAG, "Interval idle unavailable; keeping the stream", error);
                    }
                }
                scheduleIntervalCapture(delay);
                return;
            }
            try {
                intervalShot = intervalCapture.begin(now);
                if (intervalShot == 0) return;
                if (!takeSinglePicture()) finishIntervalShot(intervalShot, false);
            } catch (IllegalArgumentException | IllegalStateException error) {
                Log.e(TAG, "Interval capture could not acquire the still request", error);
                stopIntervalCapture();
                if (intervalShot != 0) finishIntervalShot(intervalShot, false);
                cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_failed));
            }
        }
    }

    private static long lapseFreeBytes() {
        try {
            return android.os.Environment.getExternalStorageDirectory().getUsableSpace();
        } catch (RuntimeException unknown) {
            return -1;
        }
    }

    private void finishIntervalShot(long ticket, boolean saved) {
        synchronized (mVideoLock) {
            if (intervalShot != ticket || !intervalCapture.pending()) {
                Log.w(TAG, "Interval finish ignored: ticket=" + ticket + " current=" + intervalShot
                        + " pending=" + intervalCapture.pending());
                return;
            }
            StillCaptureCompletion completion = intervalCompletionObserver;
            TimelapseCaptureSession timelapse = timelapseCapture;
            logLapseTelemetry(ticket);
            Log.i(TAG, "Interval finish: saved=" + saved + " timelapse=" + (timelapse != null)
                    + " active=" + intervalCapture.active() + " safePreviewWithoutRaw=" + safePreviewWithoutRaw);
            if (saved && timelapse != null) {
                try {
                    Path still = completion == null ? null : completion.savedStillOutput();
                    if (still == null)
                        throw new IllegalStateException("Timelapse frame has no rendered still");
                    long lastBytes = java.nio.file.Files.size(still);
                    if (LapseDiskBudget.mustStop(lapseFreeBytes(), lastBytes)) {
                        showToast("Storage is almost full: timelapse stopped.");
                        throw new IllegalStateException("Timelapse stopped: free storage below floor");
                    }
                    if (timelapse.spec().nightSky()
                            && (completion == null || !completion.hasAlignedNightStack(2)))
                        throw new IllegalStateException(
                                "Night-sky timelapse frame lacks an aligned multi-exposure stack");
                    timelapse.accept(still, timelapse.spec().nightSky()
                            ? completion.nightStackResult() : null);
                } catch (RuntimeException | IOException error) {
                    Log.e(TAG, "Timelapse frame could not be admitted", error);
                    timelapse.cancel();
                    saved = false;
                }
            }
            boolean rebuild = !saved && intervalReader != null && !intervalRetiring
                    && isCameraResumed && !mSubjectClosing;
            if (!saved && intervalReader != null && intervalReader == mImageReaderRaw) {
                closeRawReader();
                mPreviewRequestBuilder = null;
            }
            if (intervalReader != null) {
                intervalReader.setOnImageAvailableListener(null, null);
                if (intervalReader == mImageReaderRaw && mBackgroundHandler != null
                        && isCameraResumed && !mSubjectClosing)
                    intervalReader.setOnImageAvailableListener(mOnRawImageAvailableListener, mBackgroundHandler);
            }
            if (retiringIntervalReader != null) {
                try {
                    retiringIntervalReader.close();
                } catch (RuntimeException error) {
                    Log.e(TAG, "Interval RAW reader retirement failed; ownership retained", error);
                    cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(
                            R.string.interval_capture_input_not_retired));
                    return;
                }
                retiringIntervalReader = null;
            }
            intervalReader = null;
            intervalRawListener = null;
            boolean active = intervalCapture.active();
            if (!intervalCapture.finish(ticket, saved, SystemClock.elapsedRealtime())) {
                Log.w(TAG, "Interval finish rejected by sequence: ticket=" + ticket);
                return;
            }
            intervalShot = 0;
            intervalSaver = null;
            intervalCompletionObserver = null;
            PanoramaCaptureSession panorama = panoramaCapture;
            PanoramaMotion panoramaMotion = pendingPanoramaMotion;
            boolean panoramaShot = panorama != null && panoramaMotion != null;
            if (!saved && active && !panoramaShot) {
                Log.e(TAG, "Interval capture stopped without all requested outputs");
                cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_failed));
            }
            notifyIntervalCaptureChanged();
            if (panoramaShot)
                completePanoramaIntervalFrame(panorama, panoramaMotion, completion, saved);
            if (panoramaRetiring != null) {
                cleanupPanoramaWorkspace(panoramaRetiring);
                panoramaRetiring = null;
            }
            if (rebuild) restartIntervalCamera();
            if (!intervalCapture.active() && timelapse != null && timelapse.cancelled()) {
                timelapse.finish();
                reportNightSkyPrivateCleanup(
                        timelapse, "Cancelled Night-sky capture cleanup failed");
                if (timelapseCapture == timelapse) timelapseCapture = null;
            } else if (intervalCapture.active()) {
                long now = SystemClock.elapsedRealtime();
                long delay = intervalCapture.delay(now);
                intervalReadyDeadline = now + delay + 10_000;
                // Long waits go through advanceIntervalCapture so it can idle the stream.
                scheduleIntervalCapture(delay >= INTERVAL_IDLE_MIN_DELAY_MS && !mIsRecordingVideo ? 100 : delay);
            } else if (timelapse != null && timelapse.beginRendering()) {
                renderTimelapseMovie(timelapse);
            } else if (timelapse != null && timelapse.abandoned()) {
                // A failed shot (e.g. RAW-less provider path) must not leave the timelapse active.
                Log.w(TAG, "Timelapse abandoned after failed shot; state cleared");
                timelapse.cancel();
                timelapse.finish();
                reportNightSkyPrivateCleanup(
                        timelapse, "Failed Night-sky capture cleanup failed");
                if (timelapseCapture == timelapse) timelapseCapture = null;
                notifyIntervalCaptureChanged();
                cameraEventsListener.onIntervalCaptureFailed();
            }
        }
    }

    private double panoramaFrameSharpness(Path still) {
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        android.graphics.BitmapFactory.decodeFile(still.toString(), bounds);
        if (bounds.outWidth <= 0) return Double.NaN;
        android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
        options.inSampleSize = Math.max(1, Integer.highestOneBit(Math.max(1, bounds.outWidth / 800)));
        android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeFile(still.toString(), options);
        if (bitmap == null) return Double.NaN;
        try {
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            int[] pixels = new int[w * h];
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
            byte[] luma = new byte[w * h];
            for (int i = 0; i < luma.length; i++) {
                int c = pixels[i];
                luma[i] = (byte) (((c >> 16 & 0xFF) * 77 + (c >> 8 & 0xFF) * 150 + (c & 0xFF) * 29) >> 8);
            }
            return PanoramaFrameQuality.sharpness(luma, w, h);
        } finally {
            bitmap.recycle();
        }
    }

    private static String panoramaQualityHint() {
        return "Pan a little slower for sharper panoramas";
    }

    private void completePanoramaIntervalFrame(PanoramaCaptureSession session, PanoramaMotion motion,
                                               StillCaptureCompletion completion, boolean saved) {
        pendingPanoramaMotion = null;
        if (session == null || session != panoramaCapture
                || session.state().status() != PanoramaCaptureSession.Status.CAPTURING)
            return;
        Path still = saved && completion != null ? completion.savedStillOutput() : null;
        admitPanoramaFrame(session, motion, still,
                still == null ? "frame not saved (saved=" + saved + ")" : null);
    }

    /** Admits one sweep frame (preview grab or still) and decides whether to continue or stitch. */
    private void admitPanoramaFrame(PanoramaCaptureSession session, PanoramaMotion motion,
                                    Path still, String failure) {
        admitPanoramaFrame(session, motion, still, failure, Double.NaN, Double.NaN);
    }

    private void admitPanoramaFrame(PanoramaCaptureSession session, PanoramaMotion motion,
                                    Path still, String failure, double travel, double detail) {
        String rejected = failure;
        try {
            if (still == null) {
                if (rejected == null) rejected = "frame missing";
            }
            else {
                boolean selected = Double.isFinite(detail);
                double sharpness = selected ? detail * 1000 : panoramaFrameSharpness(still);
                if (!selected && !panoramaFinishRequested && panoramaRetakes < 2 && panoramaQuality.retake(sharpness)) {
                    panoramaRetakes++;
                    panoramaLog("frame blurred (sharpness=" + Math.round(sharpness) + "), retaking");
                    try {
                        Files.deleteIfExists(still);
                    } catch (IOException ignored) {
                    }
                    schedulePanoramaAdvance();
                    return;
                }
                panoramaRetakes = 0;
                if (panoramaQuality.hint(sharpness, motion.angularSpeedDps()) != null) {
                    panoramaLog("frame soft (sharpness=" + Math.round(sharpness)
                            + " speed=" + Math.round(motion.angularSpeedDps()) + "dps)");
                    UserMessages.info(panoramaQualityHint());
                } else {
                    panoramaLog("frame sharpness=" + Math.round(sharpness));
                }
                if (!session.accept(still, motion, travel))
                    rejected = "frame did not meet guidance: " + session.consider(motion).reason();
                else {
                    panoramaQuality.accepted(sharpness);
                    addPanoramaThumbnail(still);
                }
            }
        } catch (RuntimeException error) {
            Log.e(TAG, "Panorama frame could not be admitted", error);
            rejected = PanoramaDiagnostics.describe(error);
        }
        if (rejected == null) {
            panoramaFrameFailures = 0;
            java.util.List<PanoramaCaptureSession.Frame> admitted = session.frames();
            double step = admitted.size() < 2 ? 0d : Math.abs(PanoramaMotion.wrappedDeltaDegrees(
                    session.sweepAngles()[admitted.size() - 2],
                    session.sweepAngles()[admitted.size() - 1]));
            double fov = session.spec().fieldOfViewDegrees(session.sweepAxis());
            panoramaLog(String.format(Locale.ROOT,
                    "frame %d accepted yaw=%.1f pitch=%.1f roll=%.1f step=%.1f overlap=%.0f%% swept=%.1f speed=%.0fdps",
                    admitted.size(), motion.yawDegrees(), motion.pitchDegrees(), motion.rollDegrees(),
                    step, admitted.size() < 2 ? 100d : 100d * Math.max(0d, 1d - step / fov),
                    session.sweepDegrees(), motion.angularSpeedDps()));
        } else {
            panoramaFrameFailures++;
            panoramaLog("frame rejected (" + panoramaFrameFailures + "): " + rejected);
            if (panoramaFrameFailures >= 8) {
                if (session.frames().size() >= PanoramaCaptureSpec.MIN_FRAMES) {
                    showToast("Panorama could not get clean frames; stitching only the "
                            + session.frames().size() + " good frames captured");
                    beginPanoramaStitch(session);
                } else {
                    cameraEventsListener.onProcessingError(
                            "Panorama capture failed: " + rejected);
                    cancelPanoramaCapture();
                }
                return;
            }
        }
        if (session.frames().size() >= session.spec().frameLimit())
            panoramaFinishRequested = true;
        if (panoramaFinishRequested) {
            if (session.frames().size() < PanoramaCaptureSpec.MIN_FRAMES) {
                panoramaLog("finish with " + session.frames().size() + " frame(s); cancelled");
                cancelPanoramaCapture();
                UserMessages.info("Panorama needs at least 2 frames; keep sweeping. Got " + session.frames().size()
                        + (rejected == null ? "" : " (" + rejected + ")"));
            } else {
                beginPanoramaStitch(session);
            }
        } else {
            try {
                notifyPanoramaGuide(session.consider(currentPanoramaMotion()));
            } catch (RuntimeException error) {
                Log.e(TAG, "Panorama guide update failed", error);
            }
            schedulePanoramaAdvance();
        }
    }

    private final FrameGapLog timelapseEncodeFrameGaps = new FrameGapLog(150_000_000L);

    private void renderTimelapseMovie(TimelapseCaptureSession session) {
        try {
            Runnable renderJob = () -> {
                Path output = null;
                Path manifest = null;
                boolean outputOwned = false;
                boolean manifestOwned = false;
                AtomicReference<String> nightSkyStop = new AtomicReference<>();
                BooleanSupplier renderCancelled = () -> {
                    if (session.cancelled()) return true;
                    if (session.spec().nightSky()) {
                        NightSkyTimelapseGuard.Admission resources =
                                NightSkyTimelapseGuard.evaluate(
                                        activity, session.spec().frameCount());
                        if (!resources.allowed()) {
                            nightSkyStop.compareAndSet(
                                    null, resources.reason());
                            return true;
                        }
                    }
                    return false;
                };
                try {
                    if (session.cancelled()) {
                        cameraEventsListener.onProcessingFinished("Timelapse rendering cancelled");
                        return;
                    }
                    output = ImagePath.newTimelapseFilePath();
                    cameraEventsListener.onProcessingStarted("Rendering timelapse");
                    timelapseEncodeFrameGaps.begin();
                    try {
                        TimelapseMovieEncoder.encode(
                                session.spec(), session.frames(), output, renderCancelled);
                    } finally {
                        Log.i(TAG, "TimelapseEncodeFrameGaps " + timelapseEncodeFrameGaps.end());
                    }
                    outputOwned = true;
                    if (session.cancelled() || nightSkyStop.get() != null) {
                        IOException cleanup = deleteTimelapseArtifacts(
                                outputOwned ? output : null, null,
                                "Cancelled timelapse output cleanup failed");
                        if (cleanup == null) {
                            if (nightSkyStop.get() == null)
                                cameraEventsListener.onProcessingFinished(
                                        "Timelapse rendering cancelled");
                        } else {
                            cameraEventsListener.onProcessingError(
                                    "Cancelled timelapse output cleanup failed: "
                                            + cleanup.getMessage());
                        }
                        if (nightSkyStop.get() != null)
                            cameraEventsListener.onProcessingError(
                                    "Night-sky timelapse stopped: "
                                            + nightSkyStop.get());
                        return;
                    }
                    manifest = session.spec().nightSky()
                            ? NightSkyTimelapseManifest.write(session, output)
                            : TimelapseManifest.write(session, output);
                    manifestOwned = true;
                    Log.i(TAG, "TimelapseOutput saved " + output + " manifest=" + manifest);
                    if (session.cancelled()) {
                        IOException cleanup = deleteTimelapseArtifacts(
                                outputOwned ? output : null,
                                manifestOwned ? manifest : null,
                                "Cancelled Night-sky timelapse output cleanup failed");
                        if (cleanup == null)
                            cameraEventsListener.onProcessingFinished(
                                    "Timelapse rendering cancelled");
                        else
                            cameraEventsListener.onProcessingError(
                                    "Cancelled Night-sky timelapse output cleanup failed: "
                                            + cleanup.getMessage());
                        return;
                    }
                    cameraEventsListener.onProcessingFinished(output);
                    cameraEventsListener.onRequestTriggerMediaScanner(
                            Uri.fromFile(output.toFile()));
                } catch (Exception error) {
                    if (nightSkyStop.get() != null) {
                        IOException cleanup = deleteTimelapseArtifacts(
                                outputOwned ? output : null,
                                manifestOwned ? manifest : null,
                                "Night-sky guarded output cleanup failed");
                        if (cleanup != null) error.addSuppressed(cleanup);
                        Log.e(TAG, "Night-sky rendering stopped by resource guard", error);
                        cameraEventsListener.onProcessingError(
                                "Night-sky timelapse stopped: " + nightSkyStop.get());
                    } else if (session.cancelled()) {
                        IOException cleanup = deleteTimelapseArtifacts(
                                outputOwned ? output : null,
                                manifestOwned ? manifest : null,
                                "Cancelled timelapse output cleanup failed");
                        if (cleanup == null) {
                            Log.d(TAG, "Timelapse rendering cancelled");
                            cameraEventsListener.onProcessingFinished(
                                    "Timelapse rendering cancelled");
                        } else {
                            error.addSuppressed(cleanup);
                            cameraEventsListener.onProcessingError(
                                    "Cancelled timelapse output cleanup failed: "
                                            + cleanup.getMessage());
                        }
                    } else {
                        IOException cleanup = deleteTimelapseArtifacts(
                                outputOwned ? output : null,
                                manifestOwned ? manifest : null,
                                "Timelapse output cleanup failed");
                        if (cleanup != null) error.addSuppressed(cleanup);
                        Log.e(TAG, "Timelapse render failed", error);
                        cameraEventsListener.onProcessingError(
                                "Timelapse render failed: " + error.getMessage());
                    }
                } finally {
                    session.finish();
                    reportNightSkyPrivateCleanup(
                            session, "Rendered Night-sky frame cleanup failed");
                    synchronized (mVideoLock) {
                        if (timelapseCapture == session) timelapseCapture = null;
                    }
                    notifyIntervalCaptureChanged();
                }
            };
            if (PreferenceKeys.isTimelapseEncodeInService()) {
                LapseRenderService.submitJob(activity, renderJob);
            } else {
                processExecutor.submit(renderJob);
            }
        } catch (RuntimeException error) {
            session.finish();
            synchronized (mVideoLock) {
                if (timelapseCapture == session) timelapseCapture = null;
            }
            cameraEventsListener.onProcessingError(
                    "Timelapse render could not start: " + error.getMessage());
            notifyIntervalCaptureChanged();
        }
    }

    private IOException deleteTimelapseArtifacts(Path output, Path manifest, String message) {
        IOException failure = null;
        for (Path path : new Path[]{manifest, output}) {
            if (path == null) continue;
            try {
                SharedMediaOutput.deleteIfOwned(path);
            } catch (IOException error) {
                Log.e(TAG, message, error);
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        return failure;
    }

    private void reportNightSkyPrivateCleanup(
            TimelapseCaptureSession session, String message) {
        if (session == null || !session.spec().nightSky()
                || session.privateWorkspace() == null) return;
        try {
            session.cleanupPrivateFrames();
        } catch (IOException error) {
            Log.e(TAG, message, error);
            cameraEventsListener.onProcessingError(
                    message + ": " + error.getMessage());
        }
    }

    private void clearIntervalManualRecovery() {
        synchronized (mVideoLock) {
            if (intervalManualRecovery != null) intervalManualRecovery.close();
            intervalManualRecovery = null;
        }
    }

    private boolean intervalManualRecoveryCurrent() {
        synchronized (mVideoLock) {
            return intervalManualRecovery != null && isCameraResumed && !mSubjectClosing
                && PhotonCamera.getCaptureController() == this
                && intervalManualRecovery.current(manualModeConsole, activity.findViewById(R.id.textureHolder),
                        PhotonCamera.getSettings().mCameraID, PhotonCamera.getSettings().selectedMode,
                        openToken.get(), lensSwitchScheduler.generation());
        }
    }

    private void restartIntervalCamera() {
        synchronized (mVideoLock) {
            clearIntervalManualRecovery();
            View view = activity.findViewById(R.id.textureHolder);
            if (manualModeConsole instanceof ManualModeConsoleImpl console && view != null
                    && PhotonCamera.getCaptureController() == this && !lensSwitchScheduler.isActive()) {
                intervalManualRecovery = new IntervalManualRecovery(console, view,
                        PhotonCamera.getSettings().mCameraID, PhotonCamera.getSettings().selectedMode,
                        openToken.get(), lensSwitchScheduler.generation());
                enqueueLensSwitch(PhotonCamera.getSettings().mCameraID, false, true);
            } else restartCamera();
        }
    }

    public boolean consumeIntervalManualRecovery(ManualModeConsole console, View view) {
        synchronized (mVideoLock) {
            boolean preserve = console == manualModeConsole
                    && view == activity.findViewById(R.id.textureHolder) && intervalManualRecoveryCurrent();
            if (preserve) {
                preserve = intervalManualRecovery.consumeUi();
                if (!preserve || intervalManualRecovery.complete()) clearIntervalManualRecovery();
            } else clearIntervalManualRecovery();
            return preserve;
        }
    }

    public void takePicture() {
        if (isSavedModeRecallPending()) {
            Log.w(TAG, "Saved-mode recall still owns capture configuration");
            cameraEventsListener.onProcessingError("Saved mode is still being applied");
            return;
        }
        if (hasIntervalCapture()) {
            Log.w(TAG, "Interval capture still owns the shutter");
            cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_busy));
            return;
        }
        takeSinglePicture();
    }

    /** Stills captured and not yet saved; their RAW frames stay in memory meanwhile. */
    private static volatile java.lang.ref.WeakReference<CaptureController> sCurrentController =
            new java.lang.ref.WeakReference<>(null);
    private static final java.util.concurrent.atomic.AtomicInteger mUnsavedStills =
            new java.util.concurrent.atomic.AtomicInteger();

    /** Processes stills one at a time in order, off the threads that open the camera and take the next shot. */
    private static final ExecutorService STILL_SAVE_QUEUE =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private boolean unsavedStillsFull() {
        ImageReader raw = mImageReaderRaw;
        boolean huge = raw != null && (long) raw.getWidth() * raw.getHeight() > 100_000_000L;
        int unsaved = mUnsavedStills.get();
        // With nothing queued a shot is always taken, so the shutter can never stay blocked.
        if (unsaved == 0) return false;
        return unsaved >= (huge ? 3 : 12) || !StillMemory.admits(activity, nextStillBytes());
    }

    /** Native memory the frames of the next still need while they wait to be saved. */
    private long nextStillBytes() {
        ImageReader hiRes = mImageReaderHiRes;
        if (hiRes != null && hiResWanted()) {
            return StillMemory.frameBytes(hiRes.getWidth(), hiRes.getHeight(),
                    PreferenceKeys.getBracketingMode() > 0 ? 3 : 1);
        }
        ImageReader raw = mImageReaderRaw;
        if (raw == null) return 0;
        Settings settings = PhotonCamera.getSettings();
        return StillMemory.frameBytes(raw.getWidth(), raw.getHeight(),
                settings == null ? 1 : Math.max(1, settings.frameCount));
    }

    /** Hands a still to the save queue; it counts as unsaved until the work is done. */
    private void saveStill(Runnable save) {
        mUnsavedStills.incrementAndGet();
        try {
            STILL_SAVE_QUEUE.execute(() -> {
                try {
                    save.run();
                } finally {
                    stillSaved();
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException error) {
            stillSaved();
            throw error;
        }
    }

    private void stillSaved() {
        mUnsavedStills.decrementAndGet();
        // A queued press belongs to the controller on screen, which may have replaced this one.
        CaptureController current = sCurrentController.get();
        (current != null ? current : this).takeQueuedHiResTap();
    }

    /** Processing that needs the camera left alone; a queued still owns its frames and settings. */
    public boolean processingHoldsCamera() {
        ImageSaver night = activeNightSaver;
        return isProcessing && (onUnlimited || mUnsavedStills.get() == 0
                || (night != null && night.hasPendingNightCapture()));
    }

    private boolean takeSinglePicture() {
        com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.begin(android.os.SystemClock.elapsedRealtime());
        Log.d(TAG, "shutter: state=" + mState + " sensorBusy=" + (mHiResRawShot != null)
                + " queued=" + mHiResTaps + " unsaved=" + mUnsavedStills.get());
        if (activeNightSaver != null && activeNightSaver.hasPendingNightCapture()) {
            Log.w(TAG, "Night burst is still capturing/processing; shutter ignored");
            return false;
        }
        if (mPreviewRequestBuilder == null || mCaptureSession == null) {
            Log.w(TAG, "takePicture(): camera not ready, ignoring shutter press");
            return false;
        }
        SafePreviewCapture pendingCapture = safePreviewCapture;
        if (pendingCapture != null && (pendingCapture.token != openToken.get()
                || pendingCapture.device != mCameraDevice)) {
            abandonSafePreviewCapture(pendingCapture);
            pendingCapture = null;
        }
        if (pendingCapture != null) {
            Log.w(TAG, "takePicture(): RAW-less recovery image is still draining");
            return false;
        }
        if (unsavedStillsFull()) {
            showToast("Still saving earlier photos. Try again in a moment.");
            return false;
        }
        // A new focus run here would be reset when the shot in flight completes, losing this press.
        if (isHiResPhoto() && (hiResSensorBusy() || mState == STATE_WAITING_LOCK
                || mState == STATE_WAITING_PRECAPTURE || mState == STATE_WAITING_NON_PRECAPTURE)) {
            synchronized (mVideoLock) {
                queueHiResTap();
            }
            return true;
        }
        if (isZslMode()) {
            captureStillPicture();
            return true;
        }
        lockFocus();
        return true;
    }

    /**
     * Unlock the focus. This method should be called when still image capture sequence is
     * finished.
     */
    public void unlockFocus() {
        pendingStill3aTrace = null;
        recordStartupRequest(CameraRequestTiming.UNLOCK_ENTER, null, null, -1);
        if (mPreviewRequestBuilder == null || mCaptureSession == null) {
            Log.d(TAG, "unlockFocus(): camera not ready (builder=" + mPreviewRequestBuilder + ", session=" + mCaptureSession + ")");
            return;
        }
        if (burst) return;
        mState = STATE_PREVIEW;
        recordStartupRequest(CameraRequestTiming.UNLOCK_APPLIED, null, null, -1);
        if (PhotonCamera.getSettings().selectedMode == CameraMode.PANORAMA
                && panoramaCapture != null) {
            try {
                mPreviewInputRequest = buildPreviewRequest();
                submitVideoRepeating();
            } catch (CameraAccessException | RuntimeException error) {
                Log.e(TAG, "Panorama locked preview could not resume", error);
                cameraEventsListener.onProcessingError(
                        "Panorama preview could not resume: " + error.getMessage());
                cancelPanoramaCapture();
            }
            return;
        }
        if (isSubjectFocusActive()) {
            final CameraCaptureSession session = mCaptureSession;
            final CaptureRequest.Builder builder = mPreviewRequestBuilder;
            subjectWrite("subjectFocus.stillReturn", () -> {
                if (session != mCaptureSession || builder != mPreviewRequestBuilder || !mSubjectFocus.active()) return;
                if (previewAfCanTrigger()) {
                    builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
                    rebuildPreviewBuilderOneShot();
                }
                rebuildPreviewBuilder();
            });
            return;
        }
        if (mTouchFocus != null && mTouchFocus.isTouchFocus) {
            // The preview already carries the tap's regions/mode; do not cancel its lock/watchers.
            rebuildPreviewBuilder();
            return;
        }
        if (previewAfCanTrigger()) {
            mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                    CameraMetadata.CONTROL_AF_TRIGGER_CANCEL);
            rebuildPreviewBuilderOneShot();
        }
        reset3AModes();
        // Restore manual AF_OFF before any AUTO acquisition is considered.
        paramController.setupPreview();
        rebuildPreviewBuilder();
        startPreviewAutoFocus();
    }
    public CaptureRequest.Builder getDebugCaptureRequestBuilder(){
        final CaptureRequest.Builder captureBuilder;
        try {
            captureBuilder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            if (safePreviewWithoutRaw)
                captureBuilder.addTarget(mImageReaderPreview.getSurface());
            else if (mTargetFormat != mPreviewTargetFormat)
                captureBuilder.addTarget(mImageReaderRaw.getSurface());
            else
                captureBuilder.addTarget(mImageReaderPreview.getSurface());
            applyRawlessProviderAutofocus(captureBuilder);
            return captureBuilder;
        } catch (CameraAccessException e) {
            Log.e(TAG, Log.getStackTraceString(e));
        }
        return null;
    }
    private void debugCapture(CaptureRequest.Builder builder){
        try {
            if (null == mCameraDevice) {
                return;
            }
            Camera2ApiAutoFix.applyEnergySaving();
            captures = new ArrayList<>();

            int frameCount = 1;
            cameraEventsListener.onFrameCountSet(frameCount);

            captures.add(builder.build());


            Log.d(TAG, "FrameCount:" + frameCount);

            Log.d(TAG, "CaptureStarted!");

            final long[] baseFrameNumber = {0};
            final int[] maxFrameCount = {frameCount};

            cameraEventsListener.onCaptureStillPictureStarted("CaptureStarted!");
            mMeasuredFrameCnt = 0;
            applyAeMeteringRegions(builder);
            mImageSaver.implementation = new DebugSender(cameraEventsListener);

            cameraEventsListener.onBurstPrepared(null);
            this.CaptureCallback = new CameraCaptureSession.CaptureCallback() {

                @Override
                public void onCaptureStarted(@NonNull CameraCaptureSession session,
                                             @NonNull CaptureRequest request,
                                             long timestamp,
                                             long frameNumber) {

                    if (baseFrameNumber[0] == 0) {
                        baseFrameNumber[0] = frameNumber - 1L;
                        Log.v("BurstCounter", "CaptureStarted with FirstFrameNumber:" + frameNumber);
                    } else {
                        Log.v("BurstCounter", "CaptureStarted:" + frameNumber);
                    }
                    cameraEventsListener.onFrameCaptureStarted(null);
                }

                @Override
                public void onCaptureProgressed(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request,
                                                @NonNull CaptureResult partialResult) {
                    //mCaptureResult = partialResult;
                }

                @Override
                public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                               @NonNull CaptureRequest request,
                                               @NonNull TotalCaptureResult result) {

                    com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.mark("sensor", android.os.SystemClock.elapsedRealtime());
                    int frameCount = (int) (result.getFrameNumber() - baseFrameNumber[0]);
                    Log.v("BurstCounter", "CaptureCompleted! FrameCount:" + frameCount);
                    long frametime = 100;
                    Object time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                    if(time != null) frametime = (long)time;
                    cameraEventsListener.onFrameCaptureCompleted(
                            new TimerFrameCountViewModel.FrameCntTime(frameCount, maxFrameCount[0], frametime));
                    mCaptureResult = result;
                }

                @Override
                public void onCaptureSequenceCompleted(@NonNull CameraCaptureSession session,
                                                       int sequenceId,
                                                       long lastFrameNumber) {

                    int finalFrameCount = (int) (lastFrameNumber - baseFrameNumber[0]);
                    Log.v("BurstCounter", "CaptureSequenceCompleted! FrameCount:" + finalFrameCount);
                    Log.v("BurstCounter", "CaptureSequenceCompleted! LastFrameNumber:" + lastFrameNumber);
                    Log.d(TAG, "SequenceCompleted");
                    Handler seqH = mBackgroundHandler;
                    if (seqH == null) return;
                    seqH.postDelayed(() -> {
                        if (!BoundedWait.until(() -> mImageSaver.implementation.IMAGE_BUFFER.size()
                                <= PhotonCamera.getSettings().frameCount / 2, 5000L)) {
                            Log.w(TAG, "Burst buffer did not drain within 5s; continuing");
                        }
                        cameraEventsListener.onCaptureSequenceCompleted(null);
                    }, 100);
                    mMeasuredFrameCnt = finalFrameCount;
                    burst = false;
                    //Surface texture related
                    activity.runOnUiThread(() -> UpdateCameraCharacteristics(physicalID));
                    if (!isDualSession)
                        unlockFocus();
                    else
                        createCameraPreviewSession(false);
                    taskResults.removeIf(Future::isDone); //remove already completed results
                    Future<?> result = processExecutor.submit(() -> mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, mCaptureRequest, new ArrayList<>(BurstShakiness), cameraRotation, mExposures));
                    taskResults.add(result);
                }
            };
            burst = true;
            Camera2ApiAutoFix.ApplyBurst();
            if (isDualSession || safePreviewWithoutRaw)
                createCameraPreviewSession(true);
            else {
                mCaptureSession.captureBurst(captures, CaptureCallback, mBackgroundHandler);
            }

        } catch (CameraAccessException e) {
            Log.e(TAG, Log.getStackTraceString(e));
        }
    }

    public void runDebug(CaptureRequest.Builder builder){
        activity.runOnUiThread(() -> debugCapture(builder));
    }

    public boolean isZslMode() {
        return !safePreviewWithoutRaw
                && PhotonCamera.getSettings().selectedMode == CameraMode.MOTION
                && !IsoExpoSelector.HDR
                && !isDualSession;
    }

    private void addStillCaptureTargets(CaptureRequest.Builder builder, double frametime,
                                        CameraMode selectedMode) {
        if (safePreviewWithoutRaw) {
            if (mImageReaderPreview == null
                    || (mImageReaderPreview.getImageFormat() != ImageFormat.JPEG
                    && mImageReaderPreview.getImageFormat() != ImageFormat.YUV_420_888)) {
                throw new IllegalStateException("RAW-less recovery capture output is not JPEG/YUV");
            }
            builder.addTarget(mImageReaderPreview.getSurface());
            return;
        }
        if (isDualSession) {
            if (mTargetFormat != mPreviewTargetFormat)
                builder.addTarget(mImageReaderRaw.getSurface());
            else
                builder.addTarget(mImageReaderPreview.getSurface());
            return;
        }
        builder.addTarget(mImageReaderRaw.getSurface());
        if (frametime > 0.06 || selectedMode == CameraMode.RAWVIDEO
                || selectedMode == CameraMode.UNLIMITED || !IsoExpoSelector.HDR) {
            builder.addTarget(surface);
        }
    }

    /**
     * Round 3 (ZSL): pack a shutter-copied burst frame immediately, so the
     * copy loop's native peak drops from 8x24 MB to ~8x15.7 MB and ApplyHdrX
     * finds nothing left to pack. Fail-safe: HdrxProcessor's loop still
     * handles leftovers, and a failed pack keeps the 16-bit buffer. Only
     * called when the burst holds >1 frame (single frames keep the 16-bit
     * contract; the HdrxProcessor guard covers freak null-collapses).
     */
    private void packZslBurstFrame(ImageFrame frame) {
        int whiteLevel = 0;
        try {
            if (mCameraCharacteristics != null) {
                Integer wl = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
                if (wl != null) whiteLevel = wl;
            }
        } catch (Exception ignored) {
        }
        ImageFrame.packBurstAtArrival(frame, whiteLevel, PhotonCamera.DEBUG);
    }

    private void triggerZslCapture() {
        if (mZslCapturing || processingHoldsCamera()) {
            Log.w(TAG, "ZSL: capture already in progress, ignoring");
            return;
        }
        mZslCapturing = true;
        burst = false;

        int frameCount = FrameNumberSelector.getFrames();
        cameraRotation = PhotonCamera.getGravity().getCameraRotation(mSensorOrientation);
        BurstShakiness = new ArrayList<>();
        mExposures = new HashMap<>();

        // Drain raw Image objects from the ring buffer (no copy yet)
        List<Image> rawImages;
        synchronized (mZslBufferLock) {
            rawImages = new ArrayList<>(mZslRingBuffer);
            mZslRingBuffer.clear();
        }

        int take = Math.min(rawImages.size(), frameCount);
        int skip = rawImages.size() - take;
        for (int i = 0; i < skip; i++) {
            rawImages.get(i).close();
        }

        // Populate exposures map from preview capture result — all ZSL frames share preview exposure
        double previewExpTime = 1.0;
        double previewISO = 100.0;
        long exposureTimeNs = 0;
        if (mPreviewCaptureResult != null) {
            Long expTimeNs = mPreviewCaptureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer isoVal = mPreviewCaptureResult.get(CaptureResult.SENSOR_SENSITIVITY);
            if (expTimeNs != null) {
                exposureTimeNs = expTimeNs;
                previewExpTime = expTimeNs / 1_000_000_000.0;
            }
            if (isoVal != null) previewISO = isoVal.doubleValue();
        }
        final double exposureVal = previewExpTime * previewISO;
        boolean doZoomCrop = zoomController.isZoomed();
        // Copy selected Images to ImageFrames only now (on shutter press)
        List<ImageFrame> selected = new ArrayList<>();
        for (int i = skip; i < rawImages.size(); i++) {
            Image img = rawImages.get(i);
            int rowStride = img.getPlanes()[0].getRowStride();
            int pixelStride = img.getPlanes()[0].getPixelStride();
            int width = (img.getFormat() == ImageFormat.RAW10)
                    ? img.getWidth()
                    : (pixelStride > 0 ? rowStride / pixelStride : img.getWidth());
            int height = img.getHeight();
            int bufCapacity = img.getPlanes()[0].getBuffer().capacity();
            int offset = 0;

            // Digital zoom crop (crops both JPEG and RAW/DNG on the ZSL path).
            ImageFrame frame;
            if (doZoomCrop) {
                int logicalW = img.getWidth();
                int logicalH = img.getHeight();
                frame = ImageFrame.fromCrop(
                        img.getPlanes()[0].getBuffer(), img.getFormat(),
                        logicalW, logicalH, rowStride, pixelStride,
                        zoomController.computeCropRegion(logicalW, logicalH),
                        PhotonCamera.getSettings().binning);
                if (frame == null) { img.close(); continue; }
                frame.timestamp = img.getTimestamp();
                img.close();
                mExposures.put(frame.timestamp, exposureVal);
                if (take > 1) packZslBurstFrame(frame);
                selected.add(frame);
                continue;
            }

            if (PhotonCamera.getSettings().aspect169 && width > height) {
                height = width * 9 / 16;
                int offsetH = (img.getHeight() - height) / 2;
                offsetH -= offsetH % 2;
                offset = rowStride * offsetH;
                bufCapacity = rowStride * height;
            }
            boolean doBinning2 = PhotonCamera.getSettings().binning;
            synchronized (com.particlesdevs.photoncamera.util.Allocator.class) {
                Allocator.binning = doBinning2;
                frame = new ImageFrame(img.getPlanes()[0].getBuffer(), img.getFormat(), width, rowStride, offset, bufCapacity);
            }
            frame.timestamp = img.getTimestamp();
            frame.width = width;
            frame.height = height;
            if(doBinning2) {
                frame.width/= 2;
                frame.height/= 2;
            }
            img.close();
            mExposures.put(frame.timestamp, exposureVal);
            if (take > 1) packZslBurstFrame(frame);
            selected.add(frame);
        }
        int actualCount = selected.size();
        if (PhotonCamera.DEBUG) {
            int packedCount = 0;
            for (ImageFrame f : selected) {
                if (f != null && f.packedBits > 0) packedCount++;
            }
            Log.d(TAG, "ZSL arrival pack: " + packedCount + "/" + actualCount);
        }

        final ImageSaver saver = new ImageSaver(cameraEventsListener);
        mImageSaver = saver;
        saver.keepOwnFrames();
        saver.addPreparedRawFrames(selected);
        saver.setImageFormat(CaptureController.RAW_FORMAT);

        mCaptureResult = mPreviewCaptureResult;
        mMeasuredFrameCnt = actualCount;

        cameraEventsListener.onFrameCountSet(actualCount);
        cameraEventsListener.onCaptureStillPictureStarted("ZSLCaptureStarted!");
        cameraEventsListener.onBurstPrepared(null);
        final double frametime = ExposureIndex.time2sec(IsoExpoSelector.GenerateExpoPair(-1, this).exposure);
        for (int i = 0; i < actualCount; i++) {
            cameraEventsListener.onFrameCaptureStarted(null);
            cameraEventsListener.onFrameCaptureCompleted(
                    new TimerFrameCountViewModel.FrameCntTime(i, actualCount, frametime));
        }
        cameraEventsListener.onCaptureSequenceCompleted(null);

        long[] frameTimestamps = new long[actualCount];
        for (int i = 0; i < actualCount; i++) {
            frameTimestamps[i] = selected.get(i).timestamp;
        }
        PhotonCamera.getGyro().buildZslBurstShakiness(frameTimestamps, exposureTimeNs, BurstShakiness);

        // Populate fullpairs the same way setExpo() does for a normal burst
        ArrayList<IsoExpoSelector.ExpoPair> pairs = new ArrayList<>();
        for (int i = 0; i < actualCount; i++) {
            pairs.add(IsoExpoSelector.GenerateExpoPair(i, this));
        }
        saver.setShotSettings(ShotSettings.capture().withFrames(pairs));

        final int capturedCount = actualCount;
        final CameraCharacteristics shotCharacteristics = mCameraCharacteristics;
        final CaptureResult shotResult = mPreviewCaptureResult;
        final CaptureRequest shotRequest = mPreviewCaptureRequest;
        final ArrayList<GyroBurst> shotShakiness = new ArrayList<>(BurstShakiness);
        final HashMap<Long, Double> shotExposures = mExposures;
        final int shotRotation = cameraRotation;
        PhotonCamera.getGyro().CompleteSequence();
        Handler unlockH = mBackgroundHandler;
        if (unlockH != null) unlockH.post(this::unlockFocus);
        saveStill(() -> {
            try {
                if (capturedCount == 0) {
                    Log.w(TAG, "ZSL ring buffer was empty, no frames to process");
                    cameraEventsListener.onProcessingFinished("ZSL buffer empty");
                    return;
                }
                saver.runRaw(shotCharacteristics, shotResult, shotRequest,
                        shotShakiness, shotRotation, shotExposures);
            } catch (Exception e) {
                Log.e(TAG, "ZSL runRaw: " + Log.getStackTraceString(e));
                cameraEventsListener.onProcessingError(e.getLocalizedMessage());
            } finally {
                mZslCapturing = false;
            }
        });
    }

    /** Night + Experimental: hold one lens position for the whole burst instead of inheriting a hunting AF. */
    private void applyNightFocusLock(CaptureRequest.Builder b, float previewDist, Object afMode) {
        if (!com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.experimental()) return;
        try {
            Float hyp = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE);
            Integer cal = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION);
            Float min = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            float hd = com.particlesdevs.photoncamera.processing.parameters.NightFocusPolicy.hyperfocal(hyp, cal, min);
            boolean touch = mTouchFocus != null && mTouchFocus.isTouchFocus;
            boolean manual = paramController.FOCUS != -1.0f
                    || Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_OFF).equals(afMode);
            Integer st = mPreviewAfState;
            com.particlesdevs.photoncamera.processing.parameters.NightFocusPolicy.Decision d =
                    com.particlesdevs.photoncamera.processing.parameters.NightFocusPolicy.decide(
                            st, previewDist, hd, touch, manual);
            Log.i(TAG, "NightFocus afState=" + st + " previewDist=" + previewDist
                    + " chosenDist=" + d.distance + " reason=" + d.reason
                    + " waitMs=" + (mCaptureTimer == 0 ? -1 : SystemClock.elapsedRealtime() - mCaptureTimer)
                    + " hyperfocal=" + hyp + " calibration=" + cal);
            if (!d.lock) return;
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, d.distance);
        } catch (RuntimeException e) {
            Log.w(TAG, "NightFocus lock skipped", e);
        }
    }

    private void captureStillPicture() {
        captureStillPicture(null);
    }

    private void captureStillPicture(@Nullable Still3aContext trace) {
        synchronized (mVideoLock) {
            captureStillPictureOwned(trace);
        }
    }

    private CameraActivity externalCaptureActivity() {
        if (activity instanceof CameraActivity cameraActivity
                && cameraActivity.isExternalImageCaptureRequest()) {
            return cameraActivity;
        }
        return null;
    }

    private boolean prepareExternalStillSaver(ImageSaver saver, CameraActivity externalActivity) {
        if (externalActivity == null) return true;
        Path externalBase = externalActivity.beginExternalStillCapture();
        if (externalBase == null) return false;
        saver.prepareExternalStill(externalBase);
        return true;
    }

    private void captureStillPictureOwned(
            @Nullable Still3aContext trace) {
        final long intervalTicket = intervalShot;
        final boolean panoramaShot = intervalTicket != 0 && intervalMode == CameraMode.PANORAMA;
        if (intervalCapture.anotherProcessOwner() || (intervalCapture.busy() && intervalTicket == 0)) {
            Log.w(TAG, "Still submission rejected while another interval owner retires");
            cameraEventsListener.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_busy));
            return;
        }
        if (intervalTicket != 0 && intervalSaver != null) return;
        if (isHiResPhoto()) {
            if (hiResSensorBusy()) {
                queueHiResTap();
                return;
            }
            if (mImageReaderHiRes == null || !hiResWanted() || !captureHiResStill()) {
                cameraEventsListener.onProcessingError(ultraHdrWanted()
                        ? "Ultra HDR capture is unavailable on this route"
                        : "Maximum-resolution capture is unavailable on this route");
            } else {
                cameraEventsListener.onShutterFree();
            }
            return;
        }
        final boolean safeProviderCapture = safePreviewWithoutRaw;
        ImageReader requiredReader = safeProviderCapture ? mImageReaderPreview : mImageReaderRaw;
        if (mPreviewRequestBuilder == null || mCaptureSession == null || requiredReader == null) {
            Log.w(TAG, "Still submission has no current "
                    + (safeProviderCapture ? "preview" : "RAW") + " input");
            if (intervalTicket != 0) finishIntervalShot(intervalTicket, false);
            return;
        }
        if (safeProviderCapture && intervalTicket != 0) {
            Log.w(TAG, "Interval capture requires the RAW provider path");
            finishIntervalShot(intervalTicket, false);
            cameraEventsListener.onProcessingError(
                    PhotonCamera.getStringStatic(R.string.raw_capture_failed));
            return;
        }
        final RawCaptureOwner shotRawOwner = !safeProviderCapture
                && PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO
                ? mRawCaptureOwner : null;
        if (!safeProviderCapture
                && PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO
                && (shotRawOwner == null || shotRawOwner.state() != RawCaptureOwner.State.ARMED)) {
            Log.w(TAG, "RAW submission no longer owns an armed capture");
            return;
        }
        if (shotRawOwner != null) {
            synchronized (mVideoLock) {
                if (mRawStartOwnership != null && mRawStartOwnership.owner == shotRawOwner)
                    mRawStartOwnership = null;
            }
        }
        if (activeNightSaver != null && activeNightSaver.hasPendingNightCapture()) {
            Log.w(TAG, "Night burst is still capturing/processing; duplicate still request ignored");
            return;
        }
        ManualPhotoCaptureLog submissionLog = null;
        ImageSaver nightSubmissionSaver = null;
        try {
            if (null == mCameraDevice) {
                if (intervalTicket != 0) finishIntervalShot(intervalTicket, false);
                return;
            }
            SensorConfigInjector.applyToSensor(getTunablePhysicalId(), this);
            if (isZslMode()) {
                if (intervalTicket != 0) {
                    finishIntervalShot(intervalTicket, false);
                    return;
                }
                triggerZslCapture();
                return;
            }
            // This is the CaptureRequest.Builder that we use to take a picture.
            final CaptureRequest.Builder captureBuilder;
            if(PhotonCamera.getSettings().selectedMode.equals(CameraMode.RAWVIDEO)) {
                captureBuilder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                captureBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, getSelectedFpsRange());
            } else {
                captureBuilder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                captureBuilder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY);
                if (PhotonCamera.getSettings().selectedMode.equals(CameraMode.NIGHT)) {
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.captureGyroRms =
                            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.gyroRmsDps();
                    if (com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.stillStabilizationOff())
                        captureBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF);
                }
            }
            float focus = mFocus;
            double frametime = ExposureIndex.time2sec(IsoExpoSelector.GenerateExpoPair(-1, this).exposure);
            //this.mCaptureSession.stopRepeating();
            addStillCaptureTargets(captureBuilder, frametime,
                    PhotonCamera.getSettings().selectedMode);
            Camera2ApiAutoFix.applyEnergySaving();
            cameraRotation = PhotonCamera.getGravity().getCameraRotation(mSensorOrientation);

            //captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
            //setCaptureAEMode(captureBuilder);
            if (mFlashed) captureBuilder.set(FLASH_MODE, FLASH_MODE_TORCH);
            Log.d(TAG, "Focus:" + focus);
            captureBuilder.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_CANCEL);

            applyOisMode(captureBuilder, true);

            if (paramController != null && paramController.WB != 0) {
                int wbVal = paramController.WB;
                if (wbVal >= 2000) {
                    RggbChannelVector gains;
                    ColorSpaceTransform transform;

                    if (paramController.isSpotWb && paramController.spotGains != null) {
                        gains = paramController.spotGains;
                        transform = (paramController.spotTransform != null)
                                ? paramController.spotTransform
                                : ColorTemperatureConverter.createColorTransform(wbVal, mCameraCharacteristics);

                        Log.d("WB_RESULT_DEBUG", "captureStillPicture Spot WB Set: Kelvin=" + wbVal
                                + " | Tint=" + paramController.spotTintStr
                                + " | Measured Gains=" + gains
                                + " | Transform=" + transform);
                    } else {
                        gains = ColorTemperatureConverter.kelvinToRggb(wbVal, mCameraCharacteristics);
                        transform = ColorTemperatureConverter.createColorTransform(wbVal, mCameraCharacteristics);

                        Log.d("WB_RESULT_DEBUG", "captureStillPicture Manual WB Set: Kelvin=" + wbVal
                                + " | Gains=" + gains
                                + " | Transform=" + transform);
                    }

                    captureBuilder.set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_OFF);
                    captureBuilder.set(CaptureRequest.COLOR_CORRECTION_MODE, CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX);
                    captureBuilder.set(CaptureRequest.COLOR_CORRECTION_GAINS, gains);
                    if (transform != null) {
                        captureBuilder.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, transform);
                    }
                }
            }

            Log.d(TAG, "CaptureBuilderStarted!");
            //setAutoFlash(captureBuilder);
            //int rotation = Interface.getGravity().getCameraRotation();//activity.getWindowManager().getDefaultDisplay().getRotation();
            captureBuilder.set(CaptureRequest.JPEG_ORIENTATION, PhotonCamera.getGravity().getCameraRotation(mSensorOrientation));
            applyZoom(captureBuilder, false);
            if (isSubjectFocusActive() || (mTouchFocus != null && mTouchFocus.isTouchFocus)) {
                captureBuilder.set(CaptureRequest.CONTROL_AE_REGIONS, mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AE_REGIONS));
                captureBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS));
                MeteringRectangle[] awbRegions = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AWB_REGIONS);
                if (awbRegions != null) captureBuilder.set(CaptureRequest.CONTROL_AWB_REGIONS, awbRegions);
            } else {
                applyAeMeteringRegions(captureBuilder);
                if (mPreviewMeteringAF != null && (FocusSettings.divisor(PreferenceKeys.getAfRegionPolicy()) > 0 || mFaceAfActive)) {
                    captureBuilder.set(CONTROL_AF_REGIONS, mPreviewMeteringAF);
                    meterArea(captureBuilder, mPreviewMeteringAF);
                }
            }
            VendorTagUtils.builderSessionApply(captureBuilder, true, useMaximumResolutionKey, physicalID);
            applyIszIfActive(captureBuilder, physicalID);
            try {
                captureBuilder.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE_ON);
            } catch (Exception e) {
                Log.d(TAG, "Failed to set LENS_SHADING_MAP_MODE_ON:" + Log.getStackTraceString(e));
            }

            captures = new ArrayList<>();
            BurstShakiness = new ArrayList<>();
            mExposures = new HashMap<>();
            SaverImplementation.IMAGE_BUFFER.clear();

            int frameCount = panoramaShot ? FrameNumberSelector.getFrames()
                    : safeProviderCapture ? 1 : FrameNumberSelector.getFrames();
            if (intervalTicket != 0 && (frameCount < 1 || frameCount > 32))
                throw new IllegalStateException("Interval capture requires 1..32 RAW frames");
            if (safeProviderCapture && !panoramaShot
                    && (PreferenceKeys.getFixedStillFrames() > 1 || IsoExpoSelector.HDR)) {
                Log.w(TAG, "RAW-less provider recovery: FRAMES/EV bracket ignored, single JPEG");
                showToast("RAW-less camera recovery: single JPEG, frames and bracketing unavailable");
            }
            //if (frameCount == 1) frameCount++;
            cameraEventsListener.onFrameCountSet(frameCount);
            Log.d(TAG, "HDRFact1:" + paramController.isManualMode() + " HDRFact2:" + PhotonCamera.getSettings().alignAlgorithm);
            //IsoExpoSelector.HDR = (!manualParamModel.isManualMode()) && (PhotonCamera.getSettings().alignAlgorithm == 0);
            //IsoExpoSelector.HDR = (PhotonCamera.getSettings().alignAlgorithm == 1);
            Log.d(TAG, "HDR:" + IsoExpoSelector.HDR);
            Object mode = mPreviewRequestBuilder.get(CONTROL_AF_MODE);
            if (panoramaShot) {
                captureBuilder.set(CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_OFF);
                captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER,
                        CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
                Float focusDistance = panoramaLockedFocusDistance;
                if (focusDistance != null)
                    captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDistance);
            } else if(mode != null && (int) mode != CaptureRequest.CONTROL_AF_MODE_AUTO
                    || PreferenceKeys.getAfMode() == CaptureRequest.CONTROL_AF_MODE_AUTO
                    && !PhotonCamera.getSettings().selectedMode.equals(CameraMode.RAWVIDEO)) {
                captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
                captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE);
            }
            //captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_EDOF);
            //if ((!(focus == 0.0 && Build.BRAND.equalsIgnoreCase("samsung")))) {
                MeteringRectangle rectaf = new MeteringRectangle(0, 0, 0, 0, 0);
                //captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CONTROL_AF_MODE_OFF);
                //captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_CANCEL);
                //captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus);
                /*if(!mTouchFocus.isTouchFocus)
                    captureBuilder.set(CaptureRequest.CONTROL_AF_REGIONS, new MeteringRectangle[]{rectaf});
                else {
                    captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
                    captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL);
                    //captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, mFocus);
                }
                if (paramController.FOCUS != -1){
                    captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
                    captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, paramController.FOCUS);
                }*/
            //}
            /*
            if(!isDualSession){
                captureBuilder.set(CaptureRequest.CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_IDLE);
                captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
                captureBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus);
            }*/



            /*mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
            if (focus != 0.0)
                mPreviewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus);
            rebuildPreviewBuilder();*/

            IsoExpoSelector.useTripod = PhotonCamera.getGyro().getTripod();
            final boolean handheldNight = !safeProviderCapture && handheldNightEligible(
                    PhotonCamera.getSettings().selectedMode, frameCount, IsoExpoSelector.useTripod,
                    mImageReaderRaw.getImageFormat(), PhotonCamera.getSettings().QuadBayer,
                    PhotonCamera.getSettings().binning, paramController.SHUTTER, paramController.ISO,
                    mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING));
            final com.particlesdevs.photoncamera.processing.parameters.NightStackPolicy nightPolicy;
            try {
                if (handheldNight && frameCount > com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.HARD_FRAME_LIMIT) {
                    throw new IllegalArgumentException("Handheld Night supports at most "
                            + com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.HARD_FRAME_LIMIT + " frames");
                }
                nightPolicy = com.particlesdevs.photoncamera.processing.parameters.NightStackPolicy.snapshot(
                        handheldNight, PhotonCamera.getSettings().aspect169,
                        handheldNight ? PreferenceKeys.getPref(PreferenceKeys.Key.KEY_NIGHT_RETAINED_AREA) : null);
                if (handheldNight) {
                    captureBuilder.setTag(nightPolicy);
                    com.particlesdevs.photoncamera.processing.ml.AiDenoise.prewarm();
                }
            } catch (IllegalArgumentException | ClassCastException e) {
                Log.e(TAG, "Night capture settings rejected", e);
                burst = false;
                cameraEventsListener.onProcessingError(e.getMessage());
                cameraEventsListener.onCaptureSequenceCompleted(null);
                if (intervalTicket != 0) finishIntervalShot(intervalTicket, false);
                return;
            }
            if (PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO
                    || panoramaShot
                    || PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT) {
                try {
                    com.particlesdevs.photoncamera.manual.FocusDistance.applyToStill(captureBuilder,
                            paramController.FOCUS, mCameraCharacteristics.get(
                                    CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE),
                            Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_OFF).equals(mode));
                } catch (IllegalArgumentException e) {
                    Log.e(TAG, "Still focus rejected", e);
                    burst = false;
                    cameraEventsListener.onProcessingError(e.getMessage());
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                    if (intervalTicket != 0) finishIntervalShot(intervalTicket, false);
                    return;
                }
            }
            if (handheldNight || PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT)
                applyNightFocusLock(captureBuilder, focus, mode);
            if (frameCount == -1) {
                for (int i = 0; i < 1; i++) {
                    if(!PhotonCamera.getSettings().selectedMode.equals(CameraMode.RAWVIDEO))
                        IsoExpoSelector.setExpo(captureBuilder, i, this);
                    else {
                        captureBuilder.set(CaptureRequest.CONTROL_AF_MODE, mPreviewAFMode);
                        captureBuilder.set(CaptureRequest.CONTROL_AE_MODE, mPreviewAEMode);
                    }
                    applyRawlessProviderAutofocus(captureBuilder);
                    captures.add(captureBuilder.build());
                }
            } else {
                long[] times = new long[frameCount];
                for (int i = 0; i < frameCount; i++) {
                    IsoExpoSelector.setExpo(captureBuilder, i, this);
                    if (panoramaShot) {
                        captureBuilder.set(CaptureRequest.CONTROL_AE_LOCK, true);
                        captureBuilder.set(CaptureRequest.CONTROL_AWB_LOCK, true);
                        if (panoramaLockedExposureNs != null && panoramaLockedIso != null) {
                            captureBuilder.set(CaptureRequest.CONTROL_AE_MODE,
                                    CaptureRequest.CONTROL_AE_MODE_OFF);
                            captureBuilder.set(CaptureRequest.SENSOR_EXPOSURE_TIME,
                                    panoramaLockedExposureNs);
                            captureBuilder.set(CaptureRequest.SENSOR_SENSITIVITY,
                                    panoramaLockedIso);
                        }
                    }
                    times[i] = IsoExpoSelector.lastSelectedExposure;
                    applyRawlessProviderAutofocus(captureBuilder);
                    captures.add(captureBuilder.build());
                    mCaptureRequest = captureBuilder.build();
                }
                PhotonCamera.getGyro().PrepareGyroBurst(times, BurstShakiness);
            }

            //img
            Log.d(TAG, "FrameCount:" + frameCount);
            int intervalSaveMode = panoramaShot ? ImageFormatConfig.SAVE_JPEG
                    : ImageFormatConfig.resolve(PhotonCamera.getSettings().rawSaver,
                    PhotonCamera.getSettings().isHeicSave());
            TimelapseCaptureSession privateNightTimelapse =
                    timelapseCapture != null && timelapseCapture.spec().nightSky()
                            ? timelapseCapture : null;
            final StillCaptureCompletion intervalCompletion = intervalTicket == 0 ? null
                    : new StillCaptureCompletion(cameraEventsListener,
                    ImageFormatConfig.savesRaw(intervalSaveMode),
                    ImageFormatConfig.isRawOnly(intervalSaveMode)
                            ? null : ImageFormatConfig.stillExtension(intervalSaveMode),
                    !panoramaShot && privateNightTimelapse == null,
                    saved -> finishIntervalShot(intervalTicket, saved));
            final ImageSaver shotSaver = new ImageSaver(intervalCompletion == null
                    ? cameraEventsListener : intervalCompletion);
            CameraActivity externalActivity = externalCaptureActivity();
            if (externalActivity != null && (intervalTicket != 0 || shotRawOwner != null)) {
                externalActivity.cancelExternalStillCapture();
                return;
            }
            if (!prepareExternalStillSaver(shotSaver, externalActivity)) return;
            if (intervalTicket != 0) {
                intervalSaver = shotSaver;
                intervalCompletionObserver = intervalCompletion;
                if (panoramaShot) {
                    PanoramaCaptureSession panorama = panoramaCapture;
                    if (panorama == null)
                        throw new IllegalStateException("Panorama session retired before capture");
                    shotSaver.forceRenderedJpegStill();
                    shotSaver.prepareIntervalCapture(nextPanoramaFrameOutput(panorama));
                } else if (privateNightTimelapse != null) {
                    shotSaver.prepareIntervalCapture(
                            privateNightTimelapse.nextPrivateFrameBase());
                } else {
                    shotSaver.prepareIntervalCapture();
                }
            }
            shotSaver.setNightPolicy(nightPolicy);
            shotSaver.setFrameCount(frameCount);
            final boolean ordinaryStill = intervalTicket == 0 && !handheldNight && shotRawOwner == null
                    && PhotonCamera.getSettings().selectedMode != CameraMode.UNLIMITED
                    && PhotonCamera.getSettings().selectedMode != CameraMode.RAWVIDEO;
            if (ordinaryStill) shotSaver.keepOwnFrames();
            if (shotRawOwner == null)
                shotSaver.setShotSettings(ShotSettings.capture());
            if (shotRawOwner != null) {
                shotSaver.prepareContinuous(CameraMode.RAWVIDEO);
                shotSaver.setContinuousFailureHandler(error -> failRawCapture(shotRawOwner, error));
                if (!shotRawOwner.bind(mImageReaderRaw, shotSaver::processEnd)) return;
            }
            mImageSaver = shotSaver;
            if (handheldNight) {
                activeNightSaver = mImageSaver;
                nightSubmissionSaver = mImageSaver;
            }
//            final int[] burstcount = {0, 0, frameCount};
            /*if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                mImageReaderRaw.discardFreeBuffers();
            }*/
            Log.d(TAG, "CaptureStarted!");

            final long[] baseFrameNumber = {0};
            // EV bracket: develop with the metered (first) frame's metadata, not the last ladder step.
            final boolean[] meteredResultKept = {false};
            final int[] maxFrameCount = {frameCount};
            submissionLog = ManualPhotoCaptureLog.create(
                    PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO,
                    paramController.SHUTTER, paramController.ISO, paramController.FOCUS);
            final ManualPhotoCaptureLog manualLog = submissionLog;
            final CameraDevice shotDevice = mCameraDevice;
            final int shotOpenToken = openToken.get();
            final Handler shotHandler = mBackgroundHandler;
            final List<CaptureRequest> shotRequests = new ArrayList<>(captures);
            final Still3aSubmission still3aSubmission =
                    trace != null && trace.originSession == mCaptureSession
                            ? new Still3aSubmission(trace, mCaptureSession, shotRequests.get(0))
                            : null;
            final CameraCharacteristics shotCharacteristics = mCameraCharacteristics;
            final CaptureRequest shotRequest = shotRequests.get(0);
            final ArrayList<GyroBurst> shotShakiness = BurstShakiness;
            final HashMap<Long, Double> shotExposures = mExposures;
            final int shotRotation = cameraRotation;
            final SafePreviewCapture recoveryCapture = safeProviderCapture
                    ? armSafePreviewCapture(shotSaver, mImageReaderPreview.getImageFormat(),
                            shotDevice, shotOpenToken) : null;
            if (recoveryCapture != null) {
                if (recoveryCapture.format != ImageFormat.JPEG
                        && recoveryCapture.format != ImageFormat.YUV_420_888) {
                    abandonSafePreviewCapture(recoveryCapture);
                    throw new IllegalStateException("Unsupported RAW-less capture format: "
                            + recoveryCapture.format);
                }
            }

            cameraEventsListener.onCaptureStillPictureStarted("CaptureStarted!");
            mMeasuredFrameCnt = safeProviderCapture ? 1 : 0;

            cameraEventsListener.onBurstPrepared(null);
            this.CaptureCallback = new StillCaptureCallback() {
                private TotalCaptureResult lastNightResult;
                private TotalCaptureResult lastIntervalResult;
                private volatile boolean nightFailed;

                private boolean ownsRawCapture(CameraCaptureSession session, CaptureRequest request) {
                    return shotRawOwner != null && mRawCaptureOwner == shotRawOwner && onUnlimited
                            && isCameraResumed && !mSubjectClosing && CaptureCallback == this
                            && mImageSaver == shotSaver && mCameraDevice == shotDevice
                            && openToken.get() == shotOpenToken && session == mCaptureSession
                            && shotRequests.contains(request);
                }

                private boolean ownsNightCapture() {
                    return handheldNight && !nightFailed && CaptureCallback == this
                            && mImageSaver == shotSaver && activeNightSaver == shotSaver
                            && mCameraDevice == shotDevice && openToken.get() == shotOpenToken;
                }

                private boolean ownsNightCapture(CameraCaptureSession session) {
                    return ownsNightCapture() && session == mCaptureSession
                            && session.getDevice() == shotDevice;
                }

                private boolean ownsIntervalCapture(CameraCaptureSession session) {
                    return intervalTicket != 0 && intervalShot == intervalTicket
                            && CaptureCallback == this && mImageSaver == shotSaver
                            && mCameraDevice == shotDevice && openToken.get() == shotOpenToken
                            && isCameraResumed && !mSubjectClosing && session == mCaptureSession
                            && session.getDevice() == shotDevice;
                }

                private void failNightCapture(String reason) {
                    if (intervalTicket != 0) {
                        failIntervalCapture(intervalTicket, shotSaver, reason);
                        return;
                    }
                    if (!ownsNightCapture()) return;
                    nightFailed = true;
                    shotSaver.abortNightCapture();
                    burst = false;
                    Log.e(TAG, reason);
                    cameraEventsListener.onProcessingError(reason);
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                    unlockFocus();
                }

                private boolean ownsManualCapture() {
                    return manualLog != null && CaptureCallback == this
                            && mCameraDevice == shotDevice && openToken.get() == shotOpenToken;
                }

                private boolean ownsManualCapture(CameraCaptureSession session) {
                    return ownsManualCapture() && session == mCaptureSession
                            && session.getDevice() == shotDevice;
                }

                private void completeStill3aTrace(String event, int observedSequence,
                                                  CameraCaptureSession eventSession) {
                    if (still3aSubmission == null || still3aSubmission.terminal
                            || still3aSubmission.session != eventSession
                            || still3aSubmission.sequence < 0
                            || still3aSubmission.sequence != observedSequence) return;
                    if (recordStill3a(event, still3aSubmission.context,
                            still3aSubmission.session, still3aSubmission.request,
                            still3aSubmission.sequence, observedSequence, false)) {
                        still3aSubmission.terminal = true;
                    }
                }

                @Override
                void submissionFailed(Exception failure, boolean configuration) {
                    if (recoveryCapture != null) {
                        abandonSafePreviewCapture(recoveryCapture);
                    }
                    if (intervalTicket != 0) {
                        failIntervalCapture(intervalTicket, shotSaver, "Interval submission failed");
                        return;
                    }
                    if (shotRawOwner != null) {
                        failRawCapture(shotRawOwner, failure);
                        return;
                    }
                    if (handheldNight) {
                        failNightCapture("Night " + (configuration ? "configuration" : "submission")
                                + " failed: " + (failure == null ? "UNKNOWN" : failure.getMessage()));
                    }
                    if (!ownsManualCapture()) return;
                    manualLog.submissionFailed(failure instanceof CameraAccessException
                            ? ((CameraAccessException) failure).getReason() : null, configuration);
                }

                @Override
                public void onCaptureStarted(@NonNull CameraCaptureSession session,
                                             @NonNull CaptureRequest request,
                                             long timestamp,
                                             long frameNumber) {

                    if (shotRawOwner != null && !ownsRawCapture(session, request)) return;
                    if (handheldNight && (!ownsNightCapture(session) || !shotRequests.contains(request))) return;
                    if (intervalTicket != 0 && (!ownsIntervalCapture(session) || !shotRequests.contains(request))) return;
                    if (ordinaryStill) shotSaver.expectFrame(timestamp);
                    if (intervalTicket != 0) {
                        try {
                            shotSaver.intervalCaptureStarted(timestamp);
                        } catch (IllegalArgumentException | IllegalStateException error) {
                            failIntervalCapture(intervalTicket, shotSaver, "Interval RAW timestamp rejected");
                            return;
                        }
                    }
                    if (baseFrameNumber[0] == 0) {
                        baseFrameNumber[0] = frameNumber;
                        if (maxFrameCount[0] != -1) PhotonCamera.getGyro().CaptureGyroBurst();
                        Log.v("BurstCounter", "CaptureStarted with FirstFrameNumber:" + frameNumber);
                    } else {
                        Log.v("BurstCounter", "CaptureStarted:" + frameNumber);
                    }
                    cameraEventsListener.onFrameCaptureStarted(null);
                    //if (maxFrameCount[0] != -1) PhotonCamera.getGyro().CaptureGyroBurst();
                }

                @Override
                public void onCaptureProgressed(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request,
                                                @NonNull CaptureResult partialResult) {
                    if (shotRawOwner != null && !ownsRawCapture(session, request)) return;
                    if (handheldNight && (!ownsNightCapture(session) || !shotRequests.contains(request))) return;
                    if (intervalTicket != 0 && (!ownsIntervalCapture(session) || !shotRequests.contains(request))) return;
                    int frameCount = (int) (partialResult.getFrameNumber() - baseFrameNumber[0]);
                    Log.v("BurstCounter", "CaptureProgressed! FrameCount:" + frameCount);
                    if (mCaptureResult == null) {
                        mCaptureResult = partialResult;
                    }
                }

                @Override
                public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                               @NonNull CaptureRequest request,
                                               @NonNull TotalCaptureResult result) {

                    if (shotRawOwner != null && !ownsRawCapture(session, request)) return;
                    if (intervalTicket != 0 && (!ownsIntervalCapture(session) || !shotRequests.contains(request))) return;
                    com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.mark("sensor", android.os.SystemClock.elapsedRealtime());
                    if (intervalTicket != 0) lastIntervalResult = result;
                    if (handheldNight) {
                        if (!ownsNightCapture(session) || !shotRequests.contains(request)) return;
                        try {
                            shotSaver.nightCaptureResult(request, result);
                            lastNightResult = result;
                        } catch (IllegalArgumentException | IllegalStateException e) {
                            failNightCapture("Night metadata rejected: " + e.getMessage());
                            return;
                        }
                    }
                    if (ownsManualCapture(session) && shotRequests.contains(request)) {
                        manualLog.completed(request, result);
                    }
                    int frameCount = (int) (result.getFrameNumber() - baseFrameNumber[0]);
                    Log.v("BurstCounter", "CaptureCompleted! FrameCount:" + frameCount);
                    Object time = result.get(CaptureResult.SENSOR_TIMESTAMP);
                    Log.d(TAG, "Timestamp:" + time);
                    if (paramController != null && paramController.WB != 0) {
                        RggbChannelVector stillGains = result.get(CaptureResult.COLOR_CORRECTION_GAINS);
                        ColorSpaceTransform stillTransform = result.get(CaptureResult.COLOR_CORRECTION_TRANSFORM);
                        Integer stillAwb = result.get(CaptureResult.CONTROL_AWB_MODE);
                        Rational[] stillNeutralPoint = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);

                        Log.d("WB_RESULT_DEBUG", "Still Picture HAL Result: AWB=" + stillAwb
                                + " | GAINS=" + stillGains
                                + " | TRANSFORM=" + stillTransform
                                + " | NEUTRAL_POINT=" + Arrays.toString(stillNeutralPoint));
                    }
                    if (time != null) {
                        // get exposure multiply ISO and exposure time
                        Object isoKey = result.get(CaptureResult.SENSOR_SENSITIVITY);
                        int iso = 100;
                        if (isoKey != null) {
                            iso = (int) isoKey;
                        }
                        Object timeKey = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                        double exposureTime = ExposureIndex.time2sec((long) timeKey);
                        shotExposures.put((long) time, exposureTime * iso);
                    }
                    cameraEventsListener.onFrameCaptureCompleted(
                            new TimerFrameCountViewModel.FrameCntTime(frameCount, maxFrameCount[0], frametime));

                    if (onUnlimited && !unlimitedStarted) {
                        if (shotRawOwner != null) {
                            shotRawOwner.startAsync(() -> shotSaver.processStart(
                                    shotCharacteristics, result, request, shotRotation), () -> {
                                synchronized (mVideoLock) {
                                    if (ownsRawCapture(session, request)) unlimitedStarted = true;
                                }
                            }, error -> failRawCapture(shotRawOwner, error));
                            return;
                        } else {
                            shotSaver.processStart(shotCharacteristics, result, request, shotRotation);
                            unlimitedStarted = true;
                        }
                    }
                    // Per-frame results feed the RAW video frame metadata.
                    if (onUnlimited) shotSaver.videoCaptureResult(result);
                    if (!IsoExpoSelector.HDR || !meteredResultKept[0]) mCaptureResult = result;
                    meteredResultKept[0] = true;
                    if (maxFrameCount[0] != -1) PhotonCamera.getGyro().CaptureGyroBurst();
                }

                @Override
                public void onCaptureSequenceCompleted(@NonNull CameraCaptureSession session,
                                                       int sequenceId,
                                                       long lastFrameNumber) {

                    if (shotRawOwner != null) {
                        synchronized (mVideoLock) {
                            if (session != mCaptureSession || sequenceId != mRawCaptureSequenceId) return;
                            completeStill3aTrace("STILL_SEQUENCE_COMPLETE", sequenceId, session);
                            if (finishRawStop(shotRawOwner, session, sequenceId)) return;
                            if (onUnlimited && mRawCaptureOwner == shotRawOwner) {
                                failRawCapture(shotRawOwner, new IllegalStateException("RAW producer ended unexpectedly"));
                            }
                        }
                        return;
                    }
                    if (handheldNight && !ownsNightCapture(session)) return;
                    if (intervalTicket != 0 && !ownsIntervalCapture(session)) return;
                    completeStill3aTrace("STILL_SEQUENCE_COMPLETE", sequenceId, session);
                    if (ownsManualCapture(session)) {
                        manualLog.sequenceCompleted(sequenceId, lastFrameNumber);
                    }
                    int finalFrameCount = intervalTicket != 0 ? shotRequests.size()
                            : (int) (lastFrameNumber - baseFrameNumber[0]) + 1;
                    Log.v("BurstCounter", "CaptureSequenceCompleted! FrameCount:" + finalFrameCount);
                    Log.d("DefaultSaver", "CaptureSequenceCompleted! FrameCount:" + finalFrameCount);
                    Log.v("BurstCounter", "CaptureSequenceCompleted! LastFrameNumber:" + lastFrameNumber);
                    Log.d(TAG, "SequenceCompleted");
                    mMeasuredFrameCnt = finalFrameCount;
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                    burst = false;
                    if (recoveryCapture != null) {
                        if (isCameraResumed && !mSubjectClosing)
                            createCameraPreviewSession(false);
                        return;
                    }
                    //unlockFocus();
                    //Surface texture related
                    //activity.runOnUiThread(() -> UpdateCameraCharacteristics(PhotonCamera.getSettings().mCameraID));
                    if (handheldNight || (PhotonCamera.getSettings().selectedMode != CameraMode.UNLIMITED && PhotonCamera.getSettings().selectedMode != CameraMode.RAWVIDEO)) {
                        //processExecutor.submit(() -> mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, new ArrayList<>(BurstShakiness), cameraRotation));
                        /*taskResults.removeIf(Future::isDone); //remove already completed results
                        Future<?> result =processExecutor.submit(() -> {
                            while (PhotonCamera.getGyro().capturingNumber < finalFrameCount){
                                try {
                                    Thread.sleep(1);
                                } catch (InterruptedException ignored) {
                                }
                            }
                            if (maxFrameCount[0] != -1) PhotonCamera.getGyro().CompleteGyroBurst();
                            mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, new ArrayList<>(BurstShakiness), cameraRotation);
                        });
                        //Future<?> result = processExecutor.submit(() -> mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, new ArrayList<>(BurstShakiness), cameraRotation));
                        taskResults.add(result);*/
                        // The next shot replaces these before a queued shot is processed.
                        final CaptureResult stillResult = mCaptureResult;
                        final CaptureRequest stillRequest = mCaptureRequest;
                        Runnable processStill = () -> {
                            boolean returnedNormally = false;
                            try {
                                if (intervalTicket != 0 && !ownsIntervalCapture(session)) return;
                                int cnt = 0;
                                while (PhotonCamera.getGyro().capturingNumber < finalFrameCount
                                        || shotSaver.bufferSize() < finalFrameCount) {
                                    if (handheldNight && !shotSaver.hasPendingNightCapture()) return;
                                    if (intervalTicket != 0 && !ownsIntervalCapture(session)) return;
                                    if (cnt > 1000) {
                                        Log.d(TAG, "GyroBurstTimeout");
                                        break;
                                    }
                                    try {
                                        Thread.sleep(1);
                                    } catch (InterruptedException interrupted) {
                                        if (intervalTicket != 0) {
                                            Thread.currentThread().interrupt();
                                            intervalCompletion.onProcessingError("Interval processing interrupted");
                                            return;
                                        }
                                    }
                                    cnt++;
                                }
                                Handler processingHandler = intervalTicket == 0 ? mBackgroundHandler : shotHandler;
                                if (intervalTicket != 0 && (processingHandler == null
                                        || !ownsIntervalCapture(session))) return;
                                if (intervalTicket != 0 && lastIntervalResult == null) {
                                    intervalCompletion.onProcessingError("Interval capture lacks a completed RAW result");
                                    return;
                                }
                                PhotonCamera.getGyro().CompleteSequence();
                                processingHandler.post(() -> {
                                    if (handheldNight && !ownsNightCapture(session)) return;
                                    if (intervalTicket != 0 && !ownsIntervalCapture(session)) return;
                                    if (!isDualSession) unlockFocus();
                                    else createCameraPreviewSession(false);
                                });
                                try {
                                    if (intervalTicket != 0 && !ownsIntervalCapture(session)) return;
                                    if (shotSaver.bufferSize() == 0) {
                                        if (handheldNight) {
                                            shotSaver.abortNightCapture();
                                            if (intervalCompletion == null)
                                                cameraEventsListener.onProcessingError("Night capture completed without RAW images");
                                            else intervalCompletion.onProcessingError("Night capture completed without RAW images");
                                        }
                                        return;
                                    }
                                    if (intervalTicket != 0 && shotSaver.bufferSize() != finalFrameCount) {
                                        intervalCompletion.onProcessingError("Interval capture lacks all requested RAW frames");
                                        return;
                                    }
                                    if (handheldNight && !ownsNightCapture()) {
                                        shotSaver.abortNightCapture();
                                        return;
                                    }
                                    shotSaver.updateFrameCount(shotSaver.bufferSize());
                                    if (intervalTicket == 0 && !handheldNight) {
                                        saveStill(() -> {
                                            try {
                                                shotSaver.runRaw(shotCharacteristics, stillResult, stillRequest,
                                                        new ArrayList<>(shotShakiness), shotRotation, shotExposures);
                                            } catch (Exception error) {
                                                Log.e(TAG, "runRaw:" + Log.getStackTraceString(error));
                                                cameraEventsListener.onProcessingError(error.getLocalizedMessage());
                                            }
                                        });
                                    } else if (shotSaver.bufferSize() != 0)
                                        shotSaver.runRaw(shotCharacteristics,
                                                intervalTicket != 0 ? lastIntervalResult
                                                        : handheldNight ? lastNightResult : stillResult,
                                                intervalTicket != 0 ? lastIntervalResult.getRequest()
                                                        : handheldNight ? shotRequest : stillRequest,
                                                new ArrayList<>(shotShakiness), shotRotation, shotExposures);
                                    returnedNormally = true;
                                } catch (Exception error) {
                                    if (handheldNight) shotSaver.abortNightCapture();
                                    Log.e(TAG, "runRaw:" + Log.getStackTraceString(error));
                                    if (intervalCompletion == null)
                                        cameraEventsListener.onProcessingError(error.getLocalizedMessage());
                                    else intervalCompletion.onProcessingError(error.getLocalizedMessage());
                                }
                            } finally {
                                if (intervalCompletion != null) {
                                    if (!returnedNormally) {
                                        synchronized (mVideoLock) {
                                            if (intervalShot == intervalTicket && intervalSaver == shotSaver)
                                                shotSaver.abortPendingStillCapture();
                                        }
                                    }
                                    intervalCompletion.finish(returnedNormally);
                                }
                            }
                        };
                        mUnsavedStills.incrementAndGet();
                        try {
                            processExecutor.execute(() -> {
                                try {
                                    processStill.run();
                                } finally {
                                    stillSaved();
                                }
                            });
                        } catch (java.util.concurrent.RejectedExecutionException error) {
                            stillSaved();
                            if (intervalCompletion == null) throw error;
                            Log.e(TAG, "Interval processing executor retired", error);
                            shotSaver.abortPendingStillCapture();
                            intervalCompletion.onProcessingError(PhotonCamera.getStringStatic(R.string.interval_capture_failed));
                            intervalCompletion.finish(false);
                        }
                        /*mBackgroundHandler.post(() -> {
                                    while (PhotonCamera.getGyro().capturingNumber < finalFrameCount){
                                        try {
                                            Thread.sleep(1);
                                        } catch (InterruptedException ignored) {
                                        }
                                    }
                                    if (maxFrameCount[0] != -1) PhotonCamera.getGyro().CompleteGyroBurst();
                                    mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, new ArrayList<>(BurstShakiness), cameraRotation);
                                });*/
                        //mBackgroundHandler.post(() -> {mImageSaver.runRaw(mCameraCharacteristics, mCaptureResult, new ArrayList<>(BurstShakiness), cameraRotation);});
                    }
                }

                @Override
                public void onCaptureFailed(@NonNull CameraCaptureSession session,
                                            @NonNull CaptureRequest request,
                                            @NonNull CaptureFailure failure) {
                    if (recoveryCapture != null && shotRequests.contains(request)) {
                        abandonSafePreviewCapture(recoveryCapture);
                        cameraEventsListener.onProcessingError(
                                "RAW-less recovery capture failed: " + failure.getReason());
                        cameraEventsListener.onCaptureSequenceCompleted(null);
                        if (isCameraResumed && !mSubjectClosing)
                            createCameraPreviewSession(false);
                        return;
                    }
                    if (shotRawOwner != null && ownsRawCapture(session, request)) {
                        failRawCapture(shotRawOwner, new IllegalStateException("RAW frame failed: " + failure.getReason()));
                        return;
                    }
                    if (handheldNight && ownsNightCapture(session) && shotRequests.contains(request)) {
                        failNightCapture("Night frame failed: " + failure.getReason());
                    }
                    if (intervalTicket != 0 && ownsIntervalCapture(session) && shotRequests.contains(request)) {
                        failIntervalCapture(intervalTicket, shotSaver,
                                "Interval RAW frame failed: " + failure.getReason());
                    }
                    if (ownsManualCapture(session) && shotRequests.contains(request)) {
                        manualLog.failed(failure.getReason());
                    }
                }

                @Override
                public void onCaptureSequenceAborted(@NonNull CameraCaptureSession session, int sequenceId) {
                    if (recoveryCapture != null) {
                        abandonSafePreviewCapture(recoveryCapture);
                        cameraEventsListener.onProcessingError(
                                "RAW-less recovery capture aborted: " + sequenceId);
                        cameraEventsListener.onCaptureSequenceCompleted(null);
                        if (isCameraResumed && !mSubjectClosing)
                            createCameraPreviewSession(false);
                        return;
                    }
                    if (shotRawOwner != null) {
                        synchronized (mVideoLock) {
                            if (session == mCaptureSession
                                    && sequenceId == mRawCaptureSequenceId) {
                                completeStill3aTrace("STILL_SEQUENCE_ABORT", sequenceId, session);
                            }
                            if (onUnlimited && mRawCaptureOwner == shotRawOwner && session == mCaptureSession
                                    && sequenceId == mRawCaptureSequenceId) {
                                failRawCapture(shotRawOwner, new IllegalStateException("RAW producer aborted"));
                            }
                        }
                        return;
                    }
                    if (handheldNight && ownsNightCapture(session)) {
                        completeStill3aTrace("STILL_SEQUENCE_ABORT", sequenceId, session);
                        failNightCapture("Night sequence aborted: " + sequenceId);
                    }
                    if (intervalTicket != 0 && ownsIntervalCapture(session)) {
                        completeStill3aTrace("STILL_SEQUENCE_ABORT", sequenceId, session);
                        failIntervalCapture(intervalTicket, shotSaver, "Interval capture aborted: " + sequenceId);
                    }
                    if (ownsManualCapture(session)) {
                        completeStill3aTrace("STILL_SEQUENCE_ABORT", sequenceId, session);
                        manualLog.aborted(sequenceId);
                    }
                }
            };
            if (intervalTicket != 0)
                bindIntervalRawInput(intervalTicket, shotSaver, mImageReaderRaw, shotHandler);
            //mCaptureSession.setRepeatingBurst(captures, CaptureCallback, null);
            burst = true;
            Camera2ApiAutoFix.ApplyBurst();
            if (isDualSession || safeProviderCapture)
                createCameraPreviewSession(true);
            else {
            synchronized (mVideoLock) {
            if (shotRawOwner != null && (!onUnlimited || mRawCaptureOwner != shotRawOwner
                    || shotRawOwner.state() != RawCaptureOwner.State.ARMED
                    || !isCameraResumed || mSubjectClosing)) return;
            mCaptureSession.stopRepeating();
            mCaptureSession.abortCaptures();
                switch (PhotonCamera.getSettings().selectedMode) {
                    case UNLIMITED: {
                        int sequenceId = mCaptureSession.setRepeatingBurst(
                                captures, CaptureCallback, mBackgroundHandler);
                        if (still3aSubmission != null)
                            still3aSubmission.sequence = sequenceId;
                        recordStill3a("STILL_SUBMIT",
                                still3aSubmission == null ? null : still3aSubmission.context,
                                still3aSubmission == null ? null : still3aSubmission.session,
                                still3aSubmission == null ? null : still3aSubmission.request,
                                sequenceId, -1, false);
                        break;
                    }
                    case RAWVIDEO: {
                        mRawCaptureSequenceId = mCaptureSession.setRepeatingRequest(
                                captures.get(0), CaptureCallback, mBackgroundHandler);
                        if (still3aSubmission != null)
                            still3aSubmission.sequence = mRawCaptureSequenceId;
                        recordStill3a("STILL_SUBMIT",
                                still3aSubmission == null ? null : still3aSubmission.context,
                                still3aSubmission == null ? null : still3aSubmission.session,
                                still3aSubmission == null ? null : still3aSubmission.request,
                                mRawCaptureSequenceId, -1, false);
                        break;
                    }
                    case NIGHT:
                    case PHOTO:
                    case MOTION:
                    case PANORAMA: {
                        int sequenceId = mCaptureSession.captureBurst(
                                captures, CaptureCallback, mBackgroundHandler);
                        if (still3aSubmission != null)
                            still3aSubmission.sequence = sequenceId;
                        recordStill3a("STILL_SUBMIT",
                                still3aSubmission == null ? null : still3aSubmission.context,
                                still3aSubmission == null ? null : still3aSubmission.session,
                                still3aSubmission == null ? null : still3aSubmission.request,
                                sequenceId, -1, false);
                        break;
                    }
                }
            }
            }
        } catch (CameraAccessException e) {
            if (safeProviderCapture) abandonSafePreviewCapture(null);
            if (nightSubmissionSaver != null) {
                nightSubmissionSaver.abortNightCapture();
                burst = false;
                cameraEventsListener.onProcessingError("Night submission failed: " + e.getMessage());
                cameraEventsListener.onCaptureSequenceCompleted(null);
            }
            if (submissionLog != null) submissionLog.failed(e.getReason());
            Log.e(TAG, Log.getStackTraceString(e));
            if (intervalTicket != 0) {
                failIntervalCapture(intervalTicket, intervalSaver, "Interval camera submission failed");
            }
            failContinuousCaptureStart(e);
        } catch (IllegalArgumentException | IllegalStateException e) {
            if (safeProviderCapture) {
                abandonSafePreviewCapture(null);
                if (submissionLog != null) submissionLog.submissionFailed(null, false);
                Log.e(TAG, "RAW-less recovery capture failed", e);
                cameraEventsListener.onProcessingError(e.getMessage());
                cameraEventsListener.onCaptureSequenceCompleted(null);
                if (isCameraResumed && !mSubjectClosing)
                    createCameraPreviewSession(false);
                return;
            }
            if (intervalTicket != 0) {
                Log.e(TAG, "Interval capture submission failed", e);
                failIntervalCapture(intervalTicket, intervalSaver, "Interval capture submission failed");
                cameraEventsListener.onCaptureSequenceCompleted(null);
                return;
            }
            if (nightSubmissionSaver != null) {
                nightSubmissionSaver.abortNightCapture();
                burst = false;
                Log.e(TAG, "Night submission failed", e);
                cameraEventsListener.onProcessingError(e.getMessage());
                cameraEventsListener.onCaptureSequenceCompleted(null);
                return;
            }
            if (failContinuousCaptureStart(e)) return;
            if (submissionLog == null) throw e;
            submissionLog.submissionFailed(null, false);
            Log.e(TAG, "Manual PHOTO submission failed", e);
            burst = false;
            cameraEventsListener.onProcessingError(e.getMessage());
            cameraEventsListener.onCaptureSequenceCompleted(null);
        }
    }

    /** Tripod is eligible too: still Night shots take the full Night stream path. */
    static boolean handheldNightEligible(CameraMode mode, int frames, boolean tripod, int format,
                                         boolean quad, boolean binning, long shutter, int iso,
                                         Integer facing) {
        return mode == CameraMode.NIGHT && frames > 1 && format == ImageFormat.RAW_SENSOR
                && !quad && !binning && shutter == -1 && iso == -1
                && Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(facing);
    }

    private void abortPendingNightCapture(String reason) {
        ImageSaver saver = activeNightSaver;
        if (saver == null || !saver.hasPendingNightCapture()) return;
        saver.abortNightCapture();
        com.particlesdevs.photoncamera.processing.ml.AiDenoise.release();
        if (!saver.hasPendingNightCapture()) {
            burst = false;
            Log.e(TAG, reason);
            cameraEventsListener.onProcessingError(reason);
            cameraEventsListener.onCaptureSequenceCompleted(null);
        }
    }

    public void abortCaptures() {
        if (mCaptureSession == null) {
            return;
        }
        try {
            mCaptureSession.abortCaptures();
        } catch (CameraAccessException | IllegalStateException e) {
            Log.e(TAG, Log.getStackTraceString(e));
        }
    }

    public void reset3Aparams() {
        clearSubjectFocusOwnership();
        boolean manual = restoreManualFocus();
        if (!manual) {
            mPreviewAFMode = getPreferredAfMode();
            setAFMode(mPreviewRequestBuilder, mPreviewAFMode);
        }
        rebuildPreviewBuilder();
        if (!manual) startPreviewAutoFocus();
    }

    private boolean restoreManualFocus() {
        if (safePreviewWithoutRaw || paramController == null || paramController.FOCUS < 0f) return false;
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        mPreviewRequestBuilder.set(CaptureRequest.LENS_FOCUS_DISTANCE, paramController.FOCUS);
        return true;
    }

    private void reset3AModes() {
        setAEMode(mPreviewRequestBuilder, PreferenceKeys.getAeMode());
        mPreviewAFMode = getPreferredAfMode();
        setAFMode(mPreviewRequestBuilder, mPreviewAFMode);
    }

    public int getPreferredAfMode() {
        if (safePreviewWithoutRaw) return CaptureRequest.CONTROL_AF_MODE_OFF;
        int requested = isVideoMode() ? PreferenceKeys.getVideoAfMode() : PreferenceKeys.getAfMode();
        // Manual focus distance sets AF_OFF directly; a stored OFF preference must never leave Auto blurry.
        if (requested == CaptureRequest.CONTROL_AF_MODE_OFF)
            requested = isVideoMode() ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        int[] supported = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        if (supported == null || supported.length == 0) return requested;
        for (int mode : supported) if (mode == requested) return requested;
        Log.w(TAG, "Requested AF mode unavailable on current lens; using advertised mode");
        for (int fallback : new int[]{isVideoMode() ? 3 : 4, isVideoMode() ? 4 : 3, 1, 0})
            for (int mode : supported) if (mode == fallback) return fallback;
        return supported[0];
    }

    public Size getConfiguredRawSize() {
        return mConfiguredRawSize;
    }

    public int getCaptureFormat() {
        return mTargetFormat;
    }

    public boolean canEditCaptureConfiguration() {
        synchronized (mVideoLock) {
            boolean recallOwned = savedModeRecall == null
                    || (savedModeRecallApplyTicket != 0
                    && savedModeRecall.ticket == savedModeRecallApplyTicket);
            return recallOwned && !intervalCapture.busy()
                    && captureConfigurationIdleWithoutSavedModeRecall();
        }
    }

    private boolean captureConfigurationIdleWithoutSavedModeRecall() {
            return isCameraResumed && !mSubjectClosing && mCameraDevice != null
                    && mCaptureSession != null && mPreviewRequestBuilder != null
                    && !mCameraOpening.get() && !lensSwitchScheduler.isActive()
                    && !isProcessing && !burst && !onUnlimited && mVideoAttempt == null
                    && hyperlapseRender == null
                    && !isLivePreviewChangePending() && !DiagnosticWriteScope.blocksSetup()
                    && !RawCaptureOwner.busy() && !IntervalCaptureSequence.rawProcessingBusy()
                    && !intervalCapture.anotherProcessOwner();
    }

    private boolean captureConfigurationIdle() {
        boolean recallOwned = savedModeRecall == null
                || (savedModeRecallApplyTicket != 0
                && savedModeRecall.ticket == savedModeRecallApplyTicket);
        return recallOwned && captureConfigurationIdleWithoutSavedModeRecall();
    }

    public long beginSavedModeRecall(String cameraId, CameraMode mode) {
        if (cameraId == null || cameraId.isEmpty() || mode == null)
            throw new IllegalArgumentException("Saved mode route and mode are required");
        if (CameraProviderRouteGuard.hasKnownProviderFailure(
                Build.FINGERPRINT, cameraId))
            throw new IllegalArgumentException(
                    "Saved camera route is unavailable on this camera provider");
        synchronized (mVideoLock) {
            if (savedModeRecall != null)
                throw new IllegalStateException("A saved-mode recall is already pending");
            if (!captureConfigurationIdleWithoutSavedModeRecall()
                    || intervalCapture.busy())
                throw new IllegalStateException("Capture configuration has no idle owner");
            if (savedModeRecallSerial == Long.MAX_VALUE)
                throw new IllegalStateException("Saved-mode recall identity exhausted");
            SavedModeRecall recall = new SavedModeRecall(
                    ++savedModeRecallSerial, cameraId, mode);
            savedModeRecall = recall;
            return recall.ticket;
        }
    }

    public boolean isSavedModeRecallPending() {
        synchronized (mVideoLock) { return savedModeRecall != null; }
    }

    public boolean canApplySavedModeRecall(long ticket) {
        synchronized (mVideoLock) {
            SavedModeRecall recall = savedModeRecall;
            return recall != null && recall.ticket == ticket
                    && !intervalCapture.busy()
                    && captureConfigurationIdleWithoutSavedModeRecall()
                    && Objects.equals(recall.cameraId,
                            PhotonCamera.getSettings().mCameraID)
                    && recall.mode == PhotonCamera.getSettings().selectedMode;
        }
    }

    public void applySavedModeRecall(long ticket, Runnable apply) {
        if (apply == null) throw new IllegalArgumentException("Saved-mode apply action is required");
        synchronized (mVideoLock) {
            if (!canApplySavedModeRecall(ticket))
                throw new IllegalStateException("Saved mode does not own the rebound capture session");
            if (savedModeRecallApplyTicket != 0)
                throw new IllegalStateException("A saved-mode apply callback is already active");
            savedModeRecallApplyTicket = ticket;
            try {
                apply.run();
            } finally {
                savedModeRecallApplyTicket = 0;
            }
        }
    }

    public boolean completeSavedModeRecall(long ticket) {
        synchronized (mVideoLock) {
            if (!canApplySavedModeRecall(ticket)) return false;
            savedModeRecall = null;
            return true;
        }
    }

    public boolean cancelSavedModeRecall(long ticket) {
        synchronized (mVideoLock) {
            if (savedModeRecall == null || savedModeRecall.ticket != ticket) return false;
            cancelSavedModeRecallLocked(ticket, "user or UI cancel");
            return true;
        }
    }

    private void cancelSavedModeRecallLocked(long ticket, String reason) {
        if (savedModeRecall == null || savedModeRecall.ticket != ticket) return;
        if (savedModeRecallApplyTicket != 0 && savedModeRecallApplyTicket != ticket)
            throw new IllegalStateException("Saved-mode cancellation crossed an active apply owner");
        savedModeRecall = null;
        savedModeRecallApplyTicket = 0;
        final String failure = reason == null ? "saved mode recall cancelled" : reason;
        runOnMain(() -> cameraEventsListener.onSavedModeRecallCancelled(ticket, failure));
    }

    public boolean requestSavedModeRecallRebind(long ticket) {
        synchronized (mVideoLock) {
            SavedModeRecall recall = savedModeRecall;
            if (recall == null || recall.ticket != ticket || !canApplySavedModeRecall(ticket))
                return false;
            if (lensSwitchScheduler.isActive() || mCameraOpening.get()) return false;
            runOnMain(this::restartCamera);
            return true;
        }
    }

    private void cancelSavedModeRecallOnSessionFailure(String reason) {
        synchronized (mVideoLock) {
            if (savedModeRecall != null)
                cancelSavedModeRecallLocked(savedModeRecall.ticket, reason);
        }
    }

    private static boolean sameSavedModeRecall(long ticket, SavedModeRecall recall) {
        return recall != null && recall.ticket == ticket;
    }

    public long savedModeRecallTargetVersion(long ticket) {
        synchronized (mVideoLock) {
            SavedModeRecall recall = savedModeRecall;
            if (!sameSavedModeRecall(ticket, recall)) return -1;
            return openToken.get();
        }
    }

    public boolean isCurrentPreviewObservation(CaptureResult result) {
        synchronized (mVideoLock) {
            return result != null && isCameraResumed && !mSubjectClosing
                    && mCaptureSession != null && mCaptureSession == mSubjectSession
                    && mSubjectSessionToken == openToken.get() && mCameraDevice != null
                    && mCaptureSession.getDevice() == mCameraDevice
                    && mPreviewInputRequest != null && result.getRequest() == mPreviewInputRequest
                    && Objects.equals(result.getSequenceId(), mRepeatingSequenceIds.get(mCaptureSession))
                    && !isLivePreviewChangePending() && mPreviewImageChangeGeneration == 0
                    && subjectTargetsQualified();
        }
    }

    public void applyFocusConfiguration(boolean selectAuto) {
        synchronized (mVideoLock) {
            if (!canEditCaptureConfiguration())
                throw new IllegalStateException("Capture configuration has no current idle owner");
            boolean releaseTap = mTouchFocus != null && mTouchFocus.isTouchFocus;
            if (isObjectTracking()) stopObjectTrack();
            if (mTouchFocus != null) mTouchFocus.clearFocusOwnership();
            clearSubjectFocusOwnership();
            if (!selectAuto) {
                zoneX = zoneY = .5f;
                if (mCameraCharacteristics != null) resetAreaMetering(mPreviewRequestBuilder);
            }
            if (releaseTap && !selectAuto) restoreManualFocus();
            if (selectAuto && !safePreviewWithoutRaw) {
                if (paramController != null) paramController.selectAutoFocusMode();
                mPreviewAFMode = getPreferredAfMode();
                setAFMode(mPreviewRequestBuilder, mPreviewAFMode);
            }
            if (("legacy".equals(PreferenceKeys.getAfRegionPolicy()) || PreferenceKeys.isPersonAf())) {
                Integer maximum = mCameraCharacteristics == null ? null
                        : mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
                if (maximum != null && maximum > 0) mPreviewRequestBuilder.set(CONTROL_AF_REGIONS, mInitialMeteringAF);
                mPreviewMeteringAF = mInitialMeteringAF;
            }
            applyAfRegionPolicy(mPreviewRequestBuilder, true);
            rebuildPreviewBuilder();
            if (selectAuto) startPreviewAutoFocus();
        }
    }

    public void applyAutoControls() {
        synchronized (mVideoLock) {
            if (!canEditCaptureConfiguration())
                throw new IllegalStateException("Auto controls have no current idle capture owner");
            if (manualModeConsole == null)
                throw new IllegalStateException("Auto controls have no current manual console");
            if (mTouchFocus != null) mTouchFocus.clearFocusOwnership();
            clearSubjectFocusOwnership();
            manualModeConsole.resetAllValues();
        }
    }

    private volatile float zoneX = .5f, zoneY = .5f;

    public void moveZone(float x, float y) {
        synchronized (mVideoLock) {
            if (burst || mPreviewRequestBuilder == null || mCaptureSession == null) return;
            zoneX = FocusSettings.zoneCenter(x);
            zoneY = FocusSettings.zoneCenter(y);
            rebuildPreviewBuilder();
            if (Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_AUTO).equals(mPreviewRequestBuilder.get(CONTROL_AF_MODE)))
                startPreviewAutoFocus();
        }
    }

    private void resetAreaMetering(CaptureRequest.Builder builder) {
        mPreviewMeteringAE = mInitialMeteringAE;
        applyAeMeteringRegions(builder);
        Integer wb = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AWB);
        if (wb != null && wb > 0) builder.set(CaptureRequest.CONTROL_AWB_REGIONS, null);
    }

    private void meterArea(CaptureRequest.Builder builder, MeteringRectangle[] area) {
        Integer ae = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
        if (ae != null && ae >= area.length) {
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, area);
            if (builder == mPreviewRequestBuilder) mPreviewMeteringAE = area;
        }
        Integer wb = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AWB);
        if (wb != null && wb >= area.length) builder.set(CaptureRequest.CONTROL_AWB_REGIONS, area);
    }

    private void applyAfRegionPolicy(CaptureRequest.Builder builder, boolean reportUnsupported) {
        String policy = PreferenceKeys.getAfRegionPolicy();
        boolean person = PreferenceKeys.isPersonAf() || "person".equals(policy);
        if (safePreviewWithoutRaw) {
            applyRawlessProviderAutofocus(builder);
            if (physicalProviderProbeActive()) return;
        } else {
            updateFaceDetect(builder, person);
        }
        if (policy == null || "legacy".equals(policy) || person) return;
        Integer maximum = mCameraCharacteristics == null ? null
                : mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        if ("auto".equals(policy)) {
            if (maximum != null && maximum > 0) builder.set(CONTROL_AF_REGIONS, null);
            mPreviewMeteringAF = null;
            return;
        }
        Rect crop = builder.get(CaptureRequest.SCALER_CROP_REGION);
        if (crop == null && mCameraCharacteristics != null)
            crop = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (crop != null && mBufferSize != null)
            crop = centeredPreviewCrop(crop, mBufferSize.getHeight(), mBufferSize.getWidth());
        int required = focusRegionCount(policy);
        if (required == 0 || maximum == null || maximum < required || crop == null || crop.isEmpty()) {
            if (maximum != null && maximum > 0) builder.set(CONTROL_AF_REGIONS, null);
            mPreviewMeteringAF = null;
            if (reportUnsupported) {
                Log.w(TAG, "Saved AF area unavailable on current lens; using automatic area without changing preference");
                showToast(PhotonCamera.getStringStatic(R.string.quick_area_fallback));
            }
            return;
        }
        int rotation = mTouchFocus == null ? 0 : Math.floorMod(90 - mSensorOrientation - mTouchFocus.currentGravityRotation(), 360);
        boolean mirror = Integer.valueOf(CameraCharacteristics.LENS_FACING_FRONT).equals(
                mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING));
        MeteringRectangle[] regions = focusRegions(policy, crop, maximum, zoneX, zoneY, rotation, mirror);
        builder.set(CONTROL_AF_REGIONS, regions);
        mPreviewMeteringAF = regions;
        meterArea(builder, regions);
    }

    /** Person policy needs Camera2 face statistics; the tapped-subject tracker owns the mode when it is enabled. */
    private void updateFaceDetect(CaptureRequest.Builder builder, boolean want) {
        if (PreferenceKeys.isTappedSubjectFocus() || mCameraCharacteristics == null) return;
        if (want) {
            int mode = SubjectAutoFocus.detectionMode(
                    mCameraCharacteristics.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES));
            if (mode != CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF) {
                builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, mode);
                mFaceDetectByUs = true;
            }
        } else if (mFaceDetectByUs) {
            builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF);
            mFaceDetectByUs = false;
        }
    }

    static MeteringRectangle[] focusRegions(String policy, Rect crop, int maximum) {
        return focusRegions(policy, crop, maximum, .5f, .5f, 0, false);
    }

    static MeteringRectangle[] focusRegions(String policy, Rect crop, int maximum, float x, float y,
                                             int rotation, boolean mirror) {
        int count = focusRegionCount(policy);
        if (count == 0 || maximum < count || crop == null || crop.isEmpty())
            throw new IllegalArgumentException("AF region policy is not supported on the current crop");
        float w = fixedAfAreaFraction(policy), h = FocusSettings.heightFraction(policy);
        if (!"zone".equals(policy)) x = y = .5f;
        if (mirror) x = 1 - x;
        float u = x, v = y;
        if (rotation == 90) { u = 1-y; v = x; }
        if (rotation == 180) { u = 1-x; v = 1-y; }
        if (rotation == 270) { u = y; v = 1-x; }
        boolean swap = rotation == 90 || rotation == 270;
        int width = Math.max(1, (int)(crop.width() * (swap ? h : w)));
        int height = Math.max(1, (int)(crop.height() * (swap ? w : h)));
        int left = Math.max(crop.left, Math.min(crop.right - width, crop.left + Math.round(u*crop.width()) - width/2));
        int top = Math.max(crop.top, Math.min(crop.bottom - height, crop.top + Math.round(v*crop.height()) - height/2));
        return new MeteringRectangle[]{new MeteringRectangle(left, top, width, height, MeteringRectangle.METERING_WEIGHT_MAX)};
    }

    private static int focusRegionCount(String policy) {
        if (FocusSettings.divisor(policy) == 0) return 0;
        return 1;
    }

    /** JPEG sizes the HAL offers in maximum-resolution mode (empty when unsupported). */
    public static int[][] maxResJpegSizes(CameraCharacteristics chars) {
        return maxResSizes(chars, ImageFormat.JPEG);
    }

    public static int[][] maxResRawSizes(CameraCharacteristics chars) {
        return maxResSizes(chars, ImageFormat.RAW_SENSOR);
    }

    private static int[][] maxResSizes(CameraCharacteristics chars, int format) {
        if (chars == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return new int[0][];
        try {
            StreamConfigurationMap map = chars.get(
                    CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION);
            if (map == null) return new int[0][];
            java.util.Set<Size> sizes = new java.util.LinkedHashSet<>();
            Size[] regular = map.getOutputSizes(format);
            Size[] slow = map.getHighResolutionOutputSizes(format);
            if (regular != null) Collections.addAll(sizes, regular);
            if (slow != null) Collections.addAll(sizes, slow);
            return sizes.stream().map(size -> new int[]{size.getWidth(), size.getHeight()})
                    .toArray(int[][]::new);
        } catch (RuntimeException e) {
            Log.w(TAG, "Maximum-resolution stream map unavailable", e);
            return new int[0][];
        }
    }

    /** JPEG_R (Ultra HDR) output sizes of the regular stream map; empty before API 34. */
    public static int[][] ultraHdrSizes(CameraCharacteristics chars) {
        if (chars == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return new int[0][];
        try {
            StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map == null || !map.isOutputSupportedFor(UltraHdrOutput.JPEG_R)
                    ? null : map.getOutputSizes(UltraHdrOutput.JPEG_R);
            if (sizes == null) return new int[0][];
            return Arrays.stream(sizes).map(size -> new int[]{size.getWidth(), size.getHeight()})
                    .toArray(int[][]::new);
        } catch (RuntimeException e) {
            Log.w(TAG, "Ultra HDR stream sizes unavailable", e);
            return new int[0][];
        }
    }

    /** Ultra HDR output: the HAL encodes a gain-map JPEG through the single-frame hi-res reader. */
    private boolean ultraHdrWanted() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false;
        if (PhotonCamera.getSettings().selectedMode != CameraMode.PHOTO) return false;
        if (isDualSession || safePreviewWithoutRaw || mIsRecordingVideo) return false;
        String saved = PreferenceKeys.getPhotoResolution();
        return PreferenceKeys.isUltraHdrSave()
                && !PhotoResolutionOptions.parse(saved).maxRes
                && !(PreferenceKeys.getCameraID() + ':' + saved + ":uhdr").equals(mHiResFailedFor);
    }

    private boolean hiResWanted() {
        if (ultraHdrWanted()) return true;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        if (PhotonCamera.getSettings().selectedMode != CameraMode.PHOTO) return false;
        if (isDualSession || safePreviewWithoutRaw || mIsRecordingVideo) return false;
        String saved = PreferenceKeys.getPhotoResolution();
        return PhotoResolutionOptions.parse(saved).maxRes
                && !CameraProviderRouteGuard.hasKnownMaximumStillFailure(PreferenceKeys.getCameraID(), saved)
                && !(PreferenceKeys.getCameraID() + ':' + saved).equals(mHiResFailedFor);
    }

    private static boolean isUltraHdrReader(ImageReader reader) {
        return reader != null && reader.getImageFormat() == UltraHdrOutput.JPEG_R;
    }

    private void setUpHiResReader(CameraCharacteristics chars) {
        closeHiResReader();
        if (!hiResWanted()) return;
        String selection = PreferenceKeys.getPhotoResolution();
        if (ultraHdrWanted()) {
            Size auto = getAutomaticRawSize();
            int[] size = UltraHdrOutput.readerSize(selection, ultraHdrSizes(chars),
                    auto == null ? 0 : auto.getWidth(), auto == null ? 0 : auto.getHeight());
            if (size == null) {
                disableHiRes("Ultra HDR (JPEG_R) is not offered by the selected lens");
                return;
            }
            try {
                ImageReader reader = ImageReader.newInstance(size[0], size[1], UltraHdrOutput.JPEG_R, 1);
                reader.setOnImageAvailableListener(this::onHiResImageAvailable, mBackgroundHandler);
                mImageReaderHiRes = reader;
                mHiResHold = new ReaderHold(reader::close);
                Log.d(TAG, "ULTRA_HDR reader " + size[0] + "x" + size[1]);
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.e(TAG, "Ultra HDR reader allocation failed", e);
                disableHiRes("Ultra HDR reader allocation failed: " + e);
            }
            return;
        }
        PhotoResolutionOptions.Parsed wanted = PhotoResolutionOptions.parse(selection);
        boolean binned = CameraProviderRouteGuard.binsMaximumStillFromFullRaw(
                PreferenceKeys.getCameraID(), selection);
        boolean raw = PhotoResolutionOptions.requiresDng(selection) || binned;
        int readerWidth = binned ? wanted.width * 2 : wanted.width;
        int readerHeight = binned ? wanted.height * 2 : wanted.height;
        boolean offered = false;
        for (int[] s : raw ? maxResRawSizes(chars) : maxResJpegSizes(chars)) {
            if (s[0] == readerWidth && s[1] == readerHeight) offered = true;
        }
        if (!offered) {
            Log.w(TAG, "Hi-res " + readerWidth + "x" + readerHeight
                    + " is not offered by this lens in maximum-resolution mode");
            disableHiRes("size not offered by the selected lens");
            return;
        }
        mHiResBinned = binned;
        mHiResCell = raw ? CameraProviderRouteGuard.fullResolutionRawCell(PreferenceKeys.getCameraID()) : 1;
        if (binned) Log.d(TAG, "HIRES_BINNED " + wanted.width + "x" + wanted.height
                + " from RAW " + readerWidth + "x" + readerHeight);
        try {
            ImageReader reader = ImageReader.newInstance(readerWidth, readerHeight,
                    raw ? ImageFormat.RAW_SENSOR : ImageFormat.JPEG, raw ? 2 : 1);
            reader.setOnImageAvailableListener(this::onHiResImageAvailable, mBackgroundHandler);
            mImageReaderHiRes = reader;
            mHiResHold = new ReaderHold(reader::close);
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.e(TAG, "Hi-res reader allocation failed", e);
            disableHiRes("reader allocation failed: " + e);
        }
    }

    private void closeHiResReader() {
        ReaderHold hold = mHiResHold;
        mHiResHold = null;
        mImageReaderHiRes = null;
        mHiResSaver = null;
        mHiResBinned = false;
        synchronized (mVideoLock) {
            dropQueuedHiResTaps();
            if (mHiResBracket != null) abortHiResBracket(mHiResBracket, "reader closed");
            if (mHiResRawShot != null) {
                if (mHiResRawShot.image != null) mHiResRawShot.image.close();
                mHiResRawShot = null;
                burst = false;
            }
        }
        if (hold != null) {
            try {
                hold.close();
            } catch (RuntimeException e) {
                Log.w(TAG, "Hi-res reader close failed", e);
            }
        }
    }

    /** Drops the hi-res stream for the current selection, logs why, and tells the user. */
    private void disableHiRes(String reason) {
        Log.w(TAG, "HIRES_FALLBACK reason=" + reason + "; using the default binned resolution");
        mHiResFailedFor = PreferenceKeys.getCameraID() + ':' + PreferenceKeys.getPhotoResolution()
                + (ultraHdrWanted() ? ":uhdr" : "");
        closeHiResReader();
        showToast(PhotonCamera.getStringStatic(R.string.photo_hires_fallback));
    }

    private ReaderHold mHiResHold;
    private ImageSaver mHiResSaver;
    private HiResRawShot mHiResRawShot;
    /** The hi-res RAW reader feeds a 2x2-binned frame into the normal RAW pipeline. */
    private volatile boolean mHiResBinned;
    /** Colour cell size of the hi-res RAW: 4 for the PMA110 16-cell CFA, 1 for Bayer. */
    private volatile int mHiResCell = 1;

    private static final class HiResRawShot {
        final CameraCharacteristics characteristics;
        final int orientation;
        final boolean binned;
        final int cell;
        final ReaderHold hold;
        final ShotSettings settings;
        /** Bracket frames: the reader slot of this image has been given back. */
        boolean slotReleased;
        Image image;
        TotalCaptureResult result;

        HiResRawShot(CameraCharacteristics characteristics, int orientation, boolean binned, int cell,
                     ReaderHold hold, ShotSettings settings) {
            this.hold = hold;
            this.settings = settings;
            this.characteristics = characteristics;
            this.orientation = orientation;
            this.binned = binned;
            this.cell = cell;
        }
    }
    private volatile Size mAutomaticRawSize;

    /** Binned RAW size Photon picks when the resolution setting is the default. */
    public Size getAutomaticRawSize() {
        return mAutomaticRawSize;
    }

    private void onHiResImageAvailable(ImageReader reader) {
        try {
            onHiResImageAvailableOwned(reader);
        } catch (RuntimeException error) {
            Log.e(TAG, "Hi-res image handling failed", error);
            synchronized (mVideoLock) {
                HiResBracket bracket = mHiResBracket;
                if (bracket != null) abortHiResBracket(bracket, "image handling failed: " + error);
            }
            cameraEventsListener.onProcessingError("Hi-res capture failed: " + error.getMessage());
            takeQueuedHiResTap();
        }
    }

    /**
     * A bracket holds every acquired image until its worker has copied it out, so an image is only
     * acquired while a reader slot is free; otherwise the arrival is remembered and replayed when
     * the worker releases a slot (releaseBracketSlot).
     */
    private void onHiResImageAvailableOwned(ImageReader reader) {
        if (reader.getImageFormat() == ImageFormat.RAW_SENSOR) {
            synchronized (mVideoLock) {
                HiResBracket waiting = mHiResBracket;
                if (waiting != null && reader == mImageReaderHiRes
                        && waiting.held >= reader.getMaxImages()) {
                    waiting.deferredArrivals++;
                    return;
                }
                Image image = reader.acquireNextImage();
                if (image == null) return;
                HiResBracket bracket = mHiResBracket;
                if (bracket != null && reader == mImageReaderHiRes) {
                    bracket.held++;
                    TotalCaptureResult result = bracket.results.remove(image.getTimestamp());
                    if (result == null) bracket.images.put(image.getTimestamp(), image);
                    else deliverBracketFrame(bracket, image, result);
                    return;
                }
                HiResRawShot shot = mHiResRawShot;
                if (reader != mImageReaderHiRes || shot == null || shot.image != null) {
                    image.close();
                    return;
                }
                shot.image = image;
                finishHiResRawShot(shot);
            }
            return;
        }
        ImageSaver saver = mHiResSaver;
        mHiResSaver = null;
        if (saver == null) {
            try (Image stale = reader.acquireNextImage()) {
                Log.w(TAG, "Hi-res frame arrived without an owner");
            } catch (RuntimeException ignored) {
            }
            return;
        }
        try {
            saver.initProcess(reader);
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.e(TAG, "Hi-res JPEG save failed", e);
            cameraEventsListener.onProcessingError("Hi-res save failed: " + e);
        }
        takeQueuedHiResTap();
    }

    /** Maximum pixel mode uses its own active-array coordinates, including for a tap override. */
    static MeteringRectangle[] scaleAfRegions(MeteringRectangle[] regions, Rect from, Rect to) {
        if (regions == null || from == null || to == null || from.isEmpty() || to.isEmpty()
                || from.equals(to)) return regions;
        MeteringRectangle[] scaled = new MeteringRectangle[regions.length];
        for (int i = 0; i < regions.length; i++) {
            Rect r = regions[i].getRect();
            if (!r.intersect(from) || regions[i].getMeteringWeight() == 0) {
                scaled[i] = new MeteringRectangle(0, 0, 0, 0, 0);
                continue;
            }
            float sx = to.width() / (float) from.width(), sy = to.height() / (float) from.height();
            scaled[i] = new MeteringRectangle(new Rect(
                    to.left + Math.round((r.left - from.left) * sx),
                    to.top + Math.round((r.top - from.top) * sy),
                    to.left + Math.round((r.right - from.left) * sx),
                    to.top + Math.round((r.bottom - from.top) * sy)), regions[i].getMeteringWeight());
        }
        return scaled;
    }

    /** Shutter presses made while the sensor was busy with a hi-res frame; changed under mVideoLock. */
    private volatile int mHiResTaps;
    /** Sensor frames waiting to be binned; the reader holds two. */
    private final java.util.concurrent.atomic.AtomicInteger mHiResFramesHeld =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final ExecutorService HIRES_BIN_QUEUE =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private boolean isHiResPhoto() {
        return intervalShot == 0 && PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO
                && (PhotoResolutionOptions.parse(PreferenceKeys.getPhotoResolution()).maxRes
                || ultraHdrWanted());
    }

    private boolean hiResSensorBusy() {
        return mHiResSaver != null || mHiResRawShot != null || mHiResBracket != null
                || mHiResBracketBusy || mHiResFramesHeld.get() >= 2;
    }

    /** Under mVideoLock: remember a press the sensor cannot take yet instead of dropping it. */
    private void queueHiResTap() {
        if (mHiResTaps < 3) mHiResTaps++;
        else showToast("Saving previous photo\u2026");
        cameraEventsListener.onShutterFree();
    }

    /** Under mVideoLock: the sensor mode these presses were for is gone. */
    private void dropQueuedHiResTaps() {
        int dropped = mHiResTaps;
        if (dropped == 0) return;
        mHiResTaps = 0;
        UserMessages.info(dropped == 1 ? "1 queued photo was not taken."
                : dropped + " queued photos were not taken.");
    }

    /** Runs after every event that frees the sensor or memory, so a remembered press is never stranded. */
    private void takeQueuedHiResTap() {
        Handler handler = mBackgroundHandler;
        if (handler == null || mHiResTaps == 0) return;
        handler.post(() -> {
            synchronized (mVideoLock) {
                if (mHiResTaps == 0 || burst || mHiResRawShot != null || mHiResSaver != null
                        || mHiResBracket != null || mHiResBracketBusy || mHiResFramesHeld.get() >= 2
                        || unsavedStillsFull()) return;
                if (PhotonCamera.getSettings().selectedMode != CameraMode.PHOTO || mImageReaderHiRes == null
                        || mCaptureSession == null || hasIntervalCapture()) {
                    dropQueuedHiResTaps();
                    return;
                }
                mHiResTaps--;
                captureStillPicture();
            }
        });
    }

    /** Single-frame maximum-resolution photo or bracket. Returns false when the normal path must run. */
    private boolean captureHiResStill() {
        final ImageReader reader = mImageReaderHiRes;
        if (reader == null || mCameraDevice == null || mCaptureSession == null
                || mPreviewRequestBuilder == null || mHiResSaver != null || mHiResRawShot != null
                || mHiResBracket != null || mHiResBracketBusy) return false;
        try {
            CaptureRequest.Builder b = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            b.addTarget(reader.getSurface());
            if (!isUltraHdrReader(reader)) {
                b.set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION);
            }
            applyOisMode(b, true);
            CaptureRequest.Key<?>[] copied = {
                    CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AWB_MODE,
                    CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, CaptureRequest.SENSOR_EXPOSURE_TIME,
                    CaptureRequest.SENSOR_SENSITIVITY, CaptureRequest.LENS_FOCUS_DISTANCE};
            for (CaptureRequest.Key<?> key : copied) copyKey(b, mPreviewRequestBuilder, key);
            if (Build.VERSION.SDK_INT >= 36) copyKey(b, mPreviewRequestBuilder, CaptureRequest.CONTROL_AE_PRIORITY_MODE);
            MeteringRectangle[] af = mPreviewRequestBuilder.get(CONTROL_AF_REGIONS);
            if (af != null && af.length > 0) {
                if (!isUltraHdrReader(reader) && Build.VERSION.SDK_INT >= 31) {
                    af = scaleAfRegions(af,
                            mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE),
                            mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE_MAXIMUM_RESOLUTION));
                }
                b.set(CONTROL_AF_REGIONS, af);
                if (af[0].getMeteringWeight() > 0) meterArea(b, af);
            }
            cameraRotation = PhotonCamera.getGravity().getCameraRotation(mSensorOrientation);
            b.set(CaptureRequest.JPEG_ORIENTATION, cameraRotation);
            b.set(CaptureRequest.JPEG_QUALITY, (byte) 95);
            if (reader.getImageFormat() == ImageFormat.RAW_SENSOR) {
                // Without this the raw file keeps defective and focus pixels as coloured dots.
                b.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY);
                boolean bracketOn = PreferenceKeys.getBracketingMode() > 0;
                IsoExpoSelector.HDR = bracketOn;
                if (bracketOn && mPreviewExposureTime > 0 && mPreviewIso > 0) return captureHiResBracket(reader, b);
                Log.d(TAG, "HIRES_BRACKET single frame: bracket=" + bracketOn
                        + " meteredExposure=" + mPreviewExposureTime + " meteredIso=" + mPreviewIso);
            }
            final HiResRawShot raw;
            if (reader.getImageFormat() == ImageFormat.RAW_SENSOR) {
                raw = new HiResRawShot(mCameraCharacteristics, cameraRotation, mHiResBinned, mHiResCell,
                        mHiResHold, ShotSettings.capture());
                mHiResRawShot = raw;
            } else {
                raw = null;
                ImageSaver saver = new ImageSaver(cameraEventsListener);
                saver.setFrameCount(1);
                mImageSaver = saver;
                mHiResSaver = saver;
            }
            final ImageSaver pendingSaver = mHiResSaver;
            mBackgroundHandler.postDelayed(() -> {
                synchronized (mVideoLock) {
                    if (raw != null ? mHiResRawShot != raw
                            : pendingSaver == null || mHiResSaver != pendingSaver) return;
                    disableHiRes("image or metadata timed out");
                    burst = false;
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                }
            }, 15_000);
            mMeasuredFrameCnt = 1;
            final ImageReader shotReader = reader;
            cameraEventsListener.onCaptureStillPictureStarted("CaptureStarted!");
            cameraEventsListener.onBurstPrepared(null);
            burst = true;
            mCaptureSession.capture(b.build(), new CameraCaptureSession.CaptureCallback() {
                @Override
                public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                               @NonNull CaptureRequest request,
                                               @NonNull TotalCaptureResult result) {
                     Log.d(TAG, "HIRES_CAPTURE completed " + shotReader.getWidth() + "x" + shotReader.getHeight());
                     com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.mark("sensor", android.os.SystemClock.elapsedRealtime());
                     if (raw != null) {
                         synchronized (mVideoLock) {
                             if (mHiResRawShot == raw) {
                                 raw.result = result;
                                 finishHiResRawShot(raw);
                             }
                         }
                         return;
                     }
                    burst = false;
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                    takeQueuedHiResTap();
                }

                @Override
                public void onCaptureFailed(@NonNull CameraCaptureSession session,
                                            @NonNull CaptureRequest request,
                                            @NonNull CaptureFailure failure) {
                    burst = false;
                    mHiResSaver = null;
                    synchronized (mVideoLock) {
                        if (mImageReaderHiRes == shotReader) disableHiRes("capture failed: " + failure.getReason());
                    }
                    cameraEventsListener.onProcessingError("Hi-res capture failed: " + failure.getReason());
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                }
            }, mBackgroundHandler);
            return true;
        } catch (CameraAccessException | RuntimeException e) {
            Log.e(TAG, "Hi-res capture submission failed", e);
            burst = false;
            mHiResSaver = null;
            disableHiRes("capture submission failed: " + e);
            return false;
        }
    }

    /** Called under mVideoLock once either half of the single RAW capture arrives. */
    private void finishHiResRawShot(HiResRawShot shot) {
        if (shot.image == null || shot.result == null) return;
        Image image = shot.image;
        mHiResRawShot = null;
        try {
            Long timestamp = shot.result.get(CaptureResult.SENSOR_TIMESTAMP);
            if (timestamp == null || timestamp != image.getTimestamp()) {
                image.close();
                throw new IllegalStateException("RAW image did not match capture metadata");
            }
            mUnsavedStills.incrementAndGet();
            shot.hold.retain();
            if (shot.binned) {
                mHiResFramesHeld.incrementAndGet();
                HIRES_BIN_QUEUE.execute(() -> processBinnedRawShot(shot, image));
                // The sensor is free: the next shot need not wait for this one to be binned.
                burst = false;
                cameraEventsListener.onCaptureSequenceCompleted(null);
                takeQueuedHiResTap();
                return;
            }
            processExecutor.submit(() -> {
                Path temporary = null;
                try (Image owned = image;
                     android.hardware.camera2.DngCreator creator =
                             new android.hardware.camera2.DngCreator(shot.characteristics, shot.result)) {
                    creator.setOrientation(switch (shot.orientation) {
                        case 90 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90;
                        case 180 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180;
                        case 270 -> androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270;
                        default -> androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL;
                    });
                    Path output = ImagePath.newDNGFilePath();
                    temporary = SharedMediaOutput.createTemporary(output, ".dng");
                    if (shot.cell > 1) {
                        // The DNG declares RGGB, so a multi-cell frame is remosaiced to Bayer first.
                        ByteBuffer bayer = remosaicFullResolution(shot, owned);
                        try (var stream = Files.newOutputStream(temporary)) {
                            creator.writeByteBuffer(stream, new Size(owned.getWidth(), owned.getHeight()),
                                    bayer, 0);
                        } finally {
                            Allocator.free(bayer);
                        }
                    } else {
                        try (var stream = Files.newOutputStream(temporary)) {
                            creator.writeImage(stream, owned);
                        }
                    }
                    SharedMediaOutput.publish(temporary, output);
                    cameraEventsListener.notifyImageSavedStatus(true, output);
                } catch (IOException | RuntimeException error) {
                    Log.e(TAG, "Maximum-resolution DNG save failed", error);
                    cameraEventsListener.onProcessingError("Maximum-resolution DNG could not be saved");
                } finally {
                    if (temporary != null) {
                        try { Files.deleteIfExists(temporary); }
                        catch (IOException error) { Log.w(TAG, "DNG temporary could not be removed", error); }
                    }
                    shot.hold.release();
                    burst = false;
                    cameraEventsListener.onCaptureSequenceCompleted(null);
                    stillSaved();
                }
            });
        } catch (RuntimeException error) {
            image.close();
            burst = false;
            cameraEventsListener.onProcessingError(error.getMessage());
            cameraEventsListener.onCaptureSequenceCompleted(null);
            takeQueuedHiResTap();
        }
    }

    /** Black and white levels of a hi-res RAW shot (dynamic values when the HAL reports them). */
    private static int[] rawLevels(HiResRawShot shot) {
        int black = 64, white = 1023;
        float[] dynamicBlack = shot.result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL);
        android.hardware.camera2.params.BlackLevelPattern pattern =
                shot.characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN);
        if (dynamicBlack != null && dynamicBlack.length > 0) {
            float sum = 0;
            for (float v : dynamicBlack) sum += v;
            black = Math.round(sum / dynamicBlack.length);
        } else if (pattern != null) {
            black = Math.round((pattern.getOffsetForIndex(0, 0) + pattern.getOffsetForIndex(1, 0)
                    + pattern.getOffsetForIndex(0, 1) + pattern.getOffsetForIndex(1, 1)) / 4f);
        }
        Integer dynamicWhite = shot.result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL);
        Integer staticWhite = shot.characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL);
        if (dynamicWhite != null && dynamicWhite > black) white = dynamicWhite;
        else if (staticWhite != null && staticWhite > black) white = staticWhite;
        return new int[]{black, white};
    }

    private static boolean saveNativeCfaDebug() {
        try {
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(
                    PhotonCamera.getSettingsManagerStatic().getContext())
                    .getBoolean("pref_native_cfa_dng", false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Debug copy of the multi-cell frame with its true CFA, when enabled in developer settings. */
    private void maybeSaveNativeCfa(HiResRawShot shot, Image image, ShortBuffer samples, int stride) {
        if (!saveNativeCfaDebug()) return;
        int w = image.getWidth(), h = image.getHeight();
        ByteBuffer dense = image.getPlanes()[0].getBuffer();
        boolean copied = stride != w;
        if (copied) {
            dense = Allocator.allocate(w * h * 2);
            ShortBuffer d = dense.order(ByteOrder.nativeOrder()).asShortBuffer();
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) d.put(y * w + x, samples.get(y * stride + x));
        }
        try {
            Path path = ImagePath.newNativeCfaDngFilePath();
            boolean saved = ImageSaver.Util.saveNativeCfaRaw(path, dense, w, h, shot.characteristics,
                    shot.result, shot.orientation, shot.cell);
            Log.d(TAG, "NATIVE_CFA_DNG saved=" + saved + " " + path);
            if (saved) cameraEventsListener.notifyImageSavedStatus(true, path);
        } finally {
            if (copied) Allocator.free(dense);
        }
    }

    /** 200 MP: flat-fields and remosaics the 16-cell frame into a new RGGB Allocator buffer. */
    private ByteBuffer remosaicFullResolution(HiResRawShot shot, Image image) {
        long start = SystemClock.elapsedRealtime();
        int w = image.getWidth(), h = image.getHeight();
        Image.Plane plane = image.getPlanes()[0];
        int stride = plane.getRowStride() / 2;
        ShortBuffer in = plane.getBuffer().order(ByteOrder.nativeOrder()).asShortBuffer();
        int[] levels = rawLevels(shot);
        MultiCellCfa.Stats stats = MultiCellCfa.measure(in, w, h, stride, shot.cell, levels[0], levels[1]);
        maybeSaveNativeCfa(shot, image, in, stride);
        ByteBuffer out = Allocator.allocate(w * h * 2);
        long remosaicStart = SystemClock.elapsedRealtime();
        String engine;
        try {
            engine = RemosaicEngine.remosaic(in, w, h, stride, stats, levels[0], levels[1],
                    out.order(ByteOrder.nativeOrder()).asShortBuffer());
        } catch (RuntimeException | Error e) {
            Allocator.free(out);
            throw e;
        }
        Log.d(TAG, "REMOSAIC " + w + "x" + h + " cell=" + shot.cell + " black=" + levels[0]
                + " white=" + levels[1] + " means=" + Arrays.toString(stats.colorMean)
                + " engine=" + engine + " remosaic=" + (SystemClock.elapsedRealtime() - remosaicStart) + " ms"
                + " in " + (SystemClock.elapsedRealtime() - start) + " ms");
        return out;
    }

    /**
     * 50 MP: flat-fields the 16-cell 200 MP frame, bins each 2x2 sub-block (-> Quad-Bayer), frees
     * the camera buffer, remosaics Quad-Bayer to RGGB and runs the normal single-frame RAW pipeline
     * (JPEG/HEIC, plus the 50 MP DNG when FORMAT includes RAW).
     */
    private void processBinnedRawShot(HiResRawShot shot, Image image) {
        ImageFrame frame = null;
        try {
            try {
                frame = binnedFrame(shot, image);
            } finally {
                image.close();
                shot.hold.release();
                mHiResFramesHeld.decrementAndGet();
                takeQueuedHiResTap();
            }

            ArrayList<ImageFrame> frames = new ArrayList<>();
            frames.add(frame);
            ArrayList<TotalCaptureResult> results = new ArrayList<>();
            results.add(shot.result);
            frame = null;
            saveStill(() -> runPreparedRawFrames(shot, frames, results));
        } catch (RuntimeException | OutOfMemoryError error) {
            Log.e(TAG, "Binned 50 MP processing failed", error);
            cameraEventsListener.onProcessingError("50 MP processing failed: " + error);
        } finally {
            if (frame != null) frame.close();
            stillSaved();
        }
    }

    /** Bins the 16-cell 200 MP frame to Quad-Bayer, closes the image, and remosaics to a 50 MP RGGB frame. */
    private ImageFrame binnedFrame(HiResRawShot shot, Image image) {
        long start = SystemClock.elapsedRealtime();
        int inW = image.getWidth(), inH = image.getHeight();
        Image.Plane plane = image.getPlanes()[0];
        if (plane.getPixelStride() != 2) throw new IllegalStateException("Unexpected RAW pixel stride");
        int stride = plane.getRowStride() / 2;
        ShortBuffer in = plane.getBuffer().order(ByteOrder.nativeOrder()).asShortBuffer();
        int[] levels = rawLevels(shot);
        int cell = Math.max(2, shot.cell);
        MultiCellCfa.Stats stats = MultiCellCfa.measure(in, inW, inH, stride, cell, levels[0], levels[1]);
        maybeSaveNativeCfa(shot, image, in, stride);
        int outW = (inW / 2) & ~(cell - 1), outH = (inH / 2) & ~(cell - 1);
        ByteBuffer quad = Allocator.allocate(outW * outH * 2);
        ByteBuffer out;
        String binEngine, remosaicEngine;
        long binMs, remosaicMs;
        try {
            ShortBuffer q = quad.order(ByteOrder.nativeOrder()).asShortBuffer();
            long t0 = SystemClock.elapsedRealtime();
            binEngine = RemosaicEngine.binCells(in, outW * 2, outH * 2, stride, stats, levels[0], levels[1], q);
            binMs = SystemClock.elapsedRealtime() - t0;
            image.close();
            out = Allocator.allocate(outW * outH * 2);
            try {
                t0 = SystemClock.elapsedRealtime();
                remosaicEngine = RemosaicEngine.remosaic(q, outW, outH, outW, MultiCellCfa.binned(stats), levels[0], levels[1],
                        out.order(ByteOrder.nativeOrder()).asShortBuffer());
                remosaicMs = SystemClock.elapsedRealtime() - t0;
            } catch (RuntimeException | Error e) {
                Allocator.free(out);
                throw e;
            }
        } finally {
            Allocator.free(quad);
        }
        long timestamp = shot.result.get(CaptureResult.SENSOR_TIMESTAMP);
        Log.d(TAG, "HIRES_BINNED " + inW + "x" + inH + " -> " + outW + "x" + outH
                + " bin=" + binEngine + " " + binMs + " ms remosaic=" + remosaicEngine + " " + remosaicMs + " ms in "
                + (SystemClock.elapsedRealtime() - start) + " ms");
        return ImageFrame.wrap(out, outW, outH, timestamp);
    }

    /** Runs prepared 50 MP frames (capture order, frame 0 metered) through the normal RAW pipeline. */
    private void runPreparedRawFrames(HiResRawShot shot, ArrayList<ImageFrame> frames,
                                      ArrayList<TotalCaptureResult> results) {
        ArrayList<IsoExpoSelector.ExpoPair> pairs = new ArrayList<>();
        HashMap<Long, Double> exposures = new HashMap<>();
        ArrayList<GyroBurst> shakiness = new ArrayList<>();
        for (int i = 0; i < frames.size(); i++) {
            TotalCaptureResult result = results.get(i);
            Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
            long time = exposure == null ? 0 : exposure;
            int sensitivity = iso == null ? 0 : iso;
            pairs.add(new IsoExpoSelector.ExpoPair(time, time, time,
                    sensitivity, sensitivity, sensitivity, sensitivity));
            exposures.put(frames.get(i).getTimestamp(), Math.max(1e-9, time * (double) Math.max(1, sensitivity)));
            shakiness.add(new GyroBurst(1));
        }
        TotalCaptureResult reference = results.get(0);
        try {
            ImageSaver saver = new ImageSaver(cameraEventsListener);
            saver.keepOwnFrames();
            saver.addPreparedRawFrames(frames);
            saver.setShotSettings(shot.settings.withFrames(pairs));
            saver.runRaw(shot.characteristics, reference, reference.getRequest(), shakiness,
                    shot.orientation, exposures);
        } catch (RuntimeException | OutOfMemoryError error) {
            Log.e(TAG, "50 MP processing failed", error);
            cameraEventsListener.onProcessingError("50 MP processing failed: " + error);
        }
    }

    private HiResBracket mHiResBracket;
    /** Set while a bracket is still being merged, so a second one cannot double the memory peak. */
    private volatile boolean mHiResBracketBusy;

    /**
     * 50/200 MP EV bracket. Frames are processed one at a time as they arrive (the camera buffer is
     * released after binning or remosaic) on a private serial worker, so frame 0 (metered) is the
     * merge reference.
     */
    private static final class HiResBracket {
        final CameraCharacteristics characteristics;
        final int orientation;
        final boolean binned;
        final int cell;
        final int frames;
        final double[] planned;
        final HashMap<Long, TotalCaptureResult> results = new HashMap<>();
        final HashMap<Long, Image> images = new HashMap<>();
        final ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        int delivered;
        volatile boolean failed;
        /** Under mVideoLock: images acquired and not yet closed, and arrivals waiting for a slot. */
        int held, deferredArrivals;
        ImageReader reader;
        final ReaderHold hold;
        final ShotSettings settings;
        String debugBase;
        // Worker-thread state.
        final ArrayList<ImageFrame> binnedFrames = new ArrayList<>();
        final ArrayList<TotalCaptureResult> ordered = new ArrayList<>();
        HdrRawMerge.Plan plan;
        ByteBuffer reference;
        ByteBuffer weights;
        double meteredProduct;
        int width, height;

        HiResBracket(CameraCharacteristics characteristics, int orientation, boolean binned, int cell,
                     double[] planned, ReaderHold hold,
                     ShotSettings settings) {
            this.hold = hold;
            this.settings = settings;
            this.characteristics = characteristics;
            this.orientation = orientation;
            this.binned = binned;
            this.cell = cell;
            this.frames = planned.length;
            this.planned = planned;
        }

        HiResRawShot shot(Image image, TotalCaptureResult result) {
            HiResRawShot shot = new HiResRawShot(characteristics, orientation, binned, cell, hold, settings);
            shot.image = image;
            shot.result = result;
            return shot;
        }

        void release() {
            for (ImageFrame f : binnedFrames) f.close();
            binnedFrames.clear();
            if (reference != null) Allocator.free(reference);
            if (weights != null) Allocator.free(weights);
            reference = null;
            weights = null;
        }
    }

    private static double exposureProduct(CaptureResult result) {
        Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        return Math.max(1e-9, (exposure == null ? 0 : exposure) * (double) (iso == null ? 0 : iso));
    }

    /** Submits the EV-bracketed burst on the hi-res RAW reader; b is the prepared still request. */
    private boolean captureHiResBracket(ImageReader reader, CaptureRequest.Builder b) throws CameraAccessException {
        CameraCharacteristics chars = mCameraCharacteristics;
        Range<Long> expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
        Range<Integer> isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        Long maxFrameDuration = chars.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION);
        int n = EvBracket.hiResFrames(PreferenceKeys.getFixedStillFrames());
        long[][] plan = EvBracket.plan(n, mPreviewExposureTime, mPreviewIso,
                expRange == null ? 1 : expRange.getLower(), expRange == null ? Long.MAX_VALUE : expRange.getUpper(),
                isoRange == null ? 1 : isoRange.getLower(), isoRange == null ? Integer.MAX_VALUE : isoRange.getUpper());
        double[] planned = new double[n];
        List<CaptureRequest> requests = new ArrayList<>();
        b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF);
        for (int i = 0; i < n; i++) {
            planned[i] = (plan[i][0] * (double) plan[i][1]) / (plan[0][0] * (double) plan[0][1]);
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, plan[i][0]);
            b.set(CaptureRequest.SENSOR_SENSITIVITY, (int) plan[i][1]);
            long duration = Math.max(100_000_000L, plan[i][0]);
            if (maxFrameDuration == null || duration <= maxFrameDuration) {
                b.set(CaptureRequest.SENSOR_FRAME_DURATION, duration);
            }
            requests.add(b.build());
        }
        final HiResBracket bracket = new HiResBracket(chars, cameraRotation, mHiResBinned, mHiResCell, planned,
                mHiResHold, ShotSettings.capture());
        bracket.reader = reader;
        Log.d(TAG, "HIRES_BRACKET frames=" + n + " binned=" + bracket.binned + " plan=" + Arrays.deepToString(plan));
        final ImageReader shotReader = reader;
        synchronized (mVideoLock) {
            mHiResBracket = bracket;
            mHiResBracketBusy = true;
            scheduleBracketTimeout(bracket);
        }
        mMeasuredFrameCnt = n;
        cameraEventsListener.onCaptureStillPictureStarted("CaptureStarted!");
        cameraEventsListener.onBurstPrepared(null);
        burst = true;
        mCaptureSession.captureBurst(requests, new CameraCaptureSession.CaptureCallback() {
            @Override
            public void onCaptureStarted(@NonNull CameraCaptureSession session, @NonNull CaptureRequest request,
                                         long timestamp, long frameNumber) {
                cameraEventsListener.onFrameCaptureStarted(null);
            }

            @Override
            public void onCaptureCompleted(@NonNull CameraCaptureSession session,
                                           @NonNull CaptureRequest request,
                                           @NonNull TotalCaptureResult result) {
                com.particlesdevs.photoncamera.util.ShutterTimeline.STILL.mark("sensor", android.os.SystemClock.elapsedRealtime());
                synchronized (mVideoLock) {
                    if (mHiResBracket != bracket) return;
                    Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (timestamp == null) {
                        abortHiResBracket(bracket, "RAW bracket result without timestamp");
                        return;
                    }
                    Image image = bracket.images.remove(timestamp);
                    if (image == null) bracket.results.put(timestamp, result);
                    else deliverBracketFrame(bracket, image, result);
                }
            }

            @Override
            public void onCaptureFailed(@NonNull CameraCaptureSession session,
                                        @NonNull CaptureRequest request,
                                        @NonNull CaptureFailure failure) {
                synchronized (mVideoLock) {
                    if (mHiResBracket != bracket) return;
                    abortHiResBracket(bracket, "bracket capture failed: " + failure.getReason());
                    if (mImageReaderHiRes == shotReader) disableHiRes("capture failed: " + failure.getReason());
                }
                cameraEventsListener.onProcessingError("Hi-res capture failed: " + failure.getReason());
            }
        }, mBackgroundHandler);
        return true;
    }

    /** Per-frame wait; a 200 MP frame may wait behind the previous frame's remosaic and merge. */
    private static final long BRACKET_FRAME_TIMEOUT_MS = 45_000;

    private void scheduleBracketTimeout(HiResBracket bracket) {
        final int delivered = bracket.delivered;
        mBackgroundHandler.postDelayed(() -> {
            synchronized (mVideoLock) {
                if (mHiResBracket != bracket || bracket.delivered != delivered) return;
                abortHiResBracket(bracket, "RAW bracket frame or metadata timed out");
                disableHiRes("RAW frame or metadata timed out");
            }
        }, BRACKET_FRAME_TIMEOUT_MS);
    }

    /** Under mVideoLock: one image matched its result; hands it to the bracket worker. */
    private void deliverBracketFrame(HiResBracket bracket, Image image, TotalCaptureResult result) {
        int index = bracket.delivered++;
        HiResRawShot shot = bracket.shot(image, result);
        Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        cameraEventsListener.onFrameCaptureCompleted(new TimerFrameCountViewModel.FrameCntTime(
                bracket.delivered, bracket.frames, exposure == null ? 100 : exposure));
        bracket.hold.retain();
        try {
            bracket.worker.submit(() -> processBracketFrame(bracket, shot, index));
        } catch (RuntimeException e) {
            image.close();
            bracket.hold.release();
            abortHiResBracket(bracket, "bracket worker rejected frame: " + e);
            return;
        }
        if (bracket.delivered < bracket.frames) {
            scheduleBracketTimeout(bracket);
            return;
        }
        mHiResBracket = null;
        bracket.worker.submit(() -> finishHiResBracket(bracket));
        bracket.worker.shutdown();
    }

    /** Under mVideoLock: drops the bracket, closes held images and frees buffers on the worker. */
    private void abortHiResBracket(HiResBracket bracket, String reason) {
        Log.w(TAG, "HIRES_BRACKET aborted: " + reason);
        bracket.failed = true;
        if (mHiResBracket == bracket) mHiResBracket = null;
        for (Image image : bracket.images.values()) image.close();
        bracket.images.clear();
        bracket.results.clear();
        try {
            bracket.worker.submit(() -> {
                bracket.release();
                mHiResBracketBusy = false;
                burst = false;
                cameraEventsListener.onCaptureSequenceCompleted(null);
                takeQueuedHiResTap();
            });
            bracket.worker.shutdown();
        } catch (RuntimeException alreadyFinishing) {
            Log.w(TAG, "HIRES_BRACKET worker already shut down");
        }
    }

    /** Worker: bins (50 MP) or remosaics and merges (200 MP) one frame and releases its image. */
    private void processBracketFrame(HiResBracket bracket, HiResRawShot shot, int index) {
        Image image = shot.image;
        try {
            if (bracket.failed) return;
            long start = SystemClock.elapsedRealtime();
            if (index == 0) bracket.meteredProduct = exposureProduct(shot.result);
            if (bracket.binned) {
                bracket.binnedFrames.add(binnedFrame(shot, image));
                bracket.ordered.add(shot.result);
                return;
            }
            int[] levels = rawLevels(shot);
            int w = image.getWidth(), h = image.getHeight();
            ByteBuffer bayer = denseBayer(shot, image);
            image.close();
            releaseBracketSlot(bracket, shot);
            int count = w * h;
            double[] edge = HdrRawMerge.edgeMeans(bayer.order(ByteOrder.nativeOrder()).asShortBuffer(), w, h, 300);
            Log.d(TAG, "HIRES_BRACKET frame " + index + " right300 mean=" + Math.round(edge[0])
                    + " left-of-it mean=" + Math.round(edge[1]));
            if (developerSwitch("pref_bracket_frame_dngs")) {
                if (index == 0) bracket.debugBase = ImagePath.newImageBaseName();
                saveBracketFrameDng(shot, bayer, w, h, bracket.debugBase, index);
            }
            if (index == 0) {
                bracket.width = w;
                bracket.height = h;
                bracket.reference = bayer;
                bracket.ordered.add(shot.result);
                bracket.plan = new HdrRawMerge.Plan(levels[0], levels[1], bracket.planned);
                double[] noise = HdrRawMerge.noiseModelDn(noiseProfile(shot.result), levels[0], levels[1]);
                boolean ghost = developerSwitch("pref_hdr_ghost_reject");
                if (ghost && noise != null) bracket.plan.withNoise(noise[0], noise[1]);
                Log.d(TAG, "HIRES_BRACKET noise model a=" + (noise == null ? "n/a" : noise[0])
                        + " b=" + (noise == null ? "n/a" : noise[1]) + " ghostReject=" + (ghost && noise != null));
                bracket.weights = Allocator.allocate(count);
                HdrRawMerge.initReference(bracket.plan,
                        bayer.order(ByteOrder.nativeOrder()).asShortBuffer(), bracket.weights, w, h);
            } else {
                try {
                    if (w != bracket.width || h != bracket.height || bracket.reference == null) {
                        throw new IllegalStateException("Bracket frame size changed");
                    }
                    double multiplier = exposureProduct(shot.result) / bracket.meteredProduct;
                    HdrRawMerge.merge(bracket.plan, bracket.reference.order(ByteOrder.nativeOrder()).asShortBuffer(),
                            bracket.weights, bayer.order(ByteOrder.nativeOrder()).asShortBuffer(),
                            levels[0], levels[1], multiplier, w, h);
                    Log.d(TAG, "HIRES_BRACKET merged frame " + index + " x" + multiplier);
                } finally {
                    Allocator.free(bayer);
                }
            }
            Log.d(TAG, "HIRES_BRACKET frame " + index + " in " + (SystemClock.elapsedRealtime() - start) + " ms");
        } catch (RuntimeException | OutOfMemoryError error) {
            Log.e(TAG, "Hi-res bracket frame failed", error);
            bracket.failed = true;
            showToast("Hi-res bracket failed: " + error.getMessage());
            cameraEventsListener.onProcessingError("Hi-res bracket failed: " + error);
        } finally {
            image.close();
            releaseBracketSlot(bracket, shot);
        }
    }

    private static boolean developerSwitch(String key) {
        try {
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(
                    PhotonCamera.getSettingsManagerStatic().getContext()).getBoolean(key, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Flattened Camera2 SENSOR_NOISE_PROFILE (S, O per CFA channel), or null. */
    private static double[] noiseProfile(CaptureResult result) {
        android.util.Pair<Double, Double>[] pairs = result.get(CaptureResult.SENSOR_NOISE_PROFILE);
        if (pairs == null || pairs.length == 0) return null;
        double[] out = new double[pairs.length * 2];
        for (int i = 0; i < pairs.length; i++) {
            out[2 * i] = pairs[i].first;
            out[2 * i + 1] = pairs[i].second;
        }
        return out;
    }

    /** Developer option: one remosaiced bracket frame as its own DNG (frame metadata, RGGB). */
    private void saveBracketFrameDng(HiResRawShot shot, ByteBuffer bayer, int w, int h, String base, int index) {
        Path temporary = null;
        try (android.hardware.camera2.DngCreator creator =
                     new android.hardware.camera2.DngCreator(shot.characteristics, shot.result)) {
            Path output = ImagePath.newBracketFrameDngFilePath(base, index);
            temporary = SharedMediaOutput.createTemporary(output, ".dng");
            bayer.position(0);
            try (var stream = Files.newOutputStream(temporary)) {
                creator.writeByteBuffer(stream, new Size(w, h), bayer, 0);
            }
            bayer.position(0);
            SharedMediaOutput.publish(temporary, output);
            Log.d(TAG, "HIRES_BRACKET frame " + index + " DNG " + output);
            cameraEventsListener.notifyImageSavedStatus(true, output);
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Bracket frame DNG failed", error);
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) { }
            }
        }
    }

    /** Worker: the frame's camera image is closed; frees its reader slot and replays a waiting arrival. */
    private void releaseBracketSlot(HiResBracket bracket, HiResRawShot shot) {
        synchronized (mVideoLock) {
            if (shot.slotReleased) return;
            shot.slotReleased = true;
            bracket.hold.release();
            bracket.held = Math.max(0, bracket.held - 1);
            if (bracket.deferredArrivals > 0 && mBackgroundHandler != null) {
                bracket.deferredArrivals--;
                ImageReader reader = bracket.reader;
                mBackgroundHandler.post(() -> onHiResImageAvailable(reader));
            }
        }
    }

    /** Worker: all frames are in; writes the 200 MP merged DNG or runs the 50 MP HDRX merge. */
    private void finishHiResBracket(HiResBracket bracket) {
        boolean completed = false;
        Path temporary = null;
        try {
            if (bracket.failed) return;
            HiResRawShot shot = bracket.shot(null, bracket.ordered.get(0));
            if (bracket.binned) {
                ArrayList<ImageFrame> frames = new ArrayList<>(bracket.binnedFrames);
                bracket.binnedFrames.clear();
                mHiResBracketBusy = false;
                burst = false;
                cameraEventsListener.onCaptureSequenceCompleted(null);
                completed = true;
                saveStill(() -> runPreparedRawFrames(shot, frames, bracket.ordered));
                return;
            }
            com.particlesdevs.photoncamera.processing.render.Parameters parameters =
                    new com.particlesdevs.photoncamera.processing.render.Parameters();
            parameters.FillConstParameters(bracket.characteristics, new Point(bracket.width, bracket.height));
            Integer iso = shot.result.get(CaptureResult.SENSOR_SENSITIVITY);
            parameters.FillDynamicParameters(shot.result, null, iso == null ? 100 : iso);
            parameters.cameraRotation = bracket.orientation;
            parameters.whiteLevel = bracket.plan.outWhite;
            for (int i = 0; i < parameters.blackLevel.length; i++) parameters.blackLevel[i] = bracket.plan.outBlack;
            Path output = ImagePath.newDNGFilePath();
            temporary = SharedMediaOutput.createTemporary(output, ".dng");
            if (!ImageSaver.Util.saveSingleRaw(temporary, bracket.reference, parameters)) {
                throw new IOException("DNG writer failed");
            }
            SharedMediaOutput.publish(temporary, output);
            Log.d(TAG, "HIRES_BRACKET DNG " + bracket.width + "x" + bracket.height + " black=" + bracket.plan.outBlack
                    + " white=" + bracket.plan.outWhite + " scale=" + bracket.plan.scale);
            cameraEventsListener.notifyImageSavedStatus(true, output);
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            Log.e(TAG, "Hi-res bracket save failed", error);
            cameraEventsListener.onProcessingError("Hi-res bracket could not be saved: " + error);
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); }
                catch (IOException error) { Log.w(TAG, "DNG temporary could not be removed", error); }
            }
            bracket.release();
            mHiResBracketBusy = false;
            if (!completed) {
                burst = false;
                cameraEventsListener.onCaptureSequenceCompleted(null);
            }
            takeQueuedHiResTap();
        }
    }

    /** 200 MP frame as a dense RGGB Allocator buffer (remosaiced when multi-cell). */
    private ByteBuffer denseBayer(HiResRawShot shot, Image image) {
        if (shot.cell > 1) return remosaicFullResolution(shot, image);
        int w = image.getWidth(), h = image.getHeight();
        Image.Plane plane = image.getPlanes()[0];
        int stride = plane.getRowStride() / 2;
        ShortBuffer in = plane.getBuffer().order(ByteOrder.nativeOrder()).asShortBuffer();
        ByteBuffer out = Allocator.allocate(w * h * 2);
        ShortBuffer o = out.order(ByteOrder.nativeOrder()).asShortBuffer();
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) o.put(y * w + x, in.get(y * stride + x));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static <T> void copyKey(CaptureRequest.Builder to, CaptureRequest.Builder from,
                                    CaptureRequest.Key<?> key) {
        T value = (T) from.get(key);
        if (value != null) to.set((CaptureRequest.Key<T>) key, value);
    }

    private Size selectedPhotoOutputSize(Size automatic, Size[] supported) {
        PhotoResolutionOptions.Parsed saved = PhotoResolutionOptions.parse(PreferenceKeys.getPhotoResolution());
        // Maximum-resolution entries use their own JPEG stream; the RAW stream stays binned.
        if (saved.maxRes || PhotoResolutionOptions.NATIVE.equals(saved.sizeId)) return automatic;
        if (supported != null) {
            for (Size size : supported) if (size.toString().equals(saved.sizeId)) return size;
        }
        Log.w(TAG, "Requested photo resolution unavailable; retaining native automatic output");
        showToast(PhotonCamera.getStringStatic(R.string.quick_resolution_fallback));
        return automatic;
    }

    public void setPreviewAEModeRebuild(int aeMode) {
        setAEMode(mPreviewRequestBuilder, aeMode);
        rebuildPreviewBuilder();
    }

    public void applyFpsRange() {
        if (mPreviewRequestBuilder == null) return;
        PhotonCamera.getSettings().fpsMode = PreferenceKeys.getFpsMode();
        com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops.setVideoFps(
                isVideoMode() ? VideoModeSupport.fpsForMode(PhotonCamera.getSettings().fpsMode) : 0);
        mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, getSelectedFpsRange());
        rebuildPreviewBuilder();
    }

    private int videoStabilizationRequestMode() {
        if (PreferenceKeys.isEisPhotoOn() && !mHighSpeedRecording) {
            return preferredVideoStabilizationMode();
        }
        return CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF;
    }

    /**
     * Prefers PREVIEW_STABILIZATION (API 33+, mode 2) when advertised by the HAL so both
     * the live preview and the recorded stream are stabilized by CamX; falls back to ON (1).
     */
    private int preferredVideoStabilizationMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && mCameraCharacteristics != null) {
            int[] modes = mCameraCharacteristics.get(
                    CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
            if (modes != null) {
                for (int m : modes) {
                    if (m == CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION) {
                        return CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION;
                    }
                }
            }
        }
        return CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON;
    }

    public void applyVideoStabilization() {
        if (mPreviewRequestBuilder == null) return;
        if (!isVideoMode() && !mIsRecordingVideo) return;
        try {
            applyOisMode(mPreviewRequestBuilder, false);
            mPreviewRequestBuilder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                    videoStabilizationRequestMode());
        } catch (Exception e) {
            Log.w(TAG, "applyVideoStabilization failed", e);
            return;
        }
        rebuildPreviewBuilder();
    }

    public void applyAeMetering() {
        if (mPreviewRequestBuilder == null) return;
        applyAeMeteringRegions(mPreviewRequestBuilder);
        rebuildPreviewBuilder();
    }

    private void applyAeMeteringRegions(CaptureRequest.Builder builder) {
        if (builder == mPreviewRequestBuilder && mPreviewMeteringAF != null && mPreviewMeteringAF.length > 0
                && mPreviewMeteringAF[0].getMeteringWeight() > 0 && !PreferenceKeys.isPersonAf()
                && FocusSettings.divisor(PreferenceKeys.getAfRegionPolicy()) > 0) {
            meterArea(builder, mPreviewMeteringAF);
            return;
        }
        int mode = PreferenceKeys.getAeMeteringStd();
        Log.d(TAG, "applyAeMeteringRegions mode:" + mode);
        MeteringRectangle[] rectangles = getAEMeteringRectangles(mode);
        if (mode == -1) {
            rectangles = mInitialMeteringAE;
        }
        Integer maxAeRegions = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
        if (maxAeRegions != null && maxAeRegions > 0) {
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, rectangles);
            if (builder == mPreviewRequestBuilder) {
                mPreviewMeteringAE = rectangles;
            }
        }
    }

    private MeteringRectangle[] getAEMeteringRectangles(int mode) {
        Rect activeArray = mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (activeArray == null) return null;

        int width = activeArray.width();
        int height = activeArray.height();

        switch (mode) {
            case 0: // Center Weighted
                Integer maxRegionsObj = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
                int maxRegions = maxRegionsObj != null ? maxRegionsObj : 0;
                if (maxRegions >= 3) {
                    // Concentric overlapping rectangles
                    // 1. Large Base: 70%, Weight: 200
                    int w1 = (int) (width * 0.70);
                    int h1 = (int) (height * 0.70);
                    int x1 = (width - w1) / 2;
                    int y1 = (height - h1) / 2;

                    // 2. Medium Core: 45%, Weight: 300
                    int w2 = (int) (width * 0.45);
                    int h2 = (int) (height * 0.45);
                    int x2 = (width - w2) / 2;
                    int y2 = (height - h2) / 2;

                    // 3. Small Center: 20%, Weight: 500
                    int w3 = (int) (width * 0.20);
                    int h3 = (int) (height * 0.20);
                    int x3 = (width - w3) / 2;
                    int y3 = (height - h3) / 2;

                    return new MeteringRectangle[]{
                            new MeteringRectangle(x1, y1, w1, h1, 200),
                            new MeteringRectangle(x2, y2, w2, h2, 300),
                            new MeteringRectangle(x3, y3, w3, h3, 500)
                    };
                } else {
                    // Fallback: single large center rectangle (60%)
                    int cwWidth = (int) (width * 0.60);
                    int cwHeight = (int) (height * 0.60);
                    int cwX = (width - cwWidth) / 2;
                    int cwY = (height - cwHeight) / 2;
                    return new MeteringRectangle[]{new MeteringRectangle(cwX, cwY, cwWidth, cwHeight, MeteringRectangle.METERING_WEIGHT_MAX)};
                }
            case 1: // Frame Average
                // Full active array
                return new MeteringRectangle[]{new MeteringRectangle(0, 0, width, height, MeteringRectangle.METERING_WEIGHT_MAX)};
            case 2: // Spot Metering
                // Approximately 2.5% of the sensor area (sqrt(0.025) ≈ 0.158)
                int sWidth = (int) (width * 0.158);
                int sHeight = (int) (height * 0.158);
                int sX = (width - sWidth) / 2;
                int sY = (height - sHeight) / 2;
                return new MeteringRectangle[]{new MeteringRectangle(sX, sY, sWidth, sHeight, MeteringRectangle.METERING_WEIGHT_MAX)};
            default:
                return null;
        }
    }

    public void resetPreviewAEMode() {
        setAEMode(mPreviewRequestBuilder, PreferenceKeys.getAeMode());
    }

    /**
     * @param requestBuilder CaptureRequest.Builder
     * @param aeMode         possible values = 0, 1, 2, 3
     */
    private void setAEMode(CaptureRequest.Builder requestBuilder, int aeMode) {
        if (requestBuilder != null) {
            if (mFlashSupported) {
                requestBuilder.set(CONTROL_AE_MODE, Math.max(aeMode, 1));//here AE_MODE will never be OFF(0)

                //if PreferenceKeys.getAeMode() returns zero, we set the FLASH_MODE_TORCH instead of setting AE_MODE to OFF(0)
                requestBuilder.set(CaptureRequest.FLASH_MODE,
                        aeMode == 0 ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
            } else {
                requestBuilder.set(CONTROL_AE_MODE, CONTROL_AE_MODE_ON);
                requestBuilder.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_OFF);
            }
        }
    }

    private void setAFMode(CaptureRequest.Builder builder, int afMode) {
        if (builder != null) {
            if (safePreviewWithoutRaw) {
                applyRawlessProviderAutofocus(builder);
                return;
            }
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, builder.get(CONTROL_AF_REGIONS));
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, builder.get(CONTROL_AE_REGIONS));
            builder.set(CaptureRequest.CONTROL_AF_MODE, afMode);
        }
    }

    /**
     * Start the timer for the pre-capture sequence.
     * <p/>
     * Call this only with { #mCameraStateLock} held.
     */
    private void startTimerLocked() {
        mCaptureTimer = SystemClock.elapsedRealtime();
    }

    /**
     * Check if the timer for the pre-capture sequence has been hit.
     * <p/>
     * Call this only with { #mCameraStateLock} held.
     *
     * @return true if the timeout occurred.
     */
    private boolean hitTimeoutLocked() {
        return (SystemClock.elapsedRealtime() - mCaptureTimer) > PRECAPTURE_TIMEOUT_MS;
    }

    public void callUnlimitedEnd() {
        synchronized (mVideoLock) {
            RawCaptureOwner owner = mRawCaptureOwner;
            if (owner != null && mRawStoppingOwner == owner) return;
            if (owner != null && owner.state() == RawCaptureOwner.State.RECORDING
                    && onUnlimited && unlimitedStarted && mCaptureSession != null
                    && mRawCaptureSequenceId >= 0) {
                mRawStoppingOwner = owner;
                mRawStopDeadline = () -> {
                    synchronized (mVideoLock) {
                        if (mRawStoppingOwner == owner)
                            failRawCapture(owner, new IllegalStateException(
                                    "RAW final capture results did not complete before Stop deadline"));
                    }
                };
                try {
                    if (!mMainHandler.postDelayed(mRawStopDeadline, 1000))
                        throw new IllegalStateException("RAW Stop deadline was not accepted");
                    // Finish in-flight results before closing metadata admission; abort discards them.
                    mCaptureSession.stopRepeating();
                } catch (CameraAccessException | IllegalStateException error) {
                    failRawCapture(owner, error);
                }
                showToast(PhotonCamera.getStringStatic(R.string.raw_capture_saving));
                return;
            }
            if (owner != null && owner.state() != RawCaptureOwner.State.RETIRED) {
                retireRawCapture();
                showToast(PhotonCamera.getStringStatic(R.string.raw_capture_saving));
            } else {
                onUnlimited = false;
                final ImageSaver saver = mImageSaver;
                Handler endH = mBackgroundHandler;
                if (endH != null) endH.post(saver::processEnd);
                unlimitedStarted = false;
            }
            if (mCaptureSession != null) {
                try {
                    mCaptureSession.stopRepeating();
                } catch (CameraAccessException | IllegalStateException error) {
                    Log.e(TAG, "Continuous producer stop failed", error);
                }
            }
            abortCaptures();
            if (isCameraResumed && !mSubjectClosing) createCameraPreviewSession(false);
        }
    }

    private boolean finishRawStop(RawCaptureOwner owner, CameraCaptureSession session, int sequenceId) {
        synchronized (mVideoLock) {
            if (mRawStoppingOwner != owner || mRawCaptureOwner != owner
                    || session != mCaptureSession || sequenceId != mRawCaptureSequenceId)
                return false;
            retireRawCapture();
            if (isCameraResumed && !mSubjectClosing) createCameraPreviewSession(false);
            return true;
        }
    }

    private void retireRawCapture() {
        synchronized (mVideoLock) {
            mRawStartOwnership = null;
            mRawStoppingOwner = null;
            mRawCaptureSequenceId = -1;
            if (mRawStopDeadline != null) {
                mMainHandler.removeCallbacks(mRawStopDeadline);
                mRawStopDeadline = null;
            }
            RawCaptureOwner owner = mRawCaptureOwner;
            if (owner == null) return;
            onUnlimited = false;
            unlimitedStarted = false;
            burst = false;
            owner.retire();
        }
    }

    private void closeRawReader() {
        ImageReader reader = mImageReaderRaw;
        if (reader == null) return;
        mImageReaderRaw = null;
        reader.setOnImageAvailableListener(null, null);
        if (reader == intervalReader && intervalCapture.pending()) {
            retiringIntervalReader = reader;
            return;
        }
        RawCaptureOwner owner = mRawCaptureOwner;
        if (owner != null && owner.deferReaderClose(reader, reader::close)) {
            retireRawCapture();
        } else reader.close();
    }

    private void failRawCapture(RawCaptureOwner owner, Exception error) {
        synchronized (mVideoLock) {
            if (mRawCaptureOwner != owner || !onUnlimited) return;
            Log.e(TAG, "RAW capture failed; queued frames still retiring", error);
            retireRawCapture();
            abortCaptures();
            runOnMain(() -> cameraEventsListener.onContinuousCaptureStartFailed(
                    PhotonCamera.getStringStatic(R.string.raw_capture_failed)));
            if (isCameraResumed && !mSubjectClosing && mCaptureSession != null)
                createCameraPreviewSession(false);
        }
    }

    public boolean callUnlimitedStart() {
        synchronized (mVideoLock) {
            if (safePreviewWithoutRaw) {
                Log.w(TAG, "CONTINUOUS_CAPTURE unavailable during RAW-less provider recovery");
                showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_not_ready));
                return false;
            }
            if (DiagnosticWriteScope.blocksSetup() || mSubjectClosing || !isCameraResumed
                    || mCameraDevice == null || mCaptureSession == null || mPreviewRequestBuilder == null
                    || mImageReaderRaw == null || mBackgroundHandler == null
                    || mCameraOpening.get() || lensSwitchScheduler.isActive()) {
                Log.w(TAG, "CONTINUOUS_CAPTURE rejected reason=1");
                showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_not_ready));
                return false;
            }
            if (onUnlimited || burst || isProcessing || mVideoAttempt != null || RawCaptureOwner.busy()
                    || IntervalCaptureSequence.processBusy()
                    || mState != STATE_PREVIEW
                    || (activeNightSaver != null && activeNightSaver.hasPendingNightCapture())) {
                Log.w(TAG, "CONTINUOUS_CAPTURE rejected reason=2");
                showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_busy));
                return false;
            }
            if (PhotonCamera.getSettings().selectedMode == CameraMode.RAWVIDEO) {
                mRawCaptureOwner = RawCaptureOwner.acquire(error -> {
                    Log.e(TAG, "RAW drain unresolved; new recording remains blocked", error);
                    PhotonCamera.showToast(R.string.raw_capture_drain_unresolved);
                });
                if (mRawCaptureOwner == null) {
                    showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_busy));
                    return false;
                }
                mRawCallbackOwner = mBackgroundThread;
                mRawStartOwnership = new RawStartOwnership(mRawCaptureOwner, mCameraDevice,
                        mCaptureSession, mPreviewRequestBuilder, openToken.get());
            }
            onUnlimited = true;
            try {
                takePicture();
                return onUnlimited;
            } catch (IllegalStateException | IllegalArgumentException error) {
                onUnlimited = false;
                retireRawCapture();
                Log.e(TAG, "CONTINUOUS_CAPTURE failed before submission", error);
                showToast(PhotonCamera.getStringStatic(R.string.continuous_capture_start_failed));
                return false;
            }
        }
    }

    private boolean ownsRawStart(RawStartOwnership expected) {
        synchronized (mVideoLock) {
            return expected != null && mRawStartOwnership == expected && mRawCaptureOwner == expected.owner
                    && onUnlimited && isCameraResumed && !mSubjectClosing
                    && expected.device == mCameraDevice && expected.session == mCaptureSession
                    && expected.builder == mPreviewRequestBuilder && expected.token == openToken.get()
                    && expected.owner.state() == RawCaptureOwner.State.ARMED;
        }
    }

    private void failRawStartSubmission(RawStartOwnership expected, Exception error) {
        synchronized (mVideoLock) {
            if (ownsRawStart(expected)) failContinuousCaptureStart(error);
        }
    }

    private boolean failContinuousCaptureStart(Exception error) {
        synchronized (mVideoLock) {
            if (!onUnlimited || unlimitedStarted) return false;
            onUnlimited = false;
            retireRawCapture();
            burst = false;
            mState = STATE_PREVIEW;
            Log.e(TAG, "CONTINUOUS_CAPTURE failed before saver start", error);
            runOnMain(() -> cameraEventsListener.onContinuousCaptureStartFailed(
                    PhotonCamera.getStringStatic(R.string.continuous_capture_start_failed)));
            if (isCameraResumed && !mSubjectClosing && mCaptureSession != null
                    && mPreviewRequestBuilder != null) rebuildPreviewBuilder();
            return true;
        }
    }

    public void VideoEnd() {
        cancelLogicalZoom();
        VideoLogQualification qualification = mLogQualification;
        if (qualification != null && qualification.ledger.active() && mVideoAttempt == null
                && qualification.ledger.context().phase() == VideoQualificationContext.Phase.SETUP) {
            qualification.ledger.beginRestoration(VideoQualificationContext.Reason.ABORT);
            registerDiagnosticDeviceClose(qualification.device);
            qualification.device.close();
            return;
        }
        stopRecordingVideo();
    }

    public boolean isRecorderOnlyEightKRecording() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && ownsVideoLocked(attempt) && attempt.started
                    && !attempt.closing && attempt.input.eightK && attempt.input.lab
                    && attempt.input.labRequest.recordOnly;
        }
    }

    public void setScreenOffRecordingRequested(boolean requested) {
        synchronized (mVideoLock) {
            if (mVideoAttempt != null && mIsRecordingVideo)
                throw new IllegalStateException("Screen-off recording setting cannot change while recording");
            screenOffRecordingRequested = requested;
        }
    }

    public void requireSuperSteadyCaptureMode() {
        if (!PreferenceKeys.isSuperSteady())
            throw new IllegalStateException("Super Steady recipe is not active");
        var flow = com.particlesdevs.photoncamera.processing.ml.FlowNetNcnnProcessor
                .getInstance();
        if (flow == null || !flow.isReady())
            throw new IllegalStateException(
                    "Super Steady optical-flow model is not ready");
        new VideoInput(this);
    }

    public boolean isScreenOffRecordingRequested() {
        return screenOffRecordingRequested;
    }

    public VideoModeSupport.SlowMotionCapability slowMotionCapability() {
        VideoModeSupport.SlowMotionCapability camera =
                VideoModeSupport.slowMotionCapability(getVideoModeCharacteristics());
        if (!camera.available()) return camera;
        if (!isDirectVideoCameraRoute()) {
            return new VideoModeSupport.SlowMotionCapability(
                    false, null, camera.advertised(), camera.captureOwner(),
                    camera.playbackOwner(),
                    "Slow motion requires the selected physical camera to be opened directly");
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return new VideoModeSupport.SlowMotionCapability(
                    false, null, camera.advertised(), camera.captureOwner(),
                    camera.playbackOwner(),
                    "Slow motion requires Android 10 or later video capabilities");
        }
        String key = camera.selected().size() + "@" + camera.selected().lowerFps();
        String cached = SLOW_MOTION_ENCODER_PROBE.get(key);
        if (cached == null) {
            try {
                VideoLab.inspect(new VideoLab.Request(
                        camera.selected().size().toString(),
                        Integer.toString(camera.selected().lowerFps()),
                        Integer.toString(VideoModeSupport.SLOW_MOTION_BITRATE_MBPS),
                        "sdr8", false, true, true));
                cached = "";
            } catch (RuntimeException error) {
                cached = String.valueOf(error.getMessage());
            }
            SLOW_MOTION_ENCODER_PROBE.put(key, cached);
        }
        if (cached.isEmpty()) return camera;
        return new VideoModeSupport.SlowMotionCapability(
                false, null, camera.advertised(), camera.captureOwner(),
                camera.playbackOwner(),
                "Camera route is available, but the AVC recorder is not: " + cached);
    }

    // The encoder capability scan is device-constant; the mode picker asks on every rebuild.
    private static final java.util.concurrent.ConcurrentHashMap<String, String>
            SLOW_MOTION_ENCODER_PROBE = new java.util.concurrent.ConcurrentHashMap<>();

    public void requireSlowMotionCapability() {
        VideoModeSupport.SlowMotionCapability capability = slowMotionCapability();
        if (!capability.available())
            throw new IllegalStateException(capability.reason());
    }

    public boolean isRecorderOnlyScreenOffRecording() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && attempt.started && !attempt.closing
                    && attempt.input.screenOffRecordOnly
                    && ownsVideoLocked(attempt);
        }
    }

    /** Screen-off lease held by the black cover; the preview surface is detached from the repeating request. */
    public volatile boolean screenOffLease;
    private volatile boolean screenOffDetached;
    private Surface screenOffPreviewSurface;

    /**
     * Mid-recording screen off: drops (or restores) only the preview target of the repeating request. The
     * session is not reconfigured, so the clip continues unbroken while the preview surface may die.
     */
    public boolean setScreenOffPreviewDetached(boolean detach) {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            if (attempt == null || !mIsRecordingVideo || attempt.input.recordOnly()
                    || attempt.input.qualification || mHighSpeedRecording
                    || surface == null || mPreviewRequestBuilder == null) return false;
            if (detach == screenOffDetached) return true;
            if (!detach && screenOffPreviewSurface != surface) return false;
            try {
                if (detach) {
                    screenOffPreviewSurface = surface;
                    removePreviewTarget(surface);
                } else {
                    addPreviewTarget(surface);
                }
                mPreviewInputRequest = buildPreviewRequest();
                submitVideoRepeatingLocked();
                screenOffDetached = detach;
                return true;
            } catch (CameraAccessException | RuntimeException e) {
                Log.e(TAG, "screen-off preview target switch failed", e);
                return false;
            }
        }
    }

    public boolean pauseForScreenOffRecording() {
        synchronized (mVideoLock) {
            VideoAttempt hike = mVideoAttempt;
            if (hike != null && HyperlapseRules.survivesPause(hike.input.hike, mIsRecordingVideo,
                    screenOffLease && ScreenOffRecordingLease.isActive())
                    && setScreenOffPreviewDetached(true)) {
                hike.retainedInBackground = true;
            }
            if (screenOffDetached && mIsRecordingVideo) {
                cameraDisplayActive = false;
                return true;
            }
            if (!isRecorderOnlyScreenOffRecording()) {
                cameraDisplayActive = false;
                return false;
            }
            cameraDisplayActive = false;
            return true;
        }
    }

    public void stopRecordingFromForegroundService() {
        runOnMain(() -> {
            synchronized (mVideoLock) {
                if (mVideoAttempt != null && mIsRecordingVideo) stopRecordingVideo();
            }
        });
    }

    private VideoTrial pendingTrial;
    private long trialDeadline;
    private int trialToken;

    /** The DUMP-gated test operator still has to press the visible shutter. */
    public boolean armVideoTrial(VideoTrial trial) {
        synchronized (mVideoLock) {
            if (!VideoModeSupport.offered(trial.fps())) return false;
            if (!isVideoMode() || !canEditCaptureConfiguration() || mVideoAttempt != null
                    || !isDirectVideoCameraRoute() || !isCameraResumed || !cameraDisplayActive
                    || PreferenceKeys.isHyperlapse() || PreferenceKeys.isSuperSteady() || screenOffRecordingRequested
                    || PreferenceKeys.getVideoStabilization() != PreferenceKeys.STABILIZATION_OFF) return false;
            pendingTrial = trial;
            trialDeadline = SystemClock.elapsedRealtime() + 5000;
            trialToken = openToken.get();
            UserMessages.info("Video Lab: next take " + trial.size() + " @ " + trial.fps() + " " + trial.codec() + " " + trial.color());
            return true;
        }
    }

    private static final Set<String> VIDEO_START_FAILURES = Set.of("record session rejected",
            "record request failed", "record setup failed", "recorder start failed", "recording admission failed");
    private static final long EARLY_CAMERA_FAULT_MS = 3000, FALLBACK_WAIT_MS = 8000;
    /** How many alternatives already failed, per lens and requested combination. */
    private final VideoStartFailures videoStartFailures = new VideoStartFailures();
    private Object videoFallback;
    private String videoFallbackLens;

    private VideoRules videoRules() {
        String member = seamlessVideoLensId();
        return new VideoRules(VideoProfile.current(), Build.FINGERPRINT, member != null ? member
                : isDirectVideoCameraRoute() ? getVideoModeCameraId() : null, (combo, recordOnly) -> false);
    }

    /** The saved video settings as one combination; slow motion and derived modes have their own rules. */
    private static Combo requestedVideoCombo() {
        boolean lab = PreferenceKeys.isVideoLab(), hevc = PreferenceKeys.isVideoHevc();
        boolean apv = PreferenceKeys.isVideoApv()
                && com.particlesdevs.photoncamera.processing.encoder.ApvRecorder.isAvailable();
        String size = PreferenceKeys.getVideoResolution();
        String color = lab ? PreferenceKeys.getVideoLabColor()
                : !apv && hevc && PreferenceKeys.isVideoHdr()
                ? "pq".equalsIgnoreCase(PreferenceKeys.getVideoHdrTransfer()) ? "hdr10" : "hlg10" : "sdr8";
        int fps = lab ? Integer.parseInt(PreferenceKeys.getVideoLabFps())
                : VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode());
        return new Combo(VideoCodecSupport.isEightKOutput(size) ? VideoCodecSupport.EIGHT_K_OUTPUT : size,
                fps == 0 ? VideoProfile.current().defaultFps() : fps, apv && "sdr8".equals(color) ? "sdr10" : color,
                apv ? "apv" : hevc ? "hevc" : "avc", PreferenceKeys.getVideoBitrateMbps());
    }

    private String videoStartKey(Combo wanted) {
        return getVideoModeCameraId() + "|" + wanted;
    }

    private boolean wantsRecordOnly(Combo wanted) {
        return VideoRules.hdr(wanted.color) && (PreferenceKeys.isVideoLabRecordOnlyHdr()
                || videoRules().evaluate(wanted).recordOnly());
    }

    /** What to start instead of the saved settings: null unless they conflict or already failed. */
    private VideoTrial plannedVideoStart(Combo wanted) {
        VideoRules rules = videoRules();
        int failed = videoStartFailures.count(videoStartKey(wanted), SystemClock.elapsedRealtime());
        if (failed > 0) {
            List<VideoTrial> others = rules.fallbacks(wanted, wantsRecordOnly(wanted));
            if (failed <= others.size()) return others.get(failed - 1);
            videoStartFailures.remove(videoStartKey(wanted));
        }
        if (PreferenceKeys.isVideoLab() || rules.evaluate(wanted).verdict() != VideoRules.Verdict.CONFLICT) return null;
        Combo fitted = rules.fit(wanted, com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver.Dimension.RESOLUTION);
        return rules.trial(fitted, rules.evaluate(fitted).recordOnly());
    }

    /** Chooses the next alternative after a failed start and begins it once the camera is ready again. */
    private boolean scheduleVideoFallback(Combo wanted, String reason) {
        if (wanted == null || mMainHandler == null || !isCameraResumed) return false;
        List<VideoTrial> others = videoRules().fallbacks(wanted, wantsRecordOnly(wanted));
        int failed = videoStartFailures.add(videoStartKey(wanted), SystemClock.elapsedRealtime());
        if (failed > others.size()) {
            videoStartFailures.remove(videoStartKey(wanted));
            return false;
        }
        VideoTrial next = others.get(failed - 1);
        Log.w(TAG, "VIDEO_FALLBACK wanted=" + wanted + " failed=" + failed + " reason=" + reason + " next=" + next);
        UserMessages.info("This video mode did not start. Trying " + describeVideo(next) + ".");
        Object token = new Object();
        videoFallback = token;
        videoFallbackLens = getVideoModeCameraId();
        awaitVideoFallback(token, wanted, next, SystemClock.elapsedRealtime() + FALLBACK_WAIT_MS);
        return true;
    }

    private static String describeVideo(VideoTrial trial) {
        return trial.size() + " " + trial.fps() + " fps " + trial.color() + " " + trial.codec();
    }

    private void awaitVideoFallback(Object token, Combo wanted, VideoTrial next, long deadline) {
        mMainHandler.postDelayed(() -> {
            synchronized (mVideoLock) {
                if (videoFallback != token) return;
                if (!isVideoMode() || !isCameraResumed || !Objects.equals(videoFallbackLens, getVideoModeCameraId())) {
                    videoFallback = null;
                    return;
                }
                if (videoStartSlotAvailable() && mCaptureSession != null) {
                    videoFallback = null;
                    startVideo(false, wanted, next);
                    return;
                }
                if (SystemClock.elapsedRealtime() > deadline) {
                    videoFallback = null;
                    showToast("Camera or previous recording is not ready");
                    return;
                }
            }
            awaitVideoFallback(token, wanted, next, deadline);
        }, 150);
    }

    /** New settings, or the same ones picked again, are tried from the start. */
    public void clearVideoStartFailures() {
        synchronized (mVideoLock) {
            videoStartFailures.clear();
            videoFallback = null;
        }
    }

    public boolean VideoStart() {
        synchronized (mVideoLock) {
            if (videoFallback != null) {
                // The shutter was pressed while another mode was about to start: that means stop.
                videoFallback = null;
                return false;
            }
            return startVideo(false, null, null);
        }
    }

    /** Hold-to-record admission: generation of the attempt admitted now, or 0. Never defers to a consent retry. */
    public int VideoStartHold() {
        synchronized (mVideoLock) {
            videoFallback = null;
            return startVideo(true, null, null) ? activeVideoGeneration() : 0;
        }
    }

    /** @param other what to record instead of the wanted settings, or null to start with those. */
    private boolean startVideo(boolean hold, Combo wanted, VideoTrial other) {
        synchronized (mVideoLock) {
            VideoLogQualification qualification = mLogQualification;
            if (qualification != null && !qualification.ledger.active()) qualification = null;
            if (DiagnosticWriteScope.blocksSetup() && (qualification == null
                    || qualification.ledger.context().phase() != VideoQualificationContext.Phase.SETUP
                    || mCameraDevice != qualification.device || openToken.get() != qualification.openToken)) {
                Log.e(TAG, "UNKNOWN: competing or stale diagnostic video admission rejected");
                showToast("Diagnostic owner is not ready; no recording fallback");
                return false;
            }
            if (!videoStartSlotAvailable()) {
                showToast("Camera or previous recording is not ready");
                return false;
            }
            boolean attempted = false;
            try {
                VideoInput input;
                VideoTrial trial = pendingTrial;
                pendingTrial = null;
                if (trial != null && qualification == null && !hold && trialToken == openToken.get()
                        && SystemClock.elapsedRealtime() < trialDeadline) {
                    Log.i(TAG, "VIDEO_TRIAL request " + trial + " camera=" + getVideoModeCameraId());
                    input = new VideoInput(this, false, trial);
                } else try {
                    if (other == null && qualification == null && !PreferenceKeys.isHyperlapse()
                            && !PreferenceKeys.isSuperSteady() && !PreferenceKeys.isAutoFrame()
                            && !(PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoLabSlowMotion())) {
                        wanted = requestedVideoCombo();
                        other = plannedVideoStart(wanted);
                    }
                    input = new VideoInput(this, qualification != null, other);
                } catch (IllegalArgumentException | IllegalStateException unsupported) {
                    // A saved 120/240 fps or slow-mo choice cannot run here: clamp it and retry once.
                    if (!PreferenceKeys.clampSavedHighSpeed()) throw unsupported;
                    PhotonCamera.getSettings().loadCache();
                    showToast("High-speed video is unsupported on this firmware. Using regular video.");
                    wanted = null;
                    other = null;
                    input = new VideoInput(this, qualification != null);
                }
                if (input.screenOffRecordOnly
                        && !ScreenOffRecordingLease.hasVisibleConsent(
                                activity, input.hasAudio())) {
                    if (hold || !(activity instanceof CameraActivity cameraActivity)
                            || !cameraActivity.requestScreenOffRecordingConsent(
                                    input.hasAudio(), this::VideoStart)) {
                        showToast("Screen-off recording needs visible consent");
                    }
                    return false;
                }
                if (input.hasAudio() && activity instanceof CameraActivity cameraActivity
                        && !cameraActivity.requestVideoAudioPermission()) return false;
                if (input.screenOffRecordOnly) {
                    long bitrateBps = recordingBitrateBps(input);
                    ScreenOffRecordingGuard.Admission admission =
                            ScreenOffRecordingLease.startAdmission(
                                    activity, input.hasAudio(), bitrateBps);
                    if (!admission.allowed()) {
                        ScreenOffRecordingLease.cancelVisibleConsent(activity);
                        showToast(admission.reason());
                        return false;
                    }
                } else if (isSlowMotionInput(input)) {
                    ScreenOffRecordingGuard.Admission admission =
                            ScreenOffRecordingGuard.evaluate(
                                    activity, recordingBitrateBps(input));
                    if (!admission.allowed()) {
                        showToast("Slow motion unavailable: " + admission.reason());
                        return false;
                    }
                }
                DiagnosticDrainOwner.Obligation recorderCreation = qualification == null ? null
                        : qualification.ledger.expect(DiagnosticDrainOwner.Kind.RECORDER_RELEASE,
                                new Object(), null);
                MediaRecorder recorder = new MediaRecorder();
                if (qualification != null) qualification.ledger.bindResource(recorderCreation, recorder);
                VideoAttempt attempt = new VideoAttempt(mVideoGeneration.incrementAndGet(),
                        openToken.get(), mCameraDevice, input, recorder);
                mVideoAttempt = attempt;
                if (qualification != null) qualification.bindAttempt(this, attempt, mCameraDevice,
                        attempt.generation, attempt.openToken, PhotonCamera.getSettings().selectedMode);
                // Releasing a held shutter must always stop what it started.
                if (!hold) attempt.wanted = wanted;
                attempt.instead = other;
                attempted = true;
                attempt.streamId = getSessionStreamPhysicalId();
                mVideoAttempt = attempt;
                mIsRecordingVideo = true;
                UserMessages.clearBanner();
                mVideoHdrActive = false;
                cancelLogicalZoom();
                createCameraPreviewSession(false);
                return mVideoAttempt == attempt && !attempt.closing;
            } catch (Exception e) {
                ScreenOffRecordingLease.cancelVisibleConsent(activity);
                Log.e(TAG, "Video recording admission failed", e);
                boolean fallingBack = attempted ? mVideoAttempt != null && mVideoAttempt.wanted != null
                        : !hold && qualification == null && scheduleVideoFallback(wanted, "recording admission failed");
                unwindVideoRecording("recording admission failed");
                if (qualification != null && mVideoAttempt == null) {
                    qualification.ledger.beginRestoration(VideoQualificationContext.Reason.ABORT);
                    registerDiagnosticDeviceClose(qualification.device);
                    qualification.device.close();
                }
                if (!fallingBack || videoFallback == null) showToast("Video recording unsupported: " + e.getMessage());
                return false;
            }
        }
    }

    private boolean videoStartSlotAvailable() {
        return mVideoAttempt == null && mCameraDevice != null && !mCameraOpening.get()
                && !lensSwitchScheduler.isActive() && !isLivePreviewChangePending()
                && !RawCaptureOwner.busy() && !IntervalCaptureSequence.processBusy()
                && !isSavedModeRecallPending() && hyperlapseRender == null
                && superSteadyRender == null;
    }

    private CamcorderProfile resolveVideoProfile(int cameraId, String resolution) {
        if (VideoCodecSupport.isEightKOutput(resolution)) {
            // Audio defaults only; exact 8K video is independently validated and set.
            return CamcorderProfile.get(cameraId, CamcorderProfile.QUALITY_HIGH);
        }
        int[] qualities;
        switch (resolution) {
            case "3840x2160": qualities = new int[]{CamcorderProfile.QUALITY_2160P, CamcorderProfile.QUALITY_1080P, CamcorderProfile.QUALITY_720P}; break;
            case "1280x720":  qualities = new int[]{CamcorderProfile.QUALITY_720P,  CamcorderProfile.QUALITY_1080P, CamcorderProfile.QUALITY_2160P}; break;
            default:          qualities = new int[]{CamcorderProfile.QUALITY_1080P, CamcorderProfile.QUALITY_720P,  CamcorderProfile.QUALITY_2160P}; break;
        }
        for (int q : qualities) {
            if (CamcorderProfile.hasProfile(cameraId, q)) {
                return CamcorderProfile.get(cameraId, q);
            }
        }
        return CamcorderProfile.get(cameraId, CamcorderProfile.QUALITY_HIGH);
    }

    /**
     * Effective capture-session type for a video session. Uses the video HDR
     * entry when HDR is engaged (or requested, for the pre-record preview),
     * else the video SDR entry; an empty/unparsable entry falls back to the
     * sensor-configured {@link #sessionType}, so untouched settings behave
     * exactly as today. Applies to every VIDEO-mode session (preview and
     * record), matching stock camcorders.
     */
    private int resolveVideoSessionType() {
        int fallback = sessionType;
        try {
            VideoAttempt labAttempt = mVideoAttempt;
            if (mIsRecordingVideo && labAttempt != null && labAttempt.input.lab
                    && (!labAttempt.input.labRequest.slowMotion
                        || labAttempt.input.labRequest.regularSlowMotion)) return 0;
            if (mIsRecordingVideo && mHighSpeedRecording
                    && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Log.d(TAG, "video session type=HIGH_SPEED for " + mVideoFrameRate + "fps recording");
                return SessionConfiguration.SESSION_HIGH_SPEED;
            }
            if (!isVideoMode()) return fallback;
            // While recording, HDR is only engaged if the 10-bit session
            // actually resolved; before recording, go by the preference so the
            // preview session already uses the HDR vendor type like the
            // record session will.
            boolean hdr = mIsRecordingVideo ? mVideoHdrActive : isVideoHdrRequested();
            VideoAttempt attempt = mVideoAttempt;
            String raw = attempt != null && mIsRecordingVideo
                    ? (hdr ? attempt.input.hdrSession : attempt.input.sdrSession)
                    : (hdr ? PreferenceKeys.getVideoHdrSessionType()
                            : PreferenceKeys.getVideoSdrSessionType());
            if (attempt != null && mIsRecordingVideo) fallback = attempt.input.sessionFallback;
            if (raw == null || raw.isEmpty()) return fallback;
            int value = Integer.parseInt(raw);
            if (value < 0 || value > 65535) {
                Log.w(TAG, "video session type out of range: " + raw);
                return fallback;
            }
            Log.d(TAG, "video session type override=" + value + " (per-sensor fallback=" + fallback
                    + ", hdr=" + hdr + ", recording=" + mIsRecordingVideo
                    + ", device=" + getOpenDeviceId() + ")");
            return value;
        } catch (NumberFormatException e) {
            Log.w(TAG, "video session type unparsable, using sensor value " + fallback);
            return fallback;
        } catch (Exception e) {
            Log.w(TAG, "resolveVideoSessionType failed", e);
            return fallback;
        }
    }

    /** Physical camera id as int for CamcorderProfile queries (logical "0-2" -> 0). */
    private int parseVideoCameraId() {
        try {
            String idStr = physicalID != null ? physicalID : PhotonCamera.getSettings().mCameraID;
            if (idStr != null && idStr.contains("-")) idStr = idStr.split("-")[0];
            return Integer.parseInt(idStr);
        } catch (Exception e) {
            return 0;
        }
    }

    private android.util.Size resolveVideoSize(String resolution, CamcorderProfile profile) {
        return resolveVideoSize(resolution, profile, true);
    }

    /**
     * Recording size actually passed to {@code setVideoSize()}. Prefers the
     * user's selected resolution when the HAL lists it as a
     * {@code MediaRecorder} output — many HALs support 4K via Camera2 while
     * lacking a {@code QUALITY_2160P} CamcorderProfile, in which case the old
     * profile-only lookup silently recorded 1080p. Falls back to the largest
     * supported 16:9 size at or below the request, then to the profile size.
     *
     * @param announce true to Toast on fallback (record start), false for
     *                 silent callers such as preview-size matching.
     */
    private android.util.Size resolveVideoSize(String resolution, CamcorderProfile profile, boolean announce) {
        if (VideoCodecSupport.isEightKOutput(resolution)) {
            return new Size(7680, 4320);
        }
        int reqW = profile.videoFrameWidth;
        int reqH = profile.videoFrameHeight;
        try {
            String[] parts = resolution.split("x");
            reqW = Integer.parseInt(parts[0].trim());
            reqH = Integer.parseInt(parts[1].trim());
        } catch (Exception e) {
            Log.w(TAG, "resolveVideoSize: unparsable resolution '" + resolution + "', using profile size", e);
            return new android.util.Size(profile.videoFrameWidth, profile.videoFrameHeight);
        }
        try {
            CameraCharacteristics chars = getOpenDeviceCharacteristics();
            if (chars != null) {
                StreamConfigurationMap map = chars.get(
                        CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map != null) {
                    android.util.Size[] recSizes;
                    try {
                        recSizes = map.getOutputSizes(MediaRecorder.class);
                    } catch (Exception e) {
                        recSizes = null;
                    }
                    if (recSizes != null && recSizes.length > 0) {
                        for (android.util.Size s : recSizes) {
                            if (s != null && s.getWidth() == reqW && s.getHeight() == reqH) {
                                if (reqW != profile.videoFrameWidth || reqH != profile.videoFrameHeight) {
                                    Log.d(TAG, "video size " + reqW + "x" + reqH
                                            + " from MediaRecorder outputs (no matching CamcorderProfile)");
                                }
                                return new android.util.Size(reqW, reqH);
                            }
                        }
                        long reqArea = (long) reqW * (long) reqH;
                        android.util.Size best = null;
                        long bestArea = -1;
                        for (android.util.Size s : recSizes) {
                            if (s == null) continue;
                            int w = s.getWidth();
                            int h = s.getHeight();
                            if (w <= 0 || h <= 0) continue;
                            // Keep 16:9 family only.
                            if ((long) w * 9L != (long) h * 16L && (long) h * 9L != (long) w * 16L) continue;
                            long area = (long) w * (long) h;
                            if (area <= reqArea && area > bestArea) {
                                bestArea = area;
                                best = s;
                            }
                        }
                        if (best != null) {
                            if (best.getWidth() != profile.videoFrameWidth
                                    || best.getHeight() != profile.videoFrameHeight) {
                                Log.w(TAG, "video size " + reqW + "x" + reqH
                                        + " unsupported, using " + best.getWidth() + "x" + best.getHeight());
                                if (announce) {
                                    showToast("Video resolution not supported, using "
                                            + best.getWidth() + "x" + best.getHeight());
                                }
                            }
                            return new android.util.Size(best.getWidth(), best.getHeight());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "resolveVideoSize: MediaRecorder-output check failed", e);
        }
        if (reqW != profile.videoFrameWidth || reqH != profile.videoFrameHeight) {
            Log.w(TAG, "video size " + reqW + "x" + reqH
                    + " unresolved, falling back to profile "
                    + profile.videoFrameWidth + "x" + profile.videoFrameHeight);
            if (announce) {
                showToast("Video resolution not available, using "
                        + profile.videoFrameWidth + "x" + profile.videoFrameHeight);
            }
        }
        return new android.util.Size(profile.videoFrameWidth, profile.videoFrameHeight);
    }

    /** Resolves an exact transfer profile from the camera actually opened for recording. */
    private long resolveVideoDynamicRangeProfile() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
        }
        try {
            String charsId = getOpenDeviceId();
            CameraCharacteristics chars = mCameraCharacteristicsMap == null
                    ? null : mCameraCharacteristicsMap.get(charsId);
            Log.d(TAG, "video HDR characteristics source=open:" + charsId);
            if (chars == null) {
                Log.w(TAG, "video HDR characteristics unavailable for open:" + charsId);
                return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            }
            if (!hasTenBitCapability(chars)) {
                Log.w(TAG, "video HDR: no 10-bit capability on open:" + charsId);
                return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            }
            android.hardware.camera2.params.DynamicRangeProfiles profiles = chars.get(
                    CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            if (profiles == null) {
                Log.w(TAG, "video HDR: no dynamic range profiles on open:" + charsId);
                return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            }
            java.util.Set<Long> supported = profiles.getSupportedProfiles();
            Log.d(TAG, "video HDR supported profiles=" + supported);
            String transfer = videoTransfer();
            long wanted = "pq".equalsIgnoreCase(transfer)
                    ? android.hardware.camera2.params.DynamicRangeProfiles.HDR10
                    : "hlg".equalsIgnoreCase(transfer)
                            ? android.hardware.camera2.params.DynamicRangeProfiles.HLG10
                            : android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            if (wanted == android.hardware.camera2.params.DynamicRangeProfiles.STANDARD
                    || supported == null || !supported.contains(wanted)) {
                Log.w(TAG, "video HDR requested transfer=" + transfer
                        + " is unsupported on open:" + charsId + "; using SDR");
                return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
            }
            Log.d(TAG, "video HDR picked exact profile=" + wanted + " transfer=" + transfer);
            return wanted;
        } catch (Exception e) {
            Log.w(TAG, "resolveVideoDynamicRangeProfile failed", e);
        }
        return android.hardware.camera2.params.DynamicRangeProfiles.STANDARD;
    }

    private String videoTransfer() {
        VideoAttempt attempt = mVideoAttempt;
        return attempt != null && mIsRecordingVideo
                ? videoTransfer(attempt.input) : PreferenceKeys.getVideoHdrTransfer();
    }

    private static String videoTransfer(VideoInput input) {
        return input.lab ? input.labRequest.color : input.transfer;
    }

    private static boolean hasTenBitCapability(CameraCharacteristics chars) {
        try {
            int[] caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
            if (caps == null) return false;
            for (int c : caps) {
                if (c == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Prefs + encoder-side HDR request (HEVC on, HDR on, Main10 encoder
     * present). The Camera2 10-bit session profile is resolved separately;
     * both must agree or the setup degrades to SDR.
     */
    private boolean isVideoHdrRequested() {
        try {
            VideoAttempt attempt = mVideoAttempt;
            return (attempt != null && mIsRecordingVideo
                            ? attempt.input.hevc && attempt.input.hdr
                            : PreferenceKeys.isVideoHevc() && PreferenceKeys.isVideoHdr())
                    && com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.hasHevcEncoder()
                    && com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isHdrVideoSupported();
        } catch (Exception e) {
            Log.w(TAG, "video HDR pref check failed, using SDR", e);
            return false;
        }
    }

    /**
     * Super steady: routes the camera through the gyro EIS warp and returns the Surface the camera
     * must target. Falls back to the encoder surface (unstabilised) when the mode cannot run.
     */
    private Surface startSuperSteadyEis(VideoAttempt attempt, Surface encoderSurface) {
        VideoInput in = attempt.input;
        if (!PreferenceKeys.isSuperSteadyEis() || activity == null || mCameraCharacteristics == null) {
            return encoderSurface;
        }
        boolean labHdr = in.lab && in.labRequest != null
                && ("hlg10".equals(in.labRequest.color) || "hdr10".equals(in.labRequest.color));
        if (in.qualification || in.hdr || labHdr || in.hyperlapse || in.superSteady
                || in.highSpeedFps != null || isSlowMotionInput(in)) {
            showToast("Super steady unavailable for this recording, stabilization off");
            return encoderSurface;
        }
        try {
            Surface[] target = new Surface[1];
            EisCapture eis = EisCapture.start(activity.getApplicationContext(), mCameraCharacteristics,
                    in.size.getWidth(), in.size.getHeight(), requestedVideoFps(in),
                    PreferenceKeys.isHorizonLock(), encoderSurface, target);
            if (eis == null) {
                showToast("Super steady needs the rear camera and a gyroscope, stabilization off");
                return encoderSurface;
            }
            attempt.eis = eis;
            return target[0];
        } catch (RuntimeException e) {
            Log.e(TAG, "Super steady EIS could not start", e);
            showToast("Super steady failed to start, stabilization off");
            return encoderSurface;
        }
    }

    /** Auto framing: 8K camera stream, cropped to the tracked subject into the 4K encoder. */
    private Surface startAutoFrame(VideoAttempt attempt, Surface encoderSurface) {
        VideoInput in = attempt.input;
        if (!in.autoFrame) return encoderSurface;
        try {
            AutoFramePath.Config cfg = new AutoFramePath.Config();
            AutoFramePath path = new AutoFramePath(cfg);
            SubjectTrackingService svc = tracking();
            svc.setAutoLock(true);
            attempt.autoFrame = new AutoFrameGlRenderer(encoderSurface, in.size.getWidth(), in.size.getHeight(),
                    in.orientation, Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                            .equals(mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE)),
                    path, () -> {
                        SubjectTracker.Target t = svc.latest();
                        return t != null && t.state == SubjectTracker.LockState.TRACKING
                                ? new double[]{t.box.cx(), t.box.cy()} : null;
                    });
            return attempt.autoFrame.start();
        } catch (RuntimeException e) {
            Log.e(TAG, "Auto framing could not start", e);
            attempt.autoFrame = null;
            showToast("Auto framing failed to start");
            return encoderSurface;
        }
    }

    private void stopAutoFrame(VideoAttempt attempt) {
        AutoFrameGlRenderer renderer = attempt.autoFrame;
        if (renderer == null) return;
        attempt.autoFrame = null;
        try {
            Log.i(TAG, "Auto framing wrote " + renderer.framesWritten() + " frames at "
                    + String.format(java.util.Locale.US, "%.1f", renderer.averageFps()) + " fps");
            renderer.stop();
        } catch (RuntimeException e) {
            Log.e(TAG, "Auto framing stop failed", e);
        }
    }

    private void stopSuperSteadyEis(VideoAttempt attempt) {
        EisCapture eis = attempt.eis;
        if (eis == null) return;
        attempt.eis = null;
        try {
            eis.stop();
        } catch (RuntimeException e) {
            Log.e(TAG, "Super steady EIS stop failed", e);
        }
    }

    private void setUpMediaRecorder(boolean allowHdr) throws IOException {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            if (attempt == null || !ownsVideoLocked(attempt)) {
                throw new IllegalStateException("Recording attempt is no longer current");
            }
            prepareMediaRecorder(attempt, allowHdr, false);
        }
    }

    private void prepareMediaRecorder(VideoAttempt attempt, boolean allowHdr,
                                      boolean retryMic) throws IOException {
        if (attempt.session != null || attempt.configurationPending || attempt.started) {
            throw new IllegalStateException("Recorder already belongs to a capture session");
        }
        VideoInput input = attempt.input;
        MediaRecorder mMediaRecorder = attempt.recorder;
        mMediaRecorder.reset();
        attempt.prepared = false;
        if (attempt.recorderSurface != null) {
            attempt.recorderSurface.release();
            attempt.recorderSurface = null;
        }
        if (input.apv) {
            prepareApv(attempt);
            return;
        }
        int audioSource = retryMic ? MediaRecorder.AudioSource.MIC : input.audioSource;
        boolean slowMotion = input.lab && input.labRequest.slowMotion;
        boolean silent = input.hyperlapse || slowMotion;
        mAudioSourceUsed = silent ? -1 : audioSource;
        if (!silent) mMediaRecorder.setAudioSource(audioSource);
        mMediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
        mMediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
        String resolution = input.resolution;
        CamcorderProfile profile = input.profile;
        android.util.Size videoSize = input.size;
        Log.d(TAG, "video record " + resolution + " -> " + videoSize.getWidth()
                + "x" + videoSize.getHeight() + " (attempt " + attempt.generation + ")");
        int videoFrameRate = input.lab ? input.labRequest.fps
                : input.eightK ? Math.max(24, VideoModeSupport.fpsForMode(input.fpsMode)) : profile.videoFrameRate;
        mHighSpeedRecording = input.highSpeedFps != null;
        mHighSpeedFpsRange = input.highSpeedFps;
        if (!input.lab) try {
            // Align the container frame rate with the AE range configured on
            // the session.
            int fpsModeWanted = input.fpsMode;
            if (fpsModeWanted >= 3) {
                videoFrameRate = VideoModeSupport.fpsForMode(fpsModeWanted);
            } else {
                Range<Integer> fpsRange = getSelectedFpsRange();
                if (fpsRange != null && fpsRange.getUpper() != null && fpsRange.getUpper() > 0) {
                    videoFrameRate = fpsRange.getUpper();
                }
            }
        } catch (Exception e) {
            if (input.exact()) throw new IllegalStateException("Exact video frame rate unavailable", e);
            Log.w(TAG, "video frame rate align failed, using profile rate", e);
        }
        mVideoFrameRate = videoFrameRate;
        mMediaRecorder.setVideoFrameRate(slowMotion ? input.labRequest.playbackFps : videoFrameRate);
        // Keep the session at capture FPS; only the explicit silent trial retimes playback.
        mMediaRecorder.setCaptureRate(videoFrameRate);
        mMediaRecorder.setVideoSize(input.recordSize.getWidth(), input.recordSize.getHeight());
        mVideoSize = videoSize;
        boolean useHevc = false;
        boolean wantHdr = false;
        if (input.lab) {
            useHevc = !slowMotion;
            wantHdr = input.labRequest.hdr();
            if (wantHdr && (!allowHdr || mPendingVideoDynamicRange != input.labRequest.dynamicRange())) {
                throw new IllegalArgumentException("Video Lab exact HDR input was not configured");
            }
        } else if (input.eightK) {
            useHevc = true;
        } else try {
            useHevc = input.hevc
                    && (input.exact() || VideoCodecSupport.hasHevcEncoder());
            wantHdr = allowHdr && useHevc && input.hdr
                    && com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isHdrVideoSupported();
        } catch (Exception e) {
            Log.w(TAG, "video codec pref check failed, using AVC/SDR", e);
        }
        String mime = useHevc ? android.media.MediaFormat.MIMETYPE_VIDEO_HEVC
                : android.media.MediaFormat.MIMETYPE_VIDEO_AVC;
        int bitrateBps;
        try {
            bitrateBps = input.lab ? input.labRequest.bitrate
                    : Math.multiplyExact(input.bitrateMbps, 1_000_000);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Video bitrate exceeds the recorder range", e);
        }
        if (bitrateBps <= 0) {
            throw new IllegalArgumentException("Video bitrate must be positive");
        }
        if (!input.lab && !input.exact()) {
            int clamped = VideoCodecSupport.clampVideoBitrate(mime, bitrateBps);
            if (clamped != bitrateBps) {
                // Never an error banner: record within the encoder range and keep the chip honest.
                Log.w(TAG, "video bitrate " + bitrateBps + " clamped to " + clamped);
                bitrateBps = clamped;
                // Auto (0) resolves per session; writing the clamp back would silently replace it.
                if (VideoCodecSupport.persistsClampedBitrate(PreferenceKeys.isVideoBitrateAuto()))
                    PreferenceKeys.setVideoBitrateMbps(Math.max(1, clamped / 1_000_000));
            }
        }
        Log.d(TAG, "video bitrate requested=" + bitrateBps + "; not measured output");
        mMediaRecorder.setVideoEncodingBitRate(bitrateBps);
        mVideoBitrateBps = bitrateBps;
        if (useHevc) {
            mMediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.HEVC);
        } else {
            mMediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
        }
        if (input.lab) {
            mMediaRecorder.setVideoEncodingProfileLevel(input.labRequest.profile, input.labCandidate.level);
            Log.w(TAG, "EXPERIMENTAL_VIDEO_LAB recorder request profile=" + input.labRequest.profile
                    + ";level=" + input.labCandidate.level + ";fps=" + videoFrameRate
                    + ";playback_fps=" + input.labRequest.playbackFps + ";silent=" + slowMotion
                    + ";bitrate=" + bitrateBps + ";color=" + input.labRequest.color
                    + ";actual_encoder=UNKNOWN;camera_input_precision=UNKNOWN");
        } else if (input.eightK) {
            mMediaRecorder.setVideoEncodingProfileLevel(
                    android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain,
                    input.encoder.level);
            Log.d(TAG, "8K output encoder candidate=" + input.encoder.name
                    + " Main level=" + input.encoder.level
                    + "; experimental=" + input.forcedEightK
                    + "; advertised_size_override=" + input.encoder.sizeOverrideUsed
                    + "; native sensor input UNKNOWN");
        }
        if (wantHdr && !input.lab) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                // 10-bit capture needs the API 33 dynamic-range session API.
                Log.w(TAG, "HDR video needs API 33+, recording SDR HEVC");
                wantHdr = false;
            } else {
                try {
                    int level = VideoLab.inspect(new VideoLab.Request(videoSize.getWidth() + "x" + videoSize.getHeight(),
                            Integer.toString(videoFrameRate), Integer.toString(Math.max(1, bitrateBps / 1_000_000)),
                            "pq".equalsIgnoreCase(input.transfer) ? "hdr10" : "hlg10", true)).level;
                    mMediaRecorder.setVideoEncodingProfileLevel(
                            android.media.MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10, level);
                    Log.d(TAG, "video HDR10-bit Main10 requested, transfer=" + input.transfer);
                } catch (Exception e) {
                    Log.w(TAG, "HDR Main10 profile level not accepted, falling back to SDR HEVC", e);
                    wantHdr = false;
                }
            }
        }
        mVideoHdrActive = wantHdr;
        attempt.hdrActive = wantHdr;
        if (silent) {
            mAudioBitrateBps = 0;
            if (slowMotion) {
                Log.w(TAG, "EXPERIMENTAL_SLOW_MOTION AVC "
                        + (input.labRequest.regularSlowMotion ? "REGULAR" : "CHS")
                        + " capture_fps=" + videoFrameRate
                        + ";playback_fps=" + input.labRequest.playbackFps
                        + ";audio=INTENTIONALLY_SILENT;physical_sensor_rate=UNVERIFIED");
            } else {
                Log.d(TAG, "Hyperlapse source video is intentionally silent");
            }
        } else {
            mMediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            int audioChannels = 2;
            try {
                audioChannels = input.stereo ? 2 : 1;
                mMediaRecorder.setAudioChannels(audioChannels);
            } catch (Exception e) {
                if (input.exact()) throw new IllegalStateException("Exact video audio channels rejected", e);
                Log.w(TAG, "stereo audio channels not accepted, falling back to mono", e);
                audioChannels = 1;
                try {
                    mMediaRecorder.setAudioChannels(1);
                } catch (Exception ignored) {
                }
            }
            int audioBitrateBps = profile.audioBitRate;
            try {
                int kbps = input.audioKbps;
                if (input.exact() && (kbps < 32 || kbps > 512)) {
                    throw new IllegalArgumentException("Exact video audio bitrate must be 32-512 kbit/s");
                }
                if (kbps < 32) kbps = 32;
                if (kbps > 512) kbps = 512;
                audioBitrateBps = kbps * 1000;
            } catch (Exception e) {
                if (input.exact()) throw new IllegalStateException("Exact video audio bitrate rejected", e);
                Log.w(TAG, "audio bitrate pref invalid, using profile bitrate", e);
            }
            try {
                if (!input.exact()) {
                    audioBitrateBps = com.particlesdevs.photoncamera.processing.encoder.AudioCodecSupport
                            .clampAudioBitrate(audioBitrateBps);
                }
            } catch (Exception e) {
                Log.w(TAG, "audio bitrate clamp failed", e);
            }
            mMediaRecorder.setAudioEncodingBitRate(audioBitrateBps);
            mAudioBitrateBps = audioBitrateBps;
            mMediaRecorder.setAudioSamplingRate(profile.audioSampleRate);
            Log.d(TAG, "video audio source=" + audioSourceName(mAudioSourceUsed)
                    + " channels=" + audioChannels + " bitrate=" + audioBitrateBps
                    + " rate=" + profile.audioSampleRate);
        }
        if (input.qualification) {
            VideoLogQualification qualification = mLogQualification;
            mMediaRecorder.setOnInfoListener((recorder, what, extra) ->
                    qualification.ledger.callback(() -> {
                        synchronized (mVideoLock) {
                            if (mVideoAttempt == attempt && recorder == attempt.recorder) {
                                onInfo(recorder, what, extra);
                            }
                        }
                    }));
            mMediaRecorder.setMaxDuration(5000);
        } else {
            if (input.hyperlapse && input.hyperlapseSpec != null) {
                // No length cap: recording ends on stop, low storage or low battery.
                if (!usesPrivateVideoOutput(input)) {
                    attempt.lapseSession = UUID.randomUUID().toString().substring(0, 8);
                    attempt.lapseLive = HyperlapseRules.livePartsWanted(input.hike,
                            PreferenceKeys.isLapseProcessWhileRecording());
                    // setNextOutputFile only rolls over on the file-size limit, never on the duration limit.
                    mMediaRecorder.setMaxFileSize(HyperlapseRules.partBytes(
                            bitrateBps, lapseSegmentMs()));
                }
            } else if (input.superSteady && input.superSteadySpec != null)
                mMediaRecorder.setMaxDuration(
                        SuperSteadyCaptureSpec.MAX_SOURCE_DURATION_MS);
            mMediaRecorder.setOnInfoListener(this);
        }
        if (!input.qualification || input.exact()) mMediaRecorder.setOnErrorListener((recorder, what, extra) -> {
            synchronized (mVideoLock) {
                if (mVideoAttempt == attempt && recorder == attempt.recorder) {
                    Log.e(TAG, "Owned MediaRecorder error " + what + "/" + extra);
                    finishVideoLocked(attempt, false, "recorder error");
                    showToast(usesPrivateVideoOutput(attempt.input)
                            ? "Video recorder failed; private temporary cleanup started"
                            : "Video recorder failed; partial media retained");
                }
            }
        });
        mMediaRecorder.setOrientationHint(input.autoFrame ? 0 : input.orientation);
        Date currentDate = new Date();
        DateFormat dateFormat = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US);
        String dateText = dateFormat.format(currentDate);
        File dir = new File(Environment.getExternalStorageDirectory() + "//DCIM//Camera//");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Cannot create video output directory");
        }
        if (usesPrivateVideoOutput(input)) {
            attempt.publicationDestination = new File(
                    dir, "VID_" + dateText + "_" + UUID.randomUUID() + ".mp4").toPath();
            attempt.output = SharedMediaOutput.createTemporary(
                    attempt.publicationDestination, ".mp4").toFile();
        } else {
            attempt.output = File.createTempFile("VID_" + dateText + "_", ".mp4", dir);
        }
        mMediaRecorder.setOutputFile(attempt.output.getAbsolutePath());
        try {
            mMediaRecorder.prepare();
            if (input.exact()) {
                requireEightKRecorderMetrics(attempt);
                Log.d(TAG, "Exact recorder configuration metrics match requested video/audio;"
                        + " decoded output and native sensor input remain unverified");
            }
            attempt.prepared = true;
            Log.d(TAG, "video record start");

        } catch (Exception e) {
            Log.w(TAG, "video record prepare failed: " + Log.getStackTraceString(e));
            if (!input.exact() && !silent && !retryMic
                    && mAudioSourceUsed != MediaRecorder.AudioSource.MIC) {
                // Retry once with MIC before giving up (e.g. Unprocessed
                // unsupported on this HAL).
                Log.w(TAG, "retrying video setup with MIC audio source");
                showToast("Audio source unsupported, retrying with MIC");
                prepareMediaRecorder(attempt, allowHdr, true);
                return;
            }
            throw new IOException("Recorder prepare failed; output retained", e);
        }
    }

    private void prepareApv(VideoAttempt attempt) throws IOException {
        VideoInput input = attempt.input;
        if (attempt.apvRecorder != null) {
            attempt.apvRecorder.release();
            attempt.apvRecorder = null;
        }
        Date currentDate = new Date();
        String dateText = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(currentDate);
        File dir = new File(Environment.getExternalStorageDirectory() + "//DCIM//Camera//");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Cannot create video output directory");
        }
        if (usesPrivateVideoOutput(input)) {
            attempt.publicationDestination = new File(
                    dir, "VID_" + dateText + "_" + UUID.randomUUID() + ".mp4").toPath();
            attempt.output = SharedMediaOutput.createTemporary(
                    attempt.publicationDestination, ".mp4").toFile();
        } else {
            attempt.output = File.createTempFile("VID_" + dateText + "_", ".mp4", dir);
        }
        mAudioSourceUsed = input.audioSource;
        attempt.apvRecorder = new com.particlesdevs.photoncamera.processing.encoder.ApvRecorder(
                attempt.output.getAbsolutePath(), input.size.getWidth(), input.size.getHeight(),
                requestedVideoFps(input), Math.multiplyExact(input.bitrateMbps, 1_000_000),
                input.orientation, input.audioSource, input.audioKbps * 1000, input.stereo ? 2 : 1, true);
        attempt.apvRecorder.setSoundCopyDirectory(activity.getExternalFilesDir("unfinished"));
        attempt.recorderSurface = null;
        if (input.lab && input.labRequest.hdr()) {
            if (mPendingVideoDynamicRange != input.labRequest.dynamicRange())
                throw new IllegalArgumentException("APV dynamic range not negotiated");
            attempt.apvRecorder.setHdrTransfer(input.labRequest.color);
            mVideoHdrActive = true;
        }
        attempt.apvRecorder.prepare();
        mVideoFrameRate = requestedVideoFps(input);
        mVideoBitrateBps = Math.multiplyExact(input.bitrateMbps, 1_000_000);
        mAudioBitrateBps = input.audioKbps * 1000;
        attempt.prepared = true;
        Log.d(TAG, "APV recorder prepared " + input.size + " bitrateMbps=" + input.bitrateMbps);
    }

    private static Surface recorderSurfaceOf(VideoAttempt attempt) {
        return attempt.apvRecorder != null ? attempt.apvRecorder.getSurface() : attempt.recorder.getSurface();
    }

    private void requireEightKRecorderMetrics(VideoAttempt attempt) {
        VideoInput input = attempt.input;
        if (!input.exact()) return;
        android.os.PersistableBundle metrics = attempt.recorder.getMetrics();
        if (input.lab && input.labRequest.slowMotion) {
            VideoCodecSupport.requirePreparedVideoMetrics(metrics,
                    input.size.getWidth(), input.size.getHeight(),
                    input.labRequest.playbackFps, input.labRequest.bitrate);
        } else VideoCodecSupport.requirePreparedMetrics(metrics,
                input.recordSize.getWidth(), input.recordSize.getHeight(),
                requestedVideoFps(input),
                input.lab ? input.labRequest.bitrate : input.bitrateMbps * 1_000_000,
                input.audioKbps * 1000, input.stereo ? 2 : 1, input.profile.audioSampleRate);
        if (input.lab) {
            VideoLab.requireProfileMetrics(metrics, input.labRequest.profile, input.labCandidate.level);
        }
    }

    /** Maps the audio source pref to a MediaRecorder source (CAMCORDER default). */
    private int resolveAudioSource() {
        try {
            String source = PreferenceKeys.getAudioSource();
            if ("mic".equalsIgnoreCase(source)) return MediaRecorder.AudioSource.MIC;
            if ("unprocessed".equalsIgnoreCase(source)) return MediaRecorder.AudioSource.UNPROCESSED;
        } catch (Exception e) {
            Log.w(TAG, "audio source pref invalid, using Camcorder", e);
        }
        return MediaRecorder.AudioSource.CAMCORDER;
    }

    private static String audioSourceName(int source) {
        if (source == MediaRecorder.AudioSource.MIC) return "MIC";
        if (source == MediaRecorder.AudioSource.UNPROCESSED) return "UNPROCESSED";
        if (source == MediaRecorder.AudioSource.CAMCORDER) return "CAMCORDER";
        return String.valueOf(source);
    }

    private void startVideoRecorder(VideoAttempt attempt) {
        synchronized (mVideoLock) {
            if (mVideoAttempt != attempt || !ownsVideoLocked(attempt)
                    || !attempt.prepared || attempt.started) return;
            if (attempt.input.screenOffRecordOnly) {
                long bitrateBps = screenOffBitrateBps(attempt.input);
                boolean requested = ScreenOffRecordingLease.start(
                        activity, attempt.input.hasAudio(), bitrateBps,
                        () -> startVideoRecorderNow(attempt),
                        () -> {
                            synchronized (mVideoLock) {
                                finishVideoLocked(
                                        attempt, false,
                                        "screen-off foreground promotion rejected");
                            }
                            showToast("Screen-off recording foreground service was rejected");
                        });
                if (!requested) {
                    finishVideoLocked(
                            attempt, false, "screen-off foreground lease rejected");
                    showToast("Screen-off recording could not start a foreground lease");
                }
                return;
            }
            startVideoRecorderNow(attempt);
        }
    }

    private void startVideoRecorderNow(VideoAttempt attempt) {
        synchronized (mVideoLock) {
            if (mVideoAttempt != attempt || !ownsVideoLocked(attempt)
                    || !attempt.prepared || attempt.started) {
                if (attempt.input.screenOffRecordOnly)
                    ScreenOffRecordingLease.stop(activity);
                return;
            }
            if (attempt.input.screenOffRecordOnly
                    && !ScreenOffRecordingLease.isActive()) {
                finishVideoLocked(
                        attempt, false, "screen-off foreground lease no longer active");
                return;
            }
            try {
                if (attempt.input.superSteady) {
                    Gyro gyro = PhotonCamera.getGyro();
                    if (gyro == null)
                        throw new IllegalStateException(
                                "Super Steady motion sensors are unavailable");
                    gyro.startSuperSteadyMotionCapture(
                            attempt.input.superSteadyGeometry.sensorAxisMapId,
                            attempt.input.superSteadyTimestampDomain);
                    attempt.superSteadyCameraId = getVideoModeCameraId();
                    attempt.superSteadyPhysicalId = getSessionStreamPhysicalId();
                }
                if (attempt.apvRecorder != null) attempt.apvRecorder.start();
                else attempt.recorder.start();
                attempt.startedMs = SystemClock.elapsedRealtime();
                attempt.started = true;
                requireEightKRecorderMetrics(attempt);
                if (attempt.input.hike) holdHikeRecording(attempt);
                if (attempt.lapseSession != null) {
                    com.particlesdevs.photoncamera.app.LapseRenderService.recordingSession = attempt.lapseSession;
                    armNextLapseSegment(attempt);
                }
                if (!attempt.input.qualification) {
                    startVideoRecTicker();
                } else {
                    cameraEventsListener.onVideoRecordingStarted();
                    Log.w(TAG, "VIDEO_LOG_QUALIFICATION CAPTURE recorder_started effect=UNKNOWN");
                }
            } catch (Exception error) {
                if (attempt.input.superSteady) {
                    Gyro gyro = PhotonCamera.getGyro();
                    if (gyro != null) gyro.stopSuperSteadyMotionCapture();
                }
                Log.e(TAG, "video record start failed: " + Log.getStackTraceString(error));
                finishVideoLocked(attempt, false, "recorder start failed");
                if (!attempt.fallingBack) showToast(usesPrivateVideoOutput(attempt.input)
                        ? "Video recording failed; temporary output removed"
                        : "Video recording start failed; output retained");
            }
        }
    }

    private android.os.PowerManager.WakeLock mHikeWakeLock;

    /**
     * Takes the screen-off foreground lease while the camera screen is still visible, so that a later
     * power press or screen lock can keep this recording running. The preview stays as it is.
     */
    private void holdHikeRecording(VideoAttempt attempt) {
        runOnMain(() -> {
            synchronized (mVideoLock) {
                if (mVideoAttempt != attempt || attempt.closing) return;
                if (!screenOffLease) {
                    screenOffLease = ScreenOffRecordingLease.grantVisibleConsent(activity, false)
                            && ScreenOffRecordingLease.start(activity, false);
                }
                if (!screenOffLease) {
                    showToast("Locking the phone will stop this hyperlapse. Allow notifications to prevent that.");
                    return;
                }
                try {
                    android.os.PowerManager power = activity.getSystemService(android.os.PowerManager.class);
                    mHikeWakeLock = power.newWakeLock(
                            android.os.PowerManager.PARTIAL_WAKE_LOCK, "PhotonCamera:hike");
                    mHikeWakeLock.acquire(12L * 60 * 60_000);
                } catch (RuntimeException error) {
                    Log.w(TAG, "Hike wake lock unavailable", error);
                }
            }
        });
    }

    private void releaseHikeHold(VideoAttempt attempt) {
        if (mHikeWakeLock != null) {
            if (mHikeWakeLock.isHeld()) mHikeWakeLock.release();
            mHikeWakeLock = null;
        }
        if (!attempt.retainedInBackground) return;
        attempt.retainedInBackground = false;
        // The take ended while the app was away: give the camera back.
        runOnMain(() -> {
            if (cameraDisplayActive) return;
            closeCamera();
            if (mTextureView != null) mTextureView.onPause();
        });
    }

    /** True while a hike recording runs in the background with its preview surface kept alive. */
    public boolean retainsHikeRecording() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && attempt.retainedInBackground;
        }
    }

    public boolean isRecordingHikeHyperlapse() {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            return attempt != null && mIsRecordingVideo && attempt.input.hike;
        }
    }

    private long screenOffBitrateBps(VideoInput input) {
        return recordingBitrateBps(input);
    }

    private long recordingBitrateBps(VideoInput input) {
        long videoBps = input.lab && input.labRequest != null
                ? input.labRequest.bitrate
                : Math.multiplyExact(input.bitrateMbps, 1_000_000L);
        return Math.addExact(
                videoBps, input.hasAudio() ? input.audioKbps * 1000L : 0L);
    }

    private static boolean isSlowMotionInput(VideoInput input) {
        return input != null && input.lab && input.labRequest != null
                && input.labRequest.slowMotion;
    }

    private static boolean usesPrivateVideoOutput(VideoInput input) {
        return input != null && isSlowMotionInput(input);
    }

    private void stopRecordingVideo() {
        synchronized (mVideoLock) {
            if (mVideoAttempt != null) {
                finishVideoLocked(mVideoAttempt, true, "user stop");
            }
        }
    }

    @Override
    public void onInfo(MediaRecorder mr, int what, int extra) {
        synchronized (mVideoLock) {
            VideoAttempt attempt = mVideoAttempt;
            if (attempt != null && mr == attempt.recorder && attempt.lapseSession != null
                    && what == MediaRecorder.MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED) {
                rolloverLapseSegment(attempt);
            } else if (attempt != null && mr == attempt.recorder && attempt.lapseSession != null
                    && what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_APPROACHING) {
                // Queuing the next file can have failed earlier; without one the take would end here.
                if (attempt.lapseNextFile == null) armNextLapseSegment(attempt);
            } else if (attempt != null && mr == attempt.recorder
                    && (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED
                    || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)
                    && !(attempt.lapseSession != null && attempt.lapseNextFile != null)) {
                finishVideoLocked(attempt, true, "maximum duration reached");
            }
        }
    }

    /**
     * Debug override for phone tests: write the number of seconds (10..300) into
     * Android/data/<package>/files/lapse_segment_seconds (adb can write it). Absent means 5 minutes.
     */
    private long lapseSegmentMs() {
        try {
            File base = activity.getExternalFilesDir(null);
            File flag = base == null ? null : new File(base, "lapse_segment_seconds");
            if (flag != null && flag.isFile()) {
                long seconds = Long.parseLong(new String(Files.readAllBytes(flag.toPath())).trim());
                return Math.max(10L, Math.min(300L, seconds)) * 1000L;
            }
        } catch (IOException | RuntimeException ignored) {
        }
        return LapseSegments.SEGMENT_MS;
    }

    /** Gives the recorder the file it switches to when the current segment reaches its length. */
    private void armNextLapseSegment(VideoAttempt attempt) {
        attempt.lapseNextFile = null;
        try {
            File dir = new File(Environment.getExternalStorageDirectory() + "//DCIM//Camera//");
            File next = File.createTempFile("VID_" + System.currentTimeMillis() + "_", ".mp4", dir);
            attempt.recorder.setNextOutputFile(next);
            attempt.lapseNextFile = next;
        } catch (IOException | RuntimeException error) {
            Log.e(TAG, "Live lapse could not queue the next segment; recording ends at the segment length", error);
        }
    }

    private List<HyperlapseGyroPath.Sample> lapseGyroNow(VideoAttempt attempt) {
        HikeGyroLogger hike = mHikeGyro;
        if (hike != null) return hike.snapshot();
        try {
            return new ArrayList<>(attempt.hyperlapseGyro);
        } catch (RuntimeException error) {
            return new ArrayList<>();
        }
    }

    /** The recorder has moved on to the next file: hand the finished one to the render service. */
    private void rolloverLapseSegment(VideoAttempt attempt) {
        File finished = attempt.output;
        File next = attempt.lapseNextFile;
        if (finished == null || next == null) return;
        long nowUs = Math.max(0L, (SystemClock.elapsedRealtime() - mVideoRecordStartMs) * 1000L);
        List<HyperlapseGyroPath.Sample> slice = LapseSegments.slice(
                lapseGyroNow(attempt), attempt.lapseSegmentStartUs, nowUs);
        int segment = attempt.lapseSegment++;
        attempt.lapseSegmentStartUs = nowUs;
        attempt.output = next;
        armNextLapseSegment(attempt);
        HyperlapseCaptureSpec spec = attempt.input.hyperlapseSpec;
        String session = attempt.lapseSession;
        // Only a live take renders while it records.
        boolean deferred = !attempt.lapseLive;
        processExecutor.submit(() -> enqueueHyperlapse(
                finished.toPath(), spec, slice, session, segment, false, deferred));
    }

    /**
     * Starts the REC badge ticker once {@link MediaRecorder#start()} succeeds.
     * Ticks on the main thread so the fragment can push elapsed/size straight
     * to the badge; stopped in {@link #stopRecordingVideo()}.
     */
    private void startVideoRecTicker() {
        stopVideoRecTicker();
        mSampledBrightest = -1;
        mBrightestAskedAtMs = 0;
        mVideoRecordStartMs = SystemClock.elapsedRealtime();
        VideoAttempt started = mVideoAttempt;
        if (started != null && started.input.hike && activity != null) {
            if (mHikeGyro != null) mHikeGyro.stop();
            mHikeGyro = HikeGyroLogger.start(activity.getApplicationContext(),
                    mVideoRecordStartMs * 1_000_000L);
            Log.i(TAG, "Hike batched gyro " + (mHikeGyro != null ? "on" : "unavailable"));
        }
        try {
            cameraEventsListener.onVideoRecordingStarted();
        } catch (Exception ignored) {
        }
        if (started != null && started.instead != null)
            UserMessages.info("Recording " + describeVideo(started.instead) + "; the selected mode cannot start.");
        try {
            if (mVideoRecTickHandler == null) {
                mVideoRecTickHandler = new Handler(Looper.getMainLooper());
            }
            mVideoRecTickRunnable = new Runnable() {
                @Override
                public void run() {
                    tickVideoRec();
                    if (mVideoRecTickHandler != null && mVideoRecTickRunnable == this
                            && mIsRecordingVideo) {
                        mVideoRecTickHandler.postDelayed(this, 500);
                    }
                }
            };
            if (!mVideoRecTickHandler.post(mVideoRecTickRunnable))
                throw new IllegalStateException(
                        "Screen-off recording guard ticker was not accepted");
        } catch (Exception e) {
            Log.w(TAG, "video rec ticker failed", e);
            synchronized (mVideoLock) {
                VideoAttempt attempt = mVideoAttempt;
                if (attempt != null && attempt.input.screenOffRecordOnly)
                    finishVideoLocked(
                            attempt, false,
                            "screen-off recording guard ticker unavailable");
            }
        }
    }

    private void tickVideoRec() {
        try {
            long elapsedMs = SystemClock.elapsedRealtime() - mVideoRecordStartMs;
            VideoAttempt recording = mVideoAttempt;
            if (recording != null && recording.apvRecorder != null && !recording.trackWarning
                    && elapsedMs >= 3000 && recording.apvRecorder.missingTrack()) {
                recording.trackWarning = true;
                showToast("APV is missing audio or video. Stop and check the file; switch to HEVC for the next take.");
            }
            long totalBps = (long) Math.max(0, mVideoBitrateBps)
                    + (long) Math.max(0, mAudioBitrateBps);
            long estimatedBytes = totalBps / 8 * (elapsedMs / 1000);
            if (recording != null && recording.apvRecorder != null)
                estimatedBytes = recording.apvRecorder.payloadBytes();
            long availableBytes = cachedUsableSpace();
            if (recording != null && recording.input.screenOffRecordOnly) {
                ScreenOffRecordingGuard.Admission admission =
                        ScreenOffRecordingLease.runningAdmission(
                                activity, recording.input.hasAudio(), availableBytes,
                                screenOffBitrateBps(recording.input));
                if (!admission.allowed()) {
                    synchronized (mVideoLock) {
                        finishVideoLocked(recording, true,
                                "screen-off guardrail: " + admission.reason());
                    }
                    showToast("Screen-off recording stopped: " + admission.reason());
                    return;
                }
            } else if (recording != null && recording.input.hyperlapse) {
                String stop = HyperlapseRecordingGuard.stopReason(availableBytes,
                        recordingBitrateBps(recording.input), batteryPercent(), batteryCharging());
                if (stop != null) {
                    synchronized (mVideoLock) {
                        finishVideoLocked(recording, true, "hyperlapse guard: " + stop);
                    }
                    showToast("Hyperlapse stopped and saved: " + stop);
                    return;
                }
            } else if (recording != null && isSlowMotionInput(recording.input)) {
                ScreenOffRecordingGuard.Admission admission =
                        ScreenOffRecordingGuard.evaluate(
                                availableBytes,
                                ScreenOffRecordingGuard.thermalStatus(activity),
                                recordingBitrateBps(recording.input));
                if (!admission.allowed()) {
                    synchronized (mVideoLock) {
                        finishVideoLocked(recording, false,
                                "slow-motion guardrail: " + admission.reason());
                    }
                    showToast("Slow motion stopped: " + admission.reason());
                    return;
                }
            }
            if (recording != null && !recording.closing && !recording.input.qualification
                    && !recording.input.screenOffRecordOnly && !recording.input.hyperlapse
                    && !isSlowMotionInput(recording.input) && recording.output != null) {
                if (recording.apvRecorder == null) estimatedBytes = recording.output.length();
                if (!checkRecordingHealth(recording, elapsedMs, estimatedBytes, availableBytes)) return;
            }
            cameraEventsListener.onVideoRecordingTick(elapsedMs, estimatedBytes, availableBytes);
        } catch (Exception e) {
            Log.w(TAG, "video rec tick failed", e);
        }
    }

    private long mPowerSampledAtMs;
    private int mSampledBattery = 100;
    private boolean mSampledCharging;
    private int mSampledThermal;

    /** Returns false after stopping and saving a take that could not safely continue. */
    private boolean checkRecordingHealth(VideoAttempt recording, long elapsedMs, long writtenBytes,
                                         long availableBytes) {
        int amplitude = -1;
        if (recording.input.hasAudio()) {
            try {
                amplitude = recording.apvRecorder != null ? recording.apvRecorder.takeAudioPeak()
                        : recording.recorder.getMaxAmplitude();
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "microphone level unavailable", unavailable);
            }
        }
        long frameAge = recording.lastFrameMs == 0 ? -1
                : SystemClock.elapsedRealtime() - recording.lastFrameMs;
        // Battery and heat change slowly; asking twice a second would cost the take.
        long now = SystemClock.elapsedRealtime();
        if (mPowerSampledAtMs == 0 || now - mPowerSampledAtMs >= 5000) {
            mPowerSampledAtMs = now;
            mSampledBattery = batteryPercent();
            mSampledCharging = batteryCharging();
            mSampledThermal = ScreenOffRecordingGuard.thermalStatus(activity);
        }
        // A take without a preview leaves a stale or empty viewfinder, which says nothing about the file.
        boolean seen = !recording.input.recordOnly();
        if (seen) sampleBrightest();
        var verdict = recording.health.check(
                new com.particlesdevs.photoncamera.processing.encoder.RecordingHealth.Sample(
                        elapsedMs, writtenBytes, frameAge, availableBytes, mSampledBattery,
                        mSampledCharging, mSampledThermal, amplitude, seen ? mSampledBrightest : -1));
        for (String warning : verdict.warnings()) {
            Log.w(TAG, "RECORDING_HEALTH " + warning);
            showToast(warning);
        }
        if (verdict.stop() == null) return true;
        synchronized (mVideoLock) {
            finishVideoLocked(recording, true, "health guard: " + verdict.stop());
        }
        showToast("Recording stopped and saved: " + verdict.stop());
        return false;
    }

    private volatile int mSampledBrightest = -1;
    private long mBrightestAskedAtMs;

    /** Every few seconds, the brightest level of a thumbnail of the viewfinder; -1 when unreadable. */
    private void sampleBrightest() {
        long now = SystemClock.elapsedRealtime();
        if (now - mBrightestAskedAtMs < 3000) return;
        mBrightestAskedAtMs = now;
        final android.opengl.GLSurfaceView view = mTextureView;
        final Handler handler = mBackgroundHandler;
        if (view == null || handler == null || !view.isShown()
                || !view.getHolder().getSurface().isValid()) {
            mSampledBrightest = -1;
            return;
        }
        final android.graphics.Bitmap bitmap =
                android.graphics.Bitmap.createBitmap(64, 36, android.graphics.Bitmap.Config.ARGB_8888);
        try {
            android.view.PixelCopy.request(view, bitmap, result -> {
                int brightest = -1;
                if (result == android.view.PixelCopy.SUCCESS) {
                    int[] pixels = new int[64 * 36];
                    bitmap.getPixels(pixels, 0, 64, 0, 0, 64, 36);
                    brightest = 0;
                    for (int pixel : pixels) {
                        brightest = Math.max(brightest, Math.max((pixel >> 16) & 0xff,
                                Math.max((pixel >> 8) & 0xff, pixel & 0xff)));
                    }
                }
                mSampledBrightest = brightest;
                bitmap.recycle();
            }, handler);
        } catch (RuntimeException unavailable) {
            mSampledBrightest = -1;
            bitmap.recycle();
        }
    }

    private int batteryPercent() {
        android.content.Intent i = activity.registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return 100;
        int level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
        int scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        return level < 0 ? 100 : level * 100 / Math.max(1, scale);
    }

    private boolean batteryCharging() {
        android.content.Intent i = activity.registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        return i != null && i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private long mUsableSpaceCachedBytes;
    private long mUsableSpaceCachedAtMs;

    /** statfs is main-thread I/O: refresh the free-space readout at most every few seconds. */
    private long cachedUsableSpace() {
        long now = SystemClock.elapsedRealtime();
        if (now - mUsableSpaceCachedAtMs > 5000 || mUsableSpaceCachedAtMs == 0) {
            try {
                mUsableSpaceCachedBytes = new File(Environment.getExternalStorageDirectory()
                        + "//DCIM//Camera//").getUsableSpace();
            } catch (Exception ignored) {
                mUsableSpaceCachedBytes = -1;
            }
            mUsableSpaceCachedAtMs = now;
        }
        return mUsableSpaceCachedBytes;
    }

    private void stopVideoRecTicker() {
        try {
            if (mVideoRecTickHandler != null && mVideoRecTickRunnable != null) {
                mVideoRecTickHandler.removeCallbacks(mVideoRecTickRunnable);
            }
        } catch (Exception ignored) {
        }
        mVideoRecTickRunnable = null;
    }

    private void mul(Rect in, double k) {
        in.bottom *= k;
        in.left *= k;
        in.right *= k;
        in.top *= k;
    }

    @TestOnly
    private static void mulForTest(Rect in, double k) {
        in.bottom *= k;
        in.left *= k;
        in.right *= k;
        in.top *= k;
    }

    @Override
    protected void finalize() throws Throwable {
        activity = null;
        cameraEventsListener = null;
        mCameraManager = null;
        mTextureView = null;
        super.finalize();
    }
    public void resumeCamera() {
        String cameraId = redirectKnownProviderRoute(
                PhotonCamera.getSettings().mCameraID);
        prepareProviderRecoveryForCamera(cameraId);
        synchronized (mVideoLock) {
            mSubjectClosing = false;
            mLiveTraceSwitches = 0;
            mIdleBaselineTraceCount = 0;
            cameraDisplayActive = true;
            if (retainsHikeRecording()) {
                mVideoAttempt.retainedInBackground = false;
                isCameraResumed = true;
                return;
            }
            if (isRecorderOnlyScreenOffRecording()) {
                isCameraResumed = true;
                return;
            }
        }
        isCameraResumed = true;
        // Fresh start after backgrounding: drop any switch queued before pause.
        lensSwitchScheduler.cancel();
        cycleStartScheduled = false;
        cycleStartRequestedMs = 0L;
        disconnectRecoveries.set(0);
        openToken.incrementAndGet();
        mPreviewTargetFormat = preferredPreviewTargetFormat();
        if (safePreviewWithoutRaw && mPreviewTargetFormat != ImageFormat.YUV_420_888)
            mPreviewTargetFormat = ImageFormat.JPEG;
        if (rejectProviderUnavailableCamera(cameraId)) return;
        processExecutor.execute(() -> {
            if (mTextureView == null)
                mTextureView = new GLPreview(activity);
            if (mTextureView.isAvailable()) {
                // The GL surface survived backgrounding (no onSurfaceCreated will
                // fire on resume), so open the camera directly against the
                // existing SurfaceTexture instead of waiting for a callback.
                Log.d(TAG,"ID:"+mCameraCharacteristicsMap.get(physicalID));
                Size optimal = getPreviewOutputSize(getSafeDisplay(),
                        mCameraCharacteristicsMap.get(physicalID),
                        PhotonCamera.getSettings().selectedMode);
                openCamera(optimal.getWidth(), optimal.getHeight());
            } else {
                mTextureView.setSurfaceTextureListener(mSurfaceTextureListener);
                // The availability callback is delivered through the main-thread
                // handler; it may have fired between the check above and arming
                // the listener. Re-check so the camera is never left waiting for
                // an event that already happened.
                if (mTextureView.isAvailable()) {
                    Size optimal = getPreviewOutputSize(getSafeDisplay(),
                            mCameraCharacteristicsMap.get(physicalID),
                            PhotonCamera.getSettings().selectedMode);
                    openCamera(optimal.getWidth(), optimal.getHeight());
                }
            }
        });
    }

    /**
     * Compares two {@code Size}s based on their areas.
     */
    static class CompareSizesByArea implements Comparator<Size> {

        @Override
        public int compare(Size lhs, Size rhs) {
            // We cast here to ensure the multiplications won't overflow
            return Long.signum((long) lhs.getWidth() * lhs.getHeight() -
                    (long) rhs.getWidth() * rhs.getHeight());
        }

    }

    /**
     * Applies Optical Image Stabilization (OIS) to a request. Video mode uses
     * the global Video OIS toggle (default on) and keeps OIS enabled alongside
     * EIS; still modes use their STEADY chip choice. This is the single
     * authority for OIS: support detection no longer gates the key, so a HAL
     * that hides its OIS characteristics still gets the setting attempted,
     * and unsupported devices simply reject it.
     *
     * @param builder        the builder for which to configure OIS
     * @param isStillCapture true for still capture requests, false for preview/record
     */
    private void applyOisMode(CaptureRequest.Builder builder, boolean isStillCapture) {
        if (builder == null) return;
        if (!isStillCapture && mTextureView != null) {
            mEisPreviewActive = isVideoMode() && PreferenceKeys.isSuperSteadyEis()
                    && (!mIsRecordingVideo || (mVideoAttempt != null && mVideoAttempt.eis != null));
            mTextureView.configureEis(mEisPreviewActive ? mCameraCharacteristics : null,
                    mEisPreviewActive && PreferenceKeys.isHorizonLock());
        }
        try {
            int mode;
            String source;
            if (isVideoMode()) {
                // Standard and OIS only both promise the optical stabilizer, whatever the
                // separately stored switch was left at. Off is STEADY Off.
                boolean on = PreferenceKeys.isVideoOisOn() || PreferenceKeys.isEisPhotoOn()
                        || PreferenceKeys.getVideoStabilization() == PreferenceKeys.STABILIZATION_OPTICAL;
                mode = on ? CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                        : CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF;
                source = "video-toggle";
            } else {
                CameraMode still = PhotonCamera.getSettings().selectedMode;
                String choice = PreferenceKeys.getPhotoStabilization(still);
                boolean isTripod = PhotonCamera.getGyro() != null
                        && PhotonCamera.getGyro().getTripod();
                boolean isContinuousCapture = still == CameraMode.UNLIMITED;
                mode = PhotoStabilization.opticalOn(choice, isTripod, isContinuousCapture)
                        ? CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                        : CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF;
                source = "steady=" + choice + "/" + still;
            }
            String memberId = getTunablePhysicalId();
            boolean standard = setOisMode(builder, mode, memberId);
            boolean vendor = setOplusOisMode(builder,
                    mode == CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON);
            if ((standard || vendor) && !isStillCapture) {
                Log.d(TAG, "OIS mode="
                        + (mode == CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON ? "ON" : "OFF")
                        + " source=" + source + " member=" + memberId
                        + " standard=" + standard + " oplus=" + vendor);
            }
        } catch (Exception e) {
            Log.w(TAG, "applyOisMode failed", e);
        }
    }

    /**
     * Sets LENS_OPTICAL_STABILIZATION_MODE on a request, duplicating it to the
     * active physical member on logical sessions so the right lens is
     * targeted. Returns true when the plain set succeeded.
     */
    private static final CaptureRequest.Key<Integer> OPLUS_OIS_KEY =
            new CaptureRequest.Key<>(PhotoStabilization.OPLUS_OIS_CONTROL_MODE, Integer.class);
    /** Cleared once the HAL rejects the vendor tag; the key is set without being advertised. */
    private volatile boolean mOplusOisTagUsable = true;
    private volatile boolean mEisPreviewActive;

    /**
     * Mirrors the OIS choice to the OPPO vendor key on every preview and still request. The key is
     * not in getAvailableCaptureRequestKeys, so it is gated on the vendor tag existing (set throws
     * IllegalArgumentException otherwise). 0 = normal OIS (CamX mode 3), 1 = OIS off (mode 5).
     */
    private boolean setOplusOisMode(CaptureRequest.Builder builder, boolean on) {
        if (!mOplusOisTagUsable) return false;
        try {
            builder.set(OPLUS_OIS_KEY, PhotoStabilization.oplusValue(on));
            return true;
        } catch (IllegalArgumentException e) {
            mOplusOisTagUsable = false;
            Log.d(TAG, "OPLUS_OIS vendor tag unavailable: " + e.getMessage());
            return false;
        } catch (RuntimeException e) {
            Log.w(TAG, "OPLUS_OIS key not accepted: " + e.getMessage());
            return false;
        }
    }

    /** Some HALs advertise OFF only even after reporting active OIS on this lens. */
    public boolean hasConfirmedOpticalStabilization() {
        return VendorTagUtils.isOisSupported(activity, mCameraCharacteristics, getTunablePhysicalId());
    }

    /** Applies the STEADY choice of a still mode to the live preview. */
    public void applyPhotoStabilization() {
        if (mPreviewRequestBuilder == null || isVideoMode()) return;
        applyOisMode(mPreviewRequestBuilder, false);
        rebuildPreviewBuilder();
    }

    /** Frames a burst may need: the Settings count or a larger fixed FRAMES choice. */
    private static int burstCapacity() {
        return Math.max(PhotonCamera.getSettings().frameCount, PreferenceKeys.getFixedStillFrames());
    }


    @SuppressWarnings({"unchecked", "rawtypes"})
    private boolean setOisMode(CaptureRequest.Builder builder, int mode, String memberId) {
        try {
            builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, mode);
        } catch (Exception e) {
            Log.w(TAG, "OIS key not accepted by this device: " + e.getMessage());
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                && memberId != null && !memberId.isEmpty()
                && !Objects.equals(memberId, getOpenDeviceId())) {
            try {
                builder.setPhysicalCameraKey(
                        CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, mode, memberId);
            } catch (Exception e) {
                Log.w(TAG, "OIS physical key not applied for member " + memberId, e);
            }
        }
        return true;
    }

    /**
     * Captures a single linear RAW frame for spot metering without triggering the photo save pipeline.
     * Guarded against buffer contention and fully non-blocking in continuous ZSL mode.
     */
    public void captureSingleRawForMetering(RawFrameCallback callback) {
        if (safePreviewWithoutRaw) {
            Log.w(TAG, "Spot RAW metering unavailable during RAW-less provider recovery");
            return;
        }
        if (mCameraDevice == null || mCaptureSession == null || mImageReaderRaw == null) {
            return;
        }
        // 1. Safety guard: reject measurement if camera is busy capturing or processing HDR bursts
        if (isProcessing || burst || mZslCapturing || hasIntervalCapture()) {
            Log.w(TAG, "captureSingleRawForMetering: camera pipeline busy, skipping measurement");
            return;
        }

        // 2. In ZSL mode, RAW frames stream continuously: intercept the next streaming frame with 0ms freeze
        if (isZslMode()) {
            mPendingRawMeteringCallback = callback;
            return;
        }

        // 3. Non-ZSL mode (Photo / Night): submit isolated single-shot RAW capture preserving live AF/AE lock
        try {
            CaptureRequest.Builder builder;
            if (mPreviewRequestBuilder != null) {
                // Inherit exact live 3A state (locked AF mode, lens distance, regions, OIS) to avoid resetting focus
                builder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                
                Integer afMode = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_MODE);
                if (afMode != null) builder.set(CaptureRequest.CONTROL_AF_MODE, afMode);
                
                Float focusDist = mPreviewRequestBuilder.get(CaptureRequest.LENS_FOCUS_DISTANCE);
                if (focusDist != null) builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, focusDist);

                MeteringRectangle[] afRegs = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS);
                if (afRegs != null) builder.set(CaptureRequest.CONTROL_AF_REGIONS, afRegs);

                MeteringRectangle[] aeRegs = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AE_REGIONS);
                if (aeRegs != null) builder.set(CaptureRequest.CONTROL_AE_REGIONS, aeRegs);

                Integer aeMode = mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AE_MODE);
                if (aeMode != null) builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode);
            } else {
                builder = mCameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            }

            builder.addTarget(mImageReaderRaw.getSurface());

            if (mPreviewExposureTime > 0) {
                builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, mPreviewExposureTime);
            }
            if (mPreviewIso > 0) {
                builder.set(CaptureRequest.SENSOR_SENSITIVITY, mPreviewIso);
            }

            mPendingRawMeteringCallback = callback;
            mCaptureSession.capture(builder.build(), null, mBackgroundHandler);
        } catch (Exception e) {
            mPendingRawMeteringCallback = null;
            Log.e(TAG, "captureSingleRawForMetering failed: " + e.getMessage());
        }
    }

    public static class CameraProperties {
        private final Float minFocal = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        private final Float maxFocal = mCameraCharacteristics.get(CameraCharacteristics.LENS_INFO_HYPERFOCAL_DISTANCE);
        public Range<Float> focusRange = (!(minFocal == null || maxFocal == null || minFocal == 0.0f)) ? new Range<>(Math.min(minFocal, maxFocal), Math.max(minFocal, maxFocal)) : null;
        public Range<Integer> isoRange = new Range<>(IsoExpoSelector.getISOLOWExt(), IsoExpoSelector.getISOHIGHExt());
        public Range<Long> expRange = new Range<>(IsoExpoSelector.getEXPLOW(), IsoExpoSelector.getEXPHIGH());
        private final float evStep = mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP).floatValue();
        public Range<Float> evRange = new Range<>((mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE).getLower() * evStep),
                (mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE).getUpper() * evStep));

        public CameraProperties() {
            logIt();
        }

        private void logIt() {
            String lens = PhotonCamera.getSettings().mCameraID;
            Log.d(TAG, "focusRange(" + lens + ") : " + (focusRange == null ? "Fixed [" + maxFocal + "]" : focusRange.toString()));
            Log.d(TAG, "isoRange(" + lens + ") : " + isoRange.toString());
            Log.d(TAG, "expRange(" + lens + ") : " + expRange.toString());
            Log.d(TAG, "evCompRange(" + lens + ") : " + evRange.toString());
        }

    }
}
