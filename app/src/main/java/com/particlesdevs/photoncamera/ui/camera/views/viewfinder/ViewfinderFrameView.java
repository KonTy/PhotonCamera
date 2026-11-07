package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.util.AttributeSet;
import androidx.constraintlayout.widget.ConstraintLayout;

/**
 * The complete, aspect-fitted image and its HUD inside the stable outer viewport.
 */
public class ViewfinderFrameView extends ConstraintLayout {
    private int mRatioWidth = 3;
    private int mRatioHeight = 4;

    public ViewfinderFrameView(Context context) {
        this(context, null);
    }

    public ViewfinderFrameView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /**
     * Camera dimensions supply an aspect, not permission to resize the viewport.
     */
    public void setAspectRatio(int width, int height) {
        if (width < 0 || height < 0) {
            throw new IllegalArgumentException("Size cannot be negative.");
        }
        if (mRatioWidth == width && mRatioHeight == height) return;
        mRatioWidth = width;
        mRatioHeight = height;
        requestLayout();
    }

    public int getRatioWidth() {
        return mRatioWidth;
    }

    public int getRatioHeight() {
        return mRatioHeight;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = MeasureSpec.getSize(heightMeasureSpec);
        android.view.Display display = getDisplay();
        int rotation = display == null
                ? (getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                ? android.view.Surface.ROTATION_90 : android.view.Surface.ROTATION_0) : display.getRotation();
        boolean sideways = rotation == android.view.Surface.ROTATION_90 || rotation == android.view.Surface.ROTATION_270;
        int ratioWidth = sideways ? mRatioHeight : mRatioWidth;
        int ratioHeight = sideways ? mRatioWidth : mRatioHeight;
        if (ratioWidth > 0 && ratioHeight > 0) {
            if ((long) width * ratioHeight > (long) height * ratioWidth) {
                width = (int) ((long) height * ratioWidth / ratioHeight);
            } else {
                height = (int) ((long) width * ratioHeight / ratioWidth);
            }
        }
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
