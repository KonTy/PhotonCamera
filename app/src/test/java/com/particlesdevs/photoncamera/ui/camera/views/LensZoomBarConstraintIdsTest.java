package com.particlesdevs.photoncamera.ui.camera.views;

import static org.junit.Assert.assertNotEquals;

import android.content.Context;
import android.view.View;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.constraintlayout.widget.ConstraintSet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class LensZoomBarConstraintIdsTest {
    @Test
    public void idLessRuntimeChildDoesNotBreakConstraintSetClone() {
        Context c = RuntimeEnvironment.getApplication();
        ConstraintLayout layout = new ConstraintLayout(c);
        View idless = new View(c);
        layout.addView(idless, new ConstraintLayout.LayoutParams(0, 0));
        LensZoomBarController.ensureChildIds(layout);
        assertNotEquals(View.NO_ID, idless.getId());
        new ConstraintSet().clone(layout);
    }
}
