package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;

import java.util.ArrayList;
import java.util.List;

/** Runtime-discovered video codec and bitrate choices for the Video top bar; nothing is hardcoded to a device. */
public final class VideoCodecOptions {
    public static final String AVC = "video/avc", HEVC = "video/hevc", APV = "video/apv";
    /** Generic encoder steps. The picker merges these with device-profile targets. */
    private static final int[] STEPS_MBPS = {8, 16, 24, 32, 50, 80, 100, 150, 200, 300, 500, 800, 1000};

    public static final class Encoder {
        public final String mime;
        public final int[] profiles;
        public final int maxBitrateBps;

        public Encoder(String mime, int[] profiles, int maxBitrateBps) {
            this.mime = mime; this.profiles = profiles; this.maxBitrateBps = maxBitrateBps;
        }

        boolean has(int profile) {
            for (int p : profiles) if (p == profile) return true;
            return false;
        }
    }

    public static final class Choice {
        public final String id, label;
        public final boolean enabled;

        public Choice(String id, String label, boolean enabled) {
            this.id = id; this.label = label; this.enabled = enabled;
        }
    }

    private VideoCodecOptions() {}

    static Encoder find(List<Encoder> all, String mime) {
        Encoder best = null;
        for (Encoder e : all) if (e.mime.equals(mime) && (best == null || e.maxBitrateBps > best.maxBitrateBps)) best = e;
        return best;
    }

    public static List<Choice> codecs(List<Encoder> all) {
        List<Choice> out = new ArrayList<>();
        if (find(all, AVC) != null) out.add(new Choice("avc", "H.264", true));
        Encoder hevc = find(all, HEVC);
        if (hevc != null) {
            out.add(new Choice("hevc", "H.265", true));
            if (hevc.has(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10))
                out.add(new Choice("hevc10", "H.265 10-bit", true));
        }
        if (find(all, APV) != null)
            out.add(new Choice("apv", "APV 10-bit 4:2:2", true));
        return out;
    }

    public static boolean supportsTenBit(List<Encoder> all) {
        Encoder hevc = find(all, HEVC);
        return hevc != null && hevc.has(MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
    }

    /** Bitrate choices in Mbit/s (0 = Auto), clamped to the codec's reported maximum. */
    public static List<Integer> bitrateStepsMbps(List<Encoder> all, String mime) {
        Encoder e = find(all, mime);
        int max = e == null ? 100 : Math.max(1, e.maxBitrateBps / 1_000_000);
        List<Integer> out = new ArrayList<>();
        out.add(0);
        for (int s : STEPS_MBPS) if (s <= max) out.add(s);
        return out;
    }

    public static List<Encoder> fromSystem() {
        List<Encoder> out = new ArrayList<>();
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (!type.equals(AVC) && !type.equals(HEVC) && !type.equals(APV)) continue;
                    MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                    int[] profiles = new int[caps.profileLevels.length];
                    for (int i = 0; i < profiles.length; i++) profiles[i] = caps.profileLevels[i].profile;
                    int max = caps.getVideoCapabilities() == null ? 100_000_000
                            : caps.getVideoCapabilities().getBitrateRange().getUpper();
                    out.add(new Encoder(type, profiles, max));
                }
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    /** Auto bitrate: HEVC anchors 1080p30=20, 4K30=80, 8K30=200 Mbit/s, x1.5 at 60 fps, x1.5 for H.264, x1.2 for 10-bit. */
    public static int autoBitrateMbps(int width, int height, int fps, boolean hevc, boolean tenBit) {
        double mp = Math.max(1, width) * (double) Math.max(1, height) / 1e6;
        double base;
        if (mp <= 2.07) base = 20 * mp / 2.07;
        else if (mp <= 8.29) base = 20 + 60 * (mp - 2.07) / (8.29 - 2.07);
        else base = 80 + 120 * (mp - 8.29) / (33.18 - 8.29);
        if (fps > 30) base *= 1 + (fps - 30) / 60.0;
        if (!hevc) base *= 1.5;
        if (tenBit) base *= 1.2;
        return (int) Math.max(8, Math.min(400, Math.round(base)));
    }

    /** APV auto bitrate in Mbit/s: ~1.6 bit/pixel (4K30=400, 4K60=800), 1.2 above 20 MP (8K30 ~1.2 Gbit/s), VBR target. */
    public static final int APV_MAX_MBPS = 1000;

    public static int apvAutoBitrateMbps(int width, int height, int fps) {
        double px = Math.max(1, width) * (double) Math.max(1, height);
        double bpp = px > 20e6 ? 1.2 : 1.6;
        return (int) Math.max(50, Math.min(APV_MAX_MBPS, Math.round(px * Math.max(1, fps) * bpp / 1e6)));
    }
}
