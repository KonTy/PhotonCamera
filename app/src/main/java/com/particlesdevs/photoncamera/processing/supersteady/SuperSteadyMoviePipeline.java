package com.particlesdevs.photoncamera.processing.supersteady;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.processing.ml.FlowNetNcnnProcessor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/** Canonical one-frame-at-a-time Super Steady decode/fuse/encode transaction. */
public final class SuperSteadyMoviePipeline {
    private static final String TAG = "SuperSteadyPipeline";
    private static final long POLL_US = 10_000L;
    private static final long DECODE_TIMEOUT_NS = 30_000_000_000L;

    private SuperSteadyMoviePipeline() {}

    /**
     * Kept source-compatible for callers that only have detached labels and a
     * timing list. Those values cannot admit a physical producer.
     */
    @Deprecated
    public static Path encode(
            Context context,
            Path source,
            Path output,
            SuperSteadyCaptureSpec spec,
            Gyro.SuperSteadyMotionData motion,
            List<SuperSteadyFrameTiming> frameTimings,
            String deviceFingerprint,
            String cameraId,
            String physicalProducerId,
            SuperSteadyMotion.SensorGeometry geometry,
            int orientationHint,
            BooleanSupplier cancelled) throws Exception {
        Objects.requireNonNull(frameTimings, "frameTimings");
        Objects.requireNonNull(deviceFingerprint, "deviceFingerprint");
        Objects.requireNonNull(cameraId, "cameraId");
        Objects.requireNonNull(physicalProducerId, "physicalProducerId");
        throw new SuperSteadyException(
                SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                "Super Steady detached producer labels/timestamps cannot qualify "
                        + "a physical recorder source");
    }

