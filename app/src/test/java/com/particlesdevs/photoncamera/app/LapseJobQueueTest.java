package com.particlesdevs.photoncamera.app;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class LapseJobQueueTest {
    @Test public void runsInOrderIncludingJobsAddedWhileRunning() {
        LapseJobQueue q = new LapseJobQueue();
        List<Integer> order = new ArrayList<>();
        q.add(() -> { order.add(1); q.add(() -> order.add(3)); });
        q.add(() -> order.add(2));
        assertEquals(3, q.runAll());
        assertEquals(List.of(1, 2, 3), order);
        assertTrue(q.isEmpty());
    }

    @Test public void failingJobDoesNotStopTheRest() {
        LapseJobQueue q = new LapseJobQueue();
        List<Integer> order = new ArrayList<>();
        q.add(() -> { throw new IllegalStateException("x"); });
        q.add(() -> order.add(2));
        assertEquals(2, q.runAll());
        assertEquals(List.of(2), order);
    }
}
