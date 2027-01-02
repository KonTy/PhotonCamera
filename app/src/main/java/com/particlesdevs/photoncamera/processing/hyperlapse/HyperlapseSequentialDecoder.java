package com.particlesdevs.photoncamera.processing.hyperlapse;

import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Streams the source video through ONE hardware decoder in presentation order. Requests with
 * increasing timestamps never seek or restart a codec, so the render no longer makes mediaserver
 * create a decoder session per frame. A codec that is reclaimed or fails is recreated and decoding
 * resumes from the previous sync frame, so a codec loss never fails the whole render.
 */
final class HyperlapseSequentialDecoder implements HyperlapseVideoSource.Decoder {
    private static final long DEQUEUE_US = 10_000L;
    private static final int MAX_RECOVERIES = 4;
    private static final long STALL_LIMIT_US = 20_000_000L;

    private final Path source;
    private final long durationUs;
    private final String mime;
    private final MediaFormat trackFormat;
    private final int track;
    private final int rotation;
    private MediaExtractor extractor;
    private MediaCodec codec;
    private boolean inputDone;
    private long lastRequestUs = Long.MIN_VALUE;
    private long lastFrameUs = Long.MIN_VALUE;
    private int[] lastPixels;
    private int lastW, lastH;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();

    HyperlapseSequentialDecoder(Path source) throws IOException {
        this.source = source;
        MediaExtractor probe = new MediaExtractor();
        try {
            probe.setDataSource(source.toAbsolutePath().toString());
            int found = -1;
            for (int i = 0; i < probe.getTrackCount(); i++) {
                String type = probe.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (type != null && type.startsWith("video/")) { found = i; break; }
            }
            if (found < 0) throw new IOException("Hyperlapse source has no video track");
            track = found;
            trackFormat = probe.getTrackFormat(found);
            mime = trackFormat.getString(MediaFormat.KEY_MIME);
            durationUs = trackFormat.containsKey(MediaFormat.KEY_DURATION)
                    ? trackFormat.getLong(MediaFormat.KEY_DURATION) : 0;
            rotation = trackFormat.containsKey(MediaFormat.KEY_ROTATION)
                    ? ((trackFormat.getInteger(MediaFormat.KEY_ROTATION) % 360) + 360) % 360 : 0;
        } catch (RuntimeException error) {
            throw new IOException("Hyperlapse source video could not be opened: " + source, error);
        } finally {
            probe.release();
        }
    }

    @Override public int rotationDegrees() {
        return rotation;
    }

    @Override public long durationUs() throws IOException {
        if (durationUs <= 0) throw new IOException("Hyperlapse source duration is unavailable");
        return durationUs;
    }

    @Override public int[] argbAtTime(long timestampUs, int width, int height) throws IOException {
        if (lastPixels != null && lastW == width && lastH == height
                && timestampUs >= lastRequestUs && timestampUs <= lastFrameUs) {
            lastRequestUs = timestampUs;
            return lastPixels;
        }
        IOException failure = null;
        for (int attempt = 0; attempt <= MAX_RECOVERIES; attempt++) {
            try {
                int[] pixels = decodeAt(timestampUs, width, height);
                lastPixels = pixels;
                lastW = width;
                lastH = height;
                lastRequestUs = timestampUs;
                return pixels;
            } catch (RuntimeException error) {
                // CodecException, reclaimed or released codec: rebuild and resume from a sync frame.
                failure = new IOException("Hyperlapse decoder failed at " + timestampUs, error);
                releaseCodec();
            }
        }
        throw failure;
    }

