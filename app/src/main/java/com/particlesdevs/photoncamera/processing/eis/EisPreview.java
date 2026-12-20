package com.particlesdevs.photoncamera.processing.eis;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Handler;
import android.os.HandlerThread;

/**
 * Zero-lag causal preview stabilizer for Super Steady and Horizon Lock.
 * Runs gyro/accel on a dedicated HandlerThread (never the main UI thread) and
 * maintains a low-pass reference orientation that chases the live gyro orientation:
 * fast hand tremors (2-15 Hz) are counter-rotated immediately while deliberate pans
 * follow smoothly within the 15% crop margin.
 */
public final class EisPreview implements SensorEventListener {
    /** Smoothing time constant for the low-pass camera path (seconds). */
    private static final double SMOOTH_TAU_S = 0.25;
    private static final double GRAVITY_TAU_S = 1.5;
    private static final double ROLL_EASE = 0.14;
    private static final long MAX_GAP_NS = 200_000_000L;

    private final SensorManager sensors;
    private final HandlerThread sensorThread = new HandlerThread("eis-preview-gyro");
    private final WarpModel model;
    private final CropGuard guard;
    private final CameraCharacteristics camera;
    private final int sensorOrientation;
    private final boolean horizon;

    private final GyroIntegrator gyro = new GyroIntegrator();
    private Quat smoothed = Quat.IDENTITY;
    private long lastFrameNs;
    private long lastGyroNs;
    private double[] upWorld;
    private long lastAccelNs;
    private double rollState;
    private double uprightAxis = Double.NaN;

    private double[] rotation = Quat.IDENTITY.matrix();
    private final float[] warp = new float[16];
    private final float[] combined = new float[16];
    public volatile long midpointNs;

    private EisPreview(SensorManager sensors, CameraCharacteristics camera, WarpModel model,
                       int orientation, boolean horizon) {
        this.sensors = sensors;
        this.camera = camera;
        this.model = model;
        this.guard = new CropGuard(model);
        this.sensorOrientation = orientation;
        this.horizon = horizon;
        warp[10] = warp[15] = 1f;
    }

    public boolean matches(CameraCharacteristics cc, boolean lock) {
        return camera == cc && horizon == lock;
    }

