package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.settings.SavedCameraMode;
import com.particlesdevs.photoncamera.settings.SavedCameraModeStore;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class SavedModeNameDialogTest {
    private ActivityController<Activity> activity;
    private SavedCameraModeStore store;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class);
        activity.get().setTheme(androidx.appcompat.R.style.Theme_AppCompat);
        activity.setup();
        store = new SavedCameraModeStore(activity.get()
                .getSharedPreferences("save-mode-dialog-test", Context.MODE_PRIVATE));
    }

    @After public void teardown() {
        activity.pause().stop().destroy();
    }

    @Test public void savingFromTheDialogPersistsTheNameAndRetiresItsAction() {
        AlertDialog dialog = SavedModeNameDialog.show(activity.get(), name -> store.save(name,
                CameraMode.PHOTO, "2", 1, new SavedCameraMode.Manual(0, 0, 0, -1, 0),
                Collections.emptyMap()));
        shadowOf(Looper.getMainLooper()).idle();
        EditText input = dialog.findViewById(android.R.id.edit);
        input.setText("Tripod");
        android.widget.Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
        assertEquals("Tripod", store.list().get(0).name());
        save.performClick();
        assertEquals(1, store.list().size());
    }

    @Test public void rejectedSaveRetainsInputAndAllowsRetryWithoutClosing() {
        AlertDialog dialog = SavedModeNameDialog.show(activity.get(), name -> store.save(name,
                CameraMode.PHOTO, "2", 1, new SavedCameraMode.Manual(0, 0, 0, -1, 0),
                Collections.emptyMap()));
        shadowOf(Looper.getMainLooper()).idle();
        EditText input = dialog.findViewById(android.R.id.edit);
        input.setText(" ");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(dialog.isShowing());
        assertEquals(" ", input.getText().toString());
        assertNotNull(input.getError());
        assertTrue(store.list().isEmpty());
        input.setText("Retry");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Retry", store.list().get(0).name());
        assertFalse(dialog.isShowing());
    }
}
