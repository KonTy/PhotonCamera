package com.particlesdevs.photoncamera.processing.eis;

/**
 * Pinhole warp geometry for a rotation-only stabiliser. The source is the camera
 * stream (size W x H, intrinsics fx,fy,cx,cy). The output has the same size and
 * principal point but a narrower field of view ({@code zoom} >= 1), which leaves the
 * crop margin the stabiliser moves inside.
 */
public final class WarpModel {
    public final int width, height;
    public final double fx, fy, cx, cy;
    public final double zoom;

    public WarpModel(int width, int height, double fx, double fy, double cx, double cy, double zoom) {
        this.width = width;
        this.height = height;
        this.fx = fx;
        this.fy = fy;
        this.cx = cx;
        this.cy = cy;
        this.zoom = Math.max(1.0, zoom);
    }

    /** Zoom that leaves {@code cropFraction} (0..0.5) of the source width and height as margin. */
    public static double zoomForCrop(double cropFraction) {
        return 1.0 / (1.0 - Math.max(0, Math.min(0.5, cropFraction)));
    }

    /**
     * Maps an output pixel to its source pixel for the (output ray -> source ray) rotation
     * {@code r} (row-major 3x3). Returns null when the ray points behind the camera.
     */
    public double[] outputToSource(double[] r, double u, double v) {
        double dx = (u - cx) / (fx * zoom);
        double dy = (v - cy) / (fy * zoom);
        double rx = r[0] * dx + r[1] * dy + r[2];
        double ry = r[3] * dx + r[4] * dy + r[5];
        double rz = r[6] * dx + r[7] * dy + r[8];
        if (rz <= 1e-6) return null;
        return new double[]{cx + fx * rx / rz, cy + fy * ry / rz};
    }

    /** Affine approximation at the principal point, in column-major GL texture coordinates. */
    public void previewTransform(double[] r, float[] m) {
        double z = r[8], scale = 1 / (zoom * z * z);
        m[0] = (float) ((r[0] * z - r[2] * r[6]) * scale);
        m[1] = (float) ((r[3] * z - r[5] * r[6]) * scale * fy / fx * width / height);
        m[4] = (float) ((r[1] * z - r[2] * r[7]) * scale * fx / fy * height / width);
        m[5] = (float) ((r[4] * z - r[5] * r[7]) * scale);
        m[12] = (float) ((cx + fx * r[2] / z) / width - m[0] * cx / width - m[4] * cy / height);
        m[13] = (float) ((cy + fy * r[5] / z) / height - m[1] * cx / width - m[5] * cy / height);
    }

    /**
     * Source pixel to output pixel for the same rotation; used by tests to follow a
     * scene feature through the warp.
     */
    public double[] sourceToOutput(double[] r, double u, double v) {
        double dx = (u - cx) / fx;
        double dy = (v - cy) / fy;
        // Inverse rotation = transpose of the orthonormal matrix.
        double rx = r[0] * dx + r[3] * dy + r[6];
        double ry = r[1] * dx + r[4] * dy + r[7];
        double rz = r[2] * dx + r[5] * dy + r[8];
        if (rz <= 1e-6) return null;
        return new double[]{cx + fx * zoom * rx / rz, cy + fy * zoom * ry / rz};
    }

    /**
     * True when every sampled point on the output frame boundary maps inside the source
     * frame, shrunk on each side by {@code marginFraction} of the frame size.
     */
    public boolean coversOutput(double[] r, double marginFraction) {
        double mx = width * marginFraction, my = height * marginFraction;
        final int n = 12;
        for (int i = 0; i <= n; i++) {
            double fu = width * (double) i / n, fv = height * (double) i / n;
            if (!inside(r, fu, 0, mx, my) || !inside(r, fu, height, mx, my)
                    || !inside(r, 0, fv, mx, my) || !inside(r, width, fv, mx, my)) {
                return false;
            }
        }
        return true;
    }

    private boolean inside(double[] r, double u, double v, double mx, double my) {
        double[] p = outputToSource(r, u, v);
        return p != null && p[0] >= mx && p[0] <= width - mx && p[1] >= my && p[1] <= height - my;
    }
}
