package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class CommonRawCrop {
    public record Roi(int left, int top, int width, int height) {
        public long area() { return (long) width * height; }
    }

    public static final int DEFAULT_PERCENT = 75;
    public final double minimumPercent;
    public final Roi original;
    private final int width, height, packedWidth, shiftX, shiftY, aspectX, aspectY;
    private final byte[] common, pending;
    private final int[] histogram, stack;
    private Roi candidate;
    private Roi retained;
    private boolean prepared;
    public String rejection;

    public static double parsePercent(String stored) {
        if (stored == null) throw new IllegalArgumentException("Missing Night minimum retained area setting");
        double value = Double.parseDouble(stored);
        if (!Double.isFinite(value) || value < 1 || value > 100) {
            throw new IllegalArgumentException("Night minimum retained area must be 1..100 percent");
        }
        return value;
    }

    static boolean retainsArea(long candidateArea, long originalArea, double minimumPercent) {
        return candidateArea > 0 && candidateArea * 100.0 >= originalArea * minimumPercent;
    }

    public CommonRawCrop(int rawWidth, int rawHeight, int cfa, int aspectX, int aspectY,
                         double minimumPercent) {
        this.minimumPercent = parsePercent(Double.toString(minimumPercent));
        if (rawWidth < 4 || rawHeight < 4 || (rawWidth & 1) != 0 || (rawHeight & 1) != 0
                || cfa < 0 || cfa > 3 || aspectX <= 0 || aspectY <= 0) {
            throw new IllegalArgumentException("Unsupported Night RAW geometry");
        }
        this.width = rawWidth / 4;
        this.height = rawHeight / 4;
        this.aspectX = aspectX;
        this.aspectY = aspectY;
        shiftX = cfa == 1 ? 1 : 0;
        shiftY = cfa == 2 ? 1 : 0;
        packedWidth = rawWidth / 2 + shiftX;
        common = new byte[width * height];
        pending = new byte[common.length];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            boolean eligible = x * 4 - shiftX >= 0 && x * 4 + 3 + shiftX < rawWidth
                    && y * 4 - shiftY >= 0 && y * 4 + 3 + shiftY < rawHeight;
            common[y * width + x] = (byte) (eligible ? 1 : 0);
        }
        histogram = new int[width];
        stack = new int[width + 1];
        original = largest(common);
        if (original.area() == 0) throw new IllegalArgumentException("Insufficient original Night area");
        retained = original;
    }

    public boolean prepare(ByteBuffer support) {
        prepared = false;
        rejection = null;
        int packedHeight = height * 2 + shiftY;
        if (support.capacity() < packedWidth * packedHeight * 4) {
            throw new IllegalArgumentException("Short warp-support readback");
        }
        for (int i = 1; i < support.capacity(); i += 4) {
            if (support.get(i) != 0) {
                rejection = "nonfinite-or-unusable-field";
                return false;
            }
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean valid = common[y * width + x] != 0;
                for (int py = y * 2; valid && py <= y * 2 + 1 + shiftY; py++) {
                    for (int px = x * 2; px <= x * 2 + 1 + shiftX; px++) {
                        if (support.get((py * packedWidth + px) * 4) == 0) {
                            valid = false;
                            break;
                        }
                    }
                }
                pending[y * width + x] = (byte) (valid ? 1 : 0);
            }
        }
        candidate = largest(pending);
        if (!retainsArea(candidate.area(), original.area(), minimumPercent)) {
            rejection = "insufficient-common-area";
            return false;
        }
        prepared = true;
        return true;
    }

    public void commit() {
        if (!prepared) throw new IllegalStateException("No admitted crop candidate");
        System.arraycopy(pending, 0, common, 0, common.length);
        retained = candidate;
        prepared = false;
    }

    public Roi retained() { return retained; }

    public Roi preparedPacked() {
        if (!prepared) throw new IllegalStateException("No admitted crop candidate");
        int left = (candidate.left + shiftX) / 2;
        int top = (candidate.top + shiftY) / 2;
        int right = (candidate.left + candidate.width + shiftX + 1) / 2;
        int bottom = (candidate.top + candidate.height + shiftY + 1) / 2;
        return new Roi(left, top, right - left, bottom - top);
    }

    public boolean preservesContributors(IntBuffer evidence, int requiredMask) {
        Roi roi = preparedPacked();
        if (requiredMask <= 0 || evidence.capacity() < packedWidth * (height * 2 + shiftY)) {
            throw new IllegalArgumentException("Invalid Night contributor evidence");
        }
        int found = 0;
        for (int y = roi.top; y < roi.top + roi.height; y++) {
            for (int x = roi.left; x < roi.left + roi.width; x++) {
                found |= evidence.get(y * packedWidth + x);
                if ((found & requiredMask) == requiredMask) return true;
            }
        }
        prepared = false;
        rejection = "discarded-contributor-evidence";
        return false;
    }

    private Roi largest(byte[] mask) {
        Arrays.fill(histogram, 0);
        Roi best = new Roi(0, 0, 0, 0);
        for (int y = 0; y < height; y++) {
            int count = 0;
            for (int x = 0; x < width; x++) {
                histogram[x] = mask[y * width + x] == 0 ? 0 : histogram[x] + 1;
            }
            for (int x = 0; x <= width; x++) {
                int h = x == width ? 0 : histogram[x];
                while (count > 0 && histogram[stack[count - 1]] > h) {
                    int rectH = histogram[stack[--count]];
                    int left = count == 0 ? 0 : stack[count - 1] + 1;
                    int rectW = x - left;
                    int k = Math.min(rectW / aspectX, rectH / aspectY);
                    int w = k * aspectX, hh = k * aspectY;
                    Roi roi = new Roi((left + (rectW - w) / 2) * 4,
                            (y + 1 - rectH + (rectH - hh) / 2) * 4, w * 4, hh * 4);
                    if (roi.area() > best.area() || (roi.area() == best.area()
                            && (centerDistance(roi) < centerDistance(best)
                            || (centerDistance(roi) == centerDistance(best)
                            && (roi.top < best.top || (roi.top == best.top && roi.left < best.left)))))) {
                        best = roi;
                    }
                }
                stack[count++] = x;
            }
        }
        return best;
    }

    private long centerDistance(Roi roi) {
        long dx = 2L * roi.left + roi.width - width * 4L;
        long dy = 2L * roi.top + roi.height - height * 4L;
        return dx * dx + dy * dy;
    }
}