    public static Path encode(
            Context context,
            Path source,
            Path output,
            SuperSteadyCaptureSpec spec,
            Gyro.SuperSteadyMotionData motion,
            CaptureController.SuperSteadyProducerSource producerSource,
            SuperSteadyMotion.SensorGeometry geometry,
            int orientationHint,
            BooleanSupplier cancelled) throws Exception {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(motion, "motion");
        Objects.requireNonNull(producerSource, "producerSource");
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(cancelled, "cancelled");
        List<SuperSteadyFrameTiming> frameTimings =
                producerSource.frameTimings();
        if (!producerSource.ownsRecorderSource(source))
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "Super Steady recorder source does not own this producer evidence");
        if (!Files.isRegularFile(source))
            throw new IOException("Super Steady source video is missing: " + source);
        if (Files.exists(output))
            throw new IOException("Super Steady destination already exists: " + output);
        if (frameTimings.size() < 2)
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "Super Steady requires at least two owned camera frames");
        if (frameTimings.size() > SuperSteadyCaptureSpec.MAX_SOURCE_FRAMES)
            throw new SuperSteadyException(
                    SuperSteadyException.Code.GUARDRAIL,
                    "Super Steady source exceeds the bounded frame count");
        if (motion.overflowed)
            throw new SuperSteadyException(
                    SuperSteadyException.Code.GUARDRAIL,
                    "Super Steady motion evidence exceeded its bounded capture history");
        if (motion.gyroCount < 2 || motion.rotationCount < 1)
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "Super Steady requires gyro and rotation evidence");
        if (!geometry.sensorAxisMapId.equals(motion.sensorAxisMapId))
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "Super Steady sensor axis map changed after capture");
        requireTimingOrder(frameTimings);
        SourceVideo sourceVideo = inspectSourceVideo(source);
        List<Long> videoPresentationTimesUs =
                sourceVideo.presentationTimesUs;
        long nominalFramePeriodNs = Math.max(
                1L,
                Math.round(1_000_000_000.0 / spec.framesPerSecond()));
        long maximumAlignmentSkewUs = Math.max(
                1L, nominalFramePeriodNs / 1000L / 5L);
        SuperSteadyMediaAlignment alignment = SuperSteadyMediaAlignment.find(
                videoPresentationTimesUs,
                frameTimings,
                nominalFramePeriodNs,
                maximumAlignmentSkewUs);
        Log.w(TAG, "Super Steady media alignment video_start="
                + alignment.videoStartIndex()
                + " timing_start=" + alignment.timingStartIndex()
                + " frames=" + alignment.frameCount()
                + " discarded_video="
                + (videoPresentationTimesUs.size()
                - alignment.videoStartIndex()
                - alignment.frameCount())
                + " discarded_timing="
                + (frameTimings.size()
                - alignment.timingStartIndex()
                - alignment.frameCount()));
        ProducerEvidence producerEvidence = alignedProducerEvidence(
                source,
                sourceVideo,
                producerSource,
                alignment,
                videoPresentationTimesUs,
                frameTimings,
                motion.timestampDomain,
                spec.sourceSize());
        SuperSteadyCapability.ProducerProof proof =
                SuperSteadyCapability.ProducerProof.physical(producerEvidence);
        String verificationRecordId =
                producerEvidence.verificationRecordId();
        SuperSteadyCapability capability =
                spec.capability(proof, verificationRecordId);
        SuperSteadyOutputPlan plan = spec.plan(
                UUID.randomUUID().toString(), output.getFileName().toString(), capability);
        SuperSteadyFileOutputStore outputStore =
                new SuperSteadyFileOutputStore(
                        source,
                        output,
                        context.getCacheDir().toPath().resolve("super-steady"),
                        orientationHint,
                        true);
        SuperSteadyCancellationToken cancellationToken =
                new SuperSteadyCancellationToken(cancelled);
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyGuardrails.runningDefaults(),
                geometry,
                outputStore);
        session.start(cancellationToken);
        SuperSteadySurfaceGraph graph = outputStore.graph();
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec decoder = null;
        boolean committed = false;
        IOException closeFailure = null;
        try {
            extractor.setDataSource(source.toAbsolutePath().toString());
            int track = selectVideoTrack(extractor);
            if (track < 0)
                throw new IOException("Super Steady source contains no video track");
            extractor.selectTrack(track);
            MediaFormat sourceFormat = extractor.getTrackFormat(track);
            String mime = sourceFormat.getString(MediaFormat.KEY_MIME);
            int width = sourceFormat.getInteger(MediaFormat.KEY_WIDTH);
            int height = sourceFormat.getInteger(MediaFormat.KEY_HEIGHT);
            if (width != spec.sourceSize().width || height != spec.sourceSize().height)
                throw new IOException(
                        "Super Steady source dimensions changed: " + width + "x" + height);
            if (mime == null || !mime.startsWith("video/"))
                throw new IOException("Super Steady source video MIME is unavailable");
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(sourceFormat, graph.decoderSurface(), null, 0);
            decoder.start();
            decodeFrames(
                    context, extractor, decoder, graph, session, spec, motion,
                    frameTimings, videoPresentationTimesUs, alignment,
                    cancellationToken, cancelled);
            if (cancelled.getAsBoolean()) {
                cancellationToken.cancel();
                throw new CancellationException("Super Steady rendering cancelled");
            }
            session.finish(cancellationToken);
            committed = true;
            if (cancelled.getAsBoolean()) {
                committed = false;
                throw new CancellationException(
                        "Super Steady cancelled after output commit");
            }
            return output;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            cancellationToken.cancel();
            throw new IOException("Super Steady decode wait was interrupted", error);
        } catch (CancellationException error) {
            cancellationToken.cancel();
            throw error;
        } finally {
            extractor.release();
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (RuntimeException error) {
                    Log.w(TAG, "Super Steady decoder stop failed", error);
                }
                try {
                    decoder.release();
                } catch (RuntimeException error) {
                    Log.w(TAG, "Super Steady decoder release failed", error);
                }
            }
            if (!committed) {
                cancellationToken.cancel();
                if (session.isCommitted()) {
                    try {
                        cleanupCommittedOutput(output);
                    } catch (IOException error) {
                        closeFailure = error;
                    }
                }
                try {
                    session.cancel();
                } catch (IOException error) {
                    closeFailure = error;
                }
            }
            try {
                session.close();
            } catch (IOException error) {
                if (closeFailure == null) closeFailure = error;
                else closeFailure.addSuppressed(error);
            }
            if (closeFailure != null) {
                if (committed) Log.w(TAG, "Committed Super Steady output had cleanup failure", closeFailure);
                else Log.w(TAG, "Super Steady provisional output cleanup failed", closeFailure);
            }
        }
    }

    private static void cleanupCommittedOutput(Path output) throws IOException {
        Files.deleteIfExists(output);
        Files.deleteIfExists(output.resolveSibling(
                output.getFileName().toString() + ".super-steady.json"));
    }

    private static void decodeFrames(
            Context context,
            MediaExtractor extractor,
            MediaCodec decoder,
            SuperSteadySurfaceGraph graph,
            SuperSteadyRealtimeSession session,
            SuperSteadyCaptureSpec spec,
            Gyro.SuperSteadyMotionData motion,
            List<SuperSteadyFrameTiming> timings,
            List<Long> videoPresentationTimesUs,
            SuperSteadyMediaAlignment alignment,
            SuperSteadyCancellationToken cancellationToken,
            BooleanSupplier cancelled) throws InterruptedException, IOException {
        FlowNetNcnnProcessor flowNet = FlowNetNcnnProcessor.start(context);
        if (!flowNet.waitReady(30_000L))
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "Super Steady optical-flow model is unavailable");
        SensorCursor sensors = new SensorCursor(motion);
        FloatBuffer previousAnalysis = null;
        boolean inputEnded = false;
        boolean outputEnded = false;
        int decodedFrames = 0;
        int processedFrames = 0;
        long lastDecodedPtsUs = -1L;
        long firstDecodedPtsUs =
                videoPresentationTimesUs.get(alignment.videoStartIndex());
        long firstSensorTimestampNs = timings
                .get(alignment.timingStartIndex()).sensorTimestampNs();
        long deadline = System.nanoTime() + DECODE_TIMEOUT_NS;
        long lastRuntimeSampleNs = Long.MIN_VALUE;
        SuperSteadyGuardrails.RuntimeState renderRuntimeState = null;
        while (!outputEnded) {
            if (cancelled.getAsBoolean()) {
                cancellationToken.cancel();
                throw new CancellationException("Super Steady rendering cancelled");
            }
            if (!inputEnded) {
                int inputIndex = decoder.dequeueInputBuffer(POLL_US);
                if (inputIndex >= 0) {
                    ByteBuffer input = decoder.getInputBuffer(inputIndex);
                    if (input == null)
                        throw new IOException("Super Steady decoder input buffer is unavailable");
                    int size = extractor.readSampleData(input, 0);
                    if (size < 0) {
                        decoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputEnded = true;
                    } else {
                        long sampleUs = extractor.getSampleTime();
                        decoder.queueInputBuffer(
                                inputIndex, 0, size, sampleUs, extractor.getSampleFlags());
                        extractor.advance();
                    }
                }
            }
            MediaCodec.BufferInfo outputInfo = new MediaCodec.BufferInfo();
            int outputIndex = decoder.dequeueOutputBuffer(outputInfo, POLL_US);
            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (System.nanoTime() >= deadline)
                    throw new IOException("Super Steady source decode timed out");
                continue;
            }
            deadline = System.nanoTime() + DECODE_TIMEOUT_NS;
            if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue;
            if (outputIndex < 0) continue;
            if ((outputInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                decoder.releaseOutputBuffer(outputIndex, false);
                outputEnded = true;
                continue;
            }
            if (outputInfo.presentationTimeUs <= lastDecodedPtsUs)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "Super Steady decoded presentation timestamps are not strictly increasing");
            lastDecodedPtsUs = outputInfo.presentationTimeUs;
            if (decodedFrames >= videoPresentationTimesUs.size()
                    || outputInfo.presentationTimeUs
                    != videoPresentationTimesUs.get(decodedFrames)) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "MediaCodec output PTS does not match extractor presentation order");
            }
            int alignedFrameIndex =
                    decodedFrames - alignment.videoStartIndex();
            if (alignedFrameIndex < 0
                    || alignedFrameIndex >= alignment.frameCount()) {
                decoder.releaseOutputBuffer(outputIndex, false);
                decodedFrames++;
                continue;
            }
            graph.expectFrame();
            decoder.releaseOutputBuffer(outputIndex, true);
            graph.awaitFrame();
            int timingIndex =
                    alignment.timingStartIndex() + alignedFrameIndex;
            SuperSteadyFrameTiming timing = timings.get(timingIndex);
            if (timing.sequenceNumber() != timingIndex)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "Super Steady physical source sequence is not exact");
            long decodedDeltaUs = outputInfo.presentationTimeUs - firstDecodedPtsUs;
            long sensorDeltaUs =
                    (timing.sensorTimestampNs() - firstSensorTimestampNs) / 1000L;
            long maxSkewUs = Math.max(1L,
                    1_000_000L / spec.framesPerSecond() / 5L);
            if (Math.abs(decodedDeltaUs - sensorDeltaUs) > maxSkewUs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "decoded media frame and CaptureResult sensor frame do not name "
                                + "the same source sequence");
            }
            if (!timing.hasReadoutEvidence())
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "Super Steady frame has no rolling-shutter readout evidence");
            FloatBuffer currentAnalysis = graph.analysisFrame();
            SuperSteadyMotion.OpticalFlow opticalFlow = null;
            if (previousAnalysis != null) {
                FlowNetNcnnProcessor.FlowResult dense =
                        flowNet.runInference(
                                previousAnalysis, currentAnalysis,
                                SuperSteadyCaptureSpec.ANALYSIS_WIDTH,
                                SuperSteadyCaptureSpec.ANALYSIS_HEIGHT);
                if (dense == null)
                    throw new SuperSteadyException(
                            SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                            "Super Steady optical-flow inference failed");
                opticalFlow = SuperSteadyFlowAdapter.fromFlowNet(
                        dense,
                        motion.timestampDomain,
                        alignedFrameIndex,
                        alignedFrameIndex - 1L,
                        timing.sensorTimestampNs(),
                        timings.get(timingIndex - 1).sensorTimestampNs());
            }
            SuperSteadyMotion.RotationSample rotation =
                    sensors.rotationAt(timing.sensorTimestampNs());
            sensors.addGyroThrough(timing.sensorTimestampNs(), session, cancellationToken);
            long now = System.nanoTime();
            if (renderRuntimeState == null
                    || now - lastRuntimeSampleNs >= 1_000_000_000L) {
                renderRuntimeState = SuperSteadyRuntimeState.sample(context);
                lastRuntimeSampleNs = now;
            }
            SuperSteadyMotion.Frame frame = new SuperSteadyMotion.Frame(
                    alignedFrameIndex,
                    motion.timestampDomain,
                    SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                    timing.sensorTimestampNs(),
                    timing.rollingShutterSkewNs(),
                    rotation,
                    opticalFlow,
                    new SuperSteadyFramePayload(
                            graph,
                            renderRuntimeState,
                            timing.captureRuntimeState(),
                            outputInfo.presentationTimeUs,
                            timing.cameraFrameNumber()));
            session.processFrame(
                    frame,
                    renderRuntimeState,
                    cancellationToken);
            previousAnalysis = currentAnalysis;
            processedFrames++;
            decodedFrames++;
        }
        if (processedFrames != alignment.frameCount()
                || decodedFrames != videoPresentationTimesUs.size())
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "Super Steady decoded " + processedFrames
                            + " owned frames from " + decodedFrames
                            + " source presentations; expected "
                            + alignment.frameCount() + " owned frames from "
                            + videoPresentationTimesUs.size() + " presentations");
    }

    private static SourceVideo inspectSourceVideo(Path source)
            throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(source.toAbsolutePath().toString());
            int track = selectVideoTrack(extractor);
            if (track < 0)
                throw new IOException("Super Steady source contains no video track");
            extractor.selectTrack(track);
            MediaFormat format = extractor.getTrackFormat(track);
            String mime = format.getString(MediaFormat.KEY_MIME);
            if (mime == null || !mime.startsWith("video/"))
                throw new IOException("Super Steady source video MIME is unavailable");
            SuperSteadyCapability.Size observedSize =
                    new SuperSteadyCapability.Size(
                            format.getInteger(MediaFormat.KEY_WIDTH),
                            format.getInteger(MediaFormat.KEY_HEIGHT));
            List<Long> presentationTimesUs = new ArrayList<>();
            while (true) {
                long timestampUs = extractor.getSampleTime();
                if (timestampUs < 0) break;
                presentationTimesUs.add(timestampUs);
                extractor.advance();
            }
            return new SourceVideo(
                    observedSize, List.copyOf(presentationTimesUs));
        } finally {
            extractor.release();
        }
    }

    private static ProducerEvidence alignedProducerEvidence(
            Path source,
            SourceVideo sourceVideo,
            CaptureController.SuperSteadyProducerSource producerSource,
            SuperSteadyMediaAlignment alignment,
            List<Long> videoPresentationTimesUs,
            List<SuperSteadyFrameTiming> frameTimings,
            String timestampDomain,
            SuperSteadyCapability.Size expectedSourceSize) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sourceVideo, "sourceVideo");
        Objects.requireNonNull(producerSource, "producerSource");
        Objects.requireNonNull(alignment, "alignment");
        Objects.requireNonNull(expectedSourceSize, "expectedSourceSize");
        if (!producerSource.ownsRecorderSource(source)
                || producerSource.frameTimings() != frameTimings
                || !alignment.matchesInputs(
                        videoPresentationTimesUs, frameTimings)
                || producerSource.sourceWidth()
                != sourceVideo.observedSize.width
                || producerSource.sourceHeight()
                != sourceVideo.observedSize.height
                || !expectedSourceSize.equals(sourceVideo.observedSize)
                || !producerSource.timestampDomain().equals(timestampDomain)) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "Super Steady source, route, dimensions and Camera2 timing "
                            + "do not form one owned recorder alignment");
        }
        int lastAlignedTiming =
                alignment.timingStartIndex() + alignment.frameCount() - 1;
        String recordId = verificationRecord(
                producerSource.deviceFingerprint(),
                producerSource.cameraId(),
                producerSource.physicalProducerId(),
                frameTimings.get(alignment.timingStartIndex())
                        .sensorTimestampNs(),
                frameTimings.get(lastAlignedTiming).sensorTimestampNs());
        return new ProducerEvidence(
                producerSource.deviceFingerprint(),
                producerSource.cameraId(),
                producerSource.physicalProducerId(),
                sourceVideo.observedSize,
                recordId,
                producerSource.timestampDomain());
    }

    /** Created only after the owned recorder source aligns to CaptureResult timing. */
    static final class ProducerEvidence {
        private final String deviceFingerprint;
        private final String cameraId;
        private final String physicalProducerId;
        private final SuperSteadyCapability.Size observedProducedSize;
        private final String verificationRecordId;
        private final String timestampDomain;

        private ProducerEvidence(
                String deviceFingerprint,
                String cameraId,
                String physicalProducerId,
                SuperSteadyCapability.Size observedProducedSize,
                String verificationRecordId,
                String timestampDomain) {
            this.deviceFingerprint = deviceFingerprint;
            this.cameraId = cameraId;
            this.physicalProducerId = physicalProducerId;
            this.observedProducedSize = observedProducedSize;
            this.verificationRecordId = verificationRecordId;
            this.timestampDomain = timestampDomain;
        }

        boolean matches(SuperSteadyCapability.Size advertisedSourceSize) {
            return observedProducedSize.equals(advertisedSourceSize);
        }

        String deviceFingerprint() {
            return deviceFingerprint;
        }

        String cameraId() {
            return cameraId;
        }

        String physicalProducerId() {
            return physicalProducerId;
        }

        SuperSteadyCapability.Size observedProducedSize() {
            return observedProducedSize;
        }

        String verificationRecordId() {
            return verificationRecordId;
        }

        String timestampDomain() {
            return timestampDomain;
        }
    }

    private static final class SourceVideo {
        private final SuperSteadyCapability.Size observedSize;
        private final List<Long> presentationTimesUs;

        private SourceVideo(
                SuperSteadyCapability.Size observedSize,
                List<Long> presentationTimesUs) {
            this.observedSize = observedSize;
            this.presentationTimesUs = presentationTimesUs;
        }
    }

    private static void requireTimingOrder(List<SuperSteadyFrameTiming> timings) {
        long previous = -1L;
        long previousCameraFrame = -1L;
        long expectedSequence = 0L;
        for (SuperSteadyFrameTiming timing : timings) {
            if (timing == null
                    || timing.sequenceNumber() != expectedSequence++
                    || timing.sensorTimestampNs() <= previous
                    || (previousCameraFrame >= 0
                    && timing.cameraFrameNumber() != previousCameraFrame + 1L))
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "Super Steady CaptureResult sequence/timestamps are not exact");
            previous = timing.sensorTimestampNs();
            previousCameraFrame = timing.cameraFrameNumber();
        }
    }

    private static String verificationRecord(
            String deviceFingerprint,
            String cameraId,
            String physicalProducerId,
            long firstTimestampNs,
            long lastTimestampNs) {
        String value = deviceFingerprint + "|" + cameraId + "|" + physicalProducerId
                + "|" + firstTimestampNs + "|" + lastTimestampNs;
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new AssertionError("SHA-256 is required", error);
        }
    }

    private static int selectVideoTrack(MediaExtractor extractor) {
        for (int index = 0; index < extractor.getTrackCount(); index++) {
            String mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("video/")) return index;
        }
        return -1;
    }

    private static final class SensorCursor {
        private final Gyro.SuperSteadyMotionData motion;
        private int gyroIndex;
        private int rotationIndex;

        SensorCursor(Gyro.SuperSteadyMotionData motion) {
            this.motion = motion;
        }

        void addGyroThrough(
                long frameTimestampNs,
                SuperSteadyRealtimeSession session,
                SuperSteadyCancellationToken cancellationToken) {
            while (gyroIndex < motion.gyroCount
                    && motion.gyroTimestampsNs[gyroIndex] < frameTimestampNs) {
                if (gyroIndex > 0
                        && motion.gyroTimestampsNs[gyroIndex]
                        <= motion.gyroTimestampsNs[gyroIndex - 1]) {
                    throw new SuperSteadyException(
                            SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                            "Super Steady gyro timestamps are not strictly increasing");
                }
                addGyro(session, cancellationToken);
            }
            if (gyroIndex < motion.gyroCount) addGyro(session, cancellationToken);
            if (gyroIndex == 0 || motion.gyroTimestampsNs[gyroIndex - 1] < frameTimestampNs)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "Super Steady gyro evidence does not reach the camera frame");
        }

        SuperSteadyMotion.RotationSample rotationAt(long frameTimestampNs) {
            while (rotationIndex + 1 < motion.rotationCount
                    && Math.abs(
                    motion.rotationTimestampsNs[rotationIndex + 1] - frameTimestampNs)
                    <= Math.abs(
                    motion.rotationTimestampsNs[rotationIndex] - frameTimestampNs)) {
                rotationIndex++;
            }
            if (rotationIndex >= motion.rotationCount)
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "Super Steady rotation-vector evidence is unavailable");
            return new SuperSteadyMotion.RotationSample(
                    motion.rotationTimestampsNs[rotationIndex],
                    motion.timestampDomain,
                    motion.yawRad[rotationIndex],
                    motion.pitchRad[rotationIndex],
                    motion.rollRad[rotationIndex],
                    motion.sensorAxisMapId);
        }

        private void addGyro(
                SuperSteadyRealtimeSession session,
                SuperSteadyCancellationToken cancellationToken) {
            session.addGyroSample(
                    new SuperSteadyMotion.GyroSample(
                            motion.gyroTimestampsNs[gyroIndex],
                            motion.timestampDomain,
                            motion.sensorAxisMapId,
                            motion.gyroX[gyroIndex],
                            motion.gyroY[gyroIndex],
                            motion.gyroZ[gyroIndex]),
                    cancellationToken);
            gyroIndex++;
        }
    }
}
