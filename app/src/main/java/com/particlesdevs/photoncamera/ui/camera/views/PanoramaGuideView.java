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
 * Small live panorama window. The viewfinder underneath is never covered or turned.
 * Captured frames are upright JPEGs. The live copy is the screen as the user already
 * sees it, so it is drawn back into that orientation.
 */
public class PanoramaGuideView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private PanoramaGuideState state;
    private java.util.List<android.graphics.Bitmap> thumbs = java.util.Collections.emptyList();
    private android.graphics.Bitmap liveFrame;
    private final android.graphics.RectF strip = new android.graphics.RectF();
    private int uiRotation;

    /** Captured frames, oldest first. Upright pixels. */
    public void setThumbnails(java.util.List<android.graphics.Bitmap> next) {
        thumbs = next == null ? java.util.Collections.emptyList() : next;
        invalidate();
    }

    /** Current viewfinder pixels, already oriented as they appear on screen. */
    public void setLiveFrame(@Nullable android.graphics.Bitmap frame) {
        liveFrame = frame;
        invalidate();
    }

    public PanoramaGuideView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        paint.setStrokeCap(Paint.Cap.ROUND);
        setWillNotDraw(false);
    }

    /** Same turn the controls use. The view itself stays put so the viewfinder is left alone. */
    public void setUiRotation(int degrees) {
        uiRotation = degrees;
        if (getRotation() != 0f || getScaleX() != 1f || getScaleY() != 1f) {
            setRotation(0f);
            setScaleX(1f);
            setScaleY(1f);
        }
        invalidate();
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
        if (width <= 0 || height <= 0) return;
        canvas.save();
        canvas.rotate(uiRotation, width / 2f, height / 2f);
        try {
            boolean turned = Math.floorMod(uiRotation, 180) == 90;
            drawStrip(canvas, current, density,
                    turned ? height : width, turned ? width : height,
                    width / 2f, height / 2f);
            drawTarget(canvas, current, density, turned ? height : width, turned ? width : height,
                    width / 2f, height / 2f);
        } finally {
            canvas.restore();
        }
    }

    private final android.graphics.Paint targetPaint =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    /**
     * Open Camera style aim: a ring at the centre and a dot for the next frame's target. The dot
     * slides toward the ring as the phone turns; the frame is taken when it sits in the ring and
     * the phone is still.
     */
    private void drawTarget(Canvas canvas, PanoramaGuideState current, float density,
                            float userW, float userH, float cx, float cy) {
        if (current.axis() == null) return;
        float ring = 16f * density;
        float reach = Math.min(userW, userH) * 0.32f;
        float along = (float) current.dotPosition() * reach;
        boolean vertical = current.axis() == PanoramaAxis.VERTICAL;
        float dx = vertical ? 0f : along, dy = vertical ? -along : 0f;
        targetPaint.setStyle(android.graphics.Paint.Style.STROKE);
        targetPaint.setStrokeWidth(2.5f * density);
        targetPaint.setColor(0xFFFFFFFF);
        canvas.drawCircle(cx, cy, ring, targetPaint);
        targetPaint.setStyle(android.graphics.Paint.Style.FILL);
        targetPaint.setColor(current.aligned() ? 0xFF4CD964 : 0xFFFFCC00);
        canvas.drawCircle(cx + dx, cy + dy, ring * 0.55f, targetPaint);
    }

    /** A short strip along the user's horizontal. Nothing else is painted. */
    private void drawStrip(Canvas canvas, PanoramaGuideState current, float density,
                           float userW, float userH, float cx, float cy) {
        java.util.ArrayList<android.graphics.Bitmap> captured = new java.util.ArrayList<>();
        for (android.graphics.Bitmap thumb : thumbs) {
            if (thumb != null && !thumb.isRecycled()) captured.add(thumb);
        }
        boolean hasLive = liveFrame != null && !liveFrame.isRecycled();
        if (captured.isEmpty() && !hasLive) return;
        if (current.direction() < 0) java.util.Collections.reverse(captured);

        boolean vertical = current.axis() == PanoramaAxis.VERTICAL;
        boolean growBack = current.direction() < 0;
        float aspect = uprightAspect(captured.isEmpty() ? liveFrame : captured.get(0),
                captured.isEmpty());
        float frame = Math.min(Math.min(userW, userH) * 0.28f, 150f * density);
        float slotCross = vertical ? frame * aspect : frame;
        float slotAlong = vertical ? frame : frame * aspect;
        float step = slotAlong * 0.14f;
        float slide = hasLive ? (float) Math.max(0d, Math.min(1.15d, 1d - current.targetOffset())) : 0f;
        float capturedSpan = captured.isEmpty() ? 0f : slotAlong + step * (captured.size() - 1);
        float span = Math.max(slotAlong, capturedSpan) + (hasLive ? slide * step : 0f);
        float fit = Math.min(1f, ((vertical ? userH : userW) * 0.92f) / Math.max(1f, span));
        slotAlong *= fit;
        slotCross *= fit;
        step *= fit;
        span *= fit;
        float start = (vertical ? cy : cx) - span / 2f;
        float crossCenter = vertical
                ? cx + userW / 2f - slotCross / 2f - 18f * density
                : cy + userH / 2f - slotCross / 2f - 18f * density;
        float capturedStart = growBack ? start + (hasLive ? slide * step : 0f) : start;
        float pad = 6f * density;
        if (vertical) {
            strip.set(crossCenter - slotCross / 2f - pad, start - pad,
                    crossCenter + slotCross / 2f + pad, start + span + pad);
        } else {
            strip.set(start - pad, crossCenter - slotCross / 2f - pad,
                    start + span + pad, crossCenter + slotCross / 2f + pad);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xCC000000);
        canvas.drawRoundRect(strip, 8f * density, 8f * density, paint);
        canvas.save();
        canvas.clipRect(strip);
        float at = capturedStart;
        for (int i = 0; i < captured.size(); i++) {
            android.graphics.RectF dest = slot(vertical, at, slotAlong, slotCross, crossCenter);
            // Show the same centre-strip progression as the dense composition.
            float low = i == 0 ? 0 : (slotAlong - step) / 2;
            float high = i == captured.size()-1 ? slotAlong : (slotAlong + step) / 2;
            canvas.save();
            if (vertical) canvas.clipRect(dest.left, dest.bottom-high, dest.right, dest.bottom-low);
            else canvas.clipRect(dest.left+low, dest.top, dest.left+high, dest.bottom);
            drawSlot(canvas, captured.get(i), dest, false);
            canvas.restore();
            at += step;
        }
        if (hasLive) {
            float liveAt = growBack ? start
                    : captured.isEmpty() ? start : capturedStart + step * (captured.size() - 1) + slide * step;
            android.graphics.RectF dest = slot(vertical, liveAt, slotAlong, slotCross, crossCenter);
            drawSlot(canvas, liveFrame, dest, true);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f * density);
            paint.setColor(0xFFFFFFFF);
            canvas.drawRect(dest, paint);
        }
        canvas.restore();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f * density);
        paint.setColor(0xFFFFFFFF);
        canvas.drawRoundRect(strip, 8f * density, 8f * density, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private android.graphics.RectF slot(boolean vertical, float at, float along, float cross,
                                        float crossCenter) {
        return vertical
                ? new android.graphics.RectF(crossCenter - cross / 2f, at,
                crossCenter + cross / 2f, at + along)
                : new android.graphics.RectF(at, crossCenter - cross / 2f,
                at + along, crossCenter + cross / 2f);
    }

    /** width/height once the bitmap is upright for the hold. */
    private float uprightAspect(android.graphics.Bitmap bitmap, boolean screenPixels) {
        float aspect = bitmap.getWidth() / (float) Math.max(1, bitmap.getHeight());
        if (screenPixels && Math.floorMod(uiRotation, 180) == 90) aspect = 1f / aspect;
        return Math.max(0.2f, aspect);
    }

    /**
     * @param screenPixels true when the bitmap is already what the screen shows. The canvas is
     *                     turned to the hold, so that copy is turned back or it lands sideways.
     */
    private void drawSlot(Canvas canvas, android.graphics.Bitmap bitmap,
                          android.graphics.RectF dest, boolean screenPixels) {
        canvas.save();
        canvas.clipRect(dest);
        android.graphics.RectF local = dest;
        if (screenPixels && uiRotation % 360 != 0) {
            canvas.rotate(-uiRotation, dest.centerX(), dest.centerY());
            if (Math.floorMod(uiRotation, 180) == 90) {
                float hx = dest.height() / 2f;
                float hy = dest.width() / 2f;
                local = new android.graphics.RectF(
                        dest.centerX() - hx, dest.centerY() - hy,
                        dest.centerX() + hx, dest.centerY() + hy);
            }
        }
        drawCover(canvas, bitmap, local);
        canvas.restore();
    }

    private void drawCover(Canvas canvas, android.graphics.Bitmap bitmap,
                           android.graphics.RectF dest) {
        float scale = Math.max(dest.width() / Math.max(1, bitmap.getWidth()),
                dest.height() / Math.max(1, bitmap.getHeight()));
        float dw = bitmap.getWidth() * scale;
        float dh = bitmap.getHeight() * scale;
        canvas.drawBitmap(bitmap, null, new android.graphics.RectF(
                dest.centerX() - dw / 2f, dest.centerY() - dh / 2f,
                dest.centerX() + dw / 2f, dest.centerY() + dh / 2f), null);
    }
}
