package com.particlesdevs.photoncamera.tracking;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.control.AppearanceHistogram;
import com.particlesdevs.photoncamera.tracking.SubjectTracker.LockState;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SubjectTrackerTest {
    private static final long FRAME_NS = 33_000_000L;

    private static final class Person {
        final int faceBin, shirtBin;
        double cx, cy, w; // face centre and width; body derived
        boolean visible = true, bodyOnly;
        float faceScore = 0.9f;
        Person(int faceBin, int shirtBin, double cx, double cy, double w) {
            this.faceBin = faceBin; this.shirtBin = shirtBin; this.cx = cx; this.cy = cy; this.w = w;
        }
        Box face() { return Box.centered(cx, cy, w, w * 1.25); }
        Box body() { return new Box(cx - w * 1.4, cy - w * 0.7, cx + w * 1.4, cy + w * 6); }
        boolean inFrame() {
            Box f = face();
            double vis = Math.max(0, Math.min(1, f.right) - Math.max(0, f.left)) / f.width();
            return visible && vis > 0.3;
        }
        float[] hist() {
            float[] f = new float[2 * AppearanceHistogram.BINS];
            f[faceBin * 9] = 0.9f; f[(faceBin * 9 + 1) % AppearanceHistogram.BINS] = 0.1f;
            f[AppearanceHistogram.BINS + shirtBin * 9] = 0.9f;
            f[AppearanceHistogram.BINS + (shirtBin * 9 + 2) % AppearanceHistogram.BINS] = 0.1f;
            return f;
        }
        Detection faceDet() {
            Box b = face();
            return new Detection(Detection.Kind.FACE, b, faceScore,
                    new double[]{cx - w * 0.2, cy - w * 0.1}, new double[]{cx + w * 0.2, cy - w * 0.1}, hist());
        }
        Detection bodyDet() { return new Detection(Detection.Kind.PERSON, body(), 0.8f, null, null, hist()); }
    }

    private static final class Rig {
        final SubjectTracker t = new SubjectTracker();
        final List<Person> people = new ArrayList<>();
        final boolean withBodies;
        long ts = 1_000_000_000L;
        Rig(boolean withBodies) { this.withBodies = withBodies; }

        void step() {
            ts += FRAME_NS;
            List<Detection> d = new ArrayList<>();
            for (Person p : people) {
                if (!p.inFrame()) continue;
                if (!p.bodyOnly) d.add(p.faceDet());
                if (withBodies) d.add(p.bodyDet());
            }
            t.update(d, ts);
        }
        void run(int n) { for (int i = 0; i < n; i++) step(); }
        Person lockedPerson() {
            SubjectTracker.Target tg = t.target();
            if (tg == null || tg.state != LockState.TRACKING) return null;
            for (Person p : people) if (p.inFrame() && p.face().iou(tg.faceBox != null ? tg.faceBox : p.face()) > 0.5
                    && (tg.faceBox != null || p.body().iou(tg.box) > 0.5)) return p;
            return null;
        }
    }

    @Test public void targetAdvancesBetweenDetections() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.3, 0.4, 0.08);
        r.people.add(a);
        for (int i = 0; i < 20; i++) { a.cx += 0.005; r.step(); }
        assertTrue(r.t.lock(r.t.tracks().get(0).id, r.ts));
        double x0 = r.t.target().cx();
        double x1 = r.t.targetAt(r.ts + 100_000_000L).cx();
        assertTrue("moves along its velocity", x1 > x0 + 0.005);
    }

    @Test public void idsAreStableThroughMotionAndDropouts() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.3, 0.4, 0.08), b = new Person(5, 6, 0.7, 0.4, 0.08);
        r.people.add(a); r.people.add(b);
        r.run(5);
        int ida = r.t.tracks().get(0).id, idb = r.t.tracks().get(1).id;
        for (int i = 0; i < 60; i++) {
            a.cx += 0.004; b.cx -= 0.004;
            a.visible = !(i >= 20 && i < 24);
            r.step();
        }
        assertEquals(2, r.t.tracks().size());
        assertEquals(ida, r.t.tracks().get(0).id);
        assertEquals(idb, r.t.tracks().get(1).id);
    }

    @Test public void lowScoreFrameKeepsTheTrack() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.5, 0.5, 0.1);
        r.people.add(a);
        r.run(5);
        int id = r.t.tracks().get(0).id;
        a.faceScore = 0.3f;
        r.run(10);
        a.faceScore = 0.9f;
        r.run(5);
        assertEquals(1, r.t.tracks().size());
        assertEquals(id, r.t.tracks().get(0).id);
    }

    @Test public void tapLocksFaceAndPicksEye() {
        Rig r = new Rig(true);
        Person a = new Person(1, 2, 0.4, 0.4, 0.1);
        r.people.add(a);
        r.run(5);
        assertTrue(r.t.lockAt(0.4, 0.4, r.ts));
        r.step();
        SubjectTracker.Target tg = r.t.target();
        assertEquals(LockState.TRACKING, tg.state);
        assertNotNull(tg.faceBox);
        assertNotNull(tg.personBox);
        assertNotNull(tg.eye);
        assertTrue(tg.eyeBox.width() < tg.faceBox.width() * 0.4);
        assertFalse(r.t.lockAt(0.95, 0.95, r.ts));
    }

    @Test public void turningAwayKeepsTrackingThePersonBox() {
        Rig r = new Rig(true);
        Person a = new Person(1, 2, 0.5, 0.3, 0.08);
        r.people.add(a);
        r.run(5);
        assertTrue(r.t.lockAt(0.5, 0.3, r.ts));
        a.bodyOnly = true;
        r.run(30);
        SubjectTracker.Target tg = r.t.target();
        assertEquals(LockState.TRACKING, tg.state);
        assertNull(tg.eye);
        assertEquals(a.body().cx(), tg.box.cx(), 0.02);
        a.bodyOnly = false;
        r.run(5);
        assertNotNull(r.t.target().faceBox);
    }

    @Test public void reacquiresAfterExitAndReentryWithScaleChangeAndNeverClaimsAnotherPerson() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.5, 0.4, 0.1), b = new Person(5, 6, 0.85, 0.4, 0.1);
        r.people.add(a); r.people.add(b);
        r.run(5);
        assertTrue(r.t.lockAt(0.5, 0.4, r.ts));
        for (int i = 0; i < 40; i++) { a.cx -= 0.012; r.step(); }
        assertTrue(r.t.lockState() == LockState.SEARCHING || r.t.lockState() == LockState.TRACKING);
        a.visible = false;
        for (int i = 0; i < 60; i++) { r.step(); assertNotSame(b, r.lockedPerson()); }
        assertEquals(LockState.SEARCHING, r.t.lockState());
        assertNotNull(r.t.target().box);
        a.visible = true; a.w = 0.14; a.cx = 0.03; a.cy = 0.45;
        int latency = -1;
        for (int i = 0; i < 30 && latency < 0; i++) { r.step(); if (r.lockedPerson() == a) latency = i; }
        assertTrue("re-entry not re-acquired", latency >= 0 && latency <= 6);
    }

    @Test public void otherPersonInTheOldSpotIsNotClaimed() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.5, 0.4, 0.1), decoy = new Person(5, 6, 0.5, 0.4, 0.1);
        r.people.add(a);
        r.run(5);
        assertTrue(r.t.lockAt(0.5, 0.4, r.ts));
        a.visible = false; r.people.add(decoy);
        r.run(15); // coasting window
        for (int i = 0; i < 30; i++) { r.step(); assertNull(r.lockedPerson()); }
        assertEquals(LockState.SEARCHING, r.t.lockState());
    }

    @Test public void crossingPeopleDoNotStealTheLock() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.2, 0.4, 0.1), b = new Person(5, 6, 0.8, 0.4, 0.1);
        r.people.add(a); r.people.add(b);
        r.run(5);
        assertTrue(r.t.lockAt(0.2, 0.4, r.ts));
        int wrong = 0;
        for (int i = 0; i < 100; i++) {
            a.cx += 0.006; b.cx -= 0.006;
            r.step();
            Person p = r.lockedPerson();
            if (p == b) wrong++;
        }
        assertEquals(0, wrong);
        assertSame(a, r.lockedPerson());
    }

    @Test public void identicalTwinsAreAmbiguousAndNeverClaimed() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.5, 0.4, 0.1);
        r.people.add(a);
        r.run(5);
        assertTrue(r.t.lockAt(0.5, 0.4, r.ts));
        a.visible = false;
        r.run(40);
        r.people.add(new Person(1, 2, 0.45, 0.4, 0.1));
        r.people.add(new Person(1, 2, 0.55, 0.4, 0.1));
        for (int i = 0; i < 10; i++) { r.step(); assertEquals(LockState.SEARCHING, r.t.lockState()); }
    }

    @Test public void memoryExpiresAfterThirtySeconds() {
        Rig r = new Rig(false);
        Person a = new Person(1, 2, 0.5, 0.4, 0.1);
        r.people.add(a);
        r.run(5);
        assertTrue(r.t.lockAt(0.5, 0.4, r.ts));
        a.visible = false;
        r.run(40);
        assertEquals(LockState.SEARCHING, r.t.lockState());
        r.ts += SubjectTracker.REACQUIRE_TIMEOUT_NS;
        r.step();
        assertEquals(LockState.NONE, r.t.lockState());
        assertNull(r.t.target());
    }

    @Test public void autoLockIsProvisionalPrefersProminentFaceAndDropsWhenLost() {
        Rig r = new Rig(false);
        Person small = new Person(1, 2, 0.2, 0.3, 0.05), big = new Person(5, 6, 0.55, 0.45, 0.14);
        r.people.add(small); r.people.add(big);
        r.run(5);
        assertTrue(r.t.autoLock(r.ts));
        assertTrue(r.t.provisional());
        assertEquals(big.face().cx(), r.t.target().box.cx(), 0.03);
        big.visible = false;
        r.run(20);
        assertEquals(LockState.NONE, r.t.lockState());
        assertTrue(r.t.autoLock(r.ts));
        assertEquals(small.face().cx(), r.t.target().box.cx(), 0.03);
    }
}
