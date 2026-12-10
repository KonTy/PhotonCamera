package com.particlesdevs.photoncamera.processing;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Fixed-input harness for the merge: a selected burst is dumped to one file and a merge output is
 * reduced to a digest, so batch and a future stream path can be byte-compared on identical frames.
 * Hidden adb-writable flags (files/burst_dump, files/merge_digest) switch it on; default off.
 */
public final class BurstReplay {
    private BurstReplay() {}

    private static final int MAGIC = 0x42535431; // "BST1"

    /** Per-frame data the merge reads; raw is little-endian 16-bit samples (or packed bits when packedBits > 0). */
    public static final class Frame {
        public final long timestamp;
        public final int width, height, packedBits, iso;
        public final long exposure;
        public final float layerMpy;
        public final byte[] raw;

        public Frame(long timestamp, int width, int height, int packedBits, int iso, long exposure,
                     float layerMpy, byte[] raw) {
            this.timestamp = timestamp; this.width = width; this.height = height;
            this.packedBits = packedBits; this.iso = iso; this.exposure = exposure;
            this.layerMpy = layerMpy; this.raw = raw;
        }
    }

    /** The ProcessingParameters fields the ESD4D merge reads (everything else is capture/post only). */
    public static final class MergeParams {
        public int rawW, rawH, iso, whiteLevel, physicalID, tile, tilesX, alignW, alignH;
        public int analogIso, sensitivityIso, frameCount;
        public byte cfaPattern;
        public double exposureTime;
        public float[] blackLevel = new float[4];
        public float[] whitePoint = new float[3];
        /** Noise model (s, o) for the three colour channels. */
        public double[] noise = new double[6];

        @Override public boolean equals(Object o) {
            if (!(o instanceof MergeParams)) return false;
            MergeParams m = (MergeParams) o;
            return rawW == m.rawW && rawH == m.rawH && iso == m.iso && whiteLevel == m.whiteLevel
                    && physicalID == m.physicalID && tile == m.tile && tilesX == m.tilesX
                    && alignW == m.alignW && alignH == m.alignH && analogIso == m.analogIso
                    && sensitivityIso == m.sensitivityIso && frameCount == m.frameCount
                    && cfaPattern == m.cfaPattern && exposureTime == m.exposureTime
                    && java.util.Arrays.equals(blackLevel, m.blackLevel)
                    && java.util.Arrays.equals(whitePoint, m.whitePoint)
                    && java.util.Arrays.equals(noise, m.noise);
        }

        @Override public int hashCode() { return rawW * 31 + rawH; }
    }

    private static final int PARAMS_MAGIC = 0x42505231; // "BPR1"

    public static void writeParams(OutputStream out, MergeParams m) throws IOException {
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(PARAMS_MAGIC);
        for (int v : new int[]{m.rawW, m.rawH, m.iso, m.whiteLevel, m.physicalID, m.tile, m.tilesX,
                m.alignW, m.alignH, m.analogIso, m.sensitivityIso, m.frameCount, m.cfaPattern}) d.writeInt(v);
        d.writeDouble(m.exposureTime);
        for (float v : m.blackLevel) d.writeFloat(v);
        for (float v : m.whitePoint) d.writeFloat(v);
        for (double v : m.noise) d.writeDouble(v);
        d.flush();
    }

    public static MergeParams readParams(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(in);
        if (d.readInt() != PARAMS_MAGIC) throw new IOException("not a params file");
        MergeParams m = new MergeParams();
        m.rawW = d.readInt(); m.rawH = d.readInt(); m.iso = d.readInt(); m.whiteLevel = d.readInt();
        m.physicalID = d.readInt(); m.tile = d.readInt(); m.tilesX = d.readInt();
        m.alignW = d.readInt(); m.alignH = d.readInt(); m.analogIso = d.readInt();
        m.sensitivityIso = d.readInt(); m.frameCount = d.readInt(); m.cfaPattern = (byte) d.readInt();
        m.exposureTime = d.readDouble();
        for (int i = 0; i < 4; i++) m.blackLevel[i] = d.readFloat();
        for (int i = 0; i < 3; i++) m.whitePoint[i] = d.readFloat();
        for (int i = 0; i < 6; i++) m.noise[i] = d.readDouble();
        return m;
    }

    /** True while a replay merge runs: shared adaptive state (the noise store) must not leak between runs. */
    public static volatile boolean replaying;

    /** Digest over every frame's raw bytes, proving the replay input is the same each run. */
    public static long inputDigest(List<Frame> frames) {
        long h = 0xcbf29ce484222325L;
        for (Frame f : frames) h = (h ^ digest(ByteBuffer.wrap(f.raw))) * 0x100000001b3L;
        return h;
    }

    public static boolean allEqual(long[] digests) {
        for (long d : digests) if (d != digests[0]) return false;
        return digests.length > 0;
    }

    /** Run count from the flag text ("1".."5"; anything else, including empty, is one run). */
    public static int runCount(String flagText) {
        try {
            return Math.max(1, Math.min(5, Integer.parseInt(flagText.trim())));
        } catch (RuntimeException e) {
            return 1;
        }
    }

    public static void write(OutputStream out, List<Frame> frames) throws IOException {
        DataOutputStream d = new DataOutputStream(out);
        d.writeInt(MAGIC);
        d.writeInt(frames.size());
        for (Frame f : frames) {
            d.writeLong(f.timestamp);
            d.writeInt(f.width); d.writeInt(f.height); d.writeInt(f.packedBits); d.writeInt(f.iso);
            d.writeLong(f.exposure);
            d.writeFloat(f.layerMpy);
            d.writeInt(f.raw.length);
            d.write(f.raw);
        }
        d.flush();
    }

    public static List<Frame> read(InputStream in) throws IOException {
        DataInputStream d = new DataInputStream(in);
        if (d.readInt() != MAGIC) throw new IOException("not a burst file");
        int n = d.readInt();
        List<Frame> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            long ts = d.readLong();
            int w = d.readInt(), h = d.readInt(), bits = d.readInt(), iso = d.readInt();
            long exp = d.readLong();
            float mpy = d.readFloat();
            byte[] raw = new byte[d.readInt()];
            d.readFully(raw);
            out.add(new Frame(ts, w, h, bits, iso, exp, mpy, raw));
        }
        return out;
    }

    /** Order- and position-independent 64-bit FNV-1a over the remaining bytes; the buffer is left untouched. */
    public static long digest(ByteBuffer buffer) {
        ByteBuffer b = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        long h = 0xcbf29ce484222325L;
        while (b.remaining() >= 8) h = (h ^ b.getLong()) * 0x100000001b3L;
        while (b.hasRemaining()) h = (h ^ (b.get() & 0xff)) * 0x100000001b3L;
        return h;
    }

    public static boolean flag(File filesDir, String name) {
        try {
            File f = filesDir == null ? null : new File(filesDir, name);
            return f != null && f.isFile()
                    && StreamMergePlanner.flagEnabled(new String(java.nio.file.Files.readAllBytes(f.toPath())));
        } catch (Throwable t) {
            return false;
        }
    }
}
