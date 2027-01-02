package com.particlesdevs.photoncamera.processing;

import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Point;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.media.Image;
import android.media.ImageReader;
import com.particlesdevs.photoncamera.util.Log;

import androidx.exifinterface.media.ExifInterface;

import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.processing.render.Parameters;
import com.particlesdevs.photoncamera.processing.parameters.NightStackPolicy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

import com.particlesdevs.photoncamera.settings.TunableInjector;

public class ImageSaver {
    /**
     * Image frame buffer
     */
    public static final int JPG_QUALITY = 98;
    private static final String TAG = "ImageSaver";

    public static final ImageSaverSettings SETTINGS = new ImageSaverSettings();

    /** Which still each not yet delivered RAW frame belongs to, by sensor timestamp. */
    private static final java.util.Map<Long, ImageSaver> EXPECTED =
            new java.util.LinkedHashMap<Long, ImageSaver>() {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Long, ImageSaver> eldest) {
                    return size() > 128;
                }
            };
    private volatile boolean framesReleased;

    public SaverImplementation implementation;
    private final ImageSaverSelector selector;
    private int imageFormat;
    private int frameCounter = 0;
    private int desiredFrameCount = 0;
    public boolean newBurst = false;
    private final HashMap<Long, TotalCaptureResult> nightResults = new HashMap<>();
    private NightStackPolicy nightPolicy;
    private volatile boolean nightPending;
    private boolean nightProcessing;
    private boolean nightFailed;
    private boolean continuousPrepared;
    private boolean stillAborted, stillProcessing;
    private String intervalOutputName;
    private Path intervalOutputDirectory;
    private Integer forcedStillSaveMode;
    private final HashSet<Long> intervalTimestamps = new HashSet<>();
    private final HashSet<Long> intervalDelivered = new HashSet<>();
    private final HashMap<Long, Image> intervalImages = new HashMap<>();
    private java.util.function.Consumer<RuntimeException> continuousFailure;
    private Path externalStillBasePath;

    public synchronized void setNightPolicy(NightStackPolicy policy) {
        if (nightPolicy != null) throw new IllegalStateException("Night policy already assigned");
        nightPolicy = policy;
        nightPending = policy != null && policy.enabled();
        implementation.nightPolicy = policy;
    }

    public boolean hasPendingNightCapture() {
        return nightPending;
    }

    public synchronized void prepareIntervalCapture() {
        if (intervalOutputName != null) throw new IllegalStateException("Interval output already assigned");
        intervalOutputName = ImagePath.generateNewFileName("IMG") + "_I" + java.util.UUID.randomUUID();
        intervalOutputDirectory = null;
    }

    public synchronized void prepareIntervalCapture(Path outputBase) {
        if (intervalOutputName != null) throw new IllegalStateException("Interval output already assigned");
        if (outputBase == null || outputBase.getFileName() == null || outputBase.getParent() == null)
            throw new IllegalArgumentException("Interval output base needs a directory and file name");
        Path normalized = outputBase.toAbsolutePath().normalize();
        intervalOutputName = normalized.getFileName().toString();
        intervalOutputDirectory = normalized.getParent();
    }

    public synchronized void forceRenderedJpegStill() {
        forcedStillSaveMode = com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig.SAVE_JPEG;
        implementation.forcedStillSaveMode = forcedStillSaveMode;
    }

    public synchronized void prepareExternalStill(Path basePath) {
        if (basePath == null || intervalOutputName != null || continuousPrepared)
            throw new IllegalStateException("External still destination has a competing owner");
        externalStillBasePath = basePath;
        implementation.externalStillBasePath = basePath;
    }

    public synchronized void intervalCaptureStarted(long timestamp) {
        if (intervalOutputName == null || stillAborted || stillProcessing || timestamp <= 0
                || intervalTimestamps.size() >= desiredFrameCount || !intervalTimestamps.add(timestamp))
            throw new IllegalStateException("Interval RAW timestamp has no pending request owner");
        Image image = intervalImages.remove(timestamp);
        if (image != null) deliverIntervalImage(image);
    }

    private void deliverIntervalImage(Image image) {
        try {
            long timestamp = image.getTimestamp();
            if (!intervalDelivered.add(timestamp))
                throw new IllegalStateException("Duplicate interval RAW image");
            selectImplementation(image.getFormat());
            implementation.nightPolicy = nightPolicy;
            implementation.frameCount = desiredFrameCount;
            implementation.newBurst = newBurst;
            implementation.addImage(image);
            frameCounter++;
        } catch (RuntimeException | Error error) {
            image.close();
            throw error;
        }
    }

    private void initIntervalImage(ImageReader reader) {
        Image image = reader.acquireNextImage();
        if (image == null) return;
        if (stillAborted || stillProcessing) {
            image.close();
            return;
        }
        long timestamp;
        try {
            timestamp = image.getTimestamp();
            imageFormat = reader.getImageFormat();
            if (timestamp <= 0 || imageFormat != ImageFormat.RAW_SENSOR
                    || image.getFormat() != ImageFormat.RAW_SENSOR)
                throw new IllegalStateException("Interval input is not timestamped RAW_SENSOR");
            if (!intervalTimestamps.contains(timestamp)) {
                int limit = Math.max(1, Math.min(32, reader.getMaxImages() - 1));
                if (intervalImages.containsKey(timestamp) || intervalImages.size() >= limit)
                    throw new IllegalStateException("Unmatched interval RAW input exceeds its bounded pool");
                intervalImages.put(timestamp, image);
                return;
            }
        } catch (RuntimeException | Error error) {
            image.close();
            throw error;
        }
        deliverIntervalImage(image);
    }

    private void closeIntervalImages() {
        for (Image image : intervalImages.values()) image.close();
        intervalImages.clear();
    }

    public synchronized void nightCaptureResult(CaptureRequest request, TotalCaptureResult result) {
        if (!nightPending || nightFailed || nightProcessing || request.getTag() != nightPolicy
                || result.getRequest() != request) {
            throw new IllegalStateException("Night result does not belong to this pending shot");
        }
        Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
        Long exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME);
        Integer iso = result.get(CaptureResult.SENSOR_SENSITIVITY);
        if (timestamp == null || timestamp <= 0 || exposure == null || exposure <= 0 || iso == null || iso <= 0) {
            throw new IllegalArgumentException("Night result lacks actual timestamp/exposure/ISO");
        }
        if (nightResults.containsKey(timestamp)) throw new IllegalArgumentException("Duplicate Night timestamp");
        if (nightResults.size() >= com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.HARD_FRAME_LIMIT)
            throw new IllegalStateException("Night metadata exceeds frame limit");
        nightResults.put(timestamp, result);
    }

    public synchronized void abortNightCapture() {
        // A synchronous processor already owns transferred buffers; this is not cancellation.
        if (!nightPending || nightProcessing) return;
        nightFailed = true;
        nightPending = false;
        nightResults.clear();
        closeIntervalImages();
        intervalTimestamps.clear();
        intervalDelivered.clear();
        for (ImageFrame frame : frames()) {
            if (frame != null) frame.close();
        }
        frames().clear();
    }

    public synchronized boolean abortPendingStillCapture() {
        if (stillProcessing) return false;
        if (stillAborted) return true;
        stillAborted = true;
        nightFailed = true;
        nightPending = false;
        nightResults.clear();
        closeIntervalImages();
        intervalTimestamps.clear();
        intervalDelivered.clear();
        for (ImageFrame frame : frames()) {
            if (frame != null) frame.close();
        }
        frames().clear();
        return true;
    }

    private ArrayList<ImageFrame> shotFrames;
    private ShotSettings shotSettings;

    public void setShotSettings(ShotSettings settings) {
        shotSettings = settings;
    }

    /** Call before the first frame of an ordinary still: its frames then survive later shots. */
    public synchronized void keepOwnFrames() {
        shotFrames = new ArrayList<>();
        implementation.shotFrames = shotFrames;
    }

    private java.util.List<ImageFrame> frames() {
        return shotFrames != null ? shotFrames : SaverImplementation.IMAGE_BUFFER;
    }

    public void setFrameCount(int desiredFrameCount){
        this.desiredFrameCount = desiredFrameCount;
    }

    public void setImageFormat(int imageFormat) {
        this.imageFormat = imageFormat;
    }

    public void updateFrameCount(int desiredFrameCount){
        this.desiredFrameCount = desiredFrameCount;
        this.implementation.frameCount = desiredFrameCount;
    }

    /** Queues one RAW frame produced outside an ImageReader (e.g. binned 50 MP) as a single-frame shot. */
    public synchronized void addPreparedRawFrame(ImageFrame frame) {
        addPreparedRawFrames(java.util.Collections.singletonList(frame));
    }

    /** Queues RAW frames produced outside an ImageReader (e.g. a binned 50 MP bracket) as one shot. */
    public synchronized void addPreparedRawFrames(java.util.List<ImageFrame> frames) {
        for (ImageFrame stale : frames()) {
            if (stale != null) stale.close();
        }
        frames().clear();
        imageFormat = ImageFormat.RAW_SENSOR;
        selectImplementation(ImageFormat.RAW_SENSOR);
        frames().addAll(frames);
        frameCounter = frames.size();
        updateFrameCount(frames.size());
        implementation.bufferLock = false;
    }

    public synchronized int bufferSize(){
        return frames().size();
    }

    public ImageSaver(ProcessingEventsListener processingEventsListener) {
        implementation = new DefaultSaver(processingEventsListener);
        selector = new ImageSaverSelector(processingEventsListener);
        TunableInjector.inject(SETTINGS);
    }

    /** The frame with this timestamp is this still's, even if a later shot is current on arrival. */
    public void expectFrame(long timestamp) {
        synchronized (EXPECTED) {
            EXPECTED.put(timestamp, this);
        }
    }

    public void initProcess(ImageReader mReader) {
        Image image;
        synchronized (this) {
            if (intervalOutputName != null) {
                initIntervalImage(mReader);
                return;
            }
        }
        try {
            image = mReader.acquireNextImage();
        } catch (Exception ignored) {
            return;
        }
        if (image == null) return;
        ImageSaver owner;
        synchronized (EXPECTED) {
            owner = EXPECTED.remove(image.getTimestamp());
        }
        (owner == null ? this : owner).add(image, mReader.getImageFormat());
    }

    private synchronized void add(Image mImage, int readerFormat) {
        Log.v(TAG, "initProcess()");
        if (framesReleased || stillAborted || nightFailed || nightProcessing) {
            mImage.close();
            return;
        }
        if((frameCounter < desiredFrameCount) || desiredFrameCount == -1) {
            Log.v(TAG, "initProcess() : called from \"" + Thread.currentThread().getName() + "\" Thread");
            int format = mImage.getFormat();
            imageFormat = readerFormat;
            if (!continuousPrepared) selectImplementation(format);
            implementation.nightPolicy = nightPolicy;
            Log.d(TAG,"Implementation:" + implementation);
            implementation.frameCount = desiredFrameCount;
            implementation.newBurst = newBurst;
            try {
                implementation.addImage(mImage);
            } catch (RuntimeException error) {
                if (continuousFailure == null) throw error;
                mImage.close();
                continuousFailure.accept(error);
            }
        } else {
            mImage.close();
        }
        frameCounter++;
    }

    public void runRaw(CameraCharacteristics characteristics, CaptureResult captureResult, CaptureRequest captureRequest, ArrayList<GyroBurst> burstShakiness, int cameraRotation, HashMap<Long, Double> exposures) {
        com.particlesdevs.photoncamera.control.IntervalCaptureSequence.beginRawProcessing(intervalOutputName != null);
        try {
            if (shotSettings != null) shotSettings.begin(captureResult);
            runRawOwned(characteristics, captureResult, captureRequest, burstShakiness, cameraRotation, exposures);
        } finally {
            ShotSettings.end();
            com.particlesdevs.photoncamera.control.IntervalCaptureSequence.endRawProcessing();
            releaseOwnFrames();
        }
    }

    /** Frames the processor did not take are freed now; each holds native memory. */
    private synchronized void releaseOwnFrames() {
        if (shotFrames == null) return;
        framesReleased = true;
        synchronized (EXPECTED) {
            EXPECTED.values().removeIf(owner -> owner == this);
        }
        for (ImageFrame frame : frames()) {
            if (frame != null) frame.close();
        }
        frames().clear();
    }

    private void runRawOwned(CameraCharacteristics characteristics, CaptureResult captureResult, CaptureRequest captureRequest,
                             ArrayList<GyroBurst> burstShakiness, int cameraRotation, HashMap<Long, Double> exposures) {
        boolean night = nightPolicy != null && nightPolicy.enabled();
        synchronized (this) {
            if (stillAborted) throw new IllegalStateException("Still capture has retired");
            if (intervalOutputName != null) {
                closeIntervalImages();
                if (frameCounter != desiredFrameCount)
                    throw new IllegalStateException("Interval capture lacks all owned RAW images");
            }
            TunableInjector.inject(SETTINGS);
            if (night) {
                if (!nightPending || nightFailed || nightProcessing || captureRequest.getTag() != nightPolicy) {
                    throw new IllegalStateException("Night processing no longer owns this shot");
                }
                nightProcessing = true;
                for (ImageFrame frame : frames()) {
                    if (frame != null) frame.nightCaptureResult = nightResults.get(frame.timestamp);
                }
            }
            nightResults.clear();
            stillProcessing = true;
        }
        try {
            implementation.runRaw(imageFormat,characteristics,captureResult, captureRequest,burstShakiness,cameraRotation, exposures);
        } finally {
            synchronized (this) {
                if (night || intervalOutputName != null) {
                    for (ImageFrame frame : frames()) {
                        if (frame != null) frame.close();
                    }
                    frames().clear();
                    nightPending = false;
                }
                if (intervalOutputName != null) {
                    stillAborted = true;
                    intervalTimestamps.clear();
                    intervalDelivered.clear();
                }
                stillProcessing = false;
            }
        }
    }

    public synchronized void prepareContinuous(CameraMode mode) {
        if (continuousPrepared) throw new IllegalStateException("Continuous shot already assigned");
        selectImplementation(ImageFormat.RAW_SENSOR);
        if (!(implementation instanceof DefaultSaver)) throw new IllegalStateException("RAW saver unavailable");
        ((DefaultSaver) implementation).prepareContinuous(mode);
        continuousPrepared = true;
    }

    public synchronized void setContinuousFailureHandler(java.util.function.Consumer<RuntimeException> handler) {
        if (!continuousPrepared) throw new IllegalStateException("Continuous saver has not been assigned");
        continuousFailure = handler;
        ((DefaultSaver) implementation).continuousFailureHandler(handler);
    }

    public synchronized void processStart(CameraCharacteristics characteristics, CaptureResult captureResult, CaptureRequest captureRequest, int cameraRotation) {
        TunableInjector.inject(SETTINGS);
        if (!continuousPrepared) selectImplementation(ImageFormat.RAW_SENSOR);
        implementation.processStart(imageFormat,characteristics,captureResult, captureRequest,cameraRotation);
    }

    public synchronized void processEnd() {
        try {
            implementation.processEnd();
        } finally {
            continuousFailure = null;
            if (continuousPrepared) ((DefaultSaver) implementation).continuousFailureHandler(null);
        }
    }

    public synchronized void selectImplementation(int format) {
        implementation = selector.getImageSaver(format, implementation);
        implementation.shotFrames = shotFrames;
        implementation.externalStillBasePath = externalStillBasePath;
        implementation.forcedStillSaveMode = forcedStillSaveMode;
        if (intervalOutputName != null) {
            if (!(implementation instanceof DefaultSaver))
                throw new IllegalStateException("Interval RAW saver unavailable");
            ((DefaultSaver) implementation).intervalOutputName = intervalOutputName;
            ((DefaultSaver) implementation).intervalOutputDirectory = intervalOutputDirectory;
        }
    }

    /** Feeds per-frame capture results to the RAW video processor (metadata). */
    public void videoCaptureResult(CaptureResult captureResult) {
        if (implementation instanceof DefaultSaver) {
            ((DefaultSaver) implementation).videoCaptureResult(captureResult);
        }
    }

    public static class Util {
        public static boolean saveBitmapAsJPG(Path fileToSave, Bitmap img, int jpgQuality, ParseExif.ExifData exifData) {
            exifData.COMPRESSION = String.valueOf(jpgQuality);
            if (img != null && !img.isRecycled()) {
                exifData.IMAGE_WIDTH = String.valueOf(img.getWidth());
                exifData.IMAGE_LENGTH = String.valueOf(img.getHeight());
            }
            try {
                OutputStream outputStream = Files.newOutputStream(fileToSave);
                img.compress(Bitmap.CompressFormat.JPEG, jpgQuality, outputStream);
                outputStream.flush();
                outputStream.close();
                img.recycle();
                ExifInterface inter = ParseExif.setAllAttributes(fileToSave.toFile(), exifData);
                inter.saveAttributes();
                return true;
            } catch (IOException e) {
                e.printStackTrace();
                return false;
            }
        }

        /*public static boolean saveBitmapAsAVIF(Path fileToSave, Bitmap img, int jpgQuality, ParseExif.ExifData exifData) {
            exifData.COMPRESSION = String.valueOf(jpgQuality);
            try {
                OutputStream outputStream = Files.newOutputStream(fileToSave);
                //img.compress(Bitmap.CompressFormat.JPEG, jpgQuality, outputStream);
                HeifCoder coder = new HeifCoder();
                var buffer = coder.encodeAvif(img, jpgQuality, PreciseMode.LOSSY, AvifSpeed.EIGHT);
                outputStream.write(buffer);
                outputStream.flush();
                outputStream.close();
                img.recycle();
                //ExifInterface inter = ParseExif.setAllAttributes(fileToSave.toFile(), exifData);
                //inter.saveAttributes();
                return true;
            } catch (IOException e) {
                //e.printStackTrace();
                Log.d(TAG,"AVIF save error:"+Log.getStackTraceString(e));
                return false;
            }
        }*/

        public static boolean saveBitmapAsPNG(Path fileToSave, Bitmap img, int pngQuality, ParseExif.ExifData exifData) {
            try {
                OutputStream outputStream = Files.newOutputStream(fileToSave);
                img.compress(Bitmap.CompressFormat.PNG, pngQuality, outputStream);
                outputStream.flush();
                outputStream.close();
                img.recycle();
                ExifInterface inter = ParseExif.setAllAttributes(fileToSave.toFile(), exifData);
                inter.saveAttributes();
                return true;
            } catch (IOException e) {
                e.printStackTrace();
                return false;
            }
        }

        public static boolean saveStackedRaw(Path dngFilePath,
                                             ByteBuffer buffer, Parameters parameters) {
            return saveSingleRaw(dngFilePath, buffer, parameters);
        }
        public static boolean saveSingleRaw(Path dngFilePath,
                                            ImageFrame image,
                                            CameraCharacteristics characteristics,
                                            CaptureResult captureResult,
                                            int cameraRotation) {
            Parameters parameters = new Parameters();

            parameters.FillConstParameters(characteristics, new Point(image.width, image.height));
            parameters.setCropDetails(image.cropOriginX, image.cropOriginY);
            if (image.fullWidth > 0 && image.fullHeight > 0) {
                parameters.setFullRawSize(image.fullWidth, image.fullHeight);
            }
            int iso = captureResult.get(CaptureResult.SENSOR_SENSITIVITY);
            parameters.FillDynamicParameters(captureResult, null, iso);
            parameters.cameraRotation = cameraRotation;
            Log.d(TAG, "Camera rotation: " + parameters.cameraRotation);
            Log.d(TAG, "activearr:" + characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE));
            Log.d(TAG, "precorr:" + characteristics.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE));
            return saveSingleRaw(dngFilePath, image.buffer, parameters);
        }

        /** Debug: writes a multi-cell RAW frame unchanged with its (2 cell)^2 CFARepeatPatternDim. */
        public static boolean saveNativeCfaRaw(Path dngFilePath, ByteBuffer dense, int width, int height,
                                               CameraCharacteristics characteristics,
                                               CaptureResult captureResult, int cameraRotation, int cell) {
            Parameters parameters = new Parameters();
            parameters.FillConstParameters(characteristics, new Point(width, height));
            Integer iso = captureResult.get(CaptureResult.SENSOR_SENSITIVITY);
            parameters.FillDynamicParameters(captureResult, null, iso == null ? 100 : iso);
            parameters.cameraRotation = cameraRotation;
            DngCreator dngCreator = new DngCreator();
            try {
                dngCreator.setParameters(parameters);
                dngCreator.setCFARepeatPattern(2 * cell, MultiCellCfa.pattern(cell));
                dngCreator.setCompression(false);
                try (OutputStream outputStream = Files.newOutputStream(dngFilePath)) {
                    dngCreator.writeBuffer(outputStream, dense, width, height);
                }
            } catch (IOException | RuntimeException e) {
                Log.e(TAG, "Native CFA DNG failed", e);
                return false;
            } finally {
                dngCreator.close();
            }
            return true;
        }

        public static boolean saveSingleRaw(Path dngFilePath,
                                            ByteBuffer buffer, Parameters parameters) {
            DngCreator dngCreator = new DngCreator();
            try {
                dngCreator.setParameters(parameters);
                dngCreator.setCompression(false);
                try (OutputStream outputStream = Files.newOutputStream(dngFilePath)) {
                    dngCreator.writeBuffer(outputStream, buffer, parameters.rawSize.x, parameters.rawSize.y);
                }
            } catch (IOException e) {
                e.printStackTrace();
                return false;
            } finally {
                dngCreator.close();
            }
            return true;
        }
    }
}