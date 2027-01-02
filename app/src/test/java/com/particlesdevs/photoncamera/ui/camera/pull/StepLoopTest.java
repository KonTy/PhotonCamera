package com.particlesdevs.photoncamera.ui.camera.pull;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;

public class StepLoopTest {
    private final List<Runnable> queue = new ArrayList<>();

    private void runNext() {
        queue.remove(0).run();
    }

    @Test public void inputArrivingAsTheLoopEndsIsNotLost() throws Exception {
        AtomicBoolean moving = new AtomicBoolean();
        StepLoop[] loop = new StepLoop[1];
        Thread[] input = new Thread[1];
        loop[0] = new StepLoop(queue::add, () -> {}, () -> {
            boolean answer = moving.get();
            if (input[0] == null) {
                input[0] = new Thread(() -> {
                    moving.set(true);
                    loop[0].start();
                });
                input[0].start();
                try {
                    input[0].join(200);
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }
            return answer;
        });
        loop[0].start();
        runNext();
        input[0].join(5000);
        assertEquals(1, queue.size());
    }

    @Test public void stoppedStepsDoNothing() {
        int[] steps = {0};
        StepLoop loop = new StepLoop(queue::add, () -> steps[0]++, () -> true);
        loop.start();
        loop.stop();
        runNext();
        assertEquals(0, steps[0]);
    }
}
