package com.particlesdevs.photoncamera.ui.camera;

import android.content.ClipData;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.view.DragEvent;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.util.Log;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Exercises the native screen's actual click/long-click/drag listener wiring on the JVM. */
public class MoreModesScreenTest {
    private final List<AutoCloseable> mocks = new ArrayList<>();
    private final List<View> views = new ArrayList<>();
    private final Map<View, CharSequence> labels = new IdentityHashMap<>();
    private final Map<View, CharSequence> descriptions = new IdentityHashMap<>();
    private final Map<View, View.OnClickListener> clicks = new IdentityHashMap<>();
    private final Map<View, View.OnLongClickListener> holds = new IdentityHashMap<>();
    private final Map<View, View.OnDragListener> drops = new IdentityHashMap<>();
    private final Map<View, Object> drags = new IdentityHashMap<>();
    private final AtomicInteger saved = new AtomicInteger(CameraMode.VIDEO.ordinal());
    private final AtomicReference<String> order = new AtomicReference<>("v1:PHOTO,VIDEO");
    private CameraUIViewImpl ui;
    private CaptureController capture;
    private CameraUIEventsListener controller;
    private HorizontalPicker picker;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<PhotonCamera> app;
    private AlertDialog dialog;
    private Context context;
    private boolean owned;

