package com.particlesdevs.photoncamera.tracking;

import com.particlesdevs.photoncamera.control.AppearanceHistogram;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The one shared subject tracker: ByteTrack-style two-stage association of face and person
 * detections (constant-velocity Kalman, IoU/proximity gating, appearance floor), tap-to-select by
 * track ID, and appearance + size + motion re-acquisition of the chosen subject after occlusion.
 * Pure Java, frame-normalised coordinates, no Android or detector dependency. Not thread-safe.
 */
public final class SubjectTracker {
    public static final double HIGH_SCORE = 0.5, LOW_SCORE = 0.2;
    public static final long LIVE_NS = 400_000_000L, DROP_NS = 1_000_000_000L,
            REACQUIRE_TIMEOUT_NS = 30_000_000_000L, RELAX_NS = 2_000_000_000L;
    public static final double APPEARANCE_FLOOR = 0.35, MATCH_GATE = 0.15, LOW_GATE = 0.4;
    static final double GEOMETRY_THRESHOLD = 0.6, RELAXED_GEOMETRY_THRESHOLD = 0.3,
            COLOR_THRESHOLD = 0.65, MARGIN = 0.05, HIST_KEEP = 0.85, EDGE = 0.02;
    private static final int MIN_HITS = 2;
    /** The chosen subject's track coasts this long through detector misses before re-acquisition. */
    static final long HOLD_NS = 900_000_000L;

    public enum LockState { NONE, TRACKING, SEARCHING }

    public static final class Track {
        public final int id;
        public final Detection.Kind kind;
        Kalman1D kx, ky;
        double w, h;
        long lastSeen, born;
        int hits;
        float[] embedding;
        double[] leftEye, rightEye;
        boolean matchedNow;

        Track(int id, Detection d, long ts) {
            this.id = id; kind = d.kind;
            kx = new Kalman1D(d.box.cx(), 2.0); ky = new Kalman1D(d.box.cy(), 2.0);
            w = d.box.width(); h = d.box.height();
            lastSeen = ts; born = ts; hits = 1;
            embedding = d.embedding == null ? null : d.embedding.clone();
            leftEye = d.leftEye; rightEye = d.rightEye;
        }

        public boolean confirmed() { return hits >= MIN_HITS; }
        public boolean live(long ts) { return ts - lastSeen <= LIVE_NS; }
        public Box box() { return Box.centered(kx.x, ky.x, w, h); }
        public double vx() { return kx.v; }
        public double vy() { return ky.v; }
        public double[] leftEye() { return leftEye; }
        public double[] rightEye() { return rightEye; }
        public long lastSeen() { return lastSeen; }

        Box predicted(long ts) {
            double dt = Math.min(Math.max(0, (ts - lastSeen) / 1e9), 0.5);
            return Box.centered(kx.x + kx.v * dt, ky.x + ky.v * dt, w, h);
        }

        void match(Detection d, long ts) {
            double dt = Math.min(Math.max(0, (ts - lastSeen) / 1e9), 1.0);
            kx.advance(dt); ky.advance(dt);
            double sigma = Math.max(0.004, 0.08 * d.box.width());
            kx.update(d.box.cx(), sigma); ky.update(d.box.cy(), sigma);
            w = w * 0.5 + d.box.width() * 0.5; h = h * 0.5 + d.box.height() * 0.5;
            if (d.embedding != null) {
                if (embedding == null || embedding.length != d.embedding.length) embedding = d.embedding.clone();
                else for (int i = 0; i < embedding.length; i++)
                    embedding[i] = (float) (embedding[i] * HIST_KEEP + d.embedding[i] * (1 - HIST_KEEP));
            }
            leftEye = smoothEye(leftEye, d.leftEye); rightEye = smoothEye(rightEye, d.rightEye);
            lastSeen = ts; hits++; matchedNow = true;
        }

        private static double[] smoothEye(double[] old, double[] now) {
            if (now == null) return null;
            if (old == null) return now.clone();
            return new double[]{old[0] * 0.4 + now[0] * 0.6, old[1] * 0.4 + now[1] * 0.6};
        }
    }

