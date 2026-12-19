package com.particlesdevs.photoncamera.processing.opengl;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.zip.CRC32;

/**
 * Persistent store of linked GL program binaries. Files are named by a hash of the shader key and
 * the driver identity (GL_RENDERER + GL_VERSION); a driver change wipes the directory, and any
 * corrupt or mismatching file is deleted and reported as a miss. Pure Java so it is host-testable.
 */
public final class ProgramDiskCache {
    public static final class Entry {
        public final int format;
        public final byte[] bytes;
        Entry(int format, byte[] bytes) {
            this.format = format;
            this.bytes = bytes;
        }
    }

    private static final int MAGIC = 0x50474231;
    private static final String DRIVER_FILE = "driver.id";
    private static final long MAX_BYTES = 96L << 20;

    private final File dir;
    private final String driverId;
    private final java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger misses = new java.util.concurrent.atomic.AtomicInteger();
    private long approxBytes = -1;

    public ProgramDiskCache(File dir, String driverId) {
        this.dir = dir;
        this.driverId = driverId;
        validateDriver();
    }

    public int hits() { return hits.get(); }
    public int misses() { return misses.get(); }

    static String fileName(String key, String driverId) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(driverId.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            byte[] d = md.digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(40);
            for (int i = 0; i < 20; i++) sb.append(String.format("%02x", d[i]));
            return sb.append(".bin").toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void validateDriver() {
        try {
            dir.mkdirs();
            File marker = new File(dir, DRIVER_FILE);
            String stored = marker.isFile()
                    ? new String(Files.readAllBytes(marker.toPath()), StandardCharsets.UTF_8) : null;
            if (!driverId.equals(stored)) {
                File[] all = dir.listFiles();
                if (all != null) for (File f : all) f.delete();
                Files.write(marker.toPath(), driverId.getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException ignored) {
        }
    }

    /** @return the stored binary or null (miss); a corrupt file is deleted. */
    public Entry load(String key) {
        File f = new File(dir, fileName(key, driverId));
        if (!f.isFile()) {
            misses.incrementAndGet();
            return null;
        }
        try (DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(
                new java.io.FileInputStream(f)))) {
            if (in.readInt() != MAGIC) throw new IOException("magic");
            int keyHash = in.readInt();
            if (keyHash != key.hashCode()) throw new IOException("key");
            int format = in.readInt();
            int len = in.readInt();
            if (len <= 0 || len > (64 << 20)) throw new IOException("length");
            byte[] bytes = new byte[len];
            in.readFully(bytes);
            long crc = in.readLong();
            CRC32 c = new CRC32();
            c.update(bytes);
            if (c.getValue() != crc) throw new IOException("crc");
            f.setLastModified(System.currentTimeMillis());
            hits.incrementAndGet();
            return new Entry(format, bytes);
        } catch (IOException | RuntimeException e) {
            f.delete();
            misses.incrementAndGet();
            return null;
        }
    }

    /** Removes an entry whose binary the driver rejected. */
    public void invalidate(String key) {
        new File(dir, fileName(key, driverId)).delete();
    }

    public void store(String key, int format, byte[] bytes) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream(bytes.length + 32);
            DataOutputStream out = new DataOutputStream(bo);
            CRC32 c = new CRC32();
            c.update(bytes);
            out.writeInt(MAGIC);
            out.writeInt(key.hashCode());
            out.writeInt(format);
            out.writeInt(bytes.length);
            out.write(bytes);
            out.writeLong(c.getValue());
            out.flush();
            File tmp = new File(dir, "tmp-" + Thread.currentThread().getId());
            Files.write(tmp.toPath(), bo.toByteArray());
            File dst = new File(dir, fileName(key, driverId));
            if (!tmp.renameTo(dst)) tmp.delete();
            else prune(bo.size());
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private synchronized void prune(long added) {
        if (approxBytes < 0) {
            approxBytes = 0;
            File[] all = dir.listFiles();
            if (all != null) for (File f : all) approxBytes += f.length();
        } else {
            approxBytes += added;
        }
        if (approxBytes <= MAX_BYTES) return;
        File[] all = dir.listFiles((d, n) -> n.endsWith(".bin"));
        if (all == null) return;
        java.util.Arrays.sort(all, java.util.Comparator.comparingLong(File::lastModified));
        long total = 0;
        for (File f : all) total += f.length();
        for (File f : all) {
            if (total <= MAX_BYTES * 3 / 4) break;
            total -= f.length();
            f.delete();
        }
        approxBytes = total;
    }
}
