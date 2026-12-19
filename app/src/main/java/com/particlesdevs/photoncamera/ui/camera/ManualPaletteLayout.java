package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import android.view.ViewGroup;

import com.particlesdevs.photoncamera.circularbarlib.ui.Binding;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.ManualPaletteBackground;

final class ManualPaletteLayout {
    private ManualPaletteLayout() {}

    static void schedule(View owner, Runnable resize) {
        // Ancestor layout callbacks run before all children have fresh measurements.
        owner.removeCallbacks(resize);
        if (!owner.post(resize)) {
            throw new IllegalStateException("Manual palette resize could not be scheduled");
        }
    }

    static void resize(View bar, View knobContainer, float domeHeight) {
        if (!Float.isFinite(domeHeight) || domeHeight < 1f || (double) domeHeight > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid manual palette dome height");
        }
        ViewGroup.LayoutParams params = knobContainer.getLayoutParams();
        if (params == null || !(bar.getBackground() instanceof ManualPaletteBackground palette)) {
            throw new IllegalStateException("Manual palette geometry is not initialized");
        }
        params.height = (int) domeHeight;
        knobContainer.setLayoutParams(params);
        bar.setPadding(bar.getPaddingLeft(), (int) domeHeight,
                bar.getPaddingRight(), bar.getPaddingBottom());
        bar.requestLayout();
        palette.setDomeHeightPx(domeHeight);
        bar.post(() -> Binding.pinOptionBarPivot(bar));
    }
}
