package com.particlesdevs.photoncamera.ui.camera;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ManualPanelWiringTest {
    private String source(String name) throws Exception {
        Path root = Path.of(".");
        if (!Files.isDirectory(root.resolve("app"))) root = Path.of("..");
        return new String(Files.readAllBytes(root.resolve(name)), StandardCharsets.UTF_8);
    }

    @Test public void arrowAnchorsToBottomControlsAndNeverToAspectDependentViewfinder() throws Exception {
        String layout = source("app/src/main/res/layout/camera_fragment.xml");
        String arrow = layout.substring(layout.indexOf("android:id=\"@+id/open_close_manual\""));
        arrow = arrow.substring(0, arrow.indexOf("/>"));
        assertTrue(arrow.contains("app:layout_constraintBottom_toTopOf=\"@id/layout_bottombar\""));
        assertTrue(arrow.contains("android:layout_marginBottom=\"8dp\""));
        assertTrue(arrow.contains("android:clickable=\"true\""));
        assertFalse(arrow.contains("layout_viewfinder"));
    }

    @Test public void resizeIsDeferredAndCancelledOnViewTeardown() throws Exception {
        String fragment = source("app/src/main/java/com/particlesdevs/photoncamera/ui/camera/CameraFragment.java");
        String callbacks = fragment.substring(fragment.indexOf("dummyReferenceView.addOnLayoutChangeListener("),
                fragment.indexOf("textureView.postOnAnimation(panelBlurTracker);"));
        assertFalse(callbacks.contains("applyManualDomeHeight()"));
        assertTrue(callbacks.contains("scheduleManualDomeHeight();"));
        assertTrue(fragment.contains("ManualPaletteLayout.resize(manualPanelBar, manualKnobContainer, domePx)"));
        assertTrue(fragment.contains("manualPanelRoot.removeCallbacks(manualDomeResize)"));
        assertTrue(fragment.contains("manualDomeHeightPx = -1f;"));
        assertTrue(fragment.contains("return syncManualTogglePosition();"));
        assertFalse(fragment.contains("reserveRotationSpace"));
    }

    @Test public void noSlideOutPanelRemains() throws Exception {
        String layout = source("app/src/main/res/layout/camera_fragment.xml");
        assertFalse(layout.contains("settings_bar"));
        assertFalse(layout.contains("settingsBar"));
        String swipe = source("app/src/main/java/com/particlesdevs/photoncamera/control/Swipe.java");
        assertFalse(swipe.contains("SettingsBar"));
    }

    @Test public void noGestureCanOpenLegacyManualPanel() throws Exception {
        String swipe = source("app/src/main/java/com/particlesdevs/photoncamera/control/Swipe.java");
        assertFalse(swipe.contains("setPanelVisibility(true)"));
        assertFalse(swipe.contains("ocManual.setOnClickListener"));
        assertTrue(swipe.contains("ocManual.setVisibility(View.GONE)"));
    }
}
