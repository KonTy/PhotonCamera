package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.graphics.Rect;

/** GL-thread selection of two live native-aspect consumers; contains no image storage. */
final class LivePreviewPresentation {
    static final class Selection {
        final int feed;
        final Rect rect;
        final long timestamp, generation, epoch, admissionEpoch, revision, resultNs;
        final int sequence;
        final boolean committed, fresh;
        final boolean sideways;

        Selection(int feed, Rect rect, long timestamp, long generation, long epoch, long admissionEpoch,
                  long revision, int sequence, long resultNs, boolean committed, boolean fresh, boolean sideways) {
            this.feed = feed;
            this.rect = new Rect(rect);
            this.timestamp = timestamp;
            this.generation = generation;
            this.epoch = epoch;
            this.admissionEpoch = admissionEpoch;
            this.revision = revision;
            this.sequence = sequence;
            this.resultNs = resultNs;
            this.committed = committed;
            this.fresh = fresh;
            this.sideways = sideways;
        }
    }

    private final long[] timestamps = new long[2];
    private final long[] drawn = new long[2];
    private final long[] admitted = new long[16];
    private final long[] revisions = new long[16], resultTimes = new long[16];
    private final int[] sequences = new int[16];
    private int count, next, active, target, width, height;
    private long generation, epoch, admissionEpoch, lastPresentedTimestamp;
    private boolean pending;
    private Rect presented;
    private int presentedWidth, presentedHeight;

    void activate(int feed) {
        checkFeed(feed);
        resetConsumers();
        active = feed;
    }

    long begin(int feed, int width, int height) {
        checkFeed(feed);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid preview aspect");
        target = feed;
        this.width = width;
        this.height = height;
        pending = true;
        clearAdmission();
        return ++generation;
    }

    boolean pending() {
        return pending;
    }

    long generation() {
        return generation;
    }

    void clearAdmission() {
        admissionEpoch++;
        count = next = 0;
    }

    void invalidateAdmission(long owner) {
        if (owner != generation) return;
        pending = true;
        clearAdmission();
    }

    void admit(long owner, long timestamp, long revision, int sequence, long resultNs) {
        if (!pending || owner != generation || timestamp <= 0) return;
        admitted[next] = timestamp;
        revisions[next] = revision;
        sequences[next] = sequence;
        resultTimes[next] = resultNs;
        next = (next + 1) % admitted.length;
        count = Math.min(count + 1, admitted.length);
    }

    void latch(int feed, long timestamp) {
        checkFeed(feed);
        timestamps[feed] = timestamp;
    }

    Selection select(Rect desired) {
        return select(desired, null, false);
    }

    Selection select(Rect desired, Rect viewport, boolean sideways) {
        boolean committed = false;
        int selected = active, witness = -1;
        Rect rect = presented == null ? desired : viewport == null ? presented : fit(viewport,
                sideways ? presentedHeight : presentedWidth, sideways ? presentedWidth : presentedHeight);
        int targetWidth = sideways ? height : width;
        int targetHeight = sideways ? width : height;
        if (pending && desired.width() > 0 && desired.height() > 0
                && Math.abs((long) desired.width() * targetHeight - (long) desired.height() * targetWidth)
                <= Math.max(targetWidth, targetHeight)) {
            for (int i = 0; i < count; i++) {
                if (timestamps[target] > 0 && timestamps[target] >= lastPresentedTimestamp
                        && timestamps[target] == admitted[i]) {
                    selected = target;
                    rect = desired;
                    witness = i;
                    committed = true;
                    break;
                }
            }
        }
        if (!pending) rect = desired;
        boolean fresh = timestamps[selected] > 0 && timestamps[selected] != drawn[selected];
        return new Selection(selected, rect, timestamps[selected], generation, epoch, admissionEpoch,
                witness < 0 ? 0 : revisions[witness], witness < 0 ? -1 : sequences[witness],
                witness < 0 ? 0 : resultTimes[witness], committed, fresh, sideways);
    }

    static Rect fit(Rect viewport, int width, int height) {
        if (width <= 0 || height <= 0 || viewport.isEmpty()) return new Rect(viewport);
        int w = viewport.width(), h = viewport.height();
        if ((long) w * height > (long) h * width) w = (int) ((long) h * width / height);
        else h = (int) ((long) w * height / width);
        int left = viewport.left + (viewport.width() - w) / 2;
        int top = viewport.top + (viewport.height() - h) / 2;
        return new Rect(left, top, left + w, top + h);
    }

    void presented(Selection selection) {
        if (selection.epoch != epoch) return;
        active = selection.feed;
        presented = new Rect(selection.rect);
        presentedWidth = selection.sideways ? selection.rect.height() : selection.rect.width();
        presentedHeight = selection.sideways ? selection.rect.width() : selection.rect.height();
        drawn[active] = selection.timestamp;
        lastPresentedTimestamp = Math.max(lastPresentedTimestamp, selection.timestamp);
        if (selection.committed && selection.generation == generation
                && selection.admissionEpoch == admissionEpoch) pending = false;
    }

    int active() {
        return active;
    }

    boolean hasPresentedFrame() {
        return presented != null && drawn[active] > 0;
    }

    void retire() {
        generation++;
        pending = false;
        clearAdmission();
    }

    void resetConsumers() {
        retire();
        epoch++;
        java.util.Arrays.fill(timestamps, 0);
        java.util.Arrays.fill(drawn, 0);
        presented = null;
        active = 0;
        lastPresentedTimestamp = 0;
    }

    private static void checkFeed(int feed) {
        if (feed < 0 || feed > 1) throw new IllegalArgumentException("Invalid preview consumer");
    }
}