    /** What consumers (AF, Super Steady, Auto Framing) read each frame. */
    public static final class Target {
        public final LockState state;
        public final boolean provisional;
        /** Primary box: face when one is tracked, else the person box; the held last box while searching. */
        public final Box box;
        public final Box faceBox, personBox;
        /** Eye centre {x, y} and its small square, or null. */
        public final double[] eye;
        public final Box eyeBox;
        public final int faceId, personId;

        Target(LockState state, boolean provisional, Box box, Box faceBox, Box personBox, double[] eye,
               Box eyeBox, int faceId, int personId) {
            this.state = state; this.provisional = provisional; this.box = box; this.faceBox = faceBox;
            this.personBox = personBox; this.eye = eye; this.eyeBox = eyeBox;
            this.faceId = faceId; this.personId = personId;
        }

        public double cx() { return box.cx(); }
        public double cy() { return box.cy(); }
    }

    private static final class Memory {
        float[] embedding;
        final double[] w = new double[2], h = new double[2], cx = new double[2], cy = new double[2],
                vx = new double[2], vy = new double[2];
        final long[] seen = new long[2];
        long seenAt;

        void remember(Track t, long ts) {
            int k = t.kind.ordinal();
            if (seen[k] == 0) { w[k] = t.w; h[k] = t.h; }
            else if (!clipped(t.box())) { w[k] = w[k] * 0.7 + t.w * 0.3; h[k] = h[k] * 0.7 + t.h * 0.3; }
            cx[k] = t.kx.x; cy[k] = t.ky.x; vx[k] = t.kx.v; vy[k] = t.ky.v;
            seen[k] = ts; seenAt = ts;
            if (t.embedding != null) {
                if (embedding == null || embedding.length != t.embedding.length) embedding = t.embedding.clone();
                else for (int i = 0; i < embedding.length; i++)
                    embedding[i] = (float) (embedding[i] * HIST_KEEP + t.embedding[i] * (1 - HIST_KEEP));
            }
        }

        double score(Track c, long ts) {
            int k = c.kind.ordinal();
            if (seen[k] == 0) return -1;
            Box b = c.box();
            boolean clipX = b.left <= EDGE || b.right >= 1 - EDGE, clipY = b.top <= EDGE || b.bottom >= 1 - EDGE;
            double bw = b.width(), bh = b.height();
            double wr = clipX && bw < w[k] ? 1 : Math.min(bw, w[k]) / Math.max(bw, w[k]);
            double hr = clipY && bh < h[k] ? 1 : Math.min(bh, h[k]) / Math.max(bh, h[k]);
            double asp = clipX || clipY ? 1 : Math.min(bw / bh, w[k] / h[k]) / Math.max(bw / bh, w[k] / h[k]);
            double g = Math.sqrt(wr * hr) * asp;
            double col = AppearanceHistogram.similarity(embedding, c.embedding);
            long gap = Math.max(0, ts - seen[k]);
            double relax = Math.min(1.0, gap / (double) RELAX_NS);
            double minG = col >= 0 ? GEOMETRY_THRESHOLD + (RELAXED_GEOMETRY_THRESHOLD - GEOMETRY_THRESHOLD) * relax
                    : GEOMETRY_THRESHOLD;
            if (g < minG) return -1;
            if (col >= 0 && col < COLOR_THRESHOLD) return -1;
            double dtp = Math.min(gap / 1e9, 1.0);
            double px = cx[k] + vx[k] * dtp, py = cy[k] + vy[k] * dtp;
            double prox = Math.max(0, 1 - Math.hypot(b.cx() - px, b.cy() - py) / (4 * Math.max(1e-6, w[k])));
            double wg = 0.25, wc = col >= 0 ? 0.6 : 0, wm = 0.15 * Math.max(0, 1 - gap / (double) RELAX_NS);
            if (col < 0) wg = 0.7;
            return (wg * g + wc * Math.max(col, 0) + wm * prox) / (wg + wc + wm);
        }

        private static boolean clipped(Box b) {
            return b.left <= EDGE || b.right >= 1 - EDGE || b.top <= EDGE || b.bottom >= 1 - EDGE;
        }
    }

