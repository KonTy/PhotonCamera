package com.particlesdevs.photoncamera.control;

import java.util.List;

/** Transient geometry continuity, not biometric identity or a HAL identity guarantee. */
public final class TappedSubjectTracker {
    public static final long MAX_GAP_NS = 500_000_000L;
    public static final int MAX_FACES = 16;
    /** Colour floor for continuing an already locked person; spatial continuity already holds. */
    public static final double TRACK_COLOR_MIN = 0.4;
    public enum State { NONE, FACE, EYE, LOST, AMBIGUOUS }

    public static final class Box {
        public final int left, top, right, bottom;
        public Box(int left, int top, int right, int bottom) {
            this.left = left; this.top = top; this.right = right; this.bottom = bottom;
        }
        public boolean valid() { return right > left && bottom > top; }
        public boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
        public double area() { return (double) (right - left) * (bottom - top); }
        public double overlap(Box other) {
            double intersection = (double) Math.max(0, Math.min(right, other.right) - Math.max(left, other.left))
                    * Math.max(0, Math.min(bottom, other.bottom) - Math.max(top, other.top));
            return intersection / (area() + other.area() - intersection);
        }
        public boolean same(Box other) {
            return other != null && left == other.left && top == other.top
                    && right == other.right && bottom == other.bottom;
        }
    }

    public static final class Face {
        public final Box bounds;
        public final int id, score;
        public final int[] leftEye, rightEye;
        public Face(Box bounds, int id, int score, int[] leftEye, int[] rightEye) {
            this.bounds = bounds; this.id = id; this.score = score;
            this.leftEye = leftEye == null ? null : leftEye.clone();
            this.rightEye = rightEye == null ? null : rightEye.clone();
        }
        boolean valid() { return bounds != null && bounds.valid() && score >= 50 && score <= 100; }
    }

    private State state = State.NONE;
    private Face target;
    private long generation, lastFrame = -1, lastTimestamp = -1;
    private boolean full;
    private int eyeSide;
    private Box region;
    private final PersonMemory memory = new PersonMemory();
    private boolean provisional;
    private java.util.function.Function<Box, float[]> appearance;
    private SubjectFocusPolicy.Target targetPolicy = SubjectFocusPolicy.Target.EYE;

    public void setTargetPolicy(SubjectFocusPolicy.Target policy) {
        if (policy == null) throw new IllegalArgumentException("Missing subject target policy");
        if (targetPolicy != policy) {
            reset();
            targetPolicy = policy;
        }
    }

    public State state() { return state; }
    /** True while an arbitrary face is shown before the user has chosen a person. */
    public boolean provisional() { return provisional; }
    /** Supplies a colour histogram for a face box in the same space as the faces; may return null. */
    public void setAppearance(java.util.function.Function<Box, float[]> f) { appearance = f; }
    private float[] hist(Box b) { return appearance == null ? null : appearance.apply(b); }
    public PersonMemory memory() { return memory; }
    /** Sensor-space bounds of the frame, so partially visible faces at the edge still match. */
    public void setFrame(Box bounds) { memory.setFrame(bounds); }
    /** Forget the chosen person, e.g. on mode or lens change. */
    public void forgetPerson() { memory.clear(); }
    public boolean active() { return state == State.FACE || state == State.EYE; }
    public Box region() { return region; }
    public long generation() { return generation; }

    public void reset() {
        generation++;
        target = null; region = null; state = State.NONE; provisional = false;
        lastFrame = -1; lastTimestamp = -1;
    }

    public boolean select(List<Face> faces, double x, double y, boolean full,
                          long frame, long timestamp) {
        reset();
        if (!Double.isFinite(x) || !Double.isFinite(y) || frame < 0 || timestamp <= 0
                || faces == null || faces.size() > MAX_FACES) return false;
        Face selected = null;
        for (Face face : faces) {
            if (face == null || !face.valid()) continue;
            if (face.bounds.contains(x, y)) {
                if (selected != null) { state = State.AMBIGUOUS; return false; }
                selected = face;
            }
        }
        if (selected == null) return false;
        if (ambiguous(faces, selected)) { state = State.AMBIGUOUS; return false; }
        this.full = full;
        if (full && selected.id < 0) return false;
        target = selected; lastFrame = frame; lastTimestamp = timestamp;
        double leftDistance = eyeValid(selected.leftEye) ? distance(selected.leftEye, x, y) : Double.POSITIVE_INFINITY;
        double rightDistance = eyeValid(selected.rightEye) ? distance(selected.rightEye, x, y) : Double.POSITIVE_INFINITY;
        eyeSide = leftDistance <= rightDistance ? 0 : 1;
        memory.begin(selected.bounds, hist(selected.bounds), timestamp);
        chooseRegion();
        return true;
    }

