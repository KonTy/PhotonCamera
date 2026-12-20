package com.particlesdevs.photoncamera.gallery.views;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.util.AttributeSet;
import com.particlesdevs.photoncamera.util.Log;
import android.view.View;

import com.particlesdevs.photoncamera.processing.opengl.GLImage;
import com.particlesdevs.photoncamera.processing.opengl.scripts.GLHistogram;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class Histogram extends View {
    private final Paint wallPaint;
    private final PorterDuffXfermode porterDuffXfermode = new PorterDuffXfermode(PorterDuff.Mode.ADD);
    private HistogramLoadingListener sHistogramLoadingListener;
    private HistogramModel histogramModel;
    private final Path wallPath = new Path();
    GLHistogram glHistogram;
    ExecutorService histogramExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "HistogramThread");
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    float reinhard_extended(float v, float max_white){
        float numerator = v * (1.0f + (v / (max_white * max_white)));
        return numerator / (1.0f + v);
    }

    public Histogram(Context context, AttributeSet attributeSet) {
        super(context, attributeSet);
        wallPaint = new Paint();
        histogramExecutor.execute(() -> {
            glHistogram = new GLHistogram(256);
        });
    }
    public void analyzeAsync(Bitmap bitmap, java.util.function.Consumer<HistogramModel> onResult) {
        if (histogramExecutor.isShutdown() || bitmap == null || bitmap.isRecycled()) {
            if (onResult != null) onResult.accept(null);
            return;
        }
        histogramExecutor.execute(() -> {
            HistogramModel result = null;
            GLImage glImage = null;
            try {
                if (glHistogram == null) glHistogram = new GLHistogram(256);
                glImage = new GLImage(bitmap);
                glHistogram.Ac = false;
                int[][] colors = glHistogram.Compute(glImage);
                int size = 256;
                for (int i = 0; i < size; i++) {
                    colors[0][i] = (int) Math.sqrt(colors[0][i]);
                    colors[1][i] = (int) Math.sqrt(colors[1][i]);
                    colors[2][i] = (int) Math.sqrt(colors[2][i]);
                }
                int maxY = 0;
                for (int i = 1; i < size - 1; i++) {
                    int m = Math.max(colors[0][i], Math.max(colors[1][i], colors[2][i]));
                    maxY = Math.max(maxY, m);
                }
                int m0 = Math.max(colors[0][0], Math.max(colors[1][0], colors[2][0]));
                int ms = Math.max(colors[0][size - 1], Math.max(colors[1][size - 1], colors[2][size - 1]));
                if (maxY < Math.max(m0, ms)) maxY = (maxY + Math.max(m0, ms)) / 2;
                result = new HistogramModel(size, colors, Math.max(1, maxY));
            } catch (Throwable t) {
                Log.w("Histogram", "Histogram compute failed: " + t.getMessage());
            } finally {
                if (glImage != null) {
                    try { glImage.close(); } catch (Throwable ignored) {}
                }
                if (onResult != null) onResult.accept(result);
            }
        });
    }

    public void release() {
        if (histogramExecutor.isShutdown()) return;
        histogramExecutor.execute(() -> {
            if (glHistogram != null) {
                try { glHistogram.close(); } catch (Throwable ignored) {}
                glHistogram = null;
            }
        });
        histogramExecutor.shutdown();
    }

    public void setHistogramLoadingListener(HistogramLoadingListener histogramLoadingListener) {
        this.sHistogramLoadingListener = histogramLoadingListener;
    }

    public void setHistogramModel(HistogramModel histogramModel) {
        this.histogramModel = histogramModel;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        //super.onDraw(canvas);
        int width = getWidth();
        int height = getHeight();

        wallPaint.setAntiAlias(true);
        wallPaint.setStyle(Paint.Style.STROKE);
        wallPaint.setARGB(100, 255, 255, 255);
        canvas.drawRect(0, 0, width, height, wallPaint);
        canvas.drawLine(width / 3.f, 0, width / 3.f, height, wallPaint);
        canvas.drawLine(2.f * width / 3.f, 0, 2.f * width / 3.f, height, wallPaint);

        if (histogramModel == null) {
            if (sHistogramLoadingListener != null) {
                sHistogramLoadingListener.isLoading(false);
            }
            return;
        }
        if (sHistogramLoadingListener != null) {
            sHistogramLoadingListener.isLoading(true);
        }

        float xInterval = ((float) getWidth() / ((float) histogramModel.getSize() + 1));
        for (int i = 0; i < 3; i++) {
            if (i == 0) {
                //wallpaint.setColor(0xFF0700);
                wallPaint.setARGB(0xFF, 0xFF, 0x07, 0x00);
            } else if (i == 1) {
                //wallpaint.setColor(0x1924B1);
                wallPaint.setARGB(0xFF, 0x00, 0xC9, 0x0D);
            } else {
                //wallpaint.setColor(0x00C90D);
                wallPaint.setARGB(0xFF, 0x19, 0x24, 0xB1);
            }
            wallPaint.setXfermode(porterDuffXfermode);
            wallPaint.setStyle(Paint.Style.FILL);
            wallPath.reset();
            wallPath.moveTo(0, height);
            for (int j = 0; j < histogramModel.getSize(); j++) {
                float value = (((float) histogramModel.getColorsMap()[i][j]) * ((float) (height) / histogramModel.getMaxY()));
                wallPath.lineTo(j * xInterval, height - value);
            }
            wallPath.lineTo(histogramModel.getSize() * xInterval, height);
            //wallPath.lineTo(histogramModel.getSize() * offset, height);
            canvas.drawPath(wallPath, wallPaint);
        }
        if (sHistogramLoadingListener != null) {
            sHistogramLoadingListener.isLoading(false);
        }
    }

    public interface HistogramLoadingListener {
        void isLoading(boolean loading);
    }

    /**
     * Simple data class that stores the data required to draw histogram
     */
    public static class HistogramModel {
        private final int size;
        private final int maxY;
        private final int[][] colorsMap;

        public HistogramModel(int size, int[][] colorsMap, int maxY) {
            this.size = size;
            this.maxY = maxY;
            this.colorsMap = colorsMap;
        }

        public int getSize() {
            return size;
        }

        public int getMaxY() {
            return maxY;
        }

        public int[][] getColorsMap() {
            return colorsMap;
        }

    }
}
