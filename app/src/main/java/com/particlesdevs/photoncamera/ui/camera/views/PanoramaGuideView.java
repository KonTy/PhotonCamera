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

    /** Same turn the controls use, so a portrait hold shows an upright preview. */
    public void setUiRotation(int degrees) {
        uiRotation = degrees;
        applyHold();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        applyHold();
    }

    private void applyHold() {
        if (getWidth() <= 0 || getHeight() <= 0) return;
        setPivotX(getWidth() / 2f);
        setPivotY(getHeight() / 2f);
        int quarter = Math.floorMod(uiRotation, 360);
        boolean sideways = quarter == 90 || quarter == 270;
        float scale = 1f;
        if (sideways) {
            scale = Math.max(getWidth(), getHeight()) / (float) Math.min(getWidth(), getHeight());
        }
        setRotation(uiRotation);
        setScaleX(scale);
        setScaleY(scale);
    }

    public void setState(@Nullable PanoramaGuideState next) {
        state = next;
        if (next == null) {
            uiRotation = 0;
            setRotation(0f);
            setScaleX(1f);
            setScaleY(1f);
        }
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
        // The view itself is turned with the phone, so local coordinates are already upright.
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        canvas.drawRect(0, 0, width, height, paint);
        if (liveFrame != null && !liveFrame.isRecycled()) {
            drawCover(canvas, liveFrame, new android.graphics.RectF(0, 0, width, height));
        }
        drawPreview(canvas, current, density, width, height, cx, cy);
    }

    /** Captured frames in a strip along the bottom. The live viewfinder already fills the view. */
    private void drawPreview(Canvas canvas, PanoramaGuideState current, float density,
                             float width, float height, float cx, float cy) {
        java.util.ArrayList<android.graphics.Bitmap> frames = new java.util.ArrayList<>();
        for (android.graphics.Bitmap thumb : thumbs) {
            if (thumb != null && !thumb.isRecycled()) frames.add(thumb);
        }
        if (frames.isEmpty()) return;
        if (current.direction() < 0) java.util.Collections.reverse(frames);

        boolean vertical = current.axis() == PanoramaAxis.VERTICAL;
        float along = vertical ? height : width;
        float crossLimit = vertical ? width : height;
        float frame = Math.min(crossLimit * 0.22f, 120f * density);
        float pad = 8f * density;
        int n = frames.size();
        float[] slot = new float[n];
        float total = 0f;
        for (int i = 0; i < n; i++) {
            android.graphics.Bitmap bitmap = frames.get(i);
            float aspect = bitmap.getWidth() / (float) Math.max(1, bitmap.getHeight());
            slot[i] = vertical ? frame / Math.max(0.2f, aspect) : frame * aspect;
            total += slot[i];
        }
        float gap = 3f * density;
        float natural = total + gap * Math.max(0, n - 1);
        float fit = Math.min(1f, (along * 0.92f) / Math.max(1f, natural));
        float span = natural * fit;
        float start = (vertical ? cy : cx) - span / 2f;
        float cross = vertical ? cx : height - frame / 2f - pad * 3f;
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
        float at = start;
        for (int i = 0; i < n; i++) {
            android.graphics.Bitmap frameBitmap = frames.get(i);
            float length = slot[i] * fit;
            android.graphics.RectF dest = vertical
                    ? new android.graphics.RectF(cx - frame / 2f, at, cx + frame / 2f, at + length)
                    : new android.graphics.RectF(at, cross - frame / 2f, at + length, cross + frame / 2f);
            drawFitted(canvas, frameBitmap, dest);
            at += length + gap * fit;
        }
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(strip, 8f * density, 8f * density, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Fills dest, cropping the longer side so the preview is not letterboxed. */
    private void drawCover(Canvas canvas, android.graphics.Bitmap bitmap,
                           android.graphics.RectF dest) {
        float scale = Math.max(dest.width() / Math.max(1, bitmap.getWidth()),
                dest.height() / Math.max(1, bitmap.getHeight()));
        float dw = bitmap.getWidth() * scale;
        float dh = bitmap.getHeight() * scale;
        canvas.save();
        canvas.clipRect(dest);
        canvas.drawBitmap(bitmap, null, new android.graphics.RectF(
                dest.centerX() - dw / 2f, dest.centerY() - dh / 2f,
                dest.centerX() + dw / 2f, dest.centerY() + dh / 2f), null);
        canvas.restore();
    }

    /** Fits the bitmap into dest without stretching it into a landscape slot. */
    private void drawFitted(Canvas canvas, android.graphics.Bitmap bitmap,
                            android.graphics.RectF dest) {
        float scale = Math.min(dest.width() / Math.max(1, bitmap.getWidth()),
                dest.height() / Math.max(1, bitmap.getHeight()));
        float dw = bitmap.getWidth() * scale;
        float dh = bitmap.getHeight() * scale;
        canvas.drawBitmap(bitmap, null, new android.graphics.RectF(
                dest.centerX() - dw / 2f, dest.centerY() - dh / 2f,
                dest.centerX() + dw / 2f, dest.centerY() + dh / 2f), null);
    }
}
