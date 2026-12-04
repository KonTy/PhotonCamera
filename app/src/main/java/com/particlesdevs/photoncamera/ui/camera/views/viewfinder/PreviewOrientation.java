package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import java.util.Arrays;

/**
 * Derives the preview quad placement from the SurfaceTexture transform that was actually
 * latched, instead of assuming what the camera HAL put in it.
 *
 * <p>The quad's texture coordinates run top-down ({@code v = (1 - y) / 2}). A SurfaceTexture
 * transform that already carries the usual Y flip (determinant -1) therefore needs that axis
 * flipped back ({@link #flipTextureV}); otherwise the image comes out mirrored. After that the
 * remaining rotation is whatever is needed to show the buffer rotated by the JPEG orientation
 * for the display rotation, so back cameras are never mirrored and front cameras are mirrored
 * on screen X only.
 */
final class PreviewOrientation {
    final float[] st = new float[16];
    final int sensorOrientation;
    final int displayRotation;
    final boolean mirrored;
    /** Degrees counter-clockwise applied to the quad (without any mirror). */
    final int rotation;
    final boolean flipTextureV;
    /** Pure rotation by {@link #rotation}. */
    final float[] rotationMatrix = new float[16];
    /** gl_Position matrix: the rotation, preceded by a screen X mirror when {@link #mirrored}. */
    final float[] position = new float[16];
    /** Inverse of {@link #position}: screen NDC to quad position. */
    final float[] inversePosition = new float[16];

    private PreviewOrientation(float[] surfaceTransform, int sensorOrientation, int displayRotation,
                               boolean mirrored) {
        System.arraycopy(surfaceTransform, 0, st, 0, 16);
        this.sensorOrientation = sensorOrientation;
        this.displayRotation = displayRotation;
        this.mirrored = mirrored;
        float a = st[0], b = st[4], c = st[1], d = st[5];
        float det = a * d - b * c;
        double norm = Math.sqrt(Math.abs(det));
        if (!(norm > 1e-6)) {
            a = 1; b = 0; c = 0; d = -1;
            det = -1;
        } else {
            a /= norm; b /= norm; c /= norm; d /= norm;
        }
        flipTextureV = det < 0;
        // Linear part of ST * quad, where the quad is identity (V flipped) or diag(1, -1).
        float m00 = a, m01 = flipTextureV ? b : -b;
        // That product has determinant -1, i.e. diag(1, -1) * R(angle).
        int angle = snap(Math.toDegrees(Math.atan2(-m01, m00)));
        int jpeg = ((sensorOrientation - 90 * displayRotation) % 360 + 360) % 360;
        rotation = ((angle - jpeg) % 360 + 360) % 360;
        android.opengl.Matrix.setRotateM(rotationMatrix, 0, rotation, 0f, 0f, 1f);
        System.arraycopy(rotationMatrix, 0, position, 0, 16);
        if (mirrored) {
            for (int i = 0; i < 16; i += 4) position[i] = -position[i];
        }
        invert(position, inversePosition);
    }

    static PreviewOrientation of(float[] surfaceTransform, int sensorOrientation,
                                 int displayRotation, boolean mirrored) {
        return new PreviewOrientation(surfaceTransform, sensorOrientation, displayRotation, mirrored);
    }

    boolean matches(float[] surfaceTransform, int sensorOrientation, int displayRotation,
                    boolean mirrored) {
        return this.sensorOrientation == sensorOrientation && this.displayRotation == displayRotation
                && this.mirrored == mirrored && Arrays.equals(st, surfaceTransform);
    }

    private static int snap(double degrees) {
        return (((int) Math.round(degrees / 90.0) * 90) % 360 + 360) % 360;
    }

    /** Inverse of a matrix whose upper-left 2x2 block is orthogonal and which has no translation. */
    private static void invert(float[] m, float[] out) {
        Arrays.fill(out, 0f);
        out[0] = m[0]; out[1] = m[4]; out[4] = m[1]; out[5] = m[5];
        out[10] = 1f; out[15] = 1f;
    }
}
