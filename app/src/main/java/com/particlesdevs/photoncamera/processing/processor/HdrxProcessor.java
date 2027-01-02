package com.particlesdevs.photoncamera.processing.processor;

import com.particlesdevs.photoncamera.processing.BurstReplay;
import com.particlesdevs.photoncamera.processing.StreamMergePlanner;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;

import com.particlesdevs.photoncamera.processing.opengl.scripts.ESD4D;
import com.particlesdevs.photoncamera.processing.parameters.NightNoiseProbe;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.api.Camera2ApiAutoFix;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.processing.FrameSharpness;
import com.particlesdevs.photoncamera.processing.ImageFrame;
import com.particlesdevs.photoncamera.processing.ImageFrameDeblur;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.NightStackResult;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.encoder.HeicSupport;
import com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig;
import com.particlesdevs.photoncamera.processing.encoder.StillEncoder;
import com.particlesdevs.photoncamera.processing.opengl.postpipeline.PostPipeline;
import com.particlesdevs.photoncamera.processing.opengl.GLTexture;
import com.particlesdevs.photoncamera.processing.ultrahdr.GainMapComputer;
import com.particlesdevs.photoncamera.processing.parameters.FrameNumberSelector;
import com.particlesdevs.photoncamera.processing.parameters.EvBracket;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy;
import com.particlesdevs.photoncamera.processing.parameters.NightOutputCleanup;
import com.particlesdevs.photoncamera.processing.parameters.NightDownscale;
import com.particlesdevs.photoncamera.processing.parameters.CommonRawCrop;
import com.particlesdevs.photoncamera.processing.parameters.NightStackPolicy;
import com.particlesdevs.photoncamera.processing.render.Parameters;
import com.particlesdevs.photoncamera.util.Allocator;
import com.particlesdevs.photoncamera.processing.ShotSettings;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;

public class HdrxProcessor extends ProcessorBase {
    private static boolean streamMergeFlag() {
        try {
            java.io.File base = PhotonCamera.getSettingsManagerStatic().getContext().getExternalFilesDir(null);
            java.io.File f = base == null ? null : new java.io.File(base, "stream_merge");
            return f != null && f.isFile()
                    && StreamMergePlanner.flagEnabled(new String(java.nio.file.Files.readAllBytes(f.toPath())));
        } catch (Throwable t) {
            return false;
        }
    }

