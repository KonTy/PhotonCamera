package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

/** Sony-style face overlay: opaque corner brackets per face, plus a green square when an eye is locked. No allocation per frame. */
public class FaceBoxView extends View {
    public static final int MAX = 4;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] faces = new float[MAX * 4];
    private final float[] eye = new float[3];
    private final int[] origin = new int[2];
    private int count;
    private boolean hasEye;

    public FaceBoxView(Context c, AttributeSet a) {
        super(c, a);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.SQUARE);
        paint.setStrokeWidth(3f * c.getResources().getDisplayMetrics().density);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        setClickable(false);
    }

    /** Rects in window coordinates, index 0 is the primary face. eyeBox is {cx, cy, half} or null. UI thread only. */
    public void update(int n, float[] windowRects, float[] eyeBox) {
        if (n <= 0 || windowRects == null) {
            if (count == 0) return;
            count = 0; hasEye = false;
            setVisibility(GONE);
            return;
        }
        getLocationInWindow(origin);
        count = Math.min(n, MAX);
        for (int i = 0; i < count; i++) {
            faces[i * 4] = windowRects[i * 4] - origin[0];
            faces[i * 4 + 1] = windowRects[i * 4 + 1] - origin[1];
            faces[i * 4 + 2] = windowRects[i * 4 + 2] - origin[0];
            faces[i * 4 + 3] = windowRects[i * 4 + 3] - origin[1];
        }
        hasEye = eyeBox != null;
        if (hasEye) { eye[0] = eyeBox[0] - origin[0]; eye[1] = eyeBox[1] - origin[1]; eye[2] = eyeBox[2]; }
        if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        for (int i = 0; i < count; i++) {
            paint.setColor(i == 0 ? 0xFFFFFFFF : 0xFFBDBDBD);
            corners(canvas, faces[i * 4], faces[i * 4 + 1], faces[i * 4 + 2], faces[i * 4 + 3]);
        }
        if (hasEye) {
            paint.setColor(0xFF00E676);
            canvas.drawRect(eye[0] - eye[2], eye[1] - eye[2], eye[0] + eye[2], eye[1] + eye[2], paint);
        }
    }

    private void corners(Canvas c, float l, float t, float r, float b) {
        float k = Math.min(r - l, b - t) / 4f;
        c.drawLine(l, t, l + k, t, paint); c.drawLine(l, t, l, t + k, paint);
        c.drawLine(r, t, r - k, t, paint); c.drawLine(r, t, r, t + k, paint);
        c.drawLine(l, b, l + k, b, paint); c.drawLine(l, b, l, b - k, paint);
        c.drawLine(r, b, r - k, b, paint); c.drawLine(r, b, r, b - k, paint);
    }
}
