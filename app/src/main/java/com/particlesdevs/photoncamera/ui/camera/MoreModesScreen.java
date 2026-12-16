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
    private final Button add;
    private final AlertDialog dialog;
    private AlertDialog nameDialog;
    private boolean open;
    private boolean editing;

    MoreModesScreen(CameraUIViewImpl owner, Context context) {
        this.owner = owner;
        this.context = context;
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(12));
        android.graphics.drawable.GradientDrawable panel = new android.graphics.drawable.GradientDrawable();
        panel.setColor(0xcc2b2b2e);
        panel.setCornerRadius(dp(28));
        content.setBackground(panel);
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        add = pill(R.id.saved_mode_add_current_action);
        add.setText(R.string.saved_mode_add_current);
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
        header.addView(add, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        edit = pill(R.id.saved_mode_edit_action);
        edit.setOnClickListener(view -> {
            if (!allowAction()) return;
            editing = !editing;
            rebuild();
        });
        header.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(header, matchWidth());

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
        dialog = new AlertDialog.Builder(context).setView(content).create();
        dialog.setCanceledOnTouchOutside(true);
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
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(android.view.Gravity.BOTTOM);
            window.setDimAmount(0.35f);
        }
        applyLayout();
        applyRotation(owner.uiRotationDegrees());
    }

    /** Called when the phone turns; the panel stays put and its icons and labels turn in place. */
    void applyRotation(int degrees) {
        grid.setContentRotation(degrees);
        bar.setContentRotation(degrees);
        pool.setContentRotation(degrees);
        edit.animate().rotation(degrees).setDuration(220).start();
        add.animate().rotation(degrees).setDuration(220).start();
    }

    private void applyLayout() {
        var config = context.getResources().getConfiguration();
        boolean landscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        // Fit more compact browse tiles without shrinking the edit and drag targets.
        grid.setColumns(Math.max(3, Math.min(landscape ? 9 : 5, (config.screenWidthDp - 24) / 68)));
        bar.setColumns(landscape ? 6 : 4);
        pool.setColumns(landscape ? 6 : 4);
    }

    private Button pill(int id) {
        Button pill = new Button(context);
        pill.setId(id);
        pill.setAllCaps(false);
        pill.setMinHeight(dp(48));
        pill.setMinimumWidth(dp(96));
        pill.setTextColor(android.graphics.Color.WHITE);
        android.graphics.drawable.GradientDrawable shape = new android.graphics.drawable.GradientDrawable();
        shape.setColor(0xff5a5a5e);
        shape.setCornerRadius(dp(24));
        pill.setBackground(shape);
        return pill;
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
        applyLayout();
        QuickModeOrder order = owner.quickModes();
        Map<String, CameraModeGrid.Entry> entries = new LinkedHashMap<>();
        for (String id : QuickModeOrder.availableIds()) {
            String reason = owner.captureModeUnavailableReason(id);
            String label = owner.captureModeName(id);
            entries.put(id, new CameraModeGrid.Entry(id, label,
                    order.ids().contains(id), !order.removable(id), reason == null,
                    QuickModeOrder.available(id), reason));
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
