package com.particlesdevs.photoncamera.control;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import com.particlesdevs.photoncamera.util.SimpleStorageHelper;

public class Gyro {
    private static final String TAG = "Gyroscope";
    protected final float fk = 0.8f;
    private final SensorManager mSensorManager;
    private final Sensor mGyroSensor;
    private Sensor mAccelSensor;
    private Sensor mMagSensor;

    // ---- Gyroscope recording state ----
    // ~8 min at 400 Hz gyro; excess samples are silently dropped
    private static final int MAX_REC_SAMPLES = 200_000;
    private static final int MAX_SUPER_STEADY_GYRO_SAMPLES = 300_000;
    private static final int MAX_SUPER_STEADY_ROTATION_SAMPLES = 75_000;
    private static final long SUPER_STEADY_GYRO_INTERVAL_NS = 5_000_000L;
    private static final long SUPER_STEADY_ROTATION_INTERVAL_NS = 20_000_000L;
    private volatile boolean isVideoRecording = false;
    private volatile long videoFirstFrameTs = Long.MIN_VALUE;
    private long videoStartWallTimeMs;
    private Path videoOutputPath;
    private double videoFrameRate;

    private long[]  recTimestamps;
    private float[] recGx, recGy, recGz;   // rad/s
    private float[] recAx, recAy, recAz;   // m/s²  (latest accel at each gyro tick)
    private float[] recMx, recMy, recMz;   // µT     (latest mag at each gyro tick)
    private volatile int   recCount;
    private volatile float latestAx, latestAy, latestAz;
    private volatile float latestMx, latestMy, latestMz;
    private volatile boolean recHasMag;
    private volatile SuperSteadyMotionCapture superSteadyMotionCapture;

    private final SensorEventListener mVideoRecordingListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (!isVideoRecording) return;
            switch (event.sensor.getType()) {
                case Sensor.TYPE_GYROSCOPE: {
                    int idx = recCount;
                    if (idx < MAX_REC_SAMPLES) {
                        recTimestamps[idx] = event.timestamp;
                        recGx[idx] = event.values[0];
                        recGy[idx] = event.values[1];
                        recGz[idx] = event.values[2];
                        recAx[idx] = latestAx;
                        recAy[idx] = latestAy;
                        recAz[idx] = latestAz;
                        recMx[idx] = latestMx;
                        recMy[idx] = latestMy;
                        recMz[idx] = latestMz;
                        recCount = idx + 1;
                    }
                    break;
                }
                case Sensor.TYPE_ACCELEROMETER:
                    latestAx = event.values[0];
                    latestAy = event.values[1];
                    latestAz = event.values[2];
                    break;
                case Sensor.TYPE_MAGNETIC_FIELD:
                    latestMx = event.values[0];
                    latestMy = event.values[1];
                    latestMz = event.values[2];
                    recHasMag = true;
                    break;
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };
    public float[] mAngles;
    private boolean gyroburst = false;
    private float burstout = 0.f;
    private long timeCount = 0;
    private GyroBurst gyroBurst;
    private int filter = -1;
    public int tripodShakiness = 1000;
    private static int delayPreview = 500;
    public static int delayUs = delayPreview;
    int tripodDetectCount = 600;
    int tripodCounter = 0;
    public int gyroCircle = 1024;
    public GyroBurst circleBurst = new GyroBurst(gyroCircle);
    public int circleCount = 0;
    long temp = 0;
    public static final float NS2S = 1.0f / 1000000000.0f;
    private long prevStamp = 0;
    private int counter = 0;
    boolean lock = false;
    private double averageStamp = 0;
    private int stampIterations = 0;

    // ---- Rotation vector-based orientation with moving average ----
    private static final int MOVING_AVERAGE_SIZE = 10;
    private final Sensor mRotationVectorSensor;
    private final float[] mRotationVector = new float[5]; // Use 5 for compatibility
    // The sensor callback runs on the main thread: it must not allocate (a pending GC under a
    // 200 MP capture would otherwise stall it into an ANR). Fixed scratch arrays and rings only.
    private final float[] mRotationMatrix = new float[9];
    private final float[] mRemappedRotationMatrix = new float[9];
    private final float[] mOrientationAngles = new float[3];
    private final float[] mYawHistory = new float[MOVING_AVERAGE_SIZE];
    private final float[] mPitchHistory = new float[MOVING_AVERAGE_SIZE];
    private final float[] mRollHistory = new float[MOVING_AVERAGE_SIZE];
    private int historyCount, historyNext;
    private final Object orientationHistoryLock = new Object();
    private long snapTimestampNs;
    private float snapYaw, snapPitch, snapRoll;

