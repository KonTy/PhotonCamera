package com.particlesdevs.photoncamera.processing;

import android.app.ActivityManager;
import android.content.Context;

/**
 * Whether one more still fits beside the queued ones. Their frames are native memory, which
 * already counts against what the system reports as available.
 */
public final class StillMemory {
    /** Left free for the merge and render of the still being processed. */
    static final long HEADROOM_BYTES = 1536L << 20;

    private StillMemory() {}

    public static long frameBytes(int width, int height, int frames) {
        return 2L * width * height * frames;
    }

    public static boolean admits(Context context, long nextBytes) {
        ActivityManager manager = context == null ? null
                : (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
        if (manager == null) return true;
        ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
        manager.getMemoryInfo(info);
        return admits(info.availMem, info.threshold, nextBytes);
    }

    static boolean admits(long available, long lowThreshold, long nextBytes) {
        return available - lowThreshold - HEADROOM_BYTES >= nextBytes;
    }
}
