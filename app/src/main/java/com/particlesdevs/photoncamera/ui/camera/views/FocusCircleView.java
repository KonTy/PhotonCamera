package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.hardware.camera2.CameraMetadata;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.R;

import java.util.function.Function;

/**
 * Created by Vibhor on 11/01/2021
 */
public class FocusCircleView extends View {
    private static final int[] STATE_FOCUSED_LOCKED = {R.attr.focused_locked};
    private static final int[] STATE_UNFOCUSED_LOCKED = {R.attr.unfocused_locked};
    private static final int TRACK_LOCKED = 0xFFFFD600;
    private static final android.graphics.DashPathEffect ACQUIRING_DASH =
            new android.graphics.DashPathEffect(new float[]{18f, 12f}, 0f);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ColorStateList colorStateList;
    private boolean focused_locked;
    private boolean unfocused_locked;

    public FocusCircleView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        TypedArray a = context.getTheme().obtainStyledAttributes(
                attrs,
                R.styleable.FocusCircleView,
                0, 0
        );
        colorStateList = a.getColorStateList(R.styleable.FocusCircleView_android_color);
        float thickness = a.getDimension(R.styleable.FocusCircleView_android_thickness, 2.5f);
        if (colorStateList == null)
            colorStateList = ColorStateList.valueOf(Color.WHITE);
        a.recycle();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(thickness);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        boolean locked = focused_locked;
        paint.setColor(locked ? TRACK_LOCKED : getPaintColor());
        paint.setPathEffect(locked || unfocused_locked ? null : ACQUIRING_DASH);
        float half = getWidth() / 2.5f, cx = getWidth() / 2f, cy = getHeight() / 2f;
        canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, half / 5f, half / 5f, paint);
    }

    private int getPaintColor() {
        Function<int[], Integer> color = mode -> colorStateList.getColorForState(STATE_FOCUSED_LOCKED, colorStateList.getDefaultColor());
        if (focused_locked)
            return color.apply(STATE_FOCUSED_LOCKED);
        if (unfocused_locked)
            return color.apply(STATE_UNFOCUSED_LOCKED);
        return colorStateList.getDefaultColor();
    }

    public void setAfState(int afState) {
        focused_locked = afState == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED
                || afState == CameraMetadata.CONTROL_AF_STATE_PASSIVE_FOCUSED;
        unfocused_locked = afState == CameraMetadata.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                || afState == CameraMetadata.CONTROL_AF_STATE_PASSIVE_UNFOCUSED;
        invalidate();
    }
}