    public static final class OrientationSnapshot {
        public final long timestampNs;
        public final float yawDeg;
        public final float pitchDeg;
        public final float rollDeg;

        OrientationSnapshot(
                long timestampNs, float yawDeg, float pitchDeg, float rollDeg) {
            this.timestampNs = timestampNs;
            this.yawDeg = yawDeg;
            this.pitchDeg = pitchDeg;
            this.rollDeg = rollDeg;
        }
    }

    private final SensorEventListener mRotationVectorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event.sensor.getType() == Sensor.TYPE_ROTATION_VECTOR) {
                System.arraycopy(event.values, 0, mRotationVector, 0,
                        Math.min(event.values.length, mRotationVector.length));
                mRotationTimestampNs = event.timestamp;
                updateOrientationHistory();
            }
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private final SensorEventListener mGravityTracker = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent sensorEvent) {
            mAngles = sensorEvent.values;
            if (sensorEvent.sensor.getType() == Sensor.TYPE_GYROSCOPE && mAngles.length >= 3) {
                com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.observeGyro(
                        sensorEvent.timestamp, mAngles[0], mAngles[1], mAngles[2]);
            }
            SuperSteadyMotionCapture steady = superSteadyMotionCapture;
            if (steady != null && sensorEvent.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
                steady.addGyro(sensorEvent.timestamp,
                        sensorEvent.values[0], sensorEvent.values[1], sensorEvent.values[2]);
            }
            float anglex = 0.0f,angley = 0.0f,anglez = 0.0f;
            if(prevStamp != 0) {
                anglex = mAngles[0]*(sensorEvent.timestamp-prevStamp)*NS2S;
                angley = mAngles[1]*(sensorEvent.timestamp-prevStamp)*NS2S;
                anglez = mAngles[2]*(sensorEvent.timestamp-prevStamp)*NS2S;
                double stampWeight = Math.min(1.0, 1.0 / (Math.min(stampIterations, 5000) + 1));
                averageStamp = averageStamp * (1.0 - stampWeight) + (sensorEvent.timestamp - prevStamp) * NS2S * stampWeight;
                stampIterations++;
            }
            //Log.d(TAG, "Gyro stampDiff:"+averageStamp);
            if(integrate){
                x+=anglex;
                y+=angley;
                z+=anglez;
            }
            if (gyroburst && !lock) {
                burstout +=Math.abs(anglex);
                burstout +=Math.abs(angley);
                burstout +=Math.abs(anglez);
                if(counter < gyroBurst.movementss[0].length) {
                    gyroBurst.movementss[0][counter] = anglex;
                    gyroBurst.movementss[1][counter] = angley;
                    gyroBurst.movementss[2][counter] = anglez;
                    counter++;
                }


            } else {
                circleCount%=gyroCircle;
                circleBurst.movementss[0][circleCount] = anglex;
                circleBurst.movementss[1][circleCount] = angley;
                circleBurst.movementss[2][circleCount] = anglez;
                circleBurst.timestampss[circleCount] = sensorEvent.timestamp;
                getShakiness();//For filtering
                if(gyroburst) CompleteGyroBurst();
                circleCount++;
            }
            prevStamp = sensorEvent.timestamp;
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int i) {
        }
    };

    public Gyro(SensorManager sensorManager) {
        mSensorManager = sensorManager;
        mGyroSensor = mSensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        mRotationVectorSensor = mSensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    public void register() {
        stampIterations = 0;
        mSensorManager.registerListener(mGravityTracker, mGyroSensor, delayUs);
        if (mRotationVectorSensor != null) {
            mSensorManager.registerListener(mRotationVectorListener, mRotationVectorSensor, SensorManager.SENSOR_DELAY_FASTEST);
        }
        synchronized (orientationHistoryLock) {
            historyCount = 0;
            historyNext = 0;
            snapTimestampNs = 0;
            snapYaw = snapPitch = snapRoll = 0f;
        }
    }

    public void unregister() {
        if (mAngles != null)
            mAngles = mAngles.clone();
        mSensorManager.unregisterListener(mGravityTracker, mGyroSensor);
        mSensorManager.unregisterListener(mRotationVectorListener, mRotationVectorSensor);
    }

    long[] capturingTimes;
    public int capturingNumber = 0;
    boolean integrate = false;
    float x,y,z;
    private ArrayList<GyroBurst> BurstShakiness;
    public void PrepareGyroBurst(long[] capturingTimes,ArrayList<GyroBurst> burstShakiness) {
        lock = true;
        capturingNumber = 0;
        x = 0.f;
        y = 0.f;
        z = 0.f;
        this.capturingTimes = new long[capturingTimes.length];
        long maxTime = Long.MIN_VALUE;
        for(long time : capturingTimes){
            if(time > maxTime) maxTime = time;
        }
        int requiredSamples = 65535;
        //delayUs = (int) (maxTime/requiredSamples)/1000;
        delayUs = 0;
        Log.d(TAG,"Gyro DelayUs:"+delayUs);
        gyroBurst = new GyroBurst(requiredSamples);
        System.arraycopy(capturingTimes, 0, this.capturingTimes, 0, capturingTimes.length);
        BurstShakiness = burstShakiness;
        unregister();
        register();
        lock = false;
    }


    public void CaptureGyroBurst() {
        //Save previous
        if(gyroburst){
            CompleteGyroBurst();
        }
        counter = 0;
        integrate = true;
        timeCount = capturingTimes[capturingNumber%capturingTimes.length]+System.nanoTime();
        //gyroBurst.timestamps.add(System.nanoTime());
        burstout = 0;
        gyroburst = true;
        capturingNumber++;
    }
    public void CompleteGyroBurst() {
        if(gyroburst) {
            gyroburst = false;
            gyroBurst.shakiness = Math.min(burstout * burstout, Float.MAX_VALUE);
            gyroBurst.samples = counter;
            gyroBurst.integrated[0] = -x;
            gyroBurst.integrated[1] = y;
            gyroBurst.integrated[2] = z;
            BurstShakiness.add(gyroBurst.clone());
            //Log.d(TAG, "GyroBurst counter:" + BurstShakiness.size()+" sampleCount:"+counter+" shakiness:"+gyroBurst.shakiness);
        }
    }
    /**
     * Fills BurstShakiness for ZSL captures by extracting per-frame gyro motion from the
     * continuous circle buffer, matching each frame's sensor timestamp window.
     *
     * @param frameTimestamps sensor timestamps (nanoseconds) for each pre-captured ZSL frame
     * @param exposureTimeNs  exposure duration (nanoseconds) to define each frame's time window
     * @param result          list to receive one GyroBurst entry per frame
     */
    public void buildZslBurstShakiness(long[] frameTimestamps, long exposureTimeNs, ArrayList<GyroBurst> result) {
        this.BurstShakiness = result;
        for (long frameTs : frameTimestamps) {
            long windowStart = frameTs - Math.max(exposureTimeNs, 1);
            long windowEnd = frameTs;
            GyroBurst burst = new GyroBurst(gyroCircle);
            int sampleCount = 0;
            for (int i = 0; i < gyroCircle; i++) {
                long ts = circleBurst.timestampss[i];
                if (ts >= windowStart && ts <= windowEnd && sampleCount < gyroCircle) {
                    burst.movementss[0][sampleCount] = circleBurst.movementss[0][i];
                    burst.movementss[1][sampleCount] = circleBurst.movementss[1][i];
                    burst.movementss[2][sampleCount] = circleBurst.movementss[2][i];
                    sampleCount++;
                }
            }
            burst.samples = sampleCount;
            result.add(burst);
        }
    }

    public void CompleteSequence() {
        integrate = false;
        gyroburst = false;
        delayUs = delayPreview;
        unregister();
        register();
        int avgSize = 0;
        for (GyroBurst burst : BurstShakiness) {
            avgSize += burst.samples;
        }
        if (!BurstShakiness.isEmpty()) {
            avgSize/=BurstShakiness.size();
        }
        for(int i =0; i<BurstShakiness.size();i++) {
            int shakeInteg = BurstShakiness.get(i).samples;
            if(BurstShakiness.get(i).samples > avgSize*2){
                shakeInteg = Math.min(avgSize,shakeInteg);
            }
            float shakiness = 0;
            for (int j = 0; j < shakeInteg; j++) {
                shakiness += Math.abs(BurstShakiness.get(i).movementss[0][j]);
                shakiness += Math.abs(BurstShakiness.get(i).movementss[1][j]);
                shakiness += Math.abs(BurstShakiness.get(i).movementss[2][j]);
            }
            BurstShakiness.get(i).shakiness = shakiness;
            BurstShakiness.get(i).samples = shakeInteg;
        }
        for(int i =0; i<BurstShakiness.size();i++){
            float shakinessP = 0.f;
            float shakinessA = 0.f;
            int sizeP = 0;
            int sizeA = 0;
            if(i > 0) {
                shakinessP = BurstShakiness.get(i - 1).shakiness;
                sizeP = BurstShakiness.get(i - 1).samples;
            }
            if(i < BurstShakiness.size()-1) {
                shakinessA = BurstShakiness.get(i + 1).shakiness;
                sizeA = BurstShakiness.get(i + 1).samples;
            }
            float shakiness = BurstShakiness.get(i).shakiness;
            int size = BurstShakiness.get(i).samples;
            if(size < (sizeP+sizeA)/3){
                size = Math.max(size,1);
                sizeP = Math.max(sizeP,1);
                sizeA = Math.max(sizeA,1);
                BurstShakiness.get(i).shakiness = (shakinessP*sizeP + shakinessA*sizeA + shakiness*size)/(sizeP+size+sizeA);
            }
            Log.d(TAG, "GyroBurst Shakiness["+i+"]:" + BurstShakiness.get(i).shakiness+" sampleCount:"+ BurstShakiness.get(i).samples);
        }
    }

    public int getShakiness() {
        if (mAngles == null) {
            return 0;
        }
        int output = 0;
        for (float f : mAngles) {
            output += Math.abs((int) (f * 1000));
        }
        if (filter == -1) {
            filter = output;
        }
        output = (int) (output * (1.0f - fk) + filter * (fk));
        filter = output;
        tripodCounter++;
        tripodCounter%=tripodDetectCount;
        if(tripodCounter == tripodDetectCount-1){
            tripodShakiness = (int) (temp);
            temp = 0;
        } else {
            temp = Math.max(output,temp);
        }
        return output;
    }
    public int getFilteredShakiness() {
        return filter;
    }
    public boolean getTripod(){
        return (tripodShakiness < 25) && PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT;
    }

    private void updateOrientationHistory() {
        SensorManager.getRotationMatrixFromVector(mRotationMatrix, mRotationVector);
        SensorManager.remapCoordinateSystem(mRotationMatrix,
                SensorManager.AXIS_X, SensorManager.AXIS_Z,
                mRemappedRotationMatrix);
        SensorManager.getOrientation(mRemappedRotationMatrix, mOrientationAngles);

        float currentYaw = (float) Math.toDegrees(mOrientationAngles[0]);
        float currentPitch = (float) Math.toDegrees(mOrientationAngles[1]);
        float currentRoll = (float) Math.toDegrees(mOrientationAngles[2]);
        SuperSteadyMotionCapture steady = superSteadyMotionCapture;
        if (steady != null) {
            steady.addRotation(mRotationTimestampNs,
                    Math.toRadians(currentYaw),
                    Math.toRadians(currentPitch),
                    Math.toRadians(currentRoll));
        }
        recordOrientation(mRotationTimestampNs, currentYaw, currentPitch, currentRoll);
    }

    /** Adds one sample to the moving averages and publishes the damped angles (allocation-free). */
    void recordOrientation(long timestampNs, float yaw, float pitch, float roll) {
        synchronized (orientationHistoryLock) {
            mYawHistory[historyNext] = yaw;
            mPitchHistory[historyNext] = pitch;
            mRollHistory[historyNext] = roll;
            historyNext = (historyNext + 1) % MOVING_AVERAGE_SIZE;
            if (historyCount < MOVING_AVERAGE_SIZE) historyCount++;
            float pitchSum = 0f;
            for (int i = 0; i < historyCount; i++) pitchSum += mPitchHistory[i];
            snapTimestampNs = timestampNs;
            snapYaw = circularMeanDegrees(mYawHistory, historyCount);
            snapPitch = pitchSum / historyCount;
            // Roll wraps at +-180 when the phone is upright (portrait).
            snapRoll = circularMeanDegrees(mRollHistory, historyCount);
        }
    }

    static float circularMeanDegrees(float[] values, int count) {
        double sine = 0d;
        double cosine = 0d;
        int used = 0;
        for (int i = 0; i < count; i++) {
            float value = values[i];
            if (!Float.isFinite(value)) continue;
            double radians = Math.toRadians(value);
            sine += Math.sin(radians);
            cosine += Math.cos(radians);
            used++;
        }
        return used == 0 ? 0f : (float) Math.toDegrees(Math.atan2(sine, cosine));
    }

    /**
     * @return The damped Yaw angle (azimuth/compass) in DEGREES.
     */
    public float getYaw() {
        synchronized (orientationHistoryLock) {
            return snapYaw;
        }
    }

    static float circularMeanYaw(Iterable<Float> yawDegrees) {
        double sine = 0d;
        double cosine = 0d;
        int count = 0;
        for (Float value : yawDegrees) {
            if (value == null || !Float.isFinite(value)) continue;
            double radians = Math.toRadians(value);
            sine += Math.sin(radians);
            cosine += Math.cos(radians);
            count++;
        }
        return count == 0 ? 0f : (float) Math.toDegrees(Math.atan2(sine, cosine));
    }

    /**
     * @return The damped Pitch angle (sky/ground tilt) in DEGREES.
     */
    public float getPitch() {
        synchronized (orientationHistoryLock) {
            return snapPitch;
        }
    }

    /**
     * @return The damped Roll angle (steering wheel motion) in DEGREES.
     */
    public float getRoll() {
        synchronized (orientationHistoryLock) {
            return snapRoll;
        }
    }

    /** A consistent copy of the damped angles; allocates on the caller's thread, not the sensor's. */
    public OrientationSnapshot getOrientationSnapshot() {
        synchronized (orientationHistoryLock) {
            return new OrientationSnapshot(snapTimestampNs, snapYaw, snapPitch, snapRoll);
        }
    }

    private volatile long mRotationTimestampNs;

    public long getRotationTimestampNs() {
        synchronized (orientationHistoryLock) {
            return snapTimestampNs;
        }
    }

    public void startSuperSteadyMotionCapture(
            String sensorAxisMapId, String timestampDomain) {
        if (sensorAxisMapId == null || sensorAxisMapId.trim().isEmpty())
            throw new IllegalArgumentException("Super Steady sensor axis map is required");
        if (timestampDomain == null || timestampDomain.trim().isEmpty())
            throw new IllegalArgumentException("Super Steady timestamp domain is required");
        if (mGyroSensor == null || mRotationVectorSensor == null)
            throw new IllegalStateException("Super Steady requires gyroscope and rotation-vector sensors");
        synchronized (this) {
            if (superSteadyMotionCapture != null)
                throw new IllegalStateException("A Super Steady motion capture already owns the sensors");
            superSteadyMotionCapture =
                    new SuperSteadyMotionCapture(sensorAxisMapId, timestampDomain);
        }
    }

    public SuperSteadyMotionData stopSuperSteadyMotionCapture() {
        SuperSteadyMotionCapture capture;
        synchronized (this) {
            capture = superSteadyMotionCapture;
            superSteadyMotionCapture = null;
        }
        return capture == null ? null : capture.snapshot();
    }

    public float getAngularSpeedDps() {
        float[] values = mAngles;
        if (values == null || values.length < 3) return 0f;
        return (float) Math.toDegrees(Math.sqrt(
                values[0] * values[0] + values[1] * values[1] + values[2] * values[2]));
    }

    // -------------------------------------------------------------------------
    // Gyroscore GCSV recording
    // -------------------------------------------------------------------------

    /**
     * Begin buffering IMU data for a Gyroscore sidecar file.
     * Call this when RAW video recording starts (before the first frame).
     */
    public void startVideoRecording(Path outputFolder, double frameRate) {
        if (isVideoRecording) return;
        videoOutputPath      = outputFolder.resolve("GYROFLOW.gcsv");
        videoFrameRate       = frameRate;
        videoFirstFrameTs    = Long.MIN_VALUE;
        videoStartWallTimeMs = System.currentTimeMillis();

        recTimestamps = new long[MAX_REC_SAMPLES];
        recGx = new float[MAX_REC_SAMPLES];
        recGy = new float[MAX_REC_SAMPLES];
        recGz = new float[MAX_REC_SAMPLES];
        recAx = new float[MAX_REC_SAMPLES];
        recAy = new float[MAX_REC_SAMPLES];
        recAz = new float[MAX_REC_SAMPLES];
        recMx = new float[MAX_REC_SAMPLES];
        recMy = new float[MAX_REC_SAMPLES];
        recMz = new float[MAX_REC_SAMPLES];
        recCount  = 0;
        recHasMag = false;
        latestAx = latestAy = latestAz = 0f;
        latestMx = latestMy = latestMz = 0f;

        if (mAccelSensor == null)
            mAccelSensor = mSensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (mMagSensor == null)
            mMagSensor = mSensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);

        mSensorManager.registerListener(mVideoRecordingListener, mGyroSensor,
                SensorManager.SENSOR_DELAY_FASTEST);
        if (mAccelSensor != null)
            mSensorManager.registerListener(mVideoRecordingListener, mAccelSensor,
                    SensorManager.SENSOR_DELAY_FASTEST);
        if (mMagSensor != null)
            mSensorManager.registerListener(mVideoRecordingListener, mMagSensor,
                    SensorManager.SENSOR_DELAY_FASTEST);

        isVideoRecording = true;
        Log.d(TAG, "Gyroflow recording started, output: " + videoOutputPath);
    }

    /**
     * Mark the sensor timestamp of the first camera frame so the GCSV timestamps
     * are relative to it (t=0 = first frame).  Negative t values in the GCSV
     * represent data captured before the first frame, which Gyroflow ignores.
     *
     * @param cameraTimestampNs {@code Image.getTimestamp()} of the first captured frame
     */
    public void syncFirstFrame(long cameraTimestampNs) {
        if (videoFirstFrameTs == Long.MIN_VALUE)
            videoFirstFrameTs = cameraTimestampNs;
    }

    /** Gyro samples for embedding into a MediaCinemaRAW container. */
    public static final class MediaCinemaRawSamples {
        public final long[] timestampsNs;
        public final float[] x, y, z;
        public final int count;
        public MediaCinemaRawSamples(long[] timestampsNs, float[] x, float[] y, float[] z, int count) {
            this.timestampsNs = timestampsNs;
            this.x = x; this.y = y; this.z = z;
            this.count = count;
        }
    }

    public static final class SuperSteadyMotionData {
        public final String timestampDomain;
        public final String sensorAxisMapId;
        public final long[] gyroTimestampsNs;
        public final float[] gyroX;
        public final float[] gyroY;
        public final float[] gyroZ;
        public final int gyroCount;
        public final long[] rotationTimestampsNs;
        public final double[] yawRad;
        public final double[] pitchRad;
        public final double[] rollRad;
        public final int rotationCount;
        public final boolean overflowed;

        SuperSteadyMotionData(
                String timestampDomain,
                String sensorAxisMapId,
                long[] gyroTimestampsNs,
                float[] gyroX,
                float[] gyroY,
                float[] gyroZ,
                int gyroCount,
                long[] rotationTimestampsNs,
                double[] yawRad,
                double[] pitchRad,
                double[] rollRad,
                int rotationCount,
                boolean overflowed) {
            this.timestampDomain = timestampDomain;
            this.sensorAxisMapId = sensorAxisMapId;
            this.gyroTimestampsNs = gyroTimestampsNs;
            this.gyroX = gyroX;
            this.gyroY = gyroY;
            this.gyroZ = gyroZ;
            this.gyroCount = gyroCount;
            this.rotationTimestampsNs = rotationTimestampsNs;
            this.yawRad = yawRad;
            this.pitchRad = pitchRad;
            this.rollRad = rollRad;
            this.rotationCount = rotationCount;
            this.overflowed = overflowed;
        }
    }

    private static final class SuperSteadyMotionCapture {
        final String timestampDomain;
        final String sensorAxisMapId;
        final long[] gyroTimestampsNs = new long[MAX_SUPER_STEADY_GYRO_SAMPLES];
        final float[] gyroX = new float[MAX_SUPER_STEADY_GYRO_SAMPLES];
        final float[] gyroY = new float[MAX_SUPER_STEADY_GYRO_SAMPLES];
        final float[] gyroZ = new float[MAX_SUPER_STEADY_GYRO_SAMPLES];
        final long[] rotationTimestampsNs = new long[MAX_SUPER_STEADY_ROTATION_SAMPLES];
        final double[] yawRad = new double[MAX_SUPER_STEADY_ROTATION_SAMPLES];
        final double[] pitchRad = new double[MAX_SUPER_STEADY_ROTATION_SAMPLES];
        final double[] rollRad = new double[MAX_SUPER_STEADY_ROTATION_SAMPLES];
        int gyroCount;
        int rotationCount;
        boolean overflowed;
        boolean closed;

        SuperSteadyMotionCapture(String sensorAxisMapId, String timestampDomain) {
            this.timestampDomain = timestampDomain;
            this.sensorAxisMapId = sensorAxisMapId;
        }

        synchronized void addGyro(long timestampNs, float x, float y, float z) {
            if (closed) return;
            if (gyroCount > 0
                    && timestampNs - gyroTimestampsNs[gyroCount - 1]
                    < SUPER_STEADY_GYRO_INTERVAL_NS) return;
            if (gyroCount >= gyroTimestampsNs.length) {
                overflowed = true;
                return;
            }
            int index = gyroCount++;
            gyroTimestampsNs[index] = timestampNs;
            gyroX[index] = x;
            gyroY[index] = y;
            gyroZ[index] = z;
        }

        synchronized void addRotation(
                long timestampNs, double yaw, double pitch, double roll) {
            if (closed) return;
            if (rotationCount > 0
                    && timestampNs - rotationTimestampsNs[rotationCount - 1]
                    < SUPER_STEADY_ROTATION_INTERVAL_NS) return;
            if (rotationCount >= rotationTimestampsNs.length) {
                overflowed = true;
                return;
            }
            int index = rotationCount++;
            rotationTimestampsNs[index] = timestampNs;
            yawRad[index] = yaw;
            pitchRad[index] = pitch;
            rollRad[index] = roll;
        }

        synchronized SuperSteadyMotionData snapshot() {
            closed = true;
            return new SuperSteadyMotionData(
                    timestampDomain,
                    sensorAxisMapId,
                    gyroTimestampsNs, gyroX, gyroY, gyroZ, gyroCount,
                    rotationTimestampsNs, yawRad, pitchRad, rollRad,
                    rotationCount, overflowed);
        }
    }

    /**
     * Stops buffering and returns the gyro samples for container embedding
     * instead of writing a GCSV sidecar. Timestamps share the camera
     * timestamp domain (the GCSV writer also mixes them directly).
     */
    public synchronized MediaCinemaRawSamples stopVideoRecordingForContainer() {
        if (!isVideoRecording) {
            return new MediaCinemaRawSamples(new long[0], new float[0], new float[0], new float[0], 0);
        }
        isVideoRecording = false;
        mSensorManager.unregisterListener(mVideoRecordingListener, mGyroSensor);
        if (mAccelSensor != null)
            mSensorManager.unregisterListener(mVideoRecordingListener, mAccelSensor);
        if (mMagSensor != null)
            mSensorManager.unregisterListener(mVideoRecordingListener, mMagSensor);
        MediaCinemaRawSamples samples = new MediaCinemaRawSamples(
                recTimestamps, recGx, recGy, recGz, recCount);
        recTimestamps = null;
        recGx = recGy = recGz = null;
        recAx = recAy = recAz = null;
        recMx = recMy = recMz = null;
        return samples;
    }

    /**
     * Stop buffering and write the GCSV sidecar file on a background thread.
     */
    public void stopVideoRecording() {
        if (!isVideoRecording) return;
        isVideoRecording = false;

        mSensorManager.unregisterListener(mVideoRecordingListener, mGyroSensor);
        if (mAccelSensor != null)
            mSensorManager.unregisterListener(mVideoRecordingListener, mAccelSensor);
        if (mMagSensor != null)
            mSensorManager.unregisterListener(mVideoRecordingListener, mMagSensor);

        final int    count       = recCount;
        final long   originTs    = videoFirstFrameTs;
        final long[] timestamps  = recTimestamps;
        final float[] gx = recGx, gy = recGy, gz = recGz;
        final float[] ax = recAx, ay = recAy, az = recAz;
        final float[] mx = recMx, my = recMy, mz = recMz;
        final boolean hasMag     = recHasMag;
        final Path    outPath    = videoOutputPath;
        final double  frameRate  = videoFrameRate;
        final long    wallTimeMs = videoStartWallTimeMs;

        recTimestamps = null;
        recGx = recGy = recGz = null;
        recAx = recAy = recAz = null;
        recMx = recMy = recMz = null;

        new Thread(() -> writeGcsv(outPath, timestamps, gx, gy, gz, ax, ay, az,
                mx, my, mz, hasMag, count, originTs, frameRate, wallTimeMs),
                "GyroflowWriter").start();
    }

    /**
     * Opens a {@link PrintWriter} for the GCSV file.
     * Primary: SAF-backed OutputStream via {@link SimpleStorageHelper} — required on
     * Android 11+ to bypass FUSE MediaProvider write restrictions in DCIM directories.
     * Fallback: {@link Files#newOutputStream} for app-specific or test paths.
     */
    private PrintWriter openGcsvWriter(Path outPath) {
        OutputStream os = SimpleStorageHelper.openOutputStreamByAbsPath(outPath.toString());
        if (os != null) {
            return new PrintWriter(new BufferedWriter(
                    new OutputStreamWriter(os, StandardCharsets.UTF_8)));
        }
        Log.w(TAG, "SAF open failed for GCSV, falling back to Files.newOutputStream");
        try {
            return new PrintWriter(new BufferedWriter(
                    new OutputStreamWriter(Files.newOutputStream(outPath), StandardCharsets.UTF_8)));
        } catch (IOException e) {
            Log.e(TAG, "openGcsvWriter fallback failed: " + e.getMessage());
            return null;
        }
    }

    private void writeGcsv(Path outPath,
                           long[] timestamps,
                           float[] gx, float[] gy, float[] gz,
                           float[] ax, float[] ay, float[] az,
                           float[] mx, float[] my, float[] mz,
                           boolean hasMag, int count,
                           long originTs, double frameRate, long wallTimeMs) {
        // Fall back to first sensor sample as origin if no frame was synced.
        long origin = (originTs != Long.MIN_VALUE) ? originTs
                : (count > 0 ? timestamps[0] : 0L);

        PrintWriter pw = openGcsvWriter(outPath);
        if (pw == null) {
            Log.e(TAG, "Cannot open GCSV output: " + outPath);
            return;
        }
        // PrintWriter silently swallows write errors; use checkError() at the end.
        try (PrintWriter p = pw) {
            p.println("GYROFLOW IMU LOG");
            p.println("version,1.3");
            p.println("id,photoncamera_android");
            // XYZ = identity mapping; user may need to adjust in Gyroflow's
            // IMU Orientation field to match their specific device.
            p.println("orientation,XYZ");
            p.println("note,PhotonCamera RAW Video");
            p.println("fwversion," + PhotonCamera.getVersion());
            p.println("timestamp," + (wallTimeMs / 1000L));
            p.println("vendor,PhotonCamera");
            p.println("videofilename," + outPath.getParent().getFileName());
            // tscale: timestamps are stored as nanoseconds → seconds = × 1e-9
            p.println("tscale,1.0e-9");
            // gscale: Android TYPE_GYROSCOPE already in rad/s → 1.0
            p.println("gscale,1.0");
            // ascale: Android TYPE_ACCELEROMETER in m/s²; Gyroflow expects g
            p.printf("ascale,%.10f%n", 1.0 / 9.80665);
            if (hasMag) {
                // mscale: Android TYPE_MAGNETIC_FIELD in µT; 1 gauss = 100 µT
                p.println("mscale,0.01");
                p.println("t,gx,gy,gz,ax,ay,az,mx,my,mz");
            } else {
                p.println("t,gx,gy,gz,ax,ay,az");
            }

            StringBuilder sb = new StringBuilder(128);
            for (int i = 0; i < count; i++) {
                sb.setLength(0);
                sb.append(timestamps[i] - origin);
                sb.append(',').append(gx[i]);
                sb.append(',').append(gy[i]);
                sb.append(',').append(gz[i]);
                sb.append(',').append(ax[i]);
                sb.append(',').append(ay[i]);
                sb.append(',').append(az[i]);
                if (hasMag) {
                    sb.append(',').append(mx[i]);
                    sb.append(',').append(my[i]);
                    sb.append(',').append(mz[i]);
                }
                p.println(sb);
            }

            if (p.checkError()) {
                Log.e(TAG, "GCSV write error (disk full or SAF fault): " + outPath);
            } else {
                Log.d(TAG, "GCSV written: " + count + " samples → " + outPath);
            }
        }
    }
}