    private final List<Track> tracks = new ArrayList<>();
    private int nextId = 1;
    private Track face, person;
    private Memory memory;
    private boolean provisional;
    private LockState state = LockState.NONE;
    private int eyeSide = -1;
    private Box heldBox;
    private double[] eyeOut;
    private long lastTs;

    public List<Track> tracks() { return Collections.unmodifiableList(tracks); }
    public LockState lockState() { return state; }
    public boolean provisional() { return provisional; }
    public boolean hasSubject() { return memory != null; }
    public long lastTimestamp() { return lastTs; }

    /** Forget the chosen subject and every track. */
    public void reset() { tracks.clear(); unlock(); }

    public void unlock() {
        face = person = null; memory = null; provisional = false; state = LockState.NONE;
        eyeSide = -1; heldBox = null; eyeOut = null;
    }

    public void update(List<Detection> detections, long ts) {
        if (ts <= lastTs) return;
        lastTs = ts;
        for (Track t : tracks) t.matchedNow = false;
        List<Detection> high = new ArrayList<>(), low = new ArrayList<>();
        if (detections != null) for (Detection d : detections) {
            if (d == null || d.box == null || !d.box.valid()) continue;
            if (d.score >= HIGH_SCORE) high.add(d); else if (d.score >= LOW_SCORE) low.add(d);
        }
        List<Track> pool = new ArrayList<>();
        for (Track t : tracks) if (ts - t.lastSeen <= DROP_NS) pool.add(t);
        boolean[] highUsed = associate(pool, high, ts, MATCH_GATE, true);
        List<Track> rest = new ArrayList<>();
        for (Track t : pool) if (!t.matchedNow && ts - t.lastSeen <= LIVE_NS) rest.add(t);
        associate(rest, low, ts, LOW_GATE, false);
        for (int i = 0; i < high.size(); i++)
            if (!highUsed[i]) tracks.add(new Track(nextId++, high.get(i), ts));
        for (int i = tracks.size() - 1; i >= 0; i--) {
            Track t = tracks.get(i);
            if (ts - t.lastSeen > DROP_NS) tracks.remove(i);
        }
        updateSubject(ts);
    }

    private boolean[] associate(List<Track> ts, List<Detection> dets, long now, double gate, boolean appearance) {
        boolean[] used = new boolean[dets.size()];
        List<double[]> pairs = new ArrayList<>();
        for (int ti = 0; ti < ts.size(); ti++) {
            Track t = ts.get(ti);
            if (t.matchedNow) continue;
            Box p = t.predicted(now);
            for (int di = 0; di < dets.size(); di++) {
                Detection d = dets.get(di);
                if (d.kind != t.kind) continue;
                double s = pairScore(p, d.box);
                if (s < gate) continue;
                if (appearance) {
                    double sim = AppearanceHistogram.similarity(t.embedding, d.embedding);
                    if (sim >= 0 && sim < APPEARANCE_FLOOR) continue;
                }
                pairs.add(new double[]{1 - s, ti, di});
            }
        }
        pairs.sort((a, b) -> Double.compare(a[0], b[0]));
        for (double[] pr : pairs) {
            Track t = ts.get((int) pr[1]);
            int di = (int) pr[2];
            if (t.matchedNow || used[di]) continue;
            t.match(dets.get(di), now);
            used[di] = true;
        }
        return used;
    }

    private static double pairScore(Box pred, Box det) {
        double iou = pred.iou(det);
        double wmax = Math.max(pred.width(), det.width());
        double prox = Math.max(0, 1 - Math.hypot(pred.cx() - det.cx(), pred.cy() - det.cy()) / (1.5 * wmax));
        double size = Math.min(pred.width(), det.width()) / wmax;
        return Math.max(iou, 0.5 * prox * size);
    }

    // ---- subject ---------------------------------------------------------------------------

