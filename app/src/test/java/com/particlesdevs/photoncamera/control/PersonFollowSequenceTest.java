package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.control.TappedSubjectTracker.Box;
import com.particlesdevs.photoncamera.control.TappedSubjectTracker.Face;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * Synthetic 30 fps sequences through the same call pattern SubjectAutoFocus uses: update while locked;
 * once lost, hold and try {@code selectAutomatic} (remembered person only) on every frame.
 */
public class PersonFollowSequenceTest {
    private static final long FRAME_NS = 33_000_000L;
    private static final int W = 4000, H = 3000;

    private static final class Person {
        final int faceBin, shirtBin;
        double cx, cy, w, h;
        boolean visible = true;
        Person(int faceBin, int shirtBin, double cx, double cy, double w) {
            this.faceBin = faceBin; this.shirtBin = shirtBin; this.cx = cx; this.cy = cy; this.w = w; this.h = w * 1.3;
        }
        Box box() {
            return new Box((int) Math.max(0, cx - w / 2), (int) Math.max(0, cy - h / 2),
                    (int) Math.min(W, cx + w / 2), (int) Math.min(H, cy + h / 2));
        }
        boolean inFrame() { Box b = box(); return visible && b.right - b.left > w * 0.3 && b.bottom > b.top; }
        float[] hist() {
            float[] f = new float[2 * AppearanceHistogram.BINS];
            f[faceBin * 9] = 0.9f; f[(faceBin * 9 + 1) % AppearanceHistogram.BINS] = 0.1f;
            f[AppearanceHistogram.BINS + shirtBin * 9] = 0.9f; f[AppearanceHistogram.BINS + (shirtBin * 9 + 2) % AppearanceHistogram.BINS] = 0.1f;
            return f;
        }
    }

    /** Mirror of the SubjectAutoFocus lost/hold/search loop around the real tracker. */
    private static final class Rig {
        final TappedSubjectTracker t = new TappedSubjectTracker();
        final List<Person> people = new ArrayList<>();
        long frame = 1, ts = 1_000_000_000L;
        boolean searching;
        Person locked;

        Rig() {
            t.setFrame(new Box(0, 0, W, H));
            t.setAppearance(b -> {
                Person best = null; double d = Double.MAX_VALUE;
                for (Person p : people) {
                    if (!p.inFrame()) continue;
                    Box pb = p.box();
                    double dd = Math.hypot((pb.left + pb.right) / 2.0 - (b.left + b.right) / 2.0, (pb.top + pb.bottom) / 2.0 - (b.top + b.bottom) / 2.0);
                    if (dd < d) { d = dd; best = p; }
                }
                return best == null ? null : best.hist();
            });
        }

        List<Face> faces() {
            List<Face> l = new ArrayList<>();
            for (Person p : people) if (p.inFrame()) l.add(new Face(p.box(), -1, 90, null, null));
            return l;
        }

        void tap(Person p) {
            assertTrue(t.select(faces(), p.cx, p.cy, false, frame, ts));
            locked = p; searching = false;
        }

        /** Advances one frame; returns the person (by box match) the lock sits on, or null. */
        Person step() {
            frame++; ts += FRAME_NS;
            List<Face> f = faces();
            if (!searching) {
                if (!t.update(t.generation(), f, frame, ts)) searching = true;
            } else if (t.memory().expired(ts)) {
                t.forgetPerson();
                searching = false;
                return null;
            } else if (t.memory().isSet() && t.selectAutomatic(f, false, frame, ts)) searching = false;
            if (searching) return null;
            Box r = t.region();
            for (Person p : people) if (p.inFrame() && p.box().overlap(r) > 0.8) return p;
            return null;
        }
    }

    private static int run(Rig r, int frames, Person expect, int[] falseSwitches) {
        int firstLocked = -1;
        for (int i = 0; i < frames; i++) {
            Person p = r.step();
            if (p != null && p != expect) falseSwitches[0]++;
            if (p == expect && firstLocked < 0) firstLocked = i;
            if (p == null) firstLocked = -1;
        }
        return firstLocked;
    }