    /**
     * Select only a sole valid face. Multiple faces are deliberately left
     * unclaimed so auto-acquisition cannot infer which person the user meant.
     */
    public boolean selectAutomatic(List<Face> faces, boolean full, long frame, long timestamp) {
        if (frame < 0 || timestamp <= 0 || faces == null || faces.size() > MAX_FACES) return false;
        Face selected = null;
        int valid = 0;
        Face largest = null;
        for (Face face : faces) {
            if (face == null || !face.valid()) continue;
            valid++;
            selected = face;
            if (largest == null || face.bounds.area() > largest.bounds.area()) largest = face;
        }
        boolean chosenBefore = memory.isSet();
        boolean isProvisional = false;
        if (valid == 0) return false;
        if (chosenBefore && memory.expired(timestamp)) { memory.clear(); chosenBefore = false; }
        if (chosenBefore) {
            // Only the remembered person; a non-matching or ambiguous decoy keeps full-frame AF.
            selected = memory.best(faces, appearance, timestamp);
            if (selected == null) return false;
        } else if (valid > 1) {
            selected = largest;
            isProvisional = true;
        }
        if (full && selected.id < 0) return false;
        reset();
        this.full = full;
        target = selected;
        provisional = isProvisional;
        lastFrame = frame;
        lastTimestamp = timestamp;
        eyeSide = eyeValid(selected.leftEye) ? 0 : eyeValid(selected.rightEye) ? 1 : 0;
        if (!isProvisional) {
            if (chosenBefore) memory.remember(selected.bounds, hist(selected.bounds), timestamp);
            else memory.begin(selected.bounds, hist(selected.bounds), timestamp);
        }
        chooseRegion();
        return true;
    }

    public boolean update(long generation, List<Face> faces, long frame, long timestamp) {
        if (generation != this.generation || !active() || frame <= lastFrame
                || timestamp <= lastTimestamp) return false;
        if (timestamp - lastTimestamp > MAX_GAP_NS || faces == null || faces.size() > MAX_FACES)
            return stop(State.LOST);
        Face next = null;
        int candidates = 0;
        for (Face face : faces) {
            if (face == null || !face.valid()) continue;
            // Geometry is mandatory even for a matching FULL ID: IDs may be reused.
            if (face.bounds.overlap(target.bounds) >= 0.5) {
                candidates++;
                if (!full || face.id == target.id) next = face;
            }
        }
        if (candidates > 1) return stop(State.AMBIGUOUS);
        if (next == null) return stop(State.LOST);
        if (ambiguous(faces, next)) return stop(State.AMBIGUOUS);
        if (!provisional) {
            float[] h = hist(next.bounds);
            double c = memory.colour(h);
            // Another person stepping into the same place must not inherit the lock.
            if (c >= 0 && c < TRACK_COLOR_MIN) return stop(State.LOST);
            memory.remember(next.bounds, h, timestamp);
        }
        target = next; lastFrame = frame; lastTimestamp = timestamp;
        chooseRegion();
        return true;
    }

    public boolean expire(long timestamp) {
        if (!active() || timestamp - lastTimestamp <= MAX_GAP_NS) return false;
        stop(State.LOST);
        return true;
    }

    private boolean stop(State reason) {
        state = reason; target = null; region = null; generation++;
        return false;
    }

    private static boolean ambiguous(List<Face> faces, Face selected) {
        for (Face face : faces) {
            if (face == null || face == selected || face.bounds == null || !face.bounds.valid()
                    || face.score < 1 || face.score > 100) continue;
            if ((selected.id >= 0 && face.id == selected.id)
                    || face.bounds.overlap(selected.bounds) > 0) return true;
        }
        return false;
    }

    private static double distance(int[] point, double x, double y) {
        if (point == null || point.length != 2) return Double.POSITIVE_INFINITY;
        return Math.hypot(point[0] - x, point[1] - y);
    }

    private boolean eyeValid(int[] eye) {
        if (eye == null || eye.length != 2 || !target.bounds.contains(eye[0], eye[1])) return false;
        // Landmarks have no Camera2 confidence. Reject implausible lower-face points.
        return eye[1] < target.bounds.top + (target.bounds.bottom - target.bounds.top) * 0.65;
    }

    private void chooseRegion() {
        int[] eye = eyeSide == 0 ? target.leftEye : target.rightEye;
        // Do not switch to the other eye automatically when the chosen eye is occluded.
        if (targetPolicy.usesEye() && full && eyeValid(eye)) {
            int half = Math.max(2, Math.min(target.bounds.right - target.bounds.left,
                    target.bounds.bottom - target.bounds.top) / 10);
            region = new Box(Math.max(target.bounds.left, eye[0] - half),
                    Math.max(target.bounds.top, eye[1] - half),
                    Math.min(target.bounds.right, eye[0] + half),
                    Math.min(target.bounds.bottom, eye[1] + half));
            state = State.EYE;
        } else {
            region = target.bounds;
            state = State.FACE;
        }
    }
}
