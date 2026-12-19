package com.particlesdevs.photoncamera.control;

/** Pure sensor-crop to view geometry for face boxes; the inverse of TouchFocus.mapTapToCrop. */
public final class FaceMapping {
    private FaceMapping() {}

    /**
     * Maps a rect in sensor coordinates to view coordinates.
     * @param out receives left, top, right, bottom (view pixels)
     * @return false when the geometry is unusable
     */
    public static boolean sensorToView(int l, int t, int r, int b,
                                       int cropLeft, int cropTop, int cropWidth, int cropHeight,
                                       int viewWidth, int viewHeight,
                                       int sensorOrientation, int gravityRotation, boolean mirrored,
                                       float[] out) {
        if (viewWidth <= 0 || viewHeight <= 0 || cropWidth <= 0 || cropHeight <= 0 || out == null
                || out.length < 4) return false;
        double rad = Math.toRadians(((90 - sensorOrientation - gravityRotation) % 360 + 360) % 360);
        double cos = Math.cos(rad), sin = Math.sin(rad);
        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            double x = (((i & 1) == 0 ? l : r) - cropLeft) / (double) cropWidth - 0.5;
            double y = (((i & 2) == 0 ? t : b) - cropTop) / (double) cropHeight - 0.5;
            float u = (float) (x * cos + y * sin + 0.5);
            float v = (float) (-x * sin + y * cos + 0.5);
            if (mirrored) u = 1f - u;
            float px = u * viewWidth, py = v * viewHeight;
            minX = Math.min(minX, px); maxX = Math.max(maxX, px);
            minY = Math.min(minY, py); maxY = Math.max(maxY, py);
        }
        out[0] = minX; out[1] = minY; out[2] = maxX; out[3] = maxY;
        return true;
    }

    /** Eye box centre for a face box in view space when no landmarks exist: the upper face, either side. */
    public static void estimateEye(float[] face, boolean left, float[] outCenter) {
        float w = face[2] - face[0], h = face[3] - face[1];
        outCenter[0] = face[0] + w * (left ? 0.3f : 0.7f);
        outCenter[1] = face[1] + h * 0.4f;
    }
}
