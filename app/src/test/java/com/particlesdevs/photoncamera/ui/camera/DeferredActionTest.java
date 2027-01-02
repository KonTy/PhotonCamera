package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class DeferredActionTest {
    private static final class FakeHost implements DeferredAction.Host {
        long now;
        final List<Runnable> queue = new ArrayList<>();
        @Override public long now() { return now; }
        @Override public void postDelayed(Runnable r, long delay) { queue.add(r); }
        @Override public void remove(Runnable r) { queue.remove(r); }
        void tick() {
            now += DeferredAction.RETRY_MS;
            List<Runnable> due = new ArrayList<>(queue);
            queue.clear();
            due.forEach(Runnable::run);
        }
    }

    private final FakeHost host = new FakeHost();
    private final DeferredAction action = new DeferredAction(host, 1000);
    private final List<String> ran = new ArrayList<>();

    @Test public void latestKeyReplacesTheEarlierOne() {
        action.retryLater("a", () -> ran.add("a"));
        action.retryLater("b", () -> ran.add("b"));
        host.tick();
        assertEquals(List.of("b"), ran);
    }

    @Test public void repeatedRequestsDoNotStack() {
        action.retryLater("a", () -> ran.add("a"));
        action.retryLater("a", () -> ran.add("a"));
        host.tick();
        assertEquals(1, ran.size());
    }

    @Test public void givesUpAfterTheDeadline() {
        boolean[] accepted = {true};
        Runnable[] again = new Runnable[1];
        again[0] = () -> accepted[0] = action.retryLater("a", again[0]);
        action.retryLater("a", again[0]);
        for (int i = 0; i < 20; i++) host.tick();
        assertFalse(accepted[0]);
        assertTrue(host.queue.isEmpty());
    }

    @Test public void cancelDropsTheAction() {
        action.retryLater("a", () -> ran.add("a"));
        assertTrue(action.pending("a"));
        action.cancelOthers("a");
        assertTrue(action.pending("a"));
        action.cancelOthers("b");
        host.tick();
        assertTrue(ran.isEmpty());
        assertFalse(action.pending("a"));
    }

    @Test public void finishedWaitDoesNotShortenTheNextOne() {
        action.retryLater("a", () -> {});
        host.tick();
        host.now += 5000;
        assertTrue(action.retryLater("a", () -> {}));
    }
}
