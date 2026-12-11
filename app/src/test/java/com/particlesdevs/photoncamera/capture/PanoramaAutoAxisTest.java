package com.particlesdevs.photoncamera.capture;

import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PanoramaAutoAxisTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private PanoramaCaptureSession started(PanoramaCaptureSpec spec) throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(spec);
        assertTrue(session.accept(temporary.newFile().toPath(),
                new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
        return session;
    }

    private static PanoramaMotion at(long t, double yaw, double pitch, double roll) {
        return new PanoramaMotion(t, yaw, pitch, roll, 1d);
    }

    @Test public void uprightPortraitRollNearPlusMinus180DoesNotTripRollDrift() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.phoneSweep(50d, 66d));
        assertTrue(session.accept(temporary.newFile().toPath(), at(1_000, 0d, 0d, 179.6d)));
        // Circularly averaged roll stays near 180 and wraps to the other sign.
        PanoramaCaptureSession.Guide guide = session.consider(at(2_000, 20d, 0d,
                -179.95d));
        assertNotEquals("roll_drift", guide.reason());
        assertEquals(PanoramaAxis.HORIZONTAL, guide.axis());
    }

    @Test public void arithmeticRollMeanAcrossWrapWouldTripRollDrift() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.phoneSweep(50d, 66d));
        assertTrue(session.accept(temporary.newFile().toPath(), at(1_000, 0d, 0d, 179.6d)));
        assertEquals("roll_drift", session.consider(at(2_000, 20d, 0d, 0.1d)).reason());
    }

    @Test public void jitterAndRotationOnlyStayNeutral() throws Exception {
        PanoramaCaptureSession session = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        for (PanoramaMotion jitter : new PanoramaMotion[]{
                at(2_000, 2d, 1d, 0d), at(3_000, -2d, -1.5d, 0d), at(4_000, 0d, 0d, 12d)}) {
            PanoramaCaptureSession.Guide guide = session.consider(jitter);
            assertFalse(guide.ready());
            assertNull(guide.axis());
        }
        assertFalse(session.sweepLatched());
        assertEquals("detecting_direction", session.consider(at(5_000, 1d, 0d, 0d)).reason());
        PanoramaGuideState state = session.guideState(session.consider(at(6_000, 1d, 0d, 0d)));
        assertNull(state.axis());
        assertEquals(0, state.direction());
    }

    @Test public void allFourDirectionsLatchWithSignedDirection() throws Exception {
        double[][] moves = {{30d, 0d, 1}, {-30d, 0d, -1}, {0d, -25d, 1}, {0d, 25d, -1}};
        PanoramaAxis[] axes = {PanoramaAxis.HORIZONTAL, PanoramaAxis.HORIZONTAL,
                PanoramaAxis.VERTICAL, PanoramaAxis.VERTICAL};
        for (int i = 0; i < moves.length; i++) {
            PanoramaCaptureSession session = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
            PanoramaCaptureSession.Guide guide = session.consider(
                    at(2_000, moves[i][0], moves[i][1], 0d));
            assertEquals(axes[i], guide.axis());
            assertEquals((int) moves[i][2], guide.direction());
            assertEquals(axes[i], session.sweepAxis());
            PanoramaGuideState state = session.guideState(guide);
            assertEquals(axes[i], state.axis());
            assertEquals((int) moves[i][2], state.direction());
        }
    }

    @Test public void diagonalStaysAmbiguousUntilOneAxisDominates() throws Exception {
        PanoramaCaptureSession session = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        PanoramaCaptureSession.Guide diagonal = session.consider(at(2_000, 14d, -10.6d, 0d));
        assertEquals("ambiguous_diagonal", diagonal.reason());
        assertFalse(session.sweepLatched());
        assertEquals(PanoramaGuideState.Warning.DIAGONAL, session.guideState(diagonal).warning());
        assertEquals(PanoramaAxis.HORIZONTAL, session.consider(at(3_000, 40d, -10d, 0d)).axis());
    }

    @Test public void fieldOfViewPerAxisDecidesWhichMovementDominates() throws Exception {
        // 10 degrees of yaw and 10 of elevation: the narrow axis moved further across its frame.
        PanoramaCaptureSession portrait = started(PanoramaCaptureSpec.phoneSweep(53d, 70d));
        assertEquals(PanoramaAxis.HORIZONTAL,
                portrait.consider(at(2_000, 10d, -4d, 0d)).axis());
        PanoramaCaptureSession landscape = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        assertEquals(PanoramaAxis.VERTICAL,
                landscape.consider(at(2_000, 4d, -10d, 0d)).axis());
        PanoramaCaptureSpec spec = PanoramaCaptureSpec.phoneSweep(70d, 53d);
        assertTrue(spec.requiredAngularStepDegrees(PanoramaAxis.VERTICAL)
                < spec.requiredAngularStepDegrees(PanoramaAxis.HORIZONTAL));
    }

    @Test public void verticalSweepUsesVerticalOverlapAndNeverFlips() throws Exception {
        PanoramaCaptureSpec spec = PanoramaCaptureSpec.phoneSweep(70d, 53d);
        PanoramaCaptureSession session = started(spec);
        double step = spec.requiredAngularStepDegrees(PanoramaAxis.VERTICAL);
        assertEquals("overlap_not_ready",
                session.consider(at(2_000, 0d, -step * 0.5d, 0d)).reason());
        assertTrue(session.accept(temporary.newFile().toPath(), at(3_000, 0d, -step, 0d)));
        assertEquals(1, session.sweepDirection());
        assertEquals(step, session.sweepDegrees(), 1e-6);
        assertEquals(-step, session.sweepAngles()[0] - session.sweepAngles()[1], 1e-6);
        // Reversal is rejected and the direction stays latched.
        assertEquals("wrong_direction", session.consider(at(4_000, 0d, 0d, 0d)).reason());
        assertFalse(session.accept(temporary.newFile().toPath(), at(5_000, 0d, step * 0.5d, 0d)));
        assertEquals(1, session.sweepDirection());
        assertEquals(PanoramaAxis.VERTICAL, session.sweepAxis());
        // Overlap too small on the latched axis.
        assertEquals("overlap_exceeded",
                session.consider(at(6_000, 0d, -step - spec.maximumAngularStepDegrees(
                        PanoramaAxis.VERTICAL) - 1d, 0d)).reason());
    }

    @Test public void crossAxisDriftAppliesToTheLatchedAxis() throws Exception {
        PanoramaCaptureSession vertical = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        assertEquals("yaw_drift", vertical.consider(at(2_000, 16d, -40d, 0d)).reason());
        PanoramaCaptureSession horizontal = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        assertEquals("pitch_drift", horizontal.consider(at(2_000, 60d, -16d, 0d)).reason());
        assertEquals("roll_drift", horizontal.consider(at(3_000, 40d, 0d, 16d)).reason());
    }

    @Test public void fastMotionNeverLatches() throws Exception {
        PanoramaCaptureSession session = started(PanoramaCaptureSpec.phoneSweep(70d, 53d));
        PanoramaCaptureSession.Guide guide = session.consider(
                new PanoramaMotion(2_000, 40d, 0d, 0d, 90d));
        assertEquals("too_fast", guide.reason());
        assertFalse(session.sweepLatched());
    }

    @Test public void verticalGuideStateMovesTheDotAlongTheLatchedAxis() throws Exception {
        PanoramaCaptureSpec spec = PanoramaCaptureSpec.phoneSweep(70d, 53d);
        PanoramaCaptureSession session = started(spec);
        double step = spec.requiredAngularStepDegrees(PanoramaAxis.VERTICAL);
        PanoramaGuideState half = session.guideState(session.consider(
                at(2_000, 0d, -step / 2d, 0d)));
        assertEquals(PanoramaAxis.VERTICAL, half.axis());
        assertEquals(0.5d, half.targetOffset(), 1e-9);
        assertEquals(-0.5d, half.dotPosition(), 1e-9);
        PanoramaGuideState drift = session.guideState(session.consider(
                at(3_000, 16d, -step, 0d)));
        assertEquals(PanoramaGuideState.Warning.SIDEWAYS, drift.warning());
        assertEquals(16d, drift.heightDegrees(), 1e-9);
    }
}
