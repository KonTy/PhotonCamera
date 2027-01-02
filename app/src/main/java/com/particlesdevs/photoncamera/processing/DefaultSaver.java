package com.particlesdevs.photoncamera.processing;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;

import com.particlesdevs.photoncamera.processing.processor.RawVideoProcessor;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.processing.processor.HdrxProcessor;
import com.particlesdevs.photoncamera.processing.processor.UnlimitedProcessor;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.locks.LockSupport;
import com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig;

public class DefaultSaver extends SaverImplementation {
    private static final String TAG = "DefaultSaver";
    final UnlimitedProcessor mUnlimitedProcessor;
    final RawVideoProcessor mRawVideoProcessor;
    final HdrxProcessor hdrxProcessor;
    private CameraMode continuousMode;
    private boolean continuousEnded;
    String intervalOutputName;
    Path intervalOutputDirectory;

    void prepareContinuous(CameraMode mode) {
        if (continuousMode != null) throw new IllegalStateException("Continuous saver already assigned");
        continuousMode = mode;
    }

    void continuousFailureHandler(java.util.function.Consumer<RuntimeException> handler) {
        mRawVideoProcessor.setFailureHandler(handler);
    }

    CameraMode imageMode() {
        return continuousMode != null ? continuousMode : PhotonCamera.getSettings().selectedMode;
    }

    boolean continuousEnded() { return continuousEnded; }

    public DefaultSaver(ProcessingEventsListener processingEventsListener) {
        super(processingEventsListener);
        this.hdrxProcessor = new HdrxProcessor(processingEventsListener);
        this.mUnlimitedProcessor = new UnlimitedProcessor(processingEventsListener);
        this.mRawVideoProcessor = new RawVideoProcessor(processingEventsListener);
    }

    public void runRaw(int imageFormat, CameraCharacteristics characteristics, CaptureResult captureResult, CaptureRequest captureRequest, ArrayList<GyroBurst> burstShakiness, int cameraRotation, HashMap<Long, Double> exposures) {
        super.runRaw(imageFormat, characteristics, captureResult,captureRequest, burstShakiness, cameraRotation, exposures);
        //Wait for one frame at least. Park (not spin): the producers are
        //camera threads that don't all notify, so wait/notify would risk a
        //missed wakeup; parking yields the core with identical semantics.
        Log.d(TAG, "Acquiring:" + frames().size());
        while (bufferLock || frames().isEmpty()) {
            LockSupport.parkNanos(100_000);
        }
        Log.d(TAG, "Acquired:" + frames().size());
        bufferLock = true;
        Log.d(TAG,"Size:"+frames().size());
        /*if (PhotonCamera.getSettings().frameCount == 1) {
            Path dngFile = ImagePath.newDNGFilePath();
            Log.d(TAG, "Size:" + frames().size());
            boolean imageSaved = ImageSaver.Util.saveSingleRaw(dngFile, frames().get(0),
                    characteristics, captureResult, cameraRotation);
            processingEventsListener.notifyImageSavedStatus(imageSaved, dngFile);
            processingEventsListener.onProcessingFinished("Saved Unprocessed RAW");
            frames().clear();
            bufferLock = false;
            return;
        }*/
        boolean external = hasExternalStillOutput();
        // One name for the DNG and the picture of the same shot.
        String base = external || intervalOutputName != null ? null : ImagePath.newImageBaseName();
        Path dngFile = external ? null : intervalOutputName == null ? ImagePath.getImageFilePath(base, "dng")
                : intervalOutputDirectory == null
                ? ImagePath.getImageFilePath(intervalOutputName, "dng")
                : ImagePath.getImageFilePath(intervalOutputDirectory, intervalOutputName, "dng");
        Path imageFile = external ? stillOutputBasePath()
                : intervalOutputName == null ? ImagePath.getImageFilePath(base, "")
                : intervalOutputDirectory == null
                ? ImagePath.getImageFilePath(intervalOutputName, "")
                : ImagePath.getImageFilePath(intervalOutputDirectory, intervalOutputName, "");
        //Remove broken images
            /*for(int i =0; i<frames().size();i++){
                try{
                    frames().get(i).getFormat();
                } catch (IllegalStateException e){
                    frames().remove(i);
                    i--;
                    Log.d(TAG,"IMGBufferSize:"+frames().size());
                    e.printStackTrace();
                }
            }*/
        int configuredSaveMode = forcedStillSaveMode == null
                ? external ? ImageFormatConfig.SAVE_JPEG : PhotonCamera.getSettings().rawSaver
                : forcedStillSaveMode;
        if (forcedStillSaveMode == null) {
            hdrxProcessor.configure(PhotonCamera.getSettings().alignAlgorithm,
                    configuredSaveMode, PhotonCamera.getSettings().selectedMode);
        } else {
            hdrxProcessor.configureResolved(PhotonCamera.getSettings().alignAlgorithm,
                    configuredSaveMode, PhotonCamera.getSettings().selectedMode);
        }
        ArrayList<ImageFrame> slicedBuffer = new ArrayList<>();
        ArrayList<ImageFrame> imagebuffer = new ArrayList<>();
        for(int i =0; i<frameCount;i++){
            slicedBuffer.add(frames().get(i));
        }
        for(int i = frameCount; i<frames().size();i++){
            imagebuffer.add(frames().get(i));
        }
        // Frames beyond frameCount are never merged: both capture paths
        // clear() this list before refilling, so anything retained here is
        // orphaned until GC (or heads the next burst with stale metadata).
        // Close deterministically instead (~122 MB per frame at 64 MP).
        // close() is idempotent; the merged set above is untouched.
        long tailBytes = 0;
        for (ImageFrame tail : imagebuffer) {
            if (tail != null && tail.buffer != null) {
                tailBytes += tail.buffer.capacity();
                tail.close();
            }
        }
        if (tailBytes > 0) {
            Log.d(TAG, "Closed tail frames: " + (tailBytes / 1048576) + "MB freed");
        }
        if (shotFrames != null) {
            // Its own list: emptied in place so the owning saver sees it too.
            shotFrames.clear();
        } else {
            IMAGE_BUFFER.clear();
            IMAGE_BUFFER = imagebuffer;
        }
        bufferLock = false;
        for(int i =0; i<slicedBuffer.size();i++){
            if (slicedBuffer.get(i) == null || slicedBuffer.get(i).buffer == null) {
                slicedBuffer.remove(i);
                i--;
                Log.d(TAG, "IMGBufferSize:" + slicedBuffer.size());
            }
        }

        Log.d(TAG,"moving images");
        //Log.d(TAG,"moved images:"+slicedBuffer.size());
        hdrxProcessor.start(
                dngFile,
                imageFile,
                ParseExif.parse(captureResult, captureRequest),
                burstShakiness,
                slicedBuffer,
                exposures,
                imageFormat,
                cameraRotation,
                characteristics,
                captureResult,
                captureRequest,
                processingCallback
        );
        slicedBuffer.clear();
    }

