package com.particlesdevs.photoncamera.capture;

/** Pure rules that keep a long hyperlapse recording alive and its footage usable. */
public final class HyperlapseRules {
    private HyperlapseRules() { }

    /** A hyperlapse whose recorder stopped cleanly is always rendered, whatever ended it. */
    public static boolean renders(boolean hyperlapse, boolean recorderStopped) {
        return hyperlapse && recorderStopped;
    }

    /** A power press or lock keeps a hike recording only while its foreground lease is held. */
    public static boolean survivesPause(boolean hike, boolean recording, boolean leaseHeld) {
        return hike && recording && leaseHeld;
    }

    /** Volume keys get pressed in a pocket; they must not stop a hike recording. */
    public static boolean swallowsKey(int keyCode, boolean recordingHike) {
        return recordingHike && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN);
    }

    /** Stays safely under the 4 GB MP4 limit of the platform recorder. */
    static final long MAX_PART_BYTES = 3_500_000_000L;

    /** Hike speeds always render in parts; the others only when the setting asks. */
    public static boolean livePartsWanted(boolean hike, boolean processWhileRecording) {
        return hike || processWhileRecording;
    }

    /**
     * File size at which the recorder rolls over to the next part. Every take rolls, live or not,
     * so that a killed app loses only the unfinished part and not an unindexed hours-long file.
     */
    public static long partBytes(long bitrateBps, long segmentMs) {
        return Math.min(MAX_PART_BYTES, Math.max(8L << 20, bitrateBps / 8L * segmentMs / 1000L));
    }

    /** Whether the take is handled as a session of parts rather than as one recording. */
    public static boolean parted(boolean live, int finishedParts) {
        return live || finishedParts > 0;
    }
}
