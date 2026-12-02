package com.particlesdevs.photoncamera.processing.supersteady;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.view.Surface;

import com.google.gson.stream.JsonWriter;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Objects;
import java.util.concurrent.CancellationException;

final class SuperSteadyVideoWriter implements SuperSteadyEncoderAdapter.Encoder {
    private static final long CODEC_POLL_US = 10_000L;
    private static final long DRAIN_TIMEOUT_NS = 30_000_000_000L;
    private final SuperSteadyOutputPlan plan;
    private final Path source;
    private final Path temporary;
    private final Path manifestTemporary;
    private final int orientationHint;
    private MediaFormat audioFormat;
    private MediaCodec encoder;
    private Surface encoderInput;
    private SuperSteadySurfaceGraph graph;
    private MediaMuxer muxer;
    private JsonWriter manifest;
    private BufferedWriter manifestWriter;
    private final ArrayDeque<Long> expectedPresentationTimesUs = new ArrayDeque<>();
    private boolean closed;
    private boolean aborted;
    private boolean finished;
    private boolean eos;
    private boolean muxerStarted;
    private boolean muxerReleased;
    private boolean manifestClosed;
    private int videoTrack = -1;
    private int audioTrack = -1;
    private long framesWritten;
    private long encodedFrames;
    private long lastVideoPresentationUs = -1L;
    private long firstSourceVideoPresentationUs = Long.MIN_VALUE;
    private String actualMime;
    private int actualWidth;
    private int actualHeight;
    private int actualFrameRate;

