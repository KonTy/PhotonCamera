package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.os.Looper;
import android.view.DragEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.DragEventBuilder;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class CameraModeGridTest {
    private static final CameraModeGrid.Entry PHOTO = quick("PHOTO", true);
    private static final CameraModeGrid.Entry NIGHT = quick("NIGHT", false);
    private static final CameraModeGrid.Entry VIDEO = quick("VIDEO", true);
    private static final CameraModeGrid.Entry SAVED = new CameraModeGrid.Entry("saved:1", "Mine", true, false);
    private static final CameraModeGrid.Entry PANORAMA =
            new CameraModeGrid.Entry("PANORAMA", "Panorama", false, false, true, true);
    private static final CameraModeGrid.Entry UNSUPPORTED =
            new CameraModeGrid.Entry("RAW", "Raw\nNot supported", false, false, false, true);

    private final List<String> events = new ArrayList<>();
    private final CameraModeGrid.Actions actions = new CameraModeGrid.Actions() {
        public void select(String id) { events.add("select:" + id); }
        public void pin(String id, boolean pinned) { events.add("pin:" + id + ":" + pinned); }
        public void move(String id, int direction) { events.add("move:" + id + ":" + direction); }
        public void place(String id, String before) { events.add("place:" + id + ":" + before); }
    };

    @Test public void browseTilesSelectAvailableModesWithoutBadges() {
        CameraModeGrid grid = grid(CameraModeGrid.Role.BROWSE, PHOTO, UNSUPPORTED, SAVED);
        assertEquals(4, grid.getColumnCount());
        assertTrue(grid.getChildAt(2).performClick());
        assertFalse(grid.getChildAt(1).isClickable());
        assertNull(grid.findViewWithTag("remove:saved:1"));
        assertEquals(List.of("select:saved:1"), events);
    }

    @Test public void barBadgesRemoveOnlyOptionalModes() {
        CameraModeGrid bar = grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO, SAVED);
        assertNull(bar.findViewWithTag("remove:PHOTO"));
        assertNull(bar.findViewWithTag("remove:VIDEO"));
        assertTrue(bar.findViewWithTag("remove:NIGHT").performClick());
        assertTrue(bar.findViewWithTag("remove:saved:1").performClick());
        assertTrue(bar.getChildAt(0).getContentDescription().toString().endsWith("Always in quick bar"));
        assertEquals(List.of("pin:NIGHT:false", "pin:saved:1:false"), events);
    }

    @Test public void availableTilesAddByBadgeOrTapAndUnavailableModesStayGreyed() {
        CameraModeGrid pool = grid(CameraModeGrid.Role.AVAILABLE, PANORAMA, UNSUPPORTED);
        assertTrue(pool.findViewWithTag("add:PANORAMA").performClick());
        assertTrue(pool.getChildAt(0).performClick());
        View unsupported = pool.getChildAt(1);
        assertNull(pool.findViewWithTag("add:RAW"));
        assertFalse(unsupported.isClickable());
        assertFalse(unsupported.isLongClickable());
        // Foreground is never alpha-faded; unavailable tiles are simply inert.
        assertEquals(1f, unsupported.getAlpha(), 0f);
        assertEquals(List.of("pin:PANORAMA:true", "pin:PANORAMA:true"), events);
    }

    @Test public void accessibilityActionsAddRemoveAndMoveWithoutDragging() {
        CameraModeGrid bar = grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO, SAVED);
        assertFalse(hasAction(bar.getChildAt(0), "Move earlier"));
        assertFalse(hasAction(bar.getChildAt(0), "Remove from quick bar"));
        assertFalse(hasAction(bar.getChildAt(2), "Move later"));
        assertFalse(hasAction(bar.getChildAt(3), "Move earlier"));
        assertTrue(perform(bar.getChildAt(1), "Move earlier"));
        assertTrue(perform(bar.getChildAt(1), "Move later"));
        assertTrue(perform(bar.getChildAt(1), "Remove from quick bar"));
        CameraModeGrid pool = grid(CameraModeGrid.Role.AVAILABLE, PANORAMA);
        assertTrue(perform(pool.getChildAt(0), "Add to quick bar"));
        assertEquals(List.of("move:NIGHT:-1", "move:NIGHT:1", "pin:NIGHT:false", "pin:PANORAMA:true"), events);
    }

    @Test public void draggingWithinTheBoxPlacesBeforeTheTileItLandsInFrontOf() {
        CameraModeGrid bar = laidOut(grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO, SAVED));
        CameraModeGrid.Drag drag = new CameraModeGrid.Drag(NIGHT, CameraModeGrid.Role.BAR);
        assertTrue(bar.drag(event(DragEvent.ACTION_DRAG_STARTED, drag, 0)));
        assertTrue(bar.drag(event(DragEvent.ACTION_DRAG_LOCATION, drag, 10)));
        assertEquals(List.of("NIGHT", "PHOTO", "VIDEO", "saved:1"), onScreen(bar));
        assertTrue(bar.drag(event(DragEvent.ACTION_DROP, drag, 10)));
        idle();
        assertEquals(List.of("place:NIGHT:PHOTO"), events);
    }

    @Test public void draggingAnAvailableModeIntoTheBoxStopsBeforeSavedModes() {
        CameraModeGrid bar = laidOut(grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO, SAVED));
        CameraModeGrid.Drag drag = new CameraModeGrid.Drag(PANORAMA, CameraModeGrid.Role.AVAILABLE);
        bar.drag(event(DragEvent.ACTION_DRAG_LOCATION, drag, 250));
        assertEquals(List.of("PHOTO", "NIGHT", "drop", "VIDEO", "saved:1"), onScreen(bar));
        assertTrue(bar.drag(event(DragEvent.ACTION_DROP, drag, 250)));
        bar.drag(event(DragEvent.ACTION_DRAG_LOCATION, drag, 395));
        bar.drag(event(DragEvent.ACTION_DROP, drag, 395));
        idle();
        assertEquals(List.of("place:PANORAMA:VIDEO", "place:PANORAMA:null"), events);
        bar.drag(event(DragEvent.ACTION_DRAG_ENDED, drag, 0));
        idle();
        assertEquals(List.of("PHOTO", "NIGHT", "VIDEO", "saved:1"), onScreen(bar));
    }

    @Test public void droppingOnAvailableRemovesOptionalModesButNeverRequiredOnes() {
        CameraModeGrid pool = laidOut(grid(CameraModeGrid.Role.AVAILABLE, PANORAMA));
        assertFalse(pool.drag(event(DragEvent.ACTION_DROP,
                new CameraModeGrid.Drag(PHOTO, CameraModeGrid.Role.BAR), 10)));
        assertFalse(pool.drag(event(DragEvent.ACTION_DROP,
                new CameraModeGrid.Drag(PANORAMA, CameraModeGrid.Role.AVAILABLE), 10)));
        assertTrue(pool.drag(event(DragEvent.ACTION_DROP,
                new CameraModeGrid.Drag(NIGHT, CameraModeGrid.Role.BAR), 10)));
        assertTrue(pool.drag(event(DragEvent.ACTION_DROP,
                new CameraModeGrid.Drag(SAVED, CameraModeGrid.Role.BAR), 10)));
        idle();
        assertEquals(List.of("pin:NIGHT:false", "pin:saved:1:false"), events);
    }

    @Test public void tilesKeepQuarterWidthWhenTheBoxHoldsFewModes() {
        CameraModeGrid bar = laidOut(grid(CameraModeGrid.Role.BAR, PHOTO, VIDEO));
        onScreen(bar);
        for (int index = 0; index < bar.getChildCount(); index++) {
            View tile = bar.getChildAt(index);
            assertTrue(tile.getWidth() > 0 && tile.getWidth() <= 100);
            assertTrue(tile.getRight() <= bar.getPaddingLeft() + 200);
        }
    }

    @Test public void savedModesInTheBoxCannotBeReorderedAmongQuickModes() {
        CameraModeGrid bar = laidOut(grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO, SAVED));
        CameraModeGrid.Drag drag = new CameraModeGrid.Drag(SAVED, CameraModeGrid.Role.BAR);
        bar.drag(event(DragEvent.ACTION_DRAG_LOCATION, drag, 10));
        assertEquals(List.of("PHOTO", "NIGHT", "VIDEO", "saved:1"), onScreen(bar));
        assertFalse(bar.drag(event(DragEvent.ACTION_DROP, drag, 10)));
        idle();
        assertTrue(events.isEmpty());
    }

    @Test public void staleTilesAndPostedDropsCannotActAfterRebuild() {
        CameraModeGrid bar = laidOut(grid(CameraModeGrid.Role.BAR, PHOTO, NIGHT, VIDEO));
        View old = bar.findViewWithTag("remove:NIGHT");
        bar.drag(event(DragEvent.ACTION_DROP, new CameraModeGrid.Drag(NIGHT, CameraModeGrid.Role.BAR), 10));
        bar.showModes(List.of(PHOTO, VIDEO), CameraModeGrid.Role.BAR, actions);
        idle();
        assertFalse(old.performClick());
        assertTrue(events.isEmpty());
    }

    private CameraModeGrid grid(CameraModeGrid.Role role, CameraModeGrid.Entry... entries) {
        CameraModeGrid grid = new CameraModeGrid(RuntimeEnvironment.getApplication());
        grid.showModes(List.of(entries), role, actions);
        return grid;
    }

    private static CameraModeGrid laidOut(CameraModeGrid grid) {
        Activity host = Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root = new FrameLayout(host);
        root.addView(grid, new FrameLayout.LayoutParams(
                400 + grid.getPaddingLeft() + grid.getPaddingRight(),
                200 + grid.getPaddingTop() + grid.getPaddingBottom()));
        host.setContentView(root);
        idle();
        return grid;
    }

    private static List<String> onScreen(CameraModeGrid grid) {
        idle();
        grid.measure(View.MeasureSpec.makeMeasureSpec(grid.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(grid.getHeight(), View.MeasureSpec.EXACTLY));
        grid.layout(grid.getLeft(), grid.getTop(), grid.getRight(), grid.getBottom());
        List<View> views = new ArrayList<>();
        for (int index = 0; index < grid.getChildCount(); index++) views.add(grid.getChildAt(index));
        views.sort(Comparator.comparingInt(View::getTop).thenComparingInt(View::getLeft));
        List<String> tags = new ArrayList<>();
        for (View view : views) tags.add(view.getTag() instanceof String tag ? tag : "drop");
        return tags;
    }

    private static DragEvent event(int action, CameraModeGrid.Drag drag, float x) {
        return DragEventBuilder.newBuilder().setAction(action).setLocalState(drag)
                .setX(x + 8).setY(20).build();
    }

    private static boolean hasAction(View tile, String label) {
        return actionId(tile, label) != 0;
    }

    private static boolean perform(View tile, String label) {
        return tile.performAccessibilityAction(actionId(tile, label), null);
    }

    private static int actionId(View tile, String label) {
        AccessibilityNodeInfo info = tile.createAccessibilityNodeInfo();
        for (AccessibilityNodeInfo.AccessibilityAction action : info.getActionList())
            if (label.contentEquals(String.valueOf(action.getLabel()))) return action.getId();
        return 0;
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static CameraModeGrid.Entry quick(String id, boolean required) {
        String label = id.charAt(0) + id.substring(1).toLowerCase();
        return new CameraModeGrid.Entry(id, label, true, required, true, true);
    }
}
