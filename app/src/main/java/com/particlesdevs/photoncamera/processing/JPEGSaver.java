package com.particlesdevs.photoncamera.processing;

import android.media.Image;

import com.particlesdevs.photoncamera.app.PhotonCamera;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public class JPEGSaver extends DefaultSaver {
    private static final String TAG = "JPEGSaver";
    public JPEGSaver(ProcessingEventsListener processingEventsListener) {
        super(processingEventsListener);
    }

    public void addImage(Image image) {
        ByteBuffer buffer = image.getPlanes()[0].getBuffer();
        try {
            if (frameCount == 1) {
                byte[] bytes = new byte[buffer.remaining()];
                Path jpgPath = stillJpegOutputPath();
                frames().clear();
                buffer.get(bytes);
                Files.write(jpgPath, bytes);
                image.close();
                processingEventsListener.onProcessingFinished("JPEG: Single Frame, Not Processed!");
                processingEventsListener.notifyImageSavedStatus(true, jpgPath);
                return;
            }
            frames().add(getFrame(image));
            byte[] bytes = new byte[buffer.remaining()];
            if (frames().size() == PhotonCamera.getCaptureController().mMeasuredFrameCnt) {
                Path jpgPath = stillJpegOutputPath();
                buffer.duplicate().get(bytes);
                Files.write(jpgPath, bytes);

//                hdrxProcessor.start(dngFile, jpgFile, frames(), mImage.getFormat(),
//                        CaptureController.mCameraCharacteristics, CaptureController.mCaptureResult,
//                        () -> clearImageReader(mReader));

                frames().clear();
            }
        } catch (IOException | RuntimeException e) {
            android.util.Log.e(TAG, "JPEG save failed", e);
            image.close();
            processingEventsListener.onProcessingError("JPEG save failed");
            processingEventsListener.notifyImageSavedStatus(false, null);
        }
    }
}
