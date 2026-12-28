package com.particlesdevs.photoncamera.ui.camera;

/**
 * The camera window stays landscape, so with the phone upright the system's swipe to leave the
 * lock screen camera sits on a side. This recognises that swipe where the hand expects it.
 */
final class UprightSwipe {
    private UprightSwipe() {}

    /**
     * True for a long swipe that goes up as the phone is held, starting in its lower part.
     * Only portrait: held landscape the system's own gesture is already in the right place.
     *
     * @param rotation control rotation in degrees (90 or -90 when upright)
     */
    static boolean leaves(int rotation, float downX, float downY, float upX, float upY,
                          int width, int height) {
        if (Math.abs(rotation) != 90 || width <= 0 || height <= 0) return false;
        // Window direction that points to the sky, and the window side that is at the bottom.
        int up = rotation == 90 ? 1 : -1;
        float along = (upX - downX) * up;
        float across = Math.abs(upY - downY);
        float fromBottom = rotation == 90 ? downX : width - downX;
        return along > width / 6f && along > 2 * across && fromBottom < width / 3f;
    }
}