    private static java.io.File filesDir() {
        try {
            return PhotonCamera.getSettingsManagerStatic().getContext().getExternalFilesDir(null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Hidden flag files/merge_digest: log a hash of the merged raw so batch and stream can be compared. */
    private static void logMergeDigest(ByteBuffer merged) {
        if (merged == null || !BurstReplay.flag(filesDir(), "merge_digest")) return;
        Log.d("HdrxProcessor", "Stage[merge-digest] mergeDigest=" + Long.toHexString(BurstReplay.digest(merged))
                + " bytes=" + merged.remaining());
    }

    /** Hidden flag files/burst_dump: write the selected burst to files/burst.bin as the fixed replay input. */
    private static void dumpBurstIfRequested(ArrayList<ImageFrame> frames, Parameters params) {
        java.io.File dir = filesDir();
        if (!BurstReplay.flag(dir, "burst_dump")) return;
        try (java.io.OutputStream out = new java.io.BufferedOutputStream(
                new java.io.FileOutputStream(new java.io.File(dir, "burst.bin")))) {
            java.util.List<BurstReplay.Frame> list = new ArrayList<>();
            for (ImageFrame f : frames) {
                ByteBuffer src = f.buffer.duplicate();
                src.position(0);
                byte[] raw = new byte[src.remaining()];
                src.get(raw);
                list.add(new BurstReplay.Frame(f.timestamp, f.width, f.height, f.packedBits,
                        f.pair == null ? 0 : f.pair.iso, f.pair == null ? 0 : f.pair.exposure,
                        f.pair == null ? 1f : f.pair.layerMpy, raw));
            }
            BurstReplay.write(out, list);
            try (java.io.OutputStream po = new java.io.BufferedOutputStream(
                    new java.io.FileOutputStream(new java.io.File(dir, "burst_params.bin")))) {
                BurstReplay.writeParams(po, com.particlesdevs.photoncamera.processing.BurstReplayRunner.fromParameters(params));
            }
            Log.d("HdrxProcessor", "Stage[burst-dump] frames=" + list.size());
        } catch (Throwable t) {
            Log.e("HdrxProcessor", "burst dump failed", t);
        }
    }

    private static final String TAG = "HdrxProcessor";
    private ArrayList<ImageFrame> mImageFramesToProcess;
    private HashMap<Long, Double> exposures;
    private int imageFormat;
    /* config */
    private int alignAlgorithm;
    private int saveRAW;
    private boolean resolvedSaveMode;
    private CameraMode cameraMode;
    private ArrayList<GyroBurst> BurstShakiness;


    public HdrxProcessor(ProcessingEventsListener processingEventsListener) {
        super(processingEventsListener);
    }

    static Comparator<ImageFrame> nightReferenceOrder() {
        return Comparator.comparingDouble((ImageFrame frame) -> frame.nightExposureProduct)
                .thenComparingDouble(frame -> Float.isFinite(frame.frameGyro.shakiness)
                        ? frame.frameGyro.shakiness : Double.POSITIVE_INFINITY)
                .thenComparingLong(ImageFrame::getTimestamp)
                .thenComparingInt(frame -> frame.number);
    }

    public void configure(int alignAlgorithm, int saveRAW, CameraMode cameraMode) {
        this.alignAlgorithm = alignAlgorithm;
        this.saveRAW = saveRAW;
        this.resolvedSaveMode = false;
        this.cameraMode = cameraMode;
    }

    public void configureResolved(int alignAlgorithm, int saveMode, CameraMode cameraMode) {
        configure(alignAlgorithm, saveMode, cameraMode);
        this.resolvedSaveMode = true;
    }

    public void start(Path dngFile, Path imageFile,
                      ParseExif.ExifData exifData,
                      ArrayList<GyroBurst> BurstShakiness,
                      ArrayList<ImageFrame> imageBuffer,
                      HashMap<Long, Double> exposures,
                      int imageFormat,
                      int cameraRotation,
                      CameraCharacteristics characteristics,
                      CaptureResult captureResult,
                      CaptureRequest captureRequest,
                      ProcessingCallback callback) {
        this.imageFile = imageFile;
        this.dngFile = dngFile;
        this.exifData = exifData;
        this.BurstShakiness = new ArrayList<>(BurstShakiness);
        this.imageFormat = imageFormat;
        this.cameraRotation = cameraRotation;
        this.mImageFramesToProcess = imageBuffer;
        this.exposures = new HashMap<>(exposures);
        this.callback = callback;
        this.characteristics = characteristics;
        this.captureResult = captureResult;
        this.captureRequest = captureRequest;
        Log.d(TAG, "HdrxProcessor called start()");
        Run();
    }

    public void Run() {
        try {
            Camera2ApiAutoFix.ApplyRes(captureResult);
            if (imageFormat == CaptureController.RAW_FORMAT) {
                ApplyHdrX();
            } else {
                Log.d(TAG, "HdrX processing skipped due to unsupported image format: " + imageFormat);
                callback.onFinished();
                return;
            }
//            if (isYuv) {
//                ApplyStabilization();
//            }
        } catch (Exception e) {
            Log.e(TAG, ProcessingEventsListener.FAILED_MSG);
            Log.e(TAG, "Error in HdrX Processing:"+Log.getStackTraceString(e));
            callback.onFailed();
            processingEventsListener.onProcessingError("HdrX Processing Failed");
        } finally {
            if (mImageFramesToProcess != null) {
                for (ImageFrame frame : mImageFramesToProcess) {
                    if (frame != null) frame.close();
                }
            }
            ImageFrame.releaseUploadStaging();
        }
    }

    private static double[] scoreSharpness(ArrayList<ImageFrame> images) {
        double[] scores = new double[images.size()];
        try {
            boolean allPacked = true;
            for (ImageFrame f : images) {
                if (f.buffer == null || f.fp16) return null;
                if (f.packedBits <= 0) allPacked = false;
            }
            if (allPacked) {
                // Packed scoring is pure CPU on private duplicates, so frames score concurrently.
                return FrameSharpness.scoreParallel(scores.length, i -> {
                    ImageFrame f = images.get(i);
                    return FrameSharpness.gradientEnergyPacked(f.buffer, f.packedBits, f.width, f.height);
                });
            }
            for (int i = 0; i < scores.length; i++) {
                ImageFrame f = images.get(i);
                if (f.buffer == null || f.fp16) return null;
                if (f.packedBits > 0) {
                    scores[i] = FrameSharpness.gradientEnergyPacked(f.buffer, f.packedBits, f.width, f.height);
                    continue;
                }
                try (ImageFrame.Upload u = f.upload()) {
                    scores[i] = FrameSharpness.gradientEnergy(u.buffer, f.width, f.height);
                }
                Log.d(TAG, "sharpness map: n:" + f.number + " score:" + scores[i]);
            }
        } catch (RuntimeException e) {
            Log.d(TAG, "sharpness scoring skipped: " + e);
            return null;
        }
        return scores;
    }

    private void ApplyHdrX() {
        callback.onStarted();
        processingEventsListener.onProcessingStarted("HDRX");
        Allocator.resetPeakMemory();
        GLTexture.resetPeakVram();

        Log.d(TAG, "ApplyHdrX() called from" + Thread.currentThread().getName());

        long startTime = System.currentTimeMillis();
        Log.d(TAG, "ApplyHdrX() mImageFramesToProcess.size():" + mImageFramesToProcess.size());
        int width = mImageFramesToProcess.get(0).width;
        int height = mImageFramesToProcess.get(0).height;
        Log.d(TAG, "APPLY HDRX: buffer:" + mImageFramesToProcess.get(0).buffer.asShortBuffer().remaining());
        Log.d(TAG, "Api WhiteLevel:" + characteristics.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL));
        Log.d(TAG, "Api BlackLevel:" + characteristics.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN));
        Parameters processingParameters = new Parameters();
        processingParameters.FillConstParameters(characteristics, new Point(width, height));
        // Reflect any digital-zoom crop origin so sensor-relative metadata
        // (active array, principal point) matches the cropped buffer.
        ImageFrame first = mImageFramesToProcess.get(0);
        processingParameters.setCropDetails(first.cropOriginX, first.cropOriginY);
        if (first.fullWidth > 0 && first.fullHeight > 0) {
            processingParameters.setFullRawSize(first.fullWidth, first.fullHeight);
        }
        NightStackPolicy nightPolicy = captureRequest.getTag() instanceof NightStackPolicy policy
                && policy.enabled() ? policy : null;
        if (nightPolicy != null && ((long) width * height > 16_000_000L
                || mImageFramesToProcess.size() > NightHandheldPolicy.HARD_FRAME_LIMIT)) {
            throw new IllegalArgumentException("Handheld Night resource budget: at most 16MP and " + NightHandheldPolicy.HARD_FRAME_LIMIT + " frames");
        }
        if (nightPolicy != null) {
            if (BurstShakiness.size() != mImageFramesToProcess.size()) {
                throw new IllegalArgumentException("Incomplete Night gyro metadata");
            }
            for (int index = 0; index < mImageFramesToProcess.size(); index++) {
                ImageFrame frame = mImageFramesToProcess.get(index);
                CaptureResult result = frame.nightCaptureResult;
                Long timestamp = result == null ? null : result.get(CaptureResult.SENSOR_TIMESTAMP);
                Long time = result == null ? null : result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                Integer iso = result == null ? null : result.get(CaptureResult.SENSOR_SENSITIVITY);
                if (timestamp == null || timestamp != frame.timestamp || time == null || time <= 0
                        || iso == null || iso <= 0 || result.getRequest() == null
                        || result.getRequest().getTag() != nightPolicy || BurstShakiness.get(index) == null) {
                    throw new IllegalArgumentException("Missing timestamp-matched Night exposure metadata");
                }
                frame.number = index;
                frame.nightExposureProduct = time * 1e-9 * iso;
                exposures.put(frame.timestamp, frame.nightExposureProduct);
                Double measured = exposures.get(frame.timestamp);
                if (frame.width != width || frame.height != height || frame.buffer == null
                        || measured == null || !Double.isFinite(measured) || measured <= 0
                        || frame.cropOriginX != first.cropOriginX || frame.cropOriginY != first.cropOriginY
                        || frame.fullWidth != first.fullWidth || frame.fullHeight != first.fullHeight) {
                    throw new IllegalArgumentException("Unusable Night reference/input metadata");
                }
            }
        }
        // Packed burst staging: sensor samples never exceed whiteLevel, so
        // each burst frame is repacked at ceil(log2(whiteLevel+1)) bits
        // (2 B/px -> 1.25 B/px at the common 10-bit setting). Frames already
        // packed at arrival (RAW16Saver) are skipped below and act as the
        // fast path; this loop only handles leftovers. Uploads unpack
        // on demand (ImageFrame.upload()); the merged output and the
        // single-frame path stay 16-bit. Only tightly packed buffers are
        // repacked; padded layouts keep their current form.
        String darkLog = "off";
        if (nightPolicy != null) {
            try {
                android.content.Context dc = com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getContext();
                java.util.ArrayList<ByteBuffer> darkIn = new java.util.ArrayList<>();
                int darkBits = -1;
                for (ImageFrame frame : mImageFramesToProcess) {
                    if (frame.buffer == null) continue;
                    int fb = frame.packedBits;
                    boolean ok = fb == 0 ? frame.buffer.capacity() == width * height * 2 : fb < 16;
                    if (ok && (darkBits < 0 || darkBits == fb)) {
                        darkBits = fb;
                        darkIn.add(frame.buffer);
                    }
                }
                if (darkBits < 0) darkBits = 0;
                CaptureResult dr = first.nightCaptureResult;
                int dIso = dr.get(CaptureResult.SENSOR_SENSITIVITY);
                long dExp = dr.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                if (com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.consumeCalibrate(dc)) {
                    if (darkIn.size() >= 4) {
                        short[] pat = com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.buildPattern(darkIn, darkBits, width, height);
                        com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.save(dc, width, height, dIso, dExp, pat);
                        darkLog = "calibrated iso=" + dIso + " exp=" + dExp / 1000000L + "ms frames=" + darkIn.size();
                    } else {
                        darkLog = "calibrate-skipped frames=" + darkIn.size();
                    }
                } else if (com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.useEnabled(dc)) {
                    com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.Master m =
                            com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.pick(
                                    com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.loadAll(dc), width, height, dIso, dExp);
                    if (m == null) {
                        darkLog = "no-match iso=" + dIso + " exp=" + dExp / 1000000L + "ms";
                    } else {
                        long changed = 0;
                        for (ByteBuffer b : darkIn) changed += com.particlesdevs.photoncamera.processing.parameters.NightDarkFrames.apply(b, darkBits, m.pattern, width, height);
                        darkLog = "applied bits=" + darkBits + " iso=" + m.iso + " exp=" + m.exposureNs / 1000000L + "ms frames=" + darkIn.size() + " changed=" + changed;
                    }
                }
            } catch (Throwable t) {
                darkLog = "error " + t;
            }
            Log.i("NightStream", "darkFrames=" + darkLog);
        }
        int hotPixelsReplaced = 0;
        if (nightPolicy != null && mImageFramesToProcess.size() >= 3) {
            long hpT = System.currentTimeMillis();
            java.util.ArrayList<ByteBuffer> plain = new java.util.ArrayList<>();
            java.util.ArrayList<ByteBuffer> packedFrames = new java.util.ArrayList<>();
            int packedBitsUsed = 0;
            for (ImageFrame frame : mImageFramesToProcess) {
                if (frame.buffer == null) continue;
                if (frame.packedBits == 0 && frame.buffer.capacity() == frame.width * frame.height * 2) {
                    plain.add(frame.buffer);
                } else if (frame.packedBits > 0 && frame.packedBits < 16
                        && (packedBitsUsed == 0 || packedBitsUsed == frame.packedBits)) {
                    packedBitsUsed = frame.packedBits;
                    packedFrames.add(frame.buffer);
                }
            }
            try {
                float[] bl = processingParameters.blackLevel;
                long mapT = System.currentTimeMillis();
                int black = bl == null || bl.length == 0 ? 0 : Math.round(bl[0]);
                hotPixelsReplaced = com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub
                        .scrub(plain, width, height, black, processingParameters.whiteLevel);
                if (packedFrames.size() >= 3) {
                    hotPixelsReplaced += com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub
                            .scrub(packedFrames, packedBitsUsed, width, height, black, processingParameters.whiteLevel);
                }
                long spikeT = System.currentTimeMillis();
                Log.d("NightStream", "hotMapMs=" + (spikeT - mapT));
                int spikes = com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub
                        .scrubTemporalSpikes(plain, 0, width, height, 5f);
                if (packedFrames.size() >= 5) {
                    spikes += com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub
                            .scrubTemporalSpikes(packedFrames, packedBitsUsed, width, height, 5f);
                }
                Log.i("NightStream", "temporalSpikesReplaced=" + spikes + " spikeMs=" + (System.currentTimeMillis() - spikeT));
            } catch (RuntimeException e) {
                Log.w("NightStream", "hot pixel scrub skipped: " + e);
            }
            Log.d("NightStream", "RAW hot pixel scrub plainFrames=" + plain.size() + " packedFrames=" + packedFrames.size() + " candidates="
                    + com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub.lastCandidates + " distinct="
                    + com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub.lastVoted + " guardTripped="
                    + com.particlesdevs.photoncamera.processing.parameters.RawHotPixelScrub.lastGuardTripped + " hotPixels="
                    + hotPixelsReplaced + " elapsed=" + (System.currentTimeMillis() - hpT) + " ms");
        }
        int packBits = processingParameters.whiteLevel > 0
                ? 32 - Integer.numberOfLeadingZeros(processingParameters.whiteLevel) : 0;
        if (mImageFramesToProcess.size() > 1 && packBits > 0 && packBits < 16) {
            int packedCount = 0;
            for (ImageFrame frame : mImageFramesToProcess) {
                if (frame.buffer == null
                        || frame.buffer.capacity() != frame.width * frame.height * 2) {
                    continue;
                }
                ByteBuffer packed = Allocator.packBits(frame.buffer,
                        frame.width * frame.height, packBits, PhotonCamera.DEBUG);
                if (packed != null) {
                    Allocator.free(frame.buffer);
                    frame.buffer = packed;
                    frame.packedBits = packBits;
                    packedCount++;
                }
            }
            Log.d(TAG, "Packed burst frames: " + packedCount + "/"
                    + mImageFramesToProcess.size() + " at " + packBits + " bits");
        }
        Log.d(TAG, "Stage[params+pack] elapsed:" + (System.currentTimeMillis() - startTime) + " ms");
        long frameSelectT = System.currentTimeMillis();
        // sort by timestamp first
        mImageFramesToProcess.sort(Comparator.comparingLong(ImageFrame::getTimestamp));
        // EV bracket: frame 0 is the metered (0 EV) frame, so the merge and the development stay at
        // the metered exposure; otherwise frames normalise to the darkest one.
        final boolean evBracket = ShotSettings.hdr() && nightPolicy == null
                && mImageFramesToProcess.size() > 1;
        double[] frameExposures = new double[mImageFramesToProcess.size()];
        for (int i = 0; i < frameExposures.length; i++)
            frameExposures[i] = exposures.get(mImageFramesToProcess.get(i).getTimestamp());
        double[] layerMultipliers = EvBracket.layerMultipliers(frameExposures, evBracket);
        if (evBracket) Log.d(TAG, "EvBracket reference: metered frame 0 multipliers="
                + java.util.Arrays.toString(layerMultipliers));
        Log.d(TAG, "Wrapper.init");
        ArrayList<ImageFrame> images = new ArrayList<>();
        int ISO = 0;
        int normalFrames = 0;
        if(BurstShakiness.size() < mImageFramesToProcess.size()){
            Log.d(TAG,"Warning: Gyro data size:"+BurstShakiness.size()+" is less than image size:"+mImageFramesToProcess.size());
        }
        for (int i = 0; i < mImageFramesToProcess.size(); i++) {
            ImageFrame frame = mImageFramesToProcess.get(i);
            frame.frameGyro = BurstShakiness.get(i%BurstShakiness.size()); // cyclic for safety
            //frame.image = mImageFramesToProcess.get(i);
            //Log.d(TAG,"Timestamp:"+frame.image.getTimestamp());
            //frame.pair = IsoExpoSelector.pairs.get(i % IsoExpoSelector.patternSize);
            if (nightPolicy != null) {
                long actualTime = frame.nightCaptureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                int actualIso = frame.nightCaptureResult.get(CaptureResult.SENSOR_SENSITIVITY);
                frame.pair = new IsoExpoSelector.ExpoPair(actualTime, actualTime, actualTime,
                        actualIso, actualIso, actualIso, actualIso);
            } else {
                frame.pair = ShotSettings.pairs().get(i);
                frame.number = i;
            }
            frame.pair.layerMpy = (float) layerMultipliers[i];
            if (frame.pair.layerMpy > 1.0) {
                frame.pair.curlayer = IsoExpoSelector.ExpoPair.exposureLayer.High;
            } else {
                frame.pair.curlayer = IsoExpoSelector.ExpoPair.exposureLayer.Normal;
                normalFrames++;
            }
            /*if(i == mImageFramesToProcess.size()-1){
                int ind = Math.max(0,mImageFramesToProcess.size()-2);
                frame.frameGyro = BurstShakiness.get(ind);
            }*/
            if (PhotonCamera.DEBUG)
                Log.d(TAG, "Mpy:" + frame.pair.layerMpy);
            images.add(frame);
            ISO += frame.pair.iso;
        }
        ISO /= mImageFramesToProcess.size();
        long inputBytes = 0;
        int inputBits = images.isEmpty() ? 16 : images.get(0).packedBits;
        for (ImageFrame frame : images) {
            if (frame.buffer != null) inputBytes += frame.buffer.capacity();
        }
        Allocator.logStage(TAG, "burst-start frames=" + images.size() + " " + width + "x" + height
                + " packed=" + (inputBits > 0 ? inputBits : 16)
                + " actual=" + (inputBytes / 1048576) + "MB");
        Allocator.logProc(TAG, "burst-start");

        Comparator<ImageFrame> referenceOrder = nightReferenceOrder();
        if (nightPolicy != null) {
            ImageFrame reference = images.stream().min(referenceOrder).orElseThrow();
            captureResult = reference.nightCaptureResult;
            captureRequest = captureResult.getRequest();
            Camera2ApiAutoFix.ApplyRes(captureResult);
            ISO = captureResult.get(CaptureResult.SENSOR_SENSITIVITY);
            exifData = ParseExif.parse(captureResult, captureRequest);
        }
        processingParameters.FillDynamicParameters(captureResult, captureRequest,ISO);
        processingParameters.cameraRotation = cameraRotation;

        ParseExif.syncWithParameters(exifData, processingParameters);
        ImageFrameDeblur imageFrameDeblur = new ImageFrameDeblur(processingParameters);
        imageFrameDeblur.firstFrameGyro = images.get(0).frameGyro.clone();
        for (int i = 0; i < images.size(); i++)
            imageFrameDeblur.processDeblurPosition(images.get(i));
        if (mImageFramesToProcess.size() >= 3)
            images.sort((img1, img2) -> Float.compare(img1.frameGyro.shakiness, img2.frameGyro.shakiness));
        double unluckypickiness = 1.05;
        float unluckyavr = 0;
        for (ImageFrame image : images) {
            unluckyavr += image.frameGyro.shakiness;
            Log.d(TAG, "unlucky map:" + image.frameGyro.shakiness + "n:" + image.number);
        }
        unluckyavr /= images.size();
        // search for high exposure close frame by time
        int highind = -1;
        int timeDiff = Integer.MAX_VALUE;
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.High) {
                int diff = (int) Math.abs(images.get(i).timestamp - images.get(0).timestamp);
                if (diff < timeDiff) {
                    timeDiff = diff;
                    highind = i;
                }
            }
        }
        // swap to second
        if (highind != -1) {
            ImageFrame frame = images.get(0);
            images.set(0, images.get(highind));
            images.set(highind, frame);
        }

