package com.particlesdevs.photoncamera.ui.camera;

import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import com.particlesdevs.photoncamera.util.Log;

import java.util.Objects;
import java.util.function.BooleanSupplier;

final class ManualLabelGesture {
    private ManualLabelGesture() {}

    // View dispatch keeps the first click; only the second tap invokes its existing reset.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void install(View label, BooleanSupplier supportsAutoReset) {
        Objects.requireNonNull(label);
        Objects.requireNonNull(supportsAutoReset);
        final boolean[] intercept = {false};
        final boolean[] missingResetReported = {false};
        GestureDetector detector = new GestureDetector(label.getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent event) { return true; }

                    @Override public boolean onDoubleTap(MotionEvent event) {
                        if (!enabledHierarchy(label) || !supportsAutoReset.getAsBoolean()) return false;
                        intercept[0] = true;
                        label.cancelLongPress();
                        label.setPressed(false);
                        if (!label.performLongClick() && !missingResetReported[0]) {
                            missingResetReported[0] = true;
                            Log.w("ManualLabelGesture", "Double tap has no existing manual Auto/reset handler");
                        }
                        return true;
                    }

                    @Override public boolean onDoubleTapEvent(MotionEvent event) { return intercept[0]; }
                }, new Handler(Looper.getMainLooper()));
        label.setOnTouchListener((view, event) -> {
            if (!enabledHierarchy(view)) {
                MotionEvent cancel = MotionEvent.obtain(event);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                detector.onTouchEvent(cancel);
                cancel.recycle();
                intercept[0] = false;
                view.cancelLongPress();
                view.setPressed(false);
                return true;
            }
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) intercept[0] = false;
            detector.onTouchEvent(event);
            boolean handled = intercept[0];
            if (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL) intercept[0] = false;
            return handled;
        });
    }

    private static boolean enabledHierarchy(View view) {
        if (!view.isEnabled()) return false;
        for (var parent = view.getParent(); parent instanceof View ancestor; parent = ancestor.getParent()) {
            if (!ancestor.isEnabled()) return false;
        }
        return true;
    }
}
