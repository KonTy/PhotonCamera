package com.particlesdevs.photoncamera.control;

/** Snapshot of the actual sharp shader draw; no gravity/display-rotation approximation. */
public final class SubjectFrameMapping {
    public final long timestamp, drawnAt;
    public final int surfaceWidth, surfaceHeight, left, top, width, height, rotation;
    public final boolean mirrored;
    private final float[] texture;

    public SubjectFrameMapping(long timestamp, long drawnAt, int surfaceWidth, int surfaceHeight,
                               int left, int top, int width, int height, int rotation,
                               boolean mirrored, float[] texture) {
        this.timestamp = timestamp; this.drawnAt = drawnAt;
        this.surfaceWidth = surfaceWidth; this.surfaceHeight = surfaceHeight;
        this.left = left; this.top = top; this.width = width; this.height = height;
        this.rotation = rotation; this.mirrored = mirrored;
        this.texture = texture == null ? null : texture.clone();
    }

    public boolean valid() {
        if (timestamp <= 0 || drawnAt <= 0 || width <= 0 || height <= 0
                || left < 0 || top < 0 || left + width > surfaceWidth || top + height > surfaceHeight
                || rotation < 0 || rotation >= 360 || rotation % 90 != 0
                || texture == null || texture.length != 16) return false;
        for (float f : texture) if (!Float.isFinite(f)) return false;
        // Only the documented axis-aligned buffer crop/flip is admitted.
        int[] zero = {1, 2, 3, 4, 6, 7, 8, 9, 11, 14};
        for (int index : zero) if (Math.abs(texture[index]) > 0.00001f) return false;
        return Math.abs(texture[10] - 1) < 0.00001f && Math.abs(texture[15] - 1) < 0.00001f
                && Math.abs(texture[0]) > 0.5f && Math.abs(texture[0]) <= 1
                && Math.abs(texture[5]) > 0.5f && Math.abs(texture[5]) <= 1;
    }

    public boolean sameGeometry(SubjectFrameMapping other) {
        return other != null && valid() && other.valid()
                && surfaceWidth == other.surfaceWidth && surfaceHeight == other.surfaceHeight
                && left == other.left && top == other.top && width == other.width && height == other.height
                && rotation == other.rotation && mirrored == other.mirrored
                && java.util.Arrays.equals(texture, other.texture);
    }

    public static int rotationOf(float[] matrix) {
        if (matrix == null || matrix.length != 16) return -1;
        for (int rotation = 0; rotation < 360; rotation += 90) {
            double radians = Math.toRadians(rotation);
            float[] expected = new float[16];
            expected[0] = expected[5] = (float) Math.cos(radians);
            expected[1] = (float) Math.sin(radians); expected[4] = -expected[1];
            expected[10] = expected[15] = 1;
            boolean match = true;
            for (int i = 0; i < 16; i++) {
                if (!Float.isFinite(matrix[i]) || Math.abs(matrix[i] - expected[i]) > 0.00001f)
                    match = false;
            }
            if (match) return rotation;
        }
        return -1;
    }

    /** Surface pixel -> sensor point, including the stream's centered aspect crop. */
    public double[] sensorPoint(double x, double y, TappedSubjectTracker.Box crop,
                                int streamWidth, int streamHeight) {
        if (!valid() || !Double.isFinite(x) || !Double.isFinite(y)
                || x < left || x >= left + width || y < top || y >= top + height
                || crop == null || !crop.valid() || streamWidth <= 0 || streamHeight <= 0) return null;
        double px = 2 * (x - left) / width - 1;
        double py = 1 - 2 * (y - top) / height;
        double ox, oy;
        switch (rotation) {
            case 0: ox = px; oy = py; break;
            case 90: ox = py; oy = -px; break;
            case 180: ox = -px; oy = -py; break;
            default: ox = -py; oy = px; break;
        }
        // main_vs.glsl: texCoord.yx = vTexCoord.xy; texCoord.x = 1 - texCoord.x.
        double u = (oy + 1) / 2;
        double v = (ox + 1) / 2;
        if (mirrored) {
            if (rotation % 180 == 0) v = 1 - v;
            else u = 1 - u;
        }
        u = (u - texture[12]) / texture[0];
        v = (v - texture[13]) / texture[5];
        if (u < 0 || u >= 1 || v < 0 || v >= 1) return null;
        double cw = crop.right - crop.left, ch = crop.bottom - crop.top;
        double aspect = (double) streamWidth / streamHeight;
        double w = Math.min(cw, ch * aspect), h = Math.min(ch, cw / aspect);
        return new double[]{crop.left + (cw - w) / 2 + u * w,
                crop.top + (ch - h) / 2 + (1 - v) * h};
    }

    /** Inverse of {@link #sensorPoint}: sensor point -> surface pixel, or null when outside the drawn area. */
    public double[] surfacePoint(double sx, double sy, TappedSubjectTracker.Box crop,
                                 int streamWidth, int streamHeight) {
        if (!valid() || crop == null || !crop.valid() || streamWidth <= 0 || streamHeight <= 0) return null;
        double cw = crop.right - crop.left, ch = crop.bottom - crop.top;
        double aspect = (double) streamWidth / streamHeight;
        double w = Math.min(cw, ch * aspect), h = Math.min(ch, cw / aspect);
        double u = (sx - (crop.left + (cw - w) / 2)) / w;
        double v = 1 - (sy - (crop.top + (ch - h) / 2)) / h;
        u = u * texture[0] + texture[12];
        v = v * texture[5] + texture[13];
        if (mirrored) {
            if (rotation % 180 == 0) v = 1 - v;
            else u = 1 - u;
        }
        double oy = 2 * u - 1, ox = 2 * v - 1, px, py;
        switch (rotation) {
            case 0: px = ox; py = oy; break;
            case 90: px = -oy; py = ox; break;
            case 180: px = -ox; py = -oy; break;
            default: px = oy; py = -ox; break;
        }
        return new double[]{left + (px + 1) / 2 * width, top + (1 - py) / 2 * height};
    }

    /** Sensor box -> bounding surface rect {l,t,r,b}, clamped to the drawn area; null if unmappable. */
    public float[] surfaceRect(TappedSubjectTracker.Box box, TappedSubjectTracker.Box crop,
                               int streamWidth, int streamHeight) {
        if (box == null) return null;
        double[][] c = {{box.left, box.top}, {box.right, box.top}, {box.left, box.bottom}, {box.right, box.bottom}};
        double l = Double.MAX_VALUE, t = Double.MAX_VALUE, r = -Double.MAX_VALUE, b = -Double.MAX_VALUE;
        for (double[] p : c) {
            double[] q = surfacePoint(p[0], p[1], crop, streamWidth, streamHeight);
            if (q == null) return null;
            l = Math.min(l, q[0]); r = Math.max(r, q[0]); t = Math.min(t, q[1]); b = Math.max(b, q[1]);
        }
        l = Math.max(l, left); t = Math.max(t, top); r = Math.min(r, left + width); b = Math.min(b, top + height);
        return r > l && b > t ? new float[]{(float) l, (float) t, (float) r, (float) b} : null;
    }
}
