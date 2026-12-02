package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SavedCameraMode;
import com.particlesdevs.photoncamera.settings.SavedCameraModeStore;
import android.widget.EditText;
import java.util.Collections;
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

    private TextView pin(CameraMode mode) {
        return (TextView) ((ViewGroup) tile(mode)).getChildAt(1);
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

    @Test public void editPinAndUnpinPersistWithoutDeletingTheAvailableMode() {
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        assertFalse(pin(CameraMode.PHOTO).isEnabled());
        assertFalse(pin(CameraMode.PHOTO).performClick());
        pin(CameraMode.NIGHT).performClick();
        assertEquals("v2:built-in:photo,built-in:video,built-in:night", preferences.getString("quick", null));
        pin(CameraMode.NIGHT).performClick();
        assertEquals("v2:built-in:photo,built-in:video", preferences.getString("quick", null));
        assertNotNull(tile(CameraMode.NIGHT));
        screen.close();
        shadowOf(Looper.getMainLooper()).idle();
        open();
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        assertEquals("+", pin(CameraMode.NIGHT).getText().toString());
        pin(CameraMode.NIGHT).performClick();
        assertEquals("v2:built-in:photo,built-in:video,built-in:night", preferences.getString("quick", null));
        verify(owner, never()).selectCaptureMode(anyString());
    }

    @Test public void captureOwnershipIsRecheckedAndDismissedPinCannotMutatePreferences() {
        allowed.set(false);
        tile(CameraMode.NIGHT).performClick();
        verify(owner, never()).selectCaptureMode(anyString());
        allowed.set(true);
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        View retired = pin(CameraMode.NIGHT);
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
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        ((ViewGroup) grid().findViewWithTag(id)).getChildAt(1).performClick();
        assertTrue(store.find(snapshot.id()).pinned());
        ((ViewGroup) grid().findViewWithTag(id)).getChildAt(1).performClick();
        assertFalse(store.find(snapshot.id()).pinned());
        assertEquals(snapshot, store.find(snapshot.id()));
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
        assertFalse(slow.performClick());
        verify(owner, never()).selectCaptureMode(CaptureModeIds.SLOW_MOTION);
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        View pin = ((ViewGroup) grid().findViewWithTag(CaptureModeIds.SLOW_MOTION)).getChildAt(1);
        assertFalse(pin.isEnabled());
        assertFalse(pin.performClick());
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void unavailableNightSkyShowsReasonAndCannotBeSelectedOrNewlyPinned() {
        String reason = "Insufficient storage for the bounded Night-sky plan";
        when(owner.captureModeUnavailableReason(CaptureModeIds.NIGHT_TIMELAPSE)).thenReturn(reason);
        screen.rebuild();
        View tile = grid().findViewWithTag(CaptureModeIds.NIGHT_TIMELAPSE);
        assertTrue(tile.getContentDescription().toString().contains(reason));
        assertFalse(tile.performClick());
        verify(owner, never()).selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE);
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        View pin = ((ViewGroup) grid().findViewWithTag(CaptureModeIds.NIGHT_TIMELAPSE)).getChildAt(1);
        assertFalse(pin.isEnabled());
        assertFalse(pin.performClick());
        verify(owner, never()).customizeQuickModes(any());
    }

    @Test public void capturePinsMoveAndRetiredMoveButtonsCannotChangeTheNewOrder() {
        dialog.findViewById(R.id.saved_mode_edit_action).performClick();
        for (String id : new String[]{CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING}) {
            ((ViewGroup) grid().findViewWithTag(id)).getChildAt(1).performClick();
            View left = grid().findViewWithTag("move-left:" + id);
            assertTrue(left.performClick());
            assertFalse(left.performClick());
            assertEquals(1, owner.quickModes().displayIndex(id));
            ((ViewGroup) grid().findViewWithTag(id)).getChildAt(1).performClick();
            assertEquals(2, owner.quickModes().ids().size());
        }
    }
}
