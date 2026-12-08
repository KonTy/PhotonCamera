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
    private Runnable onChanged, onClose;
    private TextView close;
    private Turner turner;
    private boolean vertical;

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
            value.setText(label(descriptor.formatter.format(v)));
            refreshAutoLook();
            if (onChanged != null) onChanged.run();
        });
        turner = new Turner(context);
        turner.addView(slider, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        value = new TextView(context);
        value.setTextColor(0xFFFFFFFF);
        value.setTextSize(12);
        value.setGravity(Gravity.CENTER);
        close = new TextView(context);
        close.setText("\u2715");
        close.setGravity(Gravity.CENTER);
        close.setTextSize(16);
        close.setTextColor(0xFFFFFFFF);
        close.setContentDescription("Close");
        close.setOnClickListener(v -> { if (onClose != null) onClose.run(); });
        arrange();
    }

    /** Horizontal in portrait, a vertical column in landscape; the adjuster fills whatever host it is given. */
    public void setVertical(boolean vertical) {
        if (this.vertical == vertical) return;
        this.vertical = vertical;
        arrange();
    }

    private void arrange() {
        removeAllViews();
        setOrientation(vertical ? VERTICAL : HORIZONTAL);
        turner.vertical = vertical;
        int box = dp(36);
        addView(close, new LayoutParams(box, box));
        addView(auto, new LayoutParams(box, box));
        if (vertical) {
            addView(turner, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
            addView(value, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        } else {
            addView(turner, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
            addView(value, new LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));
        }
        turner.requestLayout();
    }

    public void setOnClose(Runnable onClose) { this.onClose = onClose; }

    /** Hosts the slider, turning it a quarter turn when the adjuster is a column. */
    private static final class Turner extends android.widget.FrameLayout {
        boolean vertical;

        Turner(Context c) { super(c); }

        @Override protected void onMeasure(int w, int h) {
            if (!vertical) {
                getChildAt(0).setRotation(0);
                super.onMeasure(w, h);
                return;
            }
            int width = MeasureSpec.getSize(w), height = MeasureSpec.getSize(h);
            getChildAt(0).measure(MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST));
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            android.view.View c = getChildAt(0);
            if (!vertical) { super.onLayout(changed, l, t, r, b); return; }
            int cx = (r - l) / 2, cy = (b - t) / 2;
            int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
            c.layout(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2);
            c.setRotation(270);
        }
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
        value.setText(label(binding.isAuto() && descriptor.autoCapable ? "AUTO" : descriptor.formatter.format(binding.current())));
        updating = false;
        refreshAutoLook();
    }

    private String label(String v) { return descriptor.label + "\n" + v; }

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
