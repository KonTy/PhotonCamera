package com.particlesdevs.photoncamera.processing.processor;

import android.app.Application;
import android.graphics.Point;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.util.Size;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.RawCaptureOwner;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.processing.render.Parameters;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.util.FlacAudioRecorder;
import com.particlesdevs.photoncamera.util.McrawWriter;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class,
        instrumentedPackages = {"com.particlesdevs.photoncamera.processing", "com.particlesdevs.photoncamera.util"},
        shadows = {RawVideoStartTest.AudioBoundary.class, RawVideoStartTest.ContainerBoundary.class,
                RawVideoStartTest.MetadataBoundary.class})
public class RawVideoStartTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Object previousApplication, previousPreferences;
    private Gyro gyro;
    private SettingsManager manager;
    private CameraCharacteristics characteristics;
    private static McrawWriter writer;
    private static AtomicInteger opened;

    @Implements(value = FlacAudioRecorder.class, isInAndroidSdk = false)
    public static class AudioBoundary {
        int pcmStarts, fileStarts, stops;
        boolean captureClock;
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected boolean start(FlacAudioRecorder.PcmSink sink) {
            assertNotNull(sink);
            pcmStarts++;
            return true;
        }
        @Implementation protected boolean start(String path) {
            assertTrue(path.endsWith("RAW_MIC.flac"));
            fileStarts++;
            return true;
        }
        @Implementation protected boolean start(String path, boolean clockEnabled) {
            captureClock = clockEnabled;
            return start(path);
        }
        @Implementation protected void stop() { stops++; }
        @Implementation protected JSONObject getClockMetadata() throws JSONException {
            assertTrue(stops > 0);
            return new JSONObject()
                    .put("timebase", "CLOCK_BOOTTIME")
                    .put("sampleRate", 48000)
                    .put("channels", 2)
                    .put("pcmFramesWritten", 0)
                    .put("clockPollingEnabled", captureClock)
                    .put("hardwareClockAnchorsAvailable", false)
                    .put("recordingFailed", false)
                    .put("fileSampleZeroMappingVerified", false);
        }
    }

    @Implements(value = McrawWriter.class, isInAndroidSdk = false)
    public static class ContainerBoundary {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static McrawWriter openUnique(Path requested, String metadata) {
            assertNotNull(metadata);
            opened.incrementAndGet();
            return writer;
        }
    }

    @Implements(value = Parameters.class, isInAndroidSdk = false)
    public static class MetadataBoundary {
        @Implementation protected void FillConstParameters(CameraCharacteristics chars, Point size) {}
        @Implementation protected void FillDynamicParameters(CaptureResult result, CaptureRequest request, int iso) {}
    }

    @Before public void initialiseApplicationAndDescriptorBoundaries() {
        previousApplication = ReflectionHelpers.getStaticField(PhotonCamera.class, "sPhotonCamera");
        PhotonCamera application = mock(PhotonCamera.class);
        when(application.getResources()).thenReturn(RuntimeEnvironment.getApplication().getResources());
        Settings settings = mock(Settings.class);
        settings.mCameraID = "0";
        gyro = mock(Gyro.class);
        ReflectionHelpers.setField(application, "mSettings", settings);
        ReflectionHelpers.setField(application, "mGyro", gyro);
        ReflectionHelpers.setStaticField(PhotonCamera.class, "sPhotonCamera", application);
        previousPreferences = ReflectionHelpers.getStaticField(PreferenceKeys.class, "preferenceKeys");
        manager = new SettingsManager(RuntimeEnvironment.getApplication());
        ReflectionHelpers.setField(application, "mSettingsManager", manager);
        PreferenceKeys.initialise(manager);
        manager.set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_FPS_PREVIEW, "2");
        opened = new AtomicInteger();
        writer = mock(McrawWriter.class);
        characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)).thenReturn(new Size(4, 4));
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE))
                .thenReturn(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME);
    }

    @After public void restoreApplication() {
        try {
            RawCaptureOwner lease = ReflectionHelpers.getStaticField(RawCaptureOwner.class, "current");
            if (lease != null) {
                lease.retire();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (lease.state() != RawCaptureOwner.State.RETIRED
                        && lease.state() != RawCaptureOwner.State.FAILED && System.nanoTime() < deadline)
                    Thread.yield();
                assertTrue(lease.state() == RawCaptureOwner.State.RETIRED
                        || lease.state() == RawCaptureOwner.State.FAILED);
                ReflectionHelpers.setStaticField(RawCaptureOwner.class, "current", null);
            }
        } finally {
            ReflectionHelpers.setStaticField(PreferenceKeys.class, "preferenceKeys", previousPreferences);
            ReflectionHelpers.setStaticField(PhotonCamera.class, "sPhotonCamera", previousApplication);
        }
    }

    private void startFresh(String format, boolean partialFailure) throws Exception {
        manager.set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_RAWVIDEO_CONTAINER, format);
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        Path requested = temporary.getRoot().toPath().resolve("VID_fresh");
        assertNull(ReflectionHelpers.getField(processor, "rawAudioRecorder"));
        if (partialFailure) doThrow(new IllegalStateException("fixture gyro start failed"))
                .when(gyro).startVideoRecording(any(), anyDouble());
        CountDownLatch retired = new CountDownLatch(1);
        RawCaptureOwner lease = RawCaptureOwner.acquire(error -> fail(error.toString()));
        assertNotNull(lease);
        assertTrue(lease.bind(new Object(), () -> {
            processor.videoEnd();
            retired.countDown();
        }));
        try {
            try {
                assertTrue(lease.start(() -> processor.videoStart(requested, null, characteristics,
                        mock(CaptureResult.class), mock(CaptureRequest.class), 0, null)));
                assertFalse(partialFailure);
            } catch (IllegalStateException expected) {
                if (!partialFailure) throw expected;
                assertEquals("fixture gyro start failed", expected.getMessage());
            }
            lease.retire();
            assertTrue(retired.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (lease.state() != RawCaptureOwner.State.RETIRED && System.nanoTime() < deadline) Thread.yield();
            assertEquals(RawCaptureOwner.State.RETIRED, lease.state());
            assertFalse(RawCaptureOwner.busy());
            FlacAudioRecorder audio = ReflectionHelpers.getField(processor, "rawAudioRecorder");
            AudioBoundary boundary = Shadow.extract(audio);
            assertEquals(1, boundary.stops);
            assertEquals(PreferenceKeys.CONTAINER_MCRAW.equals(format) ? 1 : 0, boundary.pcmStarts);
            assertEquals(PreferenceKeys.CONTAINER_MCRAW.equals(format) ? 0 : 1, boundary.fileStarts);
            if (PreferenceKeys.CONTAINER_MCRAW.equals(format)) {
                assertEquals(1, opened.get());
                assertEquals(Integer.valueOf(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME),
                        ReflectionHelpers.getField(processor, "mcrawTimestampSource"));
                verify(writer).close();
                verify(gyro).stopVideoRecordingForContainer();
            } else {
                assertTrue(Files.isDirectory(requested));
                assertEquals(PreferenceKeys.CONTAINER_DNG.equals(format), Files.isDirectory(requested.resolve(".dng")));
                verify(gyro).stopVideoRecording();
            }
            assertNull(ReflectionHelpers.getField(processor, "writeExecutor"));
            assertNull(ReflectionHelpers.getField(processor, "mcrawEncodeExecutor"));
        } finally {
            lease.retire();
        }
    }

    @Test public void freshMcrawStartCreatesCommonAudioBeforePcmAdmission() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_MCRAW, false);
    }
    @Test public void freshDngStartCreatesAudioAfterNewDirectoryReservation() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_DNG, false);
    }
    @Test public void freshZipStartCreatesAudioAfterNewDirectoryReservation() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_ZIP, false);
    }
    @Test public void partialMcrawStartStillDrainsContainerAudioAndGyro() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_MCRAW, true);
    }
    @Test public void partialDngStartStillDrainsAudioAndGyro() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_DNG, true);
    }
    @Test public void partialZipStartStillDrainsAudioAndGyro() throws Exception {
        startFresh(PreferenceKeys.CONTAINER_ZIP, true);
    }

    @Test public void freshStartClearsFailureFromACompletedPriorRetirement() throws Exception {
        manager.set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_RAWVIDEO_CONTAINER,
                PreferenceKeys.CONTAINER_DNG);
        RawVideoProcessor processor = new RawVideoProcessor(mock(ProcessingEventsListener.class));
        AtomicReference<RuntimeException> failure =
                ReflectionHelpers.getField(processor, "finalizationFailure");
        failure.set(new IllegalStateException("fixture retired recording failure"));
        Path requested = temporary.getRoot().toPath().resolve("VID_retry");

        processor.videoStart(requested, null, characteristics, mock(CaptureResult.class),
                mock(CaptureRequest.class), 0, null);
        assertNull(failure.get());
        processor.videoEnd();

        assertNull(failure.get());
        assertNull(ReflectionHelpers.getField(processor, "writeExecutor"));
        verify(gyro).stopVideoRecording();
        FlacAudioRecorder audio = ReflectionHelpers.getField(processor, "rawAudioRecorder");
        AudioBoundary boundary = Shadow.extract(audio);
        assertEquals(1, boundary.stops);
    }
}
