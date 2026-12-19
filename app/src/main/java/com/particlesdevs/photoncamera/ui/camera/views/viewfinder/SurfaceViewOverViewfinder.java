package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.util.DisplayMetrics;
import com.particlesdevs.photoncamera.util.Log;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

public class SurfaceViewOverViewfinder extends View {

    private static final String TAG = "SurfaceViewOverViewfinder";
    private final float screenRatio;
    private final float roundRadiusPx;
    private final Paint whitePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(TextPaint.ANTI_ALIAS_FLAG);
    private final Paint rectPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    public boolean isCanvasDrawn = false;
    private RectF afRectToDraw = new RectF();
    private RectF aeRectToDraw = new RectF();
    private String debugText = null;

    public SurfaceViewOverViewfinder(Context context, AttributeSet attrs) {
        super(context, attrs);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenRatio = (float) Math.max(dm.heightPixels, dm.widthPixels) / Math.min(dm.heightPixels, dm.widthPixels);
        roundRadiusPx = getResources().getDimension(R.dimen.viewfinder_round_corner_radius);
        initPaints();
    }

    private void initPaints() {
        whitePaint.setColor(Color.WHITE);
        whitePaint.setStrokeWidth(1.5f);

        textPaint.setColor(Color.WHITE);
        textPaint.setTextSize(25);
        textPaint.setTextAlign(Paint.Align.LEFT);

        rectPaint.setStyle(Paint.Style.STROKE);
        rectPaint.setStrokeWidth(3);
        cropPaint.setStyle(Paint.Style.STROKE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        // PreferenceKeys is uninitialized in the layout editor, skip overlay drawing there.
        if (isInEditMode()) return;
        // Never clear this canvas: it is the window's, shared with the focus and
        // spot WB indicators drawn before this overlay (see the child order in
        // layout_main_viewfinder.xml), which a PorterDuff.CLEAR would erase.
        // The preview surface is corner-masked by the renderer so the blurred
        // backdrop shows through the cut corners; keep the grid inside the same
        // rounded rect so it cannot spill into those corners.
        if (PreferenceKeys.isRoundEdgeOn()) {
            path.reset();
            path.addRoundRect(new RectF(0, 0, getWidth(), getHeight()), roundRadiusPx, roundRadiusPx,
                    Path.Direction.CW);
            canvas.clipPath(path);
        }
        drawGrid(canvas);
        if (isCanvasDrawn && PreferenceKeys.isFullDebugOn()) {
            drawAFRect(canvas);
            drawAERect(canvas);
            drawAFDebugText(canvas);
        }
    }

    private void drawGrid(Canvas canvas) {
        switch (PreferenceKeys.getGridValue()) {
            case 1:
                draw3x3(canvas);
                break;
            case 2:
                draw4x4(canvas);
                break;
            case 3:
                drawGoldenRatio(canvas);
                break;
            case 4:
                drawSuperDiag(canvas);
                break;
            case 5:
                drawCrop(canvas, 0.5f, Color.WHITE);
                break;
            case 6:
                drawCrop(canvas, 0.25f, Color.CYAN);
                break;
            case 7:
                drawCrop(canvas, 0.5f, Color.WHITE);
                drawCrop(canvas, 0.25f, Color.CYAN);
                break;
            default:
                break;
        }
    }

    // The overlay matches the visible frame. A 1:1 crop from UHD 8K keeps
    // half of each axis for UHD 4K, or a quarter for 1080p, in either orientation.
    private void drawCrop(Canvas canvas, float fraction, int color) {
        float x = getWidth() * (1f - fraction) / 2f;
        float y = getHeight() * (1f - fraction) / 2f;
        float dp = getResources().getDisplayMetrics().density;
        cropPaint.setColor(Color.BLACK);
        cropPaint.setStrokeWidth(1.5f * dp);
        canvas.drawRect(x, y, getWidth() - x, getHeight() - y, cropPaint);
        cropPaint.setColor(color);
        cropPaint.setStrokeWidth(0.8f * dp);
        canvas.drawRect(x, y, getWidth() - x, getHeight() - y, cropPaint);
    }

    private void draw3x3(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        canvas.drawLine(w / 3f, 0, w / 3f, h, whitePaint);
        canvas.drawLine(2.f * w / 3f, 0, 2f * w / 3f, h, whitePaint);
        canvas.drawLine(0, h / 3f, w, h / 3f, whitePaint);
        canvas.drawLine(0, 2f * h / 3f, w, 2f * h / 3f, whitePaint);
    }

    private void draw4x4(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        canvas.drawLine(w / 4f, 0, w / 4f, h, whitePaint);
        canvas.drawLine(w / 2f, 0, w / 2f, h, whitePaint);
        canvas.drawLine(3 * w / 4f, 0, 3 * w / 4f, h, whitePaint);
        canvas.drawLine(0, h / 4f, w, h / 4f, whitePaint);
        canvas.drawLine(0, h / 2f, w, h / 2f, whitePaint);
        canvas.drawLine(0, 3 * h / 4f, w, 3 * h / 4f, whitePaint);
    }

    private void drawGoldenRatio(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        float gr = (float) goldenRatio(1, 1);
        canvas.drawLine(w / (1 + gr), 0, w / (1 + gr), h, whitePaint);
        canvas.drawLine(gr * w / (1 + gr), 0, gr * w / (1 + gr), h, whitePaint);
        canvas.drawLine(0, h / (1 + gr), w, h / (1 + gr), whitePaint);
        canvas.drawLine(0, gr * h / (1 + gr), w, gr * h / (1 + gr), whitePaint);
    }

    private void drawSuperDiag(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        //float gr = (float) goldenRatio(1, 1);
        canvas.drawLine(0, 0, w, h, whitePaint);
        canvas.drawLine(w/3.f, h/3.f, w, 0, whitePaint);
        canvas.drawLine(2.f*w/3.f, 2.f*h/3.f, 0, h, whitePaint);
    }

    private double goldenRatio(double a, double b) {
        double e = 0.00001;
        if (Math.abs((b / a) - ((a + b) / b)) < e) {
            return ((a + b) / b);
        } else {
            return goldenRatio(b, a + b);
        }
    }

    public void setAFRect(RectF rect) {
        this.afRectToDraw = rect;
    }

    public void setAERect(RectF rect) {
        this.aeRectToDraw = rect;
    }

    public void setDebugText(String debugText) {
        this.debugText = debugText;
    }

    public void refresh() {
        isCanvasDrawn = true;
        postInvalidate();
    }

    public void clear() {
        afRectToDraw = null;
        aeRectToDraw = null;
        debugText = null;
        isCanvasDrawn = false;
        postInvalidate();
    }

    private void drawAFDebugText(Canvas canvas) {
        if (PreferenceKeys.isFullDebugOn()) {
            if (debugText != null) {
                int y = 180;
                if (screenRatio > 16 / 9f) y = 50;
                for (String line : debugText.split("\n")) {
                    if (line.contains("AF_RECT")) {
                        textPaint.setColor(Color.GREEN);
                    } else if (line.contains("AE_RECT")) {
                        textPaint.setColor(Color.YELLOW);
                    } else {
                        textPaint.setColor(Color.WHITE);
                    }
                    canvas.drawText(line, 50, y, textPaint);
                    y += textPaint.descent() - textPaint.ascent();
                }
            }
        }
    }

    private void drawAFRect(Canvas canvas) {
        if (PreferenceKeys.isFullDebugOn()) {
            if (afRectToDraw != null && !afRectToDraw.isEmpty()) {
                rectPaint.setColor(Color.GREEN);
                canvas.drawRect(afRectToDraw, rectPaint);
            }
        }
    }

    private void drawAERect(Canvas canvas) {
        if (PreferenceKeys.isFullDebugOn()) {
            if (aeRectToDraw != null && !aeRectToDraw.isEmpty()) {
                rectPaint.setColor(Color.YELLOW);
                canvas.drawRect(aeRectToDraw, rectPaint);
            }
        }
    }
}
