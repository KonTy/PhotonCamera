package com.particlesdevs.photoncamera.ui.camera.controls;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

import com.particlesdevs.photoncamera.ui.camera.views.FocusMarks;

/** Vector finder diagrams in a 44 × 30 viewport. */
final class FocusAreaIcon extends Drawable {
    private final String area;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    FocusAreaIcon(String area, int color, float density) {
        this.area = area;
        setBounds(0, 0, Math.round(44*density), Math.round(30*density));
        paint.setColor(color);
        paint.setStrokeWidth(1.65f);
        paint.setStrokeCap(Paint.Cap.SQUARE);
        paint.setStyle(Paint.Style.STROKE);
    }

    @Override public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width()/44f, getBounds().height()/30f);
        c.drawRect(3, 2, 41, 28, paint);
        switch (area) {
            case "person":
                c.drawCircle(22, 11, 4, paint);
                c.drawArc(13, 18, 31, 29, 185, 170, false, paint);
                break;
            case "regions":
                for (int x = 12; x <= 32; x += 10) c.drawRect(x-3, 11, x+3, 19, paint);
                break;
            case "legacy":
                FocusMarks.corners(c, paint, 22, 15, 17, 17, 4);
                c.drawCircle(22, 15, 3, paint);
                break;
            case "auto":
                for (int x = 12; x <= 32; x += 10) for (int y = 9; y <= 21; y += 6)
                    c.drawRect(x-1.5f, y-1.5f, x+1.5f, y+1.5f, paint);
                break;
            case "zone": FocusMarks.area(c, paint, area, 22, 15, 23, 17, 4); break;
            case "wide": FocusMarks.corners(c, paint, 22, 15, 30, 18, 5); break;
            case "center": FocusMarks.corners(c, paint, 22, 15, 15, 12, 4); break;
            default:
                int size = "spot_l".equals(area) ? 18 : "spot_m".equals(area) ? 13 : 9;
                FocusMarks.area(c, paint, area, 22, 15, size, size, 5);
        }
        c.restore();
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
