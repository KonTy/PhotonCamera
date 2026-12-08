package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.core.app.ApplicationProvider;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mockStatic;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class CaptureModeOverridesResolutionTest {
    private final Context c = ApplicationProvider.getApplicationContext();
    private final SharedPreferences settings = c.getSharedPreferences("s", Context.MODE_PRIVATE);
    private final SharedPreferences storage = c.getSharedPreferences("j", Context.MODE_PRIVATE);

    private MockedStatic<PhotonCamera> app;
    private MockedStatic<com.particlesdevs.photoncamera.settings.PreferenceKeys> keys;

    @Before public void setup() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "k" + call.getArgument(0));
        keys = mockStatic(com.particlesdevs.photoncamera.settings.PreferenceKeys.class);
    }

    @After public void tearDown() { keys.close(); app.close(); }

    private CaptureModeOverrides staged() {
        settings.edit().putString(Key.KEY_VIDEO_RESOLUTION.mValue, "7680x4320")
                .putString(Key.KEY_VIDEO_BITRATE.mValue, "100").commit();
        CaptureModeOverrides o = new CaptureModeOverrides(settings, storage);
        o.stage(CaptureModeIds.SUPER_STEADY);
        return o;
    }

    @Test public void superSteadyNeverTouchesResolution() {
        staged();
        assertEquals("7680x4320", settings.getString(Key.KEY_VIDEO_RESOLUTION.mValue, null));
    }

    @Test public void recoverKeepsUserEditsMadeInsideMode() {
        CaptureModeOverrides o = staged();
        settings.edit().putString(Key.KEY_VIDEO_RESOLUTION.mValue, "7680x4320")
                .putString(Key.KEY_VIDEO_BITRATE.mValue, "120").commit();
        o.recover();
        assertEquals("7680x4320", settings.getString(Key.KEY_VIDEO_RESOLUTION.mValue, null));
        assertEquals("120", settings.getString(Key.KEY_VIDEO_BITRATE.mValue, null));
        assertEquals("0", settings.getString(Key.KEY_SUPER_STEADY.mValue, "0"));
    }
}
