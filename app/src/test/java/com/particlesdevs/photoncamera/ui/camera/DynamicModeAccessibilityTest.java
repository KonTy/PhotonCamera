package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.util.Log;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real picker/helper/AndroidX provider code; only Android framework primitives are mocked. */
public class DynamicModeAccessibilityTest {
    private final List<AutoCloseable> mocks = new ArrayList<>();
    private final ArrayDeque<Runnable> posts = new ArrayDeque<>();
    private final List<String> selections = new ArrayList<>();
    private final Map<AccessibilityNodeInfoCompat, NodeState> nodes = new IdentityHashMap<>();
    private final AtomicInteger scroll = new AtomicInteger();
    private HorizontalPicker picker;
    private Class<?> helperType;

    private static final class NodeState {
        CharSequence description;
        Rect parent, screen;
        int actions;
        boolean enabled, clickable, focusable, focused, accessibilityFocused, selected, visible;
    }

    @Before public void setup() throws Exception {
        mocks.add(mockStatic(Log.class));
        mocks.add(mockStatic(ViewCompat.class));
        mocks.add(mockConstruction(Rect.class, (rect, construction) -> {
            if (construction.arguments().size() == 4) {
                rect.left = (int) construction.arguments().get(0);
                rect.top = (int) construction.arguments().get(1);
                rect.right = (int) construction.arguments().get(2);
                rect.bottom = (int) construction.arguments().get(3);
            }
            doAnswer(call -> { copy(call.getArgument(0), rect); return null; }).when(rect).set(any(Rect.class));
            doAnswer(call -> {
                int x = call.getArgument(0), y = call.getArgument(1);
                rect.left += x; rect.right += x; rect.top += y; rect.bottom += y;
                return null;
            }).when(rect).offset(anyInt(), anyInt());
        }));
        MockedStatic<AccessibilityNodeInfoCompat> nodeFactory = mockStatic(AccessibilityNodeInfoCompat.class);
        mocks.add(nodeFactory);
        nodeFactory.when(AccessibilityNodeInfoCompat::obtain).thenAnswer(call -> node());
        nodeFactory.when(() -> AccessibilityNodeInfoCompat.obtain(any(AccessibilityNodeInfoCompat.class)))
                .thenAnswer(call -> call.getArgument(0));
        MockedStatic<MotionEvent> motion = mockStatic(MotionEvent.class);
        mocks.add(motion);
        MotionEvent exit = mock(MotionEvent.class);
        when(exit.getAction()).thenReturn(MotionEvent.ACTION_HOVER_EXIT);
        motion.when(() -> MotionEvent.obtain(anyLong(), anyLong(), anyInt(), anyFloat(), anyFloat(), anyInt()))
                .thenReturn(exit);
        Context context = mock(Context.class);
        AccessibilityManager manager = mock(AccessibilityManager.class);
        when(context.getSystemService(Context.ACCESSIBILITY_SERVICE)).thenReturn(manager);
        when(context.getString(anyInt())).thenReturn("Mode no longer available");
        when(manager.isEnabled()).thenReturn(true);
        when(manager.isTouchExplorationEnabled()).thenReturn(true);
        picker = mock(HorizontalPicker.class, CALLS_REAL_METHODS);
        when(picker.getContext()).thenReturn(context);
        android.content.res.Resources resources = mock(android.content.res.Resources.class);
        android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
        metrics.scaledDensity = 1f;
        metrics.density = 1f;
        when(resources.getDisplayMetrics()).thenReturn(metrics);
        when(picker.getResources()).thenReturn(resources);
        when(picker.isEnabled()).thenReturn(true);
        when(picker.isFocused()).thenReturn(true);
        when(picker.getWidth()).thenReturn(1440);
        when(picker.getHeight()).thenReturn(117);
        when(picker.getScrollX()).thenAnswer(call -> scroll.get());
        doAnswer(call -> { scroll.set(call.getArgument(0)); return null; })
                .when(picker).scrollTo(anyInt(), anyInt());
        when(picker.post(any())).thenAnswer(call -> { posts.add(call.getArgument(0)); return true; });
        android.text.TextPaint paint = mock(android.text.TextPaint.class);
        when(paint.getTextSize()).thenReturn(40f);
        when(paint.measureText(any(CharSequence.class), anyInt(), anyInt())).thenReturn(100f);
        set(picker, HorizontalPicker.class, "textPaint", paint);
        set(picker, HorizontalPicker.class, "values", new CharSequence[]{"PHOTO", "VIDEO", "NIGHT", "More"});
        set(picker, HorizontalPicker.class, "itemWidth", 299);
        set(picker, HorizontalPicker.class, "sideItems", 2);
        helperType = Class.forName(HorizontalPicker.class.getName() + "$PickerTouchHelper");
        Constructor<?> constructor = helperType.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        // The same regression can reproduce against the frozen pre-correction helper.
        Object helper;
        if (constructor.getParameterCount() == 1) {
            helper = constructor.newInstance(picker);
        } else {
            helper = constructor.newInstance(picker, 0, 4);
            set(picker, HorizontalPicker.class, "nextVirtualId", 4);
        }
        set(picker, HorizontalPicker.class, "touchHelper", helper);
        picker.setOnItemSelectedListener(index -> selections.add(picker.getValues()[index].toString()));
        picker.setSelectedItem(1);
    }

