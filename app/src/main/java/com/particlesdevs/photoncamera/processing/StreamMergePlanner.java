package com.particlesdevs.photoncamera.processing;

import java.util.ArrayList;
import java.util.List;

/**
 * Decides, frame by frame while a burst arrives, which frames can be merged early.
 * The reference is the sharpest eligible frame among the first {@code window} frames; later frames
 * are judged against the best score seen so far. {@link #finish()} reconciles the streamed result
 * with the batch selector ({@link FrameSharpness}); any disagreement means the shot must be
 * merged in batch mode, so output never differs from the batch path.
 */
public final class StreamMergePlanner {
    public enum Action { HOLD, REFERENCE, MERGE, REJECT }

    public static final double DEFAULT_FALLBACK_MARGIN = 0.10;

    private final int window;
    private final double dropRatio;
    private final int minKeep;
    private final double fallbackMargin;
    private final List<Double> scores = new ArrayList<>();
    private final List<Boolean> eligible = new ArrayList<>();
    private final List<Boolean> protectedFrame = new ArrayList<>();
    private final List<Action> actions = new ArrayList<>();
    private int reference = -1;
    private double bestSoFar;
    private boolean fallback;
    private String fallbackReason = "";

    public StreamMergePlanner(int window, double dropRatio, int minKeep, double fallbackMargin) {
        this.window = Math.max(1, window);
        this.dropRatio = dropRatio;
        this.minKeep = minKeep;
        this.fallbackMargin = fallbackMargin;
    }

    /** Frames [0, window) are held until the reference is chosen; the returned actions are final. */
    public List<Action> add(double score, boolean isEligible, boolean isProtected) {
        int idx = scores.size();
        scores.add(score);
        eligible.add(isEligible);
        protectedFrame.add(isProtected);
        actions.add(Action.HOLD);
        bestSoFar = Math.max(bestSoFar, score);
        List<Action> released = new ArrayList<>();
        if (reference < 0) {
            if (scores.size() == window) chooseReference(released);
            return released;
        }
        if (score > scores.get(reference) * (1 + fallbackMargin) && isEligible) trip("later frame " + idx + " beats reference");
        actions.set(idx, decide(idx));
        released.add(actions.get(idx));
        return released;
    }

    /** Call when the burst ends with fewer frames than the window, then {@link #finish()}. */
    public void flush() {
        if (reference < 0 && !scores.isEmpty()) chooseReference(new ArrayList<>());
    }

    private void chooseReference(List<Action> released) {
        double[] s = toArray();
        boolean[] e = new boolean[s.length];
        for (int i = 0; i < e.length; i++) e[i] = eligible.get(i);
        int best = FrameSharpness.sharpest(s, e);
        reference = best < 0 ? 0 : best;
        for (int i = 0; i < s.length; i++) {
            actions.set(i, i == reference ? Action.REFERENCE : decide(i));
            released.add(actions.get(i));
        }
    }

    private Action decide(int i) {
        if (protectedFrame.get(i) || scores.get(i) >= bestSoFar * dropRatio) return Action.MERGE;
        return Action.REJECT;
    }

    private void trip(String reason) {
        if (!fallback) {
            fallback = true;
            fallbackReason = reason;
        }
    }

    /** @return true if streaming matched the batch selector; false means merge the shot in batch mode. */
    public boolean finish() {
        flush();
        int n = scores.size();
        if (n == 0) return true;
        double[] s = toArray();
        boolean[] prot = new boolean[n];
        boolean[] elig = new boolean[n];
        for (int i = 0; i < n; i++) {
            prot[i] = protectedFrame.get(i);
            elig[i] = eligible.get(i);
        }
        boolean[] drop = FrameSharpness.blurredToDrop(s, prot, dropRatio, minKeep);
        int batchRef = FrameSharpness.sharpest(s, elig);
        if (batchRef >= 0 && batchRef != reference && s[batchRef] > s[reference] * (1 + fallbackMargin)) {
            trip("batch reference " + batchRef + " beats streamed " + reference);
        }
        for (int i = 0; i < n; i++) {
            boolean streamedMerge = actions.get(i) != Action.REJECT;
            if (i != reference && streamedMerge && drop[i]) trip("frame " + i + " rejected by batch only");
            if (!streamedMerge && !drop[i]) trip("frame " + i + " rejected by stream only");
        }
        return !fallback;
    }

    public int reference() {
        return reference;
    }

    public boolean fellBack() {
        return fallback;
    }

    public String fallbackReason() {
        return fallbackReason;
    }

    /** Every frame has exactly one final action (none left on HOLD) once the window was filled or flushed. */
    public List<Action> actions() {
        return new ArrayList<>(actions);
    }

    private double[] toArray() {
        double[] s = new double[scores.size()];
        for (int i = 0; i < s.length; i++) s[i] = scores.get(i);
        return s;
    }

    /** Hidden adb-writable flag: files/stream_merge containing "1" or "on". Default off (batch). */
    public static boolean flagEnabled(String contents) {
        if (contents == null) return false;
        String t = contents.trim().toLowerCase(java.util.Locale.ROOT);
        return t.equals("1") || t.equals("on") || t.equals("true");
    }

    public static String log(boolean streamed, long overlapMs) {
        return "mergeMode=" + (streamed ? "stream" : "batch") + " overlapMs=" + overlapMs;
    }

    /**
     * Shadow replay of a scored burst: what streaming would have decided, without merging.
     * Returns a log fragment with the would-be mode and fallback reason.
     */
    public static String shadow(double[] scores, boolean[] eligible, boolean[] prot, int window,
                                double dropRatio, int minKeep) {
        StreamMergePlanner p = new StreamMergePlanner(window, dropRatio, minKeep, DEFAULT_FALLBACK_MARGIN);
        for (int i = 0; i < scores.length; i++) p.add(scores[i], eligible[i], prot[i]);
        boolean ok = p.finish();
        return "streamShadow=" + (ok ? "match" : "fallback") + " streamRef=" + p.reference()
                + (ok ? "" : " fallbackReason=\"" + p.fallbackReason() + "\"");
    }
}
