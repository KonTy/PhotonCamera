package com.particlesdevs.photoncamera.ui.camera.pull;

/** What a rocker/pull panel drives: range, current value, sink and display. Focus and zoom are two instances. */
public interface PullTarget {
    String name();
    float min();
    float max();
    float get();
    void set(float v);
    String format(float v);
    /** Move in stops (log2) instead of linear units. */
    default boolean log() { return false; }
    /** Default full-deflection speed in units (stops if log) per second; 0 = derive from the settings time. */
    default float defaultRate() { return 0f; }
    /** The time base pulls advance on; a target may stop it while it cannot move. */
    default long clockNanos(long frameTimeNanos) { return frameTimeNanos; }
    /** Runs the next motion step; a target may pace it by its own frames and on its own thread. */
    default void schedule(Runnable step) {
        android.view.Choreographer.getInstance().postFrameCallback(time -> step.run());
    }
}