    @After public void cleanup() throws Exception {
        for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
    }

    private static void copy(Rect from, Rect to) {
        to.left = from.left; to.top = from.top; to.right = from.right; to.bottom = from.bottom;
    }

    private AccessibilityNodeInfoCompat node() {
        AccessibilityNodeInfoCompat node = mock(AccessibilityNodeInfoCompat.class);
        NodeState state = new NodeState();
        nodes.put(node, state);
        doAnswer(call -> { state.description = call.getArgument(0); return null; })
                .when(node).setContentDescription(any());
        when(node.getContentDescription()).thenAnswer(call -> state.description);
        doAnswer(call -> { state.parent = call.getArgument(0); return null; })
                .when(node).setBoundsInParent(any());
        doAnswer(call -> { state.screen = call.getArgument(0); return null; })
                .when(node).setBoundsInScreen(any());
        doAnswer(call -> { copy(state.parent, call.getArgument(0)); return null; })
                .when(node).getBoundsInParent(any());
        doAnswer(call -> { copy(state.screen, call.getArgument(0)); return null; })
                .when(node).getBoundsInScreen(any());
        doAnswer(call -> { state.actions |= (int) call.getArgument(0); return null; })
                .when(node).addAction(anyInt());
        when(node.getActions()).thenAnswer(call -> state.actions);
        when(node.removeAction(any())).thenAnswer(call -> {
            Object action = call.getArgument(0);
            if (action == AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_FOCUS) state.actions &= ~1;
            if (action == AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLEAR_FOCUS) state.actions &= ~2;
            if (action == AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_ACCESSIBILITY_FOCUS) state.actions &= ~64;
            if (action == AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLEAR_ACCESSIBILITY_FOCUS) state.actions &= ~128;
            return true;
        });
        doAnswer(call -> { state.enabled = call.getArgument(0); return null; }).when(node).setEnabled(anyBoolean());
        doAnswer(call -> { state.clickable = call.getArgument(0); return null; }).when(node).setClickable(anyBoolean());
        doAnswer(call -> { state.focusable = call.getArgument(0); return null; }).when(node).setFocusable(anyBoolean());
        when(node.isFocusable()).thenAnswer(call -> state.focusable);
        doAnswer(call -> { state.focused = call.getArgument(0); return null; }).when(node).setFocused(anyBoolean());
        doAnswer(call -> { state.accessibilityFocused = call.getArgument(0); return null; })
                .when(node).setAccessibilityFocused(anyBoolean());
        doAnswer(call -> { state.selected = call.getArgument(0); return null; }).when(node).setSelected(anyBoolean());
        doAnswer(call -> { state.visible = call.getArgument(0); return null; }).when(node).setVisibleToUser(anyBoolean());
        return node;
    }

