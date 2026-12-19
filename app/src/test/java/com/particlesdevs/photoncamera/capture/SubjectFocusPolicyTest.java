package com.particlesdevs.photoncamera.capture;

import android.app.Application;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.Face;

import com.particlesdevs.photoncamera.control.SubjectFocusPolicy;
import com.particlesdevs.photoncamera.control.SubjectFrameMapping;
import com.particlesdevs.photoncamera.control.TappedSubjectTracker;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = {
        SubjectFocusPolicyTest.BuilderShadow.class, SubjectFocusPolicyTest.RequestShadow.class,
        SubjectFocusPolicyTest.ResultShadow.class, SubjectFocusPolicyTest.CharacteristicsShadow.class,
        SubjectFocusPolicyTest.FaceShadow.class})
public class SubjectFocusPolicyTest {
    @Implements(CaptureRequest.Builder.class)
    public static class BuilderShadow {
        Map<String,Object> values;
        final List<String> writes = new ArrayList<>();
        @Implementation protected <T> T get(CaptureRequest.Key<T> key) {
            return keyValue(values,key.getName());
        }
        @Implementation protected <T> void set(CaptureRequest.Key<T> key, T value) {
            values.put(key.getName(),value); writes.add(key.getName());
        }
    }

    @Implements(CaptureRequest.class)
    public static class RequestShadow {
        Map<String,Object> values;
        @Implementation protected <T> T get(CaptureRequest.Key<T> key) {
            return keyValue(values,key.getName());
        }
    }

    @Implements(CameraCharacteristics.class)
    public static class CharacteristicsShadow {
        final Map<String,Object> values = new HashMap<>();
        @Implementation protected <T> T get(CameraCharacteristics.Key<T> key) {
            return keyValue(values,key.getName());
        }
    }

    @Implements(CaptureResult.class)
    public static class ResultShadow {
        final Map<String,Object> values = new HashMap<>();
        CaptureRequest request;
        long number;
        @Implementation protected <T> T get(CaptureResult.Key<T> key) {
            return keyValue(values,key.getName());
        }
        @Implementation protected CaptureRequest getRequest() { return request; }
        @Implementation protected long getFrameNumber() { return number; }
    }

    @Implements(Face.class)
    public static class FaceShadow {
        int left;
        @Implementation protected Rect getBounds() { return new Rect(left,100,left+200,350); }
        @Implementation protected int getScore() { return 90; }
        @Implementation protected int getId() { return 7; }
        @Implementation protected Point getLeftEyePosition() { return new Point(left+50,150); }
        @Implementation protected Point getRightEyePosition() { return new Point(left+150,150); }
    }

    @SuppressWarnings("unchecked")
    private static <T> T keyValue(Map<String,Object> values, String name) {
        return (T) values.get(name);
    }

    private static final long START = 1_000_000_000L;
    private final SubjectAutoFocus focus = new SubjectAutoFocus();
    private final CaptureRequest.Builder builder = Shadow.newInstanceOf(CaptureRequest.Builder.class);
    private final CaptureRequest request = Shadow.newInstanceOf(CaptureRequest.class);
    private final Map<String,Object> values = new HashMap<>();
    private final SubjectFrameMapping mapping = new SubjectFrameMapping(START,START,
            400,400,0,0,400,400,0,false,new float[]{1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1});

    private List<String> writes() { return ((BuilderShadow)Shadow.extract(builder)).writes; }

    private void start(SubjectFocusPolicy.Response response) {
        focus.setPolicy(SubjectFocusPolicy.Target.EYE,response);
        ((BuilderShadow)Shadow.extract(builder)).values = values;
        ((RequestShadow)Shadow.extract(request)).values = values;
        Rect crop = new Rect(0,0,400,400);
        values.put(CaptureRequest.SCALER_CROP_REGION.getName(),crop);
        values.put(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE.getName(),0);
        values.put(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE.getName(),0);
        values.put(CaptureRequest.SCALER_ROTATE_AND_CROP.getName(),0);
        values.put(CaptureRequest.CONTROL_ZOOM_RATIO.getName(),1f);
        values.put(CaptureRequest.DISTORTION_CORRECTION_MODE.getName(),0);
        values.put(CaptureRequest.CONTROL_AF_MODE.getName(),4);
        values.put(CaptureRequest.CONTROL_AF_TRIGGER.getName(),0);
        values.put(CaptureRequest.STATISTICS_FACE_DETECT_MODE.getName(),2);
        CameraCharacteristics c = Shadow.newInstanceOf(CameraCharacteristics.class);
        CharacteristicsShadow cs = Shadow.extract(c);
        cs.values.put(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE.getName(),crop);
        cs.values.put(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE.getName(),crop);
        cs.values.put(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES.getName(),new int[]{0});
        ReflectionHelpers.setField(focus,"characteristics",c);
        ReflectionHelpers.setField(focus,"builder",builder);
        ReflectionHelpers.setField(focus,"configured",true);
        ReflectionHelpers.setField(focus,"detectionMode",2);
        ReflectionHelpers.setField(focus,"continuousMode",4);
        ReflectionHelpers.setField(focus,"savedAfMode",1);
        assertFalse(observe(1,START,100));
        TappedSubjectTracker tracker = ReflectionHelpers.getField(focus,"tracker");
        assertTrue(tracker.select(List.of(new TappedSubjectTracker.Face(
                new TappedSubjectTracker.Box(100,100,300,350),7,90,new int[]{150,150},null)),
                150,150,true,1,START));
        ReflectionHelpers.setField(focus,"selectedMapping",mapping);
        assertTrue(ReflectionHelpers.callInstanceMethod(focus,"writeRegion",
                ReflectionHelpers.ClassParameter.from(long.class,START)));
        writes().clear();
    }

