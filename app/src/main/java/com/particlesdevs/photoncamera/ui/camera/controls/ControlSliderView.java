package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

/** Generic adjuster for any adjustable descriptor: notched dial, circled-A Auto, close. */
public final class ControlSliderView extends LinearLayout {
    public static final String PREF_DIAL_HAPTICS = "pref_dial_haptics";
    private static final int SMOOTH_STOPS = 240;
    private final TickDialView dial;
    private final TextView value, auto, pull;
    private ControlDescriptor descriptor;
    private ControlBinding binding;
    private DialScale scale = DialScale.of(0, 0, 0);
    private boolean vertical;
    private Runnable onChanged, onClose, onPull;

    public ControlSliderView(@NonNull Context context) {
        super(context);
        setGravity(Gravity.CENTER);
        int pad = dp(8);
        setPadding(pad, dp(2), pad, dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(0xFF1C1C1E);
        setBackground(bg);
        dial = new TickDialView(context);
        auto = new TextView(context);
        auto.setText("A");
        auto.setGravity(Gravity.CENTER);
        auto.setTextSize(14);
        auto.setTextColor(0xFFFFFFFF);
        auto.setContentDescription("Auto");
        auto.setOnClickListener(v -> {
            if (binding == null) return;
            dial.cancelMotion();
            binding.setAuto();
            refresh();
            if (onChanged != null) onChanged.run();
        });
        pull = new TextView(context);
        pull.setText("\u21C4");
        pull.setGravity(Gravity.CENTER);
        pull.setTextSize(20);
        pull.setTextColor(0xFFFFFFFF);
        pull.setContentDescription("Pull");
        pull.setVisibility(GONE);
        pull.setOnClickListener(v -> { if (onPull != null) onPull.run(); });
        value = new TextView(context);
        value.setTextColor(0xFFFFD54F);
        value.setTextSize(12);
        value.setGravity(Gravity.CENTER);
        dial.setOnIndexChanged(i -> {
            if (binding == null) return;
            float v = scale.value(i);
            binding.apply(v);
            // Show the value the binding actually accepted (e.g. an FPS-snapped shutter).
            value.setText(label(descriptor.formatter.format(binding.current()), false));
            refreshAutoLook();
            if (onChanged != null) onChanged.run();
        });
        arrange();
    }

    /** Horizontal in portrait, a vertical column in landscape; it fills whatever host it is given. */
    public void setVertical(boolean vertical) {
        if (this.vertical == vertical && getChildCount() > 0) return;
        this.vertical = vertical;
        arrange();
    }

    private void arrange() {
        for (View v : new View[]{dial, auto, pull, value}) {
            if (v.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) v.getParent()).removeView(v);
        }
        removeAllViews();
        setOrientation(VERTICAL);
        dial.setVertical(vertical);
        value.setMaxLines(2);
        value.setAutoSizeTextTypeUniformWithConfiguration(9, 18, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        int box = dp(48);
        // Value on top, A at the bottom, so the thumb on the dial never hides the readout.
        addView(value, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        if (vertical) {
            addView(dial, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
            LayoutParams ap = new LayoutParams(box, box);
            ap.gravity = Gravity.CENTER_HORIZONTAL;
            addView(auto, ap);
            LayoutParams pp = new LayoutParams(box, box);
            pp.gravity = Gravity.CENTER_HORIZONTAL;
            addView(pull, pp);
        } else {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(dial, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
            row.addView(auto, new LayoutParams(box, box));
            row.addView(pull, new LayoutParams(box, box));
            addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        }
    }

    /** Shows the pull button on adjusters that support eased pulls (focus). */
    public void setOnPull(Runnable r) { onPull = r; }

    public void setOnClose(Runnable onClose) { this.onClose = onClose; }

    public void dismiss() {
        dial.cancelMotion();
        binding = null;
        setVisibility(GONE);
    }

    public void setOnChanged(Runnable onChanged) { this.onChanged = onChanged; }

    public void show(ControlDescriptor descriptor, ControlBinding binding) {
        this.descriptor = descriptor;
        this.binding = binding;
        float[] r = binding.range();
        float min = r != null ? r[0] : descriptor.min;
        float max = r != null ? r[1] : descriptor.max;
        boolean smooth = "focus".equals(descriptor.id);
        int fps = com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops.videoFps();
        scale = "shutter".equals(descriptor.id) && fps > 0 ? DialScale.videoShutter(min, max, fps)
                : DialScale.of(min, max, smooth ? (max - min) / SMOOTH_STOPS : descriptor.step);
        dial.setScale(scale);
        dial.setHapticsEnabled(!smooth && com.particlesdevs.photoncamera.settings.PreferenceKeys.isDialHaptics());
        pull.setVisibility(smooth && onPull != null ? VISIBLE : GONE);
        auto.setVisibility(descriptor.autoCapable ? VISIBLE : GONE);
        refresh();
    }

    public void refresh() {
        if (descriptor == null || binding == null) return;
        boolean isAuto = binding.isAuto() && descriptor.autoCapable;
        float cur = binding.current();
        int index = isAuto ? scale.nearest(descriptor.min > 0 ? (float) Math.sqrt(descriptor.min * descriptor.max)
                : (descriptor.min + descriptor.max) / 2f) : scale.nearest(cur);
        dial.setIndex(index);
        value.setText(label(isAuto ? "AUTO" : descriptor.formatter.format(cur), isAuto));
        refreshAutoLook();
    }

    private void refreshAutoLook() {
        boolean isAuto = binding != null && binding.isAuto();
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(2), isAuto ? 0xFFA8C7FA : 0xFFB0B0B0);
        ring.setColor(isAuto ? 0x44A8C7FA : 0);
        auto.setBackground(ring);
    }

    private String label(String v, boolean isAuto) { return descriptor.label + "\n" + v; }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
