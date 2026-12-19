package com.particlesdevs.photoncamera.capture;

import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.Face;

import com.particlesdevs.photoncamera.control.TappedSubjectTracker;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Public getter/scalar fixtures: no Face constructor, executable Android body or SDK field mutation. */
public class SubjectMetadataFixtureTest {
    private static final TappedSubjectTracker.Box CROP = new TappedSubjectTracker.Box(0,0,4000,3000);

    private static Face face(int left, int top, int right, int bottom, boolean eyes) {
        Rect bounds = mock(Rect.class);
        bounds.left = left; bounds.top = top; bounds.right = right; bounds.bottom = bottom;
        when(bounds.width()).thenReturn(right - left);
        when(bounds.height()).thenReturn(bottom - top);
        Face face = mock(Face.class);
        when(face.getBounds()).thenReturn(bounds);
        when(face.getId()).thenReturn(7);
        when(face.getScore()).thenReturn(90);
        if (eyes) {
            Point eye = mock(Point.class);
            eye.x = left + 40; eye.y = top + 50;
            when(face.getLeftEyePosition()).thenReturn(eye);
        }
        return face;
    }

    @Test public void actualPublicGettersConvertWithoutHiddenConstruction() {
        Face metadata = face(100,100,300,400,true);
        List<TappedSubjectTracker.Face> converted = SubjectAutoFocus.scalarFaces(new Face[]{metadata},CROP);
        assertNotNull(converted);
        assertEquals(1,converted.size());
        assertEquals(90,converted.get(0).score); // Face confidence, never an eye confidence.
        assertArrayEquals(new int[]{140,150},converted.get(0).leftEye);
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        assertTrue(tracker.select(converted,140,150,true,1,1_000_000_000L));
        assertEquals(TappedSubjectTracker.State.EYE,tracker.state());
    }

    @Test public void fullWithoutLandmarksFallsBackToSelectedFace() {
        List<TappedSubjectTracker.Face> converted = SubjectAutoFocus.scalarFaces(
                new Face[]{face(100,100,300,400,false)},CROP);
        TappedSubjectTracker tracker = new TappedSubjectTracker();
        assertTrue(tracker.select(converted,140,150,true,1,1_000_000_000L));
        assertEquals(TappedSubjectTracker.State.FACE,tracker.state());
    }

    @Test public void missingMetadataIsUnknownButEmptyMetadataIsActualLoss() {
        assertNull(SubjectAutoFocus.scalarFaces(null,CROP));
        assertNotNull(SubjectAutoFocus.scalarFaces(new Face[0],CROP));
        assertTrue(SubjectAutoFocus.scalarFaces(new Face[0],CROP).isEmpty());
    }

    @Test public void outOfCropAndOversizedMetadataAreRejected() {
        assertNull(SubjectAutoFocus.scalarFaces(new Face[]{face(-1,100,300,400,true)},CROP));
        Face[] tooMany = new Face[17];
        Arrays.fill(tooMany,face(100,100,300,400,true));
        assertNull(SubjectAutoFocus.scalarFaces(tooMany,CROP));
        assertNull(SubjectAutoFocus.scalarFaces(new Face[]{null},CROP));
    }

    @Test public void malformedFaceConfidenceIsNotAnEyeQualityFallback() {
        Face invalid = face(100,100,300,400,true);
        when(invalid.getScore()).thenReturn(0);
        assertNull(SubjectAutoFocus.scalarFaces(new Face[]{invalid},CROP));
    }

    @Test public void fixedLensCapabilityDoesNotWriteAnyBuilderKey() {
        SubjectAutoFocus focus = spy(new SubjectAutoFocus());
        doReturn(31).when(focus).platformApiLevel();
        CameraCharacteristics c = mock(CameraCharacteristics.class);
        CaptureRequest.Builder b = mock(CaptureRequest.Builder.class);
        Object[] reads = {new int[]{2},0f,1,new int[]{0,1,3,4}};
        AtomicInteger index = new AtomicInteger();
        // Mockable SDK metadata keys can be null: explicit read-order fixtures, not fake final keys.
        when(c.get(any())).thenAnswer(call -> reads[index.getAndIncrement()]);
        assertFalse(focus.configure(new Object(),b,c,true,false));
        assertEquals(SubjectAutoFocus.Status.UNSUPPORTED,focus.status());
        assertEquals("All capability reads must execute after the API31 gate",4,index.get());
        verify(c,times(4)).get(any());
        verifyNoInteractions(b);
    }

    @Test public void api26RejectsBeforeAnyNewerMetadataReadOrBuilderWrite() {
        SubjectAutoFocus focus = spy(new SubjectAutoFocus());
        doReturn(26).when(focus).platformApiLevel();
        CameraCharacteristics c = mock(CameraCharacteristics.class);
        CaptureRequest.Builder b = mock(CaptureRequest.Builder.class);
        assertFalse(focus.configure(new Object(),b,c,true,false));
        assertEquals(SubjectAutoFocus.Status.UNSUPPORTED,focus.status());
        verifyNoInteractions(c,b);
    }

    @Test public void optInOffDoesNotReadCapabilitiesOrWriteBuilder() {
        SubjectAutoFocus focus = new SubjectAutoFocus();
        CameraCharacteristics c = mock(CameraCharacteristics.class);
        CaptureRequest.Builder b = mock(CaptureRequest.Builder.class);
        assertFalse(focus.configure(new Object(),b,c,false,false));
        verifyNoInteractions(c,b);
    }

    @Test public void publicModeCapabilitiesPreferFullAndDoNotInventSupport() {
        assertEquals(2,SubjectAutoFocus.detectionMode(new int[]{0,1,2}));
        assertEquals(1,SubjectAutoFocus.detectionMode(new int[]{0,1}));
        assertEquals(0,SubjectAutoFocus.detectionMode(new int[]{0}));
        assertEquals(0,SubjectAutoFocus.detectionMode(null));
    }
}
