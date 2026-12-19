package com.particlesdevs.photoncamera.processing.opengl.remosaic;

import java.util.ArrayList;
import java.util.List;

/** Pure tile planning for the GPU multi-cell CFA passes. */
public final class TilePlan {
    private TilePlan() {
    }

    /**
     * Largest even core size not above {@code preferred} whose texture (core + {@code border})
     * fits {@code maxTexture}.
     */
    public static int coreSize(int preferred, int maxTexture, int border) {
        int s = Math.min(preferred, maxTexture - border) & ~1;
        if (s < 2) throw new IllegalArgumentException("texture limit " + maxTexture + " too small");
        return s;
    }

    /** Row-major tiles {x0, y0, x1, y1} covering width x height; x0 is always even. */
    public static List<int[]> tiles(int width, int height, int tileW, int tileH) {
        if (tileW < 2 || (tileW & 1) != 0 || tileH < 1) throw new IllegalArgumentException("bad tile size");
        List<int[]> out = new ArrayList<>();
        for (int y = 0; y < height; y += tileH) {
            for (int x = 0; x < width; x += tileW) {
                out.add(new int[]{x, y, Math.min(width, x + tileW), Math.min(height, y + tileH)});
            }
        }
        return out;
    }
}