        final int framesBeforeRejection = images.size();
        if ((nightPolicy != null || (PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT
                && !ShotSettings.tripod())) && images.size() >= NightHandheldPolicy.MIN_FRAMES_FOR_REJECTION) {
            float[] shake = new float[images.size()];
            for (int i = 0; i < shake.length; i++) shake[i] = images.get(i).frameGyro.shakiness;
            int keep = NightHandheldPolicy.keepCount(shake);
            final boolean steadyKeep = NightHandheldPolicy.experimental()
                    && NightHandheldPolicy.captureGyroRms <= NightHandheldPolicy.STEADY_KEEP_DPS;
            if (steadyKeep) {
                int floor = NightHandheldPolicy.steadyKeepFloor(images.size());
                if (keep < floor) {
                    Log.d(TAG, "Night steady hands (viewfinder gyro " + NightHandheldPolicy.captureGyroRms
                            + "): gyro keep " + keep + " -> " + floor);
                    keep = floor;
                }
            }
            for (int i = 0; i < images.size(); i++) {
                Log.d(TAG, "Night frame " + i + " exposure=" + images.get(i).pair.exposure
                        + " iso=" + images.get(i).pair.iso + " shakiness=" + shake[i]);
            }
            Log.d(TAG, "Night keeping " + keep + " of " + images.size() + " frames");
            while (images.size() > keep) {
                int last = images.size() - 1;
                if (images.get(last).pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal
                        && normalFrames <= 1) break;
                if (images.get(last).pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal)
                    normalFrames--;
                Log.d(TAG, "Night rejecting blurred frame:" + images.get(last).frameGyro.shakiness);
                images.get(last).close();
                images.remove(last);
            }
        }
        if (nightPolicy == null && images.size() > 10) {
            int size = (int) (images.size() - FrameNumberSelector.throwCount);
            Log.d(TAG, "Throw Count:" + size);
            Log.d(TAG, "Image Count:" + images.size());
            //if (size == images.size())
                size = (int) (images.size() * 0.75);
            for (int i = images.size(); i > size; i--) {
                ImageFrame cur = images.get(images.size() - 1);
                float curunlucky = cur.frameGyro.shakiness;
                if (curunlucky > unluckyavr * unluckypickiness) {
                    if(normalFrames == 1 && cur.pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal) {
                        continue;
                    }
                    if(cur.pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal){
                        normalFrames--;
                    }
                    Log.d(TAG, "Removing unlucky:" + curunlucky + " number:" + images.get(images.size() - 1).number);
                    images.get(images.size() - 1).close();
                    images.remove(images.size() - 1);
                }
            }
            Log.d(TAG, "Size after removal:" + images.size());
        }

