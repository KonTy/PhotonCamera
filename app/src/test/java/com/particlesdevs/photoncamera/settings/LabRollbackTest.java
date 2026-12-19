package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class LabRollbackTest {
    private SharedPreferences live, store;

    @Before public void setup() {
        Context c = RuntimeEnvironment.getApplication();
        live = c.getSharedPreferences("live-test", Context.MODE_PRIVATE);
        store = c.getSharedPreferences("store-test", Context.MODE_PRIVATE);
        live.edit().clear().commit();
        store.edit().clear().commit();
    }

    @Test public void restoresValuesOfEveryTypeAndRemovesNewKeys() {
        String[] keys = {"res", "lab", "mode", "absent"};
        live.edit().putString("res", "7680x4320").putBoolean("lab", false).putInt("mode", 4).commit();
        LabRollback.save(live, store, keys);
        live.edit().putString("res", "1920x1080").putBoolean("lab", true).putInt("mode", 7)
                .putString("absent", "x").commit();
        assertTrue(LabRollback.restore(live, store));
        assertEquals("7680x4320", live.getString("res", null));
        assertFalse(live.getBoolean("lab", true));
        assertEquals(4, live.getInt("mode", 0));
        assertFalse(live.contains("absent"));
        assertFalse(LabRollback.pending(store));
        assertFalse(LabRollback.restore(live, store));
    }

    @Test public void clearDropsThePendingSnapshot() {
        LabRollback.save(live, store, new String[]{"res"});
        LabRollback.clear(store);
        assertFalse(LabRollback.restore(live, store));
    }
}
