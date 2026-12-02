package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.R;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MoreModesScreen {
    private static final String SAVED = "saved:";
    private final CameraUIViewImpl owner;
    private final Context context;
    private final CameraModeGrid grid;
    private final CameraModeGrid bar;
    private final CameraModeGrid pool;
    private final LinearLayout editor;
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
        content.addView(add, matchWidth());
        edit = new Button(context);
        edit.setId(R.id.saved_mode_edit_action);
        edit.setMinHeight(dp(48));
        edit.setOnClickListener(view -> {
            if (!allowAction()) return;
            editing = !editing;
            rebuild();
        });
        content.addView(edit, matchWidth());

        LinearLayout modes = new LinearLayout(context);
        modes.setOrientation(LinearLayout.VERTICAL);
        grid = new CameraModeGrid(context);
        grid.setId(R.id.saved_mode_grid);
        modes.addView(grid, matchWidth());
        editor = new LinearLayout(context);
        editor.setOrientation(LinearLayout.VERTICAL);
        editor.addView(heading(R.string.mode_edit_hint), matchWidth());
        bar = new CameraModeGrid(context);
        bar.setId(R.id.saved_mode_bar);
        bar.setContentDescription(context.getString(R.string.mode_quick_access));
        editor.addView(bar, matchWidth());
        editor.addView(heading(R.string.mode_available), matchWidth());
        pool = new CameraModeGrid(context);
        pool.setId(R.id.saved_mode_available);
        editor.addView(pool, matchWidth());
        modes.addView(editor, matchWidth());
        ScrollView scroll = new ScrollView(context);
        scroll.addView(modes);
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
            retireGrids();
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
        retireGrids();
        dialog.dismiss();
    }

    private void dismissNameDialog() {
        if (nameDialog == null) return;
        SavedModeNameDialog.dismiss(nameDialog);
        nameDialog = null;
    }

    void rebuild() {
        edit.setText(editing ? R.string.mode_management_done : R.string.saved_mode_edit);
        QuickModeOrder order = owner.quickModes();
        Map<String, CameraModeGrid.Entry> entries = new LinkedHashMap<>();
        for (String id : QuickModeOrder.availableIds()) {
            String reason = owner.captureModeUnavailableReason(id);
            String label = owner.captureModeName(id);
            entries.put(id, new CameraModeGrid.Entry(id, reason == null ? label : label + "\n" + reason,
                    order.ids().contains(id), !order.removable(id), reason == null,
                    QuickModeOrder.available(id)));
        }
        for (var mode : owner.savedModes()) {
            entries.put(SAVED + mode.id(), new CameraModeGrid.Entry(SAVED + mode.id(), mode.name(),
                    mode.pinned(), false));
        }
        grid.setVisibility(editing ? View.GONE : View.VISIBLE);
        editor.setVisibility(editing ? View.VISIBLE : View.GONE);
        retireGrids();
        if (!editing) {
            grid.showModes(new ArrayList<>(entries.values()), CameraModeGrid.Role.BROWSE, actions);
            String selected = owner.activeModeIdentity();
            for (int index = 0; index < grid.getChildCount(); index++) {
                View tile = grid.getChildAt(index);
                tile.setSelected(selected.equals(tile.getTag()));
            }
            return;
        }
        List<CameraModeGrid.Entry> pinned = new ArrayList<>();
        for (String id : order.ids()) {
            CameraModeGrid.Entry entry = entries.remove(id);
            if (entry != null) pinned.add(entry);
        }
        for (var entry : new ArrayList<>(entries.values())) {
            if (entry.pinned()) pinned.add(entries.remove(entry.id()));
        }
        bar.showModes(pinned, CameraModeGrid.Role.BAR, actions);
        pool.showModes(new ArrayList<>(entries.values()), CameraModeGrid.Role.AVAILABLE, actions);
    }

    private final CameraModeGrid.Actions actions = new CameraModeGrid.Actions() {
        @Override public void select(String id) {
            if (!allowAction()) return;
            boolean selected = id.startsWith(SAVED)
                    ? owner.selectSavedMode(id.substring(SAVED.length()))
                    : owner.selectCaptureMode(id);
            if (selected) close();
        }

        @Override public void pin(String id, boolean pinned) {
            if (!allowAction()) return;
            if (id.startsWith(SAVED)) {
                if (owner.pinSavedMode(id.substring(SAVED.length()), pinned)) updated();
                return;
            }
            QuickModeOrder order = owner.quickModes();
            customize(pinned ? order.placeBefore(id, null) : order.remove(id));
        }

        @Override public void move(String id, int direction) {
            if (!allowAction()) return;
            customize(owner.quickModes().move(id, direction));
        }

        @Override public void place(String id, String before) {
            if (id.startsWith(SAVED)) {
                pin(id, true);
                return;
            }
            if (!allowAction()) return;
            QuickModeOrder next = owner.quickModes().placeBefore(id, before);
            if (next.ids().equals(owner.quickModes().ids())) rebuild();
            else customize(next);
        }

        @Override public boolean startDrag(String id) {
            return allowAction();
        }
    };

    private void customize(QuickModeOrder next) {
        if (owner.customizeQuickModes(next)) updated();
    }

    private void updated() {
        rebuild();
        bar.announceForAccessibility(context.getString(R.string.mode_management_updated));
    }

    private void retireGrids() {
        grid.retireModes();
        bar.retireModes();
        pool.retireModes();
    }

    private TextView heading(@StringRes int text) {
        TextView heading = new TextView(context);
        heading.setText(text);
        heading.setTextColor(android.graphics.Color.WHITE);
        heading.setPadding(dp(4), dp(16), dp(4), dp(8));
        return heading;
    }

    private static LinearLayout.LayoutParams matchWidth() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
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
