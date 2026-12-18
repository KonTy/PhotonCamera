package com.particlesdevs.photoncamera.processing;

import android.graphics.ImageFormat;
import com.particlesdevs.photoncamera.util.Log;

public class ImageSaverSelector {
    private final JPEGSaver JPEGSaver;
    private final YUVSaver YUVSaver;
    private final RAW16Saver RAW16Saver;

    private static final String TAG = "ImageSaverSelector";

    ImageSaverSelector(ProcessingEventsListener listener) {
        JPEGSaver = new JPEGSaver(listener);
        YUVSaver = new YUVSaver(listener);
        RAW16Saver = new RAW16Saver(listener);
    }

    public SaverImplementation getImageSaver(int format, SaverImplementation saverImplementation) {
        switch (format) {
            case ImageFormat.JPEG:
            case com.particlesdevs.photoncamera.capture.UltraHdrOutput.JPEG_R:
                saverImplementation = JPEGSaver;
                //saverImplementation = new JPEGSaver(saverImplementation.processingEventsListener);
                break;

            case ImageFormat.YUV_420_888:
                saverImplementation = YUVSaver;
                //saverImplementation = new YUVSaver(saverImplementation.processingEventsListener);
                break;

            case ImageFormat.RAW10:
            case ImageFormat.RAW_SENSOR:
                Log.d(TAG, "Selected RAW16Saver for format: " + format);
                saverImplementation = RAW16Saver;
                //saverImplementation = new RAW16Saver(saverImplementation.processingEventsListener);
                break;

            default:
                Log.e(TAG, "Cannot save image, unexpected image format:" + format);
                break;
        }
        return saverImplementation;
    }
}