    /** Lock the subject at a normalised point (tap). Returns false when nothing is there. */
    public boolean lockAt(double x, double y, long ts) {
        Track best = null;
        for (Track t : tracks) {
            if (!t.live(ts) || !t.box().contains(x, y)) continue;
            if (best == null || t.kind.ordinal() < best.kind.ordinal()
                    || (t.kind == best.kind && t.box().area() < best.box().area())) best = t;
        }
        if (best == null) {
            double bestD = SNAP_RADIUS;
            for (Track t : tracks) {
                if (!t.live(ts)) continue;
                Box b = t.box();
                double dx = Math.max(0, Math.max(b.left - x, x - b.right)), dy = Math.max(0, Math.max(b.top - y, y - b.bottom));
                double d = Math.hypot(dx, dy);
                if (d < bestD) { bestD = d; best = t; }
            }
        }
        return best != null && lock(best.id, ts);
    }

    /** Lock the live person/face track nearest to a point, however far; false when none is live. */
    public boolean lockNearest(double x, double y, long ts) {
        Track best = null; double bd = Double.MAX_VALUE;
        for (Track t : tracks) {
            if (!t.live(ts)) continue;
            double d = Math.hypot(t.box().cx() - x, t.box().cy() - y);
            if (d < bd) { bd = d; best = t; }
        }
        return best != null && lock(best.id, ts);
    }

    /** A tap this close (normalised) to a box still selects it, so a slightly off tap on a small dancer works. */
    private static final double SNAP_RADIUS = 0.06;

    public boolean lock(int trackId, long ts) {
        Track chosen = null;
        for (Track t : tracks) if (t.id == trackId) chosen = t;
        if (chosen == null || !chosen.live(ts)) return false;
        startSubject(chosen, false, ts);
        return true;
    }

    /** Provisional lock on the most prominent confirmed face (else person) when nobody is chosen. */
    public boolean autoLock(long ts) {
        if (memory != null && !provisional) return false;
        Track best = null; double bestScore = -1;
        for (Track t : tracks) {
            if (!t.confirmed() || !t.live(ts)) continue;
            double centre = 1 - Math.min(1, Math.hypot(t.kx.x - 0.5, t.ky.x - 0.5) * 1.4);
            double s = t.box().area() * (0.2 + centre) * (t.kind == Detection.Kind.FACE ? 4 : 1);
            if (s > bestScore) { bestScore = s; best = t; }
        }
        if (best == null) return false;
        startSubject(best, true, ts);
        return true;
    }

    private void startSubject(Track t, boolean prov, long ts) {
        unlock();
        memory = new Memory();
        provisional = prov;
        if (t.kind == Detection.Kind.FACE) face = t; else person = t;
        memory.remember(t, ts);
        state = LockState.TRACKING;
        chooseEye(t);
        link(ts);
        publish(ts);
    }

    private void chooseEye(Track f) {
        if (f.kind != Detection.Kind.FACE) return;
        double[] l = f.leftEye, r = f.rightEye;
        if (l == null && r == null) return;
        if (l != null && r != null) eyeSide = Math.abs(l[0] - 0.5) <= Math.abs(r[0] - 0.5) ? 0 : 1;
        else eyeSide = l != null ? 0 : 1;
    }

    private void updateSubject(long ts) {
        if (memory == null) return;
        if (face != null && !tracks.contains(face)) face = null;
        if (person != null && !tracks.contains(person)) person = null;
        boolean faceLive = held(face, ts), personLive = held(person, ts);
        if (faceLive) memory.remember(face, ts);
        if (personLive) memory.remember(person, ts);
        if (faceLive || personLive) {
            if (!faceLive) face = null;
            if (!personLive) person = null;
            link(ts);
            if (eyeSide < 0 && face != null) chooseEye(face);
            state = LockState.TRACKING;
            publish(ts);
            return;
        }
        if (provisional) { unlock(); return; }
        if (ts - memory.seenAt > REACQUIRE_TIMEOUT_NS) { unlock(); return; }
        face = person = null;
        Track again = reacquire(ts);
        if (again != null) {
            if (again.kind == Detection.Kind.FACE) face = again; else person = again;
            memory.remember(again, ts);
            link(ts);
            state = LockState.TRACKING;
            publish(ts);
        } else {
            state = LockState.SEARCHING;
        }
    }

    /** Live, or a recently unseen ghost that no other live detection overlaps (so it is not a decoy's spot). */
    private boolean held(Track t, long ts) {
        if (t == null) return false;
        if (t.live(ts)) return true;
        if (provisional || ts - t.lastSeen > HOLD_NS) return false;
        Box g = t.predicted(ts);
        for (Track o : tracks) if (o != t && o.kind == t.kind && o.live(ts) && o.box().iou(g) > 0.2) return false;
        return true;
    }

