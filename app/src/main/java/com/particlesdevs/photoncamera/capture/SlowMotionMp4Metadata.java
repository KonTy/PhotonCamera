package com.particlesdevs.photoncamera.capture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Objects;

/** One owned MP4 UUID atom keeps capture cadence separate from playback timing. */
public final class SlowMotionMp4Metadata {
    private static final long MAXIMUM_ATOM_SIZE = 64L * 1024L;
    private static final byte[] USER_TYPE = {
            (byte) 0x31, (byte) 0x57, (byte) 0xf6, (byte) 0x7a,
            (byte) 0x4b, (byte) 0xe9, (byte) 0x49, (byte) 0x78,
            (byte) 0x9d, (byte) 0xb1, (byte) 0xe5, (byte) 0x43,
            (byte) 0xaa, (byte) 0x10, (byte) 0x7d, (byte) 0x24};

    private SlowMotionMp4Metadata() {}

    public static void append(
            Path output,
            VideoLab.Request request,
            String captureSessionOwner,
            VideoCaptureCadence.SlowMotionEvidence cadence) throws IOException {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(cadence, "cadence");
        if (!request.slowMotion)
            throw new IllegalArgumentException("Slow-motion metadata requires a slow-motion request");
        if (captureSessionOwner == null
                || (!"CAMERA2_CONSTRAINED_HIGH_SPEED".equals(captureSessionOwner)
                && !"CAMERA2_REGULAR_SESSION".equals(captureSessionOwner))) {
            throw new IllegalArgumentException("Unknown slow-motion capture owner");
        }
        if (!Files.isRegularFile(output))
            throw new IOException("Slow-motion MP4 is unavailable: " + output);
        JsonObject root = new JsonObject();
        root.addProperty("schema", 1);
        root.addProperty("mode", "SLOW_MOTION");
        root.addProperty("captureFpsRequested", request.fps);
        root.addProperty("playbackFps", request.playbackFps);
        root.addProperty("slowdownNumerator", request.fps);
        root.addProperty("slowdownDenominator", request.playbackFps);
        root.addProperty("slowdownFactor",
                (double) request.fps / (double) request.playbackFps);
        root.addProperty("captureSessionOwner", captureSessionOwner);
        root.addProperty("playbackOwner", "MEDIARECORDER_AVC_RETIMING");
        root.addProperty("resolution", request.size.toString());
        root.addProperty("codec", "AVC");
        root.addProperty("bitrateBps", request.bitrate);
        root.addProperty("audio", false);
        root.addProperty("physicalSensorAcquisition", "UNVERIFIED");
        JsonObject captureCadence = new JsonObject();
        captureCadence.addProperty("requestedFps", cadence.requestedFps());
        captureCadence.addProperty("activeFrames", cadence.activeFrames());
        captureCadence.addProperty("firstSensorTimestampNs", cadence.firstTimestampNs());
        captureCadence.addProperty("lastSensorTimestampNs", cadence.lastTimestampNs());
        captureCadence.addProperty("minimumGapNs", cadence.minimumGapNs());
        captureCadence.addProperty("maximumGapNs", cadence.maximumGapNs());
        captureCadence.addProperty("highSpeedBatchFps", cadence.highSpeedBatchFps());
        captureCadence.addProperty("callbackDomain", cadence.callbackDomain());
        root.add("captureCadence", captureCadence);
        appendOwned(output, USER_TYPE, root);
    }

