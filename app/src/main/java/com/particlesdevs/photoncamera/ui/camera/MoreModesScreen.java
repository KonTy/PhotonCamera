package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.view.Gravity;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.R;
import java.util.ArrayList;
import java.util.List;

final class MoreModesScreen {
    private final CameraUIViewImpl owner;
    private final Context context;
    private final CameraModeGrid grid;
    private final Button edit;
    private final AlertDialog dialog;
    private AlertDialog nameDialog;
    private boolean open;
    private boolean editing;

    MoreModesScreen(CameraUIViewImpl owner, Context context) {
        this.owner = owner;
        this.context = context;
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(12), dp(12), dp(12));
        Button add = new Button(context);
        add.setId(R.id.saved_mode_add_current_action);
        add.setText(R.string.saved_mode_add_current);
        add.setMinHeight(dp(48));
        add.setOnClickListener(view -> {
            if (!allowAction()) return;
            if (nameDialog != null && nameDialog.isShowing()) return;
            nameDialog = SavedModeNameDialog.show(context, name -> {
                if (!allowAction())
                    throw new IllegalStateException("Mode manager no longer owns saving");
                owner.saveCurrentMode(name);
                rebuild();
            });
        });
        content.addView(add, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        edit = new Button(context);
        edit.setId(R.id.saved_mode_edit_action);
        edit.setMinHeight(dp(48));
        edit.setOnClickListener(view -> {
            if (!allowAction()) return;
            editing = !editing;
            rebuild();
        });
        content.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView scroll = new ScrollView(context);
        grid = new CameraModeGrid(context);
        grid.setId(R.id.saved_mode_grid);
        scroll.addView(grid);
        content.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.mode_more_title)
                .setView(content)
                .setPositiveButton(R.string.mode_management_done, (ignored, which) -> close())
                .create();
        dialog.setOnDismissListener(ignored -> {
            open = false;
            dismissNameDialog();
            grid.retireModes();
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

    void close() {
        open = false;
        dismissNameDialog();
        grid.retireModes();
        dialog.dismiss();
    }

    private void dismissNameDialog() {
        if (nameDialog == null) return;
        SavedModeNameDialog.dismiss(nameDialog);
        nameDialog = null;
    }

    void rebuild() {
        edit.setText(editing ? R.string.mode_management_done : R.string.saved_mode_edit);
        List<CameraModeGrid.Entry> entries = new ArrayList<>();
        QuickModeOrder order = owner.quickModes();
        for (String id : QuickModeOrder.availableIds()) {
            String reason = owner.captureModeUnavailableReason(id);
            String label = owner.captureModeName(id);
            entries.add(new CameraModeGrid.Entry(id, reason == null ? label : label + "\n" + reason,
                    order.ids().contains(id), !order.removable(id), reason == null));
        }
        for (var mode : owner.savedModes()) {
            entries.add(new CameraModeGrid.Entry("saved:" + mode.id(), mode.name(),
                    mode.pinned(), false));
        }
        grid.showModes(entries, editing, new CameraModeGrid.Actions() {
            @Override public void select(String id) {
                if (!allowAction()) return;
                boolean selected = id.startsWith("saved:")
                        ? owner.selectSavedMode(id.substring(6))
                        : owner.selectCaptureMode(id);
                if (selected) close();
            }

            @Override public void pin(String id, boolean pinned) {
                if (!allowAction()) return;
                if (id.startsWith("saved:")) {
                    if (owner.pinSavedMode(id.substring(6), pinned)) rebuild();
                    return;
                }
                QuickModeOrder next = pinned ? owner.quickModes().placeBefore(id, null)
                        : owner.quickModes().remove(id);
                if (owner.customizeQuickModes(next)) {
                    rebuild();
                    grid.announceForAccessibility(context.getString(R.string.mode_management_updated));
                }
            }
        });
        String selected = owner.activeModeIdentity();
        for (int index = 0; index < grid.getChildCount(); index++) {
            View tile = grid.getChildAt(index);
            tile.setSelected(selected.equals(tile.getTag()));
            if (editing && order.ids().contains(tile.getTag()) && QuickModeOrder.available((String) tile.getTag())) {
                LinearLayout content = (LinearLayout) ((ViewGroup) tile).getChildAt(0);
                content.setPadding(dp(4), dp(52), dp(4), dp(56));
                addMove((FrameLayout) tile, (String) tile.getTag(), -1, order);
                addMove((FrameLayout) tile, (String) tile.getTag(), 1, order);
            }
        }
    }

    private void addMove(FrameLayout tile, String id, int direction, QuickModeOrder order) {
        TextView move = new TextView(context);
        move.setTag((direction < 0 ? "move-left:" : "move-right:") + id);
        move.setText(direction < 0 ? "<" : ">");
        move.setTextColor(android.graphics.Color.WHITE);
        move.setGravity(Gravity.CENTER);
        move.setTextSize(24);
        move.setBackgroundColor(0xff404348);
        move.setContentDescription(context.getString(direction < 0
                ? R.string.saved_mode_move_left : R.string.saved_mode_move_right, owner.captureModeName(id)));
        int destination = order.ids().indexOf(id) + direction;
        boolean enabled = destination >= 0 && destination < order.ids().size();
        move.setEnabled(enabled);
        if (enabled) move.setOnClickListener(view -> {
            if (!allowAction()) return;
            if (owner.customizeQuickModes(owner.quickModes().move(id, direction))) rebuild();
        });
        tile.addView(move, new FrameLayout.LayoutParams(dp(48), dp(48),
                Gravity.BOTTOM | (direction < 0 ? Gravity.START : Gravity.END)));
    }

    private boolean allowAction() {
        if (!open) {
            owner.modeManagementError("More screen is closed");
            return false;
        }
        return owner.allowModeManagement();
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
