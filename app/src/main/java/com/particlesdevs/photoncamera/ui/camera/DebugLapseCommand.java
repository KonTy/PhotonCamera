package com.particlesdevs.photoncamera.ui.camera;

import java.io.File;
import java.util.Locale;

/** Parsed extras of the debug lapse broadcast; pure Java so it is host-testable. */
final class DebugLapseCommand {
    static final String ACTION = "com.particlesdevs.photoncamera.DEBUG_LAPSE";
    static final String GATE_FILE = "lapse_segment_seconds";

    interface Extras {
        /** String form of the extra, or null when absent. */
        String get(String key);
    }

    enum Mode { HYPERLAPSE, TIMELAPSE, NIGHTSKY }

    enum Cmd { START, STOP, STATUS }

    final Mode mode;
    final Integer speed;
    final Boolean processWhileRecording;
    final Boolean finishLater;
    final Integer segSeconds;
    final Boolean timelapseInService;
    final Cmd cmd;
    final Integer tlCount;
    final Integer tlPeriod;

    private DebugLapseCommand(Mode mode, Integer speed, Boolean pwr, Boolean finishLater,
                              Integer segSeconds, Boolean tlService, Cmd cmd,
                              Integer tlCount, Integer tlPeriod) {
        this.mode = mode;
        this.speed = speed;
        this.processWhileRecording = pwr;
        this.finishLater = finishLater;
        this.segSeconds = segSeconds;
        this.timelapseInService = tlService;
        this.cmd = cmd;
        this.tlCount = tlCount;
        this.tlPeriod = tlPeriod;
    }

    /** The receiver only acts while the segment-length override file exists in the app's files dir. */
    static boolean gateOpen(File filesDir) {
        return filesDir != null && new File(filesDir, GATE_FILE).isFile();
    }

    /** Synthetic panorama stitch run: frames of width x height, optionally cancelled after cancelAfterMs (-1 = never). */
    record PanoRun(int frames, int width, int height, long cancelAfterMs) {}

    /** Returns the panorama run requested by pano=stitch, or null when the broadcast is not one. */
    static PanoRun parsePano(Extras extras) {
        String p = lower(extras.get("pano"));
        if (p == null) return null;
        if (!p.equals("stitch")) throw new IllegalArgumentException("pano must be stitch: " + p);
        Integer frames = ranged(extras.get("panoFrames"), "panoFrames", 2, 16);
        Integer w = ranged(extras.get("panoW"), "panoW", 640, 12000);
        Integer h = ranged(extras.get("panoH"), "panoH", 480, 9000);
        String c = extras.get("panoCancelMs");
        long cancel = c == null ? -1 : Long.parseLong(c.trim());
        if (c != null && (cancel < -1 || cancel > 600_000)) throw new IllegalArgumentException("panoCancelMs must be -1..600000");
        return new PanoRun(frames == null ? 6 : frames, w == null ? 4000 : w, h == null ? 3000 : h, cancel);
    }

    static DebugLapseCommand parse(Extras extras) {
        Mode mode = null;
        String m = lower(extras.get("mode"));
        if (m != null) {
            if (m.equals("hyperlapse")) mode = Mode.HYPERLAPSE;
            else if (m.equals("timelapse")) mode = Mode.TIMELAPSE;
            else if (m.equals("nightsky")) mode = Mode.NIGHTSKY;
            else throw new IllegalArgumentException("mode must be hyperlapse, timelapse or nightsky: " + m);
        }
        Cmd cmd = null;
        String c = lower(extras.get("cmd"));
        if (c != null) {
            switch (c) {
                case "start": cmd = Cmd.START; break;
                case "stop": cmd = Cmd.STOP; break;
                case "status": cmd = Cmd.STATUS; break;
                default: throw new IllegalArgumentException("cmd must be start, stop or status: " + c);
            }
        }
        Integer speed = null;
        String s = extras.get("speed");
        if (s != null) {
            speed = Integer.valueOf(s.trim());
            if (!com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.supportsSpeed(speed))
                throw new IllegalArgumentException("invalid speed " + speed
                        + " (valid: 2/4/8/16 and 30/60/120); nothing applied, no shutter click");
        }
        Integer seg = null;
        String g = extras.get("segSeconds");
        if (g != null) {
            seg = Integer.valueOf(g.trim());
            if (seg < 10 || seg > 300) throw new IllegalArgumentException("segSeconds must be 10..300");
        }
        return new DebugLapseCommand(mode, speed, bool(extras.get("pwr")),
                bool(extras.get("finishLater")), seg, bool(extras.get("tlService")), cmd,
                ranged(extras.get("tlCount"), "tlCount", 1, 300),
                ranged(extras.get("tlPeriod"), "tlPeriod", 1, 300));
    }

    private static Integer ranged(String v, String name, int min, int max) {
        if (v == null) return null;
        int n = Integer.parseInt(v.trim());
        if (n < min || n > max) throw new IllegalArgumentException(name + " must be " + min + ".." + max);
        return n;
    }

    /** Why a start must not proceed given the committed mode prefs, or null when it may. */
    static String startRejection(Mode requested, boolean hyperlapsePref, boolean timelapsePref) {
        if (requested == null) return null;
        if (requested == Mode.HYPERLAPSE && !hyperlapsePref) return "hyperlapse mode is not committed";
        if ((requested == Mode.TIMELAPSE || requested == Mode.NIGHTSKY) && (!timelapsePref || hyperlapsePref))
            return "timelapse mode is not committed";
        return null;
    }

    /** Why the record path actually chosen contradicts the requested mode, or null when it matches. */
    static String pathMismatch(Mode requested, String recordPath) {
        if (requested == null) return null;
        String expected = requested == Mode.HYPERLAPSE ? "hyperlapse" : "timelapse";
        return expected.equals(recordPath) ? null : "recordPath=" + recordPath + " but requested " + expected;
    }

    private static String lower(String v) {
        return v == null ? null : v.trim().toLowerCase(Locale.ROOT);
    }

    private static Boolean bool(String v) {
        String s = lower(v);
        if (s == null) return null;
        if (s.equals("true") || s.equals("1") || s.equals("on")) return Boolean.TRUE;
        if (s.equals("false") || s.equals("0") || s.equals("off")) return Boolean.FALSE;
        throw new IllegalArgumentException("not a boolean: " + v);
    }
}
