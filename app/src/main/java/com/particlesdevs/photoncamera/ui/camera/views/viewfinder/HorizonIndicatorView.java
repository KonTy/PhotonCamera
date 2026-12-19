package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import static java.lang.Math.abs;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.Surface;
import android.view.View;
import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.Gyro;

import java.util.Locale;

/**
 * A custom view that draws a rotating horizon line and orientation-aware target marks.
 * The orientation is now passed in from the outside to ensure it's always up-to-date.
 */
public class HorizonIndicatorView extends View {

    private final Paint linePaint;
    private final Paint reticlePaint;
    private final Paint targetPaint;
    private float rollAngle = 0f;
    private float pitchAngle = 0f;
    private float yawAngle = 0f;
    private int currentDisplayRotation = Surface.ROTATION_0;
    private final int LINE_LENGTH_PX = 400;
    private boolean isViewfinderMagnified = false;
    int offset = 350; // so that the focus loupe is not too close to the virtual horizon

    private final Paint debugTextPaintYellow;
    private final Paint debugTextPaintRed;
    private final Paint debugTextPaintGreen;
    private Gyro gyro;

    private boolean isVisible = true;

    public HorizonIndicatorView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        linePaint = new Paint();
        linePaint.setColor(Color.YELLOW);
        linePaint.setStrokeWidth(5f);
        linePaint.setAntiAlias(true);

        reticlePaint = new Paint();
        reticlePaint.setColor(Color.YELLOW);
        reticlePaint.setStrokeWidth(5f);
        reticlePaint.setAntiAlias(true);
        reticlePaint.setAlpha(150);

        targetPaint = new Paint();
        targetPaint.setColor(Color.MAGENTA);
        targetPaint.setStrokeWidth(5f);
        targetPaint.setAntiAlias(true);

        debugTextPaintYellow = new Paint();
        debugTextPaintYellow.setColor(Color.YELLOW);
        debugTextPaintYellow.setTextSize(40f);
        debugTextPaintYellow.setTextAlign(Paint.Align.CENTER);
        debugTextPaintYellow.setAntiAlias(true);
        debugTextPaintYellow.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        debugTextPaintGreen = new Paint();
        debugTextPaintGreen.setColor(Color.GREEN);
        debugTextPaintGreen.setTextSize(40f);
        debugTextPaintGreen.setTextAlign(Paint.Align.CENTER);
        debugTextPaintGreen.setAntiAlias(true);
        debugTextPaintGreen.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));

        debugTextPaintRed = new Paint();
        debugTextPaintRed.setColor(Color.MAGENTA);
        debugTextPaintRed.setTextSize(40f);
        debugTextPaintRed.setTextAlign(Paint.Align.CENTER);
        debugTextPaintRed.setAntiAlias(true);
        debugTextPaintRed.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    }

    /**
     * Updates the angles for the horizon line from the sensor data.
     */
    public void updateAngles(float roll, float pitch, float yaw) {
        this.rollAngle = roll;
        this.pitchAngle = pitch;
        this.yawAngle = yaw;
        invalidate();
    }

    public void setGyro(Gyro gyro) {
        this.gyro = gyro;
    }

    public void setVisible(boolean visible) {
        this.isVisible = visible;
        invalidate();
    }

    public void updateFromGyro() {
        if (gyro != null) {
            updateAngles(gyro.getRoll(), gyro.getPitch(), gyro.getYaw());
            invalidate();
        }
    }

    /**
     * Updates the current display orientation from the outside.
     * @param rotation The display rotation value (e.g., Surface.ROTATION_90).
     */
    public void updateDisplayRotation(int rotation) {
        if (this.currentDisplayRotation != rotation) {
            this.currentDisplayRotation = rotation;
            invalidate();
        }
    }

    /**
     * Updates the state of the viewfinder magnifier.
     * @param isMagnified True if the viewfinder is currently magnified.
     */
    public void setViewfinderMagnified(boolean isMagnified) {
        if (this.isViewfinderMagnified != isMagnified) {
            this.isViewfinderMagnified = isMagnified;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (isVisible) {
            updateFromGyro();
            int centerX = getWidth() / 2;
            int centerY = getHeight() / 2;
        /*if (isViewfinderMagnified && PhotonCamera.getSettings().useAlternateLoupe) {
            centerY -= offset;
        }*/
            float lineHalf = Math.min(LINE_LENGTH_PX / 2f, getWidth() * .4f);
            float pitchDist = Math.min(2 * abs(pitchAngle), getHeight() * .45f);

            // rotating part
            canvas.save();
            float displayRoll = (currentDisplayRotation * 90f - rollAngle + 540f) % 360f - 180f;
            canvas.rotate(displayRoll, centerX, centerY);
            canvas.drawLine(centerX - lineHalf, centerY, centerX + lineHalf, centerY, linePaint);
            canvas.drawLine(centerX - lineHalf / 2, centerY + pitchDist, centerX + lineHalf / 2, centerY + pitchDist, targetPaint);
            canvas.drawLine(centerX - lineHalf / 2, centerY - pitchDist, centerX + lineHalf / 2, centerY - pitchDist, targetPaint);
            canvas.restore();

            float markerOuter = Math.min(220f, getWidth() * .48f);
            float markerInner = Math.min(180f, getWidth() * .4f);
            canvas.drawLine(centerX - markerOuter, centerY, centerX - markerInner, centerY, targetPaint);
            canvas.drawLine(centerX + markerInner, centerY, centerX + markerOuter, centerY, targetPaint);
        /*if (PhotonCamera.getSettings().useVirtualHorizonText) {
            String formattedPitch = String.format(Locale.US, "%.2f°", pitchAngle);
            String formattedRoll = String.format(Locale.US, "%.2f°", rollAngle);
            String formattedYaw = String.format(Locale.US, "%.2f°", yawAngle);
            canvas.drawText(formattedPitch, centerX - lineHalf - 150, centerY + 35, debugTextPaintRed);
            canvas.drawText(formattedRoll, centerX - lineHalf - 150, centerY - 35, debugTextPaintYellow);
            //canvas.drawText(formattedYaw, centerX - lineHalf - 180, centerY - 70, debugTextPaintGreen);
        }*/
            canvas.drawLine(centerX - 20, centerY, centerX + 20, centerY, reticlePaint);
            canvas.drawLine(centerX, centerY - 20, centerX, centerY + 20, reticlePaint);
        }
    }
}
