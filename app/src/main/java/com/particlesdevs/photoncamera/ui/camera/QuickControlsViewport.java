package com.particlesdevs.photoncamera.ui.camera;

import android.graphics.RectF;
import android.view.View;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.widget.NestedScrollView;

import com.particlesdevs.photoncamera.R;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Keeps the scrollable Fn surface clear of independently interactive camera chrome. */
final class QuickControlsViewport {
    private final List<RectF> obstacles = new ArrayList<>();

    boolean update(CameraLayout root) {
        View controls = root.findViewById(R.id.capture_quick_controls);
        if (controls == null || controls.getVisibility() != View.VISIBLE
                || !(controls.getParent() instanceof NestedScrollView scroll)
                || !(scroll.getParent() instanceof View frame)
                || frame.getWidth() == 0 || frame.getHeight() == 0) return false;
        RectF image = bounds(root, frame);
        RectF header = bounds(root, root.findViewById(R.id.capture_configuration_hud));
        float top = Math.max(image.top, header.bottom);
        float bottom = image.bottom;
        float gap = 8 * root.getResources().getDisplayMetrics().density;
        obstacles.clear();
        float leftInset = 0, rightInset = 0;
        for (int id : new int[]{R.id.open_close_manual, R.id.manual_mode, R.id.lens_zoom_bar,
                R.id.zoom_lock_pill, R.id.zoom_slider_container, R.id.zoom_indicator, R.id.settings_bar}) {
            View chrome = root.findViewById(id);
            if (chrome == null || chrome.getVisibility() != View.VISIBLE
                    || chrome.getWidth() == 0 || chrome.getHeight() == 0) continue;
            RectF rect = bounds(root, chrome);
            if (rect.left < image.right && image.left < rect.right
                    && rect.top < bottom && top < rect.bottom) {
                // A full-height column (landscape lens) cannot be dodged vertically; Fn narrows beside it.
                if (rect.top <= top + gap && rect.bottom >= bottom - gap) {
                    if (rect.centerX() > image.centerX()) rightInset = Math.max(rightInset, image.right - rect.left + gap);
                    else leftInset = Math.max(leftInset, rect.right - image.left + gap);
                    continue;
                }
                rect.top -= gap;
                rect.bottom += gap;
                obstacles.add(rect);
            }
        }
        obstacles.sort(Comparator.comparingDouble(rect -> rect.top));
        float cursor = top, bestTop = top, bestBottom = top;
        for (RectF obstacle : obstacles) {
            float end = Math.min(bottom, obstacle.top);
            if (end - cursor >= bestBottom - bestTop) {
                bestTop = cursor;
                bestBottom = end;
            }
            cursor = Math.max(cursor, obstacle.bottom);
        }
        if (bottom - cursor >= bestBottom - bestTop) {
            bestTop = cursor;
            bestBottom = bottom;
        }
        // Keep the open state for Back, but do not expose untappable clipped descendants.
        float density = root.getResources().getDisplayMetrics().density;
        int visibility = bestBottom - bestTop >= 48 * density
                && image.width() - leftInset - rightInset >= 96 * density
                ? View.VISIBLE : View.INVISIBLE;
        boolean changed = scroll.getVisibility() != visibility;
        if (changed) scroll.setVisibility(visibility);
        if (visibility != View.VISIBLE) return changed;
        ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) scroll.getLayoutParams();
        int topMargin = Math.max(0, (int) Math.ceil(bestTop - header.bottom));
        int bottomMargin = Math.max(0, (int) Math.ceil(image.bottom - bestBottom));
        int leftMargin = (int) Math.ceil(leftInset), rightMargin = (int) Math.ceil(rightInset);
        if (params.topMargin != topMargin || params.bottomMargin != bottomMargin
                || params.leftMargin != leftMargin || params.rightMargin != rightMargin) {
            params.topMargin = topMargin;
            params.bottomMargin = bottomMargin;
            params.leftMargin = leftMargin;
            params.rightMargin = rightMargin;
            scroll.setLayoutParams(params);
            changed = true;
        }
        return changed;
    }

    private RectF bounds(CameraLayout root, View view) {
        RectF rect = new RectF(0, 0, view.getWidth(), view.getHeight());
        View current = view;
        while (current != root) {
            current.getMatrix().mapRect(rect);
            View parent = (View) current.getParent();
            rect.offset(current.getLeft() - parent.getScrollX(), current.getTop() - parent.getScrollY());
            current = parent;
        }
        return rect;
    }
}
