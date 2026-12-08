package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Generic horizontal strip: renders any list of descriptors as value-over-label items. */
public final class ControlStripView extends FrameLayout {
    private LinearLayout row;
    private boolean vertical;
    private final boolean chips;
    private List<ControlDescriptor> items = List.of();
    private Map<ControlDescriptor.BindingKey, ControlBinding> bindings = Map.of();
    private Consumer<ControlDescriptor> onTap;
    private Runnable onAllAuto;
    private String selectedId;
    private View lastTapped;
    private int cellHeight = Math.round(46 * getResources().getDisplayMetrics().density);

    /** Cell height that fits {@code count} rows into {@code available} px, never above the nominal 46 dp. */
    public static int fitCellHeight(int available, int count, int marginPx, int minPx, int maxPx) {
        if (count <= 0 || available <= 0) return maxPx;
        return Math.max(minPx, Math.min(maxPx, available / count - marginPx));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!vertical || chips || row == null) return;
        float dp = getResources().getDisplayMetrics().density;
        int fit = fitCellHeight(h, row.getChildCount(), Math.round(4 * dp), Math.round(30 * dp), Math.round(46 * dp));
        if (fit != cellHeight) {
            cellHeight = fit;
            post(this::render);
        }
    }

    public ControlStripView(@NonNull Context context, boolean chips) {
        super(context);
        this.chips = chips;
        buildScroller();
    }

    /** Lays the items out as a scrollable column (landscape) instead of a row. */
    public void setVertical(boolean vertical) {
        if (this.vertical == vertical) return;
        this.vertical = vertical;
        buildScroller();
        ViewGroup.LayoutParams lp = getLayoutParams();
        if (lp != null && !chips) {
            lp.width = vertical ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = vertical ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            setLayoutParams(lp);
        }
        render();
    }

    private void buildScroller() {
        removeAllViews();
        row = new LinearLayout(getContext());
        row.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        if (vertical) {
            ScrollView scroll = new ScrollView(getContext());
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(row, new ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            addView(scroll, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        } else {
            HorizontalScrollView scroll = new HorizontalScrollView(getContext());
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setHorizontalFadingEdgeEnabled(true);
            scroll.setFadingEdgeLength((int) (24 * getResources().getDisplayMetrics().density));
            scroll.addView(row, new ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
    }

    public ControlStripView(@NonNull Context context) { this(context, false); }

    public void setOnTap(Consumer<ControlDescriptor> onTap) { this.onTap = onTap; }

    /** Adds a trailing reset-everything item (R4 only). */
    public void setOnAllAuto(Runnable onAllAuto) { this.onAllAuto = onAllAuto; }

    /** The chip view of the most recent tap, for anchoring a popup. */
    public View lastTappedView() { return lastTapped; }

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
            row.addView(item(valueText(d, b), d.label, iconFor(d, b), manual, d.id.equals(selectedId), v -> {
                lastTapped = v;
                if (onTap != null) onTap.accept(d);
            }));
        }
        if (onAllAuto != null) row.addView(item("A", "ALL AUTO", null, false, false, v -> onAllAuto.run()));
    }

    private android.graphics.drawable.Drawable iconFor(ControlDescriptor d, ControlBinding b) {
        android.graphics.drawable.Drawable icon = b.icon();
        if (icon == null && d.iconRes != 0) {
            icon = androidx.core.content.ContextCompat.getDrawable(getContext(), d.iconRes);
            if (icon != null) icon = icon.mutate();
        }
        if (icon != null) icon.setTint(Color.WHITE);
        return icon;
    }

    private View item(String value, String label, android.graphics.drawable.Drawable icon, boolean manual, boolean selected, OnClickListener click) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        int pad = dp(chips ? 4 : 8);
        cell.setPadding(pad, dp(4), pad, dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        bg.setColor(selected ? 0x55A8C7FA : 0x66000000);
        cell.setBackground(bg);
        if (icon != null) {
            android.widget.ImageView iv = new android.widget.ImageView(getContext());
            iv.setImageDrawable(icon);
            cell.addView(iv, new LinearLayout.LayoutParams(dp(16), dp(16)));
        }
        TextView v = new TextView(getContext());
        v.setText(value);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setMaxWidth(dp(chips ? 84 : 56));
        if (icon != null) v.setVisibility(View.GONE);
        v.setTextSize(chips ? 11 : 14);
        v.setTextColor(manual ? 0xFFA8C7FA : Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        cell.addView(v);
        TextView l = new TextView(getContext());
        l.setText(label);
        l.setTextSize(8);
        l.setTextColor(0xFFC8C8C8);
        l.setGravity(Gravity.CENTER);
        l.setSingleLine();
        cell.addView(l);
        cell.setContentDescription(label + " " + value);
        cell.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                chips ? LayoutParams.WRAP_CONTENT : dp(56), chips ? dp(44) : cellHeight);
        lp.setMargins(dp(3), dp(2), dp(3), dp(2));
        cell.setMinimumWidth(dp(chips ? 48 : 56));
        cell.setLayoutParams(lp);
        return cell;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