    public void processStart(int imageFormat, CameraCharacteristics characteristics, CaptureResult captureResult, CaptureRequest captureRequest, int cameraRotation) {
        super.processStart(imageFormat, characteristics, captureResult, captureRequest, cameraRotation);
        String base = ImagePath.newImageBaseName();
        Path dngFile = ImagePath.getImageFilePath(base, "dng");
        Path jpgFile = ImagePath.getImageFilePath(base, "");
        if (continuousMode == null) continuousMode = PhotonCamera.getSettings().selectedMode;
        if (continuousEnded) throw new IllegalStateException("Continuous saver is retiring");
        switch (continuousMode) {
            case UNLIMITED:
                mUnlimitedProcessor.configure(PhotonCamera.getSettings().rawSaver);
                mUnlimitedProcessor.unlimitedStart(
                        dngFile,
                        jpgFile,
                        ParseExif.parse(captureResult, captureRequest),
                        characteristics,
                        captureResult,
                        captureRequest,
                        cameraRotation,
                        processingCallback
                );
                break;
            case RAWVIDEO:
                mRawVideoProcessor.videoStart(
                        ImagePath.getNewVideoFolderPath(),
                        ParseExif.parse(captureResult, captureRequest),
                        characteristics,
                        captureResult,
                        captureRequest,
                        cameraRotation,
                        processingCallback
                );
                break;
        }
    }

    public void videoCaptureResult(CaptureResult result) {
        mRawVideoProcessor.videoCaptureResult(result);
    }

    public void processEnd() {
        continuousEnded = true;
        if (continuousMode == null) return;
        switch (continuousMode){
            case UNLIMITED:
                mUnlimitedProcessor.unlimitedEnd();
                break;
            case RAWVIDEO:
                mRawVideoProcessor.videoEnd();
                break;
        }
    }
}
