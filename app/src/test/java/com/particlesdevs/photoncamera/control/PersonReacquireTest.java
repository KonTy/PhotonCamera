package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.control.TappedSubjectTracker.Box;
import com.particlesdevs.photoncamera.control.TappedSubjectTracker.Face;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class PersonReacquireTest {
    private static Face face(int l, int t, int w, int h) {
        return new Face(new Box(l, t, l + w, t + h), -1, 90, null, null);
    }

    private static final long MS = 1_000_000L;

    @Test public void soleFaceAutoLocks() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        assertTrue(t.selectAutomatic(Collections.singletonList(face(100, 100, 200, 260)), false, 1, 10 * MS));
        assertFalse(t.provisional());
        assertTrue(t.active());
    }

    @Test public void severalFacesStartProvisionalOnLargest() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        List<Face> faces = Arrays.asList(face(0, 0, 100, 130), face(500, 100, 220, 290));
        assertTrue(t.selectAutomatic(faces, false, 1, 10 * MS));
        assertTrue(t.provisional());
        assertEquals(500, t.region().left);
    }

    @Test public void tapChoosesPersonAndExitReturnsToSamePerson() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        Face small = face(0, 0, 100, 130), big = face(500, 100, 220, 290);
        assertTrue(t.select(Arrays.asList(small, big), 50, 60, false, 1, 10 * MS));
        assertFalse(t.provisional());
        // Person leaves the frame.
        assertFalse(t.update(t.generation(), Collections.emptyList(), 2, 20 * MS));
        assertFalse(t.active());
        // A decoy of very different size is not taken.
        assertFalse(t.selectAutomatic(Collections.singletonList(face(300, 100, 260, 340)), false, 3, 30 * MS));
        // The same person returns somewhere else, among a decoy.
        List<Face> back = Arrays.asList(face(700, 200, 102, 133), face(100, 100, 260, 340));
        assertTrue(t.selectAutomatic(back, false, 4, 40 * MS));
        assertEquals(700, t.region().left);
        assertFalse(t.provisional());
    }

    @Test public void forgetPersonDropsMemory() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        t.select(Collections.singletonList(face(0, 0, 100, 130)), 10, 10, false, 1, 10 * MS);
        t.forgetPerson();
        assertFalse(t.memory().isSet());
    }

    private static float[] colour(int hueBin) {
        float[] h = new float[2 * AppearanceHistogram.BINS];
        h[hueBin * 9] = 1; h[AppearanceHistogram.BINS + hueBin * 9] = 1;
        return h;
    }

    @Test public void sameSizeDecoyWithDifferentColourIsNotTaken() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        Face me = face(0, 0, 100, 130), decoy = face(400, 100, 100, 130), twin = face(700, 50, 102, 131);
        t.setAppearance(b -> b.left == 400 ? colour(5) : colour(1));
        assertTrue(t.select(Arrays.asList(me, decoy), 50, 60, false, 1, 10 * MS));
        assertFalse(t.update(t.generation(), Collections.emptyList(), 2, 20 * MS));
        assertFalse(t.selectAutomatic(Collections.singletonList(decoy), false, 3, 30 * MS));
        assertTrue(t.selectAutomatic(Arrays.asList(decoy, twin), false, 4, 40 * MS));
        assertEquals(700, t.region().left);
    }
}
