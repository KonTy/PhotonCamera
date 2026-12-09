package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.net.Uri;
import android.os.Looper;
import android.provider.MediaStore;
import android.media.Image;
import android.media.ImageReader;

import androidx.fragment.app.Fragment;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.ProcessingEventsListener;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.ui.SplashActivity;
import com.particlesdevs.photoncamera.util.SecureCameraHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraLauncherRoutingTest {
    // CameraActivity is singleTask, so only the reorder flag is needed to reuse the one camera.
    private static final int REUSE_FLAGS = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT;
    private static final int URI_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;
    private static final Uri OUTPUT = Uri.parse("content://routing.fixture/output");
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<SecureCameraHelper> security;
    private Settings settings;
    private ActivityController<CameraActivity> camera;
    private final CaptureController captureOwner = mock(CaptureController.class);
    private boolean locked;

    @Before public void setUp() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        settings = mock(Settings.class);
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(PhotonCamera::getCaptureController).thenReturn(captureOwner);
        preferences = mockStatic(PreferenceKeys.class);
        security = mockStatic(SecureCameraHelper.class, CALLS_REAL_METHODS);
        security.when(() -> SecureCameraHelper.isDeviceLocked(any())).thenAnswer(call -> locked);
    }

    @After public void tearDown() {
        try {
            if (camera != null) camera.pause().stop().destroy();
        } finally {
            security.close();
            preferences.close();
            app.close();
        }
    }

    @Test public void plainLauncherReordersExistingCameraWithoutClearingOtherScreens() {
        ComponentName splashComponent =
                new ComponentName(RuntimeEnvironment.getApplication(), SplashActivity.class);
        Intent source = launcher().setComponent(splashComponent).setFlags(0x10200000);
        Intent next = route(source, null);
        assertEquals(new ComponentName(RuntimeEnvironment.getApplication(), CameraActivity.class),
                next.getComponent());
        assertEquals(Intent.ACTION_MAIN, next.getAction());
        assertTrue(next.hasCategory(Intent.CATEGORY_LAUNCHER));
        assertEquals(REUSE_FLAGS, next.getFlags());
        assertEquals(0, next.getFlags() & (Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
        assertEquals(0x10200000, source.getFlags());
        assertEquals(splashComponent, source.getComponent());
    }

    @Test public void externalActionsKeepSeparateRoutingAndCompleteUriPayload() {
        for (String action : new String[]{MediaStore.ACTION_IMAGE_CAPTURE,
                MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA,
                SecureCameraHelper.ACTION_IMAGE_CAPTURE_SECURE,
                SecureCameraHelper.ACTION_STILL_IMAGE_CAMERA_SECURE}) {
            Intent source = new Intent(action).setDataAndType(OUTPUT, "image/jpeg")
                    .putExtra(MediaStore.EXTRA_OUTPUT, OUTPUT)
                    .putExtra("synthetic_option", 7)
                    .addFlags(URI_FLAGS | Intent.FLAG_ACTIVITY_FORWARD_RESULT
                            | Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            source.setClipData(ClipData.newRawUri("synthetic output", OUTPUT));
            Intent next = route(source, null);
            assertEquals(action, next.getAction());
            assertEquals(OUTPUT, next.getData());
            assertEquals("image/jpeg", next.getType());
            assertEquals(OUTPUT, next.getClipData().getItemAt(0).getUri());
            assertEquals(OUTPUT, next.getParcelableExtra(MediaStore.EXTRA_OUTPUT));
            assertEquals(7, next.getIntExtra("synthetic_option", -1));
            assertEquals(URI_FLAGS | Intent.FLAG_ACTIVITY_FORWARD_RESULT
                    | Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP | REUSE_FLAGS, next.getFlags());
            assertEquals(0, next.getFlags() & (Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
            assertNotEquals(0, source.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
        }
    }

    @Test public void externalImageCaptureUsesSessionLocalPhotoWithoutPersistingIt() {
        preferences.when(PreferenceKeys::getCameraModeOrdinal)
                .thenReturn(com.particlesdevs.photoncamera.api.CameraMode.VIDEO.ordinal());
        settings.selectedMode = com.particlesdevs.photoncamera.api.CameraMode.VIDEO;

        createCamera(route(new Intent(MediaStore.ACTION_IMAGE_CAPTURE), null));

        assertEquals(com.particlesdevs.photoncamera.api.CameraMode.PHOTO,
                settings.selectedMode);
        preferences.verify(() -> PreferenceKeys.setCameraModeOrdinal(anyInt()), never());
    }

    @Test public void successfulExternalCaptureCopiesFixtureToCallerOutputAndReturnsOk()
            throws Exception {
        File directory = new File(RuntimeEnvironment.getApplication().getCacheDir(),
                "external-capture");
        Path source = writeJpegFixture(directory.toPath().resolve("fixture.jpg"),
                640, 480);
        Uri output = Uri.parse("content://routing.fixture/caller-output.jpg");
        ComponentName caller = new ComponentName("fixture.caller", "fixture.caller.Capture");
        Intent external = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .setDataAndType(output, "image/jpeg")
                .putExtra(MediaStore.EXTRA_OUTPUT, output)
                .addFlags(URI_FLAGS);
        CameraActivity activity = createCamera(route(external, caller));
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        shadowOf(activity.getContentResolver()).registerOutputStream(output, destination);
        Path raw = directory.toPath().resolve("fixture.dng");
        Files.write(raw, new byte[]{1, 2, 3});
        CameraFragment fragment = new CameraFragment();
        fragment.activity = activity;
        shadowOf(activity).clearBroadcastIntents();

        fragment.handleSavedStill(true, raw);
        assertFalse(activity.isFinishing());
        Path privateOutput = deliverJpegThroughRealSaver(activity, fragment, source);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(activity.isFinishing());
        assertEquals(Activity.RESULT_OK, shadowOf(activity).getResultCode());
        Intent result = shadowOf(activity).getResultIntent();
        assertNotNull(result);
        assertEquals(output, result.getData());
        assertArrayEquals(Files.readAllBytes(source), destination.toByteArray());
        assertFalse(Files.exists(privateOutput));
        assertTrue(shadowOf(activity).getBroadcastIntents().stream()
                .noneMatch(intent -> Intent.ACTION_MEDIA_SCANNER_SCAN_FILE.equals(intent.getAction())));
    }

    @Test public void successfulExternalCaptureWithoutOutputReturnsBoundedThumbnail()
            throws Exception {
        Path source = writeJpegFixture(
                RuntimeEnvironment.getApplication().getCacheDir().toPath()
                        .resolve("external-capture-thumbnail.jpg"), 640, 480);
        CameraActivity activity = createCamera(route(
                new Intent(MediaStore.ACTION_IMAGE_CAPTURE), null));
        CameraFragment fragment = new CameraFragment();
        fragment.activity = activity;

        deliverJpegThroughRealSaver(activity, fragment, source);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(activity.isFinishing());
        assertEquals(Activity.RESULT_OK, shadowOf(activity).getResultCode());
        android.os.Parcelable data = shadowOf(activity).getResultIntent().getParcelableExtra("data");
        assertTrue(data instanceof Bitmap);
        Bitmap thumbnail = (Bitmap) data;
        assertTrue(thumbnail.getWidth() <= 320);
        assertTrue(thumbnail.getHeight() <= 320);
    }

    @Test public void failedExternalCaptureReturnsCanceledExactlyOnce() {
        CameraActivity activity = createCamera(route(
                new Intent(MediaStore.ACTION_IMAGE_CAPTURE), null));
        CameraFragment fragment = new CameraFragment();
        fragment.activity = activity;
        fragment.handleSavedStill(false, null);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(activity.isFinishing());
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).getResultCode());
        assertNull(shadowOf(activity).getResultIntent());
        fragment.handleSavedStill(false, null);
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).getResultCode());
    }

    @Test public void failedCallerOutputClearsPrivateSaverWorkspace() throws Exception {
        Path source = writeJpegFixture(
                RuntimeEnvironment.getApplication().getCacheDir().toPath()
                        .resolve("external-capture-write-failure.jpg"), 320, 240);
        Uri output = Uri.parse("content://routing.fixture/write-failure.jpg");
        CameraActivity activity = createCamera(route(
                new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, output), null));
        shadowOf(activity.getContentResolver()).registerOutputStream(output,
                new ByteArrayOutputStream() {
                    @Override public void write(byte[] buffer, int offset, int length) {
                        throw new IllegalStateException("synthetic provider write failure");
                    }
                });
        CameraFragment fragment = new CameraFragment();
        fragment.activity = activity;

        Path privateOutput = deliverJpegThroughRealSaver(activity, fragment, source);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(activity.isFinishing());
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).getResultCode());
        assertFalse(Files.exists(privateOutput));
        assertFalse(Files.exists(privateOutput.getParent()));
    }

    @Test public void destroyingExternalCaptureActivityClearsPendingPrivateWorkspace()
            throws Exception {
        CameraActivity activity = createCamera(route(
                new Intent(MediaStore.ACTION_IMAGE_CAPTURE), null));
        Path base = activity.beginExternalStillCapture();
        assertNotNull(base);
        Path pending = java.nio.file.Paths.get(base + ".jpg");
        Files.createDirectories(pending.getParent());
        Files.write(pending, new byte[]{1, 2, 3});

        camera.destroy();
        camera = null;

        assertFalse(Files.exists(pending));
        assertFalse(Files.exists(pending.getParent()));
    }

    @Test public void launcherShapedPayloadsAndDistinctTaskRequestsAreNotPlainLaunchers() {
        Intent clippedLauncher = launcher();
        clippedLauncher.setClipData(ClipData.newRawUri("synthetic output", OUTPUT));
        Intent[] requests = {
                launcher().setData(OUTPUT),
                launcher().setType("image/jpeg"),
                clippedLauncher,
                launcher().putExtra(SecureCameraHelper.EXTRA_SECURE_SESSION, true),
                launcher().addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT),
                launcher().addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT),
                launcher().addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
                new Intent(Intent.ACTION_MAIN),
                new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
        };
        assertFalse(SplashActivity.isPlainLauncherIntent(null));
        for (Intent request : requests) {
            assertFalse(SplashActivity.isPlainLauncherIntent(request));
            assertEquals(REUSE_FLAGS, route(request, null).getFlags() & REUSE_FLAGS);
        }
    }

    @Test public void resultCallerIsForwardedEvenForAnOtherwisePlainLauncherIntent() {
        ComponentName caller = new ComponentName("fixture.caller", "fixture.caller.Capture");
        Intent next = route(launcher(), caller);
        assertEquals(Intent.FLAG_ACTIVITY_FORWARD_RESULT, next.getFlags());
        assertEquals(0, next.getFlags() & REUSE_FLAGS);
    }

    @Test public void splashNewIntentUsesTheNewRouteAndFinishesWithoutMutatingEitherSource() {
        Intent initial = new Intent(SecureCameraHelper.ACTION_STILL_IMAGE_CAMERA_SECURE);
        ActivityController<SplashActivity> splash = Robolectric.buildActivity(SplashActivity.class, initial);
        try {
            splash.create();
            assertEquals(initial.getAction(), shadowOf(splash.get()).getNextStartedActivity().getAction());
            Intent incoming = launcher().setFlags(0x10200000);
            splash.newIntent(incoming);
            Intent next = shadowOf(splash.get()).getNextStartedActivity();
            assertEquals(REUSE_FLAGS, next.getFlags());
            assertSame(incoming, splash.get().getIntent());
            assertTrue(splash.get().isFinishing());
            assertEquals(0x10200000, incoming.getFlags());
            assertEquals(SecureCameraHelper.ACTION_STILL_IMAGE_CAMERA_SECURE, initial.getAction());
        } finally {
            splash.destroy();
        }
    }

    @Test public void repeatedLauncherDeliveryPreservesActivityFragmentCaptureIntentAndResult() {
        Intent external = new Intent(MediaStore.ACTION_IMAGE_CAPTURE)
                .setDataAndType(OUTPUT, "image/jpeg")
                .putExtra(MediaStore.EXTRA_OUTPUT, OUTPUT).addFlags(URI_FLAGS);
        external.setClipData(ClipData.newRawUri("synthetic output", OUTPUT));
        CameraActivity activity = createCamera(external);
        Intent ownedIntent = activity.getIntent();
        Fragment ownedFragment = new Fragment();
        activity.getSupportFragmentManager().beginTransaction()
                .add(R.id.container, ownedFragment, "retained-owner").commitNow();
        Intent result = new Intent().setData(OUTPUT);
        activity.setResult(Activity.RESULT_OK, result);
        for (int i = 0; i < 160; i++) {
            camera.pause().stop();
            camera.newIntent(launcher().addFlags(REUSE_FLAGS));
            camera.start().resume();
            assertSame(activity, camera.get());
            assertFalse(activity.isDestroyed());
            assertSame(ownedIntent, activity.getIntent());
            assertSame(ownedFragment, activity.getSupportFragmentManager()
                    .findFragmentByTag("retained-owner"));
            assertEquals(Activity.RESULT_OK, shadowOf(activity).getResultCode());
            assertSame(result, shadowOf(activity).getResultIntent());
        }
        assertEquals(OUTPUT, activity.getIntent().getParcelableExtra(MediaStore.EXTRA_OUTPUT));
        assertEquals(URI_FLAGS, activity.getIntent().getFlags() & URI_FLAGS);
        assertSame(captureOwner, PhotonCamera.getCaptureController());
        verifyNoInteractions(captureOwner);
    }

    @Test public void launcherResumeCannotExposeUnlockedStateOverALockedKeyguard() {
        CameraActivity activity = createCamera(launcher());
        Intent ownedIntent = activity.getIntent();
        assertFalse(activity.isSecureSession());
        locked = true;
        camera.newIntent(launcher().addFlags(REUSE_FLAGS));
        assertTrue(activity.isSecureSession());
        assertSame(ownedIntent, activity.getIntent());
        verifyNoInteractions(captureOwner);
    }

    @Test public void secureSessionIntentSurvivesLauncherResumeAndNormalUnlockStillWorks() {
        locked = true;
        CameraActivity activity = createCamera(
                new Intent(SecureCameraHelper.ACTION_IMAGE_CAPTURE_SECURE)
                        .putExtra(MediaStore.EXTRA_OUTPUT, OUTPUT));
        Intent ownedIntent = activity.getIntent();
        camera.newIntent(launcher().addFlags(REUSE_FLAGS));
        assertTrue(activity.isSecureSession());
        assertSame(ownedIntent, activity.getIntent());
        locked = false;
        camera.pause().resume();
        assertFalse(activity.isSecureSession());
        assertSame(ownedIntent, activity.getIntent());
        verifyNoInteractions(captureOwner);
    }

    @Test public void nonLauncherNewIntentStillUpdatesExternalIntentAndSecurePolicy() {
        CameraActivity activity = createCamera(launcher());
        Intent secure = new Intent(SecureCameraHelper.ACTION_STILL_IMAGE_CAMERA_SECURE)
                .setDataAndType(OUTPUT, "image/jpeg")
                .putExtra(MediaStore.EXTRA_OUTPUT, OUTPUT).addFlags(URI_FLAGS);
        secure.setClipData(ClipData.newRawUri("synthetic output", OUTPUT));
        camera.newIntent(secure);
        assertSame(secure, activity.getIntent());
        assertTrue(activity.isSecureSession());
        Intent ordinaryExternal = new Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        camera.newIntent(ordinaryExternal);
        assertSame(ordinaryExternal, activity.getIntent());
        assertFalse(activity.isSecureSession());
        verifyNoInteractions(captureOwner);
    }

    private CameraActivity createCamera(Intent intent) {
        camera = Robolectric.buildActivity(CameraActivity.class, intent).setup();
        return camera.get();
    }

    private static Intent launcher() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    }

    private static Path writeJpegFixture(Path path, int width, int height) throws Exception {
        Files.createDirectories(path.getParent());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(18, 94, 173));
        try (FileOutputStream output = new FileOutputStream(path.toFile())) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output));
        } finally {
            bitmap.recycle();
        }
        return path;
    }

    private static Path deliverJpegThroughRealSaver(
            CameraActivity activity, CameraFragment fragment, Path jpeg) throws Exception {
        Path base = activity.beginExternalStillCapture();
        assertNotNull(base);
        assertTrue(base.startsWith(activity.getCacheDir().toPath()));
        AtomicReference<Path> saved = new AtomicReference<>();
        ProcessingEventsListener completion = mock(ProcessingEventsListener.class);
        doAnswer(call -> {
            boolean success = call.getArgument(0);
            Path path = call.getArgument(1);
            saved.set(path);
            fragment.handleSavedStill(success, path);
            return null;
        }).when(completion).notifyImageSavedStatus(anyBoolean(), any());
        Image.Plane plane = mock(Image.Plane.class);
        when(plane.getBuffer()).thenReturn(ByteBuffer.wrap(Files.readAllBytes(jpeg)));
        Image image = mock(Image.class);
        when(image.getFormat()).thenReturn(ImageFormat.JPEG);
        when(image.getPlanes()).thenReturn(new Image.Plane[]{plane});
        ImageReader reader = mock(ImageReader.class);
        when(reader.getImageFormat()).thenReturn(ImageFormat.JPEG);
        when(reader.acquireNextImage()).thenReturn(image);
        try (MockedStatic<TunableInjector> ignored = mockStatic(TunableInjector.class)) {
            ImageSaver saver = new ImageSaver(completion);
            saver.prepareExternalStill(base);
            saver.setFrameCount(1);
            saver.initProcess(reader);
        }
        Path output = saved.get();
        assertNotNull(output);
        assertTrue(output.toString().endsWith(".jpg"));
        return output;
    }

    private Intent route(Intent source, ComponentName caller) {
        ActivityController<SplashActivity> splash = Robolectric.buildActivity(SplashActivity.class, source);
        try {
            shadowOf(splash.get()).setCallingActivity(caller);
            splash.create();
            assertTrue(splash.get().isFinishing());
            Intent next = shadowOf(splash.get()).getNextStartedActivity();
            assertNotNull(next);
            assertNull(shadowOf(splash.get()).getNextStartedActivity());
            return next;
        } finally {
            splash.destroy();
        }
    }
}
