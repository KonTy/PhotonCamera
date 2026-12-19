package com.particlesdevs.photoncamera.util;

import java.io.Closeable;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;

import android.os.ParcelFileDescriptor;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

/**
 * Java wrapper around the native MediaCinemaRAW (.mcraw) encoder
 * (see src/main/cpp/mediacinemaraw).
 *
 * Frames flow through two stages so the camera Image can be released as soon
 * as encoding finishes, without waiting for disk IO:
 *   {@link #encode}: reads the direct ByteBuffer backing an open Image's RAW
 *   plane in place (zero copy) and writes the compressed frame into a
 *   caller-provided scratch slot, returning its size.
 *   {@link #writeFrame}: appends one encoded slot to the container.
 * The caller closes the Image right after {@link #encode} returns, recycling
 * the buffer into the ImageReader's circular pool.
 */
public class McrawWriter implements Closeable {
    private static final String TAG = "McrawWriter";

    static {
        System.loadLibrary("mcraw");
    }

    private long nativePtr;

    private McrawWriter(long nativePtr) {
        this.nativePtr = nativePtr;
    }

    /**
     * Creates the output file and writes the container header.
     * File creation goes through SAF first (required on Android 11+ for
     * DCIM locations) with an exclusive OS-file reservation fallback.
     * Existing output is never recreated or truncated. SAF lookup errors
     * fail closed; direct-path creation uses an exclusive OS reservation.
     *
     * @param path              absolute output file path (should end in .mcraw)
     * @param containerMetadata JSON metadata stored in the container header
     */
    public static McrawWriter open(String path, String containerMetadata) throws IOException {
        int fd = SimpleStorageHelper.openFdForNewFile(path);
        if (fd >= 0) {
            try (ParcelFileDescriptor owned = ParcelFileDescriptor.adoptFd(fd)) {
                return create(owned.getFd(), containerMetadata);
            }
        }
        try {
            FileDescriptor raw = Os.open(path,
                    OsConstants.O_WRONLY | OsConstants.O_CREAT | OsConstants.O_EXCL, 0666);
            try {
                try (ParcelFileDescriptor owned = ParcelFileDescriptor.dup(raw)) {
                    return create(owned.getFd(), containerMetadata);
                }
            } finally {
                Os.close(raw);
            }
        } catch (ErrnoException error) {
            if (error.errno == OsConstants.EEXIST) throw new FileAlreadyExistsException(path);
            throw new IOException("RAW output reservation failed", error);
        }
    }

    public static McrawWriter openUnique(Path requestedBase, String metadata) throws IOException {
        for (int suffix = 0; ; suffix++) {
            Path candidate = requestedBase.resolveSibling(requestedBase.getFileName()
                    + (suffix == 0 ? "" : "_" + suffix) + ".mcraw");
            try {
                return open(candidate.toString(), metadata);
            } catch (FileAlreadyExistsException occupied) {
                // Retry only a proven collision, never an unknown lookup failure.
            }
        }
    }

    private static McrawWriter create(int fd, String metadata) throws IOException {
        long ptr = nativeCreate(fd, metadata);
        if (ptr == 0) throw new IOException("RAW container create failed");
        return new McrawWriter(ptr);
    }

    public boolean isOpen() {
        return nativePtr != 0;
    }

    /**
     * Encodes one RAW frame (lossless, compression type 7) from the camera
     * plane into {@code outputSlot}.
     *
     * @param rawPlane   direct buffer of an open Image plane (read in place, not copied)
     * @param width      visible width in pixels (RAW16: any even, RAW10: multiple of 4)
     * @param height     full plane height in pixels
     * @param stride     plane row stride in bytes
     * @param raw10      true for Android packed RAW10 (4 pixels / 5 bytes)
     * @param cropTop    first output row (even, preserves Bayer phase)
     * @param cropHeight output height (multiple of 4; of 8 when binning)
     * @param bin        2x2 same-colour average downscale
     * @param outputSlot direct buffer sized to hold a worst-case frame
     * @return encoded frame size in bytes
     */
    public static int encode(ByteBuffer rawPlane, int width, int height, int stride,
                             boolean raw10, int cropTop, int cropHeight, boolean bin,
                             ByteBuffer outputSlot) throws IOException {
        if (!rawPlane.isDirect() || !outputSlot.isDirect()) {
            throw new IllegalArgumentException("raw plane and output slot must be direct buffers");
        }
        rawPlane.rewind();
        return nativeEncode(rawPlane, width, height, stride, raw10,
                cropTop, cropHeight, bin, outputSlot);
    }

    /**
     * Appends one encoded frame (produced by {@link #encode}) to the container.
     *
     * @param timestampNs strictly increasing frame timestamp
     * @return encoded frame size in bytes
     */
    public int writeFrame(ByteBuffer encoded, int length, long timestampNs,
                          String frameMetadata) throws IOException {
        if (nativePtr == 0) {
            throw new IllegalStateException("mcraw writer is closed");
        }
        return nativeWriteFrame(nativePtr, encoded, length, timestampNs, frameMetadata);
    }

    /** Number of frames successfully appended so far. */
    public long frameCount() {
        return nativePtr == 0 ? 0 : nativeFrameCount(nativePtr);
    }

    /** Appends one PCM16 audio chunk (interleaved channels, camera-time timestamp). */
    public void writeAudio(short[] samples, long timestampNs) throws IOException {
        if (nativePtr == 0) {
            throw new IllegalStateException("mcraw writer is closed");
        }
        nativeWriteAudio(nativePtr, samples, samples.length, timestampNs);
    }

    /**
     * Appends the gyro sample block (timestamps in the camera time domain).
     * Only the first {@code count} array entries are written - the backing
     * arrays may be larger than the recorded sample count.
     */
    public void writeGyro(long[] timestampsNs, float[] x, float[] y, float[] z,
                          int count) throws IOException {
        if (nativePtr == 0) {
            throw new IllegalStateException("mcraw writer is closed");
        }
        if (count <= 0 || count > timestampsNs.length) return;
        nativeWriteGyro(nativePtr, timestampsNs, x, y, z, count);
    }

    /**
     * Finalizes the container (frame index and footer) and closes the file.
     * Safe to call once; later calls are no-ops.
     */
    @Override
    public void close() throws IOException {
        if (nativePtr != 0) {
            long ptr = nativePtr;
            nativePtr = 0;
            nativeClose(ptr); // flushes indexes and footers, fsyncs
        }
    }

    private static native long nativeCreate(int fd, String metadata);

    private static native int nativeEncode(ByteBuffer plane, int width, int height, int stride,
                                           boolean raw10, int cropTop, int cropHeight,
                                           boolean bin, ByteBuffer outputSlot);

    private static native int nativeWriteFrame(long ptr, ByteBuffer encoded, int length,
                                               long timestampNs, String frameMetadata);

    private static native long nativeFrameCount(long ptr);

    private static native void nativeWriteAudio(long ptr, short[] samples, int count, long timestampNs);

    private static native void nativeWriteGyro(long ptr, long[] timestamps, float[] x, float[] y, float[] z,
                                               int count);

    private static native void nativeClose(long ptr);
}
