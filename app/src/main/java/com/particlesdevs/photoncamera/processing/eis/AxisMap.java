package com.particlesdevs.photoncamera.processing.eis;

/**
 * Maps device-frame gyroscope rates (Android sensor axes: x right, y up, z out of the
 * screen) to the camera frame used by the warp (x right, y down, z forward, in sensor
 * image coordinates) for a rear camera with the given SENSOR_ORIENTATION.
 */
public final class AxisMap {
    private AxisMap() {
    }

    public static double[] toCamera(double wx, double wy, double wz, int sensorOrientationDeg) {
        double th = Math.toRadians(sensorOrientationDeg);
        double c = Math.cos(th), s = Math.sin(th);
        return new double[]{wx * c - wy * s, -wx * s - wy * c, -wz};
    }

    public static double[] toDevice(double cx, double cy, double cz, int sensorOrientationDeg) {
        double th = Math.toRadians(sensorOrientationDeg);
        double c = Math.cos(th), s = Math.sin(th);
        // Inverse (transpose) of the toCamera matrix.
        return new double[]{cx * c - cy * s, -cx * s - cy * c, -cz};
    }
}
