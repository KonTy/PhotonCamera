package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import com.particlesdevs.photoncamera.api.LogicalCameraResolver;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.model.AuxButtonsModel;
import com.particlesdevs.photoncamera.ui.camera.views.AuxButtonsLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class AuxButtonsSelectionGuardTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<LogicalCameraResolver> logical;
    private CaptureController capture;
    private CameraUIController controller;
    private AuxButtonsLayout layout;
    private View main, wide;
    private boolean[] selected;
    private HashMap<Integer, String> cameraIds;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt()))
                .thenAnswer(call -> "test-resource-" + call.getArgument(0));
        preferences = mockStatic(PreferenceKeys.class);
        logical = mockStatic(LogicalCameraResolver.class);
        preferences.when(PreferenceKeys::getCameraID).thenReturn("2");
        CameraFragment fragment = mock(CameraFragment.class);
        capture = mock(CaptureController.class);
        fragment.captureController = capture;
        controller = new CameraUIController(fragment);
        layout = mock(AuxButtonsLayout.class, CALLS_REAL_METHODS);
        main = mock(View.class);
        wide = mock(View.class);
        selected = new boolean[]{true, false};
        when(main.getId()).thenReturn(11);
        when(wide.getId()).thenReturn(22);
        when(main.isSelected()).thenAnswer(call -> selected[0]);
        when(wide.isSelected()).thenAnswer(call -> selected[1]);
        doAnswer(call -> { selected[0] = call.getArgument(0); return null; })
                .when(main).setSelected(anyBoolean());
        doAnswer(call -> { selected[1] = call.getArgument(0); return null; })
                .when(wide).setSelected(anyBoolean());
        doReturn(2).when(layout).getChildCount();
        doReturn(main).when(layout).getChildAt(0);
        doReturn(wide).when(layout).getChildAt(1);
        cameraIds = new HashMap<>();
        cameraIds.put(11, "2");
        cameraIds.put(22, "3");
        Field map = AuxButtonsLayout.class.getDeclaredField("auxButtonsMap");
        map.setAccessible(true);
        map.set(layout, cameraIds);
        bind(controller, true);
    }

    @After public void close() {
        if (logical != null) logical.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
    }

    private void bind(AuxButtonsLayout.AuxButtonListener listener, boolean enabled) {
        AuxButtonsModel model = mock(AuxButtonsModel.class);
        when(model.isEnabled()).thenReturn(enabled);
        when(model.getAuxButtonListener()).thenReturn(listener);
        layout.setAuxButtonsModel(model);
    }

    private void clickWide() throws Exception {
        Method click = AuxButtonsLayout.class.getDeclaredMethod("onAuxButtonClick", View.class);
        click.setAccessible(true);
        click.invoke(layout, wide);
    }

    private void assertMainRetained() {
        assertTrue(main.isSelected());
        assertFalse(wide.isSelected());
        verify(main, never()).setSelected(anyBoolean());
        verify(wide, never()).setSelected(anyBoolean());
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        verify(capture, never()).restartCamera();
        verify(capture, never()).zoomToLogicalMember(anyString());
    }

    @Test public void singleEligibleLensIsVisibleWhenSavedDepthSelectionIsAbsent() throws Exception {
        doReturn(1).when(layout).getChildCount();
        Field active = AuxButtonsLayout.class.getDeclaredField("activeCameraId");
        active.setAccessible(true);
        active.set(layout, "6");
        Method visibility = AuxButtonsLayout.class.getDeclaredMethod("updateVisibility");
        visibility.setAccessible(true);
        visibility.invoke(layout);
        verify(layout).setVisibility(View.VISIBLE);
        assertMainRetained();
    }

    @Test public void singleCurrentLensRetainsExistingHiddenBehavior() throws Exception {
        doReturn(1).when(layout).getChildCount();
        Field active = AuxButtonsLayout.class.getDeclaredField("activeCameraId");
        active.setAccessible(true);
        active.set(layout, "2");
        Method visibility = AuxButtonsLayout.class.getDeclaredMethod("updateVisibility");
        visibility.setAccessible(true);
        visibility.invoke(layout);
        verify(layout).setVisibility(View.INVISIBLE);
    }

    @Test public void explicitFlipCanLeaveAnExcludedSelectionWithoutDereferencingMissingLens() {
        CameraFragment fragment = mock(CameraFragment.class, CALLS_REAL_METHODS);
        fragment.mCameraLensDataMap = new HashMap<>();
        fragment.mCameraLensDataMap.put("2", new CameraLensData("2"));
        String oldBack = CameraFragment.sActiveBackCamId;
        try {
            CameraFragment.sActiveBackCamId = "2";
            assertEquals("2", fragment.cycler("6"));
            preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        } finally {
            CameraFragment.sActiveBackCamId = oldBack;
        }
    }

    @Test public void rejectedPhysicalClickPreservesWidgetSelectionAndSavedRoute() throws Exception {
        clickWide();
        verify(capture).allowCameraChange("3");
        assertMainRetained();
    }

    @Test public void rejectedLogicalClickPreservesWidgetSelectionAndSavedRoute() throws Exception {
        cameraIds.put(22, "0#3");
        logical.when(() -> LogicalCameraResolver.isMemberId("0#3")).thenReturn(true);
        when(capture.isVideoLogicalActive()).thenReturn(true);
        clickWide();
        verify(capture).allowCameraChange("0#3");
        assertMainRetained();
    }

    @Test public void acceptedIdlePhysicalClickSelectsAndUsesExistingDispatch() throws Exception {
        when(capture.allowCameraChange("3")).thenAnswer(call -> {
            assertTrue(main.isSelected());
            assertFalse(wide.isSelected());
            return true;
        });
        clickWide();
        assertFalse(main.isSelected());
        assertTrue(wide.isSelected());
        preferences.verify(() -> PreferenceKeys.setCameraID("3"));
        verify(capture).restartCamera();
    }

    @Test public void acceptedIdleLogicalClickSelectsWithoutReopenOrSavedRouteChange() throws Exception {
        cameraIds.put(22, "0#3");
        logical.when(() -> LogicalCameraResolver.isMemberId("0#3")).thenReturn(true);
        when(capture.isVideoLogicalActive()).thenReturn(true);
        when(capture.allowCameraChange("0#3")).thenReturn(true);
        clickWide();
        assertFalse(main.isSelected());
        assertTrue(wide.isSelected());
        verify(capture).zoomToLogicalMember("0#3");
        verify(capture, never()).restartCamera();
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    @Test public void disabledWidgetDoesNotDispatchOrChangeSelection() throws Exception {
        bind(controller, false);
        clickWide();
        assertMainRetained();
        verify(capture, never()).allowCameraChange(anyString());
    }

    @Test public void detachedListenerDoesNotAdvertiseAnUndispatchedLens() throws Exception {
        bind(null, true);
        clickWide();
        assertMainRetained();
        verify(capture, never()).allowCameraChange(anyString());
    }

    @Test public void acceptedCallbackRebuildSelectsByCameraIdNotDetachedView() throws Exception {
        View replacementMain = mock(View.class);
        View replacementWide = mock(View.class);
        when(replacementMain.getId()).thenReturn(33);
        when(replacementWide.getId()).thenReturn(44);
        AuxButtonsLayout.AuxButtonListener listener = cameraId -> {
            assertEquals("3", cameraId);
            assertTrue(main.isSelected());
            assertFalse(wide.isSelected());
            cameraIds.clear();
            cameraIds.put(33, "2");
            cameraIds.put(44, "3");
            doReturn(replacementMain).when(layout).getChildAt(0);
            doReturn(replacementWide).when(layout).getChildAt(1);
            return true;
        };
        bind(listener, true);
        clickWide();
        verify(replacementMain).setSelected(false);
        verify(replacementWide).setSelected(true);
        verify(main, never()).setSelected(anyBoolean());
        verify(wide, never()).setSelected(anyBoolean());
    }
}
