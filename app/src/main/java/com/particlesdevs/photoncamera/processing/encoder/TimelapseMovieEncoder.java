package com.particlesdevs.photoncamera.processing.encoder;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;
import android.view.Surface;

import androidx.exifinterface.media.ExifInterface;

import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;
import com.particlesdevs.photoncamera.capture.TimelapseRules;
import com.particlesdevs.photoncamera.capture.NightSkyTimelapseDeflicker;
import com.particlesdevs.photoncamera.capture.NightSkyTimelapseMp4Metadata;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseCropTransform;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapsePathSmoother;
import com.particlesdevs.photoncamera.processing.SharedMediaOutput;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

public final class TimelapseMovieEncoder {
    private static final long CODEC_POLL_US = 10_000L;

    private TimelapseMovieEncoder() {}

    public static Path encode(TimelapseCaptureSpec spec, List<Path> frames, Path output,
                              BooleanSupplier cancelled) throws Exception {
        return encodeInternal(spec, frames, null, output, cancelled);
    }

    public static Path encodeStabilized(
            TimelapseCaptureSpec spec, List<Path> frames,
            List<HyperlapsePathSmoother.Affine2D> corrections, Path output,
            BooleanSupplier cancelled) throws Exception {
        if (corrections == null || frames == null || corrections.size() != frames.size())
            throw new IllegalArgumentException("Hyperlapse corrections must match every frame");
        return encodeInternal(spec, frames, List.copyOf(corrections), output, cancelled);
    }