    @Before public void setup() throws Exception {
        mocks.add(mockStatic(Log.class));
        app = mockStatic(PhotonCamera.class);
        mocks.add(app);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> label(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
        mocks.add(preferences);
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenAnswer(call -> saved.get());
        preferences.when(PreferenceKeys::getQuickModes).thenAnswer(call -> order.get());
        preferences.when(() -> PreferenceKeys.setQuickModes(anyString())).thenAnswer(call -> {
            order.set(call.getArgument(0)); return null;
        });
        mocks.add(mockStatic(ViewCompat.class));
        MockedStatic<ClipData> clips = mockStatic(ClipData.class);
        mocks.add(clips);
        clips.when(() -> ClipData.newPlainText(any(), any())).thenReturn(mock(ClipData.class));
        context = mock(Context.class);
        Resources resources = mock(Resources.class);
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.density = 1f;
        when(context.getResources()).thenReturn(resources);
        when(resources.getDisplayMetrics()).thenReturn(metrics);
        when(context.getString(anyInt())).thenAnswer(call -> label(call.getArgument(0)));
        when(context.getString(anyInt(), any(), any())).thenAnswer(call ->
                call.getArgument(1) + ": " + call.getArgument(2));
        when(context.getString(anyInt(), any())).thenAnswer(call -> "selected: " + call.getArgument(1));
        mocks.add(mockConstruction(Button.class, (button, construction) -> wire(button)));
        mocks.add(mockConstruction(TextView.class, (text, construction) -> wire(text)));
        mocks.add(mockConstruction(LinearLayout.class, (layout, construction) -> wire(layout)));
        mocks.add(mockConstruction(ScrollView.class));
        mocks.add(mockConstruction(HorizontalScrollView.class));
        dialog = mock(AlertDialog.class);
        doAnswer(call -> {
            DialogInterface.OnDismissListener listener = call.getArgument(0);
            doAnswer(ignored -> { listener.onDismiss(dialog); return null; }).when(dialog).dismiss();
            return null;
        }).when(dialog).setOnDismissListener(any());
        mocks.add(mockConstruction(AlertDialog.Builder.class, (builder, construction) -> {
            when(builder.setTitle(anyInt())).thenReturn(builder);
            when(builder.setView(any(View.class))).thenReturn(builder);
            when(builder.setPositiveButton(anyInt(), any())).thenReturn(builder);
            when(builder.create()).thenReturn(dialog);
        }));
        capture = mock(CaptureController.class);
        when(capture.hasOwnedVideoAttempt()).thenAnswer(call -> owned);
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.captureController = capture;
        when(fragment.requireContext()).thenReturn(context);
        when(fragment.getString(anyInt())).thenAnswer(call -> label(call.getArgument(0)));
        when(fragment.getString(anyInt(), any())).thenAnswer(call -> "More: " + call.getArgument(1));
        ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        set(ui, "cameraFragment", fragment);
        set(ui, "mQuickModes", QuickModeOrder.load(order.get(), CameraMode.VIDEO));
        picker = mock(HorizontalPicker.class);
        set(ui, "mModePicker", picker);
        set(ui, "mLastPhotoMode", CameraMode.PHOTO);
        set(ui, "mLastVideoMode", CameraMode.VIDEO);
        controller = mock(CameraUIEventsListener.class);
        when(controller.onCameraModeChanged(any())).thenAnswer(call -> {
            saved.set(((CameraMode) call.getArgument(0)).ordinal()); return true;
        });
        ui.setCameraUIEventsListener(controller);
        doNothing().when(ui).initModeState(any());
        CaptureController.isProcessing = false;
    }

    @After public void cleanup() throws Exception {
        CaptureController.isProcessing = false;
        for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
    }

    private String label(int id) {
        Integer[] names = CameraMode.nameIds();
        for (CameraMode mode : CameraMode.values()) {
            if (names[mode.ordinal()] == id) return mode.name();
        }
        return "label-" + id;
    }

    private void set(Object target, String name, Object value) throws Exception {
        Field field = CameraUIViewImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private void wire(View view) {
        views.add(view);
        doAnswer(call -> { descriptions.put(view, call.getArgument(0)); return null; })
                .when(view).setContentDescription(any());
        if (view instanceof TextView) {
            doAnswer(call -> { labels.put(view, call.getArgument(0)); return null; })
                    .when((TextView) view).setText(any(CharSequence.class));
            doAnswer(call -> { labels.put(view, label(call.getArgument(0))); return null; })
                    .when((TextView) view).setText(anyInt());
        }
        doAnswer(call -> { clicks.put(view, call.getArgument(0)); return null; })
                .when(view).setOnClickListener(any());
        doAnswer(call -> { holds.put(view, call.getArgument(0)); return null; })
                .when(view).setOnLongClickListener(any());
        doAnswer(call -> { drops.put(view, call.getArgument(0)); return null; })
                .when(view).setOnDragListener(any());
        when(view.startDragAndDrop(any(), any(), any(), anyInt())).thenAnswer(call -> {
            drags.put(view, call.getArgument(2)); return true;
        });
    }

    private View latest(String text) {
        for (int i = views.size() - 1; i >= 0; i--) {
            View view = views.get(i);
            if (text.contentEquals(labels.getOrDefault(view, ""))) return view;
        }
        throw new AssertionError("Missing native view: " + text);
    }

    private View quickChip(String text) {
        for (View view : views) {
            if (view instanceof Button && drops.containsKey(view)
                    && text.contentEquals(labels.getOrDefault(view, ""))) return view;
        }

        throw new AssertionError("Missing quick chip: " + text);
    }

    private View action(CameraMode mode, int label) {
        String description = mode.name() + ": " + label(label);
        for (int i = views.size() - 1; i >= 0; i--) {
            View view = views.get(i);
            if (description.contentEquals(descriptions.getOrDefault(view, ""))) return view;
        }
        throw new AssertionError("Missing action: " + description);
    }

    private Object drag(View source) {
        assertTrue(holds.get(source).onLongClick(source));
        assertNotNull(drags.get(source));
        return drags.get(source);
    }

    private boolean drop(View target, Object token) {
        DragEvent event = mock(DragEvent.class);
        when(event.getLocalState()).thenReturn(token);
        when(event.getAction()).thenReturn(DragEvent.ACTION_DROP);
        return drops.get(target).onDrag(target, event);
    }

    private void showLegacyModes() {
        MoreModesScreen screen = new MoreModesScreen(ui, context);
        org.robolectric.util.ReflectionHelpers.setField(ui, "mMoreModes", screen);
        screen.show();
    }

    @Test public void legacyMoreScreenRetainsAllModesAndAccessibleNativeControls() {
        showLegacyModes();
        verify(dialog).show();
        verifyNoInteractions(controller);
        assertEquals(5, saved.get());
        assertEquals("v1:PHOTO,VIDEO", order.get());
        for (CameraMode mode : CameraMode.values()) {
            View button = latest(mode.name());
            assertTrue(clicks.containsKey(button));
            assertTrue(holds.containsKey(button));
            verify((Button) button).setMinHeight(48);
        }
        verify(latest("VIDEO")).setContentDescription("selected: VIDEO");
        assertNotNull(latest(label(R.string.mode_add)));
        assertNotNull(latest(label(R.string.mode_later)));
        assertNotNull(latest(label(R.string.mode_earlier)));
        assertFalse(labels.containsValue(label(R.string.mode_remove)));
    }

    @Test public void actualDragAddsReordersRemovesAndPersistsWithoutSelectingMode() {
        showLegacyModes();
        Object night = drag(latest("NIGHT"));
        assertTrue(drop(latest(label(R.string.mode_quick_end)), night));
        assertEquals("v1:PHOTO,VIDEO,NIGHT", order.get());
        Object video = drag(quickChip("VIDEO"));
        assertTrue(drop(quickChip("PHOTO"), video));
        assertEquals("v1:VIDEO,PHOTO,NIGHT", order.get());
        assertTrue(drop(latest(label(R.string.mode_available)), night));
        assertEquals("v1:VIDEO,PHOTO", order.get());
        verifyNoInteractions(controller);
        assertEquals(5, saved.get());
        assertTrue(QuickModeOrder.load(order.get(), CameraMode.VIDEO).modes().contains(CameraMode.PHOTO));
    }

    @Test public void fixedModesRejectActualRemovalDropAndForeignDrags() {
        showLegacyModes();
        for (CameraMode fixed : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            assertFalse(drop(latest(label(R.string.mode_available)), drag(quickChip(fixed.name()))));
            assertEquals("v1:PHOTO,VIDEO", order.get());
        }
        assertFalse(drop(latest(label(R.string.mode_available)), new Object()));
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        verifyNoInteractions(controller);
    }

    @Test public void nativeNonDragButtonsAddMoveAndRemoveWithNamedAccessibilityActions() {
        showLegacyModes();
        View add = latest(label(R.string.mode_add)); // Last optional mode is Night.
        verify(add).setContentDescription("NIGHT: " + label(R.string.mode_add));
        clicks.get(add).onClick(add);
        assertEquals("v1:PHOTO,VIDEO,NIGHT", order.get());
        View earlier = action(CameraMode.NIGHT, R.string.mode_earlier);
        verify(earlier).setContentDescription("NIGHT: " + label(R.string.mode_earlier));
        clicks.get(earlier).onClick(earlier);
        assertEquals("v1:PHOTO,NIGHT,VIDEO", order.get());
        View later = action(CameraMode.NIGHT, R.string.mode_later);
        clicks.get(later).onClick(later);
        assertEquals("v1:PHOTO,VIDEO,NIGHT", order.get());
        View remove = latest(label(R.string.mode_remove));
        clicks.get(remove).onClick(remove);
        assertEquals("v1:PHOTO,VIDEO", order.get());
        verifyNoInteractions(controller);
    }

    @Test public void nativeMoreModeClickUsesAdmissionAndClosesOnlyAfterAcceptance() {
        showLegacyModes();
        View raw = latest("RAWVIDEO");
        clicks.get(raw).onClick(raw);
        assertEquals(1, saved.get());
        verify(controller, times(1)).onCameraModeChanged(CameraMode.RAWVIDEO);
        verify(dialog).dismiss();
        verify(picker, atLeastOnce()).setSelectedItem(1);
        assertEquals("v1:PHOTO,VIDEO", order.get());
    }

    @Test public void closingOwnerBlocksOpenScreenEditsDropsAndSelection() {
        showLegacyModes();
        Object night = drag(latest("NIGHT"));
        owned = true;
        assertFalse(drop(latest(label(R.string.mode_quick_end)), night));
        View add = latest(label(R.string.mode_add));
        clicks.get(add).onClick(add);
        View raw = latest("RAWVIDEO");
        clicks.get(raw).onClick(raw);
        assertEquals("v1:PHOTO,VIDEO", order.get());
        assertEquals(5, saved.get());
        verifyNoInteractions(controller);
        verify(dialog, never()).dismiss();
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
    }

    @Test public void processingAndDestructionCannotUseStaleScreenActions() {
        showLegacyModes();
        View add = latest(label(R.string.mode_add));
        CaptureController.isProcessing = true;
        clicks.get(add).onClick(add);
        assertEquals("v1:PHOTO,VIDEO", order.get());
        CaptureController.isProcessing = false;
        ui.destroy();
        verify(dialog).dismiss();
        clicks.get(add).onClick(add);
        View raw = latest("RAWVIDEO");
        clicks.get(raw).onClick(raw);
        assertEquals("v1:PHOTO,VIDEO", order.get());
        verifyNoInteractions(controller);
    }

    @Test public void failedPreferenceWriteDoesNotRebuildOrPretendCustomizationSucceeded() {
        showLegacyModes();
        preferences.when(() -> PreferenceKeys.setQuickModes(anyString())).thenAnswer(call -> null);
        clearInvocations(picker);
        View add = latest(label(R.string.mode_add));
        clicks.get(add).onClick(add);
        assertEquals("v1:PHOTO,VIDEO", ui.quickModes().save());
        verify(picker, never()).setValues(any());
        app.verify(() -> PhotonCamera.showToast(R.string.mode_management_save_error));
    }

    @Test public void dismissedNavigationRejectsLateClicksAndDragDrops() {
        showLegacyModes();
        View add = latest(label(R.string.mode_add));
        Object night = drag(latest("NIGHT"));
        View target = latest(label(R.string.mode_quick_end));
        dialog.dismiss();
        clicks.get(add).onClick(add);
        assertFalse(drop(target, night));
        assertEquals("v1:PHOTO,VIDEO", order.get());
        verifyNoInteractions(controller);
    }

    @Test public void rejectedNativeDragProvidesExplicitNonDragAlternative() {
        showLegacyModes();
        View source = latest("NIGHT");
        when(source.startDragAndDrop(any(), any(), any(), anyInt())).thenReturn(false);
        assertTrue(holds.get(source).onLongClick(source));
        app.verify(() -> PhotonCamera.showToast(R.string.mode_management_drag_error));
        assertEquals("v1:PHOTO,VIDEO", order.get());
    }
}
