package com.particlesdevs.photoncamera.ui.camera.pull;

/** What a rocker/pull panel drives: range, current value, sink and display. Focus and zoom are two instances. */
public interface PullTarget {
    String name();
    float min();
    float max();
    float get();
    void set(float v);
    String format(float v);
}
