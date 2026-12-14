package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.capture.PanoramaAxis;
import com.particlesdevs.photoncamera.capture.PanoramaGuideState;

/**
 * Panorama sweep preview. Captured frames sit in a strip and the live viewfinder
 * is drawn at the leading edge. No steering line or target dot.
 */
public class PanoramaGuideView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PanoramaGuideState state;
    private java.util.List<android.graphics.Bitmap> thumbs = java.util.Collections.emptyList();
    private android.graphics.Bitmap liveFrame;
    private final android.graphics.RectF strip = new android.graphics.RectF();

    /** Captured frames, oldest first. */
    public void setThumbnails(java.util.List<android.graphics.Bitmap> next) {
        thumbs = next == null ? java.util.Collections.emptyList() : next;
        invalidate();
    }

    /** Current viewfinder, drawn at the leading edge of the strip. Not recycled here. */
    public void setLiveFrame(@Nullable android.graphics.Bitmap frame) {
        liveFrame = frame;
        invalidate();
    }

    public PanoramaGuideView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    private int uiRotation;

    /** Turns the strip with the held orientation so a landscape pan stays horizontal. */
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
        canvas.save();
        canvas.rotate(uiRotation, cx, cy);
        try {
            drawPreview(canvas, current, density, width, height, cx, cy);
        } finally {
            canvas.restore();
        }
    }

    /** Captured frames plus the live viewfinder at the leading edge. */
    private void drawPreview(Canvas canvas, PanoramaGuideState current, float density,
                             float width, float height, float cx, float cy) {
        java.util.ArrayList<android.graphics.Bitmap> frames = new java.util.ArrayList<>();
        for (android.graphics.Bitmap thumb : thumbs) {
            if (thumb != null && !thumb.isRecycled()) frames.add(thumb);
        }
        boolean hasLive = liveFrame != null && !liveFrame.isRecycled();
        if (hasLive) frames.add(liveFrame);
        if (frames.isEmpty()) return;
        if (current.direction() < 0) java.util.Collections.reverse(frames);

        boolean vertical = current.axis() == PanoramaAxis.VERTICAL;
        float along = vertical ? height : width;
        float frame = Math.min(Math.min(width, height) * 0.30f, 156f * density);
        float slot = frame * 0.78f;
        float pad = 6f * density;
        int n = frames.size();
        float step = n <= 1 ? 0f : Math.min(slot + 3f * density, (along * 0.88f - slot) / (n - 1));
        float span = n <= 1 ? slot : step * (n - 1) + slot;
        float start = (vertical ? cy : cx) - span / 2f;
        float cross = vertical ? cx : Math.min(height - frame / 2f - pad,
                Math.max(frame / 2f + pad, cy + height * 0.06f));
        if (vertical) {
            strip.set(cx - frame / 2f - pad, start - pad, cx + frame / 2f + pad, start + span + pad);
        } else {
            strip.set(start - pad, cross - frame / 2f - pad, start + span + pad, cross + frame / 2f + pad);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCC000000);
        canvas.drawRoundRect(strip, 8f * density, 8f * density, paint);
        canvas.save();
        canvas.clipRect(strip);
        for (int i = 0; i < n; i++) {
            android.graphics.Bitmap frameBitmap = frames.get(i);
            float at = start + step * i;
            android.graphics.RectF dest = vertical
                    ? new android.graphics.RectF(cx - slot / 2f, at, cx + slot / 2f, at + frame * 0.72f)
                    : new android.graphics.RectF(at, cross - frame / 2f, at + slot, cross + frame / 2f);
            canvas.drawBitmap(frameBitmap, null, dest, null);
            if (hasLive && frameBitmap == liveFrame) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2f * density);
                paint.setColor(0xFFFFFFFF);
                canvas.drawRect(dest, paint);
            }
        }
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(strip, 8f * density, 8f * density, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
