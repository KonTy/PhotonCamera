package com.particlesdevs.photoncamera.processing.processor;

import android.annotation.SuppressLint;
import android.graphics.ImageFormat;
import android.graphics.Point;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.media.Image;
import android.os.ParcelFileDescriptor;
import android.os.StatFs;

import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.processing.DngCreator;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.encoder.RawApvEncoder;
import com.particlesdevs.photoncamera.processing.encoder.RawVideoColorTransform;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.util.Allocator;
import com.particlesdevs.photoncamera.util.FlacAudioRecorder;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.util.McrawWriter;
import com.particlesdevs.photoncamera.util.SimpleStorageHelper;
import com.particlesdevs.photoncamera.processing.render.Parameters;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class RawVideoProcessor extends ProcessorBase {
    public static final int APV_MAX_PENDING_IMAGES = 2;
    private static final String TAG = "RawVideoProcessor";
    public static int videoCounter = 1;

    private FlacAudioRecorder rawAudioRecorder;
    private boolean recordingPrepared;
    private boolean gyroStarted;
    private final AtomicReference<RuntimeException> finalizationFailure = new AtomicReference<>();
    private java.util.function.Consumer<RuntimeException> failureHandler;

    public void setFailureHandler(java.util.function.Consumer<RuntimeException> handler) {
        failureHandler = handler;
    }

    private void recordingFailed(String reason, Throwable error) {
        RuntimeException failure = new IllegalStateException(reason, error);
        Log.e(TAG, reason, error);
        if (finalizationFailure.compareAndSet(null, failure)) {
            if (failureHandler != null) failureHandler.accept(failure);
            else processingEventsListener.onProcessingError(reason);
        }
    }

    private volatile boolean fillParams = false;
    private Path outputFolder;
    private int writeBufferSize = 16;
    private int writeBufferCounter = 0;
    private final AtomicInteger pendingWrites = new AtomicInteger(0);
    private volatile ByteBuffer[] dngBuffers = null;
    private volatile ByteBuffer[] rawBuffers = null;
    private DngCreator dngCreator = null;
    private ExecutorService writeExecutor = null;
    private boolean isRecording = false;
    private RawApvEncoder apvEncoder; // single writer thread only
    private boolean apvP210Input;
    private volatile boolean apvReady;
    private volatile boolean apvInitializing;
    private volatile long apvEncodedBytes;
    private boolean apvOriginEstablished;
    private long apvRetirementCancelledFrames;
    private final AtomicInteger apvNotReadyDrops = new AtomicInteger();
    private final AtomicInteger apvQueueFullDrops = new AtomicInteger();
    private final AtomicInteger apvFailedDrops = new AtomicInteger();

    private long recordingStartMs = 0;    private long availableBytesAtStart = 0;
    private int frameWidth = 0;
    private int frameHeight = 0;
    private static final int BITS_PER_SAMPLE = 10;
    private Parameters parameters;

    // --- MediaCinemaRAW (.mcraw) state ---
    // Atomic lifecycle. The container is created exactly once per recording,
    // asynchronously on the writer thread: videoStart only schedules the open
    // and returns immediately, so the camera handler thread stays free to
    // CLOSE incoming Images while SAF file creation (hundreds of ms) runs.
    // The ImageReader queue therefore never fills and the producer never
    // stalls, even at 60fps. INITIALIZING -> OPENED (container ready) ->
    // READY (geometry resolved on the first post-open frame); FAILED if the
    // container could not be created; ENDED after videoEnd, and late frames
    // after stop land in ENDED and are simply closed.
    private static final int MCRAW_INITIALIZING = 0;
    private static final int MCRAW_OPENED = 1;
    private static final int MCRAW_READY = 2;
    private static final int MCRAW_FAILED = 3;
    private static final int MCRAW_ENDED = 4;
    // Two-stage frame pipeline: parallel encoders read the camera Image in
    // place and release it as soon as encoding finishes (before any disk IO),
    // while a single ordered writer appends the encoded slots to the file.
    // The slot pool is the write-latency shock absorber: admission pauses
    // only when every slot is awaiting disk, so the depth must cover FUSE
    // stalls (cold-start writes can take ~80ms; warm spikes 30-50ms).
    private static final int MCRAW_ENCODER_THREADS = 2;
    private static final int MCRAW_SLOT_COUNT = 6;
    private static final long MCRAW_METADATA_WAIT_NS = TimeUnit.MILLISECONDS.toNanos(250);
    private static final String[] MCRAW_CFA_NAMES = {"rggb", "grbg", "gbrg", "bggr"};
    private final AtomicInteger mcrawState = new AtomicInteger(MCRAW_ENDED);
    private final AtomicInteger mcrawHeldImages = new AtomicInteger(0);
    private final java.util.concurrent.ConcurrentLinkedQueue<Integer> mcrawFreeSlots =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    private String containerMode = PreferenceKeys.CONTAINER_DNG;
    private McrawWriter mcrawWriter;                 // owned by the writer thread
    private ExecutorService mcrawEncodeExecutor;
    private ByteBuffer[] mcrawSlots;                 // lazily allocated worst-case buffers
    private int mcrawSlotCapacity;
    private int mcrawMaxInFlight = 1;
    private int mcrawWidth, mcrawHeight, mcrawCropTop, mcrawCropHeight, mcrawStride;
    private boolean mcrawRaw10, mcrawBin;
    private Parameters mcrawParameters;
    // Per-frame capture results keyed by SENSOR_TIMESTAMP, matched at write
    // time to embed exposure/ISO/white balance metadata in each frame.
    private final java.util.TreeMap<Long, CaptureResult> mcrawResults = new java.util.TreeMap<>();
    private final java.util.HashSet<Long> mcrawPendingMetadataTimestamps = new java.util.HashSet<>();
    private boolean mcrawAcceptingResults;
    private boolean mcrawRetiring;
    // Embedded audio: PCM chunks queue here (nanoTime-based timestamps) and
    // are appended to the container on the single writer thread.
    private static final int MCRAW_MAX_AUDIO_CHUNKS = 1024;
    private static final class McrawAudioChunk {
        final long timestampNs;
        final short[] samples;
        McrawAudioChunk(long timestampNs, short[] samples) {
            this.timestampNs = timestampNs;
            this.samples = samples;
        }
    }
    private final java.util.concurrent.ConcurrentLinkedQueue<McrawAudioChunk> mcrawAudioChunks =
            new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final AtomicInteger mcrawAudioBacklog = new AtomicInteger();
    // camera timestamp - System.nanoTime(); converts nanoTime-based audio
    // timestamps into the camera time domain. Long.MIN_VALUE until known.
    private volatile long mcrawCameraTimeOffsetNs = Long.MIN_VALUE;
    // First admitted frame timestamp; audio captured before it has no
    // matching video and is dropped so both timelines start together.
    private volatile long mcrawFirstFrameCameraTs = Long.MIN_VALUE;
    private Integer mcrawTimestampSource;
    private volatile boolean mcrawAudioActive = false;
    private final AtomicInteger mcrawAudioEnqueued = new AtomicInteger();
    private final AtomicInteger mcrawAudioWritten = new AtomicInteger();
    private final AtomicInteger mcrawAudioDropped = new AtomicInteger();
    private long mcrawTotalEncodedBytes;
    // Written and read only on the single writer thread.
    private long mcrawLastTimestamp = Long.MIN_VALUE;
    private long mcrawEncodedFrames, mcrawEncodeNsTotal, mcrawWriteNsTotal;

    public static class RawVideoStats {
        public final int pendingWrites;
        public final long elapsedMs;
        public final long estimatedBytes;
        public final long availableBytes;

        public RawVideoStats(int pendingWrites, long elapsedMs, long estimatedBytes, long availableBytes) {
            this.pendingWrites = pendingWrites;
            this.elapsedMs = elapsedMs;
            this.estimatedBytes = estimatedBytes;
            this.availableBytes = availableBytes;
        }
    }

    public RawVideoProcessor(ProcessingEventsListener processingEventsListener) {
        super(processingEventsListener);
    }

    @SuppressLint("DefaultLocale")
    public synchronized void videoStart(Path outputFolder, ParseExif.ExifData exifData,
                           CameraCharacteristics characteristics,
                           CaptureResult captureResult,
                           CaptureRequest captureRequest,
                           int cameraRotation,
                           ProcessingCallback callback) {
        if (recordingPrepared || writeExecutor != null || mcrawEncodeExecutor != null) {
            throw new IllegalStateException("Previous RAW recording has not retired");
        }
        finalizationFailure.set(null);
        recordingPrepared = true;
        this.outputFolder = outputFolder;
        this.exifData = exifData;
        this.characteristics = characteristics;
        this.captureResult = captureResult;
        this.cameraRotation = cameraRotation;
        this.captureRequest = captureRequest;
        videoCounter = 0;
        fillParams = false;
        recordingStartMs = System.currentTimeMillis();
        frameWidth = 0;
        frameHeight = 0;
        availableBytesAtStart = 0;
        containerMode = PreferenceKeys.getRawVideoContainer();
        if (isApvMode()) {
            apvP210Input = PreferenceKeys.isRawVideoApvP210Input();
            if (apvP210Input) RawApvEncoder.requireAvailable(true);
            else RawApvEncoder.requireAvailable();
            if (PreferenceKeys.getFpsMode() != 2 || PreferenceKeys.isRawVideoDownscale4x()) {
                throw new IllegalArgumentException("RAW APV requires fixed30fps and unbinned RAW input");
            }
        }
        try {
            StatFs statFs = new StatFs(outputFolder.getParent().toString());
            availableBytesAtStart = statFs.getAvailableBlocksLong() * statFs.getBlockSizeLong();
        } catch (Exception ignored) {}
        this.callback = callback;
        if (!isMcrawMode()) {
            try {
                outputFolder = createRecordingDirectory(outputFolder);
                this.outputFolder = outputFolder;
                if (PreferenceKeys.CONTAINER_DNG.equals(containerMode))
                    Files.createDirectory(outputFolder.resolve(".dng"));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot prepare RAW output directory", e);
            }
        }
        if (rawAudioRecorder == null) rawAudioRecorder = new FlacAudioRecorder();
        dngBuffers = new ByteBuffer[writeBufferSize];
        writeBufferCounter = 0;
        writeExecutor = Executors.newSingleThreadExecutor();
        if (isMcrawMode()) {
            // Single self-contained file: audio and gyro are embedded into
            // the container, so there is no recording folder or FLAC sidecar.
            mcrawAudioChunks.clear();
            mcrawAudioBacklog.set(0);
            mcrawAudioEnqueued.set(0);
            mcrawAudioWritten.set(0);
            mcrawAudioDropped.set(0);
            mcrawCameraTimeOffsetNs = Long.MIN_VALUE;
            mcrawFirstFrameCameraTs = Long.MIN_VALUE;
            mcrawTimestampSource = characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            mcrawAudioActive = rawAudioRecorder.start(this::enqueueMcrawAudio);
            if (!mcrawAudioActive) {
                Log.w(TAG, "mcraw: microphone unavailable, recording without embedded audio");
            }
            initMcrawState(outputFolder);
        } else {
            if (!rawAudioRecorder.start(outputFolder.resolve("RAW_MIC.flac").toString(), isApvMode())) {
                Log.w(TAG, "RAW microphone unavailable; recording without audio");
            }
            if (isApvMode()) initApvState();
        }
        parameters = new Parameters();
        gyroStarted = true;
        PhotonCamera.getGyro().startVideoRecording(outputFolder, resolveFrameRate());
    }

    static Path createRecordingDirectory(Path requested) throws IOException {
        Files.createDirectories(requested.getParent());
        for (int suffix = 0; ; suffix++) {
            Path candidate = suffix == 0 ? requested
                    : requested.resolveSibling(requested.getFileName() + "_" + suffix);
            try {
                return Files.createDirectory(candidate);
            } catch (FileAlreadyExistsException occupied) {
                // Only a proven collision permits trying another name.
            }
        }
    }

    private void initMcrawState(Path outputFolder) {
        mcrawWriter = null;
        mcrawState.set(MCRAW_INITIALIZING);
        mcrawTotalEncodedBytes = 0;
        mcrawLastTimestamp = Long.MIN_VALUE;
        mcrawEncodedFrames = 0;
        mcrawEncodeNsTotal = 0;
        mcrawWriteNsTotal = 0;
        synchronized (mcrawResults) {
            mcrawResults.clear();
            mcrawPendingMetadataTimestamps.clear();
            mcrawAcceptingResults = true;
            mcrawRetiring = false;
            mcrawRetiring = false;
        }
        mcrawSlots = new ByteBuffer[MCRAW_SLOT_COUNT];
        mcrawFreeSlots.clear();
        for (int i = 0; i < MCRAW_SLOT_COUNT; i++) {
            mcrawFreeSlots.add(i);
        }
        mcrawEncodeExecutor = Executors.newFixedThreadPool(MCRAW_ENCODER_THREADS);
        // Hold at most capacity - 2 camera Images open: each in-flight frame
        // pins one ImageReader buffer from when it is admitted until its
        // encode finishes, and the pool must stay circular.
        int capacity = 3;
        try {
            capacity = PhotonCamera.getCaptureController().getRawImageReaderMaxImages();
        } catch (Exception ignored) {}
        mcrawMaxInFlight = Math.max(1, capacity - 2);
        // Create the container on the writer thread. videoStart returns at
        // once, so frames arriving during the slow SAF open are closed on the
        // camera handler thread and the ImageReader keeps circulating.
        writeExecutor.execute(() -> {
            try {
                // Everything the container metadata needs is available here;
                // the pixel array size stands in for rawSize until the first
                // frame resolves the exact capture geometry.
                android.util.Size pixelArray =
                        characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE);
                android.graphics.Rect activeArray =
                        characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                Point size = pixelArray != null ? new Point(pixelArray.getWidth(), pixelArray.getHeight())
                        : activeArray != null ? new Point(activeArray.width(), activeArray.height())
                        : new Point(4096, 3072);
                mcrawParameters = new Parameters();
                mcrawParameters.rawSize = size;
                mcrawParameters.FillConstParameters(characteristics, size);
                mcrawParameters.FillDynamicParameters(captureResult, captureRequest, 100);
                mcrawParameters.cameraRotation = cameraRotation;
                long openStart = System.nanoTime();
                mcrawWriter = McrawWriter.openUnique(outputFolder, buildMcrawContainerMetadata());
                Log.d(TAG, "mcraw container opened in " + (System.nanoTime() - openStart) / 1_000_000.0 + "ms");
                mcrawState.compareAndSet(MCRAW_INITIALIZING, MCRAW_OPENED);
            } catch (Throwable t) {
                closeMcrawWriter();
                mcrawState.compareAndSet(MCRAW_INITIALIZING, MCRAW_FAILED);
                recordingFailed("RAW container could not be opened", t);
            }
        });
    }

    private boolean isMcrawMode() {
        return PreferenceKeys.CONTAINER_MCRAW.equals(containerMode);
    }

    private boolean isApvMode() {
        return PreferenceKeys.CONTAINER_APV.equals(containerMode);
    }

    private void initApvState() {
        apvReady = false;
        apvInitializing = true;
        apvEncodedBytes = 0;
        apvOriginEstablished = false;
        apvRetirementCancelledFrames = 0;
        apvNotReadyDrops.set(0);
        apvQueueFullDrops.set(0);
        apvFailedDrops.set(0);
        frameWidth = RawApvEncoder.WIDTH;
        frameHeight = RawApvEncoder.HEIGHT;
        synchronized (mcrawResults) {
            mcrawResults.clear();
            mcrawPendingMetadataTimestamps.clear();
            mcrawAcceptingResults = true;
            mcrawRetiring = false;
        }
        writeExecutor.execute(() -> {
            try {
                apvEncoder = apvP210Input
                        ? new RawApvEncoder(outputFolder, cameraRotation, true)
                        : new RawApvEncoder(outputFolder, cameraRotation);
                apvReady = true;
            } catch (IOException | RuntimeException | LinkageError error) {
                recordingFailed("RAW APV encoder could not be opened", error);
            } finally {
                apvInitializing = false;
            }
        });
    }

    int shift = 0;
    @SuppressLint("DefaultLocale")
    public synchronized void videoCycle(Image image) {
        if (!recordingPrepared) {
            image.close();
            return;
        }
        if (isApvMode()) {
            videoCycleApv(image);
        } else if (isMcrawMode()) {
            videoCycleMcraw(image);
        } else {
            videoCycleDng(image);
        }
        videoCounter++;
        processingEventsListener.onProcessingChanged(buildStats());
    }

    private void videoCycleApv(Image image) {
        if (finalizationFailure.get() != null) {
            apvFailedDrops.incrementAndGet();
            image.close();
            return;
        }
        // Encoder construction is the first task on the single writer. Admit
        // the bounded first Images behind it instead of dropping them merely
        // because the expensive codec/EGL open has not published readiness.
        if (!apvReady && !apvInitializing) {
            apvNotReadyDrops.incrementAndGet();
            image.close();
            return;
        }
        if (pendingWrites.get() >= APV_MAX_PENDING_IMAGES) {
            apvQueueFullDrops.incrementAndGet();
            image.close();
            return;
        }
        long admittedNs = System.nanoTime();
        long deadline = admittedNs + MCRAW_METADATA_WAIT_NS;
        pendingWrites.incrementAndGet();
        final long frameTimestampNs = image.getTimestamp();
        synchronized (mcrawResults) {
            mcrawPendingMetadataTimestamps.add(frameTimestampNs);
        }
        try {
            writeExecutor.execute(() -> {
                try {
                    if (finalizationFailure.get() != null) return;
                    long writeStartedNs = System.nanoTime();
                    CaptureResult exact;
                    synchronized (mcrawResults) {
                        exact = takeExactCaptureResult(frameTimestampNs, deadline);
                        if (exact == null && (mcrawRetiring || !mcrawAcceptingResults)) {
                            apvRetirementCancelledFrames++;
                            Log.d(TAG, "RAW APV frame cancelled: sourceTimestamp="
                                    + image.getTimestamp() + "; reason=retirement; not encoded");
                            return;
                        }
                    }
                    if (exact == null) {
                        throw new IllegalStateException("RAW APV has no exact capture result for "
                                + image.getTimestamp());
                    }
                    long metadataReadyNs = System.nanoTime();
                    RawVideoColorTransform frame = RawVideoColorTransform.from(image, exact, characteristics);
                    if (!apvOriginEstablished) {
                        PhotonCamera.getGyro().syncFirstFrame(frame.timestampNs);
                        apvOriginEstablished = true;
                    }
                    long sourceTimestampNs = frame.timestampNs;
                    apvEncoder.frame(frame, () -> {
                        apvEncodedBytes = apvEncoder.bytes();
                        Log.d(TAG, "RAW APV frame: sourceTimestamp=" + sourceTimestampNs
                                + " frames=" + apvEncoder.frames() + " bytes=" + apvEncodedBytes
                                + " queueWaitWallNs=" + (writeStartedNs - admittedNs)
                                + " metadataWaitWallNs=" + (metadataReadyNs - writeStartedNs));
                    });
                } catch (RuntimeException | LinkageError error) {
                    apvReady = false;
                    recordingFailed("RAW APV calibrated frame encode failed", error);
                } finally {
                    try {
                        image.close();
                    } catch (RuntimeException | LinkageError error) {
                        recordingFailed("RAW APV image release failed", error);
                    } finally {
                        pendingWrites.decrementAndGet();
                        synchronized (mcrawResults) {
                            mcrawPendingMetadataTimestamps.remove(frameTimestampNs);
                        }
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException error) {
            pendingWrites.decrementAndGet();
            synchronized (mcrawResults) {
                mcrawPendingMetadataTimestamps.remove(frameTimestampNs);
            }
            try {
                image.close();
            } finally {
                recordingFailed("RAW APV writer rejected an admitted frame", error);
            }
        }
    }

    @SuppressLint("DefaultLocale")
    private void videoCycleDng(Image image) {
        int format = image.getFormat();
        int startCounter = videoCounter;

        if(!fillParams){
            // Sync gyroflow timestamps to this first camera frame.
            PhotonCamera.getGyro().syncFirstFrame(image.getTimestamp());
            Log.d(TAG, "videoCycle: " + this + " " + image + " " + startCounter);
            int width = image.getWidth();
            int height = image.getHeight();
            if(format == ImageFormat.RAW_SENSOR){
                width = image.getPlanes()[0].getRowStride() / image.getPlanes()[0].getPixelStride();
                // Crop to 16:9
                if(PreferenceKeys.isRawVideoCrop169()) {
                    height = width * 9 / 16;
                    if (ImageSaver.SETTINGS.cropType) {
                        shift = 0;
                    } else {
                        shift = (image.getHeight() - height) / 2;
                        shift -= shift % 2;
                    }
                    shift *= image.getPlanes()[0].getRowStride();
                } else {
                    height = image.getHeight();
                }
            }
            if(format == ImageFormat.RAW10){
                width = image.getPlanes()[0].getRowStride() * 8 / 10; // Include padding pixels into output DNG
                height = image.getHeight();
            }

            frameWidth = width;
            frameHeight = height;

            parameters.rawSize = new Point(width, height);
            parameters.FillConstParameters(characteristics, parameters.rawSize);
            parameters.FillDynamicParameters(captureResult, captureRequest, 100);
            parameters.cameraRotation = this.cameraRotation;
            ParseExif.syncWithParameters(exifData, parameters);
            fillParams = true;
            dngCreator = new DngCreator();
            dngCreator.setParameters(parameters);
            dngCreator.setBinning(PreferenceKeys.isRawVideoDownscale4x());
            dngCreator.setFrameRate(resolveFrameRate());
            dngCreator.setCompression(false);
            if(PreferenceKeys.isRawVideoWriteZip()) {
                String archivePath = outputFolder.resolve("dng.zip").toString();
                int archiveFd = SimpleStorageHelper.openFdForWrite(archivePath);
                if (archiveFd >= 0) {
                    dngCreator.openArchiveByFd(archiveFd);
                } else {
                    dngCreator.openArchive(archivePath);
                }
            }
            /*if(format == ImageFormat.RAW_SENSOR) {
                dngCreator.setBitsPerSample(16);
            }
            if (format == ImageFormat.RAW10) {
                dngCreator.setBitsPerSample(10);
            }*/
            dngCreator.setBitsPerSample(10);
            dngBuffers[0] = dngCreator.dngBuffer(image.getPlanes()[0].getBuffer(), parameters.rawSize.x, parameters.rawSize.y);
            for (int i = 1; i < writeBufferSize; i++) {
                dngBuffers[i] = Allocator.allocateAndCopy(dngBuffers[0].capacity(), dngBuffers[0], 0);
                dngBuffers[i].put(dngBuffers[0]);
                dngBuffers[i].position(0);
            }
            ByteBuffer firstPlane = image.getPlanes()[0].getBuffer();
            int rawBufferCapacity = firstPlane.remaining();
            rawBuffers = new ByteBuffer[writeBufferSize];
            for (int i = 0; i < writeBufferSize; i++) {
                rawBuffers[i] = ByteBuffer.allocateDirect(rawBufferCapacity);
            }
            Log.d(TAG, "DNG buffer allocated, size: " + dngBuffers[0].capacity());
            image.close();
            isRecording = true;
        } else {
            if (!isRecording || writeExecutor == null || dngBuffers[0] == null || rawBuffers == null) {
                image.close();
                return;
            }
            if (pendingWrites.get() >= writeBufferSize) {
                image.close();
                Log.d(TAG, "Dropped frame");
                writeBufferCounter++;
                return;
            }
            final int slot = writeBufferCounter % writeBufferSize;
            @SuppressLint("DefaultLocale")
            String path = outputFolder.resolve(String.format(".dng/RAW_%05d.dng", startCounter)).toString();
            if(PreferenceKeys.isRawVideoWriteZip()) {
                path = String.format("RAW_%05d.dng", startCounter);
            }
            ByteBuffer rawSlot = rawBuffers[slot];
            ByteBuffer planeBuffer = image.getPlanes()[0].getBuffer();
            planeBuffer.rewind();
            rawSlot.clear();
            rawSlot.put(planeBuffer);
            rawSlot.flip();
            image.close();
            pendingWrites.incrementAndGet();
            final String selectedPath = path;
            writeExecutor.execute(() -> {
                try {
                    if (fillParams && dngCreator != null) {
                        dngCreator.writeFile(dngBuffers[slot], rawBuffers[slot], selectedPath, shift);
                    }
                } catch (RuntimeException | LinkageError error) {
                    recordingFailed("RAW DNG frame write failed", error);
                } finally {
                    pendingWrites.decrementAndGet();
                }
            });
            writeBufferCounter++;
        }
    }

    /**
     * MediaCinemaRAW path. Data flow: the camera Image plane is encoded in
     * place (zero copy) by one of the parallel encoders, and the Image is
     * closed the moment encoding finishes - before any disk IO - so the
     * ImageReader pool keeps circulating and frame admission is never gated
     * on storage speed. Encoded frames land in pooled scratch slots which a
     * single ordered writer appends to the container.
     *
     * The container is opened exactly once per recording: the IDLE ->
     * INITIALIZING transition is a compare-and-set, so concurrent or repeated
     * calls can never open a second writer (SAF would recreate the file and
     * discard everything already written).
     */
    private void videoCycleMcraw(Image image) {
        if (writeExecutor == null || mcrawEncodeExecutor == null) {
            image.close();
            return;
        }
        int state = mcrawState.get();
        if (state == MCRAW_INITIALIZING) {
            // SAF file creation is running on the writer thread - close this
            // frame so the ImageReader keeps circulating and the camera
            // handler thread never stalls behind storage IO.
            image.close();
            return;
        }
        if (state == MCRAW_OPENED && mcrawState.compareAndSet(MCRAW_OPENED, MCRAW_READY)) {
            // First frame after the container opened: resolve the capture
            // geometry from it, anchor the gyro timeline, and admit it. The
            // timestamp offset converts nanoTime-based audio timestamps into
            // the camera time domain.
            try {
                computeMcrawGeometry(image);
                PhotonCamera.getGyro().syncFirstFrame(image.getTimestamp());
                mcrawCameraTimeOffsetNs = image.getTimestamp() - System.nanoTime();
                mcrawFirstFrameCameraTs = image.getTimestamp();
            } catch (Throwable t) {
                mcrawState.set(MCRAW_FAILED);
                image.close();
                recordingFailed("RAW frame geometry could not be initialized", t);
                return;
            }
            state = MCRAW_READY;
        }
        if (state != MCRAW_READY) {
            // FAILED/ENDED: late callbacks after stop; never re-open the file.
            image.close();
            return;
        }
        // Steady-state admission: bounded by held Images (reader capacity - 2)
        // and by free encoded slots (write backlog).
        if (mcrawHeldImages.get() >= mcrawMaxInFlight || mcrawFreeSlots.isEmpty()) {
            image.close();
            Log.d(TAG, "mcraw dropped frame");
            return;
        }
        final Integer slot = mcrawFreeSlots.poll();
        if (slot == null) {
            image.close();
            return;
        }
        if (mcrawHeldImages.incrementAndGet() > mcrawMaxInFlight) {
            mcrawHeldImages.decrementAndGet();
            mcrawFreeSlots.add(slot);
            image.close();
            return;
        }
        submitMcrawFrame(image, slot);
    }

    private void submitMcrawFrame(Image image, int slot) {
        pendingWrites.incrementAndGet();
        final long frameTs = image.getTimestamp();
        synchronized (mcrawResults) {
            mcrawPendingMetadataTimestamps.add(frameTs);
        }
        final long receivedMs = System.currentTimeMillis();
        final long metadataDeadlineNs = System.nanoTime() + MCRAW_METADATA_WAIT_NS;
        // Result: {encoded length, encode duration ns}.
        final java.util.concurrent.Future<long[]> encoded = mcrawEncodeExecutor.submit(() -> {
            long encodeStart = System.nanoTime();
            try {
                ByteBuffer buffer = mcrawSlots[slot];
                if (buffer == null) {
                    buffer = ByteBuffer.allocateDirect(mcrawSlotCapacity);
                    mcrawSlots[slot] = buffer;
                }
                ByteBuffer plane = image.getPlanes()[0].getBuffer();
                int length = McrawWriter.encode(plane, mcrawWidth, mcrawHeight, mcrawStride,
                        mcrawRaw10, mcrawCropTop, mcrawCropHeight, mcrawBin, buffer);
                return new long[]{length, System.nanoTime() - encodeStart};
            } finally {
                // Release the camera buffer right after encoding; disk IO
                // proceeds independently on the writer thread.
                image.close();
                mcrawHeldImages.decrementAndGet();
            }
        });
        try {
            writeExecutor.execute(() -> {
                try {
                    final long[] result = encoded.get();
                    final int length = (int) result[0];
                    // All container timestamps are relative to the first
                    // frame: long-uptime devices produce sensor timestamps
                    // whose millisecond value overflows 32-bit math in some
                    // readers, breaking audio sync entirely.
                    long ts = relativeMcrawTimestamp(frameTs);
                    if (ts < 0) ts = 0;
                    if (ts <= mcrawLastTimestamp) {
                        ts = mcrawLastTimestamp + 1; // container requires strictly increasing
                    }
                    mcrawLastTimestamp = ts;
                    String frameMetadata = buildMcrawFrameMetadata(ts, receivedMs, frameTs, metadataDeadlineNs);
                    drainMcrawAudio();
                    long writeStart = System.nanoTime();
                    mcrawWriter.writeFrame(mcrawSlots[slot], length, ts, frameMetadata);
                    long writeNs = System.nanoTime() - writeStart;
                    mcrawTotalEncodedBytes += length;
                    mcrawEncodedFrames++;
                    mcrawEncodeNsTotal += result[1];
                    mcrawWriteNsTotal += writeNs;
                    Log.d(TAG, "mcraw frame ts=" + ts + " encoded=" + length
                            + "B encode=" + result[1] / 1_000_000.0 + "ms"
                            + " write=" + writeNs / 1_000_000.0 + "ms"
                            + " avgEncode=" + mcrawEncodeNsTotal / 1_000_000.0 / Math.max(1, mcrawEncodedFrames) + "ms"
                            + " avgWrite=" + mcrawWriteNsTotal / 1_000_000.0 / Math.max(1, mcrawEncodedFrames) + "ms"
                            + " total=" + mcrawTotalEncodedBytes + "B writerFrames=" + mcrawWriter.frameCount());
                } catch (Throwable t) {
                    recordingFailed("RAW frame encode or write failed", t);
                } finally {
                    mcrawFreeSlots.add(slot);
                    pendingWrites.decrementAndGet();
                    synchronized (mcrawResults) {
                        mcrawPendingMetadataTimestamps.remove(frameTs);
                    }
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            pendingWrites.decrementAndGet();
            mcrawFreeSlots.add(slot);
            synchronized (mcrawResults) {
                mcrawPendingMetadataTimestamps.remove(frameTs);
            }
            recordingFailed("RAW ordered frame write was rejected", e);
            // The encode task still runs and closes the Image.
        }
    }

    /**
     * Resolves the output geometry for one recording from the first frame.
     * The encoder needs even width / height divisible by 4 (by 8 pre-binning),
     * even crop rows to preserve the Bayer phase, and width % 4 for RAW10.
     */
    private void computeMcrawGeometry(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        mcrawStride = plane.getRowStride();
        mcrawRaw10 = image.getFormat() == ImageFormat.RAW10;
        int imageHeight = image.getHeight();
        int width;
        if (mcrawRaw10) {
            width = mcrawStride * 8 / 10; // include padding pixels, same as the DNG path
        } else {
            width = mcrawStride / plane.getPixelStride();
        }
        // The last row may omit stride padding, so never claim more width than
        // the plane buffer actually holds.
        long lastRowBytes = plane.getBuffer().remaining() - (long) (imageHeight - 1) * mcrawStride;
        if (lastRowBytes > 0) {
            int maxWidth = mcrawRaw10 ? (int) (lastRowBytes * 4 / 5)
                                      : (int) (lastRowBytes / plane.getPixelStride());
            if (width > maxWidth) {
                width = maxWidth;
            }
        }
        if (mcrawRaw10) {
            width -= width % 4;
        } else {
            width -= width % 2; // even width keeps the Bayer column phase
        }
        int cropHeight;
        int cropTop = 0;
        if (mcrawRaw10) {
            cropHeight = imageHeight;
        } else if (PreferenceKeys.isRawVideoCrop169()) {
            cropHeight = width * 9 / 16;
            if (!ImageSaver.SETTINGS.cropType) {
                cropTop = (imageHeight - cropHeight) / 2;
                cropTop -= cropTop % 2; // even rows keep the Bayer phase
            }
        } else {
            cropHeight = imageHeight;
        }
        mcrawBin = PreferenceKeys.isRawVideoDownscale4x();
        if (mcrawBin && width % 4 != 0) {
            width -= width % 4;
        }
        // Binned height is cropHeight / 2, so it needs cropHeight % 8 == 0.
        cropHeight -= mcrawBin ? cropHeight % 8 : cropHeight % 4;
        if (cropHeight <= 0 || cropTop > imageHeight - cropHeight) {
            // Degenerate geometry - fall back to a full, un-binned frame.
            cropTop = 0;
            cropHeight = imageHeight - imageHeight % 4;
            mcrawBin = false;
        }
        mcrawWidth = width;
        mcrawHeight = imageHeight;
        mcrawCropTop = cropTop;
        mcrawCropHeight = cropHeight;
        frameWidth = mcrawBin ? width / 2 : width;
        frameHeight = mcrawBin ? cropHeight / 2 : cropHeight;
        // Worst-case encoded size: 16-bit literal payload (2 bytes/sample over
        // the 64-column-padded width) plus both metadata streams and headers.
        long pixels = ((frameWidth + 63) / 64 * 64) * (long) frameHeight;
        mcrawSlotCapacity = (int) Math.min(Integer.MAX_VALUE - 4096, pixels * 2 + pixels / 8 + 4096);
    }

    /** Container metadata in the MediaCinemaRAW reader schema. */
    private String buildMcrawContainerMetadata() {
        JSONObject meta = new JSONObject();
        try {
            String manufacturer = android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER;
            String model = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL;
            String uniqueCameraModel = (manufacturer + " " + model).trim();
            if (uniqueCameraModel.isEmpty()) uniqueCameraModel = "PhotonCamera";
            meta.put("manufacturer", manufacturer);
            meta.put("model", model);
            // DNG tag 50708 name: readers use it instead of hardcoding a
            // "MotionCam" default when exporting frames.
            meta.put("UniqueCameraModel", uniqueCameraModel);
            meta.put("uniqueCameraModel", uniqueCameraModel);
            int cfa = mcrawParameters != null ? mcrawParameters.cfaPattern : 0;
            meta.put("sensorArrangment", MCRAW_CFA_NAMES[Math.max(0, Math.min(3, cfa))]);
            if (mcrawParameters != null) {
                meta.put("blackLevel", new JSONArray(mcrawParameters.blackLevel));
                meta.put("whiteLevel", mcrawParameters.whiteLevel);
                meta.put("colorMatrix1", new JSONArray(mcrawParameters.ColorMatrix1));
                meta.put("colorMatrix2", new JSONArray(mcrawParameters.ColorMatrix2));
                meta.put("forwardMatrix1", new JSONArray(mcrawParameters.ForwardTransform1));
                meta.put("forwardMatrix2", new JSONArray(mcrawParameters.ForwardTransform2));
                meta.put("calibrationMatrix1", new JSONArray(mcrawParameters.calibrationTransform1));
                meta.put("calibrationMatrix2", new JSONArray(mcrawParameters.calibrationTransform2));
                meta.put("referenceIlluminant1", mcrawParameters.calibrationIlluminant1);
                meta.put("referenceIlluminant2", mcrawParameters.calibrationIlluminant2);
            }
            JSONObject extra = new JSONObject();
            extra.put("formatName", "MediaCinemaRAW");
            extra.put("encoder", "PhotonCamera clean-room implementation");
            extra.put("frameRate", resolveFrameRate());
            extra.put("recordingType", "VIDEO");
            extra.put("useAccurateTimestamp", true);
            // Audio is embedded as PCM16 into the container.
            extra.put("audioSampleRate", rawAudioRecorder.getSampleRate());
            extra.put("audioChannels", mcrawAudioActive ? rawAudioRecorder.getChannels() : 0);
            extra.put("mediaLayout", "embedded");
            meta.put("extraData", extra);
            return meta.toString();
        } catch (JSONException e) {
            Log.e(TAG, "mcraw container metadata failed: " + Log.getStackTraceString(e));
            return "{}";
        }
    }

    /** Per-frame metadata in the MediaCinemaRAW reader schema. */
    private String buildMcrawFrameMetadata(long timestampNs, long receivedTimestampMs,
                                          long sensorTimestampNs, long metadataDeadlineNs) {
        CaptureResult result = takeMcrawResult(sensorTimestampNs, metadataDeadlineNs);
        JSONObject meta = new JSONObject();
        try {
            meta.put("width", frameWidth);
            meta.put("height", frameHeight);
            meta.put("originalWidth", frameWidth);
            meta.put("originalHeight", frameHeight);
            meta.put("rowStride", frameWidth * 2);
            meta.put("compressionType", 7);
            meta.put("isCompressed", true);
            meta.put("pixelFormat", "raw16");
            meta.put("timestamp", Long.toString(timestampNs));
            meta.put("filename", Long.toString(timestampNs));
            meta.put("recvdTimestampMs", Long.toString(receivedTimestampMs));
            meta.put("type", "ZSL");
            meta.put("screenOrientation", cameraRotation);
            Long metadataTimestamp = result == null ? null : result.get(CaptureResult.SENSOR_TIMESTAMP);
            long metadataTsRebased = metadataTimestamp == null ? Long.MIN_VALUE
                    : relativeMcrawTimestamp(metadataTimestamp);
            meta.put("metadataTimestamp", metadataTimestamp == null ? ""
                    : Long.toString(metadataTsRebased));
            meta.put("metadataMatched", metadataTimestamp != null && metadataTsRebased == timestampNs);
            meta.put("metadataSource", result == null
                    ? "recording_parameters" : "capture_result");
            Long exposure = result == null ? null : result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
            Integer iso = result == null ? null : result.get(CaptureResult.SENSOR_SENSITIVITY);
            android.util.Rational[] neutral = result == null ? null : result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT);
            meta.put("exposureTime", exposure == null && mcrawParameters != null
                    ? (long) (mcrawParameters.exposureTime * 1e9) : exposure);
            meta.put("iso", iso == null && mcrawParameters != null ? mcrawParameters.iso : iso);
            float[] wb = mcrawParameters != null ? mcrawParameters.whitePoint : new float[]{1f, 1f, 1f};
            if (neutral != null && neutral.length == 3) {
                wb = new float[]{neutral[0].floatValue(), neutral[1].floatValue(), neutral[2].floatValue()};
            }
            meta.put("asShotNeutral", new JSONArray(wb));
            return meta.toString();
        } catch (JSONException e) {
            return "{\"width\":" + frameWidth + ",\"height\":" + frameHeight + ",\"compressionType\":7}";
        }
    }

    /** Capture results may arrive after the corresponding RAW image has encoded. */
    public void videoCaptureResult(CaptureResult result) {
        Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
        if (timestamp == null) return;
        synchronized (mcrawResults) {
            if (!mcrawAcceptingResults) return;
            if (mcrawRetiring && !mcrawPendingMetadataTimestamps.contains(timestamp)) return;
            mcrawResults.put(timestamp, result);
            while (mcrawResults.size() > 128) {
                mcrawResults.pollFirstEntry();
            }
            mcrawResults.notifyAll();
        }
    }

    private CaptureResult takeMcrawResult(long frameTimestampNs, long metadataDeadlineNs) {
        synchronized (mcrawResults) {
            CaptureResult result = takeExactCaptureResult(frameTimestampNs, metadataDeadlineNs);
            mcrawPendingMetadataTimestamps.remove(frameTimestampNs);
            if (result == null) {
                Log.w(TAG, "RAW frame has no exact capture metadata: sensorTimestamp="
                        + frameTimestampNs + ", bufferedResults=" + mcrawResults.size()
                        + ", oldest=" + (mcrawResults.isEmpty() ? "none" : mcrawResults.firstKey())
                        + ", newest=" + (mcrawResults.isEmpty() ? "none" : mcrawResults.lastKey())
                        + ", reason=" + (mcrawAcceptingResults ? "deadline" : "retirement")
                        + ", using explicitly un-matched recording parameters");
            }
            return result;
        }
    }

    private CaptureResult takeExactCaptureResult(long frameTimestampNs, long metadataDeadlineNs) {
        synchronized (mcrawResults) {
            if (mcrawAcceptingResults && !mcrawResults.containsKey(frameTimestampNs)) {
                long remaining = metadataDeadlineNs - System.nanoTime();
                if (remaining > 0) {
                    try {
                        // One bounded wait. A matching videoCaptureResult()
                        // notifies; an unrelated result is filtered during
                        // retirement and cannot extend this deadline.
                        TimeUnit.NANOSECONDS.timedWait(mcrawResults, remaining);
                    } catch (InterruptedException error) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("RAW frame metadata wait interrupted", error);
                    }
                }
            }
            return mcrawResults.remove(frameTimestampNs);
        }
    }

    /** PcmSink target; called on the audio thread. Bounds the backlog. */
    private void enqueueMcrawAudio(long timestampNs, short[] samples, int channels) {
        if (mcrawState.get() == MCRAW_ENDED) return;
        if (mcrawAudioBacklog.incrementAndGet() > MCRAW_MAX_AUDIO_CHUNKS) {
            mcrawAudioBacklog.decrementAndGet();
            mcrawAudioDropped.incrementAndGet();
            return;
        }
        mcrawAudioEnqueued.incrementAndGet();
        mcrawAudioChunks.add(new McrawAudioChunk(timestampNs, samples));
    }

    /** Writer thread only. Appends queued audio chunks to the container. */
    private void drainMcrawAudio() {
        McrawAudioChunk chunk;
        while (mcrawWriter != null && (chunk = mcrawAudioChunks.poll()) != null) {
            mcrawAudioBacklog.decrementAndGet();
            long cameraTs = relativeMcrawTimestamp(toMcrawCameraTime(chunk.timestampNs));
            if (cameraTs < 0) {
                mcrawAudioDropped.incrementAndGet(); // pre-roll without video
                continue;
            }
            try {
                mcrawWriter.writeAudio(chunk.samples, cameraTs);
                mcrawAudioWritten.incrementAndGet();
            } catch (Throwable t) {
                recordingFailed("RAW container audio write failed", t);
            }
        }
    }

    private long toMcrawCameraTime(long monotonicTimestampNs) {
        long offset = mcrawCameraTimeOffsetNs;
        return offset == Long.MIN_VALUE ? monotonicTimestampNs : monotonicTimestampNs + offset;
    }

    private long relativeMcrawTimestamp(long cameraTimestampNs) {
        return cameraTimestampNs - mcrawFirstFrameCameraTs;
    }

    /** Writer thread only, after admitted frames and audio, before the footer. */
    private void writeMcrawGyro(Gyro.MediaCinemaRawSamples samples) {
        if (samples == null || samples.count == 0) {
            Log.w(TAG, "mcraw gyro unavailable: no recorded samples");
            return;
        }
        if (!Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                .equals(mcrawTimestampSource)) {
            Log.w(TAG, "mcraw gyro unavailable: camera timestamp source=" + mcrawTimestampSource
                    + " does not establish a shared realtime sensor clock");
            return;
        }
        if (mcrawFirstFrameCameraTs == Long.MIN_VALUE || mcrawEncodedFrames == 0) {
            Log.w(TAG, "mcraw gyro unavailable: no recorded frame timestamp");
            return;
        }
        try {
            if (samples.count < 0 || samples.timestampsNs == null || samples.x == null
                    || samples.y == null || samples.z == null
                    || samples.count > samples.timestampsNs.length
                    || samples.count > samples.x.length || samples.count > samples.y.length
                    || samples.count > samples.z.length) {
                throw new IllegalArgumentException("Invalid recorded gyro sample bounds");
            }
            int first = 0;
            for (int i = 0; i < samples.count; i++) {
                if (i > 0 && samples.timestampsNs[i] <= samples.timestampsNs[i - 1]) {
                    throw new IllegalArgumentException("Recorded gyro timestamps are not increasing");
                }
                if (!Float.isFinite(samples.x[i]) || !Float.isFinite(samples.y[i])
                        || !Float.isFinite(samples.z[i])) {
                    throw new IllegalArgumentException("Non-finite recorded gyro sample");
                }
                if (samples.timestampsNs[i] < mcrawFirstFrameCameraTs) first = i + 1;
            }
            int count = samples.count - first;
            if (count == 0) {
                Log.w(TAG, "mcraw gyro unavailable: all " + samples.count
                        + " recorded samples precede the first admitted frame");
                return;
            }
            if (mcrawWriter == null) {
                throw new IllegalStateException("RAW container closed before gyro drain");
            }
            long[] timestamps = Arrays.copyOfRange(samples.timestampsNs, first, samples.count);
            for (int i = 0; i < count; i++) {
                timestamps[i] = relativeMcrawTimestamp(timestamps[i]);
            }
            mcrawWriter.writeGyro(timestamps,
                    Arrays.copyOfRange(samples.x, first, samples.count),
                    Arrays.copyOfRange(samples.y, first, samples.count),
                    Arrays.copyOfRange(samples.z, first, samples.count), count);
            Log.d(TAG, "mcraw gyro written: samples=" + count + " prerollDropped=" + first
                    + " firstNs=" + timestamps[0] + " lastNs=" + timestamps[count - 1]
                    + " timestampSource=" + mcrawTimestampSource
                    + " originNs=" + mcrawFirstFrameCameraTs);
        } catch (IOException | RuntimeException | LinkageError error) {
            recordingFailed("RAW container gyro write failed", error);
        }
    }

    private void closeMcrawWriter() {
        if (mcrawWriter != null) {
            try {
                mcrawWriter.close();
            } catch (IOException | RuntimeException | LinkageError e) {
                recordingFailed("RAW container finalization failed", e);
            }
            mcrawWriter = null;
        }
    }

    private RawVideoStats buildStats() {
        long elapsedMs = System.currentTimeMillis() - recordingStartMs;
        long bytesPerFrame = (long) frameWidth * frameHeight * BITS_PER_SAMPLE / 8;
        long estimatedBytes = isApvMode() ? apvEncodedBytes : bytesPerFrame * videoCounter;
        return new RawVideoStats(pendingWrites.get(), elapsedMs, estimatedBytes, availableBytesAtStart);
    }

    private double resolveFrameRate() {
        switch (PreferenceKeys.getFpsMode()) {
            case 1: return 24.0;
            case 2: return 30.0;
            case 3: return 60.0;
            default: return 30.0; // auto
        }
    }

    private void processVideo() {

    }

    private void writeApvClockMetadata() throws IOException, JSONException {
        JSONObject audio = rawAudioRecorder.getClockMetadata();
        Integer timestampSource = characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
        boolean comparable = Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME)
                .equals(timestampSource);
        boolean sharedClock = comparable && audio.getBoolean("hardwareClockAnchorsAvailable")
                && apvEncoder.frames() > 0 && finalizationFailure.get() == null;
        JSONObject metadata = new JSONObject();
        metadata.put("schema", "photon-raw-av-clock-v1");
        metadata.put("videoFile", "RAW_APV.mp4");
        metadata.put("audioFile", "RAW_MIC.flac");
        metadata.put("cameraTimestampSource", timestampSource == null ? JSONObject.NULL : timestampSource);
        metadata.put("cameraClockComparableToBootTime", comparable);
        metadata.put("encodedVideoFrames", apvEncoder.frames());
        metadata.put("firstEncodedVideoPtsUs", 0);
        if (apvEncoder.frames() > 0) {
            metadata.put("firstEncodedCameraTimestampNs", apvEncoder.firstFrameTimestampNs());
        }
        metadata.put("audio", audio);
        metadata.put("sharedBootTimeClockAvailable", sharedClock);
        metadata.put("audioVideoSynchronizationQualified", false);
        byte[] encoded = metadata.toString(2).getBytes(StandardCharsets.UTF_8);
        Path clockPath = outputFolder.resolve("RAW_AV_SYNC.json");
        int fd = SimpleStorageHelper.openFdForNewFile(clockPath.toString());
        try (OutputStream output = fd >= 0
                ? new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.adoptFd(fd))
                : Files.newOutputStream(clockPath, StandardOpenOption.CREATE_NEW)) {
            output.write(encoded);
        }
        if (!sharedClock) {
            Log.w(TAG, "RAW APV shared hardware clock unavailable; see RAW_AV_SYNC.json");
        }
        Log.d(TAG, "RAW APV clock metadata written: sharedBootTimeClockAvailable=" + sharedClock
                + "; fileSampleZeroMappingVerified="
                + audio.getBoolean("fileSampleZeroMappingVerified")
                + "; audioVideoSynchronizationQualified=false");
    }

    public synchronized void videoEnd() {
        recordingPrepared = false;
        isRecording = false;
        apvReady = false;
        apvInitializing = false;
        if (isMcrawMode() || isApvMode()) {
            synchronized (mcrawResults) {
                mcrawRetiring = true;
            }
        } else {
            synchronized (mcrawResults) {
                mcrawAcceptingResults = false;
                mcrawResults.notifyAll();
            }
        }
        Gyro.MediaCinemaRawSamples gyroSamples = null;
        if (gyroStarted) {
            try {
                if (isMcrawMode()) gyroSamples = PhotonCamera.getGyro().stopVideoRecordingForContainer();
                else PhotonCamera.getGyro().stopVideoRecording();
                gyroStarted = false;
            } catch (RuntimeException | LinkageError error) {
                recordingFailed("RAW gyro retirement failed", error);
            }
        }
        if (rawAudioRecorder != null) {
            try {
                rawAudioRecorder.stop();
            } catch (RuntimeException | LinkageError error) {
                recordingFailed("RAW audio retirement failed", error);
            }
        }
        mcrawState.set(MCRAW_ENDED);
        ExecutorService encodeExecutor = mcrawEncodeExecutor;
        if (encodeExecutor != null) awaitDrain(encodeExecutor);
        mcrawEncodeExecutor = null;
        ExecutorService executor = writeExecutor;
        if (executor != null) {
            if (isMcrawMode()) {
                final Gyro.MediaCinemaRawSamples samplesToWrite = gyroSamples;
                executor.execute(() -> {
                    try {
                        drainMcrawAudio();
                        writeMcrawGyro(samplesToWrite);
                    } finally {
                        closeMcrawWriter();
                    }
                });
            } else if (isApvMode()) {
                executor.execute(() -> {
                    if (apvEncoder == null) {
                        if (finalizationFailure.get() == null) {
                            recordingFailed("RAW APV encoder disappeared before retirement", null);
                        }
                        return;
                    }
                    try {
                        apvEncoder.close();
                        writeApvClockMetadata();
                        Log.d(TAG, "RAW APV retired: frames=" + apvEncoder.frames()
                                + " bytes=" + apvEncoder.bytes()
                                + " cancelledAtRetirement=" + apvRetirementCancelledFrames
                                + " notReadyDrops=" + apvNotReadyDrops.get()
                                + " queueFullDrops=" + apvQueueFullDrops.get()
                                + " failedDrops=" + apvFailedDrops.get()
                                + "; audio=FLAC-sidecar");
                    } catch (IOException | JSONException | RuntimeException | LinkageError error) {
                        recordingFailed("RAW APV finalization failed", error);
                    } finally {
                        apvEncoder = null;
                    }
                });
            }
            awaitDrain(executor);
        }
        synchronized (mcrawResults) {
            // Keep bounded result admission open while already-admitted writer
            // tasks consume their remaining metadata deadlines. This allows a
            // final Home/lifecycle CaptureResult to arrive without retaining
            // callback admission beyond the owned writer drain.
            mcrawAcceptingResults = false;
            mcrawRetiring = false;
            mcrawResults.notifyAll();
        }
        writeExecutor = null;
        if (dngCreator != null) {
            dngCreator.closeArchive();
            if (dngBuffers != null) {
                if (dngBuffers[0] != null) dngCreator.releaseDngBuffer(dngBuffers[0]);
                for (int i = 1; i < dngBuffers.length; i++) {
                    if (dngBuffers[i] != null) Allocator.free(dngBuffers[i]);
                }
            }
            dngCreator.close();
            dngCreator = null;
        }
        if (mcrawEncodedFrames > 0) {
            Log.d(TAG, "mcraw summary: frames=" + mcrawEncodedFrames
                    + " avgEncode=" + mcrawEncodeNsTotal / 1e6 / mcrawEncodedFrames + "ms"
                    + " avgWrite=" + mcrawWriteNsTotal / 1e6 / mcrawEncodedFrames + "ms"
                    + " bytes=" + mcrawTotalEncodedBytes
                    + " audioActive=" + mcrawAudioActive
                    + " audioCh=" + rawAudioRecorder.getChannels()
                    + " audioEnqueued=" + mcrawAudioEnqueued.get()
                    + " audioWritten=" + mcrawAudioWritten.get()
                    + " audioDropped=" + mcrawAudioDropped.get());
        }
        if (mcrawWriter != null) {
            closeMcrawWriter(); // fallback if the writer executor was gone
        }
        mcrawSlots = null;
        mcrawFreeSlots.clear();
        dngBuffers = null;
        rawBuffers = null;
        synchronized (mcrawResults) {
            mcrawResults.clear();
            mcrawPendingMetadataTimestamps.clear();
        }
        mcrawAudioChunks.clear();
        RuntimeException failed = finalizationFailure.get();
        if (failed != null) throw failed;
    }

    static void awaitDrain(ExecutorService executor) {
        executor.shutdown();
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    if (executor.awaitTermination(5, TimeUnit.SECONDS)) return;
                    Log.w(TAG, "RAW drain pending; writer ownership retained");
                } catch (InterruptedException error) {
                    interrupted = true;
                    Log.w(TAG, "RAW drain interrupted; queued work and ownership retained");
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
