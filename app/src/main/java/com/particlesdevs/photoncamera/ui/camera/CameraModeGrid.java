package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.particlesdevs.photoncamera.R;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

final class CameraModeGrid extends GridLayout {
    record Entry(String id, String label, boolean pinned, boolean required, boolean available) {
        Entry(String id, String label, boolean pinned, boolean required) {
            this(id, label, pinned, required, true);
        }
        Entry {
            if (id == null || id.trim().isEmpty() || label == null || label.trim().isEmpty())
                throw new IllegalArgumentException("Mode tiles need stable identities and readable labels");
            if (required && !pinned)
                throw new IllegalArgumentException("Required mode shortcuts cannot be unpinned");
        }
    }

    interface Actions {
        void select(String id);
        void pin(String id, boolean pinned);
    }

    CameraModeGrid(Context context) {
        super(context);
        setColumnCount(4);
        setUseDefaultMargins(false);
        setAlignmentMode(ALIGN_BOUNDS);
    }

    void showModes(List<Entry> entries, boolean editing, Actions actions) {
        Objects.requireNonNull(actions);
        Set<String> ids = new HashSet<>();
        for (Entry entry : entries) {
            if (!ids.add(entry.id()))
                throw new IllegalArgumentException("Duplicate mode tile identity");
        }
        retireModes();
        for (int index = 0; index < entries.size(); index++) {
            Entry entry = entries.get(index);
            FrameLayout tile = new FrameLayout(getContext());
            tile.setTag(entry.id());
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xff202124);
            background.setCornerRadius(dp(16));
            tile.setBackground(background);
            tile.setMinimumHeight(dp(112));
            tile.setContentDescription(entry.label());
            tile.setFocusable(!editing && entry.available());
            tile.setClickable(!editing && entry.available());
            if (!entry.available()) tile.setAlpha(0.5f);
            if (!editing && entry.available()) tile.setOnClickListener(view -> actions.select(entry.id()));

            LinearLayout content = new LinearLayout(getContext());
            content.setOrientation(LinearLayout.VERTICAL);
            content.setGravity(Gravity.CENTER);
            content.setPadding(dp(4), dp(editing ? 52 : 20), dp(4), dp(8));
            ImageView icon = new ImageView(getContext());
            icon.setImageResource(R.mipmap.ic_launcher);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            content.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            TextView label = new TextView(getContext());
            label.setText(entry.label());
            label.setTextColor(Color.WHITE);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(3);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            content.addView(label, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            tile.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            if (editing) {
                TextView pin = new TextView(getContext());
                pin.setText(entry.pinned() ? "-" : "+");
                pin.setTextColor(Color.WHITE);
                pin.setTextSize(24);
                pin.setGravity(Gravity.CENTER);
                pin.setBackgroundColor(0xff404348);
                pin.setContentDescription(getContext().getString(entry.required()
                        ? R.string.saved_mode_required
                        : entry.pinned() ? R.string.saved_mode_unpin : R.string.saved_mode_pin,
                        entry.label()));
                boolean mutable = !entry.required() && (entry.available() || entry.pinned());
                pin.setEnabled(mutable);
                pin.setFocusable(mutable);
                pin.setClickable(mutable);
                if (mutable)
                    pin.setOnClickListener(view -> actions.pin(entry.id(), !entry.pinned()));
                FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(dp(48), dp(48),
                        Gravity.TOP | Gravity.END);
                tile.addView(pin, position);
            }
            GridLayout.LayoutParams position = new GridLayout.LayoutParams(
                    GridLayout.spec(index / 4), GridLayout.spec(index % 4, 1f));
            position.width = 0;
            position.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            position.setMargins(dp(4), dp(4), dp(4), dp(4));
            addView(tile, position);
        }
    }

    void retireModes() {
        for (int index = 0; index < getChildCount(); index++) {
            ViewGroup retired = (ViewGroup) getChildAt(index);
            retired.setOnClickListener(null);
            retired.setClickable(false);
            for (int child = 0; child < retired.getChildCount(); child++) {
                retired.getChildAt(child).setOnClickListener(null);
                retired.getChildAt(child).setClickable(false);
            }
        }
        removeAllViews();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
