package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import android.view.ViewGroup;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.ManualPaletteBackground;
import org.junit.Test;
import org.mockito.InOrder;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ManualPaletteLayoutTest {
    @Test public void layoutCallbackQueuesResizeInsteadOfMutatingCurrentChildLayout() {
        View owner = mock(View.class);
        Runnable resize = mock(Runnable.class);
        when(owner.post(resize)).thenReturn(true);
        ManualPaletteLayout.schedule(owner, resize);
        InOrder order = inOrder(owner);
        order.verify(owner).removeCallbacks(resize);
        order.verify(owner).post(resize);
        verifyNoInteractions(resize);
    }

    @Test public void failedDispatchIsNotReportedAsACompletedResize() {
        View owner = mock(View.class);
        Runnable resize = mock(Runnable.class);
        assertThrows(IllegalStateException.class, () -> ManualPaletteLayout.schedule(owner, resize));
        verifyNoInteractions(resize);
    }

    @Test public void paddingWheelAndDrawnDomeShareResizeAndRequestFreshMeasurement() {
        View bar = mock(View.class), knob = mock(View.class);
        ViewGroup.LayoutParams params = mock(ViewGroup.LayoutParams.class);
        ManualPaletteBackground background = mock(ManualPaletteBackground.class);
        when(knob.getLayoutParams()).thenReturn(params);
        when(bar.getBackground()).thenReturn(background);
        when(bar.getPaddingLeft()).thenReturn(7);
        when(bar.getPaddingRight()).thenReturn(9);
        when(bar.getPaddingBottom()).thenReturn(14);
        ManualPaletteLayout.resize(bar, knob, 389.5f);
        assertEquals(389, params.height);
        verify(knob).setLayoutParams(params);
        verify(bar).setPadding(7, 389, 9, 14);
        verify(bar).requestLayout();
        verify(background).setDomeHeightPx(389.5f);
        verify(bar).post(any(Runnable.class));
        verify(bar, never()).setClipToOutline(anyBoolean());
    }

    @Test public void invalidHeightDoesNotPartiallyChangeGeometry() {
        View bar = mock(View.class), knob = mock(View.class);
        for (float height : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1f, 0f, Float.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> ManualPaletteLayout.resize(bar, knob, height));
        }
        verifyNoInteractions(bar, knob);
    }

    @Test public void missingGeometryFailsBeforePaddingOrWheelMutation() {
        View bar = mock(View.class), knob = mock(View.class);
        assertThrows(IllegalStateException.class, () -> ManualPaletteLayout.resize(bar, knob, 389f));
        verify(bar, never()).setPadding(anyInt(), anyInt(), anyInt(), anyInt());
        verify(knob, never()).setLayoutParams(any());
    }
}
