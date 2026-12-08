package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.util.Log;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * True 10-bit still: one Main10 all-intra frame from the hardware video/hevc
 * encoder (the image encoder only emits 8-bit), muxed into a single-item HEIF.
 * The result is verified from the SPS, never assumed.
 */
final class HevcMain10Heif {
    private static final String TAG = "HevcMain10Heif";
    private static final String MIME = MediaFormat.MIMETYPE_VIDEO_HEVC;
    private static final long TIMEOUT_US = 200_000L;
    private static final int MAX_LOOPS = 100;

    private HevcMain10Heif() {
    }

    /** Parsed from the encoder SPS. */
    static final class Sps {
        byte[] ptl = new byte[12];
        int profileIdc;
        int chromaFormat;
        int width;
        int height;
        int lumaDepth;
        int chromaDepth;
    }

    /**
     * @param rgba RGBA1010102 little-endian pixels, tightly packed
     * @return luma bit depth of the written stream (10)
     */
    static int encode(Path dest, ByteBuffer rgba, int width, int height) throws Exception {
        String name = findEncoder();
        if (name == null) {
            throw new UnsupportedOperationException("no Main10 video/hevc encoder");
        }
        Throwable surfaceErr = null;
        try {
            return run(dest, rgba, width, height, name, true);
        } catch (Throwable e) {
            surfaceErr = e;
            Log.w(TAG, "surface Main10 failed: " + Log.getStackTraceString(e));
        }
        try {
            return run(dest, rgba, width, height, name, false);
        } catch (Throwable e) {
            e.addSuppressed(surfaceErr);
            throw e;
        }
    }

