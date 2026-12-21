package com.particlesdevs.photoncamera.processing.encoder;

/** Exact regular-session tuple used by the measured picker and one-take lab operator. */
public record VideoTrial(String size, int fps, String codec, String color, int mbps, boolean recordOnly) {
    public VideoTrial {
        VideoProfile p = VideoProfile.current();
        if ((!p.sizes().contains(size) && !p.labSizes().contains(size)) || !p.rates().contains(fps)
                || !p.bitrates().contains(mbps) || !p.colors().contains(color)
                || !("hevc".equals(codec) || "apv".equals(codec))
                || ("apv".equals(codec) && "sdr8".equals(color))
                || (recordOnly && !("hdr10".equals(color) || "hlg10".equals(color))))
            throw new IllegalArgumentException("Unknown video trial");
        VideoModeSupport.modeForFps(fps);
    }

    public static VideoTrial parse(String spec) {
        String[] fields = spec.split(":", -1);
        if (fields.length != 6 || !("preview".equals(fields[5]) || "recordOnly".equals(fields[5])))
            throw new IllegalArgumentException("Invalid video trial");
        return new VideoTrial(fields[0], Integer.parseInt(fields[1]), fields[2], fields[3],
                Integer.parseInt(fields[4]), "recordOnly".equals(fields[5]));
    }

    public VideoLab.Request request() {
        return new VideoLab.Request(size, String.valueOf(fps), String.valueOf(mbps), color, true, recordOnly);
    }

    public String spec() {
        return size + ":" + fps + ":" + codec + ":" + color + ":" + mbps + ":" + (recordOnly ? "recordOnly" : "preview");
    }
}
