package com.particlesdevs.photoncamera.control;

import android.app.Application;
import android.view.MotionEvent;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.ui.camera.CameraFragment;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class SwipeViewportTest {
    @Test public void letterboxBandsCannotTriggerFocusOrSpotWbAndImageCenterMapsLocally() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class);
        View frame = mock(View.class), holder = mock(View.class);
        TouchFocus focus = mock(TouchFocus.class);
        ManualModeConsole console = mock(ManualModeConsole.class);
        ManualParamModel params = mock(ManualParamModel.class);
        when(fragment.getTouchFocus()).thenReturn(focus);
        when(fragment.findViewById(R.id.viewfinder_frame)).thenReturn(frame);
        when(fragment.findViewById(R.id.textureHolder)).thenReturn(holder);
        when(console.getManualParamModel()).thenReturn(params);
        when(params.getCurrentFocusValue()).thenReturn(ManualParamModel.FOCUS_AUTO);
        when(frame.getWidth()).thenReturn(1080);
        when(frame.getHeight()).thenReturn(1920);
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 180; p[1] = 341; return null; })
                .when(frame).getLocationInWindow(any(int[].class));
        Swipe swipe = new Swipe(fragment);
        ReflectionHelpers.setField(swipe, "manualModeConsole", console);
        for (float x : new float[]{0, 100, 1260, 1400}) {
            invoke(swipe, "startTouchToFocus", x, 1301);
            invoke(swipe, "startSpotWb", x, 1301);
        }
        for (float y : new float[]{0, 340, 2261, 2500}) {
            invoke(swipe, "startTouchToFocus", 720, y);
            invoke(swipe, "startSpotWb", 720, y);
        }
        verifyNoInteractions(focus);
        invoke(swipe, "startTouchToFocus", 720, 1301);
        verify(focus).processTouchToFocus(540f, 960f, holder, 720f, 1301f);
        invoke(swipe, "startSpotWb", 720, 1301);
        verify(focus).processSpotWb(540f, 960f);
    }

    @Test public void translatedWindowOriginAndFourImageCornersRemainCorrect() throws Exception {
        CameraFragment fragment = mock(CameraFragment.class);
        View frame = mock(View.class), holder = mock(View.class);
        TouchFocus focus = mock(TouchFocus.class);
        when(fragment.getTouchFocus()).thenReturn(focus);
        when(fragment.findViewById(R.id.viewfinder_frame)).thenReturn(frame);
        when(fragment.findViewById(R.id.textureHolder)).thenReturn(holder);
        when(frame.getWidth()).thenReturn(1080);
        when(frame.getHeight()).thenReturn(1920);
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 230; p[1] = 441; return null; })
                .when(frame).getLocationInWindow(any(int[].class));
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 50; p[1] = 100; return null; })
                .when(holder).getLocationInWindow(any(int[].class));
        Swipe swipe = new Swipe(fragment);
        for (float x : new float[]{180, 1259}) {
            for (float y : new float[]{341, 2260}) {
                invoke(swipe, "startSpotWb", x, y);
                verify(focus).processSpotWb(x - 180, y - 341);
            }
        }
    }

    private static void invoke(Swipe swipe, String name, float x, float y) throws Exception {
        MotionEvent event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, y, 0);
        try {
            Method method = Swipe.class.getDeclaredMethod(name, MotionEvent.class);
            method.setAccessible(true);
            method.invoke(swipe, event);
        } finally {
            event.recycle();
        }
    }
}
