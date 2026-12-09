package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.databinding.LayoutMainViewfinderBinding;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class ViewfinderModeGeometryTest {
    @Test public void actualHudLayoutFitsCompleteVideoInsideUnchangedPhotoEnvelope() {
        LayoutMainViewfinderBinding binding = inflate();
        for (int i = 0; i < 10; i++) {
            boolean video = i % 2 == 1;
            binding.viewfinderFrame.setAspectRatio(1440, video ? 2560 : 1920);
            layout(binding, 1440, 1920);
            assertEquals(1440, binding.getRoot().getWidth());
            assertEquals(1920, binding.getRoot().getHeight());
            assertEquals(video ? 1080 : 1440, binding.viewfinderFrame.getWidth());
            assertEquals(1920, binding.viewfinderFrame.getHeight());
            assertEquals(video ? 180 : 0, binding.viewfinderFrame.getLeft());
            assertEquals(0, binding.viewfinderFrame.getTop());
            assertSame(binding.viewfinderFrame, binding.touchFocus.getParent());
            assertSame(binding.viewfinderFrame, binding.spotWbIndicator.getParent());
            assertSame(binding.viewfinderFrame, binding.horizonIndicatorView.getParent());
            Rect expected = new Rect(0, 0, binding.viewfinderFrame.getWidth(), 1920);
            assertEquals(expected, bounds(binding.surfaceView));
            assertEquals(expected, bounds(binding.viewfinderHudView));
            assertEquals(binding.viewfinderFrame.getWidth() / 2f,
                    (binding.horizonIndicatorView.getLeft() + binding.horizonIndicatorView.getRight()) / 2f, 1f);
        }
    }

    @Test public void explicitWideEnvelopeAndDifferentWindowSizesNeverStretchOrOverflow() {
        for (int[] size : new int[][]{{1440, 2560}, {720, 1280}, {800, 600}, {1920, 1080}, {500, 1400}}) {
            LayoutMainViewfinderBinding binding = inflate();
            for (int[] aspect : new int[][]{{3, 4}, {9, 16}, {1440, 1920}, {1440, 2560}}) {
                binding.viewfinderFrame.setAspectRatio(aspect[0], aspect[1]);
                layout(binding, size[0], size[1]);
                View frame = binding.viewfinderFrame;
                assertTrue(frame.getWidth() <= size[0]);
                assertTrue(frame.getHeight() <= size[1]);
                assertTrue(frame.getWidth() > 0 && frame.getHeight() > 0);
                double portraitRatio = (double) aspect[0] / aspect[1];
                // A wider-than-tall box (landscape layout) fits the landscape ratio.
                assertEquals(size[0] > size[1] ? 1 / portraitRatio : portraitRatio,
                        (double) frame.getWidth() / frame.getHeight(), 0.003);
                assertTrue(frame.getWidth() == size[0] || frame.getHeight() == size[1]);
                assertEquals(size[0] / 2f, (frame.getLeft() + frame.getRight()) / 2f, 1f);
                assertEquals(size[1] / 2f, (frame.getTop() + frame.getBottom()) / 2f, 1f);
            }
        }
    }

    @Test public void repeatedIdenticalAspectDoesNotRequestAnotherLayout() {
        ViewfinderFrameView frame = spy(new ViewfinderFrameView(RuntimeEnvironment.getApplication()));
        frame.setAspectRatio(1440, 1920);
        clearInvocations(frame);
        frame.setAspectRatio(1440, 1920);
        verify(frame, never()).requestLayout();
    }

    @Test(expected = IllegalArgumentException.class)
    public void negativeAspectRemainsAnExplicitError() {
        new ViewfinderFrameView(RuntimeEnvironment.getApplication()).setAspectRatio(-1, 16);
    }

    @Test public void zeroAspectUsesAvailableBudgetWithoutDivisionByZero() {
        LayoutMainViewfinderBinding binding = inflate();
        binding.viewfinderFrame.setAspectRatio(0, 0);
        layout(binding, 720, 960);
        assertEquals(720, binding.viewfinderFrame.getWidth());
        assertEquals(960, binding.viewfinderFrame.getHeight());
    }

    @Test public void innerImageChangesDoNotResizeOrRepositionNonblurPreviewSurface() {
        assertSurfaceStable(false);
    }

    @Test public void innerImageChangesDoNotResizeOrRepositionBlurPreviewSurface() {
        assertSurfaceStable(true);
    }

    private static void assertSurfaceStable(boolean blur) {
        ConstraintLayout root = mock(ConstraintLayout.class);
        View viewport = mock(View.class), frame = mock(View.class);
        GLPreview preview = mock(GLPreview.class);
        when(root.getWidth()).thenReturn(1440);
        when(root.getHeight()).thenReturn(3168);
        when(viewport.getWidth()).thenReturn(1440);
        when(viewport.getHeight()).thenReturn(1920);
        when(frame.getWidth()).thenReturn(1440);
        when(frame.getHeight()).thenReturn(1920);
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 0; p[1] = 341; return null; })
                .when(viewport).getLocationOnScreen(any(int[].class));
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 0; p[1] = 341; return null; })
                .when(frame).getLocationOnScreen(any(int[].class));
        ConstraintLayout.LayoutParams params = new ConstraintLayout.LayoutParams(0, 0);
        when(preview.getLayoutParams()).thenReturn(params);
        ViewfinderEdgeBlurController controller = new ViewfinderEdgeBlurController(root, preview, viewport, frame);
        controller.setEnabled(blur);
        verify(preview).setLayoutParams(params);
        int width = params.width, height = params.height, top = params.topMargin;
        when(frame.getWidth()).thenReturn(1080);
        doAnswer(call -> { int[] p = call.getArgument(0); p[0] = 180; p[1] = 341; return null; })
                .when(frame).getLocationOnScreen(any(int[].class));
        controller.update();
        verify(preview, times(1)).setLayoutParams(params);
        assertEquals(width, params.width);
        assertEquals(height, params.height);
        assertEquals(top, params.topMargin);
        verify(preview).setPreviewGeometry(
                blur ? new Rect(180, 341, 1260, 2261) : new Rect(180, 0, 1260, 1920),
                blur ? new Rect(0, 341, 1440, 2261) : new Rect(0, 0, 1440, 1920));
        clearInvocations(preview);
        controller.update();
        verifyNoInteractions(preview);
    }

    private static LayoutMainViewfinderBinding inflate() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        return LayoutMainViewfinderBinding.inflate(LayoutInflater.from(context));
    }

    private static void layout(LayoutMainViewfinderBinding binding, int width, int height) {
        binding.executePendingBindings();
        View root = binding.getRoot();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private static Rect bounds(View view) {
        return new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
    }
}
