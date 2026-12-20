package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.Color;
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
    public static final int MANUAL = 0xFFFFD54F;
    private LinearLayout row;
    private boolean vertical;
    private final boolean chips;
    private List<ControlDescriptor> items = List.of();
    private Map<ControlDescriptor.BindingKey, ControlBinding> bindings = Map.of();
    private Consumer<ControlDescriptor> onTap;
    private Runnable onAllAuto;
    private String selectedId;
    private View lastTapped;
    private int cellHeight = Math.round(48 * getResources().getDisplayMetrics().density);

    /** Cell height that fits {@code count} rows into {@code available} px, never above the nominal 48 dp. */
    public static int fitCellHeight(int available, int count, int marginPx, int minPx, int maxPx) {
        if (count <= 0 || available <= 0) return maxPx;
        return Math.max(minPx, Math.min(maxPx, available / count - marginPx));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (!vertical || chips || row == null) return;
        float dp = getResources().getDisplayMetrics().density;
        int fit = fitCellHeight(h, row.getChildCount(), Math.round(4 * dp), Math.round(40 * dp), Math.round(48 * dp));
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
        row.setGravity(chips && !vertical ? Gravity.START | Gravity.CENTER_VERTICAL : Gravity.CENTER);
        if (vertical) {
            ScrollView scroll = new ScrollView(getContext());
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(row, new ViewGroup.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            addView(scroll, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        } else {
            HorizontalScrollView scroll = new HorizontalScrollView(getContext());
            scroll.setHorizontalScrollBarEnabled(false);
            scroll.setFillViewport(!chips);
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

    private java.util.function.Consumer<Boolean> onManualChanged;

    /** Notified on every render with whether any visible cell holds a manual value. */
    public void setOnManualChanged(java.util.function.Consumer<Boolean> c) { onManualChanged = c; }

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

    /** Preserve touch targets between DOWN and UP while the sensor publishes auto values. */
    public void updateValues() {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof LinearLayout cell)
                    || !(cell.getTag() instanceof ControlDescriptor d) || !d.adjustable()) continue;
            ControlBinding b = bindings.get(d.binding);
            boolean manual = d.autoCapable && !b.isAuto();
            String state = manual ? ", manual" : d.autoCapable ? ", auto" : "";
            if (!cell.getContentDescription().toString().endsWith(state)) { render(); return; }
            String value = valueText(d, b);
            if (cell.getChildAt(0) instanceof TextView text && !value.contentEquals(text.getText())) {
                text.setText(value);
                cell.setContentDescription(d.label + " " + value + state);
            }
        }
    }

    public void render() {
        if (vertical && !chips && getHeight() > 0) {
            int count = onAllAuto != null ? 1 : 0;
            for (ControlDescriptor d : items) {
                ControlBinding b = bindings.get(d.binding);
                if (b != null && b.available()) count++;
            }
            cellHeight = fitCellHeight(getHeight(), count, dp(4), dp(36), dp(48));
        }
        row.removeAllViews();
        boolean anyManual = false;
        for (ControlDescriptor d : items) {
            ControlBinding b = bindings.get(d.binding);
            if (b == null || !b.available()) continue;
            boolean manual = d.autoCapable && !b.isAuto();
            anyManual |= manual;
            String value = valueText(d, b);
            View cell = item(value, d.label, iconFor(d, b, manual), manual, d.id.equals(selectedId), b.stateDescription() != null ? ", " + b.stateDescription() : manual ? ", manual" : d.autoCapable ? ", auto" : "", v -> {
                lastTapped = v;
                if (onTap != null) onTap.accept(d);
            });
            cell.setTag(d);
            row.addView(cell);
        }
        if (onManualChanged != null) onManualChanged.accept(anyManual);
        if (onAllAuto != null) row.addView(item("AUTO", "ALL AUTO", autoIcon(), false, false, "", v -> onAllAuto.run()));
    }

    private android.graphics.drawable.Drawable autoIcon() {
        android.graphics.drawable.Drawable icon = androidx.core.content.ContextCompat.getDrawable(
                getContext(), com.particlesdevs.photoncamera.R.drawable.ic_r4_auto);
        if (icon != null) { icon = icon.mutate(); icon.setTint(Color.WHITE); }
        return icon;
    }

    private android.graphics.drawable.Drawable iconFor(ControlDescriptor d, ControlBinding b, boolean manual) {
        android.graphics.drawable.Drawable icon = b.icon();
        if (icon == null && d.iconRes != 0) {
            icon = androidx.core.content.ContextCompat.getDrawable(getContext(), d.iconRes);
            if (icon != null) icon = icon.mutate();
        }
        if (icon != null) icon.setTint(manual ? MANUAL : Color.WHITE);
        return icon;
    }

    private View item(String value, String label, android.graphics.drawable.Drawable icon, boolean manual, boolean selected, String state, OnClickListener click) {
        LinearLayout cell = new LinearLayout(getContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER);
        int pad = dp(chips ? 4 : 3);
        cell.setPadding(pad, dp(2), pad, dp(2));
        // Flat cells for both bars; the active cell gets a thin underline, not a pill.
        if (selected) {
            android.graphics.drawable.LayerDrawable bg = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[]{
                            new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
                            new android.graphics.drawable.ColorDrawable(0xFFA8C7FA)});
            bg.setLayerGravity(1, Gravity.BOTTOM);
            bg.setLayerHeight(1, dp(2));
            cell.setBackground(bg);
        }
        boolean iconOnly = chips && icon != null;
        TextView v = new FitText(getContext(), 8, chips ? 10 : 18);
        v.setText(value);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setTextColor(manual ? MANUAL : Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        if (!chips) {
            v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            v.setTextSize(18);
        } else {
            v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            v.setTextSize(10);
        }
        if (iconOnly) v.setVisibility(View.GONE);
        else cell.addView(v, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT,
                chips ? LayoutParams.WRAP_CONTENT : 0, chips ? 0 : 1));
        if (icon != null) {
            android.widget.ImageView iv = new android.widget.ImageView(getContext());
            iv.setImageDrawable(icon);
            int size = dp(iconOnly ? 28 : chips ? 16 : 20);
            if (iconOnly) cell.addView(iv, 0, new LinearLayout.LayoutParams(size, size));
            else cell.addView(iv, new LinearLayout.LayoutParams(size, size));
        } else {
            TextView l = new FitText(getContext(), 6, chips ? 8 : 11);
            l.setText(label);
            l.setTextSize(chips ? 8 : 11);
            l.setTextColor(0xFFC8C8C8);
            l.setGravity(Gravity.CENTER);
            l.setSingleLine();
            cell.addView(l, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        cell.setContentDescription(label + " " + value + state);
        cell.setOnClickListener(click);
        LinearLayout.LayoutParams lp = chips
                ? new LinearLayout.LayoutParams(dp(iconOnly ? 56 : 64), dp(48))
                : new LinearLayout.LayoutParams(dp(64), cellHeight);
        lp.setMargins(dp(chips ? 0 : 3), dp(2), dp(chips ? 0 : 3), dp(2));
        cell.setMinimumWidth(dp(chips ? 48 : 64));
        cell.setLayoutParams(lp);
        return cell;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    /** Single-line text that shrinks (never below minSp) until it fits its measured width. */
    static final class FitText extends TextView {
        private final float minSp, maxSp;

        FitText(android.content.Context c, float minSp, float maxSp) {
            super(c);
            this.minSp = minSp;
            this.maxSp = maxSp;
        }

        @Override
        protected void onMeasure(int w, int h) {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, maxSp);
            super.onMeasure(w, h);
            int avail = getMeasuredWidth() - getPaddingLeft() - getPaddingRight();
            CharSequence t = getText();
            float sp = maxSp;
            while (avail > 0 && sp > minSp && getPaint().measureText(t, 0, t.length()) > avail) {
                sp -= 0.5f;
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp);
            }
            super.onMeasure(w, h);
        }
    }
}
