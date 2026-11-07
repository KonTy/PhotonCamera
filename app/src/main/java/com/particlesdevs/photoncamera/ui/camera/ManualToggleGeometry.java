package com.particlesdevs.photoncamera.ui.camera;

final class ManualToggleGeometry {
    private ManualToggleGeometry() {}

    static float aboveOverlappingChrome(float ceiling, float left, float width,
                                        float chromeLeft, float chromeWidth, float chromeTop) {
        if (!Float.isFinite(ceiling) || !Float.isFinite(left) || !Float.isFinite(width)
                || !Float.isFinite(chromeLeft) || !Float.isFinite(chromeWidth) || !Float.isFinite(chromeTop)
                || width <= 0 || chromeWidth <= 0) {
            throw new IllegalArgumentException("Invalid manual/chrome bounds");
        }
        return left < chromeLeft + chromeWidth && chromeLeft < left + width
                ? Math.min(ceiling, chromeTop) : ceiling;
    }

    static float translationY(float layoutTop, float height, float parentHeight, float ceiling, float margin) {
        if (!Float.isFinite(layoutTop) || !Float.isFinite(height) || !Float.isFinite(parentHeight)
                || !Float.isFinite(ceiling) || !Float.isFinite(margin) || height <= 0 || margin < 0
                || parentHeight < height + margin * 2 || ceiling < height + margin * 2) {
            throw new IllegalArgumentException("Insufficient or invalid manual-toggle viewport");
        }
        float top = Math.min(ceiling - height - margin, parentHeight - height - margin);
        return top - layoutTop;
    }
}
