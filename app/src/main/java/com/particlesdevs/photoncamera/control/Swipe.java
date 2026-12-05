package com.particlesdevs.photoncamera.control;

import android.graphics.RectF;
import com.particlesdevs.photoncamera.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ScaleGestureDetector;
import android.widget.ImageView;

import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.circularbarlib.util.Motion;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.ui.camera.CameraFragment;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel;

public class Swipe {
    private static final String TAG = "Swipe";
    private final CameraFragment cameraFragment;
    private final CaptureController captureController;
    private GestureDetector gestureDetector;
    private ScaleGestureDetector scaleDetector;
    private ManualModeConsole manualModeConsole;
    private CameraFragmentViewModel cameraFragmentViewModel;
    private ImageView ocManual;
    private ZoomGestureListener zoomGestureListener;

    /** Notified on every handled pinch-to-zoom movement (used to reveal the zoom slider). */
    public interface ZoomGestureListener {
        void onZoomGesture();
    }

    public void setZoomGestureListener(ZoomGestureListener listener) {
        this.zoomGestureListener = listener;
    }

    public Swipe(CameraFragment cameraFragment) {
        this.cameraFragment = cameraFragment;
        this.captureController = cameraFragment.getCaptureController();
    }

    public void init() {
        Log.d(TAG, "SwipeDetection - ON");
        manualModeConsole = cameraFragment.getManualModeConsole();
        cameraFragmentViewModel = cameraFragment.getCameraFragmentViewModel();
        ocManual = cameraFragment.findViewById(R.id.open_close_manual);
        // A knob left open when the panel was closed programmatically (e.g. by a
        // previous resume) would stay visible under the hidden panel; retract it
        // so the selector state matches what is actually on screen.
        manualModeConsole.retractAllKnobs();
        manualModeConsole.setPanelVisibility(false);
        ocManual.animate().rotation(0).setDuration(Motion.durationMedium1(ocManual.getContext()))
                .setInterpolator(Motion.emphasized(ocManual.getContext())).start();
        ocManual.setOnClickListener((v) -> {
            if (!manualModeConsole.isPanelVisible()) {
                cameraFragmentViewModel.setSettingsBarVisible(false);
                SwipeUp();
                Log.d(TAG, "Arrow Clicked:SwipeUp");
            } else {
                SwipeDown();
                Log.d(TAG, "Arrow Clicked:SwipeDown");
            }
        });
        gestureDetector = new GestureDetector(cameraFragment.getContext(), new GestureDetector.SimpleOnGestureListener() {
            private static final int SWIPE_THRESHOLD = 100;
            private static final int SWIPE_VELOCITY_THRESHOLD = 100;

            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            //onSingleTapUp, not onSingleTapConfirmed: tap-to-focus must fire on finger-lift
            //without waiting out the double-tap timeout. Safe with onLongPress (Spot WB) —
            //GestureDetector suppresses tap callbacks once a long press fires, and holds
            //released before the long-press threshold resolve as taps (touch wins over WB).
            public boolean onSingleTapUp(MotionEvent e) {
                cameraFragmentViewModel.setSettingsBarVisible(false);
                startTouchToFocus(e);
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                startSpotWb(e);
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                float diffY = e2.getY() - e1.getY();
                float diffX = e2.getX() - e1.getX();
                if (Math.abs(diffX) > Math.abs(diffY)) {
                    if (Math.abs(diffX) > SWIPE_THRESHOLD && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                        if (diffX > 0) {
                            Log.d(TAG, "Right");
                            SwipeRight();
                        } else {
                            Log.d(TAG, "Left");
                            SwipeLeft();
                        }
                        return true;
                    }
                } else if (Math.abs(diffY) > SWIPE_THRESHOLD && Math.abs(velocityY) > SWIPE_VELOCITY_THRESHOLD) {
                    if (diffY > 0) {
                        Log.d(TAG, "Bottom");//it swipes from top to bottom
                        SwipeDown();
                    } else {
                        Log.d(TAG, "Top");//it swipes from bottom to top
                        SwipeUp();
                    }
                    return true;
                }
                return false;
            }
        });
        scaleDetector = new ScaleGestureDetector(cameraFragment.getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            private float requestedZoom;

            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                requestedZoom = captureController.getZoomRatio();
                return !manualModeConsole.isPanelVisible() && !CaptureController.isProcessing;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                // Ignore pinch while a burst/processing is active or the manual
                // panel is open, to avoid fighting the manual controls.
                if (manualModeConsole.isPanelVisible() || CaptureController.isProcessing) {
                    return true;
                }
                // Accumulate unsnapped intent so slow pinches can leave a lens detent.
                requestedZoom = Math.max(captureController.getMinZoom(),
                        Math.min(captureController.getMaxZoom(), requestedZoom * detector.getScaleFactor()));
                captureController.setZoom(requestedZoom, 0.5f, 0.5f);
                cameraFragmentViewModel.setZoomRatio(captureController.getZoomRatio());
                cameraFragmentViewModel.setZoomOffNative(
                        !captureController.isZoomOnNative(captureController.getZoomRatio()));
                if (zoomGestureListener != null) zoomGestureListener.onZoomGesture();
                return true;
            }
        });
        View.OnTouchListener touchListener = (view, motionEvent) -> {
            boolean handled = gestureDetector.onTouchEvent(motionEvent);
            // Feed the same events to the scale detector so pinch-to-zoom works
            // alongside tap-to-focus / swipe.
            if (scaleDetector != null) {
                scaleDetector.onTouchEvent(motionEvent);
                handled |= scaleDetector.isInProgress();
            }
            return handled;
        };
        View holder = cameraFragment.findViewById(R.id.textureHolder);
        Log.d(TAG, "input:" + holder);
        if (holder != null) holder.setOnTouchListener(touchListener);
    }

    private RectF getViewfinderRect() {
        View frame = cameraFragment.findViewById(R.id.viewfinder_frame);
        View holder = cameraFragment.findViewById(R.id.textureHolder);
        if (frame == null || holder == null) return new RectF();
        int[] frameLocation = new int[2], holderLocation = new int[2];
        frame.getLocationInWindow(frameLocation);
        holder.getLocationInWindow(holderLocation);
        int left = frameLocation[0] - holderLocation[0];
        int top = frameLocation[1] - holderLocation[1];
        return new RectF(left, top, left + frame.getWidth(), top + frame.getHeight());
    }

    private void startTouchToFocus(MotionEvent event) {
        RectF viewfinderRect = getViewfinderRect();
        // Interface.getCameraFragment().showToast(previewRect.toString()+"\nCurX"+event.getX()+"CurY"+event.getY());
        if (viewfinderRect.contains(event.getX(), event.getY())) {
            float translateX = event.getX() - viewfinderRect.left;
            float translateY = event.getY() - viewfinderRect.top;
            ManualParamModel model = manualModeConsole.getManualParamModel();
            if (model.getCurrentFocusValue() != ManualParamModel.FOCUS_AUTO) {
                // A tap asks the camera to find focus; leftover manual focus (AF off) would swallow it.
                Log.w(TAG, "tap-to-focus: manual focus " + model.getCurrentFocusValue() + " replaced by AF");
                model.setCurrentFocusValue(ManualParamModel.FOCUS_AUTO);
            }
            Log.d(TAG, "tap-to-focus: view=(" + (int) translateX + "," + (int) translateY + ")");
            cameraFragment.getTouchFocus().processTouchToFocus(translateX, translateY,
                    cameraFragment.findViewById(R.id.textureHolder), event.getX(), event.getY());
        }
    }

    private void startSpotWb(MotionEvent event) {
        // Dispatches long-press coordinates to TouchFocus for Spot WB measurement
        if (cameraFragment.getTouchFocus() == null) {
            return;
        }
        RectF viewfinderRect = getViewfinderRect();
        if (viewfinderRect.contains(event.getX(), event.getY())) {
            float translateX = event.getX() - viewfinderRect.left;
            float translateY = event.getY() - viewfinderRect.top;
            cameraFragment.getTouchFocus().processSpotWb(translateX, translateY);
        }
    }

    public void SwipeUp() {
        if (cameraFragmentViewModel.isSettingsBarVisible()) {
            cameraFragmentViewModel.setSettingsBarVisible(false);
        } else {
            ocManual.animate().rotation(180).setDuration(Motion.durationMedium1(ocManual.getContext()))
                    .setInterpolator(Motion.emphasized(ocManual.getContext())).start();
            manualModeConsole.setPanelVisibility(true);
//        cameraFragment.getCaptureController().rebuildPreview();
            cameraFragment.getTouchFocus().resetFocusCircle();
        }

    }

    public void SwipeDown() {
        if (manualModeConsole.isPanelVisible()) {
            ocManual.animate().rotation(0).setDuration(Motion.durationMedium1(ocManual.getContext()))
                    .setInterpolator(Motion.emphasized(ocManual.getContext())).start();
            cameraFragment.getTouchFocus().resetFocusCircle();
            // Capture before the resets below clear the values: if no knob was
            // touched, there is nothing to re-apply and the preview session can
            // be left alone, making close as cheap as open.
            boolean hadManualChanges = manualModeConsole.getManualParamModel().isManualMode();
            manualModeConsole.retractAllKnobs();
            manualModeConsole.setPanelVisibility(false);
            if (hadManualChanges) {
                captureController.reset3Aparams();
            }
        } else {
            cameraFragmentViewModel.setSettingsBarVisible(true);
        }
    }

    public void SwipeRight() {

    }

    public void SwipeLeft() {

    }

}
