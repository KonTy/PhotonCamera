package com.particlesdevs.photoncamera.processing.encoder;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.os.SystemClock;
import android.view.Surface;

import com.particlesdevs.photoncamera.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Camera-surface APV recorder (10-bit 4:2:2, MP4): MediaCodec surface encoder plus an optional
 * AAC track fed from AudioRecord. MediaRecorder has no APV encoder, so this replaces it for APV.
 */
public final class ApvRecorder {
    private static final String TAG = "ApvRecorder";
    private static final long TIMEOUT_US = 10_000;
    private static final int AUDIO_RATE = 48000;

    private final int width, height, fps, bitrateBps, orientation, audioSource, audioBitrate, channels;
    private final String path;
    private final boolean realtimeTimestamps;
    private final Object lock = new Object();
    private MediaCodec video, audio;
    private AudioRecord record;
    private MediaMuxer muxer;
    /** Plain copy of the sound, readable even if the take is never stopped. See recover_apv.py. */
    private FileOutputStream soundCopy;
    private File soundCopyFile;

    /** App-owned folder: DCIM refuses audio files. */
    public void setSoundCopyDirectory(File directory) {
        if (directory != null) soundCopyFile = soundCopyFor(directory, new File(path));
    }
    private int hdrTransfer;

    public void setHdrTransfer(String color) {
        hdrTransfer = switch (color) {
            case "hdr10" -> MediaFormat.COLOR_TRANSFER_ST2084;
            case "hlg10" -> MediaFormat.COLOR_TRANSFER_HLG;
            default -> throw new IllegalArgumentException("Unknown HDR transfer");
        };
    }
    private Surface surface;
    private Thread videoThread, audioThread;
    private int videoTrack = -1, audioTrack = -1;
    private boolean muxerStarted, stopping, released;
    private volatile boolean running;
    private RecordingTimeline timeline;
    private final MediaCodec.BufferInfo adjusted = new MediaCodec.BufferInfo();
    private final List<Object[]> pendingAudio = new ArrayList<>();
    private volatile Throwable failure;
    private volatile long frames, audioPackets;
    private volatile long payloadBytes;
    private volatile int audioPeak;
    private volatile boolean audioSampled;

    /** APV VBR can substantially exceed its requested target. Counts actual muxed payload. */
    public long payloadBytes() { return payloadBytes; }

    /** Loudest 16-bit sample since the last call, or -1 if no audio was read in between. */
    public int takeAudioPeak() {
        if (!audioSampled) return -1;
        int peak = audioPeak;
        audioPeak = 0;
        audioSampled = false;
        return peak;
    }
    private volatile long lastVideoMs, lastAudioMs;

    public ApvRecorder(String path, int width, int height, int fps, int bitrateBps, int orientation,
                       int audioSource, int audioBitrate, int channels, boolean realtimeTimestamps) {
        this.path = path; this.width = width; this.height = height; this.fps = fps;
        this.bitrateBps = bitrateBps; this.orientation = orientation; this.audioSource = audioSource;
        this.audioBitrate = audioBitrate; this.channels = channels;
        this.realtimeTimestamps = realtimeTimestamps;
    }