    /** Experiment hook: DCIM/PhotonDebug/hevcqp.txt holding an integer forces fixed-QP VBR (0/absent = CQ). */
    private static int fixedQp() {
        try {
            Object v = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class)
                    .invoke(null, "debug.photon.hevcqp", "");
            if (v != null && !v.toString().isEmpty()) {
                return Integer.parseInt(v.toString().trim());
            }
        } catch (Throwable ignored) {
        }
        try {
            java.io.File fl = new java.io.File(android.os.Environment.getExternalStorageDirectory(),
                    "DCIM/PhotonDebug/hevcqp.txt");
            if (fl.isFile()) {
                return Integer.parseInt(new String(java.nio.file.Files.readAllBytes(fl.toPath())).trim());
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static String findEncoder() {
        String best = null;
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()) {
            if (!i.isEncoder() || (fixedQp() > 0 && i.getName().contains(".cq"))) {
                continue;
            }
            try {
                MediaCodecInfo.CodecCapabilities caps = i.getCapabilitiesForType(MIME);
                for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                    if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10) {
                        if (best == null || i.isHardwareAccelerated()) {
                            best = i.getName();
                        }
                        break;
                    }
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return best;
    }

    private static int run(Path dest, ByteBuffer rgba, int width, int height, String name,
            boolean surfaceInput) throws Exception {
        long t0 = System.nanoTime();
        MediaCodec codec = MediaCodec.createByCodecName(name);
        Surface input = null;
        SurfaceInputRenderer renderer = null;
        try {
            MediaCodecInfo.CodecCapabilities caps = codec.getCodecInfo().getCapabilitiesForType(MIME);
            int level = 0;
            for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                        && pl.level > level && pl.level <= MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel62) {
                    level = pl.level;
                }
            }
            MediaFormat f = MediaFormat.createVideoFormat(MIME, width, height);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, surfaceInput
                    ? MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                    : StillHeicEncoder.COLOR_P010);
            f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
            if (level > 0) {
                f.setInteger(MediaFormat.KEY_LEVEL, level);
            }
            int bitrate = (int) Math.min((long) width * height * 8L, Integer.MAX_VALUE);
            try {
                bitrate = caps.getVideoCapabilities().getBitrateRange().clamp(bitrate);
            } catch (Throwable ignored) {
            }
            f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            String rc;
            MediaCodecInfo.EncoderCapabilities enc = caps.getEncoderCapabilities();
            int qp = fixedQp();
            if (qp > 0) {
                int rate = (int) Math.min((long) width * height * 8L, Integer.MAX_VALUE);
                try {
                    rate = caps.getVideoCapabilities().getBitrateRange().clamp(rate);
                } catch (Throwable ignored) {
                }
                f.setInteger(MediaFormat.KEY_BIT_RATE, rate);
                f.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
                if (qp < 99) {
                    f.setInteger("vendor.qti-ext-enc-frame-qp.qpEnable", 1);
                    f.setInteger("vendor.qti-ext-enc-frame-qp.value", qp);
                    f.setInteger("vendor.qti-ext-enc-initial-qp.qp-i-enable", 1);
                    f.setInteger("vendor.qti-ext-enc-initial-qp.qp-i", qp);
                }
                rc = "VBR fixedQp=" + qp + " rate=" + rate;
            } else if (enc != null && enc.isBitrateModeSupported(
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ)) {
                int q = enc.getQualityRange().getUpper();
                f.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ);
                f.setInteger(MediaFormat.KEY_QUALITY, q);
                rc = "CQ q=" + q;
            } else {
                f.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
                f.setInteger("max-bitrate", bitrate);
                f.setInteger(MediaFormat.KEY_VIDEO_QP_I_MAX, 20);
                f.setInteger(MediaFormat.KEY_VIDEO_QP_I_MIN, 1);
                f.setInteger(MediaFormat.KEY_VIDEO_QP_MAX, 22);
                f.setInteger(MediaFormat.KEY_VIDEO_QP_MIN, 1);
                rc = "VBR qpImax=20";
            }
            android.util.Log.i("HevcMain10Heif", "rate control " + rc + " vendorParams="
                    + (android.os.Build.VERSION.SDK_INT >= 31 ? codec.getSupportedVendorParameters() : "n/a"));
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 1);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
            f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
            f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
            f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL);
            codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            if (surfaceInput) {
                input = codec.createInputSurface();
            }
            codec.start();
            if (surfaceInput) {
                renderer = new SurfaceInputRenderer();
                renderer.connect(input, true);
                renderer.renderRgba(rgba, width, height, 0L);
                renderer.release();
                renderer = null;
                codec.signalEndOfInputStream();
            } else {
                int idx = -1;
                for (int i = 0; i < MAX_LOOPS && idx < 0; i++) {
                    idx = codec.dequeueInputBuffer(TIMEOUT_US);
                }
                if (idx < 0) {
                    throw new IllegalStateException("no encoder input buffer");
                }
                StillHeicEncoder.fillP010(codec, rgba, width, height, idx);
            }

            ByteArrayOutputStream config = new ByteArrayOutputStream();
            ByteArrayOutputStream frame = new ByteArrayOutputStream();
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean eos = false;
            for (int loops = 0; !eos && loops < MAX_LOOPS * 3; loops++) {
                int out = codec.dequeueOutputBuffer(info, TIMEOUT_US);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    ByteBuffer c0 = of.getByteBuffer("csd-0");
                    if (c0 != null && config.size() == 0) {
                        byte[] b = new byte[c0.remaining()];
                        c0.duplicate().get(b);
                        config.write(b);
                    }
                } else if (out >= 0) {
                    ByteBuffer ob = codec.getOutputBuffer(out);
                    if (ob != null && info.size > 0) {
                        byte[] b = new byte[info.size];
                        ob.position(info.offset);
                        ob.get(b, 0, info.size);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            config.write(b);
                        } else {
                            frame.write(b);
                        }
                    }
                    eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(out, false);
                }
            }
            if (frame.size() == 0) {
                throw new IllegalStateException("encoder produced no frame");
            }
            byte[] file = mux(config.toByteArray(), frame.toByteArray(), width, height);
            Files.write(dest, file);
            int depth = StillHeicEncoder.hvcLumaBitDepth(file);
            Log.i(TAG, "Main10 " + (surfaceInput ? "surface" : "P010") + " codec=" + name
                    + " level=" + level + " bitrate=" + bitrate + " bytes=" + file.length
                    + " depth=" + depth + " ms=" + (System.nanoTime() - t0) / 1_000_000L);
            return depth;
        } finally {
            if (renderer != null) {
                renderer.release();
            }
            if (input != null) {
                input.release();
            }
            try {
                codec.stop();
            } catch (Exception ignored) {
            }
            codec.release();
        }
    }

    static List<byte[]> splitAnnexB(byte[] d) {
        List<byte[]> nals = new ArrayList<>();
        int start = -1;
        int i = 0;
        while (i + 2 < d.length) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                if (start >= 0) {
                    nals.add(trim(d, start, i));
                }
                start = i + 3;
                i += 3;
            } else {
                i++;
            }
        }
        if (start >= 0 && start < d.length) {
            nals.add(trim(d, start, d.length));
        }
        return nals;
    }

    private static byte[] trim(byte[] d, int from, int to) {
        while (to > from && d[to - 1] == 0) {
            to--;
        }
        byte[] n = new byte[to - from];
        System.arraycopy(d, from, n, 0, n.length);
        return n;
    }

    static int nalType(byte[] nal) {
        return (nal[0] >> 1) & 0x3f;
    }

    /** Builds a single-item hvc1 HEIF from Annex-B config and one frame. */
    static byte[] mux(byte[] config, byte[] frame, int width, int height) {
        byte[] vps = null, sps = null, pps = null;
        ByteArrayOutputStream sample = new ByteArrayOutputStream();
        List<byte[]> all = splitAnnexB(config);
        List<byte[]> fr = splitAnnexB(frame);
        all.addAll(fr);
        for (byte[] n : all) {
            int t = nalType(n);
            if (t == 32 && vps == null) vps = n;
            else if (t == 33 && sps == null) sps = n;
            else if (t == 34 && pps == null) pps = n;
        }
        for (byte[] n : fr) {
            if (nalType(n) < 32) {
                sample.write((n.length >>> 24) & 0xff);
                sample.write((n.length >>> 16) & 0xff);
                sample.write((n.length >>> 8) & 0xff);
                sample.write(n.length & 0xff);
                sample.write(n, 0, n.length);
            }
        }
        if (vps == null || sps == null || pps == null || sample.size() == 0) {
            throw new IllegalStateException("missing parameter sets or slices");
        }
        Sps s = parseSps(sps);
        int w = s.width > 0 ? s.width : width;
        int h = s.height > 0 ? s.height : height;
        byte[] hvcc = buildHvcC(s, vps, sps, pps);
        byte[] data = sample.toByteArray();

        byte[] ftyp = IsoBmff.buildBox("ftyp", IsoBmff.concat(java.util.Arrays.asList(
                IsoBmff.fourccBytes("heic"), IsoBmff.u32Bytes(0),
                IsoBmff.fourccBytes("mif1"), IsoBmff.fourccBytes("heic"))));
        byte[] hdlrBody = new byte[4 + 4 + 12 + 1];
        System.arraycopy(IsoBmff.fourccBytes("pict"), 0, hdlrBody, 4, 4);
        byte[] hdlr = IsoBmff.buildBox("hdlr", IsoBmff.fullBoxPayload(0, 0, hdlrBody));
        byte[] pitmBody = new byte[]{0, 1};
        byte[] pitm = IsoBmff.buildBox("pitm", IsoBmff.fullBoxPayload(0, 0, pitmBody));
        byte[] infe = UltraHdrHeicContainer.buildInfeV2(1, "hvc1", "", null);
        byte[] iinfBody = IsoBmff.concat(java.util.Arrays.asList(new byte[]{0, 1}, infe));
        byte[] iinf = IsoBmff.buildBox("iinf", IsoBmff.fullBoxPayload(0, 0, iinfBody));
        byte[] ipco = IsoBmff.buildBox("ipco", java.util.Arrays.asList(
                IsoBmff.buildBox("hvcC", hvcc),
                IsoBmff.buildBox("ispe", UltraHdrHeicContainer.buildIspe(w, h))));
        byte[] ipmaBody = new byte[]{0, 0, 0, 1, 0, 1, 2, (byte) 0x81, 0x02};
        byte[] ipma = IsoBmff.buildBox("ipma", IsoBmff.fullBoxPayload(0, 0, ipmaBody));
        byte[] iprp = IsoBmff.buildBox("iprp", java.util.Arrays.asList(ipco, ipma));

        List<UltraHdrHeicContainer.Extent> zero = new ArrayList<>();
        zero.add(new UltraHdrHeicContainer.Extent(1, 0, 0));
        int ilocLen = IsoBmff.buildBox("iloc", IsoBmff.fullBoxPayload(0, 0,
                UltraHdrHeicContainer.buildIlocBody(zero))).length;
        long metaSize = 8 + 4 + hdlr.length + pitm.length + ilocLen + iinf.length + iprp.length;
        long offset = ftyp.length + metaSize + 8;
        List<UltraHdrHeicContainer.Extent> ex = new ArrayList<>();
        ex.add(new UltraHdrHeicContainer.Extent(1, offset, data.length));
        byte[] iloc = IsoBmff.buildBox("iloc", IsoBmff.fullBoxPayload(0, 0,
                UltraHdrHeicContainer.buildIlocBody(ex)));
        byte[] meta = IsoBmff.buildBox("meta", IsoBmff.fullBoxPayload(0, 0,
                IsoBmff.concat(java.util.Arrays.asList(hdlr, pitm, iloc, iinf, iprp))));
        byte[] mdat = IsoBmff.buildBox("mdat", data);
        return IsoBmff.concat(java.util.Arrays.asList(ftyp, meta, mdat));
    }

    static byte[] buildHvcC(Sps s, byte[] vps, byte[] sps, byte[] pps) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(1);
        o.write(s.ptl, 0, 12);
        o.write(0xF0);
        o.write(0x00);
        o.write(0xFC);
        o.write(0xFC | s.chromaFormat);
        o.write(0xF8 | (s.lumaDepth - 8));
        o.write(0xF8 | (s.chromaDepth - 8));
        o.write(0);
        o.write(0);
        o.write(0x0B);
        o.write(3);
        byte[][] sets = {vps, sps, pps};
        int[] types = {32, 33, 34};
        for (int i = 0; i < 3; i++) {
            o.write(0x80 | types[i]);
            o.write(0);
            o.write(1);
            o.write(sets[i].length >> 8);
            o.write(sets[i].length & 0xff);
            o.write(sets[i], 0, sets[i].length);
        }
        return o.toByteArray();
    }

    private static final class Bits {
        final byte[] d;
        int pos;

        Bits(byte[] d) {
            this.d = d;
        }

        int u(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) {
                v = (v << 1) | ((d[pos >> 3] >> (7 - (pos & 7))) & 1);
                pos++;
            }
            return v;
        }

        int ue() {
            int z = 0;
            while (u(1) == 0 && z < 32) {
                z++;
            }
            return (int) ((1L << z) - 1 + (z > 0 ? u(z) : 0));
        }
    }

    static Sps parseSps(byte[] nal) {
        ByteArrayOutputStream r = new ByteArrayOutputStream();
        for (int i = 2; i < nal.length; i++) {
            if (i >= 4 && nal[i] == 3 && nal[i - 1] == 0 && nal[i - 2] == 0) {
                continue;
            }
            r.write(nal[i]);
        }
        byte[] d = r.toByteArray();
        Bits b = new Bits(d);
        b.u(4);
        int subLayers = b.u(3);
        b.u(1);
        if (subLayers != 0) {
            throw new IllegalStateException("sps sub-layers unsupported");
        }
        Sps s = new Sps();
        System.arraycopy(d, 1, s.ptl, 0, 12);
        s.profileIdc = s.ptl[0] & 0x1f;
        b.pos = 8 + 96;
        b.ue();
        s.chromaFormat = b.ue();
        if (s.chromaFormat == 3) {
            b.u(1);
        }
        int w = b.ue();
        int h = b.ue();
        int cl = 0, cr = 0, ct = 0, cb = 0;
        if (b.u(1) == 1) {
            cl = b.ue();
            cr = b.ue();
            ct = b.ue();
            cb = b.ue();
        }
        int sw = (s.chromaFormat == 1 || s.chromaFormat == 2) ? 2 : 1;
        int sh = s.chromaFormat == 1 ? 2 : 1;
        s.width = w - sw * (cl + cr);
        s.height = h - sh * (ct + cb);
        s.lumaDepth = b.ue() + 8;
        s.chromaDepth = b.ue() + 8;
        return s;
    }
}
