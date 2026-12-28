package com.particlesdevs.photoncamera.ui.camera;

import android.animation.LayoutTransition;
import android.content.ClipData;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.StringRes;
import androidx.core.view.ViewCompat;
import com.particlesdevs.photoncamera.R;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Mode tiles in one of three roles: a plain picker, the quick-bar box whose tiles carry a
 * remove badge and can be dragged to reorder, or the available pool whose tiles carry an
 * add badge and can be dragged into the box.
 */
final class CameraModeGrid extends GridLayout {
    enum Role { BROWSE, BAR, AVAILABLE }

    record Entry(String id, String label, boolean pinned, boolean required, boolean available,
                 boolean reorderable, String note) {
        Entry(String id, String label, boolean pinned, boolean required, boolean available,
              boolean reorderable) {
            this(id, label, pinned, required, available, reorderable, null);
        }
        Entry(String id, String label, boolean pinned, boolean required, boolean available) {
            this(id, label, pinned, required, available, false);
        }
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
        default void move(String id, int direction) {}
        /** Pins {@code id} in front of the reorderable quick mode {@code before}, or last when null. */
        default void place(String id, String before) { pin(id, true); }
        default boolean startDrag(String id) { return true; }
    }

    record Drag(Entry entry, Role source) {}

    private int columns = 4;
    private int contentRotation;
    private final List<View> tiles = new ArrayList<>();
    private final List<View> displayed = new ArrayList<>();
    private List<Entry> entries = List.of();
    private Role role = Role.BROWSE;
    private Actions actions;
    private View placeholder;
    private int generation;

    CameraModeGrid(Context context) {
        super(context);
        setColumnCount(4);
        setUseDefaultMargins(false);
        setAlignmentMode(ALIGN_BOUNDS);
        setOnDragListener((view, event) -> drag(event));
    }