    /** Name of the preferred hardware APV encoder, or null if the device has none. */
    public static String findEncoder() {
        if (Build.VERSION.SDK_INT < 36) return null;
        String fallback = null;
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!info.isEncoder()) continue;
                boolean apv = false;
                for (String t : info.getSupportedTypes()) if (VideoCodecOptions.APV.equals(t)) apv = true;
                if (!apv || info.isSoftwareOnly()) continue;
                if (info.getName().startsWith("c2.qti")) return info.getName();
                if (fallback == null) fallback = info.getName();
            }
        } catch (RuntimeException ignored) {
        }
        return fallback;
    }

    public static boolean isAvailable() {
        return findEncoder() != null;
    }

    public Surface prepare() throws IOException {
        String name = findEncoder();
        if (name == null) throw new IOException("No hardware APV encoder");
        MediaFormat f = MediaFormat.createVideoFormat(VideoCodecOptions.APV, width, height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, (int) Math.min(Integer.MAX_VALUE, bitrateBps));
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        f.setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, fps);
        f.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
        if (hdrTransfer != 0) {
            f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020);
            f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, hdrTransfer);
            f.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
        }
        try {
            f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.APVProfile422_10);
        } catch (RuntimeException ignored) {
        }
        try {
            video = MediaCodec.createByCodecName(name);
            video.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            surface = video.createInputSurface();
            muxer = new MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            muxer.setOrientationHint(orientation);
            if (audioSource >= 0) {
                prepareAudio();
                openSoundCopy();
            }
        } catch (IOException | RuntimeException e) {
            release();
            throw e instanceof IOException ? (IOException) e : new IOException("APV prepare failed", e);
        }
        Log.d(TAG, "prepared " + name + " " + width + "x" + height + "@" + fps + " " + bitrateBps + " bps");
        return surface;
    }

    static File soundCopyFor(File directory, File video) {
        String name = video.getName();
        int dot = name.lastIndexOf('.');
        return new File(directory, (dot < 0 ? name : name.substring(0, dot)) + ".aac");
    }

    /** 7-byte ADTS header for one AAC-LC access unit at 48 kHz. */
    static byte[] adtsHeader(int payload, int channels) {
        int length = payload + 7;
        return new byte[]{(byte) 0xff, (byte) 0xf1, (byte) (0x4c | (channels >> 2)),
                (byte) (((channels & 3) << 6) | (length >> 11)), (byte) (length >> 3),
                (byte) (((length & 7) << 5) | 0x1f), (byte) 0xfc};
    }

    private void openSoundCopy() {
        if (soundCopyFile == null) return;
        try {
            soundCopy = new FileOutputStream(soundCopyFile);
        } catch (IOException e) {
            Log.w(TAG, "no sound copy for this take: " + e);
        }
    }

    /** Never allowed to affect the recording itself. */
    private void copySound(ByteBuffer data, int size) {
        if (soundCopy == null) return;
        try {
            byte[] unit = new byte[size + 7];
            System.arraycopy(adtsHeader(size, channels), 0, unit, 0, 7);
            data.duplicate().get(unit, 7, size);
            soundCopy.write(unit);
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "sound copy stopped: " + e);
            closeSoundCopy();
        }
    }

    private void closeSoundCopy() {
        try { if (soundCopy != null) soundCopy.close(); } catch (IOException ignored) { }
        soundCopy = null;
    }

    private void prepareAudio() throws IOException {
        int rate = AUDIO_RATE;
        int mask = channels == 2 ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
        int min = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
        try {
            record = new AudioRecord(audioSource, rate, mask, AudioFormat.ENCODING_PCM_16BIT,
                    Math.max(min * 4, 32768));
        } catch (RuntimeException e) {
            record = null;
        }
        if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
            if (record != null) record.release();
            record = null;
            throw new IOException("Microphone unavailable; cannot start APV with audio");
        }
        MediaFormat af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels);
        af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        af.setInteger(MediaFormat.KEY_BIT_RATE, audioBitrate);
        af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        audio.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
    }

    /** Video frames written to the container so far. */
    public long frameCount() {
        return frames;
    }

    public boolean missingTrack() {
        long cutoff = SystemClock.elapsedRealtime() - 3000;
        return failure != null || frames == 0 || lastVideoMs < cutoff
                || (audioSource >= 0 && (audioPackets == 0 || lastAudioMs < cutoff));
    }

    public Surface getSurface() {
        return surface;
    }

    public void start() {
        long offsetUs = RecorderClock.sensorOffsetNs(realtimeTimestamps) / 1000;
        timeline = new RecordingTimeline(System.nanoTime() / 1000, offsetUs, fps, AUDIO_RATE);
        video.start();
        if (audio != null) {
            audio.start();
            record.startRecording();
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                throw new IllegalStateException("Microphone did not start");
        }
        running = true;
        videoThread = new Thread(this::drainVideo, "ApvVideo");
        videoThread.start();
        if (audio != null) {
            audioThread = new Thread(this::pumpAudio, "ApvAudio");
            audioThread.start();
        }
    }

    private void startMuxerIfReady() {
        if (muxerStarted || videoTrack < 0 || (audio != null && audioTrack < 0)) return;
        muxer.start();
        muxerStarted = true;
        lock.notifyAll();
        for (Object[] p : pendingAudio) writeLocked(audioTrack, (ByteBuffer) p[0], (MediaCodec.BufferInfo) p[1]);
        pendingAudio.clear();
    }

    private void writeLocked(int track, ByteBuffer data, MediaCodec.BufferInfo info) {
        boolean picture = track == videoTrack;
        long pts = timeline.next(picture, info.presentationTimeUs, System.nanoTime() / 1000);
        adjusted.set(info.offset, info.size, pts, info.flags);
        muxer.writeSampleData(track, data, adjusted);
        payloadBytes += info.size;
        if (picture) {
            lastVideoMs = SystemClock.elapsedRealtime();
            frames++;
        } else {
            lastAudioMs = SystemClock.elapsedRealtime();
            audioPackets++;
        }
    }

    private void drainVideo() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        try {
            while (true) {
                int idx = video.dequeueOutputBuffer(info, TIMEOUT_US);
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    synchronized (lock) {
                        videoTrack = muxer.addTrack(video.getOutputFormat());
                        startMuxerIfReady();
                    }
                } else if (idx >= 0) {
                    ByteBuffer data = video.getOutputBuffer(idx);
                    boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                    if (!config && info.size > 0 && data != null) {
                        data.position(info.offset);
                        data.limit(info.offset + info.size);
                        synchronized (lock) {
                            // Retain just this codec buffer until AAC format arrives. Never
                            // copy or silently discard the first multi-megabyte APV frames.
                            long deadline = muxerStarted ? 0 : SystemClock.elapsedRealtime() + 2000;
                            while (!muxerStarted && failure == null) {
                                long left = deadline - SystemClock.elapsedRealtime();
                                if (left <= 0) break;
                                try { lock.wait(left); }
                                catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new IllegalStateException("APV startup interrupted", e);
                                }
                            }
                            if (!muxerStarted) throw new IllegalStateException("APV tracks did not start");
                            writeLocked(videoTrack, data, info);
                        }
                    }
                    video.releaseOutputBuffer(idx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
                } else if (idx == MediaCodec.INFO_TRY_AGAIN_LATER && !running && failure != null) break;
            }
        } catch (RuntimeException e) {
            failure = e;
            Log.e(TAG, "video drain failed", e);
        }
    }

    private void pumpAudio() {
        byte[] buf = new byte[8192];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long anchorUs = Long.MIN_VALUE;
        long framesRead = 0;
        int rate = AUDIO_RATE;
        int n = 0;
        try {
            while (true) {
                if (running || n > 0) {
                    if (n == 0) n = record.read(buf, 0, buf.length);
                    if (n < 0 && running) throw new IllegalStateException("AudioRecord read error " + n);
                    if (n > 0) {
                        int peak = audioPeak;
                        for (int i = 0; i + 1 < n; i += 2) {
                            int level = Math.abs((short) ((buf[i] & 0xff) | (buf[i + 1] << 8)));
                            if (level > peak) peak = level;
                        }
                        audioPeak = peak;
                        audioSampled = true;
                        if (anchorUs == Long.MIN_VALUE) {
                            long nowUs = System.nanoTime() / 1000;
                            anchorUs = nowUs - (long) (n / 2 / channels) * 1_000_000L / rate;
                            // Prefer capture time to thread wakeup time. Some devices have
                            // no timestamp yet at the first read; never switch clocks mid-take.
                            AudioTimestamp ts = new AudioTimestamp();
                            if (record.getTimestamp(ts, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                                    && ts.framePosition >= 0 && ts.nanoTime > 0) {
                                long first = ts.nanoTime / 1000 - ts.framePosition * 1_000_000L / rate;
                                if (first <= nowUs && Math.abs(first - anchorUs) <= 250_000) anchorUs = first;
                            }
                        }
                        int in = audio.dequeueInputBuffer(TIMEOUT_US);
                        if (in >= 0) {
                            ByteBuffer b = audio.getInputBuffer(in);
                            b.clear();
                            b.put(buf, 0, n);
                            long pts = anchorUs + framesRead * 1_000_000L / rate;
                            audio.queueInputBuffer(in, 0, n, pts, 0);
                            framesRead += n / 2 / channels;
                            n = 0; // Keep the PCM block across a codec-input timeout.
                        }
                    }
                } else {
                    int in = audio.dequeueInputBuffer(TIMEOUT_US);
                    if (in >= 0) {
                        audio.queueInputBuffer(in, 0, 0, anchorUs == Long.MIN_VALUE ? 0
                                : anchorUs + framesRead * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        stopAudioDrain(info);
                        return;
                    }
                }
                drainAudioOnce(info);
            }
        } catch (RuntimeException e) {
            failure = e;
            synchronized (lock) { lock.notifyAll(); }
            Log.e(TAG, "audio pump failed", e);
        }
    }

    private boolean drainAudioOnce(MediaCodec.BufferInfo info) {
        boolean eos = false;
        while (true) {
            int idx = audio.dequeueOutputBuffer(info, 0);
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized (lock) {
                    audioTrack = muxer.addTrack(audio.getOutputFormat());
                    startMuxerIfReady();
                }
            } else if (idx >= 0) {
                ByteBuffer data = audio.getOutputBuffer(idx);
                boolean config = (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0;
                if (!config && info.size > 0 && data != null) {
                    data.position(info.offset);
                    data.limit(info.offset + info.size);
                    copySound(data, info.size);
                    synchronized (lock) {
                        if (muxerStarted) {
                            writeLocked(audioTrack, data, info);
                        } else {
                            if (pendingAudio.size() >= 128) throw new IllegalStateException("APV video format timeout");
                            ByteBuffer copy = ByteBuffer.allocate(info.size);
                            copy.put(data);
                            copy.flip();
                            MediaCodec.BufferInfo ci = new MediaCodec.BufferInfo();
                            ci.set(0, info.size, info.presentationTimeUs, info.flags);
                            pendingAudio.add(new Object[]{copy, ci});
                        }
                    }
                }
                audio.releaseOutputBuffer(idx, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) eos = true;
            } else {
                return eos;
            }
        }
    }

    private void stopAudioDrain(MediaCodec.BufferInfo info) {
        long deadline = SystemClock.elapsedRealtime() + 2000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (drainAudioOnce(info)) return;
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("AAC drain interrupted", e);
            }
        }
        throw new IllegalStateException("AAC drain timeout");
    }

    /** Finalizes the file; throws if the container could not be completed. */
    public void stop() {
        synchronized (lock) {
            if (stopping) return;
            stopping = true;
        }
        running = false;
        try {
            if (record != null) record.stop();
        } catch (RuntimeException ignored) {
        }
        try {
            video.signalEndOfInputStream();
        } catch (RuntimeException e) {
            failure = e;
        }
        join(videoThread);
        join(audioThread);
        synchronized (lock) {
            if (muxerStarted) {
                try {
                    muxer.stop();
                } catch (RuntimeException e) {
                    failure = e;
                }
                muxerStarted = false;
            } else if (failure == null) {
                failure = new IllegalStateException("APV produced no frames");
            }
        }
        String problem = timeline.problem(audioSource >= 0);
        if (failure == null && problem != null) failure = new IllegalStateException(problem);
        Log.d(TAG, "stopped frames=" + frames + " audio=" + audioPackets
                + " timestampCorrections=" + timeline.corrections() + " failure=" + failure);
        closeSoundCopy();
        if (failure != null) throw new IllegalStateException("APV finalization failed", failure);
        if (soundCopyFile != null) soundCopyFile.delete();
    }

    private void join(Thread t) {
        if (t == null) return;
        try {
            t.join(4000);
            if (t.isAlive()) failure = new IllegalStateException(t.getName() + " did not finish");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            failure = interrupted;
        }
    }

    public void release() {
        synchronized (lock) {
            if (released) return;
            released = true;
        }
        running = false;
        closeSoundCopy();
        try { if (record != null) record.release(); } catch (RuntimeException ignored) { }
        try { if (video != null) video.release(); } catch (RuntimeException ignored) { }
        try { if (audio != null) audio.release(); } catch (RuntimeException ignored) { }
        try { if (muxer != null) muxer.release(); } catch (RuntimeException ignored) { }
        if (surface != null) surface.release();
    }
}
