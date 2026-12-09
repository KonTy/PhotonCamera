package com.particlesdevs.photoncamera.tracking;

/** Immutable axis-aligned box in any single consistent space (the tracker uses frame-normalised 0..1). */
public final class Box {
    public final double left, top, right, bottom;

    public Box(double left, double top, double right, double bottom) {
        this.left = left; this.top = top; this.right = right; this.bottom = bottom;
    }

    public static Box centered(double cx, double cy, double w, double h) {
        return new Box(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2);
    }

    public double width() { return right - left; }
    public double height() { return bottom - top; }
    public double cx() { return (left + right) / 2; }
    public double cy() { return (top + bottom) / 2; }
    public double area() { return Math.max(0, width()) * Math.max(0, height()); }
    public boolean valid() { return right > left && bottom > top; }
    public boolean contains(double x, double y) { return x >= left && x < right && y >= top && y < bottom; }

    public double iou(Box o) {
        double iw = Math.min(right, o.right) - Math.max(left, o.left);
        double ih = Math.min(bottom, o.bottom) - Math.max(top, o.top);
        if (iw <= 0 || ih <= 0) return 0;
        double inter = iw * ih;
        return inter / (area() + o.area() - inter);
    }
}