    public static void appendOwned(
            Path output, byte[] userType, JsonObject root) throws IOException {
        Objects.requireNonNull(output, "output");
        if (userType == null || userType.length != 16
                || root == null)
            throw new IllegalArgumentException("Owned MP4 UUID and JSON are required");
        byte[] payload = root.toString().getBytes(StandardCharsets.UTF_8);
        long atomSize = 24L + payload.length;
        if (atomSize > MAXIMUM_ATOM_SIZE || atomSize > Integer.MAX_VALUE)
            throw new IOException("Owned MP4 metadata atom is too large");
        try (FileChannel channel = FileChannel.open(
                output, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            if (!looksLikeMp4(channel))
                throw new IOException("Owned metadata output is not an MP4 container");
            if (metadata(channel, userType) != null)
                throw new IOException("MP4 already contains the owned metadata UUID");
            channel.position(channel.size());
            ByteBuffer atom = ByteBuffer.allocate((int) atomSize);
            atom.putInt((int) atomSize);
            atom.put("uuid".getBytes(StandardCharsets.US_ASCII));
            atom.put(userType);
            atom.put(payload);
            atom.flip();
            while (atom.hasRemaining()) channel.write(atom);
            channel.force(true);
        }
    }

    static JsonObject read(Path output) throws IOException {
        return readOwned(output, USER_TYPE);
    }

    public static JsonObject readOwned(
            Path output, byte[] userType) throws IOException {
        Objects.requireNonNull(output, "output");
        if (userType == null || userType.length != 16)
            throw new IllegalArgumentException("Owned MP4 UUID is required");
        try (FileChannel channel = FileChannel.open(output, StandardOpenOption.READ)) {
            return metadata(channel, userType);
        }
    }

    private static JsonObject metadata(
            FileChannel channel, byte[] userType) throws IOException {
        long size = channel.size();
        long position = 0;
        while (position + 8 <= size) {
            ByteBuffer header = ByteBuffer.allocate(24);
            header.limit(8);
            channel.position(position);
            if (channel.read(header) != 8)
                throw new IOException("Incomplete MP4 atom header");
            header.flip();
            long atomSize = Integer.toUnsignedLong(header.getInt());
            byte[] type = new byte[4];
            header.get(type);
            long headerSize = 8;
            if (atomSize == 1) {
                if (position + 16 > size)
                    throw new IOException("Incomplete extended MP4 atom header");
                ByteBuffer extended = ByteBuffer.allocate(8);
                channel.position(position + 8);
                if (channel.read(extended) != 8)
                    throw new IOException("Incomplete extended MP4 atom header");
                extended.flip();
                atomSize = extended.getLong();
                headerSize = 16;
            }
            if (atomSize == 0)
                throw new IOException("MP4 cannot safely append timing metadata after an EOF-sized atom");
            if (atomSize < headerSize || atomSize > size - position)
                throw new IOException("Invalid MP4 atom size");
            if (Arrays.equals(type, "uuid".getBytes(StandardCharsets.US_ASCII))
                    && atomSize >= headerSize + userType.length
                    && atomSize <= MAXIMUM_ATOM_SIZE) {
                ByteBuffer user = ByteBuffer.allocate(16);
                channel.position(position + headerSize);
                if (channel.read(user) != userType.length)
                    throw new IOException("Incomplete MP4 UUID owner");
                user.flip();
                byte[] actual = new byte[userType.length];
                user.get(actual);
                if (Arrays.equals(actual, userType)) {
                    int payloadSize = (int) (atomSize - headerSize - userType.length);
                    ByteBuffer payload = ByteBuffer.allocate(payloadSize);
                    while (payload.hasRemaining()) {
                        int read = channel.read(payload);
                        if (read < 0) break;
                    }
                    if (payload.position() != payloadSize)
                        throw new IOException("Incomplete slow-motion metadata atom");
                    payload.flip();
                    byte[] json = new byte[payloadSize];
                    payload.get(json);
                    var parsed = JsonParser.parseString(
                            new String(json, StandardCharsets.UTF_8));
                    if (!parsed.isJsonObject())
                        throw new IOException("Invalid slow-motion metadata atom");
                    return parsed.getAsJsonObject();
                }
            }
            position += atomSize;
        }
        if (position != size)
            throw new IOException("Incomplete trailing MP4 atom");
        return null;
    }

    private static boolean looksLikeMp4(FileChannel channel) throws IOException {
        if (channel.size() < 12) return false;
        ByteBuffer header = ByteBuffer.allocate(8);
        channel.position(0);
        if (channel.read(header) != 8) return false;
        header.flip();
        long size = Integer.toUnsignedLong(header.getInt());
        byte[] type = new byte[4];
        header.get(type);
        return size >= 8 && size <= channel.size()
                && Arrays.equals(type, "ftyp".getBytes(StandardCharsets.US_ASCII));
    }
}