    private int[] decodeAt(long timestampUs, int width, int height) throws IOException {
        if (codec == null || timestampUs < lastRequestUs || timestampUs <= lastFrameUs)
            restartAt(timestampUs);
        long deadline = System.nanoTime() + STALL_LIMIT_US * 1000L;
        while (true) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("Hyperlapse decoder stalled");
            feed();
            int index = codec.dequeueOutputBuffer(info, DEQUEUE_US);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED
                    || index == MediaCodec.INFO_TRY_AGAIN_LATER) continue;
            if (index < 0) continue;
            boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            long pts = info.presentationTimeUs;
            int[] pixels = null;
            if (info.size > 0 && (pts >= timestampUs || eos)) pixels = convert(index, width, height);
            codec.releaseOutputBuffer(index, false);
            if (pixels != null) {
                lastFrameUs = pts;
                return pixels;
            }
            if (eos) {
                if (lastPixels != null && lastW == width && lastH == height) return lastPixels;
                throw new IOException("Hyperlapse source ended before " + timestampUs);
            }
        }
    }

    private int[] convert(int index, int width, int height) {
        Image image = codec.getOutputImage(index);
        if (image == null) throw new IllegalStateException("Decoder produced no image");
        try {
            android.graphics.Rect crop = image.getCropRect();
            Image.Plane[] planes = image.getPlanes();
            MediaFormat format = codec.getOutputFormat();
            int standard = format.containsKey(MediaFormat.KEY_COLOR_STANDARD)
                    ? format.getInteger(MediaFormat.KEY_COLOR_STANDARD) : YuvFrameConverter.STANDARD_BT709;
            boolean full = format.containsKey(MediaFormat.KEY_COLOR_RANGE)
                    && format.getInteger(MediaFormat.KEY_COLOR_RANGE) == MediaFormat.COLOR_RANGE_FULL;
            return YuvFrameConverter.toArgb(
                    planes[0].getBuffer(), planes[0].getRowStride(), planes[0].getPixelStride(),
                    planes[1].getBuffer(), planes[2].getBuffer(),
                    planes[1].getRowStride(), planes[1].getPixelStride(),
                    crop.width(), crop.height(), rotation, standard, full, width, height);
        } finally {
            image.close();
        }
    }

    private void feed() {
        if (inputDone) return;
        int index = codec.dequeueInputBuffer(0);
        if (index < 0) return;
        ByteBuffer buffer = codec.getInputBuffer(index);
        int size = extractor.readSampleData(buffer, 0);
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            inputDone = true;
        } else {
            codec.queueInputBuffer(index, 0, size, extractor.getSampleTime(), 0);
            extractor.advance();
        }
    }

    private void restartAt(long timestampUs) throws IOException {
        releaseCodec();
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(source.toAbsolutePath().toString());
            extractor.selectTrack(track);
            extractor.seekTo(Math.max(0, timestampUs), MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            MediaFormat format = MediaFormat.createVideoFormat(mime,
                    trackFormat.getInteger(MediaFormat.KEY_WIDTH),
                    trackFormat.getInteger(MediaFormat.KEY_HEIGHT));
            for (String key : new String[]{"csd-0", "csd-1", "csd-2"})
                if (trackFormat.containsKey(key)) format.setByteBuffer(key, trackFormat.getByteBuffer(key));
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();
        } catch (IOException | RuntimeException error) {
            releaseCodec();
            throw error instanceof IOException io ? io : new IOException("Decoder start failed", error);
        }
        inputDone = false;
        lastFrameUs = Long.MIN_VALUE;
        lastRequestUs = Long.MIN_VALUE;
    }

    private void releaseCodec() {
        if (codec != null) {
            try { codec.stop(); } catch (RuntimeException ignored) { }
            try { codec.release(); } catch (RuntimeException ignored) { }
            codec = null;
        }
        if (extractor != null) {
            extractor.release();
            extractor = null;
        }
    }

    @Override public void writeJpeg(long timestampUs, int width, int height, Path output,
                                    int quality) throws IOException {
        int[] pixels = argbAtTime(timestampUs, width, height);
        Bitmap bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888);
        try (OutputStream stream = Files.newOutputStream(
                output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream))
                throw new IOException("Hyperlapse source frame compression failed");
        } finally {
            bitmap.recycle();
        }
    }

    @Override public void close() {
        releaseCodec();
    }
}