    public static EisPreview start(Context context, CameraCharacteristics cc, boolean horizon) {
        if (cc == null || !Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK)
                .equals(cc.get(CameraCharacteristics.LENS_FACING))
                || !Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                .equals(cc.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE))) return null;
        Integer orientation = cc.get(CameraCharacteristics.SENSOR_ORIENTATION);
        WarpModel model = EisCapture.modelFor(cc, 3840, 2160, EisCapture.CROP);
        SensorManager sm = context.getSystemService(SensorManager.class);
        if (orientation == null || model == null || sm == null) return null;
        Sensor gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null) return null;
        EisPreview preview = new EisPreview(sm, cc, model, orientation, horizon);
        preview.sensorThread.start();
        Handler h = new Handler(preview.sensorThread.getLooper());
        if (!sm.registerListener(preview, gyro, SensorManager.SENSOR_DELAY_FASTEST, h)) {
            preview.sensorThread.quitSafely();
            return null;
        }
        if (horizon) {
            Sensor gravity = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (gravity != null) sm.registerListener(preview, gravity, SensorManager.SENSOR_DELAY_GAME, h);
        }
        return preview;
    }

    public void stop() {
        sensors.unregisterListener(this);
        sensorThread.quitSafely();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override public synchronized void onSensorChanged(SensorEvent event) {
        float[] v = event.values;
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            double[] c = AxisMap.toCamera(v[0], v[1], v[2], sensorOrientation);
            gyro.add(event.timestamp, c[0], c[1], c[2]);
            lastGyroNs = event.timestamp;
            if (lastFrameNs == 0) gyro.pruneBefore(event.timestamp - 500_000_000L);
        } else if (horizon && !gyro.isEmpty()) {
            double mag = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            if (Math.abs(mag - 9.81) > 1.5) return;
            Quat q = gyro.orientationAt(event.timestamp);
            if (q == null) q = gyro.latest();
            double[] c = AxisMap.toCamera(v[0] / mag, v[1] / mag, v[2] / mag, sensorOrientation);
            double[] w = q.rotate(c[0], c[1], c[2]);
            if (upWorld == null) {
                upWorld = w;
            } else {
                double a = Math.min(1.0, Math.max(0.0, (event.timestamp - lastAccelNs) * 1e-9 / GRAVITY_TAU_S));
                double x = upWorld[0] + a * (w[0] - upWorld[0]);
                double y = upWorld[1] + a * (w[1] - upWorld[1]);
                double z = upWorld[2] + a * (w[2] - upWorld[2]);
                double n = Math.sqrt(x * x + y * y + z * z);
                if (n > 1e-6) { upWorld[0] = x / n; upWorld[1] = y / n; upWorld[2] = z / n; }
            }
            lastAccelNs = event.timestamp;
        }
    }

    /** Compose the zero-lag centre-row warp in normalized, top-down sensor coordinates. */
    public void apply(long timestamp, float[] texture) {
        double[] rot;
        synchronized (this) {
            if (timestamp > 0 && !gyro.isEmpty()) {
                long t = Math.min(timestamp + midpointNs, lastGyroNs);
                if (t > lastFrameNs) {
                    Quat cur = gyro.orientationAt(t);
                    if (cur == null) cur = gyro.latest();
                    long dtNs = lastFrameNs == 0 ? 0 : t - lastFrameNs;
                    if (dtNs <= 0 || dtNs > MAX_GAP_NS) {
                        smoothed = cur;
                    } else {
                        double alpha = 1.0 - Math.exp(-(dtNs * 1e-9) / SMOOTH_TAU_S);
                        smoothed = Quat.slerp(smoothed, cur, alpha);
                    }
                    double[] delta = cur.conj().mul(smoothed).log();
                    double k = Math.min(1.0, 0.96 * guard.maxScale(delta));
                    Quat corr = Quat.exp(delta[0] * k, delta[1] * k, delta[2] * k);
                    if (horizon && upWorld != null) {
                        Quat level = cur.mul(corr);
                        double[] up = level.conj().rotate(upWorld[0], upWorld[1], upWorld[2]);
                        double target = rollState;
                        if (up[0] * up[0] + up[1] * up[1] >= 0.04) {
                            double angle = Math.atan2(up[0], -up[1]);
                            if (Double.isNaN(uprightAxis))
                                uprightAxis = Math.rint(angle / (Math.PI / 2)) * (Math.PI / 2);
                            target += Math.IEEEremainder(angle - uprightAxis - rollState, 2 * Math.PI);
                        }
                        double want = rollState + ROLL_EASE * (target - rollState);
                        double lo = 0, hi = 1;
                        if (model.coversOutput(corr.mul(Quat.exp(0, 0, want)).matrix(), CropGuard.MARGIN)) lo = 1;
                        else for (int i = 0; i < 12; i++) {
                            double mid = (lo + hi) * 0.5;
                            if (model.coversOutput(corr.mul(Quat.exp(0, 0, want * mid)).matrix(), CropGuard.MARGIN)) lo = mid;
                            else hi = mid;
                        }
                        rollState = want * lo;
                        corr = corr.mul(Quat.exp(0, 0, rollState));
                    }
                    rotation = corr.matrix();
                    lastFrameNs = t;
                    gyro.pruneBefore(t - 100_000_000L);
                }
            }
            rot = rotation;
        }
        model.previewTransform(rot, warp);
        android.opengl.Matrix.multiplyMM(combined, 0, warp, 0, texture, 0);
        System.arraycopy(combined, 0, texture, 0, 16);
    }
}