    private boolean observe(long frame, long timestamp, int left) {
        return observe(frame,timestamp,left,2);
    }

    private boolean observe(long frame, long timestamp, int left, int afState) {
        CaptureResult result = Shadow.newInstanceOf(CaptureResult.class);
        ResultShadow rs = Shadow.extract(result);
        rs.request = request; rs.number = frame; rs.values.putAll(values);
        rs.values.put(CaptureResult.SENSOR_TIMESTAMP.getName(),timestamp);
        Face face = Shadow.newInstanceOf(Face.class);
        ((FaceShadow)Shadow.extract(face)).left = left;
        rs.values.put(CaptureResult.STATISTICS_FACES.getName(),new Face[]{face});
        rs.values.put(CaptureResult.CONTROL_AF_STATE.getName(),afState);
        return focus.observe(request,result,timestamp,true,400,400,mapping);
    }

    @Test public void everyPresetGatesActualRegionWritesAtItsExactBoundary() {
        for (SubjectFocusPolicy.Response response : SubjectFocusPolicy.Response.values()) {
            focus.invalidate(); values.clear(); start(response);
            assertFalse(observe(2,START+response.intervalNs-1,102));
            assertTrue(writes().isEmpty());
            assertTrue(observe(3,START+response.intervalNs,104));
            assertEquals(List.of(CaptureRequest.CONTROL_AF_REGIONS.getName()),writes());
            assertEquals(0,values.get(CaptureRequest.CONTROL_AF_TRIGGER.getName()));
        }
    }

    @Test public void defaultPolicyIsUnchangedAndChangingPolicyRestoresThenRequiresRetap() {
        start(SubjectFocusPolicy.Response.NORMAL);
        long epoch = focus.epoch();
        assertFalse(focus.setPolicy(SubjectFocusPolicy.Target.EYE,SubjectFocusPolicy.Response.NORMAL));
        assertTrue(focus.active());
        assertTrue(focus.setPolicy(SubjectFocusPolicy.Target.FACE,SubjectFocusPolicy.Response.SLOW));
        assertFalse(focus.active());
        assertTrue(focus.epoch()>epoch);
        assertEquals(1,values.get(CaptureRequest.CONTROL_AF_MODE.getName()));
        assertFalse(focus.expire(epoch,START+600_000_000L));
        assertFalse(writes().contains(CaptureRequest.CONTROL_AF_TRIGGER.getName()));
    }

    @Test public void externalManualInfinityOwnerIsNeverOverwrittenByPolicyChange() {
        start(SubjectFocusPolicy.Response.NORMAL);
        values.put(CaptureRequest.CONTROL_AF_MODE.getName(),0);
        values.put(CaptureRequest.LENS_FOCUS_DISTANCE.getName(),0f);
        assertFalse(focus.setPolicy(SubjectFocusPolicy.Target.FACE,SubjectFocusPolicy.Response.FAST));
        assertTrue(writes().isEmpty());
        assertEquals(0f,(Float)values.get(CaptureRequest.LENS_FOCUS_DISTANCE.getName()),0f);
        assertFalse(focus.active());
    }

    @Test public void staleFramesCannotRefreshSelectionAndAllPresetsKeepTheLossDeadline() {
        start(SubjectFocusPolicy.Response.FAST);
        assertFalse(observe(1,START-1,100));
        assertTrue(focus.expire(focus.epoch(),START+500_000_001L));
        assertFalse(focus.active());
        assertFalse(observe(3,START+600_000_000L,100));
        assertFalse(focus.active());
    }

