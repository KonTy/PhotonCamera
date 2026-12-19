package com.particlesdevs.photoncamera.processing.parameters;

public record RawStackGeometry(CommonRawCrop.Roi roi, int referenceWidth, int referenceHeight,
                               int sensorLeft, int sensorTop, int sensorWidth, int sensorHeight,
                               int outputWidth, int outputHeight) {
    public RawStackGeometry {
        if (roi.left() < 0 || roi.top() < 0 || roi.width() < 4 || roi.height() < 4
                || ((roi.left() | roi.top() | roi.width() | roi.height()) & 3) != 0
                || (long) roi.left() + roi.width() > referenceWidth
                || (long) roi.top() + roi.height() > referenceHeight
                || sensorLeft < 0 || sensorTop < 0
                || (long) sensorLeft + roi.width() > sensorWidth || (long) sensorTop + roi.height() > sensorHeight
                || outputWidth < 4 || outputHeight < 4 || ((outputWidth | outputHeight) & 3) != 0
                || (long) outputWidth * roi.height() != (long) outputHeight * roi.width()) {
            throw new IllegalArgumentException("Invalid registration crop geometry");
        }
    }

    public static RawStackGeometry create(CommonRawCrop.Roi roi, int width, int height,
                                         int zoomLeft, int zoomTop, int fullWidth, int fullHeight,
                                         boolean digitalZoom) {
        if (width <= 0 || height <= 0 || roi.width() <= 0 || roi.height() <= 0) {
            throw new IllegalArgumentException("Invalid registration source dimensions");
        }
        double scale = digitalZoom ? Math.min((double) fullWidth / width, (double) fullHeight / height) : 1;
        int gcd = roi.width(), divisor = roi.height();
        while (divisor != 0) {
            int next = gcd % divisor;
            gcd = divisor;
            divisor = next;
        }
        int blocks = (int) Math.floor(gcd * scale / 4);
        return new RawStackGeometry(roi, width, height, zoomLeft + roi.left(), zoomTop + roi.top(),
                fullWidth, fullHeight, roi.width() / gcd * blocks * 4,
                roi.height() / gcd * blocks * 4);
    }

    public float[] gainRegion() {
        return new float[]{(float) sensorLeft / sensorWidth, (float) sensorTop / sensorHeight,
                (float) roi.width() / sensorWidth, (float) roi.height() / sensorHeight};
    }

    public float[] kernelRegion(int mapWidth, int mapHeight) {
        return new float[]{roi.left() / (4f * mapWidth), roi.top() / (4f * mapHeight),
                roi.width() / (4f * mapWidth), roi.height() / (4f * mapHeight)};
    }
}
