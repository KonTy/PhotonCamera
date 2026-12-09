package com.particlesdevs.photoncamera.tracking;

/** One detector output for one frame, in frame-normalised coordinates. */
public final class Detection {
    public enum Kind { FACE, PERSON }

    public final Kind kind;
    public final Box box;
    public final float score;
    /** {x, y} eye centres or null (BlazeFace keypoints, Camera2 FULL landmarks). */
    public final double[] leftEye, rightEye;
    /** Appearance signature (see AppearanceHistogram) or null when the frame was unavailable. */
    public final float[] embedding;

    public Detection(Kind kind, Box box, float score, double[] leftEye, double[] rightEye, float[] embedding) {
        this.kind = kind; this.box = box; this.score = score;
        this.leftEye = leftEye; this.rightEye = rightEye; this.embedding = embedding;
    }

    public Detection withEmbedding(float[] e) { return new Detection(kind, box, score, leftEye, rightEye, e); }
}