    @Test public void exitAndReenterWithScaleChangeAndEdgeClipping() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 400), b = new Person(5, 6, 3300, 1500, 400);
        r.people.add(a); r.people.add(b);
        r.tap(a);
        int[] fs = {0};
        // walks off the left edge
        for (int i = 0; i < 60; i++) { a.cx -= 45; r.step(); }
        assertTrue(r.searching);
        // away for 2 s, then re-enters 1.4x closer, partly clipped at the left edge
        a.visible = false;
        for (int i = 0; i < 60; i++) r.step();
        a.visible = true; a.w = 560; a.h = 728; a.cx = 120; a.cy = 1600;
        int latency = -1;
        for (int i = 0; i < 60; i++) {
            Person p = r.step();
            if (p == b) fs[0]++;
            if (p == a) { latency = i; break; }
            a.cx += 9;
        }
        System.out.println("reentry latency frames=" + latency + " (" + latency * 33 + " ms) falseSwitches=" + fs[0]);
        assertTrue("re-acquired", latency >= 0);
        assertTrue("within 0.5 s of being visible", latency <= 15);
        assertEquals(0, fs[0]);
    }

    @Test public void briefOcclusionIsRecoveredImmediately() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 400);
        r.people.add(a);
        r.tap(a);
        run(r, 10, a, new int[1]);
        a.visible = false;
        for (int i = 0; i < 12; i++) r.step();
        assertTrue(r.searching);
        a.visible = true;
        assertSame(a, r.step());
    }

    @Test public void otherPersonStandingWhereTheSubjectWasIsNeverTaken() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 400), b = new Person(5, 6, 2000, 1500, 400);
        r.people.add(a);
        r.tap(a);
        run(r, 5, a, new int[1]);
        a.visible = false;
        r.people.add(b);
        int[] fs = {0};
        run(r, 90, a, fs);
        assertEquals("never switches to the other person", 0, fs[0]);
        assertTrue(r.searching);
        a.visible = true; a.cx = 800;
        assertSame(a, r.step());
    }

    @Test public void twoPeopleCrossingThenSeparatingKeepsTheSameSubject() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 1000, 1500, 400), b = new Person(5, 6, 3000, 1500, 400);
        r.people.add(a); r.people.add(b);
        r.tap(a);
        int[] fs = {0};
        for (int i = 0; i < 90; i++) {
            a.cx += 22; b.cx -= 22;          // cross at the middle, 1 s apart
            Person p = r.step();
            if (p == b) fs[0]++;
        }
        assertEquals("never locks onto the other person", 0, fs[0]);
        assertNotNull(r.locked);
        assertFalse("A is locked again after separation", r.searching);
        assertTrue(r.t.region().overlap(a.box()) > 0.8);
    }

    @Test public void lookalikeInTheSameClothesIsNotClaimedWhenAmbiguous() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 400), twin1 = new Person(1, 2, 700, 1500, 400), twin2 = new Person(1, 2, 3300, 1500, 400);
        r.people.add(a);
        r.tap(a);
        run(r, 5, a, new int[1]);
        a.visible = false;
        r.people.add(twin1); r.people.add(twin2);
        for (int i = 0; i < 30; i++) assertNull(r.step());
    }

    @Test public void memoryExpiresAfterTheTimeout() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 400);
        r.people.add(a);
        r.tap(a);
        run(r, 5, a, new int[1]);
        a.visible = false;
        r.ts += PersonMemory.REACQUIRE_TIMEOUT_NS + 1_000_000_000L;
        r.step();
        assertNull(r.step());
        a.visible = true;
        assertNull(r.step());
        assertFalse(r.t.memory().isSet());
    }

    @Test public void gradualScaleChangeKeepsTheLock() {
        Rig r = new Rig();
        Person a = new Person(1, 2, 2000, 1500, 300);
        r.people.add(a);
        r.tap(a);
        for (int i = 0; i < 150; i++) {
            a.w *= 1.006; a.h = a.w * 1.3;
            assertSame("frame " + i, a, r.step());
        }
    }
}
