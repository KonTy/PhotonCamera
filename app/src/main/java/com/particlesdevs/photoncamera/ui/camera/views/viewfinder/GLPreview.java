package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.SurfaceTexture;
import android.opengl.GLSurfaceView;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.SurfaceHolder;
import android.view.TextureView;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.util.Log;

public class GLPreview extends GLSurfaceView {
    private final com.particlesdevs.photoncamera.util.CameraStartupTiming startupTiming =
            new com.particlesdevs.photoncamera.util.CameraStartupTiming();

    public com.particlesdevs.photoncamera.util.CameraStartupTiming getStartupTiming() {
        return startupTiming;
    }

    MainRenderer mRenderer;
    private volatile com.particlesdevs.photoncamera.processing.eis.EisPreview eisPreview;

    public synchronized void configureEis(android.hardware.camera2.CameraCharacteristics camera, boolean horizon) {
        if (eisPreview != null && eisPreview.matches(camera, horizon)) return;
        if (eisPreview != null) eisPreview.stop();
        eisPreview = null;
        if (camera != null) eisPreview = com.particlesdevs.photoncamera.processing.eis.EisPreview
                .start(getContext(), camera, horizon);
    }

    public void eisMidpoint(long ns) {
        var preview = eisPreview;
        if (preview != null) preview.midpointNs = ns;
    }

    void stabilize(long timestamp, float[] transform) {
        var preview = eisPreview;
        if (preview != null) preview.apply(timestamp, transform);
    }
    public Point cameraSize;
    private TextureView.SurfaceTextureListener surfaceTextureListener;
    private Handler handler;
    private boolean isPlaceholder;
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint placeholderFramePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // True while the surface exists and the renderer owns a SurfaceTexture for
    // it. Mirrors TextureView#isAvailable() so the camera stack can tell whether
    // the preview consumer is ready without waiting for one-shot callbacks.
    // Resizing/repositioning the view recreates the GL surface, so the flag is
    // re-armed from every surface callback, not just from the renderer's
    // onSurfaceCreated (which only runs when the EGL context itself is new).
    private volatile boolean surfaceAlive = false;

    public GLPreview(Context context) {
        super(context);
        init();
    }

    public GLPreview(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        // In the layout editor there is no EGL context and the PhotonCamera singleton
        // is never created, so skip GL/OpenGL setup and render a static placeholder.
        if (isInEditMode()) {
            isPlaceholder = true;
            setBackgroundColor(Color.rgb(24, 24, 24));
            return;
        }
        handler = new Handler(Looper.getMainLooper());
        mRenderer = new MainRenderer(this);

        setEGLContextClientVersion(2);
        setRenderer(mRenderer);
        setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
    }

    @Override
    public void draw(Canvas canvas) {
        if (isPlaceholder) {
            drawPlaceholder(canvas);
            return;
        }
        super.draw(canvas);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (isPlaceholder) {
            drawPlaceholder(canvas);
            return;
        }
        super.onDraw(canvas);
    }

    private void drawPlaceholder(Canvas canvas) {
        int w = canvas.getWidth();
        int h = canvas.getHeight();
        placeholderPaint.setColor(Color.rgb(24, 24, 24));
        canvas.drawRect(0, 0, w, h, placeholderPaint);
        // A framed rectangle standing in for the camera viewfinder.
        placeholderFramePaint.setColor(Color.rgb(58, 58, 58));
        placeholderFramePaint.setStyle(Paint.Style.STROKE);
        placeholderFramePaint.setStrokeWidth(Math.max(2f, h / 150f));
        canvas.drawRect(0, 0, w, h, placeholderFramePaint);
        canvas.drawRect(0, 0, w * 3f / 4f, h * 3f / 4f, placeholderFramePaint);
    }

    public void fireOnSurfaceTextureAvailable(SurfaceTexture surfaceTexture, int w, int h) {
        // The renderer only calls this right after creating a fresh SurfaceTexture
        // for the current GL surface, so from this point on the preview consumer
        // exists and the camera can be opened against it.
        surfaceAlive = true;
        startupTiming.mark(com.particlesdevs.photoncamera.util.CameraStartupTiming.TEXTURE_AVAILABLE);
        handler.post(() -> {
            if (surfaceTextureListener != null)
                surfaceTextureListener.onSurfaceTextureAvailable(surfaceTexture, w, h);
        });
    }

    public void fireOnSurfaceTextureDestroyed(SurfaceTexture surfaceTexture) {
        handler.post(() -> {
            if (surfaceTextureListener != null)
                surfaceTextureListener.onSurfaceTextureDestroyed(surfaceTexture);
        });
    }

    public void surfaceCreated(SurfaceHolder holder) {
        surfaceAlive = true;
        super.surfaceCreated(holder);
    }