    SuperSteadyVideoWriter(
            SuperSteadyOutputPlan plan,
            SuperSteadyFileReservation.Target target) throws IOException {
        this.plan = Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(target, "target");
        this.source = target.source;
        this.temporary = target.temporary;
        this.manifestTemporary = target.manifestTemporary;
        this.orientationHint = target.orientationHint;
        try {
            audioFormat = findAudioFormat(source);
            manifestWriter = Files.newBufferedWriter(
                    manifestTemporary,
                    java.nio.charset.StandardCharsets.UTF_8,
                    StandardOpenOption.TRUNCATE_EXISTING);
            manifest = new JsonWriter(manifestWriter);
            beginManifest();
            MediaFormat videoFormat = MediaFormat.createVideoFormat(
                    plan.capability().codec().mimeType(),
                    plan.capability().outputSize().width,
                    plan.capability().outputSize().height);
            videoFormat.setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            videoFormat.setInteger(MediaFormat.KEY_BIT_RATE, plan.bitrateBps());
            videoFormat.setInteger(MediaFormat.KEY_FRAME_RATE, plan.outputFramesPerSecond());
            videoFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            videoFormat.setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0);
            if (plan.capability().codec() == SuperSteadyCapability.Codec.HEVC) {
                videoFormat.setInteger(
                        MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
            }
            encoder = MediaCodec.createEncoderByType(plan.capability().codec().mimeType());
            encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoderInput = encoder.createInputSurface();
            encoder.start();
            graph = SuperSteadySurfaceGraph.create(
                    encoderInput,
                    plan.capability().sourceSize().width,
                    plan.capability().sourceSize().height,
                    plan.capability().outputSize().width,
                    plan.capability().outputSize().height,
                    SuperSteadyCaptureSpec.ANALYSIS_WIDTH,
                    SuperSteadyCaptureSpec.ANALYSIS_HEIGHT);
            muxer = new MediaMuxer(
                    temporary.toString(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            muxer.setOrientationHint(orientationHint);
        } catch (IOException error) {
            try {
                close();
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        } catch (RuntimeException error) {
            try {
                close();
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady encoder resources could not be opened",
                    error);
        }
    }

    SuperSteadySurfaceGraph graph() {
        return graph;
    }

    @Override
    public void writeFrame(
            Object sourcePayload,
            SuperSteadyFrameTransform transform,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        requireOpen();
        if (!(sourcePayload instanceof SuperSteadyFramePayload payload)
                || payload.graph != graph)
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady writer received a different decoded-frame owner");
        cancellationToken.throwIfCancelled();
        if (firstSourceVideoPresentationUs == Long.MIN_VALUE)
            firstSourceVideoPresentationUs = payload.decodedPresentationUs;
        try {
            graph.renderOutput(transform);
            framesWritten++;
            expectedPresentationTimesUs.addLast(
                    transform.outputTimestampNs() / 1000L);
            if (expectedPresentationTimesUs.size() > 32)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "Super Steady encoder latency exceeded the bounded input queue");
            appendManifestFrame(
                    transform,
                    payload.captureRuntimeState,
                    payload.renderRuntimeState,
                    payload.decodedPresentationUs,
                    payload.cameraFrameNumber);
            drain(false, cancellationToken);
        } catch (CancellationException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady video frame encoding failed",
                    error);
        }
    }

    @Override
    public void finish(
            SuperSteadyExport.Provenance provenance,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        requireOpen();
        Objects.requireNonNull(provenance, "provenance");
        SuperSteadyExport.requireMatchingSavedIdentity(plan, provenance.savedPlan());
        cancellationToken.throwIfCancelled();
        if (framesWritten != provenance.frameCount())
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady writer frame count differs from export provenance");
        try {
            encoder.signalEndOfInputStream();
            drain(true, cancellationToken);
            if (!eos || encodedFrames != framesWritten)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "Super Steady encoder did not publish every admitted frame");
            copyAudio(provenance, cancellationToken);
            cancellationToken.throwIfCancelled();
            muxer.stop();
            muxer.release();
            muxerStarted = false;
            muxerReleased = true;
            cancellationToken.throwIfCancelled();
            finishManifest(provenance);
            cancellationToken.throwIfCancelled();
            finished = true;
        } catch (CancellationException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady encoder finish failed",
                    error);
        }
    }

    @Override
    public void abort() throws IOException {
        aborted = true;
    }

    @Override public void close() throws IOException {
        if (closed) return;
        IOException failure = null;
        closed = true;
        if (manifest != null && !manifestClosed) {
            try {
                if (finished) manifest.close();
                else manifestWriter.close();
                manifestClosed = true;
            } catch (IOException error) {
                failure = error;
            }
        }
        if (graph != null) {
            try {
                graph.close();
            } catch (RuntimeException error) {
                IOException release =
                        new IOException("Super Steady EGL graph release failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
        }
        if (encoderInput != null) {
            try {
                encoderInput.release();
            } catch (RuntimeException error) {
                IOException release = new IOException("Super Steady encoder surface release failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
        }
        if (encoder != null) {
            try {
                encoder.stop();
            } catch (RuntimeException error) {
                IOException release = new IOException("Super Steady encoder stop failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
        }
        if (encoder != null) {
            try {
                encoder.release();
            } catch (RuntimeException error) {
                IOException release = new IOException("Super Steady encoder release failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
        }
        if (muxer != null && muxerStarted) {
            try {
                muxer.stop();
            } catch (RuntimeException error) {
                IOException release = new IOException("Super Steady muxer stop failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
            muxerStarted = false;
        }
        if (muxer != null && !muxerReleased) {
            try {
                muxer.release();
                muxerReleased = true;
            } catch (RuntimeException error) {
                IOException release = new IOException("Super Steady muxer release failed", error);
                if (failure == null) failure = release;
                else failure.addSuppressed(release);
            }
        }
        if (failure != null) throw failure;
    }

    private void drain(
            boolean endOfInput,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long deadline = System.nanoTime() + DRAIN_TIMEOUT_NS;
        while (true) {
            cancellationToken.throwIfCancelled();
            int index = encoder.dequeueOutputBuffer(info, endOfInput ? CODEC_POLL_US : 0L);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfInput) return;
                if (System.nanoTime() >= deadline)
                    throw new IOException("Super Steady encoder drain timed out");
                continue;
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (videoTrack >= 0)
                    throw new IOException("Super Steady encoder changed output format twice");
                MediaFormat actual = encoder.getOutputFormat();
                requireActualVideoFormat(actual);
                videoTrack = muxer.addTrack(actual);
                if (audioFormat != null) audioTrack = muxer.addTrack(audioFormat);
                muxer.start();
                muxerStarted = true;
                continue;
            }
            if (index < 0) continue;
            if (containsEncodedSample(info)) {
                if (!muxerStarted || videoTrack < 0)
                    throw new IOException("Super Steady encoded video before muxer start");
                if (encodedFrames == 0
                        && (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) == 0)
                    throw new IOException("Super Steady output did not begin with a key frame");
                if (info.presentationTimeUs < 0
                        || info.presentationTimeUs <= lastVideoPresentationUs)
                    throw new IOException("Super Steady output timestamps are not strictly increasing");
                Long expected = expectedPresentationTimesUs.pollFirst();
                if (expected == null || expected != info.presentationTimeUs)
                    throw new IOException(
                            "Super Steady encoder changed an admitted presentation timestamp");
                ByteBuffer encoded = encoder.getOutputBuffer(index);
                if (encoded == null || info.size <= 0)
                    throw new IOException("Super Steady encoded buffer is unavailable");
                encoded.position(info.offset).limit(info.offset + info.size);
                muxer.writeSampleData(videoTrack, encoded, info);
                encodedFrames++;
                lastVideoPresentationUs = info.presentationTimeUs;
            }
            encoder.releaseOutputBuffer(index, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                eos = true;
                if (!expectedPresentationTimesUs.isEmpty())
                    throw new IOException("Super Steady encoder omitted admitted frames");
                return;
            }

        }
    }

    static boolean containsEncodedSample(MediaCodec.BufferInfo info) {
        return info.size > 0
                && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0;
    }

    private void requireActualVideoFormat(MediaFormat actual) throws IOException {
        String mime = actual.getString(MediaFormat.KEY_MIME);
        int width = actual.getInteger(MediaFormat.KEY_WIDTH);
        int height = actual.getInteger(MediaFormat.KEY_HEIGHT);
        if (!plan.capability().codec().mimeType().equals(mime)
                || width != plan.capability().outputSize().width
                || height != plan.capability().outputSize().height) {
            throw new IOException(
                    "Super Steady encoder actual format " + mime + " " + width + "x"
                            + height + " differs from the admitted plan");
        }
        if (actual.containsKey(MediaFormat.KEY_FRAME_RATE)
                && actual.getInteger(MediaFormat.KEY_FRAME_RATE)
                != plan.outputFramesPerSecond()) {
            throw new IOException("Super Steady encoder actual frame rate differs from plan");
        }
        actualMime = mime;
        actualWidth = width;
        actualHeight = height;
        actualFrameRate = actual.containsKey(MediaFormat.KEY_FRAME_RATE)
                ? actual.getInteger(MediaFormat.KEY_FRAME_RATE) : -1;
    }

    private void copyAudio(
            SuperSteadyExport.Provenance provenance,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        if (audioTrack < 0) return;
        MediaExtractor extractor = new MediaExtractor();
        int track = -1;
        try {
            extractor.setDataSource(source.toAbsolutePath().toString());
            track = selectAudioTrack(extractor);
            if (track < 0)
                throw new IOException("Super Steady source audio disappeared before mux");
            extractor.selectTrack(track);
            ByteBuffer buffer = ByteBuffer.allocateDirect(1024 * 1024);
            long maximumUs = firstSourceVideoPresentationUs + Math.max(
                    provenance.lastOutputTimestampNs() / 1000L
                            + 1_000_000L / plan.outputFramesPerSecond(),
                    0L);
            while (true) {
                cancellationToken.throwIfCancelled();
                buffer.clear();
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                long timestampUs = extractor.getSampleTime();
                if (timestampUs > maximumUs) break;
                long adjustedTimestampUs =
                        timestampUs - firstSourceVideoPresentationUs;
                if (adjustedTimestampUs < 0) {
                    extractor.advance();
                    continue;
                }
                MediaCodec.BufferInfo sample = new MediaCodec.BufferInfo();
                sample.offset = 0;
                sample.size = size;
                sample.presentationTimeUs = adjustedTimestampUs;
                sample.flags = extractor.getSampleFlags();
                muxer.writeSampleData(audioTrack, buffer, sample);
                extractor.advance();
            }
        } finally {
            if (track >= 0) extractor.unselectTrack(track);
            extractor.release();
        }
    }

    private void beginManifest() throws IOException {
        manifest.beginObject();
        manifest.name("schema").value(1);
        manifest.name("mode").value("SUPER_STEADY_HIKE_RUN");
        manifest.name("physical8kClaim").value(false);
        manifest.name("orientationHint").value(orientationHint);
        manifest.name("savedPlan").beginObject();
        manifest.name("identity").value(plan.saved().identity());
        manifest.name("canonicalForm").value(plan.saved().canonicalForm());
        manifest.endObject();
        manifest.name("frames").beginArray();
    }

    private void appendManifestFrame(
            SuperSteadyFrameTransform transform,
            SuperSteadyGuardrails.RuntimeState captureRuntimeState,
            SuperSteadyGuardrails.RuntimeState renderRuntimeState,
            long decodedPresentationUs,
            long cameraFrameNumber) throws IOException {
        SuperSteadyFrameTransform.Crop crop = transform.crop();
        SuperSteadyFrameTransform.Evidence evidence = transform.evidence();
        manifest.beginObject();
        manifest.name("sourceSequence").value(transform.sourceSequenceNumber());
        manifest.name("cameraFrameNumber").value(cameraFrameNumber);
        manifest.name("sourceTimestampDomain").value(transform.sourceTimestampDomain());
        manifest.name("sourceTimestampOrigin").value(transform.sourceTimestampOrigin().name());
        manifest.name("sourceReadoutDurationNs")
                .value(transform.sourceReadoutDurationNs());
        manifest.name("decodedPresentationUs").value(decodedPresentationUs);
        manifest.name("sourceTimestampNs").value(transform.sourceTimestampNs());
        manifest.name("outputTimestampNs").value(transform.outputTimestampNs());
        manifest.name("presentationDurationNs").value(transform.presentationDurationNs());
        manifest.name("crop").beginObject();
        manifest.name("left").value(crop.left);
        manifest.name("top").value(crop.top);
        manifest.name("width").value(crop.width);
        manifest.name("height").value(crop.height);
        manifest.name("widthCropFraction").value(crop.widthCropFraction);
        manifest.name("heightCropFraction").value(crop.heightCropFraction);
        manifest.endObject();
        manifest.name("translationX").value(transform.centerTranslationX());
        manifest.name("translationY").value(transform.centerTranslationY());
        manifest.name("horizonCorrectionRad").value(transform.horizonCorrectionRad());
        manifest.name("rollCorrectionRad").value(transform.rollCorrectionRad());
        manifest.name("topTranslationX").value(transform.topTranslationX());
        manifest.name("topTranslationY").value(transform.topTranslationY());
        manifest.name("bottomTranslationX").value(transform.bottomTranslationX());
        manifest.name("bottomTranslationY").value(transform.bottomTranslationY());
        manifest.name("minimumCornerMarginPixels").value(transform.minimumCornerMarginPixels());
        manifest.name("evidence").beginObject();
        manifest.name("kind").value(evidence.kind.name());
        manifest.name("gyroWeight").value(evidence.gyroWeight);
        manifest.name("opticalFlowWeight").value(evidence.opticalFlowWeight);
        manifest.name("opticalFlowConfidence").value(evidence.opticalFlowConfidence);
        manifest.name("opticalFlowInlierRatio").value(evidence.opticalFlowInlierRatio);
        manifest.endObject();
        appendRuntime("captureRuntime", captureRuntimeState);
        appendRuntime("renderRuntime", renderRuntimeState);
        manifest.endObject();
    }

    private void appendRuntime(
            String name, SuperSteadyGuardrails.RuntimeState runtimeState)
            throws IOException {
        manifest.name(name).beginObject();
        manifest.name("thermalLevel").value(runtimeState.thermalLevel);
        manifest.name("batteryPercent").value(runtimeState.batteryPercent);
        manifest.name("charging").value(runtimeState.charging);
        manifest.name("powerSaver").value(runtimeState.powerSaverActive);
        manifest.name("framesInFlight").value(runtimeState.framesInFlight);
        manifest.endObject();
    }

    private void finishManifest(SuperSteadyExport.Provenance provenance) throws IOException {
        manifest.endArray();
        manifest.name("provenance").beginObject();
        manifest.name("actualEncoder").beginObject();
        manifest.name("mime").value(actualMime);
        manifest.name("width").value(actualWidth);
        manifest.name("height").value(actualHeight);
        manifest.name("reportedFrameRate").value(actualFrameRate);
        manifest.endObject();
        manifest.name("deviceFingerprint").value(provenance.sourceDeviceFingerprint());
        manifest.name("cameraId").value(provenance.sourceCameraId());
        manifest.name("physicalProducerId").value(provenance.physicalProducerId());
        manifest.name("producerVerificationRecordId")
                .value(provenance.producerVerificationRecordId());
        manifest.name("physicalSource").value(provenance.physicalSourceSize().toString());
        manifest.name("output").value(provenance.outputSize().toString());
        manifest.name("frameCount").value(provenance.frameCount());
        manifest.name("stabilizedFrameCount").value(provenance.stabilizedFrameCount());
        manifest.name("firstSourceTimestampNs").value(provenance.firstSourceTimestampNs());
        manifest.name("lastSourceTimestampNs").value(provenance.lastSourceTimestampNs());
        manifest.name("lastOutputTimestampNs").value(provenance.lastOutputTimestampNs());
        manifest.name("maximumWidthCropFraction")
                .value(provenance.maximumWidthCropFraction());
        manifest.name("maximumHeightCropFraction")
                .value(provenance.maximumHeightCropFraction());
        manifest.name("playbackRate").value(provenance.playbackRate());
        manifest.endObject();
        manifest.endObject();
        manifest.flush();
        manifest.close();
        manifestClosed = true;
    }

    private void requireOpen() throws IOException {
        if (closed || aborted || finished || eos)
            throw new IOException("Super Steady output writer is no longer writable");
    }

    private static MediaFormat findAudioFormat(Path source) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.toAbsolutePath().toString());
            int index = selectAudioTrack(extractor);
            return index >= 0 ? extractor.getTrackFormat(index) : null;
        } finally {
            extractor.release();
        }
    }

    private static int selectAudioTrack(MediaExtractor extractor) {
        for (int index = 0; index < extractor.getTrackCount(); index++) {
            String mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) return index;
        }
        return -1;
    }
}
