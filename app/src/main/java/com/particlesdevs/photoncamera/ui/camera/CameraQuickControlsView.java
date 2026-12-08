package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.particlesdevs.photoncamera.R;

import java.util.List;

public final class CameraQuickControlsView extends LinearLayout {
    private CameraQuickSettings settings;
    private CameraQuickSettings.Field selected = CameraQuickSettings.Field.PIPELINE;
    private Runnable close;

    public CameraQuickControlsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setPadding(dp(6), dp(6), dp(6), dp(6));
        setBackgroundColor(ContextCompat.getColor(context, R.color.cam_panel_scrim));
        setClickable(true);
        setVisibility(GONE);
    }

    void bind(CameraQuickSettings settings, Runnable close) {
        this.settings = settings;
        this.close = close;
    }

    @Override public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (getParent() instanceof androidx.core.widget.NestedScrollView) {
            ((androidx.core.widget.NestedScrollView) getParent()).setVisibility(visibility);
        }
    }

    void show() {
        setVisibility(VISIBLE);
        refresh();
    }

    void refresh() {
        if (settings == null || getVisibility() != VISIBLE) return;
        removeAllViews();
        List<CameraQuickSettings.Entry> entries = settings.entries();
        CameraQuickSettings.Entry active = entries.get(0);
        for (CameraQuickSettings.Entry entry : entries) if (entry.field == selected) active = entry;
        selected = active.field;

        LinearLayout title = row();
        TextView heading = new TextView(getContext());
        heading.setText(active.field.title);
        heading.setTextColor(ContextCompat.getColor(getContext(), R.color.cam_on_surface));
        heading.setTextSize(13);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        title.addView(heading, new LayoutParams(0, dp(36), 1));
        MaterialButton dismiss = button(getContext().getString(R.string.quick_close));
        dismiss.setText("\u00d7");
        dismiss.setContentDescription(getContext().getString(R.string.quick_close));
        dismiss.setOnClickListener(v -> close.run());
        title.addView(dismiss, new LayoutParams(dp(48), dp(36)));
        addView(title);

        HorizontalScrollView values = new HorizontalScrollView(getContext());
        values.setHorizontalScrollBarEnabled(false);
        LinearLayout options = row();
        for (CameraQuickSettings.Choice choice : active.choices) {
            MaterialButton option = button(choice.label);
            option.setTag(choice.value);
            if (active.field == CameraQuickSettings.Field.PIPELINE) {
                if ("VIDEO".equals(choice.value)) {
                    option.setId(R.id.quick_capture_encoded_video);
                    option.setContentDescription(getContext().getString(R.string.quick_encoded_video_desc));
                } else if ("RAWVIDEO".equals(choice.value)) {
                    option.setId(R.id.quick_capture_raw_video);
                    option.setContentDescription(getContext().getString(R.string.quick_raw_video_desc));
                }
            }
            option.setEnabled(choice.enabled);
            if (!choice.enabled) option.setPaintFlags(option.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            option.setChecked(choice.value.equals(active.value));
            CameraQuickSettings.Field field = active.field;
            option.setOnClickListener(v -> {
                settings.select(field, choice.value);
                refresh();
            });
            options.addView(option, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)));
        }
        values.addView(options);
        addView(values);

        int columns = (entries.size() + 1) / 2;
        for (int r = 0; r < 2; r++) {
            LinearLayout tiles = row();
            for (int c = 0; c < columns; c++) {
                int index = r * columns + c;
                if (index >= entries.size()) break;
                CameraQuickSettings.Entry entry = entries.get(index);
                MaterialButton tile = button(getContext().getString(entry.field.title) + "\n" + entry.label());
                tile.setTag(entry.field);
                tile.setChecked(entry.field == selected);
                tile.setMaxLines(3);
                boolean editable = false;
                for (CameraQuickSettings.Choice choice : entry.choices) if (choice.enabled) editable = true;
                if (!editable) tile.setPaintFlags(tile.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
                tile.setContentDescription(getContext().getString(entry.field.title) + ": " + entry.label()
                        + (editable ? "" : ". " + getContext().getString(R.string.quick_unavailable)));
                if (entry.field == CameraQuickSettings.Field.PIPELINE) {
                    tile.setId(R.id.quick_pipeline_entry);
                    tile.setContentDescription(getContext().getString(R.string.quick_pipeline_desc));
                }
                tile.setOnClickListener(v -> {
                    selected = entry.field;
                    refresh();
                });
                LayoutParams params = new LayoutParams(0, dp(60), 1);
                params.setMargins(dp(1), dp(1), dp(1), dp(1));
                tiles.addView(tile, params);
            }
            addView(tiles);
        }
        TextView detail = new TextView(getContext());
        detail.setText(active.detail);
        detail.setTextColor(ContextCompat.getColor(getContext(), R.color.cam_on_surface));
        detail.setTextSize(10);
        detail.setMaxLines(3);
        addView(detail);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        return row;
    }

    private MaterialButton button(String text) {
        MaterialButton button = new MaterialButton(getContext());
        button.setText(text);
        button.setTextSize(10);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setInsetTop(0);
        button.setInsetBottom(0);
        button.setPadding(dp(4), dp(2), dp(4), dp(2));
        button.setCornerRadius(dp(6));
        button.setCheckable(true);
        int primary = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        int surface = ContextCompat.getColor(getContext(), R.color.cam_panel_scrim);
        int foreground = ContextCompat.getColor(getContext(), R.color.cam_on_surface);
        int onPrimary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary);
        int[][] states = {new int[]{android.R.attr.state_checked}, new int[]{}};
        button.setBackgroundTintList(new ColorStateList(states, new int[]{primary, surface}));
        button.setTextColor(new ColorStateList(states, new int[]{onPrimary, foreground}));
        return button;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