        final int gyroRejected = framesBeforeRejection - images.size();
        double[] sharpScores = null;
        if (images.size() >= 2) {
            sharpScores = scoreSharpness(images);
            if (sharpScores != null) {
                if (nightPolicy != null)
                    for (int i = 0; i < sharpScores.length; i++) {
                        ImageFrame f = images.get(i);
                        Log.d(TAG, String.format(java.util.Locale.US,
                                "NightSharp n=%d score=%.2f exposureNs=%d iso=%d viewfinderGyroRms=%.2f frameGyroRms=%.2f focusDist=%s lensState=%s",
                                f.number, sharpScores[i], f.pair.exposure, f.pair.iso,
                                com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.captureGyroRms,
                                com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.frameGyroRmsDps(
                                        f.timestamp, f.pair.exposure),
                                f.nightCaptureResult == null ? null : f.nightCaptureResult.get(android.hardware.camera2.CaptureResult.LENS_FOCUS_DISTANCE),
                                f.nightCaptureResult == null ? null : f.nightCaptureResult.get(android.hardware.camera2.CaptureResult.LENS_STATE)));
                    }
                boolean[] prot = new boolean[images.size()];
                int normals = 0;
                for (ImageFrame f : images)
                    if (f.pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal) normals++;
                for (int i = 0; i < prot.length; i++)
                    prot[i] = normals <= 1
                            && images.get(i).pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal;
                if (nightPolicy == null && streamMergeFlag()) {
                    float mpy = 1000.f;
                    for (ImageFrame f : images) mpy = Math.min(mpy, f.pair.layerMpy);
                    boolean[] el = new boolean[images.size()];
                    for (int i = 0; i < el.length; i++) el[i] = FrameSharpness.exposureComparable(images.get(i).pair.layerMpy, mpy);
                    Log.d(TAG, "Stage[merge-mode] mergeMode=batch overlapMs=0 requested=stream "
                            + StreamMergePlanner.shadow(sharpScores, el, prot, Math.min(5, el.length),
                            FrameSharpness.DROP_RATIO, FrameSharpness.MIN_KEEP)
                            + " (ESD4D merge is not incremental; batch used)");
                }
                final boolean steadySharp = nightPolicy != null && NightHandheldPolicy.experimental()
                        && NightHandheldPolicy.captureGyroRms <= NightHandheldPolicy.STEADY_KEEP_DPS;
                boolean[] drop = steadySharp
                        ? FrameSharpness.steadyToDrop(sharpScores, prot, FrameSharpness.STEADY_DROP_RATIO,
                        NightHandheldPolicy.steadyKeepFloor(sharpScores.length))
                        : nightPolicy != null
                        ? FrameSharpness.nightBlurredToDrop(sharpScores, prot, FrameSharpness.NIGHT_DROP_RATIO)
                        : FrameSharpness.blurredToDrop(sharpScores, prot, FrameSharpness.DROP_RATIO,
                        FrameSharpness.MIN_KEEP);
                for (int i = drop.length - 1; i >= 0; i--) {
                    if (!drop[i]) continue;
                    ImageFrame f = images.get(i);
                    Log.d(TAG, "Removing blurred: score:" + sharpScores[i] + " number:" + f.number
                            + (steadySharp ? " reason=score<" + FrameSharpness.STEADY_DROP_RATIO + "xmedian"
                            : " reason=nightBlurGate"));
                    if (f.pair.curlayer == IsoExpoSelector.ExpoPair.exposureLayer.Normal) normalFrames--;
                    f.close();
                    images.remove(i);
                    double[] ns = new double[sharpScores.length - 1];
                    for (int k = 0, j = 0; k < sharpScores.length; k++) if (k != i) ns[j++] = sharpScores[k];
                    sharpScores = ns;
                }
            }
        }
        float minMpy = 1000.f;
        for (int i = 0; i < images.size(); i++) {
            if (images.get(i).pair.layerMpy < minMpy) {
                minMpy = images.get(i).pair.layerMpy;
            }
        }
        // EV bracket: the reference is the metered frame (multiplier 1) or the sharpest equal one.
        if (evBracket) minMpy = 1.f;
        /*
        if (images.get(0).pair.layerMpy != minMpy) {
            Log.d(TAG,"Replace 0 with minMpy");
            for (int i = 1; i < images.size(); i++) {
                if (images.get(i).pair.layerMpy == minMpy) {
                    ImageFrame frame = images.get(0);
                    images.set(0, images.get(i));
                    images.set(i, frame);
                    break;
                }
            }
        }*/
        int selected = 0;
        for (int i = 0; i < images.size(); i++) {
            if(images.get(i).pair.layerMpy == minMpy){
                selected = i;
                break;
            }
        }
        if (sharpScores != null && sharpScores.length == images.size()) {
            boolean[] elig = new boolean[images.size()];
            for (int i = 0; i < elig.length; i++) elig[i] = FrameSharpness.exposureComparable(images.get(i).pair.layerMpy, minMpy);
            int best = FrameSharpness.sharpest(sharpScores, elig);
            if (best >= 0) {
                selected = best;
                int argmax = FrameSharpness.argmax(sharpScores);
                Log.d(TAG, "Sharpest reference: index:" + best + " number:" + images.get(best).number
                        + " score:" + sharpScores[best] + " of " + sharpScores.length
                        + " trueArgmax:" + argmax + " score:" + sharpScores[argmax]);
            }
        }
        if (nightPolicy != null && sharpScores == null) {
            for (int i = 1; i < images.size(); i++) {
                if (referenceOrder.compare(images.get(i), images.get(selected)) < 0) selected = i;
            }
        }

