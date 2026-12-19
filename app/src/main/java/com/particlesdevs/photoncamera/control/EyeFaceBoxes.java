package com.particlesdevs.photoncamera.control;

/** Face and eye boxes from android.media.FaceDetector output (eye midpoint and eye distance); pure geometry. */
public final class EyeFaceBoxes {
    private EyeFaceBoxes() {}

    /** Face width is about 2.2x the eye distance; the eyes sit about 38% down the face. */
    private static final float FACE_W = 2.2f, FACE_H = 2.9f, EYE_Y = 0.38f;

    /**
     * @param faceOut receives left, top, right, bottom in the same space as the inputs
     * @param eyeOut receives the left-eye centre x, y and half-size
     * @return false for unusable input
     */
    public static boolean derive(float midX, float midY, float eyeDist, int width, int height,
                                 float[] faceOut, float[] eyeOut) {
        if (!(eyeDist >= 2f) || width <= 0 || height <= 0 || faceOut == null || faceOut.length < 4
                || eyeOut == null || eyeOut.length < 3) return false;
        float fw = eyeDist * FACE_W, fh = eyeDist * FACE_H;
        float top = midY - fh * EYE_Y;
        faceOut[0] = Math.max(0, midX - fw / 2); faceOut[1] = Math.max(0, top);
        faceOut[2] = Math.min(width, midX + fw / 2); faceOut[3] = Math.min(height, top + fh);
        if (faceOut[2] - faceOut[0] < 2 || faceOut[3] - faceOut[1] < 2) return false;
        eyeOut[0] = midX - eyeDist / 2; eyeOut[1] = midY;
        eyeOut[2] = Math.max(4f, eyeDist * 0.25f);
        return true;
    }
}
