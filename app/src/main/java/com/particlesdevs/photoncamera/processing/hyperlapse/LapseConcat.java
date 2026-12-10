package com.particlesdevs.photoncamera.processing.hyperlapse;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.List;

/** Joins rendered lapse segments into one mp4 by re-muxing the encoded video; nothing is re-encoded. */
public final class LapseConcat {
    private LapseConcat() {}

    public static void join(List<Path> inputs, Path output) throws IOException {
        if (inputs.isEmpty()) throw new IOException("No segments to join");
        MediaMuxer muxer = null;
        boolean started = false;
        try {
            muxer = new MediaMuxer(output.toString(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = -1;
            long offsetUs = 0;
            ByteBuffer buffer = ByteBuffer.allocate(8 << 20);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (Path input : inputs) {
                MediaExtractor extractor = new MediaExtractor();
                try {
                    extractor.setDataSource(input.toString());
                    int track = videoTrack(extractor);
                    if (track < 0) throw new IOException("No video in segment " + input);
                    extractor.selectTrack(track);
                    if (!started) {
                        outTrack = muxer.addTrack(extractor.getTrackFormat(track));
                        muxer.start();
                        started = true;
                    }
                    long lastUs = 0, frameUs = 0, prevUs = -1;
                    while (true) {
                        buffer.clear();
                        int size = extractor.readSampleData(buffer, 0);
                        if (size < 0) break;
                        long pts = extractor.getSampleTime();
                        if (prevUs >= 0) frameUs = Math.max(frameUs, pts - prevUs);
                        prevUs = pts;
                        info.set(0, size, offsetUs + pts, extractor.getSampleFlags());
                        muxer.writeSampleData(outTrack, buffer, info);
                        lastUs = pts;
                        extractor.advance();
                    }
                    offsetUs += lastUs + frameUs;
                } finally {
                    extractor.release();
                }
            }
        } catch (RuntimeException error) {
            throw new IOException("Joining lapse segments failed", error);
        } finally {
            if (muxer != null) {
                try {
                    if (started) muxer.stop();
                } catch (RuntimeException ignored) {
                }
                muxer.release();
            }
        }
    }

    private static int videoTrack(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("video/")) return i;
        }
        return -1;
    }
}