    /** Fixed quarter-width cells keep tile size stable however few modes a grid holds. */
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int inner = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int width = Math.max(0, inner / columns - dp(8));
        for (int child = 0; child < getChildCount(); child++)
            getChildAt(child).getLayoutParams().width = width;
        super.onMeasure(widthSpec, heightSpec);
    }

    void setColumns(int count) {
        if (count == columns) return;
        columns = count;
        setColumnCount(count);
        if (!entries.isEmpty()) showModes(entries, role, actions);
    }

    /** Turns icons and labels in place, as the rest of the camera controls do, leaving cells put. */
    void setContentRotation(int degrees) {
        contentRotation = degrees;
        for (View tile : tiles) {
            View content = ((ViewGroup) tile).getChildAt(0);
            content.animate().cancel();
            content.animate().rotation(degrees).setDuration(220).start();
        }
    }

    void showModes(List<Entry> entries, Role role, Actions actions) {
        Objects.requireNonNull(actions);
        Set<String> ids = new HashSet<>();
        for (Entry entry : entries) {
            if (!ids.add(entry.id()))
                throw new IllegalArgumentException("Duplicate mode tile identity");
        }
        retireModes();
        this.entries = List.copyOf(entries);
        this.role = role;
        this.actions = actions;
        styleContainer();
        for (Entry entry : entries) tiles.add(tile(entry));
        displayed.addAll(tiles);
        for (int index = 0; index < tiles.size(); index++) addView(tiles.get(index), cell(index));
    }

    void retireModes() {
        generation++;
        for (View tile : tiles) {
            ViewGroup retired = (ViewGroup) tile;
            retired.setOnClickListener(null);
            retired.setOnLongClickListener(null);
            retired.setClickable(false);
            ViewCompat.setAccessibilityDelegate(retired, null);
            for (int child = 0; child < retired.getChildCount(); child++) {
                retired.getChildAt(child).setOnClickListener(null);
                retired.getChildAt(child).setClickable(false);
            }
        }
        tiles.clear();
        displayed.clear();
        placeholder = null;
        removeAllViews();
    }

    private void styleContainer() {
        if (role == Role.BAR) {
            GradientDrawable box = new GradientDrawable();
            box.setColor(0xff2a3040);
            box.setStroke(dp(2), 0xffb4bfe6);
            box.setCornerRadius(dp(24));
            setBackground(box);
            setPadding(dp(8), dp(8), dp(8), dp(8));
            setMinimumHeight(dp(120));
            LayoutTransition transition = new LayoutTransition();
            transition.disableTransitionType(LayoutTransition.APPEARING);
            transition.disableTransitionType(LayoutTransition.DISAPPEARING);
            transition.disableTransitionType(LayoutTransition.CHANGE_APPEARING);
            transition.disableTransitionType(LayoutTransition.CHANGE_DISAPPEARING);
            transition.enableTransitionType(LayoutTransition.CHANGING);
            setLayoutTransition(transition);
        } else {
            setBackground(null);
            setPadding(0, 0, 0, 0);
            setMinimumHeight(0);
            setLayoutTransition(null);
        }
    }

    private View tile(Entry entry) {
        boolean editing = role != Role.BROWSE;
        int owner = generation;
        FrameLayout tile = new FrameLayout(getContext());
        tile.setTag(entry.id());
        tile.setBackground(editing ? rounded(0xff202124) : selectable());
        tile.setMinimumHeight(dp(editing ? 88 : 48));
        tile.setContentDescription(editing && entry.required()
                ? entry.label() + ", " + getContext().getString(R.string.mode_fixed)
                : entry.note() == null ? entry.label() : entry.label() + ", " + entry.note());
        
        tile.addView(content(entry, editing), new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                editing ? Gravity.TOP : Gravity.CENTER));

        boolean addable = role == Role.AVAILABLE && entry.available();
        boolean removable = role == Role.BAR && !entry.required();
        if (role == Role.BROWSE && entry.available()) {
            tile.setOnClickListener(view -> run(owner, () -> actions.select(entry.id())));
        } else if (role == Role.BROWSE && entry.note() != null) {
            // Never a dead tile: say what the mode still needs.
            tile.setOnClickListener(view -> run(owner, () ->
                    new android.app.AlertDialog.Builder(getContext())
                            .setTitle(entry.label()).setMessage(entry.note())
                            .setPositiveButton(android.R.string.ok, null).show()));
        } else if (addable) {
            tile.setOnClickListener(view -> run(owner, () -> actions.pin(entry.id(), true)));
        }
        if (addable || removable) {
            badge(tile, entry, addable, owner);
            accessibilityAction(tile, addable ? R.string.mode_add : R.string.mode_remove, owner,
                    () -> actions.pin(entry.id(), addable));
        }
        if (role == Role.BAR && entry.reorderable()) {
            int position = reorderablePosition(entry);
            if (position > 0)
                accessibilityAction(tile, R.string.mode_earlier, owner, () -> actions.move(entry.id(), -1));
            if (position < reorderableCount() - 1)
                accessibilityAction(tile, R.string.mode_later, owner, () -> actions.move(entry.id(), 1));
        }
        if (addable || removable || (role == Role.BAR && entry.reorderable())) {
            tile.setOnLongClickListener(view -> startDrag(tile, entry, owner));
        }
        tile.setFocusable(tile.isClickable() || tile.isLongClickable());
        return tile;
    }

    private LinearLayout content(Entry entry, boolean editing) {
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(2), dp(editing ? 20 : 3), dp(2), dp(editing ? 8 : 3));
        content.setRotation(contentRotation);
        ImageView icon = new ImageView(getContext());
        icon.setImageResource(iconFor(entry.id()));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int iconSize = dp(editing ? 30 : 18);
        content.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
        TextView label = new TextView(getContext());
        label.setText(entry.label().toUpperCase(java.util.Locale.getDefault()));
        label.setTextSize(11);
        label.setPadding(0, dp(editing ? 6 : 2), 0, 0);
        label.setTextColor(Color.WHITE);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(label, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (entry.note() != null) {
            TextView note = new TextView(getContext());
            note.setText(entry.note());
            note.setTextSize(8);
            note.setTextColor(0xFFB8B8B8);
            note.setGravity(Gravity.CENTER);
            note.setMaxLines(2);
            note.setEllipsize(android.text.TextUtils.TruncateAt.END);
            note.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            content.addView(note, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return content;
    }

    private void badge(FrameLayout tile, Entry entry, boolean add, int owner) {
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(0xff4d5b85);
        LayerDrawable target = new LayerDrawable(new GradientDrawable[]{circle});
        target.setLayerSize(0, dp(24), dp(24));
        target.setLayerGravity(0, Gravity.TOP | Gravity.END);
        target.setLayerInsetRelative(0, 0, dp(4), dp(4), 0);
        TextView badge = new TextView(getContext());
        badge.setTag((add ? "add:" : "remove:") + entry.id());
        badge.setText(add ? "+" : "\u2212");
        badge.setTextColor(Color.WHITE);
        badge.setTextSize(16);
        badge.setGravity(Gravity.CENTER);
        badge.setPaddingRelative(dp(20), dp(4), dp(4), dp(20));
        badge.setBackground(target);
        badge.setContentDescription(getContext().getString(
                add ? R.string.saved_mode_pin : R.string.saved_mode_unpin, entry.label()));
        badge.setOnClickListener(view -> run(owner, () -> actions.pin(entry.id(), add)));
        tile.addView(badge, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END));
    }

    private void accessibilityAction(View tile, @StringRes int label, int owner, Runnable action) {
        ViewCompat.addAccessibilityAction(tile, getContext().getString(label), (view, arguments) -> {
            if (owner != generation) return false;
            action.run();
            return true;
        });
    }

    private boolean startDrag(View tile, Entry entry, int owner) {
        if (owner != generation || !actions.startDrag(entry.id())) return true;
        boolean started = tile.startDragAndDrop(ClipData.newPlainText("camera-mode", entry.id()),
                new View.DragShadowBuilder(tile), new Drag(entry, role), 0);
        if (!started) com.particlesdevs.photoncamera.util.UserMessages.show(getContext(), R.string.mode_management_drag_error, Toast.LENGTH_SHORT);
        return true;
    }

    boolean drag(DragEvent event) {
        if (!(event.getLocalState() instanceof Drag drag) || role == Role.BROWSE || actions == null)
            return false;
        switch (event.getAction()) {
            case DragEvent.ACTION_DRAG_STARTED:
                return true;
            case DragEvent.ACTION_DRAG_ENTERED:
            case DragEvent.ACTION_DRAG_LOCATION:
                if (role == Role.BAR) preview(drag, event.getX(), event.getY());
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                if (role == Role.BAR) arrange(tiles);
                return true;
            case DragEvent.ACTION_DROP:
                return drop(drag);
            case DragEvent.ACTION_DRAG_ENDED:
                int owner = generation;
                post(() -> {
                    if (owner == generation) showModes(entries, role, actions);
                });
                return true;
            default:
                return false;
        }
    }

    private void preview(Drag drag, float x, float y) {
        View dragged = draggedView(drag);
        if (dragged == null) return;
        List<View> order = new ArrayList<>(displayed);
        int current = order.indexOf(dragged);
        order.remove(dragged);
        int index;
        if (!drag.entry().reorderable()) {
            index = current >= 0 ? current : order.size();
        } else {
            int hit = hit(x, y);
            int limit = 0;
            for (View view : order) if (entry(view) != null && entry(view).reorderable()) limit++;
            index = Math.min(hit >= 0 ? hit : current >= 0 ? current : limit, limit);
        }
        order.add(index, dragged);
        arrange(order);
    }

    private View draggedView(Drag drag) {
        if (drag.source() == Role.BAR) return findViewWithTag(drag.entry().id());
        if (placeholder == null) {
            GradientDrawable outline = new GradientDrawable();
            outline.setCornerRadius(dp(16));
            outline.setStroke(dp(2), 0x99ffffff, dp(6), dp(4));
            placeholder = new View(getContext());
            placeholder.setTag(drag);
            placeholder.setBackground(outline);
            placeholder.setMinimumHeight(dp(96));
            placeholder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        return placeholder;
    }

    /** Cell under the pointer from the grid geometry, so animating tiles cannot make it oscillate. */
    private int hit(float x, float y) {
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int rows = Math.max(1, (displayed.size() + columns - 1) / columns);
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) return -1;
        int column = clamp((int) ((x - getPaddingLeft()) * columns / width), columns - 1);
        if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) column = columns - 1 - column;
        int row = clamp((int) ((y - getPaddingTop()) * rows / height), rows - 1);
        return row * columns + column;
    }

    private static int clamp(int value, int max) {
        return Math.max(0, Math.min(value, max));
    }

    private void arrange(List<View> order) {
        if (placeholder != null && !order.contains(placeholder) && placeholder.getParent() == this)
            removeView(placeholder);
        displayed.clear();
        displayed.addAll(order);
        for (int index = 0; index < order.size(); index++) {
            View view = order.get(index);
            if (view.getParent() == this) view.setLayoutParams(cell(index));
            else addView(view, cell(index));
        }
    }

    private boolean drop(Drag drag) {
        Entry entry = drag.entry();
        int owner = generation;
        if (role == Role.AVAILABLE) {
            if (drag.source() != Role.BAR || entry.required()) return false;
            post(() -> run(owner, () -> actions.pin(entry.id(), false)));
            return true;
        }
        if (drag.source() == Role.BAR && !entry.reorderable()) return false;
        View dragged = draggedView(drag);
        String before = null;
        int at = displayed.indexOf(dragged);
        for (int index = at + 1; at >= 0 && index < displayed.size() && before == null; index++) {
            Entry next = entry(displayed.get(index));
            if (next != null && next.reorderable()) before = next.id();
        }
        String target = before;
        post(() -> run(owner, () -> actions.place(entry.id(), target)));
        return true;
    }

    private Entry entry(View view) {
        for (Entry entry : entries) if (entry.id().equals(view.getTag())) return entry;
        return null;
    }

    private int reorderablePosition(Entry target) {
        int position = 0;
        for (Entry entry : entries) {
            if (entry == target) return position;
            if (entry.reorderable()) position++;
        }
        return -1;
    }

    private int reorderableCount() {
        int count = 0;
        for (Entry entry : entries) if (entry.reorderable()) count++;
        return count;
    }

    private void run(int owner, Runnable action) {
        if (owner == generation) action.run();
    }

    private GridLayout.LayoutParams cell(int index) {
        GridLayout.LayoutParams position = new GridLayout.LayoutParams(
                GridLayout.spec(index / columns), GridLayout.spec(index % columns));
        position.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        position.setMargins(dp(4), dp(4), dp(4), dp(4));
        return position;
    }

    static int iconFor(String id) {
        if (id.startsWith("saved:")) return R.drawable.ic_mode_saved;
        switch (id) {
            case "built-in:photo": return R.drawable.ic_mode_photo;
            case "built-in:video": case "built-in:rawvideo": return R.drawable.ic_mode_video;
            case "built-in:night": return R.drawable.ic_mode_night;
            case "built-in:panorama": return R.drawable.ic_mode_pano;
            case "built-in:unlimited": case "built-in:motion": return R.drawable.ic_mode_pro;
            case "camera-timelapse": case "camera-night-sky-timelapse": case "camera-hyperlapse":
                return R.drawable.ic_mode_lapse;
            case "camera-slow-motion": case "camera-screen-off-recording": return R.drawable.ic_mode_slowmo;
            case "camera-super-steady": return R.drawable.ic_mode_steady;
            default: return R.drawable.ic_mode_photo;
        }
    }

    private android.graphics.drawable.StateListDrawable selectable() {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on = rounded(0x40ffffff);
        states.addState(new int[]{android.R.attr.state_selected}, on);
        states.addState(new int[]{android.R.attr.state_pressed}, on);
        states.addState(new int[]{}, rounded(0x00000000));
        return states;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(16));
        return background;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
