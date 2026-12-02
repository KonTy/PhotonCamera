package com.particlesdevs.photoncamera.processing;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.graphics.ImageFormat;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.GyroBurst;
import com.particlesdevs.photoncamera.processing.encoder.ImageFormatConfig;
import com.particlesdevs.photoncamera.processing.processor.HdrxProcessor;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ExternalStillOutputTest {
    @Test public void hdrxExternalStillUsesPrivateBaseAndSuppressesDng() throws Exception {
        Settings settings = mock(Settings.class);
        settings.alignAlgorithm = 7;
        settings.rawSaver = ImageFormatConfig.SAVE_RAW_ONLY;
        settings.selectedMode = CameraMode.PHOTO;
        Path base = java.nio.file.Paths.get("private-external", "capture");
        ArrayList<ImageFrame> previous = SaverImplementation.IMAGE_BUFFER;
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
             MockedStatic<ParseExif> exif = mockStatic(ParseExif.class);
             MockedConstruction<HdrxProcessor> processors =
                     mockConstruction(HdrxProcessor.class)) {
            app.when(PhotonCamera::getSettings).thenReturn(settings);
            ParseExif.ExifData metadata = mock(ParseExif.ExifData.class);
            exif.when(() -> ParseExif.parse(any(), any())).thenReturn(metadata);
            DefaultSaver saver = new DefaultSaver(mock(ProcessingEventsListener.class));
            saver.externalStillBasePath = base;
            saver.frameCount = 1;
            saver.bufferLock = false;
            ImageFrame frame = mock(ImageFrame.class);
            frame.buffer = ByteBuffer.allocateDirect(2);
            SaverImplementation.IMAGE_BUFFER = new ArrayList<>(List.of(frame));

            saver.runRaw(ImageFormat.RAW_SENSOR, mock(CameraCharacteristics.class),
                    mock(CaptureResult.class), mock(CaptureRequest.class),
                    new ArrayList<GyroBurst>(), 90, new HashMap<>());

            HdrxProcessor processor = processors.constructed().get(0);
            verify(processor).configure(7, ImageFormatConfig.SAVE_JPEG, CameraMode.PHOTO);
            org.mockito.ArgumentCaptor<Path> dng = org.mockito.ArgumentCaptor.forClass(Path.class);
            org.mockito.ArgumentCaptor<Path> still = org.mockito.ArgumentCaptor.forClass(Path.class);
            verify(processor).start(dng.capture(), still.capture(), same(metadata),
                    org.mockito.ArgumentMatchers.<ArrayList<GyroBurst>>any(),
                    org.mockito.ArgumentMatchers.<ArrayList<ImageFrame>>any(),
                    any(HashMap.class), anyInt(), anyInt(), any(), any(), any(), any());
            assertNull(dng.getValue());
            org.junit.Assert.assertEquals(base, still.getValue());
        } finally {
            SaverImplementation.IMAGE_BUFFER = previous;
        }
    }

    @Test public void panoramaOverrideConfiguresResolvedJpegWithoutMutatingSavePreference()
            throws Exception {
        Settings settings = mock(Settings.class);
        settings.alignAlgorithm = 5;
        settings.rawSaver = ImageFormatConfig.SAVE_RAW_ONLY;
        settings.selectedMode = CameraMode.PANORAMA;
        ArrayList<ImageFrame> previous = SaverImplementation.IMAGE_BUFFER;
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
             MockedStatic<ParseExif> exif = mockStatic(ParseExif.class);
             MockedConstruction<HdrxProcessor> processors =
                     mockConstruction(HdrxProcessor.class)) {
            app.when(PhotonCamera::getSettings).thenReturn(settings);
            exif.when(() -> ParseExif.parse(any(), any()))
                    .thenReturn(mock(ParseExif.ExifData.class));
            DefaultSaver saver = new DefaultSaver(mock(ProcessingEventsListener.class));
            saver.forcedStillSaveMode = ImageFormatConfig.SAVE_JPEG;
            saver.frameCount = 1;
            saver.bufferLock = false;
            ImageFrame frame = mock(ImageFrame.class);
            frame.buffer = ByteBuffer.allocateDirect(2);
            SaverImplementation.IMAGE_BUFFER = new ArrayList<>(List.of(frame));

            saver.runRaw(ImageFormat.RAW_SENSOR, mock(CameraCharacteristics.class),
                    mock(CaptureResult.class), mock(CaptureRequest.class),
                    new ArrayList<GyroBurst>(), 0, new HashMap<>());

            HdrxProcessor processor = processors.constructed().get(0);
            verify(processor).configureResolved(
                    5, ImageFormatConfig.SAVE_JPEG, CameraMode.PANORAMA);
            verify(processor, never()).configure(anyInt(), anyInt(), any());
            org.junit.Assert.assertEquals(
                    ImageFormatConfig.SAVE_RAW_ONLY, settings.rawSaver);
        } finally {
            SaverImplementation.IMAGE_BUFFER = previous;
        }
    }
}
