package com.particlesdevs.photoncamera.app;

import android.Manifest;
import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Looper;

import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.ui.SplashActivity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.shadows.ShadowNotificationManager;
import org.robolectric.shadows.ShadowService;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraReadyServiceTest {
    private Application app;
    private NotificationManager manager;
    private ShadowNotificationManager notifications;
    private ServiceController<CameraReadyService> owner;
    private VisibleActivity activity;

    public static class VisibleActivity extends Activity implements LifecycleOwner {
        private final LifecycleRegistry lifecycle = new LifecycleRegistry(this);
        @Override public Lifecycle getLifecycle() { return lifecycle; }
    }

    @Before public void setUp() {
        com.particlesdevs.photoncamera.util.UserMessages.resetRepeatWindow();
        app = RuntimeEnvironment.getApplication();
        manager = app.getSystemService(NotificationManager.class);
        notifications = Shadows.shadowOf(manager);
        notifications.setNotificationsEnabled(true);
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        CameraReadyMode.setSelected(app, false);
        activity = Robolectric.buildActivity(VisibleActivity.class).setup().get();
        activity.lifecycle.setCurrentState(Lifecycle.State.RESUMED);
    }

    @After public void tearDown() {
        if (owner != null) owner.destroy();
        CameraReadyMode.disable(app);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    // UserMessages posts toasts to the main looper and collapses repeats inside a 6 s window.
    private static String latestToast() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return String.valueOf(ShadowToast.getTextOfLatestToast());
    }

    private Intent enable() {
        assertTrue(CameraReadyMode.enable(activity));
        Intent start = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(start);
        assertEquals(CameraReadyMode.START, start.getAction());
        return start;
    }

    private CameraReadyService start(Intent intent) {
        owner = Robolectric.buildService(CameraReadyService.class).create();
        CameraReadyService service = owner.get();
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 1));
        return service;
    }

    @Test public void defaultOffDoesNotStartAnythingOrWriteCameraPreferences() {
        assertFalse(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertNull(manager.getNotificationChannel(CameraReadyMode.CHANNEL));
        assertFalse(androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
                .contains(CameraReadyMode.KEY));
    }

    @Test public void visibleOptInStartsOnlySpecialUseWithVisibleLowNotificationAndExplicitStop() throws Exception {
        CameraReadyService service = start(enable());
        ShadowService shadow = Shadows.shadowOf(service);
        assertTrue(CameraReadyMode.selected(app));
        assertEquals(CameraReadyService.NOTIFICATION, shadow.getLastForegroundNotificationId());
        Notification notification = shadow.getLastForegroundNotification();
        assertNotNull(notification);
        assertEquals(CameraReadyMode.CHANNEL, notification.getChannelId());
        assertTrue((notification.flags & Notification.FLAG_ONGOING_EVENT) != 0);
        assertEquals(NotificationManager.IMPORTANCE_LOW,
                manager.getNotificationChannel(CameraReadyMode.CHANNEL).getImportance());
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, service.getForegroundServiceType());
        Intent launch = Shadows.shadowOf(notification.contentIntent).getSavedIntent();
        assertEquals(SplashActivity.class.getName(), launch.getComponent().getClassName());
        assertEquals(Intent.ACTION_MAIN, launch.getAction());
        assertTrue(launch.hasCategory(Intent.CATEGORY_LAUNCHER));
        assertEquals(1, notification.actions.length);
        Intent stop = Shadows.shadowOf(notification.actions[0].actionIntent).getSavedIntent();
        assertEquals(CameraReadyMode.STOP, stop.getAction());
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(stop, 0, 2));
        assertFalse(CameraReadyMode.selected(app));
        assertTrue(shadow.isStoppedBySelf());
        assertTrue(shadow.isForegroundStopped());
        assertFalse(androidx.preference.PreferenceManager.getDefaultSharedPreferences(app)
                .contains(CameraReadyMode.KEY));
    }

    @Test public void notificationPermissionDeniedKeepsModeOffWithoutPermissionRequest() {
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        assertFalse(CameraReadyMode.enable(activity));
        assertFalse(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertEquals(app.getString(R.string.camera_ready_notifications_required), latestToast());
    }

    @Test public void blockedNotificationsAndDisabledOrMinChannelFailClosed() {
        notifications.setNotificationsEnabled(false);
        assertFalse(CameraReadyMode.enable(activity));
        notifications.setNotificationsEnabled(true);
        manager.createNotificationChannel(new NotificationChannel(CameraReadyMode.CHANNEL, "fixture",
                NotificationManager.IMPORTANCE_NONE));
        assertFalse(CameraReadyMode.enable(activity));
        assertFalse(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test public void minimumImportanceChannelIsNotAnInvisibleWorkaround() {
        manager.createNotificationChannel(new NotificationChannel(CameraReadyMode.CHANNEL, "fixture",
                NotificationManager.IMPORTANCE_MIN));
        assertFalse(CameraReadyMode.enable(activity));
        assertFalse(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
    }

    @Test public void blockedGroupFailsClosed() {
        android.app.NotificationChannelGroup group =
                new android.app.NotificationChannelGroup("ready_test", "fixture");
        org.robolectric.util.ReflectionHelpers.setField(group, "mBlocked", true);
        manager.createNotificationChannelGroup(group);
        NotificationChannel channel = new NotificationChannel(CameraReadyMode.CHANNEL, "fixture",
                NotificationManager.IMPORTANCE_LOW);
        channel.setGroup(group.getId());
        manager.createNotificationChannel(channel);
        assertFalse(CameraReadyMode.enable(activity));
        assertFalse(CameraReadyMode.selected(app));
    }

    @Test @Config(sdk = 26) public void minimumSupportedApiUsesOrdinaryForegroundOverload() {
        CameraReadyService service = start(enable());
        assertNotNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertTrue(CameraReadyMode.selected(app));
        assertNull(service.onBind(new Intent()));
    }

    @Test @Config(sdk = 33) public void notificationPermissionApiStartsWithoutSpecialUseOverload() {
        CameraReadyService service = start(enable());
        assertNotNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertTrue(CameraReadyMode.selected(app));
    }

    @Test public void promotionFailureReportsAndStopsInsteadOfKeepingInvisibleLease() {
        Intent intent = enable();
        owner = Robolectric.buildService(CameraReadyService.class).create();
        CameraReadyService service = spy(owner.get());
        doThrow(new SecurityException("synthetic promotion rejection")).when(service)
                .startForeground(anyInt(), any(Notification.class), anyInt());
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(intent, 0, 1));
        assertFalse(CameraReadyMode.selected(app));
        assertEquals(app.getString(R.string.camera_ready_start_failed), latestToast());
    }

    @Test public void permissionRevokedBetweenRequestAndServiceStartNeverPromotes() {
        Intent intent = enable();
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        CameraReadyService service = start(intent);
        assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertFalse(CameraReadyMode.selected(app));
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
    }

    @Test public void backgroundOrDestroyedActivityCannotAuthorizeStart() {
        activity.lifecycle.setCurrentState(Lifecycle.State.STARTED);
        assertFalse(CameraReadyMode.enable(activity));
        assertNull(Shadows.shadowOf(app).getNextStartedService());
        assertFalse(CameraReadyMode.selected(app));
    }

    @Test public void foregroundStartRejectionResetsOnlyOwnModeAndReports() {
        Application rejecting = spy(app);
        doThrow(new IllegalStateException("synthetic start rejection"))
                .when(rejecting).startForegroundService(any(Intent.class));
        VisibleActivity optIn = spy(activity);
        doReturn(rejecting).when(optIn).getApplicationContext();
        assertFalse(CameraReadyMode.enable(optIn));
        assertFalse(CameraReadyMode.selected(app));
        assertEquals(app.getString(R.string.camera_ready_start_failed), latestToast());
    }

    @Test public void unavailableServiceResultCannotLeaveSuccessShapedSelection() {
        Application missing = spy(app);
        doReturn(null).when(missing).startForegroundService(any(Intent.class));
        VisibleActivity optIn = spy(activity);
        doReturn(missing).when(optIn).getApplicationContext();
        assertFalse(CameraReadyMode.enable(optIn));
        assertFalse(CameraReadyMode.selected(app));
        assertEquals(app.getString(R.string.camera_ready_start_failed), latestToast());
    }

    @Test public void unavailableNotificationManagerFailsClosed() {
        Application missing = spy(app);
        doReturn(null).when(missing).getSystemService(NotificationManager.class);
        assertFalse(CameraReadyMode.notificationsAvailable(missing, true));
    }

    @Test public void offInvalidatesQueuedAuthorizationAndStopsExistingService() {
        Intent queued = enable();
        CameraReadyMode.disable(app);
        CameraReadyService service = start(queued);
        assertFalse(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
    }

    @Test public void supersededQueuedStartCannotCancelNewVisibleAuthorization() {
        Intent old = enable();
        CameraReadyMode.disable(app);
        Intent current = enable();
        CameraReadyService service = start(old);
        assertTrue(CameraReadyMode.selected(app));
        assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(current, 0, 2));
        assertNotNull(Shadows.shadowOf(service).getLastForegroundNotification());
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(old, 0, 3));
        assertTrue(CameraReadyMode.selected(app));
        assertFalse(Shadows.shadowOf(service).isForegroundStopped());
    }

    @Test public void retiringServiceDestroyCannotRevokeNewVisibleOptIn() {
        start(enable());
        CameraReadyMode.disable(app);
        Intent next = enable();
        owner.destroy();
        owner = null;
        assertTrue(CameraReadyMode.selected(app));
        CameraReadyService service = start(next);
        assertNotNull(Shadows.shadowOf(service).getLastForegroundNotification());
    }

    @Test public void preferenceOffRetiresLeaseWithoutDestroyingApplicationCaches() {
        CameraReadyService service = start(enable());
        CameraReadyMode.preferences(app).edit().putString(CameraReadyMode.KEY, "0").apply();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(CameraReadyMode.selected(app));
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
        assertTrue(Shadows.shadowOf(service).isForegroundStopped());
    }

    @Test public void destroyAndNullRestartCannotResurrectLease() {
        Intent old = enable();
        CameraReadyService service = start(old);
        owner.destroy();
        owner = null;
        assertFalse(CameraReadyMode.selected(app));
        CameraReadyService next = start(null);
        assertNull(Shadows.shadowOf(next).getLastForegroundNotification());
        assertEquals(Service.START_NOT_STICKY, next.onStartCommand(old, 0, 2));
        assertNull(Shadows.shadowOf(next).getLastForegroundNotification());
        assertFalse(CameraReadyMode.selected(app));
    }

    @Test public void restoredPersistedSelectionWithoutInProcessAuthorizationDoesNotStart() throws Exception {
        CameraReadyMode.preferences(app).edit().putString(CameraReadyMode.KEY, "1").apply();
        Field counter = CameraReadyMode.class.getDeclaredField("authorization");
        counter.setAccessible(true);
        ((AtomicLong) counter.get(null)).set(0);
        assertFalse(CameraReadyMode.selected(app));
        CameraReadyService service = start(new Intent(app, CameraReadyService.class)
                .setAction(CameraReadyMode.START).putExtra(CameraReadyMode.LEASE, 123));
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
        assertNull(Shadows.shadowOf(service).getLastForegroundNotification());
    }

    @Test public void runtimeNotificationBlockBroadcastRetiresActiveMode() {
        CameraReadyService service = start(enable());
        notifications.setNotificationsEnabled(false);
        app.sendBroadcast(new Intent(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
                .setPackage(app.getPackageName()));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(CameraReadyMode.selected(app));
        assertTrue(Shadows.shadowOf(service).isStoppedBySelf());
    }

    @Test public void serviceHoldsNoActivityViewControllerOrModelOwner() {
        for (Field field : CameraReadyService.class.getDeclaredFields()) {
            assertFalse(Activity.class.isAssignableFrom(field.getType()));
            assertFalse(android.view.View.class.isAssignableFrom(field.getType()));
            assertFalse(field.getType().getName().contains("CaptureController"));
            assertFalse(field.getType().getName().contains("NcnnProcessor"));
        }
        start(enable());
        assertTrue(CameraReadyMode.selected(app));
    }
}
