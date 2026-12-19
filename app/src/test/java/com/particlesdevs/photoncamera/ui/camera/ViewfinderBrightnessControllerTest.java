package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.provider.Settings;
import android.view.WindowManager;

import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class ViewfinderBrightnessControllerTest {
    @Test
    public void keepOverridesWindowOnStartClearsOnStopAndNeverWritesSettings() {
        Activity a = Robolectric.buildActivity(Activity.class).setup().get();
        Settings.System.putInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, 51);
        Settings.System.putInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
        try (MockedStatic<com.particlesdevs.photoncamera.app.PhotonCamera> app =
                     Mockito.mockStatic(com.particlesdevs.photoncamera.app.PhotonCamera.class);
             MockedStatic<PreferenceKeys> pk = Mockito.mockStatic(PreferenceKeys.class)) {
            pk.when(PreferenceKeys::getViewfinderBrightnessMode).thenReturn("keep");
            ViewfinderBrightnessController c = new ViewfinderBrightnessController(a);
            c.start();
            assertEquals(0.2f, a.getWindow().getAttributes().screenBrightness, 0.01f);
            c.stop();
            assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                    a.getWindow().getAttributes().screenBrightness, 0f);
        }
        assertEquals(51, Settings.System.getInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1));
        assertEquals(Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC,
                Settings.System.getInt(a.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE, -1));
    }
}