    private Track reacquire(long ts) {
        Track best = null; double top = -1;
        boolean ambiguous = false;
        for (Detection.Kind kind : Detection.Kind.values()) {
            Track kb = null; double kt = -1, ks = -1;
            for (Track c : tracks) {
                if (c.kind != kind || !c.live(ts)) continue;
                double s = memory.score(c, ts);
                if (s < 0) continue;
                if (s > kt) { ks = kt; kt = s; kb = c; } else if (s > ks) ks = s;
            }
            if (kb == null) continue;
            boolean amb = ks >= 0 && kt - ks < MARGIN;
            if (kt > top) { top = kt; best = kb; ambiguous = amb; }
        }
        return ambiguous ? null : best;
    }

    /** Attach the companion track (face inside the person's head area, or the person around the face). */
    private void link(long ts) {
        if (face != null && person == null) {
            Box f = face.box();
            Track best = null;
            for (Track p : tracks) {
                if (p.kind != Detection.Kind.PERSON || !p.live(ts) || !headArea(p.box(), f)) continue;
                if (best == null || p.box().area() < best.box().area()) best = p;
            }
            person = best;
        } else if (person != null && face == null) {
            Box p = person.box();
            Track best = null;
            for (Track f : tracks) {
                if (f.kind != Detection.Kind.FACE || !f.live(ts) || !headArea(p, f.box())) continue;
                if (best == null || f.box().area() > best.box().area()) best = f;
            }
            face = best;
            if (face != null && eyeSide < 0) chooseEye(face);
        }
    }

    private static boolean headArea(Box person, Box face) {
        return face.cx() >= person.left && face.cx() <= person.right
                && face.cy() >= person.top && face.cy() <= person.top + person.height() * 0.45;
    }

    private Target current;

    /** The subject, or null when nobody is chosen. While SEARCHING it carries the held last box. */
    public Target target() {
        if (memory == null || current == null) return null;
        if (state == LockState.SEARCHING)
            return new Target(LockState.SEARCHING, false, heldBox, null, null, null, null, -1, -1);
        return current;
    }

    /** The target with live boxes advanced by their velocity to {@code ts}, for frames between detections. */
    public Target targetAt(long ts) {
        Target t = target();
        if (t == null || t.state != LockState.TRACKING) return t;
        Box fb = face != null ? face.predicted(ts) : null, pb = person != null ? person.predicted(ts) : null;
        double[] eye = t.eye; Box eyeBox = t.eyeBox;
        if (face != null && eye != null) {
            double dt = Math.min(Math.max(0, (ts - face.lastSeen) / 1e9), 0.5);
            double dx = face.kx.v * dt, dy = face.ky.v * dt;
            eye = new double[]{eye[0] + dx, eye[1] + dy};
            eyeBox = new Box(eyeBox.left + dx, eyeBox.top + dy, eyeBox.right + dx, eyeBox.bottom + dy);
        }
        return new Target(LockState.TRACKING, provisional, fb != null ? fb : pb, fb, pb, eye, eyeBox,
                t.faceId, t.personId);
    }

    private void publish(long ts) {
        Box fb = face != null ? face.box() : null, pb = person != null ? person.box() : null;
        Box primary = fb != null ? fb : pb;
        heldBox = primary;
        double[] eye = null; Box eyeBox = null;
        if (face != null && eyeSide >= 0) {
            double[] e = eyeSide == 0 ? face.leftEye : face.rightEye;
            if (e != null) {
                eye = e;
                double half = Math.max(0.004, face.w * 0.1);
                eyeBox = new Box(e[0] - half, e[1] - half, e[0] + half, e[1] + half);
            }
        }
        current = new Target(LockState.TRACKING, provisional, primary, fb, pb, eye, eyeBox,
                face == null ? -1 : face.id, person == null ? -1 : person.id);
    }

    /** Last held box while searching (null when there is no subject). */
    public Box heldBox() { return heldBox; }
}
