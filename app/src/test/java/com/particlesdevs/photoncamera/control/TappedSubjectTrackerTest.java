package com.particlesdevs.photoncamera.control;

import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class TappedSubjectTrackerTest {
    private static TappedSubjectTracker.Face face(int id, int x) {
        return new TappedSubjectTracker.Face(new TappedSubjectTracker.Box(x,100,x+200,400),
                id,90,new int[]{x+50,150},null);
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
}
