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
        int[] fit = fit(width, height, mRatioWidth, mRatioHeight);
        width = fit[0];
        height = fit[1];
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }

    /**
     * Fits the portrait-keyed ratio into the box; a wider-than-tall box (landscape layout)
     * uses the transposed ratio regardless of display rotation, so the image fills the box.
     */
    public static int[] fit(int width, int height, int ratioW, int ratioH) {
        if (width > height) {
            int t = ratioW;
            ratioW = ratioH;
            ratioH = t;
        }
        if (ratioW > 0 && ratioH > 0) {
            if ((long) width * ratioH > (long) height * ratioW) {
                width = (int) ((long) height * ratioW / ratioH);
            } else {
                height = (int) ((long) width * ratioH / ratioW);
            }
        }
        return new int[]{width, height};
    }
}