        // move selected image to 0 index
        if(selected != 0){
            ImageFrame frame = images.get(0);
            images.set(0, images.get(selected));
            images.set(selected, frame);
        }
        Log.d(TAG, "Reference frame chosen: number:" + images.get(0).number + " exposure=" + images.get(0).pair.exposure
                + " iso=" + images.get(0).pair.iso + " mergedFrames:" + images.size());
        if (PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT)
            NightHandheldPolicy.lastMergedFrames = images.size();
        selected = 0;



        Log.d(TAG, "White Level:" + processingParameters.whiteLevel);
        Log.d(TAG, "Wrapper.loadFrame");
        //float noiseLevel = (float) Math.sqrt((CaptureController.mCaptureResult.get(CaptureResult.SENSOR_SENSITIVITY)) *
        //        IsoExpoSelector.getMPY() - 40.)*6400.f / (6.2f*IsoExpoSelector.getISOAnalog());

        ByteBuffer output = null;
        // True when output already holds white/black-level normalized fp16
        // (ESD4D's merge2o renders straight into an R16F buffer).
        boolean outputF16 = false;
        Log.d(TAG, "Packing");
        //WrapperAl.packImages();
        Log.d(TAG, "Packed");
        Log.d(TAG, "Stage[merge-mode] " + StreamMergePlanner.log(false, 0));
        Log.d(TAG, "Stage[frame-select] elapsed:" + (System.currentTimeMillis() - frameSelectT) + " ms");
        ESD4D esd4d = null;
        PostPipeline pipeline = null;
        Bitmap rendered = null;
        PostPipeline.GainMapRaw gm = null;
        CommonRawCrop commonCrop = null;
        if (nightPolicy != null) {
            int ax = nightPolicy.wide() ? 16 : 4;
            int ay = nightPolicy.wide() ? 9 : 3;
            commonCrop = new CommonRawCrop(width, height, processingParameters.cfaPattern,
                    width >= height ? ax : ay, width >= height ? ay : ax, nightPolicy.minimumPercent());
        }
        final int streamCaptured = mImageFramesToProcess.size();
        final int blurRejected = framesBeforeRejection - images.size() - gyroRejected;
        int streamKept = images.size();
        double streamIntegrationMs = 0;
        final long streamStartMs = System.currentTimeMillis();
        try {
        if(images.size() > 1) {
            long esdT = System.currentTimeMillis();
            dumpBurstIfRequested(images, processingParameters);
            esd4d = new ESD4D(new Point(width, height), images);
            Log.d(TAG, "Stage[esd4d-init] elapsed:" + (System.currentTimeMillis() - esdT) + " ms");
            esdT = System.currentTimeMillis();
            esd4d.parameters = processingParameters;
            esd4d.commonCrop = commonCrop;
            esd4d.parallelF16 = streamMergeFlag();
            try {
                esd4d.Run();
            } finally {
                esd4d.close();
            }
            Log.d(TAG, "Stage[esd4d.Run] elapsed:" + (System.currentTimeMillis() - esdT) + " ms");
            esdT = System.currentTimeMillis();
            Log.d(TAG, "Stage[esd4d.close] elapsed:" + (System.currentTimeMillis() - esdT) + " ms");
            output = esd4d.Output;
            logMergeDigest(output);
            long postMergeT = System.currentTimeMillis();
            for (int i = 0; i < images.size(); i++) {
                images.get(i).close();
            }
            Allocator.logStage(TAG, "post-merge");
            Allocator.logProc(TAG, "post-merge");
            Log.d(TAG, "Stage[post-merge-logging] elapsed:" + (System.currentTimeMillis() - postMergeT) + " ms");
            IncreaseWLBL(processingParameters);
            outputF16 = true;
        } else if (images.get(0).packedBits > 0) {
            // Rare: burst setting packed frames at arrival but only one frame
            // survived filtering. Restore the single-frame path's 16-bit
            // contract via the exact inverse (unpacks losslessly, no staging
            // pool involvement).
            ImageFrame single = images.get(0);
            int pixels = single.width * single.height;
            ByteBuffer restored = Allocator.allocate(pixels * 2);
            if (restored == null) {
                throw new IllegalStateException("Single-frame packed restore failed");
            }
            Allocator.unpack16(restored, single.buffer, pixels, single.packedBits);
            single.close();
            single.buffer = restored;
            single.packedBits = 0;
            output = single.buffer;
            single.buffer = null;
        } else {
            output = images.get(0).buffer;
            images.get(0).buffer = null;
        }
        processingParameters.noiseModeler.computeStackingNoiseModel(esd4d == null ? 1 : esd4d.admittedFrames);
        if (commonCrop != null) {
            CommonRawCrop.Roi roi = commonCrop.retained();
            if (output == null || output.capacity() != Math.multiplyExact(Math.multiplyExact(width, height), 2)) {
                throw new IllegalStateException("Merged Night RAW capacity mismatch");
            }
            if (roi.left() != 0 || roi.top() != 0 || roi.width() != width || roi.height() != height) {
                ByteBuffer cropped = Allocator.allocateAndCopyCrop(roi.width() * 2, roi.height(), output,
                        width * 2, (roi.top() * width + roi.left()) * 2);
                if (cropped == null || cropped.capacity() != roi.area() * 2) {
                    if (cropped != null) Allocator.free(cropped);
                    throw new IllegalStateException("Native Night RAW crop failed");
                }
                Allocator.free(output);
                output = cropped;
            }
            processingParameters.applyRegistrationCrop(roi);
            width = roi.width();
            height = roi.height();
            int contributors = esd4d == null ? 1 : esd4d.admittedFrames;
            ImageFrame reference = images.get(0);
            streamKept = contributors;
            long[] admittedExposures = new long[images.size()];
            int ae = 0;
            for (ImageFrame f : images) {
                Long t = f.nightCaptureResult == null ? null
                        : f.nightCaptureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME);
                if (t != null && (esd4d == null || esd4d.admittedTimestamps.contains(f.timestamp)))
                    admittedExposures[ae++] = t;
            }
            streamIntegrationMs = NightHandheldPolicy.integrationMs(java.util.Arrays.copyOf(admittedExposures, ae));
            processingParameters.nightStackReport = (contributors > 1 ? "geometric-stack" : "single-frame")
                    + " referenceTimestamp=" + reference.timestamp + " referenceIndex=" + reference.number
                    + " measuredExposureProduct=" + exposures.get(reference.timestamp)
                    + " actualISO=" + reference.nightCaptureResult.get(CaptureResult.SENSOR_SENSITIVITY)
                    + " actualExposureNs=" + reference.nightCaptureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME)
                    + " requestedExposureNs=" + reference.nightCaptureResult.getRequest().get(CaptureRequest.SENSOR_EXPOSURE_TIME)
                    + " minimumAreaPercent=" + nightPolicy.minimumPercent()
                    + " retainedAreaPercent=" + (100.0 * roi.area() / commonCrop.original.area())
                    + " contributors=" + contributors
                    + " timestamps=" + (esd4d == null ? "[" + reference.timestamp + "]" : esd4d.admittedTimestamps)
                    + " rejected=" + (esd4d == null ? "[]" : esd4d.rejectedFrames)
                    + " original=" + commonCrop.original + " retained=" + roi
                    + " geometry=" + processingParameters.registrationCrop;
            Log.i("NightStack", processingParameters.nightStackReport);
            processingEventsListener.onProcessingChanged(new NightStackResult(
                    contributors > 1, contributors,
                    esd4d == null ? java.util.List.of(reference.timestamp)
                            : esd4d.admittedTimestamps,
                    reference.nightCaptureResult.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                    reference.nightCaptureResult.get(CaptureResult.SENSOR_SENSITIVITY)));
            processingEventsListener.onProcessingChanged(
                    com.particlesdevs.photoncamera.processing.ProcessingStage.merging(contributors));
        }
        Log.d(TAG, "HDRX Alignment elapsed:" + (System.currentTimeMillis() - startTime) + " ms");
        int saveMode = resolvedSaveMode
                ? ImageFormatConfig.normalize(saveRAW)
                : ImageFormatConfig.resolve(saveRAW, PhotonCamera.getSettings().isHeicSave());
        boolean useHeic = ImageFormatConfig.usesHeic(saveMode);
        // Weak sensor defects show as coloured dots once a dark frame is brightened. Clean the merge
        // before it is saved, so the DNG and the JPEG both get it, on every Night or high-ISO shot.
        int warmPixels = 0;
        if (output != null && outputF16 && (nightPolicy != null || ISO >= 1600
                || PhotonCamera.getSettings().selectedMode == CameraMode.NIGHT)) {
            try {
                var nm = processingParameters.noiseModeler.baseModel;
                long wt = System.currentTimeMillis();
                warmPixels = com.particlesdevs.photoncamera.processing.parameters.NightWarmPixelScrub.scrub(output,
                        width, height, (nm[0].first + nm[1].first + nm[2].first) / 3.0,
                        (nm[0].second + nm[1].second + nm[2].second) / 3.0);
                Log.d(TAG, "warmPixelsReplaced=" + warmPixels + " night=" + (nightPolicy != null ? "handheld" : "standard")
                        + " iso=" + ISO + " ms=" + (System.currentTimeMillis() - wt));
            } catch (RuntimeException e) {
                Log.w(TAG, "warm pixel scrub skipped: " + e);
            }
        }
        if (useHeic && !HeicSupport.isHeicEncodeSupported()) {
            Log.e(TAG, "HEIC save mode on unsupported device; JPEG fallback");
            useHeic = false;
        }
        if (ImageFormatConfig.savesRaw(saveMode) && (nightPolicy != null || alignAlgorithm != 2)) {
            // DNG carries uint16 raw counts: re-encode the fp16 merge back to
            // the IncreasedWL scale (FAKE_WL, black 0) just for the save.
            ByteBuffer dngOut = output;
            if (outputF16) {
                dngOut = Allocator.createU16FromF16(output, width, height,
                        processingParameters.whiteLevel, processingParameters.blackLevel);
            }
            boolean imageSaved;
            try {
                if (dngOut == null) throw new IllegalStateException("Night DNG conversion failed");
                imageSaved = ImageSaver.Util.saveStackedRaw(dngFile, dngOut, processingParameters);
            } finally {
                if (dngOut != output && dngOut != null) Allocator.free(dngOut);
            }
            processingEventsListener.notifyImageSavedStatus(imageSaved, dngFile);
            if (nightPolicy != null && !imageSaved) throw new IllegalStateException("Night DNG save failed");
            if (ImageFormatConfig.isRawOnly(saveMode)) {
                processingEventsListener.onProcessingFinished("HdrX RAW Processing Finished");
                callback.onFinished();
                Allocator.free(output);
                output = null;
                if (esd4d != null && esd4d.kernelsMapBase != null) {
                    Allocator.free(esd4d.kernelsMapBase);
                    esd4d.kernelsMapBase = null;
                }
                Allocator.logStage(TAG, "raw-only-exit");
                return;
            }
        }

        // PostPipeline consumes normalized fp16 raw (Bayer2Float uploads a
        // FLOAT_16 texture). The single-frame path skips ESD4D, so its raw
        // uint16 buffer is normalized here with the sensor levels.
        if (!outputF16) {
            ByteBuffer f16 = Allocator.createF16(output, width, height,
                    processingParameters.whiteLevel, processingParameters.blackLevel);
            Allocator.free(output);
            output = f16;
        }


        if (nightPolicy != null && output != null) {
            try {
                var nm = processingParameters.noiseModeler.baseModel;
                double sh = (nm[0].first + nm[1].first + nm[2].first) / 3.0, rd = (nm[0].second + nm[1].second + nm[2].second) / 3.0;
                int pw = commonCrop != null ? commonCrop.retained().width() : width;
                int ph = commonCrop != null ? commonCrop.retained().height() : height;
                NightHandheldPolicy.lastNoiseProbe = NightNoiseProbe.measure(output, pw, ph, sh, rd).toString()
                        + " sqrtN=" + String.format(java.util.Locale.US, "%.2f", Math.sqrt(streamKept))
                        + " warmPixelsReplaced=" + warmPixels;
            } catch (RuntimeException e) {
                NightHandheldPolicy.lastNoiseProbe = "mergeNoiseRatio=n/a";
            }
        }
        if (nightPolicy != null && output != null && outputF16) {
            try {
                var nm = processingParameters.noiseModeler.baseModel;
                int pw = commonCrop != null ? commonCrop.retained().width() : width;
                int ph = commonCrop != null ? commonCrop.retained().height() : height;
                if (NightHandheldPolicy.experimental()) {
                    double[] dsig = new double[1];
                    long ct = System.currentTimeMillis();
                    double fixRms = com.particlesdevs.photoncamera.processing.parameters.NightColumnBand.fix(output, pw, ph, dsig);
                    Log.i("NightStream", String.format(java.util.Locale.US,
                            "columnBandFixRms=%.6f darkSigma=%.6f ratio=%.2f ms=%d", fixRms, dsig[0],
                            dsig[0] > 0 ? fixRms / dsig[0] : 0, System.currentTimeMillis() - ct));
                    NightHandheldPolicy.lastNoiseProbe += String.format(java.util.Locale.US, " columnBandFixRms=%.6f", fixRms);
                }
            } catch (RuntimeException e) {
                Log.d(TAG, "warm pixel scrub skipped: " + e);
            }
        }
        pipeline = new PostPipeline();
        if (nightPolicy != null && output != null && outputF16) {
            try {
                CommonRawCrop.Roi r = commonCrop != null ? commonCrop.retained() : null;
                int pw = r != null ? r.width() : width, ph = r != null ? r.height() : height;
                float[] ped = NightNoiseProbe.darkPedestal(output, pw, ph, processingParameters.cfaPattern,
                        r != null ? r.left() : 0, r != null ? r.top() : 0);
                float[] wp = processingParameters.whitePoint;
                if (ped != null && wp != null && wp.length >= 3) {
                    float[] lv = new float[3];
                    float g = ped[1] / Math.max(wp[1], 1e-3f);
                    for (int c = 0; c < 3; c += 2) {
                        float pc = ped[c] / Math.max(wp[c], 1e-3f);
                        lv[c] = Math.min(Math.max(pc - g, 0f), 0.25f * pc);
                    }
                    pipeline.nightBlackLevels = lv;
                    NightHandheldPolicy.lastNoiseProbe += String.format(java.util.Locale.US,
                            " nightBlackLevels=%.5f/%.5f/%.5f", lv[0], lv[1], lv[2]);
                }
            } catch (RuntimeException e) {
                Log.d(TAG, "night black levels skipped: " + e);
            }
        }
        pipeline.kernelParams = esd4d != null ? esd4d.kernelsMapCPU : null;
        pipeline.kernelParamsSize = esd4d != null ? esd4d.kernelsMapCPUSize : null;
        pipeline.kernelParamsBase = esd4d != null ? esd4d.kernelsMapBase : null;
        if (esd4d != null) {
            // CPU copy handed off; UpscaleCrop nulls the pipeline side after
            // its GPU upload, freeing the result buffer for the render.
            esd4d.kernelsMapCPU = null;
            esd4d.kernelsMapCPUSize = null;
            esd4d.kernelsMapBase = null;
        }

        boolean tenAvail = useHeic
                && com.particlesdevs.photoncamera.processing.encoder.StillHeicEncoder.tenBitAvailable();
        boolean nightFloat = nightPolicy != null
                && com.particlesdevs.photoncamera.processing.parameters.NightFloatChain.planned(useHeic, tenAvail);
        com.particlesdevs.photoncamera.processing.parameters.NightFloatChain.reset();
        pipeline.nativeTenBit = (nightPolicy == null && tenAvail) || nightFloat;
        if (nightPolicy != null) {
            final ProcessingEventsListener stageSink = processingEventsListener;
            com.particlesdevs.photoncamera.processing.ml.AiDenoise.tileObserver = (done, total) ->
                    stageSink.onProcessingChanged(
                            com.particlesdevs.photoncamera.processing.ProcessingStage.denoising(done, total));
            processingEventsListener.onProcessingChanged(
                    com.particlesdevs.photoncamera.processing.ProcessingStage.cleaning());
        }
        Bitmap img = pipeline.Run(output, processingParameters);
        Log.i(TAG, com.particlesdevs.photoncamera.processing.opengl.GLProg.binaryCacheStats());
        nightFloat &= img != null && img.getConfig() == Bitmap.Config.RGBA_1010102;
        boolean night3mp = nightPolicy != null && img != null && NightDownscale.enabled();
        com.particlesdevs.photoncamera.processing.parameters.NightFloatChain.Result floatResult = null;
        if (nightFloat) {
            boolean aiDn = com.particlesdevs.photoncamera.processing.ml.AiDenoise.isEnabled();
            long fT = System.currentTimeMillis();
            floatResult = com.particlesdevs.photoncamera.processing.parameters.NightFloatChain.process(
                    img, night3mp, aiDn, aiDn ? com.particlesdevs.photoncamera.processing.ml.AiDenoise::denoise : null);
            img = floatResult.bitmap;
            Log.i("NightStream", "floatChain precision=native ms=" + (System.currentTimeMillis() - fT)
                    + " " + floatResult.stats);
        } else if (night3mp) {
            Bitmap small = NightDownscale.apply(img);
            img.recycle();
            img = small;
        }
        if (nightPolicy != null && floatResult == null && img != null && !img.isRecycled()) {
            long cdT = System.currentTimeMillis();
            boolean aiDenoise = com.particlesdevs.photoncamera.processing.ml.AiDenoise.isEnabled();
            if (!aiDenoise) {
                Bitmap denoised = com.particlesdevs.photoncamera.processing.parameters.NightChromaDenoise.apply(img);
                if (denoised != img) img.recycle();
                img = denoised;
            }
            NightOutputCleanup.Stats cleanup = NightOutputCleanup.apply(img,
                    aiDenoise ? com.particlesdevs.photoncamera.processing.ml.AiDenoise::denoise : null);
            Log.i("NightStream", com.particlesdevs.photoncamera.processing.ml.AiDenoise.lastLog());
            Log.d("NightStack", "shadow chroma denoise elapsed:" + (System.currentTimeMillis() - cdT) + " ms");
            com.particlesdevs.photoncamera.processing.ml.AiDenoise.tileObserver = null;
            processingEventsListener.onProcessingChanged(
                    com.particlesdevs.photoncamera.processing.ProcessingStage.saving());
            int sw = Math.max(1, img.getWidth() / 64), sh = Math.max(1, img.getHeight() / 64);
            int[] sample = new int[sw * sh];
            for (int sy = 0; sy < sh; sy++) {
                for (int sx = 0; sx < sw; sx++) {
                    sample[sy * sw + sx] = img.getPixel(sx * 64 % img.getWidth(), sy * 64 % img.getHeight());
                }
            }
            Log.i("NightStream", "hotPixelsReplaced=" + hotPixelsReplaced + " " + cleanup
                    + " stageMeans=" + NightHandheldPolicy.lastStageMeans + String.format(java.util.Locale.US, ",u8:%.1f,predicted:%.1f", cleanup.meanBefore, NightHandheldPolicy.lastPredictedMean));
            Log.i("NightStream", "preset=" + NightHandheldPolicy.routeName(ShotSettings.tripod()) + " refExposureNs=" + images.get(0).pair.exposure + " refIso=" + images.get(0).pair.iso + " captured=" + streamCaptured
                    + " kept=" + streamKept + " rejected=" + (streamCaptured - streamKept)
                    + " " + NightHandheldPolicy.lastNoiseProbe + " linearDenoise=" + NightHandheldPolicy.linearDenoise() + " " + com.particlesdevs.photoncamera.processing.parameters.NightSigmaClip.log() + " activeSet[sigmaClip=" + com.particlesdevs.photoncamera.processing.parameters.NightSigmaClip.enabled() + " ai=" + aiDenoise + " linear=" + NightHandheldPolicy.linearDenoise() + " longStack=" + NightHandheldPolicy.longStack() + " 3mp=" + night3mp + "] night3mp=" + night3mp + " longStack=" + NightHandheldPolicy.longStack() + "(" + NightHandheldPolicy.lastStillness + ")" + " floatLiftGamma=" + NightHandheldPolicy.lastFloatLiftGamma + " gainCapReason=" + NightHandheldPolicy.lastGainCapReason + " blurRejected=" + blurRejected + " gyroRejected=" + gyroRejected
                    + " integrationMs=" + String.format(java.util.Locale.US, "%.0f", streamIntegrationMs)
                    + " mergeMs=" + (System.currentTimeMillis() - streamStartMs)
                    + " nativeHeapMB=" + android.os.Debug.getNativeHeapAllocatedSize() / 1048576
                    + " peakNativeMB=" + Allocator.getPeakMemoryMB()
                    + " peakVramMB=" + GLTexture.getPeakVramMB()
                    + " meanLuma=" + String.format(java.util.Locale.US, "%.1f",
                            NightHandheldPolicy.meanLuma(sample, sample.length)));
        }
        rendered = img;
        Allocator.logStage(TAG, "post-render");
        Allocator.logProc(TAG, "post-render");
        // The merged RAW frame is dead once it has been rendered - free it
        // before the memory-heavy Ultra HDR gain-map pass (~130 MB at 64 MP).
        // PostPipeline frees it as soon as its last GL consumer has uploaded
        // it (KernelNetPrep); only free here if that never ran.
        if (!pipeline.isStackFrameReleased()) {
            Allocator.free(output);
        }
        output = null;
        Allocator.logStage(TAG, "post-raw-free");
        Allocator.logProc(TAG, "post-raw-free");
        // Deterministic collection of pipeline garbage (e.g. ~90 MB transient
        // Java inside Amaze at 50 MP): survival was GC-timing-dependent before
        // this (collected-an-encode-survived vs retained-and-LMK). A hint only;
        // ART still decides, but it removes the flakiness in practice.
        System.gc();

        if (PhotonCamera.getSettings().ultraHdr && !night3mp) {
            try {
                // The gain pass samples the SDR as 8-bit RGBA; the 10-bit base
                // is only used for the encode.
                Bitmap gainSdr = img.getConfig() == Bitmap.Config.ARGB_8888 ? null
                        : img.copy(Bitmap.Config.ARGB_8888, false);
                try {
                    gm = pipeline.RunHDRGainMap(processingParameters,
                            gainSdr != null ? gainSdr : img, GainMapComputer.SCALE);
                } finally {
                    if (gainSdr != null) gainSdr.recycle();
                }
                if (nightPolicy != null && gm == null) {
                    throw new IllegalStateException("Night Ultra HDR pass returned no gain map");
                }
            } catch (Exception e) {
                if (nightPolicy != null) throw new IllegalStateException("Night Ultra HDR gain-map pass failed", e);
                Log.e(TAG, "Ultra HDR gain-map pass failed, falling back to SDR JPEG", e);
            }
        }
        Allocator.logStage(TAG, "post-gainmap");

        img = overlay(img, pipeline.debugData.toArray(new Bitmap[0]));
        if (nightPolicy != null && rendered != img && rendered != null && !rendered.isRecycled()) {
            rendered.recycle();
        }
        rendered = img;
        // Total processing time: onProcessing start -> onProcessing finished,
        // stopping before encode so the values can go into this shot's EXIF.
        processingParameters.totalProcessingTimeMs = System.currentTimeMillis() - startTime;
        if (PhotonCamera.DEBUG) {
            processingParameters.peakVramMB = GLTexture.getPeakVramMB();
            processingParameters.peakMemoryMB = Allocator.getPeakMemoryMB();
        }
        exifData.IMAGE_DESCRIPTION = processingParameters.toString();
        if (PhotonCamera.DEBUG) {
            Log.d(TAG, "TotalProcessingTime=" + processingParameters.totalProcessingTimeMs
                    + "ms PeakVram=" + processingParameters.peakVramMB
                    + "MB PeakMemory=" + processingParameters.peakMemoryMB + "MB");
        }
        if (nightPolicy == null) {
            try {
                processingEventsListener.onProcessingFinished("HdrX JPG Processing Finished");
            } catch (Exception e) {
                Log.d(TAG,"Error in processingEventsListener.onProcessingFinished:"+Log.getStackTraceString(e));
            }
        }
        imageFile = Paths.get(imageFile.toAbsolutePath()
                + (useHeic ? ".heic" : ".jpg"));
        StillEncoder.Result still = StillEncoder.encodeStill(
                imageFile, img, gm, exifData, useHeic);
        boolean imageSaved = still.saved;
        imageFile = still.file;

        try {
            processingEventsListener.notifyImageSavedStatus(imageSaved, imageFile);
        }
        catch (Exception e){
            Log.d(TAG,"Error in processingEventsListener.notifyImageSavedStatus:"+Log.getStackTraceString(e));
        }
        if (nightPolicy != null && !imageSaved) throw new IllegalStateException("Night still encode/save failed");
        if (nightPolicy != null) {
            processingEventsListener.onProcessingFinished("HdrX JPG Processing Finished");
        }

        Allocator.logStage(TAG, "hdrx-end");
        } finally {
            if (nightPolicy != null) {
                if (rendered != null && !rendered.isRecycled()) rendered.recycle();
                if (gm != null && gm.bitmap != null && !gm.bitmap.isRecycled()) gm.bitmap.recycle();
            }
            if (output != null && (pipeline == null || !pipeline.isStackFrameReleased())) Allocator.free(output);
            if (esd4d != null && esd4d.kernelsMapBase != null) {
                Allocator.free(esd4d.kernelsMapBase);
                esd4d.kernelsMapBase = null;
            }
            if (pipeline != null) {
                try {
                    pipeline.close();
                } catch (Exception e) {
                    Log.e(TAG, "PostPipeline close failed (non-fatal): " + Log.getStackTraceString(e));
                }
            }
        }
        callback.onFinished();
    }

}