    private static Path encodeInternal(
            TimelapseCaptureSpec spec, List<Path> frames,
            List<HyperlapsePathSmoother.Affine2D> corrections, Path output,
            BooleanSupplier cancelled) throws Exception {
        if (spec == null || frames == null || output == null || cancelled == null)
            throw new IllegalArgumentException("Timelapse encoder inputs are required");
        if (frames.size() != spec.frameCount())
            throw new IllegalArgumentException("Timelapse frame list is incomplete");
        Path temporaryOutput = createTemporaryOutput(output);

        MediaCodec codec = null;
        MediaMuxer muxer = null;
        Surface input = null;
        SurfaceInputRenderer renderer = null;
        boolean succeeded = false;
        boolean muxerStopAttempted = false;
        boolean muxerReleaseAttempted = false;
        try {
            double[] deflickerGains = frames.size() > 1
                    ? deflickerGains(spec, frames, cancelled) : null;
            MediaFormat format = MediaFormat.createVideoFormat(
                    spec.mimeType(), spec.outputWidth(), spec.outputHeight());
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, spec.bitrateBps());
            format.setInteger(MediaFormat.KEY_FRAME_RATE, spec.outputFps());
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            if (spec.hevc()) {
                format.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
            }

            codec = MediaCodec.createEncoderByType(spec.mimeType());
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            input = codec.createInputSurface();
            codec.start();
            renderer = new SurfaceInputRenderer();
            renderer.connect(input);
            muxer = new MediaMuxer(temporaryOutput.toString(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MuxState state = new MuxState(muxer, spec);

            LiveFrameGauge gauge = new LiveFrameGauge();
            for (int index = 0; index < frames.size(); index++) {
                if (cancelled.getAsBoolean())
                    throw new IllegalStateException("Timelapse rendering cancelled");
                Bitmap frame = decodeFrame(frames.get(index), spec.outputWidth(), spec.outputHeight());
                gauge.acquire();
                try {
                    ByteBuffer rgba = ByteBuffer.allocateDirect(
                            spec.outputWidth() * spec.outputHeight() * 4);
                    rgba.position(0);
                    frame.copyPixelsToBuffer(rgba);
                    if (deflickerGains != null)
                        applyNightSkyDeflicker(rgba, deflickerGains[index]);
                    if (corrections == null) {
                        renderer.renderRgba(rgba, spec.outputWidth(), spec.outputHeight(),
                                spec.presentationTimeNs(index));
                    } else {
                        HyperlapseCropTransform crop = HyperlapseCropTransform.fit(
                                corrections.get(index), spec.outputWidth(),
                                spec.outputHeight());
                        renderer.renderRgba(rgba, spec.outputWidth(), spec.outputHeight(),
                                spec.presentationTimeNs(index), crop);
                    }
                } finally {
                    frame.recycle();
                    gauge.release();
                }
                android.util.Log.i("TimelapseRender", "frame=" + (index + 1) + "/" + frames.size()
                        + " liveBitmaps=" + gauge.live() + " peakBitmaps=" + gauge.peak());
                drain(codec, state, false);
            }

            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Timelapse rendering cancelled");
            codec.signalEndOfInputStream();
            drain(codec, state, true);
            if (!state.eos || !state.started)
                throw new IllegalStateException("Timelapse encoder did not finish its output");
            muxerStopAttempted = true;
            muxer.stop();
            muxerReleaseAttempted = true;
            muxer.release();
            muxer = null;
            if (spec.nightSky())
                NightSkyTimelapseMp4Metadata.append(temporaryOutput, spec);
            publishTemporaryOutput(temporaryOutput, output);
            succeeded = true;
            return output;
        } finally {
            if (renderer != null) {
                try { renderer.release(); } catch (RuntimeException ignored) {}
            }
            if (input != null) {
                try { input.release(); } catch (RuntimeException ignored) {}
            }
            if (codec != null) {
                try { codec.stop(); } catch (RuntimeException ignored) {}
                try { codec.release(); } catch (RuntimeException ignored) {}
            }
            if (muxer != null) {
                if (!muxerStopAttempted) {
                    muxerStopAttempted = true;
                    try { muxer.stop(); } catch (RuntimeException ignored) {}
                }
                if (!muxerReleaseAttempted) {
                    muxerReleaseAttempted = true;
                    try { muxer.release(); } catch (RuntimeException ignored) {}
                }
            }
            if (!succeeded) Files.deleteIfExists(temporaryOutput);
        }
    }

    private static double[] deflickerGains(
            TimelapseCaptureSpec spec,
            List<Path> frames,
            BooleanSupplier cancelled) throws IOException {
        double[] means = new double[frames.size()];
        for (int index = 0; index < frames.size(); index++) {
            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Timelapse rendering cancelled");
            Bitmap frame = decodeFrame(
                    frames.get(index), spec.outputWidth(), spec.outputHeight());
            try {
                means[index] = meanLuma(frame);
            } finally {
                frame.recycle();
            }
        }
        return spec.nightSky() ? NightSkyTimelapseDeflicker.gains(means)
                : com.particlesdevs.photoncamera.capture.LapseDeflicker.gains(means);
    }

    private static double meanLuma(Bitmap frame) {
        int[] pixels = new int[Math.multiplyExact(frame.getWidth(), frame.getHeight())];
        frame.getPixels(pixels, 0, frame.getWidth(), 0, 0,
                frame.getWidth(), frame.getHeight());
        double sum = 0;
        for (int pixel : pixels) {
            int red = (pixel >>> 16) & 0xff;
            int green = (pixel >>> 8) & 0xff;
            int blue = pixel & 0xff;
            sum += (0.2126 * red + 0.7152 * green + 0.0722 * blue) / 255.0;
        }
        return sum / pixels.length;
    }

    static void applyNightSkyDeflicker(ByteBuffer rgba, double gain) {
        if (rgba == null || !Double.isFinite(gain) || gain <= 0
                || rgba.remaining() % 4 != 0)
            throw new IllegalArgumentException("Invalid Night-sky deflicker buffer");
        rgba.position(0);
        while (rgba.hasRemaining()) {
            int red = Byte.toUnsignedInt(rgba.get(rgba.position()));
            rgba.put((byte) Math.min(255, Math.round(red * gain)));
            int green = Byte.toUnsignedInt(rgba.get(rgba.position()));
            rgba.put((byte) Math.min(255, Math.round(green * gain)));
            int blue = Byte.toUnsignedInt(rgba.get(rgba.position()));
            rgba.put((byte) Math.min(255, Math.round(blue * gain)));
            rgba.position(rgba.position() + 1);
        }
        rgba.position(0);
    }

    private static Bitmap decodeFrame(Path source, int width, int height) throws IOException {
        if (!Files.isRegularFile(source))
            throw new IOException("Timelapse frame is missing: " + source);
        Bitmap decoded;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decoded = ImageDecoder.decodeBitmap(ImageDecoder.createSource(source.toFile()),
                    (decoder, info, ignored) -> {
                        TimelapseRules.Cover cover = TimelapseRules.cover(
                                info.getSize().getWidth(), info.getSize().getHeight(), width, height);
                        decoder.setTargetSize(cover.width(), cover.height());
                        decoder.setCrop(new Rect(cover.left(), cover.top(),
                                cover.left() + width, cover.top() + height));
                    });
        } else {
            decoded = BitmapFactory.decodeFile(source.toString());
            if (decoded == null) throw new IOException("Timelapse frame decode failed: " + source);
            int orientation = new ExifInterface(source.toFile()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Bitmap oriented = orientLegacy(decoded, orientation);
            if (oriented != decoded) {
                decoded.recycle();
                decoded = oriented;
            }
            if (decoded.getWidth() != width || decoded.getHeight() != height) {
                TimelapseRules.Cover cover = TimelapseRules.cover(
                        decoded.getWidth(), decoded.getHeight(), width, height);
                Bitmap scaled = Bitmap.createScaledBitmap(
                        decoded, cover.width(), cover.height(), true);
                if (scaled != decoded) decoded.recycle();
                decoded = Bitmap.createBitmap(scaled, cover.left(), cover.top(), width, height);
                if (scaled != decoded) scaled.recycle();
            }
        }
        if (decoded.getWidth() != width || decoded.getHeight() != height)
            throw new IOException("Timelapse decoder returned the wrong dimensions for " + source);
        if (decoded.getConfig() == Bitmap.Config.ARGB_8888 && decoded.isMutable()) return decoded;
        Bitmap rgba = decoded.copy(Bitmap.Config.ARGB_8888, true);
        decoded.recycle();
        if (rgba == null) throw new IOException("Timelapse frame RGBA conversion failed: " + source);
        return rgba;
    }

    private static Bitmap orientLegacy(Bitmap bitmap, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(-90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270);
                break;
            default:
                return bitmap;
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }

    private static void drain(MediaCodec codec, MuxState state, boolean endOfInput) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (true) {
            int outputIndex = codec.dequeueOutputBuffer(
                    info, endOfInput ? CODEC_POLL_US : 0L);
            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (endOfInput && !state.eos) {
                    if (System.nanoTime() >= deadline)
                        throw new IllegalStateException("Timelapse encoder drain timed out");
                    continue;
                }
                return;
            }
            if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (state.track >= 0)
                    throw new IllegalStateException("Timelapse encoder changed format twice");
                state.track = state.muxer.addTrack(codec.getOutputFormat());
                state.muxer.start();
                state.started = true;
                continue;
            }
            if (outputIndex < 0) continue;
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                if (!state.started || state.track < 0)
                    throw new IllegalStateException("Timelapse muxer started before video format");
                if (info.size != 0) {
                    ByteBuffer output = codec.getOutputBuffer(outputIndex);
                    if (output == null)
                        throw new IllegalStateException("Timelapse output buffer is absent");
                    output.position(info.offset).limit(info.offset + info.size);
                        state.acceptSample(info.presentationTimeUs, info.flags);
                    state.muxer.writeSampleData(state.track, output, info);
                }
            }
            codec.releaseOutputBuffer(outputIndex, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                state.writeExclusiveEnd();
                state.eos = true;
                return;
            }
        }
    }

    static MediaCodec.BufferInfo exclusiveEndMarker(long presentationTimeUs) {
        if (presentationTimeUs <= 0)
            throw new IllegalArgumentException("Timelapse exclusive end must be positive");
        MediaCodec.BufferInfo marker = new MediaCodec.BufferInfo();
        marker.offset = 0;
        marker.size = 0;
        marker.presentationTimeUs = presentationTimeUs;
        marker.flags = MediaCodec.BUFFER_FLAG_END_OF_STREAM;
        return marker;
    }

    static void requireEncodedFrameCount(int expected, int actual) {
        if (expected != actual)
            throw new IllegalStateException(
                    "Timelapse encoder wrote " + actual + " frames; expected " + expected);
    }

    static int outputFrameIndex(TimelapseCaptureSpec spec, long presentationTimeUs) {
        for (int index = 0; index < spec.frameCount(); index++) {
            if (spec.presentationTimeUs(index) == presentationTimeUs) return index;
        }
        return -1;
    }

    static void requireFirstSampleIsKeyFrame(int samplesWritten, int flags) {
        if (samplesWritten == 0 && (flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) == 0)
            throw new IllegalStateException("Timelapse encoder did not start with a sync picture");
    }

    static Path createTemporaryOutput(Path output) throws IOException {
        Path absolute = output.toAbsolutePath();
        if (absolute.getFileName() == null)
            throw new IOException("Timelapse output is not a file path: " + output);
        if (absolute.getParent() == null)
            throw new IOException("Timelapse output has no parent: " + output);
        if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS))
            throw new FileAlreadyExistsException(absolute.toString());
        return SharedMediaOutput.createTemporary(absolute, ".tmp");
    }

    static void publishTemporaryOutput(Path temporary, Path output) throws IOException {
        SharedMediaOutput.publish(temporary, output);
    }

    private static final class MuxState {
        final MediaMuxer muxer;
        final TimelapseCaptureSpec spec;
        final boolean[] samplesSeen;
        int track = -1;
        boolean started;
        boolean eos;
        boolean endWritten;
        int samplesWritten;

        MuxState(MediaMuxer muxer, TimelapseCaptureSpec spec) {
            this.muxer = muxer;
            this.spec = spec;
            this.samplesSeen = new boolean[spec.frameCount()];
        }

        void acceptSample(long presentationTimeUs, int flags) {
            requireFirstSampleIsKeyFrame(samplesWritten, flags);
            int index = outputFrameIndex(spec, presentationTimeUs);
            if (index < 0)
                throw new IllegalStateException(
                        "Timelapse encoder produced unexpected PTS " + presentationTimeUs);
            if (samplesSeen[index])
                throw new IllegalStateException(
                        "Timelapse encoder produced duplicate PTS " + presentationTimeUs);
            samplesSeen[index] = true;
            samplesWritten++;
        }

        void writeExclusiveEnd() {
            if (!started || track < 0)
                throw new IllegalStateException("Timelapse muxer is not ready for end-of-stream");
            if (endWritten)
                throw new IllegalStateException("Timelapse muxer end was already written");
            requireEncodedFrameCount(spec.frameCount(), samplesWritten);
            muxer.writeSampleData(track, ByteBuffer.allocateDirect(0),
                    exclusiveEndMarker(spec.exclusiveEndTimeUs()));
            endWritten = true;
        }
    }
}
