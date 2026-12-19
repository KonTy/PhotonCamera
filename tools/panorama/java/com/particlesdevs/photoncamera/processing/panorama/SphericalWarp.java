package com.particlesdevs.photoncamera.processing.panorama;

/**
 * Output-to-source mapping for spherical (equirectangular) and cylindrical panoramas.
 * Output centre is lon=0, lat=0; {@code scale} is output pixels per radian. Rays use the {@link BundleAdjust} convention.
 * Only the spherical (equirectangular) projection is representable as GPano; cylindrical output carries no GPano packet.
 */
public final class SphericalWarp {
    public enum Projection { SPHERICAL, CYLINDRICAL }

    private SphericalWarp() {}

    public static double[] outputToRay(Projection pr, double u, double v, int outW, int outH, double scale) {
        double lon = (u - outW / 2.0) / scale, up = (outH / 2.0 - v) / scale;
        double lat = pr == Projection.SPHERICAL ? up : Math.atan(up);
        return new double[]{Math.sin(lon) * Math.cos(lat), -Math.sin(lat), Math.cos(lon) * Math.cos(lat)};
    }

    public static double[] rayToOutput(Projection pr, double[] d, int outW, int outH, double scale) {
        double lon = Math.atan2(d[0], d[2]);
        double len = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        double lat = Math.asin(-d[1] / len);
        double up = pr == Projection.SPHERICAL ? lat : Math.tan(lat);
        return new double[]{outW / 2.0 + lon * scale, outH / 2.0 - up * scale};
    }

    /** Source pixel in a frame with rotation R (camera->world), focal f and principal point; null if behind the camera. */
    public static double[] sourcePixel(Projection pr, double[] R, double f, double cx, double cy, double u, double v, int outW, int outH, double scale) {
        double[] c = BundleAdjust.apply(BundleAdjust.transpose(R), outputToRay(pr, u, v, outW, outH, scale));
        if (c[2] < 1e-6) return null;
        return new double[]{f * c[0] / c[2] + cx, f * c[1] / c[2] + cy};
    }

    /** Horizontal FOV in degrees covered by an output of outW pixels. */
    public static double hfovDegrees(int outW, double scale) { return Math.toDegrees(outW / scale); }

    /** GPano packet for a spherical output; null for projections GPano cannot describe. */
    public static String gpano(Projection pr, int outW, int outH, double scale, double headingDeg, double centerPitchDeg) {
        if (pr != Projection.SPHERICAL) return null;
        return XmpGPano.buildPacket(outW, outH, hfovDegrees(outW, scale), headingDeg, centerPitchDeg);
    }
}
