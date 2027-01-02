package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.widget.OverScroller;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.control.Vibration;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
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
    private MockedStatic<android.util.Size> sizes;
    private MockedConstruction<CameraManager2> managers;
    private final AtomicInteger saved = new AtomicInteger(5), scroll = new AtomicInteger();
    private final AtomicReference<CameraMode> rendered = new AtomicReference<>(CameraMode.VIDEO);
    private final ArrayDeque<Runnable> posts = new ArrayDeque<>();
    private final List<String> receipts = new ArrayList<>();
    private FrameworkPicker picker;
    private ClockScroller fling, adjust;
    private CaptureController capture;
    private CameraFragment fragment;
    private CameraUIViewImpl view;
    private CameraUIController controller;
    private Settings settings;
    private Object attempt;
    private Object recipePreferenceSingleton;
    private boolean recipePreferencesInitialized;

    protected String resourceString(int resource) { return "resource-" + resource; }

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
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> resourceString(call.getArgument(0)));
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        initialisePreferenceKeyValues();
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
        doNothing().when(capture).requireSuperSteadyCaptureMode();
        doAnswer(call -> { settings.selectedMode = CameraMode.valueOf(saved.get()); return null; })
                .when(capture).restartCamera();
        attempt = mock(Class.forName(CaptureController.class.getName() + "$VideoAttempt"));
        fragment = mock(CameraFragment.class);
        when(fragment.getString(anyInt())).thenAnswer(call -> resourceString(call.getArgument(0)));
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
                QuickModeOrder.load("v1:PHOTO,VIDEO", CameraMode.VIDEO));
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

    private static void initialisePreferenceKeyValues() throws Exception {
        Field value = PreferenceKeys.Key.class.getDeclaredField("mValue");
        value.setAccessible(true);
        for (PreferenceKeys.Key key : PreferenceKeys.Key.values()) {
            if (key.mValue == null) value.set(key, "preference-" + key.ordinal());
        }
    }

    @After public void close() {
        if (recipePreferencesInitialized) {
            try {
                set(null, PreferenceKeys.class, "preferenceKeys", recipePreferenceSingleton);
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        }
        if (managers != null) managers.close();
        if (sizes != null) sizes.close();
        if (trackers != null) trackers.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
        if (logging != null) logging.close();
    }

    protected FrameworkPicker createPicker() {
        return mock(FrameworkPicker.class, CALLS_REAL_METHODS);
    }

    @Test public void permanentVideoTileDoesNotReplayLastRawFamilyMode() throws Exception {
        saved.set(CameraMode.RAWVIDEO.ordinal());
        settings.selectedMode = CameraMode.RAWVIDEO;
        set(view, CameraUIViewImpl.class, "mLastVideoMode", CameraMode.RAWVIDEO);
        set(view, CameraUIViewImpl.class, "mQuickModes", QuickModeOrder.load(
                "v3:built-in:rawvideo,built-in:photo,built-in:video",
                CameraMode.RAWVIDEO));
        set(view, CameraUIViewImpl.class, "mDisplayedQuickModes", List.of(
                QuickModeOrder.idFor(CameraMode.RAWVIDEO),
                CaptureModeIds.PHOTO,
                CaptureModeIds.VIDEO));

        view.selectQuickMode(2);

        assertEquals(CameraMode.VIDEO.ordinal(), saved.get());
        assertEquals(CameraMode.VIDEO, settings.selectedMode);
        assertEquals(CameraMode.VIDEO, rendered.get());
    }

    @Test public void permanentPhotoTileDoesNotReplayLastNightFamilyMode() throws Exception {
        saved.set(CameraMode.NIGHT.ordinal());
        settings.selectedMode = CameraMode.NIGHT;
        set(view, CameraUIViewImpl.class, "mLastPhotoMode", CameraMode.NIGHT);
        set(view, CameraUIViewImpl.class, "mQuickModes", QuickModeOrder.load(
                "v3:built-in:rawvideo,built-in:photo,built-in:video",
                CameraMode.NIGHT));
        set(view, CameraUIViewImpl.class, "mDisplayedQuickModes", List.of(
                QuickModeOrder.idFor(CameraMode.RAWVIDEO),
                CaptureModeIds.PHOTO,
                CaptureModeIds.VIDEO));

        view.selectQuickMode(1);

        assertEquals(CameraMode.PHOTO.ordinal(), saved.get());
        assertEquals(CameraMode.PHOTO, settings.selectedMode);
        assertEquals(CameraMode.PHOTO, rendered.get());
    }

    protected SharedPreferences recipePreferences(String name) {
        java.util.Map<String, Object> values = new java.util.HashMap<>();
        java.util.Map<String, Object> staged = new java.util.HashMap<>();
        SharedPreferences prefs = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class, RETURNS_SELF);
        when(prefs.getAll()).thenAnswer(call -> new java.util.HashMap<>(values));
        when(prefs.contains(anyString())).thenAnswer(call -> values.containsKey(call.getArgument(0)));
        when(prefs.getString(anyString(), nullable(String.class))).thenAnswer(call ->
                values.getOrDefault(call.getArgument(0), call.getArgument(1)));
        when(prefs.edit()).thenReturn(editor);
        doAnswer(call -> { staged.put(call.getArgument(0), call.getArgument(1)); return editor; })
                .when(editor).putString(anyString(), nullable(String.class));
        doAnswer(call -> { staged.put(call.getArgument(0), call.getArgument(1)); return editor; })
                .when(editor).putBoolean(anyString(), anyBoolean());
        doAnswer(call -> { staged.put(call.getArgument(0), null); return editor; })
                .when(editor).remove(anyString());
        Runnable commit = () -> {
            staged.forEach((key, value) -> { if (value == null) values.remove(key); else values.put(key, value); });
            staged.clear();
        };
        when(editor.commit()).thenAnswer(call -> { commit.run(); return true; });
        doAnswer(call -> { commit.run(); return null; }).when(editor).apply();
        return prefs;
    }

    protected void configureSizeParsing() {
        sizes = mockStatic(android.util.Size.class);
        sizes.when(() -> android.util.Size.parseSize(anyString())).thenAnswer(call -> {
            String[] dimensions = ((String) call.getArgument(0)).split("x");
            android.util.Size value = mock(android.util.Size.class);
            when(value.getWidth()).thenReturn(Integer.parseInt(dimensions[0]));
            when(value.getHeight()).thenReturn(Integer.parseInt(dimensions[1]));
            return value;
        });
    }

    private com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.SlowMotionCapability
            slowMotionCapability(String dimensions) {
        android.util.Size size = mock(android.util.Size.class);
        when(size.toString()).thenReturn(dimensions);
        var route = new com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.HighSpeedRange(
                size, 240, 240);
        return new com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.SlowMotionCapability(
                true, route, java.util.List.of(route), "CHS recorder", "silent 30 fps", "Available");
    }

    private com.particlesdevs.photoncamera.capture.NightSkyTimelapseCapability nightSkyCapability() {
        var spec = com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec.nightSky(
                4, 45_000, 1920, 1080, 30, 10_000_000, true);
        var plan = new com.particlesdevs.photoncamera.capture.NightSkyTimelapsePlan(
                spec, 1000, 30_000_000_000L, 100, 3200, 0,
                1_000_000_000L, 400, 24, 0.2);
        return new com.particlesdevs.photoncamera.capture.NightSkyTimelapseCapability(
                true, plan, 4, 45_000, 1000, 30_000_000_000L, 100, 3200,
                "FIXED_MANUAL_FOCUS", "Available");
    }

    protected SharedPreferences configureCaptureRecipes() throws Exception {
        configureSizeParsing();
        doReturn(slowMotionCapability("1920x1080")).when(capture).slowMotionCapability();
        doReturn(nightSkyCapability()).when(capture).nightSkyTimelapseCapability();
        SharedPreferences prefs = recipePreferences("capture-recipe");
        SharedPreferences journal = recipePreferences("capture-recipe-journal");
        prefs.edit().putString(PreferenceKeys.Key.KEY_VIDEO_RESOLUTION.mValue, "2560x1440")
                .putString(PreferenceKeys.Key.KEY_VIDEO_LAB.mValue, "1")
                .putString(PreferenceKeys.Key.KEY_VIDEO_HEVC.mValue, "1")
                .putString(PreferenceKeys.Key.KEY_VIDEO_LAB_FPS.mValue, "60")
                .putString(PreferenceKeys.Key.KEY_VIDEO_LAB_BITRATE.mValue, "80")
                .putString(PreferenceKeys.Key.KEY_VIDEO_LAB_COLOR.mValue, "sdr10")
                .putString(PreferenceKeys.Key.KEY_INTERVAL_CAPTURE_COUNT.mValue, "1")
                .commit();
        Field singleton = PreferenceKeys.class.getDeclaredField("preferenceKeys");
        singleton.setAccessible(true);
        recipePreferenceSingleton = singleton.get(null);
        recipePreferencesInitialized = true;
        SettingsManager manager = mock(SettingsManager.class);
        Context recipeContext = mock(Context.class);
        when(recipeContext.getSharedPreferences(anyString(), anyInt()))
                .thenAnswer(call -> recipePreferences(call.getArgument(0)));
        when(manager.getContext()).thenReturn(recipeContext);
        when(manager.getDefaultPreferences()).thenReturn(prefs);
        when(manager.getString(anyString(), any(PreferenceKeys.Key.class), nullable(String.class)))
                .thenAnswer(call -> prefs.getString(((PreferenceKeys.Key) call.getArgument(1)).mValue,
                        call.getArgument(2)));
        when(manager.getBoolean(anyString(), any(PreferenceKeys.Key.class), anyBoolean()))
                .thenAnswer(call -> "1".equals(prefs.getString(
                        ((PreferenceKeys.Key) call.getArgument(1)).mValue, "0")));
        when(manager.getBoolean(anyString(), any(PreferenceKeys.Key.class)))
                .thenAnswer(call -> "1".equals(prefs.getString(
                        ((PreferenceKeys.Key) call.getArgument(1)).mValue, "0")));
        when(manager.getInteger(anyString(), any(PreferenceKeys.Key.class))).thenAnswer(call ->
                Integer.parseInt(prefs.getString(((PreferenceKeys.Key) call.getArgument(1)).mValue, "0")));
        doAnswer(call -> {
            prefs.edit().putString(((PreferenceKeys.Key) call.getArgument(1)).mValue,
                    (boolean) call.getArgument(2) ? "1" : "0").commit();
            return null;
        }).when(manager).set(anyString(), any(PreferenceKeys.Key.class), anyBoolean());
        preferences.when(() -> PreferenceKeys.initialise(manager)).thenCallRealMethod();
        PreferenceKeys.initialise(manager);
        preferences.when(PreferenceKeys::isTimelapseMovie).thenCallRealMethod();
        preferences.when(PreferenceKeys::isAstrophotographyEnabled).thenCallRealMethod();
        preferences.when(() -> PreferenceKeys.setTimelapseMovie(anyBoolean())).thenCallRealMethod();
        preferences.when(PreferenceKeys::isHyperlapse).thenCallRealMethod();
        preferences.when(() -> PreferenceKeys.setHyperlapse(anyBoolean())).thenCallRealMethod();
        preferences.when(PreferenceKeys::getHyperlapseSpeed).thenCallRealMethod();
        prefs.edit().putString(PreferenceKeys.Key.KEY_HYPERLAPSE_SPEED.mValue, "8").commit();
        preferences.when(PreferenceKeys::isSuperSteady).thenCallRealMethod();
        preferences.when(PreferenceKeys::getSuperSteadyPreset).thenCallRealMethod();
        prefs.edit().putString(
                PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue,
                com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec.HIKE_RUN_PRESET)
                .commit();
        preferences.when(PreferenceKeys::getIntervalCaptureCount).thenCallRealMethod();
        preferences.when(PreferenceKeys::getIntervalCapturePeriodMillis).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoLab).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoLabSlowMotion).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoLabRegularSlowMotion).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoScreenOffRecording).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoResolution).thenCallRealMethod();
        preferences.when(PreferenceKeys::isEisPhotoOn).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoStabilization).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoLabFps).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoLabBitrate).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoBitrateMbps).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoLabColor).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoLabPresetValue).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoSdrSessionType).thenCallRealMethod();
        preferences.when(PreferenceKeys::getVideoHdrSessionType).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoHevc).thenCallRealMethod();
        preferences.when(PreferenceKeys::isVideoLabRecordOnlyHdr).thenCallRealMethod();
        preferences.when(() -> PreferenceKeys.applyVideoLabPreset(anyString())).thenCallRealMethod();
        set(view, CameraUIViewImpl.class, "mCaptureModeOverrides", new CaptureModeOverrides(prefs, journal));
        doReturn(true).when(capture).canEditCaptureConfiguration();
        return prefs;
    }

    @Test public void captureRecallEventsAreForwardedToTheLiveModeUi() throws Exception {
        Class<?> type = Class.forName(
                CameraFragment.class.getName() + "$CameraEventsListenerImpl");
        java.lang.reflect.Constructor<?> constructor =
                type.getDeclaredConstructor(CameraFragment.class);
        constructor.setAccessible(true);
        CameraEventsListener events = (CameraEventsListener) constructor.newInstance(fragment);

        events.onPreviewSessionReady();
        events.onSavedModeRecallCancelled(41L, "preview failed");

        verify(view).onPreviewSessionReady();
        verify(view).onSavedModeRecallCancelled(41L, "preview failed");
    }

    @Test public void savedModeRecallReportsTheUnrestorableSettingToTheUser() {
        app.when(() -> PhotonCamera.getStringStatic(R.string.saved_mode_restore_error))
                .thenReturn("Cannot restore: %1$s");

        org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                view, "reportSavedModeRestoreError",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                        String.class, "Output (HEVC / H.265)"));

        app.verify(() -> PhotonCamera.showToast("Cannot restore: Output (HEVC / H.265)"));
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
        // Direct taps dispatch immediately, without scheduling an 800 ms adjustment.
        assertTrue(adjust.finished);
        assertTrue(fling.finished);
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

    @Test public void reorderedPinnedModeUsesItsIdentityAndKeepsMoreAtTheEnd() throws Exception {
        set(view, CameraUIViewImpl.class, "mQuickModes",
                QuickModeOrder.load("v1:VIDEO,NIGHT,PHOTO", CameraMode.VIDEO));
        set(picker, HorizontalPicker.class, "values",
                new CharSequence[]{"Video", "Night", "Photo", "More"});
        assertTrue(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(CameraMode.PHOTO.ordinal(), saved.get());
        assertEquals(2, picker.getSelectedItem());
        assertEquals(4, picker.getValues().length);
        assertEquals(resourceString(com.particlesdevs.photoncamera.R.string.saved_mode_more),
                picker.getValues()[3]);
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
        assertEquals(2, picker.getSelectedItem());
        verify(capture, times(1)).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }

    @Test public void hiddenBuiltinSelectionUsesFinalMoreAfterNamedShortcuts() throws Exception {
        com.particlesdevs.photoncamera.settings.SavedCameraMode mode = savedShortcut(true);
        com.particlesdevs.photoncamera.settings.SavedCameraModeStore store =
                mock(com.particlesdevs.photoncamera.settings.SavedCameraModeStore.class);
        when(store.list()).thenReturn(java.util.Collections.singletonList(mode));
        set(view, CameraUIViewImpl.class, "mSavedModes", store);
        customizedPicker("v1:PHOTO,VIDEO");
        assertTrue(view.selectMoreMode(CameraMode.NIGHT));
        flush();
        assertEquals(CameraMode.NIGHT, rendered.get());
        assertEquals(3, picker.getSelectedItem());
        assertEquals(4, picker.getValues().length);
    }

    @Test public void activeUnpinnedNamedModeSelectsMoreInsteadOfItsBuiltinFamily() throws Exception {
        com.particlesdevs.photoncamera.settings.SavedCameraMode mode = savedShortcut(false);
        com.particlesdevs.photoncamera.settings.SavedCameraModeStore store =
                mock(com.particlesdevs.photoncamera.settings.SavedCameraModeStore.class);
        when(store.list()).thenReturn(java.util.Collections.singletonList(mode));
        set(view, CameraUIViewImpl.class, "mSavedModes", store);
        set(view, CameraUIViewImpl.class, "mSelectedSavedMode", mode.id());
        customizedPicker("v1:PHOTO,VIDEO");
        assertEquals(2, picker.getSelectedItem());
        assertEquals("saved:" + mode.id(), view.activeModeIdentity());
        verify(capture, never()).restartCamera();
    }

    private com.particlesdevs.photoncamera.settings.SavedCameraMode savedShortcut(boolean pinned) {
        return new com.particlesdevs.photoncamera.settings.SavedCameraMode(
                java.util.UUID.randomUUID().toString(), "Named video", CameraMode.VIDEO, "2", 1,
                new com.particlesdevs.photoncamera.settings.SavedCameraMode.Manual(0, 0, 0, -1, 0),
                java.util.Collections.emptyMap(), pinned);
    }

    @Test public void permanentMoreOpensManagerWithoutChangingTheCaptureBackend() throws Exception {
        customizedPicker("v1:PHOTO,VIDEO");
        try (MockedConstruction<MoreModesScreen> screens = mockConstruction(MoreModesScreen.class)) {
            assertTrue(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
            flush();
            assertEquals(1, screens.constructed().size());
            verify(screens.constructed().get(0)).show();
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

    @Test public void captureIdentitiesReachTheExistingPathsAndRestoreNormalSettings() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        CaptureModeOverrides overrides =
                org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");
        java.util.Map<String, ?> normal = prefs.getAll();
        for (String id : new String[]{CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING}) {
            assertTrue(id, view.selectCaptureMode(id));
            assertTrue(overrides.pending());
            assertEquals(CaptureModeIds.baseMode(id), rendered.get());
            assertEquals(id, view.activeModeIdentity());
            if (id.equals(CaptureModeIds.TIMELAPSE) || id.equals(CaptureModeIds.NIGHT_TIMELAPSE)) {
                assertTrue(PreferenceKeys.isTimelapseMovie());
                assertEquals(id.equals(CaptureModeIds.NIGHT_TIMELAPSE) ? 4 : 120,
                        PreferenceKeys.getIntervalCaptureCount());
                if (id.equals(CaptureModeIds.NIGHT_TIMELAPSE)) {
                    assertTrue(PreferenceKeys.isAstrophotographyEnabled());
                    assertEquals(45_000, PreferenceKeys.getIntervalCapturePeriodMillis());
                }
                assertEquals(id.equals(CaptureModeIds.TIMELAPSE)
                        ? com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec.Variant.NORMAL
                        : com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec.Variant.NIGHT_SKY,
                        CameraUIController.timelapseSpec(rendered.get()).variant());
            } else if (id.equals(CaptureModeIds.SLOW_MOTION)) {
                assertEquals("1920x1080|240|15|sdr8|false|slow",
                        PreferenceKeys.getVideoLabPresetValue());
                assertFalse(PreferenceKeys.isVideoLabRegularSlowMotion());
            } else if (id.equals(CaptureModeIds.HYPERLAPSE)) {
                assertTrue(PreferenceKeys.isHyperlapse());
                assertEquals(8, PreferenceKeys.getHyperlapseSpeed());
                assertTrue(PreferenceKeys.isEisPhotoOn());
            } else if (id.equals(CaptureModeIds.SUPER_STEADY)) {
                assertTrue(PreferenceKeys.isSuperSteady());
                assertEquals(
                        com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec
                                .HIKE_RUN_PRESET,
                        PreferenceKeys.getSuperSteadyPreset());
                assertFalse(PreferenceKeys.isEisPhotoOn());
                assertFalse(PreferenceKeys.isVideoOisOn());
            } else {
                assertTrue(capture.isScreenOffRecordingRequested());
            }
            assertTrue(view.selectCaptureMode(CaptureModeIds.VIDEO));
            assertFalse(overrides.pending());
            assertEquals(CaptureModeIds.VIDEO, view.activeModeIdentity());
            assertEquals(normal, prefs.getAll());
            assertFalse(capture.isScreenOffRecordingRequested());
        }
        assertEquals(normal, prefs.getAll());
    }

    @Test public void slowMotionUsesTheSelected720pPresetAndRestoresNormalVideo() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        doReturn(slowMotionCapability("1280x720")).when(capture).slowMotionCapability();
        assertNull(view.captureModeUnavailableReason(CaptureModeIds.SLOW_MOTION));
        assertTrue(view.selectCaptureMode(CaptureModeIds.SLOW_MOTION));
        assertEquals("1280x720|240|15|sdr8|false|slow", PreferenceKeys.getVideoLabPresetValue());
        assertFalse(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertFalse(PreferenceKeys.isVideoLabRegularSlowMotion());
        assertTrue(view.selectCaptureMode(CaptureModeIds.VIDEO));
        assertEquals(normal, prefs.getAll());
    }

    @Test public void unsupportedSlowMotionReportsTheRouteReasonWithoutStagingPreferences() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        String reason = "No exact AVC encoder for the selected physical route";
        var unsupported =
                new com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.SlowMotionCapability(
                        false, null, java.util.List.of(), "CHS recorder", "silent 30 fps", reason);
        doReturn(unsupported).when(capture).slowMotionCapability();
        assertEquals(reason, view.captureModeUnavailableReason(CaptureModeIds.SLOW_MOTION));
        assertFalse(view.selectCaptureMode(CaptureModeIds.SLOW_MOTION));
        assertEquals(normal, prefs.getAll());
        CaptureModeOverrides overrides =
                org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");
        assertFalse(overrides.pending());
        assertEquals(CaptureModeIds.VIDEO, view.activeModeIdentity());
        verify(capture, never()).restartCamera();
        verify(view).modeManagementError(reason,
                com.particlesdevs.photoncamera.R.string.capture_mode_apply_failed);
    }

    @Test public void pinnedSlowMotionDisappearsOnUnsupportedRouteWithoutLosingItsPin() throws Exception {
        configureCaptureRecipes();
        var named = savedShortcut(true);
        var store = mock(com.particlesdevs.photoncamera.settings.SavedCameraModeStore.class);
        when(store.list()).thenReturn(java.util.List.of(named));
        set(view, CameraUIViewImpl.class, "mSavedModes", store);
        doReturn(true).when(view).selectSavedMode(named.id());
        String order = "v3:built-in:photo,camera-slow-motion,built-in:video,built-in:night";
        customizedPicker(order);
        assertEquals(6, picker.getValues().length);
        assertEquals(2, picker.getSelectedItem());
        var unsupported =
                new com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.SlowMotionCapability(
                        false, null, java.util.List.of(), "CHS recorder", "silent 30 fps",
                        "Selected route has no fixed 240 fps");
        doReturn(unsupported).when(capture).slowMotionCapability();
        view.onPreviewSessionReady();
        assertEquals(5, picker.getValues().length);
        assertEquals(1, picker.getSelectedItem());
        assertEquals(order, view.quickModes().save());
        assertTrue(view.quickModes().ids().contains(CaptureModeIds.SLOW_MOTION));
        assertEquals(named.name(), picker.getValues()[3]);
        view.selectQuickMode(3);
        verify(view).selectSavedMode(named.id());
        assertTrue(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(CameraMode.NIGHT, rendered.get());
        assertEquals(2, picker.getSelectedItem());

        doReturn(slowMotionCapability("1280x720")).when(capture).slowMotionCapability();
        view.onPreviewSessionReady();
        assertEquals(6, picker.getValues().length);
        assertEquals(3, picker.getSelectedItem());
        assertEquals(order, view.quickModes().save());
        assertTrue(virtual(1, AccessibilityNodeInfoCompat.ACTION_CLICK));
        flush();
        assertEquals(CaptureModeIds.SLOW_MOTION, view.activeModeIdentity());
        assertEquals(1, picker.getSelectedItem());
        assertEquals("1280x720|240|15|sdr8|false|slow", PreferenceKeys.getVideoLabPresetValue());
        doReturn(unsupported).when(capture).slowMotionCapability();
        view.onPreviewSessionReady();
        assertEquals(4, picker.getSelectedItem());
        assertEquals(order, view.quickModes().save());
    }

    @Test public void unavailableNightSkyKeepsItsPinButRejectsAstroAndReportsTheReason() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        String order = "v3:built-in:photo,built-in:video,camera-night-sky-timelapse,built-in:night";
        customizedPicker(order);
        String reason = "Night-sky timelapse requires fixed manual focus";
        var unavailable = new com.particlesdevs.photoncamera.capture.NightSkyTimelapseCapability(
                false, null, 0, 0, 0, 0, 0, 0, "AUTO", reason);
        doReturn(unavailable).when(capture).nightSkyTimelapseCapability();
        view.onPreviewSessionReady();
        assertEquals(4, picker.getValues().length);
        assertEquals(order, view.quickModes().save());
        assertEquals(reason, view.captureModeUnavailableReason(CaptureModeIds.NIGHT_TIMELAPSE));
        assertFalse(view.selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE));
        assertEquals(normal, prefs.getAll());
        assertFalse(PreferenceKeys.isAstrophotographyEnabled());
        verify(view).modeManagementError(reason,
                com.particlesdevs.photoncamera.R.string.capture_mode_apply_failed);
        doReturn(nightSkyCapability()).when(capture).nightSkyTimelapseCapability();
        view.onPreviewSessionReady();
        assertEquals(5, picker.getValues().length);
        assertEquals(order, view.quickModes().save());
    }

    @Test public void nightSkyRecoveryAndRejectedRebindPreserveAstroAndCadence() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        prefs.edit().putString(PreferenceKeys.Key.KEY_ASTROPHOTOGRAPHY.mValue, "1")
                .putString(PreferenceKeys.Key.KEY_INTERVAL_CAPTURE_PERIOD.mValue, "73")
                .putString(PreferenceKeys.Key.KEY_INTERVAL_CAPTURE_COUNT.mValue, "7").commit();
        java.util.Map<String, ?> normal = prefs.getAll();
        assertTrue(view.selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE));
        assertEquals("45", prefs.getString(PreferenceKeys.Key.KEY_INTERVAL_CAPTURE_PERIOD.mValue, null));
        assertEquals(45_000, PreferenceKeys.getIntervalCapturePeriodMillis());
        assertEquals(4, PreferenceKeys.getIntervalCaptureCount());
        CaptureModeOverrides overrides =
                org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");
        SharedPreferences storage = org.robolectric.util.ReflectionHelpers.getField(overrides, "storage");
        new CaptureModeOverrides(prefs, storage).recover();
        assertEquals(normal, prefs.getAll());
        view.setCameraUIEventsListener(mock(CameraUIEventsListener.class));
        assertFalse(view.selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE));
        assertEquals(normal, prefs.getAll());
        assertFalse(overrides.pending());
    }

    @Test public void invalidNightSkyIntervalRecommendationsAreRejectedWithoutMutation() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        var available = nightSkyCapability();
        for (long interval : new long[]{0, 45_001, 301_000}) {
            var invalid = new com.particlesdevs.photoncamera.capture.NightSkyTimelapseCapability(
                    true, available.plan(), 4, interval, available.minimumExposureNs(),
                    available.maximumExposureNs(), available.minimumIso(), available.maximumIso(),
                    available.focusOwner(), "Available");
            doReturn(invalid).when(capture).nightSkyTimelapseCapability();
            assertFalse(view.selectCaptureMode(CaptureModeIds.NIGHT_TIMELAPSE));
            assertEquals(normal, prefs.getAll());
        }
        CaptureModeOverrides overrides =
                org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");
        assertFalse(overrides.pending());
        verify(capture, never()).restartCamera();
    }

    @Test public void superSteadyOverrideRestoresEveryTouchedVideoPreference() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        CaptureModeOverrides overrides =
                org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");

        overrides.stage(CaptureModeIds.SUPER_STEADY);
        overrides.finish(CaptureModeIds.SUPER_STEADY);
        assertTrue(PreferenceKeys.isSuperSteady());
        assertTrue(overrides.pending());
        overrides.stage(CaptureModeIds.VIDEO);
        overrides.finish(CaptureModeIds.VIDEO);

        assertEquals(normal, prefs.getAll());
        assertFalse(overrides.pending());
    }

    @Test public void panoramaSelectionLeavesUserOutputPreferencesUntouched() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        prefs.edit()
                .putString(PreferenceKeys.Key.KEY_SAVE_RAW.mValue, "2")
                .putString(PreferenceKeys.Key.KEY_SAVE_HEIC.mValue, "1")
                .commit();
        java.util.Map<String, ?> normal = prefs.getAll();

        boolean nativeSupported =
                com.particlesdevs.photoncamera.processing.PanoramaStitcher.nativeSupported();
        assertEquals(nativeSupported, view.selectCaptureMode(CaptureModeIds.PANORAMA));
        if (nativeSupported) {
            assertEquals(CameraMode.PANORAMA, rendered.get());
            assertEquals(CaptureModeIds.PANORAMA, view.activeModeIdentity());
        }
        assertEquals(normal, prefs.getAll());
    }

    @Test public void ownedCaptureAndRejectedRouteCannotRetainRecipeWrites() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        own(true);
        assertFalse(view.selectCaptureMode(CaptureModeIds.SCREEN_OFF_RECORDING));
        assertEquals(normal, prefs.getAll());
        set(capture, CaptureController.class, "mVideoAttempt", null);
        CameraUIEventsListener denied = mock(CameraUIEventsListener.class);
        view.setCameraUIEventsListener(denied);
        assertFalse(view.selectCaptureMode(CaptureModeIds.SLOW_MOTION));
        assertEquals(normal, prefs.getAll());
        assertEquals(CaptureModeIds.VIDEO, view.activeModeIdentity());
        assertFalse(capture.isScreenOffRecordingRequested());
    }

    @Test public void postedCaptureSelectionCannotUndoANewerIdentity() throws Exception {
        configureCaptureRecipes();
        customizedPicker("v3:built-in:photo,built-in:video,camera-timelapse,camera-screen-off-recording");
        assertTrue(virtual(2, AccessibilityNodeInfoCompat.ACTION_CLICK));
        assertTrue(view.selectCaptureMode(CaptureModeIds.SCREEN_OFF_RECORDING));
        flush();
        assertEquals(CaptureModeIds.SCREEN_OFF_RECORDING, view.activeModeIdentity());
        assertEquals(3, picker.getSelectedItem());
        assertFalse(PreferenceKeys.isTimelapseMovie());
    }

    @Test public void interruptedRecipeJournalRecoversTheExactNormalConfiguration() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        java.util.Map<String, ?> normal = prefs.getAll();
        assertTrue(view.selectCaptureMode(CaptureModeIds.SLOW_MOTION));
        CaptureModeOverrides previous = org.robolectric.util.ReflectionHelpers.getField(view, "mCaptureModeOverrides");
        SharedPreferences storage = org.robolectric.util.ReflectionHelpers.getField(previous, "storage");
        assertTrue(storage.contains(CaptureModeOverrides.JOURNAL));

        new CaptureModeOverrides(prefs, storage).recover();

        assertEquals(normal, prefs.getAll());
        assertFalse(storage.contains(CaptureModeOverrides.JOURNAL));
    }

    @Test public void oversizedBaselineIsRejectedBeforeAnyRecipeCanReplaceIt() throws Exception {
        SharedPreferences prefs = configureCaptureRecipes();
        char[] oversized = new char[17000];
        java.util.Arrays.fill(oversized, 'x');
        prefs.edit().putString(PreferenceKeys.Key.KEY_VIDEO_RESOLUTION.mValue, new String(oversized)).commit();
        java.util.Map<String, ?> original = prefs.getAll();

        assertFalse(view.selectCaptureMode(CaptureModeIds.SLOW_MOTION));

        assertEquals(original, prefs.getAll());
        assertFalse(PreferenceKeys.isVideoLabSlowMotion());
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
        assertEquals("v3:built-in:video,built-in:photo,built-in:night", quick.get());
        assertEquals(5, saved.get());
        assertEquals(0, picker.getSelectedItem());
        verify(capture, never()).restartCamera();
        assertTrue(receipts.stream().anyMatch(line -> line.startsWith("MODE_PICKER stale")));
    }
}
