package com.particlesdevs.photoncamera.control;

import java.util.Arrays;
import java.util.Collections;

/** Executes product geometry/continuity without Android, a detector, or a native backend. */
public final class SubjectGeometryChecks {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static TappedSubjectTracker.Face face(int id, int offset, int[] left, int[] right) {
        return new TappedSubjectTracker.Face(new TappedSubjectTracker.Box(100 + offset, 100, 300 + offset, 400),
                id, 90, left, right);
    }
    private static TappedSubjectTracker.Face face(int id, int offset) {
        return face(id, offset, new int[]{160 + offset, 180}, new int[]{240 + offset, 180});
    }
    private static boolean select(TappedSubjectTracker tracker, boolean full) {
        return tracker.select(Collections.singletonList(face(full ? 7 : -1, 0)), 160, 180, full, 1, 1_000_000_000L);
    }
    private static void selection() {
        TappedSubjectTracker t = new TappedSubjectTracker();
        check(select(t, true), "explicit selection");
        check(t.state() == TappedSubjectTracker.State.EYE, "FULL plausible selected eye");
        check(t.region().contains(160, 180), "chosen left eye");
        long generation = t.generation();
        check(t.update(generation, Collections.singletonList(face(7, 5)), 2, 1_050_000_000L), "moving same ID");
        check(t.region().contains(165, 180), "eye region moves");
        check(t.update(generation, Collections.singletonList(face(7, 10, null, new int[]{250, 180})),
                3, 1_100_000_000L), "occluded eye face fallback");
        check(t.state() == TappedSubjectTracker.State.FACE, "never switches eye on occlusion");
        check(t.update(generation, Collections.singletonList(face(7, 12)), 4, 1_150_000_000L), "eye returns");
        check(t.state() == TappedSubjectTracker.State.EYE, "same eye regained while face remained continuous");
        check(!t.update(generation, Collections.singletonList(face(8, 12)), 5, 1_200_000_000L), "different ID refused");
        check(t.state() == TappedSubjectTracker.State.LOST && !t.active(), "ID change stops");
        check(!t.update(t.generation(), Collections.singletonList(face(8, 12)), 6, 1_250_000_000L),
                "no reacquisition after loss");
        check(select(t, false), "SIMPLE selection");
        check(t.state() == TappedSubjectTracker.State.FACE, "SIMPLE ignores all eye landmarks");
        check(t.update(t.generation(), Collections.singletonList(face(-1, 5)), 2, 1_050_000_000L),
                "SIMPLE bounded geometric continuity");
        check(!t.update(t.generation(), Collections.emptyList(), 3, 1_100_000_000L), "empty detection loses");
        check(t.state() == TappedSubjectTracker.State.LOST, "occlusion cannot silently reacquire");
        check(!t.select(Collections.singletonList(face(-1, 0)), 160, 180, true, 1, 1_000_000_000L),
                "FULL missing ID not a stable identity");
        check(!t.select(Arrays.asList(face(7, 0), face(8, 20)), 160, 180, true, 1, 1_000_000_000L),
                "overlapping selection refused");
        check(t.state() == TappedSubjectTracker.State.AMBIGUOUS, "ambiguity state");
        check(!t.select(Arrays.asList(face(7, 0), face(7, 400)), 160, 180, true, 1, 1_000_000_000L),
                "duplicate FULL ID refused even far away");
        check(select(t, true), "fresh re-selection");
        check(!t.update(t.generation(), Arrays.asList(face(7, 0), face(8, 190)), 2, 1_050_000_000L),
                "small overlap stops tracking");
        check(t.state() == TappedSubjectTracker.State.AMBIGUOUS, "overlap ambiguity");
        check(select(t, true), "reselect after ambiguity");
        check(!t.update(t.generation(), Collections.singletonList(face(7, 500)), 2, 1_050_000_000L),
                "far same-ID reuse refused");
        check(select(t, true), "reselect for deadline");
        check(!t.update(t.generation(), Collections.singletonList(face(7, 0)), 2, 1_500_000_001L),
                "gap greater than 500ms loses");
        check(t.state() == TappedSubjectTracker.State.LOST, "deadline no reacquire");
        check(select(t, true), "reselect for staleness");
        generation = t.generation();
        check(!t.update(generation - 1, Collections.singletonList(face(8, 0)), 2, 1_050_000_000L),
                "stale selection generation discarded");
        check(!t.update(generation, Collections.singletonList(face(8, 0)), 1, 1_050_000_000L),
                "duplicate/out-of-order frame discarded");
        check(!t.update(generation, Collections.singletonList(face(8, 0)), 2, 1_000_000_000L),
                "timestamp not increasing discarded");
        check(t.active() && t.state() == TappedSubjectTracker.State.EYE, "stale frames cannot change target");
        check(t.expire(1_500_000_001L) && !t.active(), "no-frame deadline");
        check(select(t, true), "selection before lifecycle clear");
        generation = t.generation(); t.reset();
        check(t.state() == TappedSubjectTracker.State.NONE && t.region() == null, "reset clears geometry");
        check(!t.update(generation, Collections.singletonList(face(7, 0)), 2, 1_050_000_000L), "reset cannot revive");
        check(!t.select(Collections.singletonList(face(7, 0)), Double.NaN, 180, true, 1, 1_000_000_000L),
                "non-finite tap refused");
        check(!t.select(Collections.nCopies(17, face(7, 0)), 160, 180, true, 1, 1_000_000_000L),
                "bounded face count");
        check(t.select(Collections.singletonList(face(7, 0, new int[]{160, 350}, null)),
                160, 180, true, 1, 1_000_000_000L), "implausible eye retains face");
        check(t.state() == TappedSubjectTracker.State.FACE, "lower-face landmark not trusted");
        check(t.select(Collections.singletonList(face(7, 0, new int[]{160, 350}, new int[]{240,180})),
                160, 340, true, 1, 1_000_000_000L), "invalid closer landmark does not hide available eye");
        check(t.state()==TappedSubjectTracker.State.EYE && t.region().contains(240,180),
                "initial selection uses nearest qualified eye, not nearest invalid coordinate");
        TappedSubjectTracker.Face low = new TappedSubjectTracker.Face(
                new TappedSubjectTracker.Box(200, 100, 400, 400), 8, 20, null, null);
        check(!t.select(Arrays.asList(face(7, 0), low), 160, 180, true, 1, 1_000_000_000L),
                "low-confidence overlapping face still ambiguous");
    }
    public static float[] texture(boolean flip) {
        float[] m = new float[16];
        m[0] = m[10] = m[15] = 1; m[5] = flip ? -1 : 1; m[13] = flip ? 1 : 0;
        return m;
    }
    private static void mapping() {
        TappedSubjectTracker.Box crop = new TappedSubjectTracker.Box(1000, 500, 5000, 3500);
        double[][] expected = {{4000,1250},{4000,2750},{2000,2750},{2000,1250}};
        for (int rotation = 0; rotation < 360; rotation += 90) {
            SubjectFrameMapping m = new SubjectFrameMapping(1, 1, 1200, 2200, 100, 100, 1000, 2000,
                    rotation, false, texture(true));
            check(m.valid(), "quarter-rotation snapshot");
            double[] p = m.sensorPoint(350, 600, crop, 4000, 3000);
            check(Math.abs(p[0] - expected[rotation / 90][0]) < .001
                    && Math.abs(p[1] - expected[rotation / 90][1]) < .001, "shader rotation " + rotation);
            SubjectFrameMapping mirror = new SubjectFrameMapping(1, 1, 1200, 2200, 100, 100, 1000, 2000,
                    rotation, true, texture(true));
            double[] mirrored = mirror.sensorPoint(350, 600, crop, 4000, 3000);
            check(Math.abs(mirrored[0] - p[0]) < .001 && Math.abs(mirrored[1] + p[1] - 4000) < .001,
                    "actual shader mirrors sensor/texture Y");
            double[] wide = m.sensorPoint(350, 600, crop, 1920, 1080);
            check(Math.abs(wide[1] - (2000 + (p[1] - 2000) * .75)) < .001, "16:9 centered stream crop");
            check(m.sensorPoint(0, 0, crop, 4000, 3000) == null, "blur-band tap refused");
        }
        SubjectFrameMapping m = new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,false,texture(true));
        check(m.sensorPoint(Double.POSITIVE_INFINITY, 100, crop, 4000,3000) == null, "infinite tap refused");
        check(m.sensorPoint(1000, 100, crop,4000,3000) == null, "right edge excluded");
        check(m.sensorPoint(100, 100, crop,0,3000) == null, "missing stream shape");
        float[] arbitrary = texture(true); arbitrary[4] = .1f;
        check(!new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,false,arbitrary).valid(),
                "projective/sheared surface transform refused");
        arbitrary = texture(true); arbitrary[0] = Float.NaN;
        check(!new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,false,arbitrary).valid(), "NaN transform");
        check(!new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,45,false,texture(true)).valid(),
                "unqualified rotation refused");
        check(!m.sameGeometry(new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,0,false,texture(true))),
                "rotation change invalidates selection");
        check(!m.sameGeometry(new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,true,texture(true))),
                "mirror change invalidates selection");
        check(!m.sameGeometry(new SubjectFrameMapping(1,1,1000,2000,1,0,999,2000,180,false,texture(true))),
                "layout/sharp viewport change invalidates selection");
        for (int angle = 0; angle < 360; angle += 90) {
            float[] rotation = texture(false);
            double rad = Math.toRadians(angle);
            rotation[0] = rotation[5] = (float) Math.cos(rad);
            rotation[1] = (float) Math.sin(rad); rotation[4] = -rotation[1];
            check(SubjectFrameMapping.rotationOf(rotation) == angle, "actual matrix quarter turn");
            rotation[12] = 1;
            check(SubjectFrameMapping.rotationOf(rotation) == -1, "translated draw matrix refused");
        }
        check(SubjectFrameMapping.rotationOf(new float[9]) == -1, "non-4x4 draw matrix");
        float[] almost = texture(false); almost[1] = .001f;
        check(SubjectFrameMapping.rotationOf(almost) == -1, "no rounded rotation qualification");
        float[] inset = texture(true); inset[0] = .98f; inset[12] = .01f;
        SubjectFrameMapping insetMapping = new SubjectFrameMapping(1,1,1000,2000,0,0,1000,2000,180,false,inset);
        check(insetMapping.valid(), "axis-aligned buffer inset accepted");
        check(Math.abs(insetMapping.sensorPoint(500, 1000, crop,4000,3000)[0] - 3000) < .001,
                "buffer inset inverse center within float producer precision");
        inset[0] = .1f;
        check(insetMapping.valid(), "snapshot copies producer matrix");
    }
    public static void main(String[] args) {
        selection(); mapping();
        System.out.println("PASS pure product geometry/continuity checks=" + checks
                + " backend=scalar-JVM optical/HAL/identity=UNQUALIFIED");
    }
}
