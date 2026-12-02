package com.particlesdevs.photoncamera.processing;

import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.media.Image;
import com.particlesdevs.photoncamera.util.Log;

import com.particlesdevs.photoncamera.app.PhotonCamera;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public class YUVSaver extends DefaultSaver{
    private static final String TAG = "YUVSaver";
    public YUVSaver(ProcessingEventsListener processingEventsListener) {
        super(processingEventsListener);
    }

    public void addImage(Image image) {
        if (frameCount == 1) {
            saveRecoveryJpeg(image);
            return;
        }
        Log.d(TAG, "start buffersize:" + IMAGE_BUFFER.size());
        IMAGE_BUFFER.add(getFrame(image));
        if (IMAGE_BUFFER.size() == PhotonCamera.getCaptureController().mMeasuredFrameCnt) {

//            hdrxProcessor.start(dngFile, jpgFile, IMAGE_BUFFER, mImage.getFormat(),
//                        CaptureController.mCameraCharacteristics, CaptureController.mCaptureResult,
//                        () -> clearImageReader(mReader));

            IMAGE_BUFFER.clear();
        }
    }

    private void saveRecoveryJpeg(Image image) {
        Path jpegPath = null;
        try {
            byte[] nv21 = toNv21(image);
            YuvImage yuv = new YuvImage(nv21, ImageFormat.NV21,
                    image.getWidth(), image.getHeight(), null);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            if (!yuv.compressToJpeg(new Rect(0, 0, image.getWidth(), image.getHeight()),
                    ImageSaver.JPG_QUALITY, output)) {
                throw new IOException("YUV JPEG compression failed");
            }
            jpegPath = stillJpegOutputPath();
            Files.write(jpegPath, output.toByteArray());
            processingEventsListener.onProcessingFinished("YUV recovery capture saved");
            processingEventsListener.notifyImageSavedStatus(true, jpegPath);
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException error) {
            Log.e(TAG, "YUV recovery JPEG failed", error);
            processingEventsListener.onProcessingError("YUV save failed");
            processingEventsListener.notifyImageSavedStatus(false, jpegPath);
        } finally {
            IMAGE_BUFFER.clear();
            image.close();
        }
    }

    static byte[] toNv21(Image image) {
        if (image.getFormat() != ImageFormat.YUV_420_888 || image.getPlanes().length < 3) {
            throw new IllegalArgumentException("Expected YUV_420_888");
        }
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0) {
            throw new IllegalArgumentException("Invalid YUV dimensions");
        }
        byte[] nv21 = new byte[width * height * 3 / 2];
        copyLuma(image.getPlanes()[0], width, height, nv21);
        copyChroma(image.getPlanes()[1], image.getPlanes()[2], width, height, nv21);
        return nv21;
    }

    private static void copyLuma(Image.Plane plane, int width, int height, byte[] output) {
        ByteBuffer source = plane.getBuffer();
        int rowStride = plane.getRowStride();
        int pixelStride = plane.getPixelStride();
        if (rowStride <= 0 || pixelStride <= 0) throw new IllegalArgumentException("Invalid Y plane");
        int target = 0;
        for (int row = 0; row < height; row++) {
            int base = row * rowStride;
            for (int column = 0; column < width; column++) {
                output[target++] = source.get(base + column * pixelStride);
            }
        }
    }

    private static void copyChroma(Image.Plane uPlane, Image.Plane vPlane,
                                   int width, int height, byte[] output) {
        ByteBuffer u = uPlane.getBuffer();
        ByteBuffer v = vPlane.getBuffer();
        int uRowStride = uPlane.getRowStride();
        int vRowStride = vPlane.getRowStride();
        int uPixelStride = uPlane.getPixelStride();
        int vPixelStride = vPlane.getPixelStride();
        if (uRowStride <= 0 || vRowStride <= 0 || uPixelStride <= 0 || vPixelStride <= 0) {
            throw new IllegalArgumentException("Invalid UV planes");
        }
        int target = width * height;
        for (int row = 0; row < height / 2; row++) {
            int uBase = row * uRowStride;
            int vBase = row * vRowStride;
            for (int column = 0; column < width / 2; column++) {
                output[target++] = v.get(vBase + column * vPixelStride);
                output[target++] = u.get(uBase + column * uPixelStride);
            }
        }
    }
}
