package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.capture.PanoramaAxis;
import com.particlesdevs.photoncamera.capture.PanoramaGuideState;

/**
 * Panorama sweep overlay: level line, target dot to steer into the centre ring,
 * direction chevrons and a frame progress bar. Draws only while a state is set.
 */
public class PanoramaGuideView extends View {
    private static final int OK = 0xFF7BE495;
    private static final int WARN = 0xFFFF4040;
    private static final int NEUTRAL = 0xE6FFFFFF;
    private static final float PIXELS_PER_HEIGHT_DEGREE = 8f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevron = new Path();
    private PanoramaGuideState state;
    private java.util.List<android.graphics.Bitmap> thumbs = java.util.Collections.emptyList();
    private final android.graphics.RectF strip = new android.graphics.RectF();

    /** Captured frames, drawn side by side in a small window like the Samsung panorama preview. */
    public void setThumbnails(java.util.List<android.graphics.Bitmap> next) {
        thumbs = next == null ? java.util.Collections.emptyList() : next;
        invalidate();
    }

    public PanoramaGuideView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    private int uiRotation;

    /** Turns the guide with the held orientation so a landscape pan shows a horizontal line. */
    public void setUiRotation(int degrees) {
        if (uiRotation == degrees) return;
        uiRotation = degrees;
        invalidate();
    }

    public void setState(@Nullable PanoramaGuideState next) {
        state = next;
        setVisibility(next == null ? GONE : VISIBLE);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        PanoramaGuideState current = state;
        if (current == null) return;
        float density = getResources().getDisplayMetrics().density;
        float width = getWidth();
        float height = getHeight();
        float cx = width / 2f;
        float cy = height / 2f;
        float span = Math.min(width * 0.32f, 220f * density);
        canvas.save();
        canvas.rotate(uiRotation, cx, cy);
        try {
            drawGuide(canvas, current, density, width, cx, cy, span);
        } finally {
            canvas.restore();
        }
    }

    private void drawGuide(Canvas canvas, PanoramaGuideState current, float density,
                           float width, float cx, float cy, float span) {
        boolean vertical = current.axis() == PanoramaAxis.VERTICAL;
        boolean levelWarn = current.warning() != PanoramaGuideState.Warning.NONE;
        int levelColor = levelWarn ? WARN : OK;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(levelColor);
        canvas.save();
        if (vertical) {
            canvas.translate(-(float) current.heightDegrees() * PIXELS_PER_HEIGHT_DEGREE, 0f);
            canvas.rotate((float) -current.tiltDegrees(), cx, cy);
            canvas.drawLine(cx, cy - span, cx, cy + span, paint);
        } else {
            canvas.translate(0f, (float) current.heightDegrees() * PIXELS_PER_HEIGHT_DEGREE);
            canvas.rotate((float) -current.tiltDegrees(), cx, cy);
            canvas.drawLine(cx - span, cy, cx + span, cy, paint);
        }
        canvas.restore();

        float ring = 18f * density;
        paint.setColor(current.aligned() ? OK : NEUTRAL);
        paint.setStrokeWidth(3f * density);
        canvas.drawCircle(cx, cy, ring, paint);

        if (current.direction() != 0 || current.targetOffset() != 0d) {
            float travel = (float) current.dotPosition() * span;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(current.aligned() ? OK : NEUTRAL);
            if (vertical) canvas.drawCircle(cx, cy - travel, 7f * density, paint);
            else canvas.drawCircle(cx + travel, cy, 7f * density, paint);
        }

        drawChevrons(canvas, cx, cy, span, density, current.direction(), current.axis());
        drawProgress(canvas, cx, density, (float) current.progress());
        drawStrip(canvas, cx, density, 84f * density, vertical);
    }

    private void drawChevrons(Canvas canvas, float cx, float cy, float span, float density,
                              int direction, PanoramaAxis axis) {
        float size = 9f * density;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f * density);
        paint.setColor(NEUTRAL);
        // Undecided sweeps show chevrons on all four sides until the first movement latches.
        if (axis == null) {
            for (int side : new int[]{-1, 1}) {
                drawChevron(canvas, cx, cy, span, size, side, false);
                drawChevron(canvas, cx, cy, span, size, side, true);
            }
            return;
        }
        drawChevron(canvas, cx, cy, span, size, direction, axis == PanoramaAxis.VERTICAL);
    }

    private void drawChevron(Canvas canvas, float cx, float cy, float span, float size,
                             int side, boolean vertical) {
        float offset = span + 4f * size;
        chevron.rewind();
        if (vertical) {
            // Positive side is up, which is negative screen y.
            float tip = cy - side * offset;
            chevron.moveTo(cx - size, tip + side * size);
            chevron.lineTo(cx, tip);
            chevron.lineTo(cx + size, tip + side * size);
        } else {
            float tip = cx + side * offset;
            chevron.moveTo(tip - side * size, cy - size);
            chevron.lineTo(tip, cy);
            chevron.lineTo(tip - side * size, cy + size);
        }
        canvas.drawPath(chevron, paint);
    }

    private void drawStrip(Canvas canvas, float cx, float density, float top, boolean vertical) {
        java.util.List<android.graphics.Bitmap> list = thumbs;
        if (list.isEmpty()) return;
        float h = 72f * density;
        float w = 200f * density;
        strip.set(cx - w / 2f, top, cx + w / 2f, top + h);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99000000);
        canvas.drawRoundRect(strip, 6f * density, 6f * density, paint);
        canvas.save();
        canvas.clipRect(strip);
        int n = list.size();
        float fw = h * 0.75f;
        float step = n > 1 ? Math.min(fw * 0.55f, (w - fw) / (n - 1)) : 0f;
        float start = cx + (n > 1 ? -(step * (n - 1) + fw) / 2f : -fw / 2f);
        for (int i = 0; i < n; i++) {
            android.graphics.Bitmap b = list.get(i);
            if (b == null || b.isRecycled()) continue;
            float left = start + step * i;
            canvas.drawBitmap(b, null, new android.graphics.RectF(left, top + 4f * density,
                    left + fw, top + h - 4f * density), null);
        }
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(strip, 6f * density, 6f * density, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawProgress(Canvas canvas, float cx, float density, float progress) {
        float barWidth = 160f * density;
        float top = 72f * density;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66FFFFFF);
        canvas.drawRoundRect(cx - barWidth / 2f, top, cx + barWidth / 2f, top + 5f * density,
                3f * density, 3f * density, paint);
        paint.setColor(OK);
        canvas.drawRoundRect(cx - barWidth / 2f, top,
                cx - barWidth / 2f + barWidth * progress, top + 5f * density,
                3f * density, 3f * density, paint);
    }
}
