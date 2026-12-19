package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaRecorder;
import android.os.Build;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.ui.camera.CameraActivity;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual controller with mockable Android/Mockito; not ART/native/device access proof. */
public class VideoDescriptorInspectionControllerTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<VideoLogQualification> descriptors;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private CameraManager cameraManager;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CameraCharacteristics characteristics;
    private SharedPreferences saved;
    private Settings settings;
    private Map<String, Object> values;
    private static final String HDR = "pref_video_hdr_key";
    private static final String LAB = "pref_video_lab";
    private static final String SDR = "pref_video_sdr_session_type_key";

    @Before public void setUp() throws Exception {
        app = mockStatic(PhotonCamera.class);
        preferences = mockStatic(PreferenceKeys.class);
        descriptors = mockStatic(VideoLogQualification.class);
        descriptors.when(() -> VideoLogQualification.permitsReadOnlyRegularContext(any(), any(), any()))
                .thenCallRealMethod();
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        controller = spy(new CaptureController(mock(Activity.class), mock(ExecutorService.class),
                mock(CameraEventsListener.class)));
        doReturn(36).when(controller).diagnosticApiLevel();
        doReturn(HDR).when(controller).diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_HDR);
        doReturn(LAB).when(controller).diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_LAB);
        doReturn(SDR).when(controller).diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_SDR_SESSION_TYPE);
        app.when(PhotonCamera::getCaptureController).thenReturn(controller);
        SettingsManager manager = mock(SettingsManager.class);
        saved = mock(SharedPreferences.class);
        values = new HashMap<>();
        values.put(HDR, "0");
        values.put(LAB, "0");
        values.put(SDR, "0");
        values.put("pref_sysflag_2_ois_supported", Boolean.TRUE);
        values.put("pref_sysflag_4_ois_supported", "1");
        values.put("pref_sysflag_5_ois_supported", "1");
        values.put("pref_video_logical_lenses_key", "");
        when(saved.getAll()).thenAnswer(call -> new HashMap<>(values));
        when(manager.getDefaultPreferences()).thenReturn(saved);
        app.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        preferences.when(PreferenceKeys::getCameraID).thenReturn("2");
        cameraManager = mock(CameraManager.class);
        device = mock(CameraDevice.class);
        when(device.getId()).thenReturn("2");
        session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        characteristics = mock(CameraCharacteristics.class);
        @SuppressWarnings("unchecked")
        CaptureRequest.Key<int[]> returned = mock(CaptureRequest.Key.class);
        descriptors.when(() -> VideoLogQualification.inspectReturnedKey(characteristics)).thenReturn(returned);
        when(cameraManager.getCameraCharacteristics("2")).thenReturn(characteristics);
        set(controller, "mCameraManager", cameraManager);
        set(controller, "mCameraDevice", device);
        set(controller, "mCaptureSession", session);
        set(controller, "logicalID", "2");
        set(controller, "physicalID", "2");
        set(controller, "isCameraResumed", true);
        @SuppressWarnings("unchecked")
        Map<CameraCaptureSession, Integer> sequences =
                (Map<CameraCaptureSession, Integer>) get(controller, "mRepeatingSequenceIds");
        sequences.put(session, 7);
    }

    @After public void tearDown() throws Exception {
        if (managers != null) managers.close();
        if (descriptors != null) descriptors.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
    }

    private String inspect() {
        org.junit.Assume.assumeTrue("Descriptor diagnostics require the manualPhoto host variant",
                BuildConfig.DEBUG && "manualPhoto".equals(BuildConfig.BUILD_TYPE));
        StringWriter text = new StringWriter();
        controller.dumpLogQualification(new PrintWriter(text), "inspect-descriptor");
        return text.toString();
    }

    @Test public void ordinaryBuildRejectsInspectionBeforeAnyDescriptorAccess() {
        org.junit.Assume.assumeFalse(BuildConfig.DEBUG && "manualPhoto".equals(BuildConfig.BUILD_TYPE));
        StringWriter text = new StringWriter();
        controller.dumpLogQualification(new PrintWriter(text), "inspect-descriptor");
        assertEquals("UNKNOWN: diagnostic requires DEBUG/manualPhoto\n", text.toString());
        verifyNoInteractions(cameraManager);
        descriptors.verify(() -> VideoLogQualification.inspectReturnedKey(any()), never());
        verify(saved, never()).edit();
    }

    @Test public void passQueriesOnceWithoutPublishingOrCreatingNativeProducers() throws Exception {
        Map<String, Object> before = new HashMap<>(values);
        try (MockedConstruction<MediaRecorder> recorders = mockConstruction(MediaRecorder.class);
             MockedConstruction<CaptureRequest.Builder> builders = mockConstruction(CaptureRequest.Builder.class)) {
            assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_PASS "));
            verify(cameraManager, times(1)).getCameraCharacteristics("2");
            descriptors.verify(() -> VideoLogQualification.inspectReturnedKey(characteristics), times(1));
            assertTrue(recorders.constructed().isEmpty());
            assertTrue(builders.constructed().isEmpty());
            assertNull(get(controller, "mLogQualification"));
            assertNull(get(controller, "mVideoAttempt"));
            assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
            verify(saved, never()).edit();
            assertEquals(before, values);
            assertSame(device, get(controller, "mCameraDevice"));
            assertSame(session, get(controller, "mCaptureSession"));
            assertFalse(controller.hasOwnedVideoAttempt());
            verifyNoMoreInteractions(cameraManager);
            verify(session, never()).close();
            verify(session, never()).stopRepeating();
            verify(device, never()).close();
            verify(device, never()).createCaptureSession(
                    any(android.hardware.camera2.params.SessionConfiguration.class));
            verify(device, never()).createCaptureRequest(anyInt());
        }
    }

    @Test public void getterFailureIsFixedUnknownWithoutExceptionTextOrPublication() throws Exception {
        descriptors.when(() -> VideoLogQualification.inspectReturnedKey(characteristics))
                .thenThrow(new IllegalStateException("PRIVATE_EXCEPTION_MUST_NOT_APPEAR"));
        assertEquals("DESCRIPTOR_INSPECTION_UNKNOWN reason=DESCRIPTOR_ACCESS_OR_SHAPE effect=UNKNOWN\n", inspect());
        assertNull(get(controller, "mLogQualification"));
        assertNull(get(controller, "mVideoAttempt"));
        verify(saved, never()).edit();
    }

    @Test public void characteristicsFailureIsFixedUnknown() throws Exception {
        when(cameraManager.getCameraCharacteristics("2"))
                .thenThrow(new android.hardware.camera2.CameraAccessException(
                        android.hardware.camera2.CameraAccessException.CAMERA_ERROR, "PRIVATE_ERROR"));
        assertEquals("DESCRIPTOR_INSPECTION_UNKNOWN reason=CHARACTERISTICS_ACCESS effect=UNKNOWN\n", inspect());
        descriptors.verify(() -> VideoLogQualification.inspectReturnedKey(any()), never());
    }

    @Test public void photoCannotInspectOrQuery() {
        settings.selectedMode = CameraMode.PHOTO;
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void pausedCannotInspectOrQuery() throws Exception {
        set(controller, "isCameraResumed", false);
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void foreignSessionCannotInspectOrQuery() {
        when(session.getDevice()).thenReturn(mock(CameraDevice.class));
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void pendingProducerCannotInspectOrQuery() {
        controller.taskResults.add(new CompletableFuture<>());
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void pendingOrdinaryContinuationCannotInspectOrPublish() {
        ArrayDeque<Runnable> queue = new ArrayDeque<>();
        DiagnosticWriteScope.submit(queue::add, () -> {});
        try {
            assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
            verifyNoInteractions(cameraManager);
        } finally {
            queue.remove().run();
        }
    }

    @Test public void malformedSessionDoesNotFallBackOrQuery() {
        values.put(SDR, "not-an-integer");
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void nativeBooleanInputDoesNotHealOrQuery() {
        values.put(HDR, Boolean.FALSE);
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        assertEquals(Boolean.FALSE, values.get(HDR));
        verify(saved, never()).edit();
        verifyNoInteractions(cameraManager);
    }

    @Test public void absentLabIsNotAliasedToValidHdrOrSession() {
        values.remove(LAB);
        assertEquals("0", values.get(HDR));
        assertEquals("0", values.get(SDR));
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verify(saved, never()).edit();
        verifyNoInteractions(cameraManager);
    }

    @Test public void nativeBooleanLabIsNotAliasedOrHealed() {
        values.put(LAB, Boolean.FALSE);
        assertEquals("0", values.get(HDR));
        assertEquals("0", values.get(SDR));
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        assertEquals(Boolean.FALSE, values.get(LAB));
        verify(saved, never()).edit();
        verifyNoInteractions(cameraManager);
    }

    @Test public void unsupportedApiRejectsBeforeQueryOrPublication() throws Exception {
        doReturn(27).when(controller).diagnosticApiLevel();
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
        assertNull(get(controller, "mLogQualification"));
        assertNull(get(controller, "mVideoAttempt"));
        verify(saved, never()).edit();
    }

    @Test public void readSeamsDefaultToActualFrameworkAndResourceValues() {
        doCallRealMethod().when(controller).diagnosticApiLevel();
        assertEquals(Build.VERSION.SDK_INT, controller.diagnosticApiLevel());
        doCallRealMethod().when(controller).diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_HDR);
        assertEquals(PreferenceKeys.Key.KEY_VIDEO_HDR.mValue,
                controller.diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_HDR));
    }

    @Test public void aliasedPreferenceNamesRejectBeforeQueryOrHealing() {
        doReturn(HDR).when(controller).diagnosticPreferenceName(PreferenceKeys.Key.KEY_VIDEO_LAB);
        assertTrue(inspect().startsWith("DESCRIPTOR_INSPECTION_REJECTED "));
        verifyNoInteractions(cameraManager);
        verify(saved, never()).edit();
    }

    @Test public void changedEpochAfterGetterRejectsPass() {
        descriptors.when(() -> VideoLogQualification.inspectReturnedKey(characteristics))
                .thenAnswer(call -> {
                    ((AtomicInteger) get(controller, "openToken")).incrementAndGet();
                    return null;
                });
        assertEquals("DESCRIPTOR_INSPECTION_REJECTED reason=LIFECYCLE_CHANGED effect=UNKNOWN\n", inspect());
    }

    @Test public void localizedLookupFailureUsesOnlyFixedStepCode() throws Exception {
        descriptors.when(() -> VideoLogQualification.inspectReturnedKey(characteristics))
                .thenThrow(new VideoLogQualification.DescriptorFailure(
                        VideoLogQualification.DescriptorBoundary.REQUEST,
                        VideoLogQualification.DescriptorStep.DECLARED_TYPE_LOOKUP));
        assertEquals("DESCRIPTOR_INSPECTION_UNKNOWN reason=REQUEST_DECLARED_TYPE_LOOKUP effect=UNKNOWN\n",
                inspect());
        verify(cameraManager, times(1)).getCameraCharacteristics("2");
        assertNull(get(controller, "mLogQualification"));
        assertNull(get(controller, "mVideoAttempt"));
        verify(saved, never()).edit();
    }

    @Test public void secureActivityCannotDispatchInspection() throws Exception {
        CameraActivity activity = mock(CameraActivity.class);
        doCallRealMethod().when(activity).dump(any(), any(), any(), any());
        Field secure = CameraActivity.class.getDeclaredField("secureSession");
        secure.setAccessible(true);
        secure.set(activity, true);
        StringWriter text = new StringWriter();
        activity.dump("", null, new PrintWriter(text),
                new String[]{"--video-log-qualification", "inspect-descriptor"});
        assertTrue(text.toString().startsWith("UNKNOWN: "));
        verifyNoInteractions(cameraManager);
    }

    @Test public void foreignActivityCannotDispatchInspection() {
        CameraActivity activity = mock(CameraActivity.class);
        doCallRealMethod().when(activity).dump(any(), any(), any(), any());
        StringWriter text = new StringWriter();
        activity.dump("", null, new PrintWriter(text),
                new String[]{"--video-log-qualification", "inspect-descriptor"});
        assertTrue(text.toString().startsWith("UNKNOWN: "));
        verifyNoInteractions(cameraManager);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
