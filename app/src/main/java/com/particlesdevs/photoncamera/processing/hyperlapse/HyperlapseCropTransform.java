package com.particlesdevs.photoncamera.processing.hyperlapse;

/**
 * Crop-safe inverse mapping from an output pixel to its stabilized source.
 *
 * <p>The forward correction is expressed around the frame center. The returned
 * crop scale preserves all four output corners inside the source frame.
 */
public final class HyperlapseCropTransform {
    private static final double EPSILON = 1.0e-7;
    private final int width;
    private final int height;
    private final float[] inverse;
    private final float translationX;
    private final float translationY;
    private final float cropScale;

    private HyperlapseCropTransform(int width, int height, double[] inverse,
                                    double translationX, double translationY,
                                    double cropScale) {
        this.width = width;
        this.height = height;
        this.inverse = new float[]{
                (float) inverse[0], (float) inverse[1],
                (float) inverse[2], (float) inverse[3]};
        this.translationX = (float) translationX;
        this.translationY = (float) translationY;
        this.cropScale = (float) cropScale;
    }

    public static HyperlapseCropTransform fit(
            HyperlapsePathSmoother.Affine2D correction, int width, int height) {
        if (correction == null || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Hyperlapse crop transform is required");
        double m00 = correction.m00();
        double m01 = correction.m01();
        double m10 = correction.m10();
        double m11 = correction.m11();
        double tx = correction.tx();
        double ty = correction.ty();
        if (!Double.isFinite(m00) || !Double.isFinite(m01)
                || !Double.isFinite(m10) || !Double.isFinite(m11)
                || !Double.isFinite(tx) || !Double.isFinite(ty))
            throw new IllegalArgumentException("Hyperlapse affine is not finite");
        double determinant = m00 * m11 - m01 * m10;
        if (!Double.isFinite(determinant) || Math.abs(determinant) < EPSILON)
            throw new IllegalArgumentException("Hyperlapse affine is not invertible");
        double[] inverse = new double[]{
                m11 / determinant, -m01 / determinant,
                -m10 / determinant, m00 / determinant};
        if (!fits(inverse, tx, ty, width, height, 0))
            throw new IllegalArgumentException("Hyperlapse correction exceeds source crop");
        if (fits(inverse, tx, ty, width, height, 1))
            return new HyperlapseCropTransform(width, height, inverse, tx, ty, 1);
        double low = 0;
        double high = 1;
        for (int iteration = 0; iteration < 40; iteration++) {
            double middle = (low + high) / 2;
            if (fits(inverse, tx, ty, width, height, middle)) low = middle;
            else high = middle;
        }
        return new HyperlapseCropTransform(width, height, inverse, tx, ty, low);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Row-major inverse linear matrix `{m00, m01, m10, m11}`. */
    public float[] inverseMatrix() {
        return inverse.clone();
    }

    public float translationX() {
        return translationX;
    }

    public float translationY() {
        return translationY;
    }

    public float cropScale() {
        return cropScale;
    }

    public float[] sourceUv(float outputX, float outputY) {
        if (!Float.isFinite(outputX) || !Float.isFinite(outputY)
                || outputX < 0 || outputX > 1 || outputY < 0 || outputY > 1) {
            throw new IllegalArgumentException("Hyperlapse output UV is outside [0,1]");
        }
        double outputXCentered = (outputX - .5) * width * cropScale;
        double outputYCentered = (outputY - .5) * height * cropScale;
        double correctedX = outputXCentered - translationX;
        double correctedY = outputYCentered - translationY;
        return new float[]{
                (float) ((inverse[0] * correctedX + inverse[1] * correctedY) / width + .5),
                (float) ((inverse[2] * correctedX + inverse[3] * correctedY) / height + .5)};
    }

    private static boolean fits(double[] inverse, double tx, double ty,
                                int width, int height, double crop) {
        double halfWidth = width / 2.0;
        double halfHeight = height / 2.0;
        for (double y : new double[]{-halfHeight, halfHeight}) {
            for (double x : new double[]{-halfWidth, halfWidth}) {
                double sourceX = inverse[0] * (x * crop - tx)
                        + inverse[1] * (y * crop - ty);
                double sourceY = inverse[2] * (x * crop - tx)
                        + inverse[3] * (y * crop - ty);
                if (sourceX < -halfWidth - EPSILON || sourceX > halfWidth + EPSILON
                        || sourceY < -halfHeight - EPSILON
                        || sourceY > halfHeight + EPSILON) {
                    return false;
                }
            }
        }
        return true;
    }
}
