package com.particlesdevs.photoncamera.app;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.particlesdevs.photoncamera.capture.CaptureController;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowService;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class ScreenOffRecordingServiceTest {
    private Application app;
    private NotificationManager manager;
    private ShadowNotificationManager notifications;
    private ServiceController<ScreenOffRecordingService> owner;
    private Activity activity;

    public static class VisibleActivity extends Activity implements LifecycleOwner {
        private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
        @Override public Lifecycle getLifecycle() { return lifecycle; }
    }

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        manager = app.getSystemService(NotificationManager.class);
        notifications = Shadows.shadowOf(manager);
        notifications.setNotificationsEnabled(true);
        Shadows.shadowOf(app).grantPermissions(
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.CAMERA,
                Manifest.permission.RECORD_AUDIO);
        VisibleActivity visible = Robolectric.buildActivity(VisibleActivity.class).setup().get();
        visible.lifecycle.setCurrentState(Lifecycle.State.RESUMED);
        activity = visible;
        ScreenOffRecordingLease.stop(app);
    }

    @After public void tearDown() {
        if (owner != null) owner.destroy();
        ScreenOffRecordingLease.stop(app);
    }

    private Intent startLease() {
        return startLease(true);
    }

    private Intent startLease(boolean withAudio) {
        assertTrue(ScreenOffRecordingLease.grantVisibleConsent(
                activity, withAudio));
        assertTrue(ScreenOffRecordingLease.start(activity, withAudio));
        Intent intent = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(intent);
        assertEquals(ScreenOffRecordingLease.START, intent.getAction());
        assertEquals(withAudio, intent.getBooleanExtra(ScreenOffRecordingLease.AUDIO, true));
        return intent;
    }

    private ScreenOffRecordingService start(Intent intent) {
        owner = Robolectric.buildService(ScreenOffRecordingService.class).create();
        ScreenOffRecordingService service = owner.get();
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 1));
        return service;
    }

    @Test public void activeLeaseUsesCameraAndMicrophoneForegroundTypeAndVisibleStop() {
        ScreenOffRecordingService service = start(startLease());
        ShadowService shadow = Shadows.shadowOf(service);
        Notification notification = shadow.getLastForegroundNotification();
        assertNotNull(notification);
        assertEquals(ScreenOffRecordingLease.CHANNEL, notification.getChannelId());
        assertTrue((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                        | ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                service.getForegroundServiceType());
        assertEquals(1, notification.actions.length);
        Intent stop = Shadows.shadowOf(notification.actions[0].actionIntent).getSavedIntent();
        assertEquals(ScreenOffRecordingLease.STOP, stop.getAction());
        assertEquals(ScreenOffRecordingLease.currentLease(),
                stop.getLongExtra(ScreenOffRecordingLease.LEASE, 0));
    }

    @Test public void silentLeaseUsesCameraForegroundTypeWithoutMicrophonePermission() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO);
        ScreenOffRecordingService service = start(startLease(false));

        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA,
                service.getForegroundServiceType());
        assertTrue(ScreenOffRecordingLease.isActive());
    }

    @Test public void stopNotificationRequestsCanonicalRecorderStop() {
        Intent intent = startLease();
        CaptureController controller = mock(CaptureController.class);
        ScreenOffRecordingService service;
        try (MockedStatic<PhotonCamera> appStatic = mockStatic(PhotonCamera.class)) {
            appStatic.when(PhotonCamera::getCaptureControllerIfAvailable).thenReturn(controller);
            service = start(intent);
            Intent stop = Shadows.shadowOf(
                    Shadows.shadowOf(service).getLastForegroundNotification()
                            .actions[0].actionIntent).getSavedIntent();
            service.onStartCommand(stop, 0, 2);
            verify(controller).stopRecordingFromForegroundService();
        }
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
        assertFalse(ScreenOffRecordingLease.isActive());
    }

    @Test public void stopActionKeepsForegroundOwnerUntilRecorderFinalization() {
        Intent intent = startLease();
        CaptureController controller = mock(CaptureController.class);
        when(controller.hasPendingScreenOffForegroundOwner()).thenReturn(true);
        try (MockedStatic<PhotonCamera> appStatic = mockStatic(PhotonCamera.class)) {
            appStatic.when(PhotonCamera::getCaptureControllerIfAvailable).thenReturn(controller);
            ScreenOffRecordingService service = start(intent);
            Intent stop = Shadows.shadowOf(
                    Shadows.shadowOf(service).getLastForegroundNotification()
                            .actions[0].actionIntent).getSavedIntent();

            service.onStartCommand(stop, 0, 2);

            verify(controller).stopRecordingFromForegroundService();
            assertFalse(Shadows.shadowOf(service).isStoppedBySelf());
            assertTrue(ScreenOffRecordingLease.isActive());
        }
    }

    @Test public void staleStopNotificationCannotStopAReplacementLease() {
        Intent original = startLease();
        ScreenOffRecordingService first = start(original);
        Intent staleStop = new Intent(Shadows.shadowOf(
                Shadows.shadowOf(first).getLastForegroundNotification()
                        .actions[0].actionIntent).getSavedIntent());
        owner.destroy();
        owner = null;
        ScreenOffRecordingLease.stop(app);

        ScreenOffRecordingService replacement = start(startLease());
        CaptureController controller = mock(CaptureController.class);
        try (MockedStatic<PhotonCamera> appStatic = mockStatic(PhotonCamera.class)) {
            appStatic.when(PhotonCamera::getCaptureControllerIfAvailable).thenReturn(controller);

            replacement.onStartCommand(staleStop, 0, 2);

            verify(controller, never()).stopRecordingFromForegroundService();
            assertFalse(Shadows.shadowOf(replacement).isStoppedBySelf());
            assertTrue(ScreenOffRecordingLease.isActive());
        }
    }

    @Test public void staleStartCannotDestroyAReplacementLease() {
        Intent staleStart = startLease();
        start(staleStart);
        staleStart = new Intent(staleStart);
        owner.destroy();
        owner = null;
        ScreenOffRecordingLease.stop(app);
        ScreenOffRecordingService replacement = start(startLease());

        replacement.onStartCommand(staleStart, 0, 2);

        assertFalse(Shadows.shadowOf(replacement).isStoppedBySelf());
        assertTrue(ScreenOffRecordingLease.isActive());
        assertNotNull(Shadows.shadowOf(replacement).getLastForegroundNotification());
    }

    @Test public void notificationPermissionFailureNeverStartsForegroundLease() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        assertFalse(ScreenOffRecordingLease.start(activity));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertFalse(ScreenOffRecordingLease.isActive());
    }

    @Test public void notificationRevocationAfterAuthorizationInvalidatesLeaseBeforeDestroy() {
        Intent intent = startLease();
        notifications.setNotificationsEnabled(false);
        CaptureController controller = mock(CaptureController.class);
        try (MockedStatic<PhotonCamera> appStatic = mockStatic(PhotonCamera.class)) {
            appStatic.when(PhotonCamera::getCaptureControllerIfAvailable).thenReturn(controller);
            owner = Robolectric.buildService(ScreenOffRecordingService.class).create();
            ScreenOffRecordingService service = owner.get();

            assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 1));
            verify(controller).stopRecordingFromForegroundService();
            assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
            assertFalse(ScreenOffRecordingLease.isActive());
            assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
        }
    }

    @Test public void cameraOrMicrophonePermissionFailureNeverStartsForegroundLease() {
        Shadows.shadowOf(app).denyPermissions(
                Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO);
        assertFalse(ScreenOffRecordingLease.start(activity));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertFalse(ScreenOffRecordingLease.isActive());
    }

    @Test public void nonResumedActivityCannotAuthorizeScreenOffRecording() {
        ((VisibleActivity) activity).lifecycle.setCurrentState(Lifecycle.State.STARTED);
        assertFalse(ScreenOffRecordingLease.start(activity));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertFalse(ScreenOffRecordingLease.isActive());
    }

    @Test public void staleLeaseCannotPromoteAService() {
        Intent stale = startLease();
        ScreenOffRecordingLease.stop(app);
        ScreenOffRecordingService service = start(stale);
        assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
        assertFalse(ScreenOffRecordingLease.isActive());
    }

    @Test public void visibleConsentIsOneShotAndCannotOutliveTheOwningActivity() {
        assertFalse(ScreenOffRecordingLease.start(activity, true));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertTrue(ScreenOffRecordingLease.grantVisibleConsent(activity, true));
        assertTrue(ScreenOffRecordingLease.hasVisibleConsent(activity, true));
        assertFalse(ScreenOffRecordingLease.hasVisibleConsent(activity, false));

        Intent intent = startLease();
        assertFalse(ScreenOffRecordingLease.hasVisibleConsent(activity, true));
        start(intent);
        assertTrue(ScreenOffRecordingLease.isActive());
    }

    @Test public void recorderAdmissionWaitsForForegroundPromotion() {
        boolean[] ready = {false};
        assertTrue(ScreenOffRecordingLease.grantVisibleConsent(activity, true));
        assertTrue(ScreenOffRecordingLease.start(
                activity, true, -1, () -> ready[0] = true,
                () -> fail("rejected")));
        Intent intent = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(intent);
        assertFalse(ready[0]);

        start(intent);
        assertTrue(ready[0]);
    }

    @Test public void duplicateAdmissionCannotInvalidateThePendingOwner() {
        Intent original = startLease();
        assertTrue(ScreenOffRecordingLease.grantVisibleConsent(activity, true));
        assertFalse(ScreenOffRecordingLease.start(activity, true));

        ScreenOffRecordingService service = start(original);
        assertNotNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertTrue(ScreenOffRecordingLease.isActive());
    }

    @Test public void duplicateStartAfterPromotionKeepsForegroundOwner() {
        Intent original = startLease();
        CaptureController controller = mock(CaptureController.class);
        try (MockedStatic<PhotonCamera> appStatic = mockStatic(PhotonCamera.class)) {
            appStatic.when(PhotonCamera::getCaptureControllerIfAvailable).thenReturn(controller);
            ScreenOffRecordingService service = start(original);
            ShadowService shadow = Shadows.shadowOf(service);
            Notification notification = shadow.getLastForegroundNotification();

            service.onStartCommand(new Intent(original), 0, 2);

            verify(controller, never()).stopRecordingFromForegroundService();
            assertFalse(shadow.isStoppedBySelf());
            assertTrue(ScreenOffRecordingLease.isActive());
            assertSame(notification, shadow.getLastForegroundNotification());
        }
    }
}
