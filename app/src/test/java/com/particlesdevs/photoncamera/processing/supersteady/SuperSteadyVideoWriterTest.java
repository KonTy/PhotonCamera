package com.particlesdevs.photoncamera.processing.supersteady;

import android.media.MediaCodec;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SuperSteadyVideoWriterTest {
    @Test
    public void onlyNonConfigBuffersWithPayloadsAreEncodedFrames() {
        MediaCodec.BufferInfo encoded = output(1, MediaCodec.BUFFER_FLAG_KEY_FRAME);
        assertTrue(SuperSteadyVideoWriter.containsEncodedSample(encoded));

        MediaCodec.BufferInfo zeroLengthEnd = output(
                0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        assertFalse(SuperSteadyVideoWriter.containsEncodedSample(zeroLengthEnd));

        MediaCodec.BufferInfo codecConfig = output(
                24, MediaCodec.BUFFER_FLAG_CODEC_CONFIG);
        assertFalse(SuperSteadyVideoWriter.containsEncodedSample(codecConfig));

        MediaCodec.BufferInfo payloadAtEnd = output(
                1, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
        assertTrue(SuperSteadyVideoWriter.containsEncodedSample(payloadAtEnd));
    }

    private static MediaCodec.BufferInfo output(int size, int flags) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        info.offset = 0;
        info.size = size;
        info.presentationTimeUs = size;
        info.flags = flags;
        return info;
    }
}
