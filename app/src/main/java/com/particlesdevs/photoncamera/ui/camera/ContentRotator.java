package com.particlesdevs.photoncamera.ui.camera;

import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.particlesdevs.photoncamera.R;

/**
 * Turns the labels and icons of the camera controls in place, leaving the layout and the preview
 * untouched. Views that already carry their own rotation are left to their owners.
 */
final class ContentRotator implements ViewTreeObserver.OnGlobalLayoutListener {
    private static final long DURATION_MS = 220;

    private final View root;
    private int rotation;

    ContentRotator(View root) {
        this.root = root;
        root.getViewTreeObserver().addOnGlobalLayoutListener(this);
    }

    void detach() {
        ViewTreeObserver observer = root.getViewTreeObserver();
        if (observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
    }

    void setRotation(int degrees, boolean animate) {
        rotation = degrees;
        apply(root, animate);
    }

    @Override
    public void onGlobalLayout() {
        apply(root, false);
    }

    private void apply(View view, boolean animate) {
        if (view instanceof SurfaceView || view instanceof TextureView || view instanceof EditText) return;
        if (view instanceof TextView || view instanceof ImageView) {
            rotate(view, animate);
            return;
        }
        if (view instanceof ViewGroup group) {
            if (isLabelCluster(group)) {
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    if (child.getTag(R.id.ui_rotation_target) != null) {
                        child.animate().cancel();
                        child.setRotation(0f);
                        child.setTag(R.id.ui_rotation_target, null);
                    }
                }
                rotate(group, animate);
                return;
            }
            for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i), animate);
        }
    }

    /** A small stack of labels and icons turns as one unit so its parts do not overlap each other. */
    private boolean isLabelCluster(ViewGroup group) {
        int count = group.getChildCount();
        if (count < 2 || group.getWidth() == 0) return false;
        float limit = 200 * group.getResources().getDisplayMetrics().density;
        int width = group.getWidth(), height = group.getHeight();
        // A long strip would swing out of its slot when turned, so only compact stacks qualify.
        if (width > limit || height > limit || Math.max(width, height) > 3 * Math.min(width, height)) return false;
        if (group.getRotation() != 0f && group.getTag(R.id.ui_rotation_target) == null) return false;
        for (int i = 0; i < count; i++) {
            View child = group.getChildAt(i);
            if (!(child instanceof TextView || child instanceof ImageView) || child instanceof EditText
                    || (child.getRotation() != 0f && child.getTag(R.id.ui_rotation_target) == null)) return false;
        }
        return true;
    }

    private void rotate(View view, boolean animate) {
        Object last = view.getTag(R.id.ui_rotation_target);
        if (last == null ? view.getRotation() != 0f : last.equals(rotation)) return;
        view.setTag(R.id.ui_rotation_target, rotation);
        if (animate && view.isLaidOut() && view.getVisibility() == View.VISIBLE) {
            view.animate().rotation(rotation).setDuration(DURATION_MS).start();
        } else {
            view.animate().cancel();
            view.setRotation(rotation);
        }
    }
}