    private void set(Object target, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private ExploreByTouchHelper helper() throws Exception {
        Field field = HorizontalPicker.class.getDeclaredField("touchHelper");
        field.setAccessible(true);
        return (ExploreByTouchHelper) field.get(picker);
    }

    private Object invoke(ExploreByTouchHelper helper, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = helperType.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(helper, args);
    }

    private List<Integer> visible(ExploreByTouchHelper helper) throws Exception {
        List<Integer> ids = new ArrayList<>();
        invoke(helper, "getVisibleVirtualViews", new Class<?>[]{List.class}, ids);
        return ids;
    }

    private AccessibilityNodeProviderCompat provider(ExploreByTouchHelper helper) {
        return helper.getAccessibilityNodeProvider(picker);
    }

    private void flush() { while (!posts.isEmpty()) posts.remove().run(); }

    private void unavailable(AccessibilityNodeInfoCompat node) {
        assertNotNull(node);
        NodeState state = nodes.get(node);
        assertEquals("Mode no longer available", state.description);
        assertEquals(0, state.parent.left);
        assertEquals(0, state.parent.right);
        assertEquals(0, state.screen.left);
        assertEquals(0, state.screen.right);
        assertFalse(state.enabled);
        assertFalse(state.clickable);
        assertFalse(state.focusable);
        assertFalse(state.focused);
        assertFalse(state.accessibilityFocused);
        assertFalse(state.selected);
        assertFalse(state.visible);
        assertEquals(0, state.actions);
    }

    @Test public void videoCenteredThreeEntryPrefetchEnumeratesOnlyActualCurrentCells() throws Exception {
        when(picker.getWidth()).thenReturn(1495);
        picker.setValues(new CharSequence[]{"PHOTO", "VIDEO", "More"});
        picker.setSelectedItem(1);
        ExploreByTouchHelper current = helper();
        List<Integer> ids = visible(current);
        assertEquals(3, ids.size());
        List<CharSequence> descriptions = new ArrayList<>();
        for (int id : ids) descriptions.add(nodes.get(provider(current).createAccessibilityNodeInfo(id)).description);
        assertEquals(Arrays.asList("PHOTO", "VIDEO", "More"), descriptions);
        assertEquals(ids.get(1).intValue(), (int) invoke(current, "getVirtualViewAt",
                new Class<?>[]{float.class, float.class}, 720f, 58f));
    }

    @Test public void removedCachedIdAndOldProviderPopulateTruthfulInertNodesAndEvents() throws Exception {
        ExploreByTouchHelper old = helper();
        AccessibilityNodeProviderCompat cached = provider(old);
        picker.setValues(new CharSequence[]{"PHOTO", "VIDEO", "More"});
        unavailable(cached.createAccessibilityNodeInfo(3));
        unavailable(provider(helper()).createAccessibilityNodeInfo(3));
        AccessibilityEvent event = mock(AccessibilityEvent.class);
        invoke(old, "onPopulateEventForVirtualView",
                new Class<?>[]{int.class, AccessibilityEvent.class}, 3, event);
        verify(event).setContentDescription("Mode no longer available");
        verify(event).setEnabled(false);
        assertTrue(visible(old).isEmpty());
    }

    @Test public void sameLengthReorderCannotReuseOldIdsOrDispatchAnotherMode() throws Exception {
        AccessibilityNodeProviderCompat cached = provider(helper());
        HashSet<Integer> previous = new HashSet<>(visible(helper()));
        picker.setValues(new CharSequence[]{"VIDEO", "PHOTO", "NIGHT", "More"});
        picker.setSelectedItem(1);
        assertFalse(cached.performAction(0, AccessibilityNodeInfoCompat.ACTION_CLICK, null));
        assertFalse(provider(helper()).performAction(0, AccessibilityNodeInfoCompat.ACTION_CLICK, null));
        HashSet<Integer> overlap = new HashSet<>(visible(helper()));
        overlap.retainAll(previous);
        assertTrue(overlap.isEmpty());
        int video = visible(helper()).get(0);
        assertTrue(provider(helper()).performAction(video, AccessibilityNodeInfoCompat.ACTION_CLICK, null));
        flush();
        assertEquals(Arrays.asList("VIDEO"), selections);
    }

    @Test public void rebuildClearsRealAndroidXKeyboardAccessibilityAndHoverFocus() throws Exception {
        ExploreByTouchHelper old = helper();
        AccessibilityNodeProviderCompat cached = provider(old);
        picker.setSelectedItem(3);
        assertTrue(cached.performAction(3, AccessibilityNodeInfoCompat.ACTION_FOCUS, null));
        assertTrue(cached.performAction(3, AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS, null));
        MotionEvent hover = mock(MotionEvent.class);
        when(hover.getAction()).thenReturn(MotionEvent.ACTION_HOVER_ENTER);
        when(hover.getX()).thenReturn(720f);
        when(hover.getY()).thenReturn(58f);
        assertTrue(old.dispatchHoverEvent(hover));
        picker.setValues(new CharSequence[]{"PHOTO", "VIDEO", "More"});
        assertEquals(ExploreByTouchHelper.INVALID_ID, old.getKeyboardFocusedVirtualViewId());
        assertEquals(ExploreByTouchHelper.INVALID_ID, old.getAccessibilityFocusedVirtualViewId());
        Field hovered = ExploreByTouchHelper.class.getDeclaredField("mHoveredVirtualViewId");
        hovered.setAccessible(true);
        assertEquals(ExploreByTouchHelper.INVALID_ID, hovered.getInt(old));
        assertEquals(ExploreByTouchHelper.INVALID_ID, hovered.getInt(helper()));
        assertNull(cached.findFocus(AccessibilityNodeInfoCompat.FOCUS_INPUT));
        assertNull(cached.findFocus(AccessibilityNodeInfoCompat.FOCUS_ACCESSIBILITY));
    }

    @Test public void staleFrameworkFocusActionsAreRejectedRatherThanBypassingClickGuard() throws Exception {
        AccessibilityNodeProviderCompat cached = provider(helper());
        picker.setValues(new CharSequence[]{"VIDEO", "PHOTO", "More"});
        for (int action : new int[]{1, 2, 16, 64, 128}) {
            assertFalse(cached.performAction(1, action, null));
            assertFalse(provider(helper()).performAction(1, action, null));
        }
        int current = visible(helper()).get(0);
        assertTrue(provider(helper()).performAction(current, AccessibilityNodeInfoCompat.ACTION_FOCUS, null));
        assertEquals(current, helper().getKeyboardFocusedVirtualViewId());
        assertTrue(provider(helper()).performAction(current, AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS, null));
        assertEquals(current, helper().getAccessibilityFocusedVirtualViewId());
        assertTrue(selections.isEmpty());
    }

    @Test public void queuedVirtualClickIsInvalidatedBeforeReorderCanRetargetItsDisplayIndex() throws Exception {
        assertTrue(provider(helper()).performAction(0, AccessibilityNodeInfoCompat.ACTION_CLICK, null));
        assertEquals(1, posts.size());
        picker.setValues(new CharSequence[]{"VIDEO", "PHOTO", "NIGHT", "More"});
        flush();
        assertTrue(selections.isEmpty());
    }

    @Test public void activeNodeGeometryUsesDisplayIndexNotMonotonicVirtualIdentity() throws Exception {
        picker.setValues(new CharSequence[]{"VIDEO", "PHOTO", "More"});
        set(picker, HorizontalPicker.class, "fitAll", false);
        set(picker, HorizontalPicker.class, "itemWidth", 299);
        set(picker, HorizontalPicker.class, "dividerSize", 0f);
        picker.setSelectedItem(1);
        ExploreByTouchHelper current = helper();
        int photo = visible(current).get(1);
        assertTrue(photo >= 4);
        NodeState state = nodes.get(provider(current).createAccessibilityNodeInfo(photo));
        assertEquals("PHOTO", state.description);
        assertEquals(897, state.parent.left);
        assertEquals(1196, state.parent.right);
        assertTrue(state.enabled);
        assertTrue(state.clickable);
        assertTrue(state.selected);
        assertTrue((state.actions & AccessibilityNodeInfoCompat.ACTION_CLICK) != 0);
        set(picker, HorizontalPicker.class, "itemWidth", 291);
        set(picker, HorizontalPicker.class, "dividerSize", 8f);
        picker.setSelectedItem(1);
        assertEquals(ExploreByTouchHelper.INVALID_ID, (int) invoke(current, "getVirtualViewAt",
                new Class<?>[]{float.class, float.class}, 570f, 58f));
    }

    @Test public void removeAndReaddAndEmptyValuesNeverReviveCachedIdentities() throws Exception {
        AccessibilityNodeProviderCompat original = provider(helper());
        picker.setValues(new CharSequence[]{"PHOTO", "VIDEO", "More"});
        picker.setValues(new CharSequence[]{"PHOTO", "VIDEO", "NIGHT", "More"});
        assertFalse(original.performAction(2, AccessibilityNodeInfoCompat.ACTION_CLICK, null));
        unavailable(provider(helper()).createAccessibilityNodeInfo(2));
        picker.setValues(new CharSequence[0]);
        assertTrue(visible(helper()).isEmpty());
        unavailable(provider(helper()).createAccessibilityNodeInfo(999));
        picker.setValues(null);
        assertTrue(visible(helper()).isEmpty());
        unavailable(original.createAccessibilityNodeInfo(3));
        assertTrue(selections.isEmpty());
    }
}
