package com.particlesdevs.photoncamera.capture;

/**
 * Sweep axis measured in the captured image's own frame: horizontal follows the optical axis
 * heading, vertical follows its elevation. Motion is expressed in the world frame, so the
 * mapping already holds for portrait and landscape captures, whose JPEGs are always upright.
 */
public enum PanoramaAxis {
    HORIZONTAL, VERTICAL;

    public int nativeCode() {
        return this == VERTICAL ? 1 : 0;
    }
}
