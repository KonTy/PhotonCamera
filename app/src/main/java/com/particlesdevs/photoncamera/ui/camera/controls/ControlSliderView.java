package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.slider.Slider;

/** Generic adjuster for any adjustable descriptor, with a circled-A button returning it to Auto. */
public final class ControlSliderView extends LinearLayout {
    private static final int STEPS = 1000;
    private Slider slider;
    private TextView value, auto;
    private ControlDescriptor descriptor;
    private ControlBinding binding;
    private float min, max;
    private boolean updating;
    private Runnable onChanged;

    public ControlSliderView(@NonNull Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int pad = dp(8);
        setPadding(pad, dp(2), pad, dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(0x88000000);
        setBackground(bg);
        auto = new TextView(context);
        auto.setText("A");
        auto.setGravity(Gravity.CENTER);
        auto.setTextSize(14);
        auto.setTextColor(0xFFFFFFFF);
        auto.setContentDescription("Auto");
        auto.setOnClickListener(v -> {
            if (binding == null) return;
            binding.setAuto();
            refresh();
            if (onChanged != null) onChanged.run();
        });
        addView(auto, new LayoutParams(dp(36), dp(36)));
        slider = new Slider(context);
        slider.setValueFrom(0);
        slider.setValueTo(STEPS);
        slider.setLabelBehavior(com.google.android.material.slider.LabelFormatter.LABEL_GONE);
        slider.addOnChangeListener((s, pos, fromUser) -> {
            if (!fromUser || updating || binding == null) return;
            float v = fromPosition(pos);
            binding.apply(v);
            value.setText(descriptor.formatter.format(v));
            refreshAutoLook();
            if (onChanged != null) onChanged.run();
        });
        addView(slider, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        value = new TextView(context);
        value.setTextColor(0xFFFFFFFF);
        value.setTextSize(13);
        value.setGravity(Gravity.CENTER);
        addView(value, new LayoutParams(dp(56), LayoutParams.WRAP_CONTENT));
    }

    public void setOnChanged(Runnable onChanged) { this.onChanged = onChanged; }

    public void show(ControlDescriptor descriptor, ControlBinding binding) {
        this.descriptor = descriptor;
        this.binding = binding;
        float[] r = binding.range();
        min = r != null ? r[0] : descriptor.min;
        max = r != null ? r[1] : descriptor.max;
        auto.setVisibility(descriptor.autoCapable ? VISIBLE : GONE);
        refresh();
    }

    public void refresh() {
        if (descriptor == null || binding == null) return;
        updating = true;
        float cur = binding.isAuto() ? defaultPosition() : binding.current();
        slider.setValue(Math.max(0, Math.min(STEPS, toPosition(cur))));
        value.setText(binding.isAuto() && descriptor.autoCapable ? "AUTO" : descriptor.formatter.format(binding.current()));
        updating = false;
        refreshAutoLook();
    }

    private void refreshAutoLook() {
        boolean isAuto = binding != null && binding.isAuto();
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(2), isAuto ? 0xFFA8C7FA : 0x99FFFFFF);
        ring.setColor(isAuto ? 0x44A8C7FA : 0);
        auto.setBackground(ring);
    }

    private boolean log() { return min > 0 && max / min >= 20f; }

    private float defaultPosition() { return log() ? min * (float) Math.sqrt(max / min) : (min + max) / 2f; }

    private float toPosition(float v) {
        if (max <= min) return 0;
        float f = log() ? (float) (Math.log(Math.max(v, min) / min) / Math.log(max / min))
                : (v - min) / (max - min);
        return f * STEPS;
    }

    private float fromPosition(float pos) {
        float f = pos / STEPS;
        return log() ? (float) (min * Math.pow(max / min, f)) : min + f * (max - min);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
