import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.SystemClock;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Random;

/** Isolated SDR throughput test for app_process. No camera, microphone or app preferences. */
public final class EncoderBurst {
    public static void main(String[] args) throws Exception {
        String mime = "video/" + args[0];
        int w = Integer.parseInt(args[1]), h = Integer.parseInt(args[2]);
        int fps = Integer.parseInt(args[3]), mbps = Integer.parseInt(args[4]);
        int frames = 2 * fps;
        if (frames < 2 || frames > 4096 || w < 384 || w > 1920 || h < 64 || h > 1080
                || mbps <= 0 || mbps > 200) throw new IllegalArgumentException();
        MediaFormat format = MediaFormat.createVideoFormat(mime, w, h);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        format.setInteger(MediaFormat.KEY_OPERATING_RATE, fps);
        format.setInteger(MediaFormat.KEY_PRIORITY, 0);
        format.setInteger(MediaFormat.KEY_BIT_RATE, mbps * 1000000);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        format.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
        String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(format);
        if (name == null) throw new IllegalArgumentException("No matching encoder");
        byte[] pattern = new byte[w * h * 3 / 2];
        Random noise = new Random(1);
        for (int i = 0; i < w * h; i++) pattern[i] = (byte)(32 + noise.nextInt(192));
        Arrays.fill(pattern, w * h, pattern.length, (byte)128);
        File file = new File(args[5]);
        if (!file.createNewFile()) throw new IllegalStateException("Output already exists");
        MediaCodec codec = MediaCodec.createByCodecName(name);
        try {
            if (!codec.getCodecInfo().isHardwareAccelerated()) throw new IllegalStateException(name);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            MediaMuxer mux = new MediaMuxer(file.toString(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            try {
                MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                int track = -1, sent = 0, received = 0;
                long start = SystemClock.elapsedRealtimeNanos();
                while (true) {
                    if (SystemClock.elapsedRealtimeNanos() - start > 20_000_000_000L)
                        throw new IllegalStateException("Encoder stalled");
                    int in = sent < frames ? codec.dequeueInputBuffer(0) : -1;
                    if (in >= 0) {
                        // Every frame has a unique binary ruler. Verify it after decoding, not from PTS.
                        for (int y = 0; y < 32; y++) for (int bit = 0; bit < 12; bit++) {
                            int i = y * w + 32 * bit;
                            Arrays.fill(pattern, i, i + 32, (byte)(((sent >> bit) & 1) == 0 ? 32 : 220));
                        }
                        int row = 32 + (sent * 8) % (h - 48);
                        Arrays.fill(pattern, row * w, (row + 8) * w, (byte)((sent & 1) == 0 ? 32 : 220));
                        codec.getInputBuffer(in).put(pattern);
                        codec.queueInputBuffer(in, 0, pattern.length, sent * 1000000L / fps,
                                sent == frames - 1 ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        sent++;
                    }
                    int out = codec.dequeueOutputBuffer(info, in >= 0 ? 0 : 1000);
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.getOutputFormat());
                        mux.start();
                    } else if (out >= 0) {
                        if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            ByteBuffer data = codec.getOutputBuffer(out);
                            mux.writeSampleData(track, data, info);
                            received++;
                        }
                        codec.releaseOutputBuffer(out, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                    }
                }
                mux.stop();
                double elapsed = (SystemClock.elapsedRealtimeNanos() - start) / 1e9;
                System.out.println(name + " frames=" + received + " wallFps=" + received / elapsed);
                if (received != frames) throw new IllegalStateException("Missing frames");
            } finally { mux.release(); }
        } finally { codec.release(); }
    }
}
