package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyFrameTransformTest {
    @Test
    public void cropAndRowAwareTransformStayInsidePhysicalSource() {
        SuperSteadyFrameTransform transform = SuperSteadyFrameTransform.create(
                0L,
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                1_000_000_000L,
                18_000_000L,
                0L,
                33_333_333L,
                SuperSteadyCapability.SOURCE_8K,
                SuperSteadyCapability.OUTPUT_4K,
                140.0,
                -90.0,
                Math.toRadians(0.2),
                Math.toRadians(-0.1),
                35.0,
                -12.0,
                -35.0,
                12.0,
                SuperSteadyFrameTransform.Evidence.anchor(),
                SuperSteadyTestFixtures.guardrails());

        assertTrue(transform.isAdmissible());
        assertTrue(transform.minimumCornerMarginPixels() >= 0.0);
        assertTrue(transform.crop().left >= 0);
        assertTrue(transform.crop().top >= 0);
        assertTrue(transform.crop().right() <= SuperSteadyCapability.SOURCE_8K.width);
        assertTrue(transform.crop().bottom() <= SuperSteadyCapability.SOURCE_8K.height);
        assertTrue(transform.crop().width >= SuperSteadyCapability.OUTPUT_4K.width);
        assertTrue(transform.crop().height >= SuperSteadyCapability.OUTPUT_4K.height);
        assertTrue(transform.crop().widthCropFraction
                <= SuperSteadyTestFixtures.guardrails().maximumCropFraction());
        assertTrue(transform.crop().heightCropFraction
                <= SuperSteadyTestFixtures.guardrails().maximumCropFraction());
        assertTrue((transform.crop().width & 1) == 0);
        assertTrue((transform.crop().height & 1) == 0);
        assertEquals(0L, transform.sourceSequenceNumber());
        assertEquals(
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                transform.sourceTimestampDomain());
        assertEquals(
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                transform.sourceTimestampOrigin());
        assertEquals(18_000_000L, transform.sourceReadoutDurationNs());
        assertEquals(35.0, transform.topTranslationX(), 0.0);
        assertEquals(-35.0, transform.bottomTranslationX(), 0.0);
    }

    @Test
    public void transformOutsideOverscanIsRejectedRatherThanClampedToBorder() {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        boolean admits = SuperSteadyFrameTransform.admits(
                SuperSteadyCapability.SOURCE_8K,
                SuperSteadyCapability.OUTPUT_4K,
                2_000.0,
                1_000.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                guardrails);
        assertFalse(admits);

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> SuperSteadyFrameTransform.create(
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                        1_000_000_000L,
                        18_000_000L,
                        0L,
                        33_333_333L,
                        SuperSteadyCapability.SOURCE_8K,
                        SuperSteadyCapability.OUTPUT_4K,
                        2_000.0,
                        1_000.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        SuperSteadyFrameTransform.Evidence.anchor(),
                        guardrails));
        assertTrue(failure.code() == SuperSteadyException.Code.GUARDRAIL);
    }

    @Test
    public void ordinary4kCropIsNotAnAdmissibleSuperSteadyTransform() {
        assertFalse(SuperSteadyFrameTransform.admits(
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.OUTPUT_4K,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                SuperSteadyTestFixtures.guardrails()));
    }

    @Test
    public void excessiveRollFailsTransformGuardrail() {
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> SuperSteadyFrameTransform.create(
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                        1_000_000_000L,
                        18_000_000L,
                        0L,
                        33_333_333L,
                        SuperSteadyCapability.SOURCE_8K,
                        SuperSteadyCapability.OUTPUT_4K,
                        0.0,
                        0.0,
                        0.0,
                        Math.toRadians(6.0),
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        SuperSteadyFrameTransform.Evidence.anchor(),
                        SuperSteadyTestFixtures.guardrails()));
        assertTrue(failure.code() == SuperSteadyException.Code.GUARDRAIL);
    }

    @Test
    public void missingOrExcessiveReadoutIsNotInventedByTheCropTransform() {
        SuperSteadyException missing = assertThrows(
                SuperSteadyException.class,
                () -> SuperSteadyFrameTransform.create(
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                        1_000_000_000L,
                        -1L,
                        0L,
                        33_333_333L,
                        SuperSteadyCapability.SOURCE_8K,
                        SuperSteadyCapability.OUTPUT_4K,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        SuperSteadyFrameTransform.Evidence.anchor(),
                        SuperSteadyTestFixtures.guardrails()));
        assertEquals(SuperSteadyException.Code.INVALID_TIMING, missing.code());

        assertFalse(SuperSteadyFrameTransform.admits(
                SuperSteadyCapability.SOURCE_8K,
                SuperSteadyCapability.OUTPUT_4K,
                0.0,
                0.0,
                0.0,
                0.0,
                900.0,
                900.0,
                -900.0,
                -900.0,
                SuperSteadyTestFixtures.guardrails()));
    }
}
