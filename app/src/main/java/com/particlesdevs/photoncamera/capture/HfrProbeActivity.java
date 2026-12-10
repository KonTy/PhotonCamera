package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Range;

import com.particlesdevs.photoncamera.util.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Hidden diagnostic: opens a normal (non-constrained) session at 4K with AE [120,120] and, optionally, the vendor
 * ForceSensorMode session parameter set to an HFR sensor mode, then logs the real frame rate for five seconds.
 * Armed only by the adb-writable file files/hfr_probe (optional content: camera id); the file is consumed on run.
 * Start with: am start -n com.particlesdevs.photoncamera/.capture.HfrProbeActivity
 */
public final class HfrProbeActivity extends Activity {
    private static final String TAG = "HfrProbe";
    private static final String MODE_TABLE = "org.quic.camera2.sensormode.info.SensorModeTable";
    private static final String FORCE_MODE = "org.codeaurora.qcamera3.sessionParameters.ForceSensorMode";
    private static final int WIDTH = 3840, HEIGHT = 2160, TARGET_FPS = 120;
    private static final long WINDOW_MS = 5000;

    /** Table layout: [count, fieldsPerMode, then count entries of (width, height, fps)]; returns mode indexes. */
    static List<Integer> modesFor(int[] table, int width, int height, int minFps) {
        List<Integer> out = new ArrayList<>();
        if (table == null || table.length < 5 || table[1] != 3) return out;
        int count = Math.min(table[0], (table.length - 2) / 3);
        for (int i = 0; i < count; i++) {
            int base = 2 + i * 3;
            if (table[base] == width && table[base + 1] == height && table[base + 2] >= minFps) out.add(i);
        }
        return out;
    }

    /** Mean frame rate from sensor timestamps in ns; 0 when fewer than two frames. */
    static double fpsOf(List<Long> stampsNs) {
        if (stampsNs.size() < 2) return 0;
        long span = stampsNs.get(stampsNs.size() - 1) - stampsNs.get(0);
        return span <= 0 ? 0 : (stampsNs.size() - 1) * 1e9 / span;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        File flag = new File(getExternalFilesDir(null), "hfr_probe");
        if (!flag.isFile() || checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            finish();
            return;
        }
        String id = "2";
        try {
            String text = new String(java.nio.file.Files.readAllBytes(flag.toPath())).trim();
            if (!text.isEmpty()) id = text;
        } catch (Throwable ignored) {
        }
        flag.delete();
        final String cameraId = id;
        new Thread(() -> {
            try {
                run(cameraId);
            } catch (Throwable t) {
                Log.e(TAG, "probe failed", t);
            }
            runOnUiThread(this::finish);
        }, "HfrProbe").start();
    }

    private void run(String id) throws Exception {
        CameraManager manager = getSystemService(CameraManager.class);
        CameraCharacteristics cc = manager.getCameraCharacteristics(id);
        int[] table = null;
        try {
            table = cc.get(new CameraCharacteristics.Key<>(MODE_TABLE, int[].class));
        } catch (Throwable t) {
            Log.w(TAG, "no sensor mode table " + t);
        }
        List<Integer> modes = modesFor(table, WIDTH, HEIGHT, TARGET_FPS);
        Log.i(TAG, "camera=" + id + " tableLen=" + (table == null ? -1 : table.length) + " hfrModes=" + modes);
        attempt(manager, id, -1);
        for (int mode : modes) attempt(manager, id, mode);
        Log.i(TAG, "done");
    }

    private void attempt(CameraManager manager, String id, int forcedMode) throws Exception {
        HandlerThread thread = new HandlerThread("HfrProbeCam");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        Executor executor = handler::post;
        ImageReader reader = ImageReader.newInstance(WIDTH, HEIGHT, ImageFormat.YUV_420_888, 4);
        reader.setOnImageAvailableListener(r -> {
            Image image = r.acquireLatestImage();
            if (image != null) image.close();
        }, handler);
        CameraDevice[] device = new CameraDevice[1];
        CountDownLatch opened = new CountDownLatch(1);
        String label = "mode=" + forcedMode;
        try {
            manager.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { device[0] = d; opened.countDown(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); opened.countDown(); }
                @Override public void onError(CameraDevice d, int e) {
                    Log.e(TAG, label + " open error=" + e);
                    d.close();
                    opened.countDown();
                }
            }, handler);
            if (!opened.await(5, TimeUnit.SECONDS) || device[0] == null) return;
            CaptureRequest.Builder builder = device[0].createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
            builder.addTarget(reader.getSurface());
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(TARGET_FPS, TARGET_FPS));
            if (forcedMode >= 0) {
                try {
                    builder.set(new CaptureRequest.Key<>(FORCE_MODE, Byte.class), (byte) forcedMode);
                } catch (Throwable t) {
                    Log.w(TAG, label + " ForceSensorMode rejected " + t);
                }
            }
            CaptureRequest request = builder.build();
            List<Long> stamps = new ArrayList<>();
            int[] failures = {0};
            CountDownLatch configured = new CountDownLatch(1);
            CameraCaptureSession[] session = new CameraCaptureSession[1];
            SessionConfiguration config = new SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                    java.util.Collections.singletonList(new OutputConfiguration(reader.getSurface())), executor,
                    new CameraCaptureSession.StateCallback() {
                        @Override public void onConfigured(CameraCaptureSession s) { session[0] = s; configured.countDown(); }
                        @Override public void onConfigureFailed(CameraCaptureSession s) {
                            Log.e(TAG, label + " configure failed");
                            configured.countDown();
                        }
                    });
            config.setSessionParameters(request);
            device[0].createCaptureSession(config);
            if (!configured.await(8, TimeUnit.SECONDS) || session[0] == null) return;
            session[0].setRepeatingRequest(request, new CameraCaptureSession.CaptureCallback() {
                @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult result) {
                    Long t = result.get(CaptureResult.SENSOR_TIMESTAMP);
                    if (t != null) synchronized (stamps) { stamps.add(t); }
                }
                @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r,
                                                      android.hardware.camera2.CaptureFailure f) {
                    failures[0]++;
                }
            }, handler);
            Thread.sleep(WINDOW_MS);
            session[0].close();
            List<Long> copy;
            synchronized (stamps) { copy = new ArrayList<>(stamps); }
            Log.i(TAG, label + " frames=" + copy.size() + " failures=" + failures[0] + " fps="
                    + String.format(java.util.Locale.US, "%.1f", fpsOf(copy)));
        } catch (Throwable t) {
            Log.e(TAG, label + " failed", t);
        } finally {
            if (device[0] != null) device[0].close();
            reader.close();
            thread.quitSafely();
            Thread.sleep(500);
        }
    }
}