    @Test public void explicitFacePolicyReportsFaceSelectionRatherThanMissingEyes() {
        start(SubjectFocusPolicy.Response.NORMAL);
        focus.setPolicy(SubjectFocusPolicy.Target.FACE,SubjectFocusPolicy.Response.NORMAL);
        TappedSubjectTracker tracker = ReflectionHelpers.getField(focus,"tracker");
        assertTrue(tracker.select(List.of(new TappedSubjectTracker.Face(
                new TappedSubjectTracker.Box(100,100,300,350),7,90,new int[]{150,150},null)),
                150,150,true,2,START+1));
        ReflectionHelpers.callInstanceMethod(focus,"writeRegion",
                ReflectionHelpers.ClassParameter.from(long.class,START+1));
        assertEquals(SubjectAutoFocus.Status.FACE_SELECTED,focus.status());
        assertFalse(writes().contains(CaptureRequest.CONTROL_AF_TRIGGER.getName()));
    }

    @Test public void invalidPolicyDoesNotRetireTheCurrentSelectionOrWriteRequests() {
        start(SubjectFocusPolicy.Response.NORMAL);
        long epoch = focus.epoch();
        assertThrows(IllegalArgumentException.class,() ->
                focus.setPolicy(null,SubjectFocusPolicy.Response.NORMAL));
        assertThrows(IllegalArgumentException.class,() ->
                focus.setPolicy(SubjectFocusPolicy.Target.EYE,null));
        assertTrue(focus.active());
        assertEquals(epoch,focus.epoch());
        assertTrue(writes().isEmpty());
    }

    @Test public void automaticPolicyAcquiresOnlyThroughQualifiedContinuousFrame() {
        start(SubjectFocusPolicy.Response.NORMAL);
        focus.cancel(SubjectAutoFocus.Status.READY,true);
        assertFalse(focus.setPolicy(SubjectFocusPolicy.Target.AUTO_FACE,
                SubjectFocusPolicy.Response.NORMAL));
        values.put(CaptureRequest.CONTROL_AF_MODE.getName(),4);
        values.put(CaptureRequest.CONTROL_AF_TRIGGER.getName(),0);
        ReflectionHelpers.setField(focus,"lastFrame",0L);
        ReflectionHelpers.setField(focus,"lastTimestamp",0L);
        writes().clear();

        assertTrue(observe(1,START,100,CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED));
        assertTrue(focus.active());
        assertEquals(SubjectAutoFocus.Status.FACE_SELECTED,focus.status());
        assertEquals(4,values.get(CaptureRequest.CONTROL_AF_MODE.getName()));
        assertEquals(List.of(CaptureRequest.CONTROL_AF_REGIONS.getName()),writes());
    }

    @Test public void automaticPolicyDoesNotAcquireWhileContinuousFocusIsScanning() {
        start(SubjectFocusPolicy.Response.NORMAL);
        focus.cancel(SubjectAutoFocus.Status.READY,true);
        focus.setPolicy(SubjectFocusPolicy.Target.AUTO_FACE,SubjectFocusPolicy.Response.NORMAL);
        values.put(CaptureRequest.CONTROL_AF_MODE.getName(),4);
        values.put(CaptureRequest.CONTROL_AF_TRIGGER.getName(),0);
        ReflectionHelpers.setField(focus,"lastFrame",0L);
        ReflectionHelpers.setField(focus,"lastTimestamp",0L);
        writes().clear();

        assertFalse(observe(1,START,100,CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN));
        assertFalse(focus.active());
        assertTrue(writes().isEmpty());
    }

    @Test public void stabilizationAndZoomRemainHardGeometryGates() {
        for (String key : List.of(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE.getName(),
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE.getName(),
                CaptureRequest.CONTROL_ZOOM_RATIO.getName())) {
            focus.invalidate(); values.clear(); start(SubjectFocusPolicy.Response.FAST);
            if (key.equals(CaptureRequest.CONTROL_ZOOM_RATIO.getName())) values.put(key,2f);
            else values.put(key,1);
            assertTrue(observe(2,START+100_000_000L,102));
            assertFalse(focus.active());
            assertEquals(SubjectAutoFocus.Status.MAPPING_UNKNOWN,focus.status());
            assertEquals(1,values.get(CaptureRequest.CONTROL_AF_MODE.getName()));
            assertFalse(writes().contains(CaptureRequest.CONTROL_AF_TRIGGER.getName()));
            assertFalse(writes().contains(key));
        }
    }

    @Test public void lifecycleInvalidationNeverRestoresIntoAnOldBuilder() {
        start(SubjectFocusPolicy.Response.NORMAL);
        long old = focus.epoch();
        focus.invalidate();
        assertTrue(writes().isEmpty());
        assertFalse(focus.active());
        assertFalse(focus.expire(old,START+600_000_000L));
        assertTrue(writes().isEmpty());
    }
}
