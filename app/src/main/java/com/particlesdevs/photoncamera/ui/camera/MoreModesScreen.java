package com.particlesdevs.photoncamera.ui.camera;

import android.content.ClipData;
import android.content.Context;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import java.util.List;

/** Native navigation surface; selecting, editing and dragging share the UI's live guard. */
final class MoreModesScreen {
    private final CameraUIViewImpl owner;
    private final Context context;
    private final LinearLayout content;
    private final AlertDialog dialog;
    private boolean open;

    private static final class ModeDrag {
        final MoreModesScreen screen;
        final CameraMode mode;
        ModeDrag(MoreModesScreen screen, CameraMode mode) {
            this.screen = screen;
            this.mode = mode;
        }
    }

    MoreModesScreen(CameraUIViewImpl owner, Context context) {
        this.owner = owner;
        this.context = context;
        content = column();
        int padding = dp(16);
        content.setPadding(padding, padding, padding, padding);
        dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.mode_more_title)
                .setView(content)
                .setPositiveButton(R.string.mode_management_done, (ignored, which) -> close())
                .create();
        dialog.setOnDismissListener(ignored -> {
            open = false;
            owner.moreModesClosed(this);
        });
    }

    void show() {
        open = true;
        rebuild();
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    void close() { dialog.dismiss(); }

    void rebuild() {
        content.removeAllViews();
        text(content, R.string.mode_quick_access, true);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        LinearLayout quick = new LinearLayout(context);
        quick.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(quick);
        content.addView(scroll);
        drop(scroll, null, false);
        List<CameraMode> modes = owner.quickModes().modes();
        for (CameraMode mode : modes) {
            Button chip = modeButton(mode);
            quick.addView(chip);
            drop(chip, mode, false);
        }
        Button end = button(context.getString(R.string.mode_quick_end));
        quick.addView(end);
        end.setOnClickListener(v -> content.announceForAccessibility(
                context.getString(R.string.mode_management_help)));
        drop(end, null, false);
        TextView available = text(content, R.string.mode_available, true);
        drop(available, null, true);
        ScrollView availableScroll = new ScrollView(context);
        LinearLayout availableModes = column();
        availableScroll.addView(availableModes);
        content.addView(availableScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        text(availableModes, R.string.mode_management_help, false);
        for (CameraMode mode : CameraMode.values()) {
            LinearLayout row = column();
            availableModes.addView(row);
            row.addView(modeButton(mode));
            int index = modes.indexOf(mode);
            if (index < 0) {
                action(row, mode, R.string.mode_add,
                        () -> change(owner.quickModes().placeBefore(mode, null)));
            } else {
                if (owner.quickModes().removable(mode)) {
                    action(row, mode, R.string.mode_remove,
                            () -> change(owner.quickModes().remove(mode)));
                } else {
                    text(row, R.string.mode_fixed, false);
                }
                if (index > 0) action(row, mode, R.string.mode_earlier,
                        () -> change(owner.quickModes().move(mode, -1)));
                if (index < modes.size() - 1) action(row, mode, R.string.mode_later,
                        () -> change(owner.quickModes().move(mode, 1)));
            }
            drop(row, null, true);
        }
    }

    private Button modeButton(CameraMode mode) {
        String name = owner.modeName(mode);
        Button button = button(name);
        boolean selected = mode.ordinal() == PreferenceKeys.getCameraModeOrdinal();
        button.setSelected(selected);
        if (selected) button.setContentDescription(
                context.getString(R.string.mode_selected_desc, name));
        button.setOnClickListener(v -> {
            if (allowAction() && owner.selectMoreMode(mode)) close();
        });
        button.setOnLongClickListener(v -> {
            if (!allowAction()) return true;
            boolean started = v.startDragAndDrop(ClipData.newPlainText("capture-mode", mode.name()),
                    new View.DragShadowBuilder(v), new ModeDrag(this, mode), 0);
            if (!started) owner.modeManagementError("Android rejected mode drag",
                    R.string.mode_management_drag_error);
            return true;
        });
        return button;
    }

    private void action(LinearLayout row, CameraMode mode, int label, Runnable action) {
        Button button = button(context.getString(label));
        button.setContentDescription(context.getString(R.string.mode_action_desc,
                owner.modeName(mode), context.getString(label)));
        button.setOnClickListener(v -> {
            if (allowAction()) action.run();
        });
        row.addView(button);
    }

    private boolean change(QuickModeOrder next) {
        if (owner.customizeQuickModes(next)) {
            rebuild();
            content.announceForAccessibility(context.getString(R.string.mode_management_updated));
            return true;
        }
        return false;
    }

    private void drop(View target, CameraMode before, boolean remove) {
        target.setOnDragListener((v, event) -> {
            if (!(event.getLocalState() instanceof ModeDrag)) return false;
            ModeDrag drag = (ModeDrag) event.getLocalState();
            if (drag.screen != this || !open) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_STARTED:
                    return true;
                case DragEvent.ACTION_DRAG_ENTERED:
                    v.setAlpha(0.6f);
                    return true;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    v.setAlpha(1f);
                    return true;
                case DragEvent.ACTION_DROP:
                    v.setAlpha(1f);
                    if (!owner.allowModeManagement()) return false;
                    if (remove && !owner.quickModes().removable(drag.mode)) {
                        owner.modeManagementError("Photo and Video cannot be removed",
                                R.string.mode_management_fixed_error);
                        return false;
                    }

                    return change(remove ? owner.quickModes().remove(drag.mode)
                            : owner.quickModes().placeBefore(drag.mode, before));
                default:
                    return true;
            }
        });
    }

    private boolean allowAction() {
        if (!open) {
            owner.modeManagementError("More screen is closed");
            return false;
        }
        return owner.allowModeManagement();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private Button button(String label) {
        Button button = new Button(context);
        button.setText(label);
        button.setMinHeight(dp(48));
        return button;
    }

    private TextView text(LinearLayout parent, int label, boolean heading) {
        TextView text = new TextView(context);
        text.setText(label);
        text.setPadding(0, dp(12), 0, dp(12));
        text.setMinHeight(dp(48));
        ViewCompat.setAccessibilityHeading(text, heading);
        parent.addView(text);
        return text;
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
