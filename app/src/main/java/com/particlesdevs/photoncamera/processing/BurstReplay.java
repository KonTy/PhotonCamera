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
