package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Generic horizontal strip: renders any list of descriptors as value-over-label items. */
public final class ControlStripView extends HorizontalScrollView {
    private final LinearLayout row;
    private final boolean chips;
    private List<ControlDescriptor> items = List.of();
    private Map<ControlDescriptor.BindingKey, ControlBinding> bindings = Map.of();
    private Consumer<ControlDescriptor> onTap;
    private Runnable onAllAuto;
    private String selectedId;

    public ControlStripView(@NonNull Context context, boolean chips) {
        super(context);
        this.chips = chips;
        setHorizontalScrollBarEnabled(false);
        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addView(row, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    public ControlStripView(@NonNull Context context) { this(context, false); }

    public void setOnTap(Consumer<ControlDescriptor> onTap) { this.onTap = onTap; }

    /** Adds a trailing reset-everything item (R4 only). */
    public void setOnAllAuto(Runnable onAllAuto) { this.onAllAuto = onAllAuto; }

    public void setSelectedId(String id) {
        selectedId = id;
        render();
    }

    public void bind(List<ControlDescriptor> items, Map<ControlDescriptor.BindingKey, ControlBinding> bindings) {
        this.items = items;
        this.bindings = bindings;
        render();
    }

    /** Text of an item's value line. */
    static String valueText(ControlDescriptor d, ControlBinding b) {
        String label = b.label();
        if (label != null) return label;
        return d.adjustable() ? d.formatter.format(b.current()) : "\u2013";
    }

    public void render() {
        row.removeAllViews();
        for (ControlDescriptor d : items) {
            ControlBinding b = bindings.get(d.binding);
            if (b == null || !b.available()) continue;
            boolean manual = d.autoCapable && !b.isAuto();
            row.addView(item(valueText(d, b), d.label, manual, d.id.equals(selectedId), v -> {
                if (onTap != null) onTap.accept(d);
            }));
        }
        if (onAllAuto != null) row.addView(item("A", "ALL AUTO", false, false, v -> onAllAuto.run()));
    }

    private View item(String value, String label, boolean manual, boolean selected, OnClickListener click) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        int pad = dp(chips ? 6 : 8);
        cell.setPadding(pad, dp(4), pad, dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(selected ? 0x55A8C7FA : 0x66000000);
        cell.setBackground(bg);
        TextView v = new TextView(getContext());
        v.setText(value);
        v.setTextSize(chips ? 11 : 14);
        v.setTextColor(manual ? 0xFFA8C7FA : Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        cell.addView(v);
        TextView l = new TextView(getContext());
        l.setText(label);
        l.setTextSize(9);
        l.setTextColor(0xB3FFFFFF);
        l.setGravity(Gravity.CENTER);
        l.setSingleLine();
        cell.addView(l);
        cell.setContentDescription(label + " " + value);
        cell.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                chips ? LayoutParams.WRAP_CONTENT : dp(56), dp(chips ? 36 : 46));
        lp.setMargins(dp(3), dp(2), dp(3), dp(2));
        cell.setMinimumWidth(dp(chips ? 48 : 56));
        cell.setLayoutParams(lp);
        return cell;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
