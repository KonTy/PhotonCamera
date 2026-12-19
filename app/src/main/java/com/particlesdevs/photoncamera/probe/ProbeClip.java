package com.particlesdevs.photoncamera.probe;

import java.io.File;

/** A short probe clip in the app's private cache that is always removed, whatever the outcome. */
public final class ProbeClip implements AutoCloseable {
    private final File file;
    private boolean deleted;

    public ProbeClip(File cacheDir, String id) {
        file = new File(cacheDir, "probe-" + id + "-" + System.nanoTime() + ".mp4");
    }

    public File file() { return file; }

    public long size() { return file.exists() ? file.length() : 0; }

    public boolean deleted() { return deleted; }

    /** Deletes exactly this file; safe to call repeatedly. */
    @Override public void close() {
        if (file.exists()) deleted = file.delete();
        else deleted = true;
    }

    /** Null when a muxed clip proves the lens and encoder delivered enough frames, else the reason. */
    public static String verify(long frames, long fileBytes, int minFrames) {
        if (frames < minFrames) return frames + " frames muxed, need " + minFrames;
        if (fileBytes <= 0) return "clip file is empty";
        return null;
    }
}
