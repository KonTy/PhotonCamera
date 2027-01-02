package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SavedCameraMode;
import com.particlesdevs.photoncamera.settings.SavedCameraModeStore;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.DragEventBuilder;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class MoreModesScreenTest {
    private ActivityController<Activity> activity;
    private CameraUIViewImpl owner;
    private SharedPreferences preferences;
    private MockedStatic<PreferenceKeys> keys;
    private MockedStatic<PhotonCamera> application;
    private MoreModesScreen screen;
    private AlertDialog dialog;
    private final AtomicBoolean allowed = new AtomicBoolean(true);

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class);
        activity.get().setTheme(androidx.appcompat.R.style.Theme_AppCompat);
        activity.setup();
        preferences = activity.get().getSharedPreferences("mode-manager-test", Context.MODE_PRIVATE);
        preferences.edit().putString("quick", "v1:PHOTO,VIDEO").commit();
        application = mockStatic(PhotonCamera.class);
        application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                activity.get().getString(call.getArgument(0)));
        keys = mockStatic(PreferenceKeys.class);
        keys.when(PreferenceKeys::getCameraModeOrdinal).thenReturn(CameraMode.PHOTO.ordinal());
        owner = mock(CameraUIViewImpl.class);
        when(owner.allowModeManagement()).thenAnswer(call -> allowed.get());
        when(owner.captureModeName(anyString())).thenAnswer(call -> call.getArgument(0));
        when(owner.quickModes()).thenAnswer(call -> QuickModeOrder.load(
                preferences.getString("quick", null), CameraMode.PHOTO));
        when(owner.customizeQuickModes(any())).thenAnswer(call ->
                allowed.get() && preferences.edit().putString("quick",
                        ((QuickModeOrder) call.getArgument(0)).save()).commit());
        when(owner.selectCaptureMode(anyString())).thenReturn(true);
        when(owner.activeModeIdentity()).thenReturn(CaptureModeIds.PHOTO);
        open();
    }

    @After public void teardown() {
        if (screen != null) screen.close();
        shadowOf(Looper.getMainLooper()).idle();
        if (keys != null) keys.close();
        if (application != null) application.close();
        activity.pause().stop().destroy();
    }

    private void open() {
        screen = new MoreModesScreen(owner, activity.get());
        screen.show();
        shadowOf(Looper.getMainLooper()).idle();
        dialog = (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private CameraModeGrid grid() {
        return dialog.findViewById(R.id.saved_mode_grid);
    }

    private View tile(CameraMode mode) {
        return grid().findViewWithTag(QuickModeOrder.idFor(mode));
    }

    private CameraModeGrid bar() {
        return dialog.findViewById(R.id.saved_mode_bar);
    }

    private CameraModeGrid pool() {
        return dialog.findViewById(R.id.saved_mode_available);
    }

    private void edit() {
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
    }

    private View add(String id) {
        return pool().findViewWithTag("add:" + id);
    }

    private View remove(String id) {
        return bar().findViewWithTag("remove:" + id);
    }

    private static String id(CameraMode mode) {
        return QuickModeOrder.idFor(mode);
    }

    private static DragEvent drop(CameraModeGrid.Entry entry, CameraModeGrid.Role source) {
        return DragEventBuilder.newBuilder().setAction(DragEvent.ACTION_DROP)
                .setLocalState(new CameraModeGrid.Drag(entry, source)).build();
    }

    private boolean perform(View tile, @StringRes int label) {
        String text = activity.get().getString(label);
        for (AccessibilityNodeInfo.AccessibilityAction action
                : tile.createAccessibilityNodeInfo().getActionList()) {
            if (text.contentEquals(String.valueOf(action.getLabel())))
                return tile.performAccessibilityAction(action.getId(), null);
        }
        return false;
    }

    private String quick() {
        return preferences.getString("quick", null);
    }

    @Test public void everyModeHasItsOwnCompactIconAndRotationTurnsContentInPlace() {
        assertEquals(R.drawable.ic_mode_night, CameraModeGrid.iconFor(CaptureModeIds.NIGHT));
        assertEquals(R.drawable.ic_mode_pano, CameraModeGrid.iconFor(CaptureModeIds.PANORAMA));
        assertEquals(R.drawable.ic_mode_saved, CameraModeGrid.iconFor("saved:x"));
        screen.applyRotation(90);
        shadowOf(Looper.getMainLooper()).idle();
        ViewGroup content = (ViewGroup) ((ViewGroup) tile(CameraMode.NIGHT)).getChildAt(0);
        assertEquals(90f, content.getRotation(), 0.01f);
    }

    @Test public void normalSelectionUsesTheCanonicalAdmissionAndRetiresTheClosedTile() {
        assertEquals(4, grid().getColumnCount());
        assertEquals(QuickModeOrder.availableIds().size(), grid().getChildCount());
        View night = tile(CameraMode.NIGHT);
        night.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        verify(owner).selectCaptureMode(CaptureModeIds.NIGHT);
        assertFalse(dialog.isShowing());
        assertFalse(night.performClick());
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void editorBoxHoldsQuickModesAndBadgesAddOrRemoveThem() {
        edit();
        assertEquals(View.GONE, grid().getVisibility());
        assertEquals(List.of(id(CameraMode.PHOTO), id(CameraMode.VIDEO)), tags(bar()));
        assertNull(remove(id(CameraMode.PHOTO)));
        assertNull(remove(id(CameraMode.VIDEO)));
        assertNull(pool().findViewWithTag(id(CameraMode.PHOTO)));
        assertTrue(add(id(CameraMode.NIGHT)).performClick());
        assertEquals("v3:built-in:photo,built-in:video,built-in:night", quick());
        assertEquals(id(CameraMode.NIGHT), bar().getChildAt(2).getTag());
        assertNull(pool().findViewWithTag(id(CameraMode.NIGHT)));
        assertTrue(remove(id(CameraMode.NIGHT)).performClick());
        assertEquals("v3:built-in:photo,built-in:video", quick());
        assertNotNull(pool().findViewWithTag(id(CameraMode.NIGHT)));
        screen.close();
        shadowOf(Looper.getMainLooper()).idle();
        open();
        edit();
        assertEquals("+", ((TextView) add(id(CameraMode.NIGHT))).getText().toString());
        assertTrue(pool().findViewWithTag(id(CameraMode.NIGHT)).performClick());
        assertEquals("v3:built-in:photo,built-in:video,built-in:night", quick());
        verify(owner, never()).selectCaptureMode(anyString());
    }

    @Test public void draggingBetweenBoxAndAvailablePersistsAndKeepsRequiredModes() {
        edit();
        CameraModeGrid.Entry night = new CameraModeGrid.Entry(id(CameraMode.NIGHT), "Night",
                false, false, true, true);
        CameraModeGrid.Entry photo = new CameraModeGrid.Entry(id(CameraMode.PHOTO), "Photo",
                true, true, true, true);
        assertTrue(bar().drag(drop(night, CameraModeGrid.Role.AVAILABLE)));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("v3:built-in:photo,built-in:video,built-in:night", quick());
        assertFalse(pool().drag(drop(photo, CameraModeGrid.Role.BAR)));
        assertTrue(pool().drag(drop(night, CameraModeGrid.Role.BAR)));
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("v3:built-in:photo,built-in:video", quick());
    }

    @Test public void accessibilityMovesReorderTheBoxWithoutDragging() {
        edit();
        add(id(CameraMode.NIGHT)).performClick();
        View night = bar().findViewWithTag(id(CameraMode.NIGHT));
        assertFalse(perform(night, R.string.mode_later));
        assertTrue(perform(night, R.string.mode_earlier));
        assertEquals("v3:built-in:photo,built-in:night,built-in:video", quick());
        assertFalse(perform(night, R.string.mode_earlier));
        assertEquals(id(CameraMode.NIGHT), bar().getChildAt(1).getTag());
        assertTrue(perform(bar().getChildAt(1), R.string.mode_earlier));
        assertEquals("v3:built-in:night,built-in:photo,built-in:video", quick());
        assertFalse(perform(bar().getChildAt(0), R.string.mode_earlier));
    }

    @Test public void captureOwnershipIsRecheckedAndDismissedPinCannotMutatePreferences() {
        allowed.set(false);
        tile(CameraMode.NIGHT).performClick();
        verify(owner, never()).selectCaptureMode(anyString());
        allowed.set(true);
        edit();
        View retired = add(id(CameraMode.NIGHT));
        allowed.set(false);
        retired.performClick();
        assertEquals("v1:PHOTO,VIDEO", preferences.getString("quick", null));
        screen.close();
        allowed.set(true);
        assertFalse(retired.performClick());
        assertEquals("v1:PHOTO,VIDEO", preferences.getString("quick", null));
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void addCurrentSettingsRechecksOwnershipAndPersistsNamedModeOnce() {
        SharedPreferences saved = activity.get().getSharedPreferences("saved-manager-test",
                Context.MODE_PRIVATE);
        SavedCameraModeStore store = new SavedCameraModeStore(saved);
        doAnswer(call -> {
            store.save(call.getArgument(0), CameraMode.NIGHT, "3", 0.593,
                    new SavedCameraMode.Manual(400, 4_000_000_000L, 0, 0, 6400),
                    Collections.emptyMap());
            return null;
        }).when(owner).saveCurrentMode(anyString());
        dialog.findViewById(R.id.saved_mode_add_current_action).performClick();
        AlertDialog names = (AlertDialog) ShadowDialog.getLatestDialog();
        EditText input = names.findViewById(android.R.id.edit);
        input.setText("  Night tripod  ");
        allowed.set(false);
        names.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(store.list().isEmpty());
        assertTrue(names.isShowing());
        assertNotNull(input.getError());
        verify(owner, never()).saveCurrentMode(anyString());
        allowed.set(true);
        View save = names.getButton(AlertDialog.BUTTON_POSITIVE);
        save.performClick();
        assertFalse(names.isShowing());
        assertFalse(save.performClick());
        assertEquals(1, new SavedCameraModeStore(saved).list().size());
        assertEquals("Night tripod", store.list().get(0).name());
        assertEquals(4_000_000_000L, store.list().get(0).manual().exposureNs(), 0);
        verify(owner, times(1)).saveCurrentMode("  Night tripod  ");
    }

    @Test public void closingManagerRetiresItsPendingSaveDialog() {
        dialog.findViewById(R.id.saved_mode_add_current_action).performClick();
        AlertDialog names = (AlertDialog) ShadowDialog.getLatestDialog();
        EditText input = names.findViewById(android.R.id.edit);
        input.setText("Retired");
        View save = names.getButton(AlertDialog.BUTTON_POSITIVE);
        screen.close();
        assertFalse(names.isShowing());
        assertFalse(save.performClick());
        verify(owner, never()).saveCurrentMode(anyString());
    }

    @Test public void savedTilesPinAndUnpinWithoutDeletingTheirSnapshot() {
        SavedCameraModeStore store = new SavedCameraModeStore(activity.get().getSharedPreferences(
                "saved-tile-test", Context.MODE_PRIVATE));
        SavedCameraMode snapshot = store.save("Tripod", CameraMode.NIGHT, "3", 0.593,
                new SavedCameraMode.Manual(400, 4_000_000_000L, 0, 0, 6400),
                Collections.emptyMap());
        when(owner.savedModes()).thenAnswer(call -> store.list());
        when(owner.pinSavedMode(anyString(), anyBoolean())).thenAnswer(call -> {
            store.pin(call.getArgument(0), call.getArgument(1));
            return true;
        });
        when(owner.selectSavedMode(snapshot.id())).thenReturn(true);
        screen.rebuild();
        String id = "saved:" + snapshot.id();
        assertNotNull(grid().findViewWithTag(id));
        edit();
        add(id).performClick();
        assertTrue(store.find(snapshot.id()).pinned());
        assertEquals(id, bar().getChildAt(2).getTag());
        assertFalse(perform(bar().getChildAt(2), R.string.mode_earlier));
        remove(id).performClick();
        assertFalse(store.find(snapshot.id()).pinned());
        assertEquals(snapshot, store.find(snapshot.id()));
        assertTrue(bar().drag(drop(new CameraModeGrid.Entry(id, "Tripod", false, false),
                CameraModeGrid.Role.AVAILABLE)));
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(store.find(snapshot.id()).pinned());
        assertEquals("v1:PHOTO,VIDEO", quick());
        remove(id).performClick();
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        grid().findViewWithTag(id).performClick();
        verify(owner).selectSavedMode(snapshot.id());
        assertFalse(dialog.isShowing());
    }

    @Test public void captureTilesUseStableIdentitiesAndReachHyperlapse() {
        for (String id : new String[]{CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING}) {
            View tile = grid().findViewWithTag(id);
            assertNotNull(tile);
            assertTrue(tile.performClick());
            verify(owner).selectCaptureMode(id);
            screen.close();
            open();
        }
    }

    @Test public void unavailableSlowMotionShowsReasonAndCannotBeSelectedOrNewlyPinned() {
        String reason = "Selected lens has no fixed 240 fps route";
        when(owner.captureModeUnavailableReason(CaptureModeIds.SLOW_MOTION)).thenReturn(reason);
        screen.rebuild();
        View slow = grid().findViewWithTag(CaptureModeIds.SLOW_MOTION);
        assertTrue(slow.getContentDescription().toString().contains(reason));
        assertTrue(slow.performClick()); // explains, does not select
        verify(owner, never()).selectCaptureMode(CaptureModeIds.SLOW_MOTION);
        edit();
        View unavailable = pool().findViewWithTag(CaptureModeIds.SLOW_MOTION);
        assertNull(add(CaptureModeIds.SLOW_MOTION));
        assertFalse(unavailable.performClick());
        assertFalse(unavailable.isLongClickable());
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void unavailableNightSkyShowsReasonAndCannotBeSelectedOrNewlyPinned() {
        String reason = "Insufficient storage for the bounded Night-sky plan";
        when(owner.captureModeUnavailableReason(CaptureModeIds.NIGHT_TIMELAPSE)).thenReturn(reason);
        screen.rebuild();
        View tile = grid().findViewWithTag(CaptureModeIds.NIGHT_TIMELAPSE);
        assertTrue(tile.getContentDescription().toString().contains(reason));
        assertTrue(tile.performClick());
        verify(owner, never()).selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE);
        edit();
        View unavailable = pool().findViewWithTag(CaptureModeIds.NIGHT_TIMELAPSE);
        assertNull(add(CaptureModeIds.NIGHT_TIMELAPSE));
        assertFalse(unavailable.performClick());
        assertFalse(unavailable.isLongClickable());
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void addedCaptureModesMoveAndRetiredTilesCannotChangeTheNewOrder() {
        edit();
        for (String id : new String[]{CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING}) {
            add(id).performClick();
            View tile = bar().findViewWithTag(id);
            assertTrue(perform(tile, R.string.mode_earlier));
            assertFalse(perform(tile, R.string.mode_earlier));
            assertEquals(1, owner.quickModes().displayIndex(id));
            remove(id).performClick();
            assertEquals(2, owner.quickModes().ids().size());
        }
    }

    private static List<Object> tags(ViewGroup grid) {
        List<Object> tags = new ArrayList<>();
        for (int index = 0; index < grid.getChildCount(); index++) tags.add(grid.getChildAt(index).getTag());
        return tags;
    }
}
