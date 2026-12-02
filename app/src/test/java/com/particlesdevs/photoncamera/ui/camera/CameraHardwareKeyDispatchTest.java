package com.particlesdevs.photoncamera.ui.camera;

import android.view.KeyEvent;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class CameraHardwareKeyDispatchTest {
    private static KeyEvent keyEvent(int action, int keyCode) {
        return keyEvent(action, keyCode, 0);
    }

    private static KeyEvent keyEvent(int action, int keyCode, int repeatCount) {
        KeyEvent event = mock(KeyEvent.class);
        when(event.getAction()).thenReturn(action);
        when(event.getKeyCode()).thenReturn(keyCode);
        when(event.getRepeatCount()).thenReturn(repeatCount);
        return event;
    }

    @Test public void cameraDownInvokesOnlyShutterOnce() {
        AtomicInteger shutter = new AtomicInteger();
        AtomicInteger focus = new AtomicInteger();

        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CAMERA),
                shutter::incrementAndGet, focus::incrementAndGet));

        assertEquals(1, shutter.get());
        assertEquals(0, focus.get());
    }

    @Test public void focusDownInvokesOnlyCenterFocusOnce() {
        AtomicInteger shutter = new AtomicInteger();
        AtomicInteger focus = new AtomicInteger();

        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_FOCUS),
                shutter::incrementAndGet, focus::incrementAndGet));

        assertEquals(0, shutter.get());
        assertEquals(1, focus.get());
    }

    @Test public void repeatAndReleaseDoNotRepeatCameraOrFocusActions() {
        AtomicInteger shutter = new AtomicInteger();
        AtomicInteger focus = new AtomicInteger();

        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CAMERA, 1),
                shutter::incrementAndGet, focus::incrementAndGet));
        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_FOCUS, 1),
                shutter::incrementAndGet, focus::incrementAndGet));
        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CAMERA),
                shutter::incrementAndGet, focus::incrementAndGet));
        assertTrue(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_FOCUS),
                shutter::incrementAndGet, focus::incrementAndGet));

        assertEquals(0, shutter.get());
        assertEquals(0, focus.get());
    }

    @Test public void unrelatedKeysFallThroughWithoutActions() {
        AtomicInteger actions = new AtomicInteger();

        assertFalse(CameraActivity.dispatchCameraHardwareKey(
                keyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER),
                actions::incrementAndGet, actions::incrementAndGet));

        assertEquals(0, actions.get());
    }
}
