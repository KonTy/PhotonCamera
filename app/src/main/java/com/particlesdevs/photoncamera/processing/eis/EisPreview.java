package com.particlesdevs.photoncamera.processing.eis;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;

/** Low-latency preview of the gyro modes. The encoder can wait for future frames;
 * the finder uses only samples already available when the texture is latched. */
public final class EisPreview implements SensorEventListener {
    private final SensorManager sensors;
    private final WarpModel model;
    private final EisPlanner planner;
    private final CameraCharacteristics camera;
    private final boolean horizon;
    private long lastFrame, lastGyro;
    private double[] rotation = Quat.IDENTITY.matrix();
    private final float[] warp = new float[16];
    private final float[] combined = new float[16];
    public volatile long midpointNs;

    private EisPreview(SensorManager sensors, CameraCharacteristics camera, WarpModel model,
                       int orientation, boolean horizon) {
        this.sensors = sensors;
        this.camera = camera;
        this.model = model;
        this.horizon = horizon;
        planner = new EisPlanner(new EisPlanner.Config(model, orientation, 0, 0.15, 30, horizon));
        warp[10] = warp[15] = 1;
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
        // Normalized geometry, common to the supported 16:9 recording sizes.
        WarpModel model = EisCapture.modelFor(cc, 3840, 2160, EisCapture.CROP);
        SensorManager sm = context.getSystemService(SensorManager.class);
        if (orientation == null || model == null || sm == null) return null;
        Sensor gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        EisPreview preview = new EisPreview(sm, cc, model, orientation, horizon);
        if (gyro == null || !sm.registerListener(preview, gyro, 5000)) return null;
        if (horizon) {
            Sensor gravity = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (gravity != null) sm.registerListener(preview, gravity, SensorManager.SENSOR_DELAY_GAME);
        }
        return preview;
    }

    public void stop() { sensors.unregisterListener(this); }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override public synchronized void onSensorChanged(SensorEvent event) {
        float[] v = event.values;
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            lastGyro = event.timestamp;
            planner.onGyroDevice(event.timestamp, v[0], v[1], v[2]);
        } else planner.onAccelDevice(event.timestamp, v[0], v[1], v[2]);
    }

    /** Compose the centre-row warp in normalized, top-down sensor coordinates. */
    public void apply(long timestamp, float[] texture) {
        synchronized (this) {
            long t = Math.min(timestamp + midpointNs, lastGyro);
            if (t > lastFrame && timestamp > 0) {
                planner.onFrame(new EisPlanner.FrameInfo(t, 0, 0));
                for (EisPlanner.FramePlan p : planner.takeReady()) rotation = p.correction.matrix();
                lastFrame = t;
            }
        }
        model.previewTransform(rotation, warp);
        android.opengl.Matrix.multiplyMM(combined, 0, warp, 0, texture, 0);
        System.arraycopy(combined, 0, texture, 0, 16);
    }
}
