package com.particlesdevs.photoncamera.processing.modes;

import java.util.ArrayList;
import java.util.List;

/**
 * Easy-UI entry: modes are grouped into two rows of big tiles ("Photo" row, "Time" row) and a single "More" tile; each tile
 * carries one default preset so one tap + shutter works with zero settings. Capability gating hides unsupported tiles.
 */
public final class ModeCatalog {
    public enum Mode { PANORAMA, TIMELAPSE, NIGHT_SKY, HYPERLAPSE, SLOW_MO, SCREEN_OFF }
    public static final class Tile {
        public final Mode mode; public final String label, group, summary;
        Tile(Mode m, String l, String g, String s) { mode = m; label = l; group = g; summary = s; }
    }

    public static List<Tile> tiles(boolean slowMoSupported, boolean gyro, boolean foregroundServiceAllowed) {
        List<Tile> t = new ArrayList<>();
        if (gyro) t.add(new Tile(Mode.PANORAMA, "Panorama", "Photo", "Sweep slowly; auto-shoots"));
        t.add(new Tile(Mode.TIMELAPSE, "Timelapse", "Time", "1 shot / 5 s, 120 shots"));
        t.add(new Tile(Mode.NIGHT_SKY, "Night sky", "Time", "Tripod; 20 s frames, 30 min"));
        if (gyro) t.add(new Tile(Mode.HYPERLAPSE, "Hyperlapse", "Time", "8x smooth walk video"));
        if (slowMoSupported) t.add(new Tile(Mode.SLOW_MO, "Slow-mo", "Time", "Highest fps, 4x slower"));
        if (foregroundServiceAllowed) t.add(new Tile(Mode.SCREEN_OFF, "Screen off", "More", "Keeps shooting with screen off"));
        return t;
    }
}
