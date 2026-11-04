package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.widget.OverScroller;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.control.Vibration;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class ModePickerAdmissionTest {
    public static class FrameworkPicker extends HorizontalPicker {
        public FrameworkPicker(Context context) { super(context); }
        @Override public boolean overScrollBy(int dx, int dy, int x, int y,
                int rangeX, int rangeY, int maxX, int maxY, boolean touch) {
            scrollTo(x + dx, y + dy);
            return false;
        }
    }

    private static class ClockScroller {
        final OverScroller value = mock(OverScroller.class);
        boolean finished = true, finishOnCompute;
        int start, current, end;
        ClockScroller() {
            when(value.isFinished()).thenAnswer(call -> finished);
            doAnswer(call -> { finished = call.getArgument(0); return null; })
                    .when(value).forceFinished(anyBoolean());
            doAnswer(call -> {
                start = current = call.getArgument(0);
                end = start + (int) call.getArgument(2);
                finished = false;
                finishOnCompute = false;
                return null;
            }).when(value).startScroll(anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
            doAnswer(call -> {
                start = current = call.getArgument(0);
                end = start + (int) call.getArgument(2);
                finished = false;
                finishOnCompute = false;
                return null;
            }).when(value).startScroll(anyInt(), anyInt(), anyInt(), anyInt());
            when(value.computeScrollOffset()).thenAnswer(call -> {
                if (finished) return false;
                if (finishOnCompute) { current = end; finished = true; }
                return true;
            });
            when(value.getCurrX()).thenAnswer(call -> current);
            when(value.getStartX()).thenAnswer(call -> start);
        }
    }

    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<VelocityTracker> trackers;
    private MockedStatic<Log> logging;
    private MockedConstruction<CameraManager2> managers;
    private final AtomicInteger saved = new AtomicInteger(5), scroll = new AtomicInteger();
    private final AtomicReference<CameraMode> rendered = new AtomicReference<>(CameraMode.VIDEO);
    private final ArrayDeque<Runnable> posts = new ArrayDeque<>();
    private final List<String> receipts = new ArrayList<>();
    private FrameworkPicker picker;
    private ClockScroller fling, adjust;
    private CaptureController capture;
    private CameraUIViewImpl view;
    private CameraUIController controller;
    private Settings settings;
    private Object attempt;

    @Before public void setup() throws Exception {
        logging = mockStatic(Log.class);
        logging.when(() -> Log.d(anyString(), anyString())).thenAnswer(call -> {
            receipts.add(call.getArgument(1)); return null;
        });
        logging.when(() -> Log.w(anyString(), anyString())).thenAnswer(call -> {
            receipts.add(call.getArgument(1)); return null;
        });
        logging.when(() -> Log.e(anyString(), anyString())).thenAnswer(call -> {
            receipts.add(call.getArgument(1)); return null;
        });
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "resource-" + call.getArgument(0));
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenAnswer(call -> saved.get());
        preferences.when(() -> PreferenceKeys.setCameraModeOrdinal(anyInt())).thenAnswer(call -> {
            saved.set(call.getArgument(0)); return null;
        });
        preferences.when(PreferenceKeys::getCameraID).thenReturn("2");
        trackers = mockStatic(VelocityTracker.class);
        trackers.when(VelocityTracker::obtain).thenReturn(mock(VelocityTracker.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        capture = spy(new CaptureController(mock(Activity.class), mock(ExecutorService.class),
                mock(CameraEventsListener.class)));
        doAnswer(call -> { settings.selectedMode = CameraMode.valueOf(saved.get()); return null; })
                .when(capture).restartCamera();
        attempt = mock(Class.forName(CaptureController.class.getName() + "$VideoAttempt"));
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.captureController = capture;
        controller = new CameraUIController(fragment);
        picker = createPicker();
        when(picker.isEnabled()).thenReturn(true);
        when(picker.getWidth()).thenReturn(1440);
        when(picker.getHeight()).thenReturn(117);
        doAnswer(call -> scroll.get()).when(picker).getScrollX();
        doAnswer(call -> { scroll.set(call.getArgument(0)); return null; }).when(picker).scrollTo(anyInt(), anyInt());
        doAnswer(call -> { posts.add(call.getArgument(0)); return true; }).when(picker).post(any());
        set(picker, HorizontalPicker.class, "values", new CharSequence[]{"Photo", "Video"});
        set(picker, HorizontalPicker.class, "itemWidth", 299);
        set(picker, HorizontalPicker.class, "dividerSize", 0f);
        set(picker, HorizontalPicker.class, "sideItems", 2);
        set(picker, HorizontalPicker.class, "vibration", mock(Vibration.class));
        fling = new ClockScroller();
        adjust = new ClockScroller();
        set(picker, HorizontalPicker.class, "flingScrollerX", fling.value);
        set(picker, HorizontalPicker.class, "adjustScrollerX", adjust.value);
        view = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        set(view, CameraUIViewImpl.class, "cameraFragment", fragment);
        set(view, CameraUIViewImpl.class, "mModePicker", picker);
        set(view, CameraUIViewImpl.class, "mLastPhotoMode", CameraMode.PHOTO);
        set(view, CameraUIViewImpl.class, "mLastVideoMode", CameraMode.VIDEO);
        when(fragment.getCameraUIView()).thenReturn(view);
        set(view, CameraUIViewImpl.class, "mQuickModes",
                QuickModeOrder.load("v1:UNLIMITED,RAWVIDEO,MOTION,PHOTO,NIGHT,VIDEO", CameraMode.VIDEO));
        doAnswer(call -> {
            set(picker, HorizontalPicker.class, "values", call.getArgument(0));
            return null;
        }).when(picker).setValues(any());
        view.setCameraUIEventsListener(controller);
        doAnswer(call -> { rendered.set(call.getArgument(0)); return null; })
                .when(view).initModeState(any());
        picker.setOnItemSelectedListener(view::selectQuickMode);
        picker.setSelectedItem(1);
        receipts.clear();
    }

    @After public void close() {
        if (managers != null) managers.close();
        if (trackers != null) trackers.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
        if (logging != null) logging.close();
    }

    protected FrameworkPicker createPicker() {
        return mock(FrameworkPicker.class, CALLS_REAL_METHODS);
    }

    @Test public void rawAndUnlimitedShutterCannotPaintRecordingAfterRejectedStart() {
        android.view.View shutter = mock(android.view.View.class);
        when(shutter.getId()).thenReturn(com.particlesdevs.photoncamera.R.id.shutter_button);
        doReturn(false).when(capture).callUnlimitedStart();
        for (CameraMode mode : new CameraMode[]{CameraMode.RAWVIDEO, CameraMode.UNLIMITED}) {
            settings.selectedMode = mode;
            controller.onClick(shutter);
        }
        verify(capture, times(2)).callUnlimitedStart();
        verify(shutter, times(2)).setActivated(true);
        verify(view, times(2)).setShutterRecording(false);
        verify(view, never()).setShutterRecording(true);
        verify(capture, never()).VideoStart();
    }

    @Test public void admittedRawShutterRemainsStoppableWithoutOrdinaryVideoDispatch() {
        android.view.View shutter = mock(android.view.View.class);
        when(shutter.getId()).thenReturn(com.particlesdevs.photoncamera.R.id.shutter_button);
        settings.selectedMode = CameraMode.RAWVIDEO;
        doAnswer(call -> { capture.onUnlimited = true; return true; }).when(capture).callUnlimitedStart();
        doAnswer(call -> { capture.onUnlimited = false; return null; }).when(capture).callUnlimitedEnd();
        controller.onClick(shutter);
        verify(view).setShutterRecording(true);
        controller.onClick(shutter);
        verify(view).setShutterRecording(false);
        verify(capture).callUnlimitedStart();
        verify(capture).callUnlimitedEnd();
        verify(capture, never()).VideoStart();
        verify(capture, never()).VideoEnd();
    }

    private void set(Object target, Class<?> type, String field, Object value) throws Exception {
        Field member = type.getDeclaredField(field);
        member.setAccessible(true);
        member.set(target, value);
    }

    private void own(boolean closing) throws Exception {
        set(attempt, Class.forName(CaptureController.class.getName() + "$VideoAttempt"), "closing", closing);
        set(capture, CaptureController.class, "mVideoAttempt", attempt);
        capture.mIsRecordingVideo = !closing;
    }

    private void flush() { while (!posts.isEmpty()) posts.remove().run(); }

    private void touch(float x) {
        MotionEvent down = mock(MotionEvent.class), up = mock(MotionEvent.class);
        when(down.getActionMasked()).thenReturn(MotionEvent.ACTION_DOWN);
        when(up.getActionMasked()).thenReturn(MotionEvent.ACTION_UP);
        when(down.getX()).thenReturn(x);
        when(up.getX()).thenReturn(x);
        when(down.getY()).thenReturn(58f);
        when(up.getY()).thenReturn(58f);
        assertTrue(picker.onTouchEvent(down));
        assertTrue(picker.onTouchEvent(up));
    }

    private boolean virtual(int id, int action) throws Exception {
        Class<?> helper = Class.forName(HorizontalPicker.class.getName() + "$PickerTouchHelper");
        Object object = mock(helper, CALLS_REAL_METHODS);
        set(object, helper, "mPicker", picker);
        set(object, helper, "count", picker.getValues().length);
        Method method = helper.getDeclaredMethod("onPerformActionForVirtualView", int.class, int.class, Bundle.class);
        method.setAccessible(true);
        return (boolean) method.invoke(object, id, action, null);
    }

    private void assertOne(String result) {
        List<String> requests = new ArrayList<>();
        for (String receipt : receipts) if (receipt.startsWith("MODE_PICKER request=")) requests.add(receipt);
        assertEquals(receipts.toString(), 1, requests.size());
        String id = requests.get(0).split("request=")[1].split(" ")[0];
        assertEquals(receipts.toString(), 1, receipts.stream()
                .filter(line -> line.contains("request=" + id + " ") && line.contains(result)).count());
        for (String line : receipts) if (line.startsWith("MODE_PICKER")) assertTrue(line.length() < 384);
    }

    @Test public void ownedNoncenteredTouchThenOld800msAdjustmentCannotUndoVideo() throws Exception {
        own(false);
        touch(421);
        fling.finishOnCompute = true;
        picker.computeScroll();
        assertFalse(adjust.finished);
        flush();
        assertEquals(1, picker.getSelectedItem());
        assertEquals(5, saved.get());
        assertTrue(capture.hasOwnedVideoAttempt());
        assertTrue(capture.mIsRecordingVideo);
        assertTrue(adjust.finished);
        assertTrue(fling.finished);
        adjust.finishOnCompute = true;
        picker.computeScroll();
        flush();
        assertEquals(1, picker.getSelectedItem());
        assertEquals(CameraMode.VIDEO, rendered.get());
        verify(capture, never()).restartCamera();
        assertOne("REJECT_OWNED");
    }

    @Test public void centeredPhotoTouchCommitsThroughRealAdmissionExactlyOnce() {
        picker.setSelectedItem(0);
        touch(720);
        flush();
        assertEquals(3, saved.get());
        assertEquals(CameraMode.PHOTO, rendered.get());
        verify(capture, times(1)).restartCamera();
        assertOne("PREFERENCE_COMMIT");
    }

    @Test public void virtualPhotoThenVideoRestoresIdleModeWithoutDuplicateDispatch() throws Exception {
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(3, saved.get());
        assertEquals(CameraMode.PHOTO, settings.selectedMode);
        assertOne("PREFERENCE_COMMIT");
        receipts.clear();
        assertTrue(virtual(1, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(5, saved.get());
        assertEquals(CameraMode.VIDEO, rendered.get());
        verify(capture, times(2)).restartCamera();
        assertOne("PREFERENCE_COMMIT");
    }

    @Test public void virtualClosingOwnerIsProcessedButNotCommitted() throws Exception {
        own(true);
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        assertTrue(capture.hasOwnedVideoAttempt());
        assertFalse(capture.mIsRecordingVideo);
        verify(capture, never()).restartCamera();
        assertOne("REJECT_OWNED");
    }

    @Test public void keyboardCenterAndSupportedDirectionUseAdmission() {
        picker.setSelectedItem(0);
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_ENTER, mock(KeyEvent.class)));
        flush();
        assertEquals(3, saved.get());
        assertOne("PREFERENCE_COMMIT");
        receipts.clear();
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, mock(KeyEvent.class)));
        fling.finishOnCompute = true;
        picker.computeScroll();
        flush();
        assertEquals(5, saved.get());
        assertOne("PREFERENCE_COMMIT");
        receipts.clear();
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, mock(KeyEvent.class)));
        fling.finishOnCompute = true;
        picker.computeScroll();
        flush();
        assertEquals(3, saved.get());
        assertOne("PREFERENCE_COMMIT");
        receipts.clear();
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, mock(KeyEvent.class)));
        flush();
        assertEquals(3, saved.get());
        assertOne("MODE_RETAINED");
        verify(capture, times(3)).restartCamera();
    }

    @Test public void programmaticRestoreInvalidatesAlreadyPostedRequest() {
        picker.setSelectedItem(0);
        touch(720);
        picker.setSelectedItem(1);
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        verify(capture, never()).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }

    @Test public void disabledInvalidOrUnsupportedVirtualInputDoesNotDispatch() throws Exception {
        assertFalse(virtual(-1, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertFalse(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertFalse(virtual(0, AccessibilityNodeInfoCompat.ACTION_LONG_CLICK));
        when(picker.isEnabled()).thenReturn(false);
        assertFalse(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(5, saved.get());
        verify(capture, never()).restartCamera();
    }

    @Test public void actualGeometryMatchesClippedCellsAndRejectsDivider() throws Exception {
        Method hit = HorizontalPicker.class.getDeclaredMethod("getVisibleItemAt", float.class, float.class);
        hit.setAccessible(true);
        assertEquals(0, (int) hit.invoke(picker, 421f, 58f));
        assertEquals(1, (int) hit.invoke(picker, 720f, 58f));
        assertEquals(ExploreByTouchHelper.INVALID_ID, (int) hit.invoke(picker, 1440f, 58f));
        set(picker, HorizontalPicker.class, "itemWidth", 291);
        set(picker, HorizontalPicker.class, "dividerSize", 8f);
        picker.setSelectedItem(1);
        assertEquals(ExploreByTouchHelper.INVALID_ID, (int) hit.invoke(picker, 570f, 58f));
    }

    @Test public void virtualStateReportsVisualSelectionNotSavedAdmission() throws Exception {
        picker.setSelectedItem(0);
        Class<?> helper = Class.forName(HorizontalPicker.class.getName() + "$PickerTouchHelper");
        Object object = mock(helper, CALLS_REAL_METHODS);
        set(object, helper, "mPicker", picker);
        set(object, helper, "count", picker.getValues().length);
        AccessibilityNodeInfoCompat node = mock(AccessibilityNodeInfoCompat.class);
        Method populate = helper.getDeclaredMethod("onPopulateNodeForVirtualView", int.class, AccessibilityNodeInfoCompat.class);
        populate.setAccessible(true);
        populate.invoke(object, 0, node);
        verify(node).setClickable(true);
        verify(node).setSelected(true);
        verify(node).addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
        assertEquals(5, saved.get());
    }

    @Test public void secondControllerOwnedCheckRejectsRaceAndRestoresView() throws Exception {
        doAnswer(call -> {
            rendered.set(call.getArgument(0));
            if (call.getArgument(0) == CameraMode.PHOTO) own(true);
            return null;
        }).when(view).initModeState(any());
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        assertEquals(CameraMode.VIDEO, rendered.get());
        verify(capture, never()).restartCamera();
        assertOne("REJECT_CONTROLLER");
    }

    @Test public void newerVirtualRequestInvalidatesOldPostedTouch() throws Exception {
        picker.setSelectedItem(0);
        touch(720);
        assertTrue(virtual(1, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        verify(capture, never()).restartCamera();
        assertEquals(1, receipts.stream().filter(line -> line.contains("result=MODE_RETAINED")).count());
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }

    @Test public void failedUiPostRetainsModeAndLogsExplicitFailure() throws Exception {
        doReturn(false).when(picker).post(any());
        assertFalse(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        verify(capture, never()).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER reject_post")));
    }

    @Test public void missingListenerAndDisabledNodeDoNotClaimClickableAdmission() throws Exception {
        picker.setOnItemSelectedListener(null);
        assertFalse(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        Class<?> helper = Class.forName(HorizontalPicker.class.getName() + "$PickerTouchHelper");
        Object object = mock(helper, CALLS_REAL_METHODS);
        set(object, helper, "mPicker", picker);
        set(object, helper, "count", picker.getValues().length);
        AccessibilityNodeInfoCompat node = mock(AccessibilityNodeInfoCompat.class);
        Method populate = helper.getDeclaredMethod("onPopulateNodeForVirtualView", int.class, AccessibilityNodeInfoCompat.class);
        populate.setAccessible(true);
        populate.invoke(object, 1, node);
        verify(node).setClickable(false);
        verify(node, never()).addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
        assertEquals(5, saved.get());
    }

    private void customizedPicker(String order) throws Exception {
        set(view, CameraUIViewImpl.class, "mQuickModes", QuickModeOrder.load(order, settings.selectedMode));
        Method rebuild = CameraUIViewImpl.class.getDeclaredMethod("rebuildModePicker");
        rebuild.setAccessible(true);
        rebuild.invoke(view);
        picker.setOnItemSelectedListener(view::selectQuickMode);
        receipts.clear();
    }

    @Test public void customizedPhotoIndexZeroIsNotUnlimitedBackendOrdinal() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO,NIGHT");
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(CameraMode.PHOTO.ordinal(), saved.get());
        assertEquals(0, picker.getSelectedItem());
        assertEquals(CameraMode.PHOTO, rendered.get());
        verify(capture, times(1)).restartCamera();
        assertOne("PREFERENCE_COMMIT");
    }

    @Test public void customizedOwnedTouchRestoresDisplayedVideoNotOrdinalFive() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        own(false);
        picker.setSelectedItem(0);
        touch(720);
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        assertTrue(capture.mIsRecordingVideo);
        assertTrue(adjust.finished);
        verify(capture, never()).restartCamera();
        assertOne("REJECT_OWNED");
    }

    @Test public void removedModeInMoreUsesSameRealControllerAndInvalidatesOldPost() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertTrue(view.selectMoreMode(CameraMode.NIGHT));
        flush();
        assertEquals(4, saved.get());
        assertEquals(CameraMode.NIGHT, settings.selectedMode);
        assertEquals(CameraMode.NIGHT, rendered.get());
        assertEquals(0, picker.getSelectedItem());
        verify(capture, times(1)).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }

    @Test public void thirdTopLevelModeIsNotExposedOrDispatched() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        try (MockedConstruction<MoreModesScreen> screens = mockConstruction(MoreModesScreen.class)) {
            assertFalse(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
            flush();
            assertEquals(0, screens.constructed().size());
            assertEquals(5, saved.get());
            assertEquals(CameraMode.VIDEO, settings.selectedMode);
            assertEquals(1, picker.getSelectedItem());
            assertTrue(fling.finished);
            assertTrue(adjust.finished);
            verify(capture, never()).restartCamera();
            assertFalse(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER commit")));
        }
    }

    @Test public void moreNavigationAndEditsRejectClosingOwnershipWithoutBackendChange() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        own(true);
        view.selectQuickMode(2);
        assertFalse(view.selectMoreMode(CameraMode.RAWVIDEO));
        assertFalse(view.customizeQuickModes(view.quickModes().placeBefore(CameraMode.NIGHT, null)));
        flush();
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        assertTrue(capture.hasOwnedVideoAttempt());
        assertFalse(capture.mIsRecordingVideo);
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        verify(capture, never()).restartCamera();
    }

    @Test public void moreModeSelectionAlsoRestoresAfterSecondControllerRace() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        doAnswer(call -> {
            rendered.set(call.getArgument(0));
            if (call.getArgument(0) == CameraMode.NIGHT) own(true);
            return null;
        }).when(view).initModeState(any());
        assertFalse(view.selectMoreMode(CameraMode.NIGHT));
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        assertEquals(CameraMode.VIDEO, rendered.get());
        verify(capture, never()).restartCamera();
    }

    @Test public void synchronousCustomizationCancelsPendingSelectionWithoutChangingBackend() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO,NIGHT");
        AtomicReference<String> quick = new AtomicReference<>("v1:PHOTO,VIDEO,NIGHT");
        preferences.when(PreferenceKeys::getQuickModes).thenAnswer(call -> quick.get());
        preferences.when(() -> PreferenceKeys.setQuickModes(anyString())).thenAnswer(call -> {
            quick.set(call.getArgument(0)); return null;
        });
        assertTrue(virtual(0, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertTrue(view.customizeQuickModes(view.quickModes().move(CameraMode.VIDEO, -1)));
        flush();
        assertEquals("v1:VIDEO,PHOTO,NIGHT", quick.get());
        assertEquals(5, saved.get());
        assertEquals(1, picker.getSelectedItem());
        verify(capture, never()).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }
}
