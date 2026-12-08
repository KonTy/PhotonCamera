package com.particlesdevs.photoncamera.control;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class TappedSubjectTrackerTest {
    private static TappedSubjectTracker.Face face(int id, int x) {
        return new TappedSubjectTracker.Face(new TappedSubjectTracker.Box(x,100,x+200,400),
                id,90,new int[]{x+50,150},null);
    }

    @Test public void facePolicyNeverClaimsEyesAndPolicyChangesRequireANewTap() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        tracker.setTargetPolicy(SubjectFocusPolicy.Target.FACE);
        assertTrue(tracker.select(List.of(face(7,100)),150,150,true,1,1_000_000_000L));
        assertEquals(TappedSubjectTracker.State.FACE,tracker.state());
        assertEquals(200,tracker.region().right - tracker.region().left);
        long old = tracker.generation();
        tracker.setTargetPolicy(SubjectFocusPolicy.Target.EYE);
        assertFalse(tracker.active());
        assertFalse(tracker.update(old,List.of(face(7,100)),2,1_033_000_000L));
        assertTrue(tracker.select(List.of(face(7,100)),150,150,true,2,1_033_000_000L));
        assertEquals(TappedSubjectTracker.State.EYE,tracker.state());
    }

    @Test public void eyeOcclusionReportsFaceAndNeverChangesToOtherEye() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        assertTrue(tracker.select(List.of(face(7,100)),150,150,true,1,1_000_000_000L));
        TappedSubjectTracker.Face occluded = new TappedSubjectTracker.Face(
                new TappedSubjectTracker.Box(100,100,300,400),7,90,null,new int[]{250,150});
        assertTrue(tracker.update(tracker.generation(),List.of(occluded),2,1_033_000_000L));
        assertEquals(TappedSubjectTracker.State.FACE,tracker.state());
        assertTrue(tracker.update(tracker.generation(),List.of(face(7,100)),3,1_066_000_000L));
        assertEquals(TappedSubjectTracker.State.EYE,tracker.state());
        assertFalse(tracker.update(tracker.generation(),List.of(face(7,100)),3,1_099_000_000L));
        assertTrue(tracker.expire(1_566_000_001L));
        assertFalse(tracker.active());
    }

    @Test public void explicitSelectionAndLossNeverReacquireAnotherId() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        assertFalse(tracker.update(tracker.generation(),List.of(face(7,100)),1,1_000_000_000L));
        assertTrue(tracker.select(List.of(face(7,100)),150,150,true,1,1_000_000_000L));
        assertTrue(tracker.update(tracker.generation(),List.of(face(7,110)),2,1_033_000_000L));
        assertFalse(tracker.update(tracker.generation(),List.of(face(8,110)),3,1_066_000_000L));
        assertFalse(tracker.active());
        assertFalse(tracker.update(tracker.generation(),List.of(face(8,110)),4,1_099_000_000L));
        assertTrue(tracker.select(List.of(face(8,110)),160,150,true,4,1_099_000_000L));
    }

    @Test public void overlappingFaceAndStaleGenerationCannotSwitchSelection() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        assertTrue(tracker.select(List.of(face(7,100)),150,150,true,1,1_000_000_000L));
        long old = tracker.generation();
        tracker.reset();
        assertFalse(tracker.update(old,List.of(face(7,100)),2,1_033_000_000L));
        assertFalse(tracker.select(List.of(face(7,100),face(8,200)),150,150,true,3,1_066_000_000L));
        assertEquals(TappedSubjectTracker.State.AMBIGUOUS,tracker.state());
    }

    @Test public void geometryUsesActualShaderRotationMirrorAndCropOffset() {
        float[] transform = {1,0,0,0,0,-1,0,0,0,0,1,0,0,1,0,1};
        SubjectFrameMapping mapping = new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,
                180,false,transform);
        double[] point = mapping.sensorPoint(250,500,new TappedSubjectTracker.Box(1000,500,5000,3500),
                4000,3000);
        assertArrayEquals(new double[]{2000,2750},point,.001);
        transform[1] = .2f;
        assertTrue(mapping.valid()); // The draw snapshot owns its matrix copy.
        assertFalse(new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,false,transform).valid());
    }

    @Test public void automaticAcquisitionRequiresOneValidUnambiguousFace() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        tracker.setTargetPolicy(SubjectFocusPolicy.Target.AUTO_FACE);
        assertTrue(tracker.selectAutomatic(List.of(face(7,100)), true,
                1,1_000_000_000L));
        assertEquals(TappedSubjectTracker.State.FACE, tracker.state());
        tracker.reset();
        tracker.forgetPerson();
        assertTrue(tracker.selectAutomatic(List.of(face(7,100),face(8,400)), true,
                2,1_033_000_000L));
        assertTrue(tracker.provisional());
        tracker.reset();
        tracker.forgetPerson();
        assertFalse(tracker.selectAutomatic(List.of(), true,3,1_066_000_000L));
    }

    @Test public void automaticEyeKeepsTransientFaceFallbackWithoutIdentityState() {
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        tracker.setTargetPolicy(SubjectFocusPolicy.Target.AUTO_EYE);
        TappedSubjectTracker.Face noEyes = new TappedSubjectTracker.Face(
                new TappedSubjectTracker.Box(100,100,300,400),7,90,null,null);
        assertTrue(tracker.selectAutomatic(List.of(noEyes), true,
                1,1_000_000_000L));
        assertEquals(TappedSubjectTracker.State.FACE,tracker.state());
        assertEquals(new TappedSubjectTracker.Box(100,100,300,400).area(),
                tracker.region().area(),0);
    }
}