    public void surfaceDestroyed(SurfaceHolder holder) {
        // The system tore the GL surface down (activity stopped, app sent to
        // background, or the view was resized off the window); the old
        // SurfaceTexture can no longer receive frames.
        surfaceAlive = false;
        super.surfaceDestroyed(holder);
    }

    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        // A surviving surface after a resize: the renderer's texture is still
        // valid, so the preview consumer is available again even though
        // Renderer.onSurfaceCreated may not fire for this EGL context.
        surfaceAlive = true;
        super.surfaceChanged(holder, format, w, h);
        handler.post(() -> {
            if (surfaceTextureListener != null)
                surfaceTextureListener.onSurfaceTextureSizeChanged(getSurfaceTexture(), w, h);
        });
    }

    @Override
    public void onResume() {
        super.onResume();

        // mRenderer.onResume();
    }

    @Override
    public void onPause() {
        configureEis(null, false);
        fireOnSurfaceTextureDestroyed(getSurfaceTexture());
        retireLivePreview();
        queueEvent(() -> {
            if (mRenderer != null) mRenderer.releaseConsumers();
        });
        // mRenderer.onPause();
        super.onPause();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
    }

    // The preview surface's size is owned by ViewfinderEdgeBlurController: it is
    // the viewfinder frame by default, or the whole layout when the edge-blur
    // option is on. Its measurement therefore follows the layout params, and the
    // aspect-ratio logic lives in ViewfinderFrameView.

    public SurfaceTexture getSurfaceTexture() {
        return mRenderer == null ? null : mRenderer.getmSTexture();
    }

    public SurfaceTexture getSecondarySurfaceTexture() {
        return mRenderer == null ? null : mRenderer.getSecondaryTexture();
    }

    public SurfaceTexture getActiveSurfaceTexture() {
        return mRenderer == null ? null : mRenderer.getActiveTexture();
    }

    public void activateDualPreview(boolean enabled, int feed) {
        if (mRenderer != null) mRenderer.activateDualPreview(enabled, feed);
    }

    public long beginLivePreviewChange(int feed, int width, int height) {
        return mRenderer == null ? 0 : mRenderer.beginLiveImageChange(feed, width, height);
    }

    public boolean isLivePreviewChangePending() {
        return mRenderer != null && mRenderer.liveImageChangePending();
    }

    public boolean canSwitchLivePreview() {
        return mRenderer != null && mRenderer.canSwitchLivePreview();
    }

    public void clearLivePreviewAdmission() {
        if (mRenderer != null) mRenderer.clearLiveImageAdmission();
    }

    public void invalidateLivePreviewAdmission(long generation) {
        if (mRenderer != null) mRenderer.invalidateLiveImageAdmission(generation);
    }

    public void admitLivePreviewImage(long generation, long timestamp, long revision, int sequence, long resultNs) {
        if (mRenderer != null) mRenderer.admitLiveImage(generation, timestamp, revision, sequence, resultNs);
    }

    public void retireLivePreview() {
        if (mRenderer != null) mRenderer.retireLivePreview();
    }

    public long getBlackPreviewDraws() {
        return mRenderer == null ? 0 : mRenderer.getBlackPreviewDraws();
    }

    public interface LivePreviewListener {
        void onDraw(long generation, long timestamp, boolean committed, boolean fresh,
                    long revision, int sequence, long resultNs, long drawNs);
    }

    public interface FirstPreviewFrameListener {
        void onFrame(long timestamp);
    }

    private volatile LivePreviewListener livePreviewListener;
    private volatile FirstPreviewFrameListener firstPreviewFrameListener;
    private volatile boolean firstSharpDrawCompletionLogged;
    private long firstPreviewFrameListenerGeneration;

    public void setLivePreviewListener(LivePreviewListener listener) {
        livePreviewListener = listener;
    }

    public synchronized void setFirstPreviewFrameListener(FirstPreviewFrameListener listener) {
        firstPreviewFrameListener = listener;
        firstPreviewFrameListenerGeneration++;
        if (listener != null) firstSharpDrawCompletionLogged = false;
        Log.d("GLPreview", "First sharp listener installed=" + (listener != null));
    }

    public synchronized boolean clearFirstPreviewFrameListener(
            FirstPreviewFrameListener expected) {
        if (firstPreviewFrameListener != expected) return false;
        firstPreviewFrameListener = null;
        firstPreviewFrameListenerGeneration++;
        return true;
    }

    Runnable firstPreviewFrameNotification(long timestamp) {
        FirstPreviewFrameListener listener;
        long generation;
        synchronized (this) {
            listener = firstPreviewFrameListener;
            generation = firstPreviewFrameListenerGeneration;
            if (listener == null || timestamp <= 0L) return null;
        }
        if (!firstSharpDrawCompletionLogged) {
            firstSharpDrawCompletionLogged = true;
            Log.d("GLPreview", "First sharp draw complete timestamp=" + timestamp
                    + " listenerPresent=" + (listener != null));
        }
        return () -> {
            synchronized (this) {
                if (firstPreviewFrameListener != listener
                        || firstPreviewFrameListenerGeneration != generation) return;
            }
            listener.onFrame(timestamp);
        };
    }

    void firstPreviewFrameDrawn(long timestamp) {
        Runnable notification = firstPreviewFrameNotification(timestamp);
        if (notification != null) notification.run();
    }

    void livePreviewDrawn(long generation, long timestamp, boolean committed, boolean fresh,
                          long revision, int sequence, long resultNs, long drawNs) {
        LivePreviewListener listener = livePreviewListener;
        if (listener != null) listener.onDraw(generation, timestamp, committed, fresh, revision, sequence, resultNs, drawNs);
    }

    public void setTransform(Matrix matrix) {

    }

    public void setManualModeConsole(ManualModeConsole console) {
        if (mRenderer != null) {
            mRenderer.setManualModeConsole(console);
        }
    }

    public void setDisplayOrientation(int sensorOrientation, int rotation) {
        if (mRenderer != null) mRenderer.setDisplayOrientation(sensorOrientation, rotation);
    }

    public void setPreviewGeometry(android.graphics.Rect sharp, android.graphics.Rect viewport) {
        if (mRenderer != null) mRenderer.setPreviewGeometry(sharp, viewport);
    }

    public void setMirror(boolean mirror) {
        mRenderer.setMirror(mirror);
        requestRender();
    }

    /**
     * Begins settle tracking for an ISZ lens-switch mask (freezes the
     * presented frame until the sensor settles, then resumes live rendering
     * on its own). Safe to call before the renderer exists (layout editor):
     * no-op then.
     */
    public void beginPreviewSettleTracking() {
        if (mRenderer != null) mRenderer.beginSettleTracking();
    }

    public boolean isAvailable() {
        return surfaceAlive && mRenderer != null && mRenderer.getmSTexture() != null;
    }

    public void setSubjectMappingEnabled(boolean enabled) {
        if (mRenderer != null) mRenderer.setSubjectMappingEnabled(enabled);
    }

    public com.particlesdevs.photoncamera.control.SubjectFrameMapping getSubjectFrameMapping() {
        return isAvailable() ? mRenderer.getSubjectFrameMapping() : null;
    }

    public void setSurfaceTextureListener(TextureView.SurfaceTextureListener l) {
        this.surfaceTextureListener = l;
    }

    public void scale(int in_width, int in_height, int out_width, int out_height, int or) {
        mRenderer.scale(in_width, in_height, out_width, out_height, or);
    }

    /**
     * Enables/drives the live frosted-glass backdrops for the camera panels.
     * Pass specs built in this view's pixel space, or {@code null}/empty to
     * disable. Safe to call from the UI thread.
     */
    public void setPanelBlur(java.util.List<MainRenderer.PanelBlurSpec> specs) {
        if (mRenderer != null) {
            mRenderer.setPanelBlurSpecs(specs);
        }
    }

    /**
     * Sharp viewfinder rect in surface pixels (Android convention). The renderer
     * letterboxes the preview into it and paints the blurred backdrop around it.
     * Safe to call from the UI thread.
     */
    public void setSharpRect(android.graphics.Rect rect) {
        if (mRenderer != null) {
            mRenderer.setSharpRect(rect);
        }
    }

    /** Live camera pixels inside the surface (no letterbox, blur or rounded corners); null if unknown. */
    public android.graphics.Rect cameraContentRect() {
        return mRenderer == null ? null : mRenderer.cameraContentRect();
    }

    public void setSuppressPeaking(boolean suppress) {
        if (mRenderer != null) mRenderer.setSuppressPeaking(suppress);
    }

    public long beginPreviewImageChange() {
        return beginPreviewImageChange(0, 0);
    }

    public long beginPreviewImageChange(int width, int height) {
        return mRenderer == null ? 0 : mRenderer.beginImageChange(width, height);
    }

    public boolean isPreviewImageChangePending(long generation) {
        return mRenderer != null && mRenderer.isImageChangePending(generation);
    }

    public void admitPreviewImageTimestamp(long generation, long timestamp) {
        if (mRenderer != null) mRenderer.admitImageTimestamp(generation, timestamp);
    }

    public void admitCurrentPreviewImage(long generation) {
        if (mRenderer != null) mRenderer.admitCurrentImage(generation);
    }

    /** Enables/disables the blurred backdrop around the sharp rect. */
    public void setEdgeBlurEnabled(boolean enabled) {
        if (mRenderer != null) {
            mRenderer.setEdgeBlurEnabled(enabled);
        }
    }

    /**
     * Rounds the sharp preview's corners so the blurred backdrop shows through
     * the cut corners (the round-edges option).
     */
    public void setRoundCorners(boolean enabled) {
        if (mRenderer != null) {
            mRenderer.setRoundCorners(enabled);
        }
    }
}
