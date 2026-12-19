package com.particlesdevs.photoncamera.ui.camera.views;

import android.graphics.Canvas;
import android.graphics.Paint;

/** Open corners leave detail at the focus point visible. Coordinates are view-local. */
public final class FocusMarks {
    private FocusMarks() {}

    public static void corners(Canvas c, Paint p, float cx, float cy, float w, float h, float maxArm) {
        float arm = Math.min(Math.min(w, h) * .29f, maxArm);
        for (int i = 0; i < 4; i++) {
            int sx = (i & 1) == 0 ? -1 : 1, sy = i < 2 ? -1 : 1;
            float x = cx + sx*w/2, y = cy + sy*h/2;
            c.drawLine(x, y, x - sx*arm, y, p);
            c.drawLine(x, y, x, y - sy*arm, p);
        }
    }

    public static void area(Canvas c, Paint p, String area, float cx, float cy, float w, float h, float arm) {
        corners(c, p, cx, cy, w, h, arm);
        if ("zone".equals(area)) {
            float cell = Math.min(w,h) / 10;
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) {
                float x = cx + i*w*.25f, y = cy + j*h*.25f;
                c.drawRect(x-cell/2, y-cell/2, x+cell/2, y+cell/2, p);
            }
        } else if (area.startsWith("spot")) {
            c.drawPoint(cx, cy, p);
        }
    }
}
