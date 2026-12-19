package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.MeteringRectangle;
import android.media.MediaRecorder;
import android.os.Handler;
import android.view.Surface;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Whole product controller/target/submit/scope code, not extracted host bodies.
 * The detector is a constructor-mocked collaborator; these are not detection/optical/HAL tests.
 * Mockable SDK keys may all be null: ordered answers/value traces never invent final key identities.
 */
public class SubjectFocusControllerTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private MockedConstruction<SubjectAutoFocus> detectors;
    private CaptureController controller;
    private SubjectAutoFocus focus;
    private Settings settings;
    private CameraDevice device;
    private CameraCaptureSession session;
    private CameraCharacteristics characteristics, previousCharacteristics;
    private CaptureRequest.Builder builder;
    private Surface preview, recorder;
    private Handler handler;
    private Object attempt;
    private final AtomicBoolean selected = new AtomicBoolean();
    private final AtomicReference<CaptureRequest> nextRequest = new AtomicReference<>();
    private final AtomicInteger nextSequence = new AtomicInteger(40);
    private final List<Object> trace = new ArrayList<>();
    private boolean previousBurst, previousProcessing;
    private DiagnosticDrainOwner diagnostic;
    private final VideoQualificationContext.OriginalState staged =
            new VideoQualificationContext.OriginalState(CameraMode.VIDEO,"2","2","2",0);

    @Before public void setUp() throws Exception {
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        previousBurst = CaptureController.burst;
        previousProcessing = CaptureController.isProcessing;
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        app = mockStatic(PhotonCamera.class);
        preferences = mockStatic(PreferenceKeys.class);
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        preferences.when(PreferenceKeys::isTappedSubjectFocus).thenReturn(true);
        preferences.when(PreferenceKeys::getAfMode).thenReturn(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        preferences.when(PreferenceKeys::getVideoAfMode).thenReturn(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("legacy");
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        detectors = mockConstruction(SubjectAutoFocus.class, (detector, context) -> {
            when(detector.status()).thenReturn(SubjectAutoFocus.Status.OFF);
            when(detector.active()).thenAnswer(call -> selected.get());
            when(detector.cancel(any(),anyBoolean())).thenAnswer(call -> {
                trace.add("cancel"); selected.set(false); return false;
            });
        });
        Activity activity = mock(Activity.class);
        controller = new CaptureController(activity,mock(ExecutorService.class),mock(CameraEventsListener.class));
        focus = detectors.constructed().get(0);
        device = mock(CameraDevice.class);
        session = mock(CameraCaptureSession.class);
        characteristics = mock(CameraCharacteristics.class);
        CaptureController.mCameraCharacteristics = characteristics;
        builder = mock(CaptureRequest.Builder.class);
        preview = mock(Surface.class);
        handler = mock(Handler.class);
        when(device.getId()).thenReturn("2");
        when(device.createCaptureRequest(anyInt())).thenReturn(builder);
        when(session.getDevice()).thenReturn(device);
        when(builder.build()).thenAnswer(call -> { trace.add("build"); return nextRequest.get(); });
        doAnswer(call -> { trace.add(call.getArgument(1)); return null; }).when(builder).set(any(),any());
        when(session.setRepeatingRequest(any(),any(),same(handler))).thenAnswer(call -> {
            trace.add("submit"); return nextSequence.incrementAndGet();
        });
        set(controller,"mCameraDevice",device);
        set(controller,"mCaptureSession",session);
        set(controller,"surface",preview);
        set(controller,"mBackgroundHandler",handler);
        set(controller,"isCameraResumed",true);
        prepareBuilder();
        trace.clear();
    }

    @After public void tearDown() {
        try {
            releaseDiagnostic();
        } finally {
            if (detectors != null) detectors.close();
            if (managers != null) managers.close();
            if (preferences != null) preferences.close();
            if (app != null) app.close();
            CaptureController.mCameraCharacteristics = previousCharacteristics;
            CaptureController.burst = previousBurst;
            CaptureController.isProcessing = previousProcessing;
        }
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
    }

    private void prepareBuilder() throws Exception {
        Object[] reads = {null,null,CaptureRequest.CONTROL_AE_MODE_ON};
        AtomicInteger index = new AtomicInteger();
        doAnswer(call -> {
            int position = index.getAndIncrement();
            assertTrue("Unexpected builder metadata read",position < reads.length);
            return reads[position];
        }).when(builder).get(any());
        invoke("setCaptureRequestBuilder",new Class<?>[0]);
        assertEquals(3,index.get());
        doReturn(null).when(builder).get(any());
        set(controller,"mSubjectSession",session);
        set(controller,"mSubjectSessionBuilder",builder);
        set(controller,"mSubjectSessionToken",token().get());
    }

    private void recording() throws Exception {
        settings.selectedMode = CameraMode.VIDEO;
        controller.mIsRecordingVideo = true;
        Class<?> input = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> type = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        Constructor<?> constructor = type.getDeclaredConstructor(
                int.class,int.class,CameraDevice.class,input,MediaRecorder.class);
        constructor.setAccessible(true);
        attempt = constructor.newInstance(1,token().get(),device,mock(input),mock(MediaRecorder.class));
        set(controller,"mVideoAttempt",attempt);
        ((AtomicInteger) get(controller,"mVideoGeneration")).set(1);
        set(attempt,"session",session);
        set(attempt,"started",true);
        prepareBuilder();
        recorder = mock(Surface.class);
        set(attempt,"recorderSurface",recorder);
        set(controller,"mVideoRecorderSurface",recorder);
        invoke("addPreviewTarget",new Class<?>[]{Surface.class},recorder);
    }

    private CaptureRequest publish() throws Exception {
        CaptureRequest request = mock(CaptureRequest.class);
        nextRequest.set(request);
        set(controller,"mPreviewInputRequest",invoke("buildPreviewRequest",new Class<?>[0]));
        invoke("submitVideoRepeatingLocked",new Class<?>[0]);
        return request;
    }

    private boolean admitted() throws Exception {
        return (Boolean) invoke("subjectFocusAdmitted",new Class<?>[0]);
    }

    private void assertWriteRejected() throws Exception {
        clearInvocations(builder);
        AtomicBoolean ran = new AtomicBoolean();
        invoke("subjectWrite",new Class<?>[]{String.class,Runnable.class},"subjectFocus.test",(Runnable) () -> {
            ran.set(true);
            builder.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
        });
        assertFalse("Rejected controller work executed",ran.get());
        verifyNoInteractions(builder);
    }

    @Test public void actualConstructionBuildAndAcceptedSubmissionAdmitOrdinaryWrite() throws Exception {
        assertFalse(admitted());
        CaptureRequest request = publish();
        assertTrue(admitted());
        verify(device).createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        verify(builder).addTarget(preview);
        verify(session).setRepeatingRequest(same(request),
                same((CameraCaptureSession.CaptureCallback) get(controller,"mCaptureCallback")),same(handler));
        AtomicBoolean ran = new AtomicBoolean();
        clearInvocations(builder);
        invoke("subjectWrite",new Class<?>[]{String.class,Runnable.class},"subjectFocus.test",(Runnable) () -> {
            ran.set(true);
            builder.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
        });
        assertTrue(ran.get());
        verify(builder).set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF);
    }

    @Test public void rawlessProviderRecoveryRejectsOtherwiseQualifiedSubjectWrite() throws Exception {
        publish();
        assertTrue(admitted());
        set(controller,"safePreviewWithoutRaw",true);
        assertFalse(admitted());
        assertWriteRejected();
        assertEquals(R.string.quick_busy,controller.getSubjectFocusUnavailableReason());
    }

    @Test public void subjectControlsRejectUnadmittedAndRecordingOwnersWithoutMutation() throws Exception {
        // Unadmitted tracking fails open (no red error); only a busy capture owner throws.
        controller.applySubjectFocusConfiguration();
        verify(focus,never()).setPolicy(any(),any());
        recording();
        publish();
        clearInvocations(builder,focus);
        assertThrows(IllegalStateException.class,controller::applySubjectFocusConfiguration);
        verifyNoInteractions(builder,focus);
    }

    @Test public void failedActualSubmissionRetiresAcceptedWitnessBeforeAnyLaterWrite() throws Exception {
        publish();
        assertTrue(admitted());
        IllegalStateException failure = new IllegalStateException("fixture rejected repeating request");
        when(session.setRepeatingRequest(any(),any(),same(handler))).thenThrow(failure);
        assertSame(failure,assertThrows(IllegalStateException.class,this::publish));
        assertFalse(admitted());
        assertWriteRejected();
    }

    @Test public void recorderReplacementAndStaleResultUseActualCurrentTargetSnapshot() throws Exception {
        recording();
        CaptureRequest old = publish();
        assertTrue(admitted());
        Surface previous = recorder;
        invoke("removePreviewTarget",new Class<?>[]{Surface.class},previous);
        assertFalse(admitted());
        recorder = mock(Surface.class);
        set(attempt,"recorderSurface",recorder);
        set(controller,"mVideoRecorderSurface",recorder);
        invoke("addPreviewTarget",new Class<?>[]{Surface.class},recorder);
        CaptureRequest current = publish();
        assertTrue(admitted());
        verify(builder).removeTarget(previous);
        verify(builder).addTarget(recorder);
        verify(device).createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        assertNotSame(old,current);
        clearInvocations(builder,focus);
        TotalCaptureResult stale = mock(TotalCaptureResult.class);
        when(stale.getRequest()).thenReturn(old);
        invoke("processSubjectResult",new Class<?>[]{CameraCaptureSession.class,CaptureRequest.class,TotalCaptureResult.class},
                session,old,stale);
        invoke("processSubjectResult",new Class<?>[]{CameraCaptureSession.class,CaptureRequest.class,TotalCaptureResult.class},
                session,current,stale);
        invoke("processSubjectResult",new Class<?>[]{CameraCaptureSession.class,CaptureRequest.class,TotalCaptureResult.class},
                mock(CameraCaptureSession.class),current,stale);
        verifyNoInteractions(builder);
        verify(focus,never()).configure(any(),any(),any(),anyBoolean(),anyBoolean());
    }

    @Test public void staleBuilderGenerationSessionAndClosingRejectBeforeBuilderAccess() throws Exception {
        publish();
        assertTrue(admitted());
        set(controller,"mSubjectSessionBuilder",mock(CaptureRequest.Builder.class));
        assertWriteRejected();
        set(controller,"mSubjectSessionBuilder",builder);
        token().incrementAndGet();
        assertWriteRejected();
        token().decrementAndGet();
        set(controller,"mCaptureSession",mock(CameraCaptureSession.class));
        assertWriteRejected();
        set(controller,"mCaptureSession",session);
        set(controller,"mSubjectClosing",true);
        assertWriteRejected();
        set(controller,"mSubjectClosing",false);
        set(controller,"isCameraResumed",false);
        assertWriteRejected();
        set(controller,"isCameraResumed",true);
        assertTrue(admitted());
    }

    @Test public void manualFocusClearsRealTouchOwnershipBeforeWritingOffAndDistance() throws Exception {
        publish();
        TouchFocus touch = new TouchFocus(controller,mock(View.class),mock(View.class),mock(View.class));
        controller.mTouchFocus = touch;
        set(touch,"subjectFocusOwned",true);
        selected.set(true);
        doReturn(10f).when(characteristics).get(any());
        doReturn(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE).when(builder).get(any());
        nextRequest.set(mock(CaptureRequest.class));
        trace.clear();
        preferences.clearInvocations();
        controller.getParamController().setFocus(2f);
        assertFalse(controller.isSubjectFocusActive());
        assertFalse(touch.isTouchFocus);
        assertFalse((Boolean) get(touch,"subjectFocusOwned"));
        assertEquals(Arrays.asList("cancel",0,2f,0,"build","submit"),trace);
        verify(focus).cancel(SubjectAutoFocus.Status.OFF,true);
        preferences.verify(PreferenceKeys::getAfRegionPolicy);
        preferences.verify(PreferenceKeys::isPersonAf);
        // Face-detect ownership asks whether tapped-subject focus owns the statistics mode.
        preferences.verify(PreferenceKeys::isTappedSubjectFocus, atLeastOnce());
        preferences.verifyNoMoreInteractions();
    }

    @Test public void resetClearsSelectionAndRetainsVideoAfOwnerThroughActualRepeating() throws Exception {
        recording(); publish(); selected.set(true);
        MeteringRectangle[] af = {mock(MeteringRectangle.class)};
        MeteringRectangle[] ae = {mock(MeteringRectangle.class)};
        AtomicInteger reads = new AtomicInteger();
        doAnswer(call -> reads.getAndIncrement()==0 ? af : ae).when(builder).get(any());
        nextRequest.set(mock(CaptureRequest.class));
        trace.clear();
        preferences.clearInvocations();
        controller.reset3Aparams();
        assertFalse(controller.isSubjectFocusActive());
        assertEquals(2,reads.get());
        // Tap release must not switch manual exposure back to AE.
        assertEquals(Arrays.asList("cancel",af,ae,3,0,"build","submit"),trace);
        assertTrue(admitted());
        preferences.verify(PreferenceKeys::getAfMode,never());
    }

    @Test public void tapReleaseRestoresConcertDistanceWithoutChangingExposure() throws Exception {
        recording(); publish();
        controller.getParamController().FOCUS = .25f;
        nextRequest.set(mock(CaptureRequest.class));
        trace.clear();
        controller.reset3Aparams();
        assertEquals(Arrays.asList(0,.25f,0,"build","submit"), trace);
    }

    @Test public void activeAndRetiredRealDiagnosticScopesRejectAllProbedBuilderWrites() throws Exception {
        publish();
        List<String> receipts = new ArrayList<>();
        diagnostic = new DiagnosticDrainOwner(controller,staged,receipts::add);
        selected.set(true);
        clearInvocations(focus);
        assertWriteRejected();
        controller.clearSubjectFocusOwnership();
        AtomicInteger entered = new AtomicInteger();
        Runnable retained = () -> diagnostic.callback(() -> {
            entered.incrementAndGet();
            try {
                assertWriteRejected();
                controller.clearSubjectFocusOwnership();
            }
            catch (Exception failure) { throw new AssertionError(failure); }
        });
        retained.run();
        assertEquals(1,entered.get());
        releaseDiagnostic();
        assertFalse(diagnostic.active());
        retained.run();
        assertEquals(2,entered.get());
        assertTrue(selected.get());
        verify(focus,never()).cancel(any(),anyBoolean());
        assertTrue(receipts.stream().anyMatch(line -> line.contains("STATUS_WRITE_REJECTED")));
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
    }

    @Test public void recordingOwnerPrerequisitesAndUnexpectedTargetsFailClosed() throws Exception {
        recording(); publish();
        assertTrue(admitted());
        set(attempt,"started",false); assertWriteRejected(); set(attempt,"started",true);
        set(attempt,"closing",true); assertWriteRejected(); set(attempt,"closing",false);
        Object input = get(attempt,"input");
        set(input,"lab",true); assertWriteRejected(); set(input,"lab",false);
        set(input,"qualification",true); assertWriteRejected(); set(input,"qualification",false);
        set(controller,"mVideoRecorderSurface",mock(Surface.class));
        assertWriteRejected();
        set(controller,"mVideoRecorderSurface",recorder);
        set(attempt,"session",mock(CameraCaptureSession.class));
        assertWriteRejected();
        set(attempt,"session",session);
        ((AtomicInteger) get(controller,"mVideoGeneration")).incrementAndGet();
        assertWriteRejected();
        ((AtomicInteger) get(controller,"mVideoGeneration")).decrementAndGet();
        invoke("addPreviewTarget",new Class<?>[]{Surface.class},mock(Surface.class));
        publish();
        assertWriteRejected();
    }

    @Test public void actualTargetMutationFailurePropagatesWithoutInventedRecovery() throws Exception {
        publish();
        Surface extra = mock(Surface.class);
        IllegalArgumentException failure = new IllegalArgumentException("fixture target rejected");
        doThrow(failure).when(builder).addTarget(extra);
        assertSame(failure,assertThrows(IllegalArgumentException.class,
                () -> invoke("addPreviewTarget",new Class<?>[]{Surface.class},extra)));
        assertWriteRejected();
        publish();
        assertFalse(admitted());
    }

    private void releaseDiagnostic() {
        if (diagnostic == null || !diagnostic.active()) return;
        diagnostic.beginRestoration(VideoQualificationContext.Reason.STOP);
        diagnostic.restorationComplete(staged);
        diagnostic.sealProducers(); // This fixture registered no native resources, never a native drain proof.
    }

    private AtomicInteger token() throws Exception { return (AtomicInteger) get(controller,"openToken"); }

    private Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CaptureController.class.getDeclaredMethod(name,types);
        method.setAccessible(true);
        try { return method.invoke(controller,args); }
        catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw new AssertionError(cause);
        }
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner,value);
    }
}
