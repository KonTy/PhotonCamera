package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;

import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraOrientationLifecycleTest {
    /** The debug variant's manifest strips every activity (recovery build); only release declares configChanges. */
    private static void assumeManifestDeclaresCameraActivity() {
        try {
            ActivityInfo info = RuntimeEnvironment.getApplication().getPackageManager().getActivityInfo(
                    new android.content.ComponentName(RuntimeEnvironment.getApplication(), CameraActivity.class), 0);
            org.junit.Assume.assumeTrue(info.configChanges != 0);
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            org.junit.Assume.assumeNoException(e);
        }
    }

    @Test public void actualActivityLocksLandscapeWindowAndHandlesConfigurationWithoutRecreation() {
        assumeManifestDeclaresCameraActivity();
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                    call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
            try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
                ActivityController<CameraActivity> lifecycle = Robolectric.buildActivity(CameraActivity.class).setup();
                try {
                    CameraActivity activity = lifecycle.get();
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
                    for (int orientation : new int[]{Configuration.ORIENTATION_LANDSCAPE,
                            Configuration.ORIENTATION_PORTRAIT, Configuration.ORIENTATION_LANDSCAPE,
                            Configuration.ORIENTATION_PORTRAIT}) {
                        Configuration next = new Configuration(activity.getResources().getConfiguration());
                        next.orientation = orientation;
                        next.screenWidthDp = orientation == Configuration.ORIENTATION_LANDSCAPE ? 800 : 360;
                        next.screenHeightDp = orientation == Configuration.ORIENTATION_LANDSCAPE ? 360 : 800;
                        lifecycle.configurationChange(next);
                        assertSame(activity, lifecycle.get());
                        assertFalse(activity.isDestroyed());
                        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
                    }
                    lifecycle.pause().resume();
                    assertSame(activity, lifecycle.get());
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, activity.getRequestedOrientation());
                } finally {
                    lifecycle.pause().stop().destroy();
                }
            }
        }
    }
}
