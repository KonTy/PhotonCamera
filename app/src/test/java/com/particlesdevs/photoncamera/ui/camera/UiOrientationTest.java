package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.Surface;

import org.junit.Test;

public class UiOrientationTest {
    // Landscape window (ROTATION_90) is upright when the listener reports 270.
    private static final int LANDSCAPE = Surface.ROTATION_90;

    @Test
    public void uprightLandscapeNeedsNoRotation() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        assertEquals(0, o.viewRotation());
    }

    @Test
    public void portraitTurnsControlsQuarterBackwardsTheShortWay() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        assertTrue(o.update(0, LANDSCAPE));
        assertEquals(90, o.deviceQuarter());
        assertEquals(-90, o.viewRotation());
        assertTrue(o.update(270, LANDSCAPE));
        assertEquals(0, o.viewRotation());
    }

    @Test
    public void reverseLandscapeIsHalfTurnAndNeverSpinsTheLongWay() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        o.update(0, LANDSCAPE);
        assertTrue(o.update(90, LANDSCAPE));
        assertEquals(-180, o.viewRotation());
        assertTrue(o.update(180, LANDSCAPE));
        assertEquals(-270, o.viewRotation());
        assertTrue(o.update(270, LANDSCAPE));
        assertEquals(-360, o.viewRotation());
    }

    @Test
    public void hysteresisHoldsUntilWellPastTheBoundary() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        assertFalse(o.update(315, LANDSCAPE));
        assertFalse(o.update(325, LANDSCAPE));
        assertTrue(o.update(335, LANDSCAPE));
        assertEquals(-90, o.viewRotation());
        assertFalse(o.update(315, LANDSCAPE));
        assertEquals(-90, o.viewRotation());
    }

    @Test
    public void unknownAngleIsIgnored() {
        UiOrientation o = new UiOrientation();
        o.update(0, LANDSCAPE);
        assertFalse(o.update(-1, LANDSCAPE));
        assertEquals(-90, o.viewRotation());
    }

    @Test
    public void windowFlipKeepsControlsUprightForThePhysicalPose() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        // Window flips to reverse landscape while the phone is physically unchanged.
        o.onDisplayRotationChanged(Surface.ROTATION_90, Surface.ROTATION_270);
        assertEquals(180, o.deviceQuarter());
        assertEquals(UiOrientation.relativeDegrees(270, Surface.ROTATION_270), o.deviceQuarter());
    }

    private static final int REVERSE = Surface.ROTATION_270;

    @Test
    public void portraitToUsbRightRestoresUprightLabels() {
        UiOrientation o = new UiOrientation();
        o.update(0, LANDSCAPE);
        assertEquals(-90, o.viewRotation());
        assertTrue(o.update(270, LANDSCAPE));
        assertEquals(0, o.viewRotation());
    }

    @Test
    public void usbRightPortraitUsbLeftPortraitSequenceFollowsTheWindowFlips() {
        UiOrientation o = new UiOrientation();
        o.update(270, LANDSCAPE);
        o.update(0, LANDSCAPE);
        assertEquals(-90, o.viewRotation());
        o.update(90, LANDSCAPE);                       // window still landscape for a moment
        o.onDisplayRotationChanged(LANDSCAPE, REVERSE);
        assertEquals(0, Math.floorMod(o.viewRotation(), 360));   // USB-left in reverse window: upright
        o.update(0, REVERSE);                          // sensor leads the window back
        o.onDisplayRotationChanged(REVERSE, LANDSCAPE);
        assertEquals(270, Math.floorMod(o.viewRotation(), 360)); // portrait in landscape window
        o.update(270, LANDSCAPE);
        assertEquals(0, Math.floorMod(o.viewRotation(), 360));   // back to USB-right
    }

    @Test
    public void sensorEventBeforeOrAfterTheWindowFlipGivesTheSameLabels() {
        UiOrientation early = new UiOrientation();
        UiOrientation late = new UiOrientation();
        for (UiOrientation o : new UiOrientation[]{early, late}) o.update(90, LANDSCAPE);
        // Window flips to reverse for USB-left; the event is delivered with the new rotation first
        // in one case and the old one in the other, and the rebase callback follows either way.
        early.update(90, REVERSE);
        early.onDisplayRotationChanged(LANDSCAPE, REVERSE);
        late.update(90, LANDSCAPE);
        late.onDisplayRotationChanged(LANDSCAPE, REVERSE);
        assertEquals(0, Math.floorMod(early.viewRotation(), 360));
        assertEquals(early.viewRotation(), late.viewRotation());
    }

    @Test
    public void windowCallbackBeforeFirstSensorReadingDoesNotRotate() {
        UiOrientation o = new UiOrientation();
        assertFalse(o.onDisplayRotationChanged(LANDSCAPE, REVERSE));
        assertEquals(0, o.viewRotation());
    }
}
