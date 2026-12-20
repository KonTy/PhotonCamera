package com.particlesdevs.photoncamera.processing.eis;

import android.content.Context;
import android.graphics.Rect;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.SizeF;
import android.view.Surface;

/**
 * One Super steady recording: owns the gyro listener and the {@link EisGlRenderer}. Both
 * exist only between {@link #start} and {@link #stop}, so nothing runs while the mode is off.
 */
public final class EisCapture implements SensorEventListener {
    /** Share of the frame given up as stabilisation headroom. */
    public static final double CROP = 0.15;
    private static final double SIGMA_SECONDS = 0.15;
    private static final long RING_BUDGET_BYTES = 256L << 20;

    private final EisGlRenderer renderer;
    private final SensorManager sensors;
    private final HandlerThread sensorThread = new HandlerThread("eis-gyro");
    private volatile boolean listening;

    private EisCapture(EisGlRenderer renderer, SensorManager sensors) {
        this.renderer = renderer;
        this.sensors = sensors;
    }

    /**
     * Returns the Surface the camera must target, or null when Super steady cannot run (no gyro,
     * non-realtime timestamps, front camera, unusable intrinsics, GL failure). The caller then
     * records unstabilised.
     */
    public static EisCapture start(Context context, CameraCharacteristics cc, int width, int height,
                                   double fps, boolean horizonLock, Surface encoderSurface, Surface[] cameraTarget) {
        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor gyro = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
        Integer source = cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        Integer orientation = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
        if (gyro == null || orientation == null
                || facing == null || facing != CameraCharacteristics.LENS_FACING_BACK
                || source == null || source != CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME) {
            return null;
        }
        WarpModel model = modelFor(cc, width, height, CROP);
        if (model == null) return null;
        int lookahead = EisGlRenderer.lookaheadFor(width, height, fps, RING_BUDGET_BYTES);
        EisPlanner.Config cfg = new EisPlanner.Config(model, orientation, lookahead, SIGMA_SECONDS, fps, horizonLock);
        EisGlRenderer renderer = new EisGlRenderer(cfg, encoderSurface);
        EisCapture capture = new EisCapture(renderer, sm);
        cameraTarget[0] = renderer.start();
        capture.sensorThread.start();
        if (!sm.registerListener(capture, gyro, SensorManager.SENSOR_DELAY_FASTEST,
                new Handler(capture.sensorThread.getLooper()))) {
            capture.stop();
            return null;
        }
        Sensor accel = horizonLock ? sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        if (accel != null) {
            sm.registerListener(capture, accel, SensorManager.SENSOR_DELAY_GAME,
                    new Handler(capture.sensorThread.getLooper()));
        }
        capture.listening = true;
        return capture;
    }

    /** Pinhole model for a stream of the given size derived from the camera's calibration. */
    static WarpModel modelFor(CameraCharacteristics cc, int width, int height, double crop) {
        Rect array = cc.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        if (array == null) array = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        if (array == null) return null;
        float[] k = cc.get(CameraCharacteristics.LENS_INTRINSIC_CALIBRATION);
        float[] focals = cc.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
        SizeF physical = cc.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
        double[] in = intrinsics(array.width(), array.height(), width, height, k,
                focals == null || focals.length == 0 ? 0 : focals[0],
                physical == null ? 0 : physical.getWidth());
        if (in == null) return null;
        return new WarpModel(width, height, in[0], in[1], in[2], in[3], WarpModel.zoomForCrop(crop));
    }

    /**
     * Intrinsics (fx, fy, cx, cy) in stream pixels. The stream is the active array scaled to the
     * stream width and centre-cropped vertically; calibration is preferred, the focal length in
     * millimetres is the fallback. Null when neither is usable.
     */
    static double[] intrinsics(int arrayW, int arrayH, int width, int height, float[] k,
                               double focalMm, double sensorWidthMm) {
        double scale = (double) width / arrayW;
        double fx, fy, cx, cy;
        if (k != null && k.length >= 4 && k[0] > 0 && k[1] > 0) {
            fx = k[0];
            fy = k[1];
            cx = k[2];
            cy = k[3];
        } else if (focalMm > 0 && sensorWidthMm > 0) {
            fx = fy = focalMm / sensorWidthMm * arrayW;
            cx = arrayW / 2.0;
            cy = arrayH / 2.0;
        } else {
            return null;
        }
        double cropTop = (arrayH - height / scale) / 2.0;
        return new double[]{fx * scale, fy * scale, cx * scale, (cy - cropTop) * scale};
    }

    public void onFrame(long timestampNs, Long exposureNs, Long skewNs) {
        renderer.onFrameMeta(timestampNs, exposureNs == null ? 0 : exposureNs, skewNs == null ? 0 : skewNs);
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        if (e.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            renderer.onAccel(e.timestamp, e.values[0], e.values[1], e.values[2]);
        } else {
            renderer.onGyro(e.timestamp, e.values[0], e.values[1], e.values[2]);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** Flushes the delayed frames into the encoder, then releases sensor, GL and encoder surface. */
    public void stop() {
        if (listening) {
            sensors.unregisterListener(this);
            listening = false;
        }
        sensorThread.quitSafely();
        renderer.stop();
    }
}
