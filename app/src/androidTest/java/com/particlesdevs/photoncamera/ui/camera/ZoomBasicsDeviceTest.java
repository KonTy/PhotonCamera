package com.particlesdevs.photoncamera.ui.camera;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Rect;
import android.graphics.Matrix;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraCaptureSession;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.view.WindowCallbackWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.slider.Slider;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.ZoomSliderMapper;
import com.particlesdevs.photoncamera.ui.SplashActivity;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Opt-in real-device test: operates the canonical UI and retains its recording. */
@RunWith(AndroidJUnit4.class)
public class ZoomBasicsDeviceTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private CameraActivity activity;
    private Window.Callback originalCallback;

    @Test public void actualSlowPhotoPinchEscapesNativeDetent() {
        assumeTrue("Requires explicit device-test consent, idle writers and verified data preservation",
                "true".equals(InstrumentationRegistry.getArguments().getString("cameraBasicsAuthorized")));
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                CameraActivity.class.getName(), null, false);
        try {
            instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(),
                    SplashActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activity = (CameraActivity) instrumentation.waitForMonitorWithTimeout(monitor, 15000);
            assertNotNull("Canonical camera activity did not resume", activity);
            await("Main video preview is not ready", () -> camera() != null
                    && "2".equals(PhotonCamera.getSettings().mCameraID)
                    && PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO
                    && sensorTime() > 0 && activity.hasWindowFocus());
            assertFalse("A writer was already active", camera().mIsRecordingVideo);
            tapDescription("Photo");
            await("Photo preview did not resume", () ->
                    PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO && sensorTime() > 0);
            observePhysicalCrop("photo native", sensorTime());
            assertEquals(1f, camera().getZoomRatio(), 0.01f);
            long before = sensorTime();
            pinch(40);
            await("Small photo scale increments remained stuck at the native detent",
                    () -> camera().getZoomRatio() > 1.15f);
            observePhysicalCrop("slow photo pinch", before);
            assertFalse("Photo pinch started a writer", camera().mIsRecordingVideo);
            Log.i("ZoomBasicsDeviceTest", "PHOTO_SLOW_PINCH_PASS no optical or saved-photo claim");
        } finally {
            instrumentation.removeMonitor(monitor);
            if (activity != null && camera() != null && !camera().mIsRecordingVideo
                    && PhotonCamera.getSettings().selectedMode == CameraMode.PHOTO) {
                tapDescription("Video");
                await("Original Video mode did not resume",
                        () -> PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO);
            }
        }
    }

    @Test public void actualPinchSliderLensTransitionsAndRecording() {
        assumeTrue("Requires explicit device-test consent, idle writers and verified data preservation",
                "true".equals(InstrumentationRegistry.getArguments().getString("cameraBasicsAuthorized")));
        Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(
                CameraActivity.class.getName(), null, false);
        try {
            instrumentation.startActivitySync(new Intent(instrumentation.getTargetContext(),
                    SplashActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            activity = (CameraActivity) instrumentation.waitForMonitorWithTimeout(monitor, 15000);
            assertNotNull("Canonical camera activity did not resume", activity);
            await("Fresh main-camera video preview", () -> camera() != null
                    && "2".equals(PhotonCamera.getSettings().mCameraID)
                    && PhotonCamera.getSettings().selectedMode == CameraMode.VIDEO
                    && sensorTime() > 0);
            assertFalse("A writer was already active", camera().mIsRecordingVideo);
            assertFalse("This test requires the direct physical camera route", camera().isVideoLogicalActive());
            assertFalse("This test requires the existing unlocked auto-lens mode", camera().isLensSwitchLocked());
            instrumentation.waitForIdleSync();
            await("Canonical window is not ready for input", () -> activity.hasWindowFocus()
                    && activity.findViewById(R.id.shutter_button).isShown());
            instrumentation.runOnMainSync(() -> {
                originalCallback = activity.getWindow().getCallback();
                activity.getWindow().setCallback(new WindowCallbackWrapper(originalCallback) {
                    @Override public boolean dispatchTouchEvent(MotionEvent event) {
                        boolean handled = super.dispatchTouchEvent(event);
                        Log.i("ZoomBasicsDeviceTest", "touch action=" + event.getActionMasked()
                                + " pointers=" + event.getPointerCount() + " handled=" + handled
                                + " zoom=" + camera().getZoomRatio());
                        return handled;
                    }
                });
            });
            float minimum = camera().getMinZoom(), maximum = camera().getMaxZoom();
            assertTrue("No digital zoom range", minimum < 1f && maximum > 10f);
            pinch();
            await("Real pinch did not change effective zoom", () -> camera().getZoomRatio() > 1.15f);
            observePhysicalCrop("pinch", sensorTime());
            for (float zoom : new float[]{minimum, 1f, 1.5f, 3f, 6f, 9.8f, maximum, 1f}) {
                sliderZoom(zoom);
            }
            long beforeMain = sensorTime();
            float[] mainButton = main(() -> {
                ViewGroup lenses = activity.findViewById(R.id.aux_buttons_container);
                for (int i = 0; i < lenses.getChildCount(); i++) {
                    View child = lenses.getChildAt(i);
                    if (child instanceof TextView && "1x".contentEquals(((TextView) child).getText())) {
                        Rect bounds = new Rect();
                        assertTrue(child.getGlobalVisibleRect(bounds));
                        return new float[]{bounds.centerX(), bounds.centerY()};
                    }
                }
                throw new AssertionError("Native main lens button missing");
            });
            tap(mainButton);
            await("Native main lens did not resume", () -> "2".equals(PhotonCamera.getSettings().mCameraID));
            observePhysicalCrop("native main button", beforeMain);
            assertEquals("2", PhotonCamera.getSettings().mCameraID);
            tap(R.id.shutter_button);
            await("Recording did not start", () -> camera().mIsRecordingVideo);
            SystemClock.sleep(3000);
            sliderZoom(2f);
            assertTrue("Zoom ended the owned recording", camera().mIsRecordingVideo);
            assertEquals("Recording zoom must not reopen another lens", "2",
                    PhotonCamera.getSettings().mCameraID);
            SystemClock.sleep(3000);
            tap(R.id.shutter_button);
            await("Recording did not retire", () -> !camera().mIsRecordingVideo);
            sliderZoom(1f);
            Log.i("ZoomBasicsDeviceTest", "UI_ZOOM_PASS recording requires external full decode/cadence audit");
        } finally {
            instrumentation.removeMonitor(monitor);
            if (activity != null && camera() != null && camera().mIsRecordingVideo) {
                CharSequence description = main(() ->
                        activity.findViewById(R.id.shutter_button).getContentDescription());
                if ("Stop recording".contentEquals(description)) {
                    tap(R.id.shutter_button);
                    await("Failed test could not normally retire its recording", () -> !camera().mIsRecordingVideo);
                }
            }
            if (activity != null && originalCallback != null) {
                instrumentation.runOnMainSync(() -> activity.getWindow().setCallback(originalCallback));
            }
        }
    }

    private CaptureController camera() {
        return PhotonCamera.getCaptureController();
    }

    private long sensorTime() {
        CaptureResult result = CaptureController.mPreviewCaptureResult;
        Long timestamp = result == null ? null : result.get(CaptureResult.SENSOR_TIMESTAMP);
        return timestamp == null ? 0 : timestamp;
    }

    private void sliderZoom(float zoom) {
        pinch();
        int progress = ZoomSliderMapper.zoomToProgress(zoom, 1000,
                camera().getMinZoom(), camera().getMaxZoom());
        float[] position = main(() -> {
            Slider slider = activity.findViewById(R.id.zoom_slider);
            assertTrue("Real pinch did not reveal the slider", slider.isShown());
            float padding = slider.getTrackSidePadding();
            float[] point = {padding + (slider.getWidth() - 2f * padding) * progress / 1000f,
                    slider.getHeight() / 2f};
            Matrix transform = new Matrix();
            slider.transformMatrixToGlobal(transform);
            transform.mapPoints(point);
            return point;
        });
        long before = sensorTime();
        tap(position);
        float expected = ZoomSliderMapper.progressToZoom(progress, 1000,
                camera().getMinZoom(), camera().getMaxZoom());
        await("Slider zoom did not reach requested position " + zoom,
                () -> Math.abs(camera().getZoomRatio() - expected) < Math.max(0.02f, expected * 0.01f));
        observePhysicalCrop("slider requested=" + zoom + " effective=" + expected, before);
    }

    private void observePhysicalCrop(String label, long before) {
        AtomicReference<CaptureResult> observed = new AtomicReference<>();
        await("No current sensor/result after " + label, () -> {
            CaptureResult result = CaptureController.mPreviewCaptureResult;
            CameraDevice device = (CameraDevice) cameraField("mCameraDevice");
            CameraCaptureSession session = (CameraCaptureSession) cameraField("mCaptureSession");
            CaptureRequest current = (CaptureRequest) cameraField("mPreviewInputRequest");
            if (result == null || current == null || device == null || session == null
                    || session.getDevice() != device || !device.getId().equals(PhotonCamera.getSettings().mCameraID)
                    || result.getRequest() != current || sensorTime() <= before) return false;
            observed.set(result);
            return true;
        });
        CaptureResult result = observed.get();
        CaptureRequest request = result.getRequest();
        Float ratio = request.get(CaptureRequest.CONTROL_ZOOM_RATIO);
        assertNotNull(ratio);
        Float deliveredRatio = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
        assertNotNull(deliveredRatio);
        assertEquals("HAL did not report the requested zoom ratio", ratio, deliveredRatio, 0.02f);
        Rect crop = request.get(CaptureRequest.SCALER_CROP_REGION);
        assertNotNull(crop);
        assertTrue(crop.width() > 0 && crop.height() > 0);
        assertEquals("Ratio zoom must not also crop the sensor",
                CaptureController.mCameraCharacteristics.get(
                        android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE), crop);
        Log.i("ZoomBasicsDeviceTest", label + " camera=" + PhotonCamera.getSettings().mCameraID
                + " zoom=" + camera().getZoomRatio() + " requestedCrop=" + crop
                + " actualCrop=" + result.get(CaptureResult.SCALER_CROP_REGION)
                + " actualRatio=" + result.get(CaptureResult.CONTROL_ZOOM_RATIO)
                + " sensorTimestamp=" + result.get(CaptureResult.SENSOR_TIMESTAMP));
    }

    private Object cameraField(String name) {
        try {
            java.lang.reflect.Field field = CaptureController.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(camera());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError("Cannot observe the actual camera owner", error);
        }
    }

    private void pinch() {
        pinch(20);
    }

    private void pinch(int steps) {
        Rect frame = main(() -> {
            Rect bounds = new Rect();
            assertTrue(activity.findViewById(R.id.layout_viewfinder).getGlobalVisibleRect(bounds));
            return bounds;
        });
        float y = frame.centerY(), x = frame.centerX();
        Log.i("ZoomBasicsDeviceTest", "pinch bounds=" + frame + " initialZoom=" + camera().getZoomRatio()
                + " minimumSpan=" + ViewConfiguration.get(activity).getScaledMinimumScalingSpan());
        long down = SystemClock.uptimeMillis();
        pointer(down, MotionEvent.ACTION_DOWN, x, y, frame.width() * 0.42f, 1);
        pointer(down, MotionEvent.ACTION_POINTER_DOWN | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                x, y, frame.width() * 0.42f, 2);
        for (int step = 1; step <= steps; step++) {
            SystemClock.sleep(16);
            pointer(down, MotionEvent.ACTION_MOVE, x, y,
                    frame.width() * (0.42f + step * 0.26f / steps), 2);
        }
        pointer(down, MotionEvent.ACTION_POINTER_UP | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                x, y, frame.width() * 0.68f, 2);
        pointer(down, MotionEvent.ACTION_UP, x, y, frame.width() * 0.68f, 1);
    }

    private void pointer(long down, int action, float x, float y, float distance, int count) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coordinates = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i;
            properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coordinates[i] = new MotionEvent.PointerCoords();
            coordinates[i].x = x + (i == 0 ? -distance : distance) / 2f;
            coordinates[i].y = y;
            coordinates[i].pressure = 1f;
            coordinates[i].size = 1f;
        }
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, count,
                properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try {
            instrumentation.sendPointerSync(event);
        } finally {
            event.recycle();
        }
    }

    private void tap(int id) {
        float[] position = main(() -> {
            View view = activity.findViewById(id);
            assertTrue(view.isShown() && view.isEnabled());
            int[] location = new int[2];
            view.getLocationOnScreen(location);
            return new float[]{location[0] + view.getWidth() / 2f, location[1] + view.getHeight() / 2f};
        });
        tap(position);
    }

    private void tapDescription(String description) {
        long deadline = SystemClock.uptimeMillis() + 5000;
        while (SystemClock.uptimeMillis() < deadline) {
            android.view.accessibility.AccessibilityNodeInfo root =
                    instrumentation.getUiAutomation().getRootInActiveWindow();
            if (root != null) {
                java.util.List<android.view.accessibility.AccessibilityNodeInfo> matches =
                        new java.util.ArrayList<>();
                java.util.ArrayDeque<android.view.accessibility.AccessibilityNodeInfo> pending =
                        new java.util.ArrayDeque<>();
                pending.add(root);
                int visited = 0;
                while (!pending.isEmpty()) {
                    assertTrue("Unexpectedly large accessibility tree", ++visited <= 1000);
                    android.view.accessibility.AccessibilityNodeInfo node = pending.remove();
                    if (android.text.TextUtils.equals(description, node.getContentDescription())
                            && node.isVisibleToUser() && node.isEnabled() && node.isClickable()
                            && android.text.TextUtils.equals(instrumentation.getTargetContext().getPackageName(),
                                    node.getPackageName())) {
                        matches.add(node);
                    }
                    for (int i = 0; i < node.getChildCount(); i++) {
                        android.view.accessibility.AccessibilityNodeInfo child = node.getChild(i);
                        if (child != null) pending.add(child);
                    }
                }
                if (!matches.isEmpty()) {
                    assertEquals("Ambiguous mode control: " + description, 1, matches.size());
                    Rect bounds = new Rect();
                    matches.get(0).getBoundsInScreen(bounds);
                    assertFalse("Mode control has no visible bounds", bounds.isEmpty());
                    tap(new float[]{bounds.centerX(), bounds.centerY()});
                    return;
                }
            }
            SystemClock.sleep(100);
        }
        fail("No visible canonical accessibility mode control: " + description);
    }

    private void tap(float[] position) {
        long down = SystemClock.uptimeMillis();
        pointer(down, MotionEvent.ACTION_DOWN, position[0], position[1], 0, 1);
        pointer(down, MotionEvent.ACTION_UP, position[0], position[1], 0, 1);
    }

    private <T> T main(Supplier<T> read) {
        AtomicReference<T> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> result.set(read.get()));
        return result.get();
    }

    private void await(String message, BooleanSupplier condition) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline) {
            if (main(condition::getAsBoolean)) return;
            SystemClock.sleep(100);
        }
        fail(message);
    }
}
