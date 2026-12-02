package com.particlesdevs.photoncamera.processing.hyperlapse;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseCropTransformTest {
    @Test public void identityKeepsTheFullFrame() {
        HyperlapseCropTransform transform = HyperlapseCropTransform.fit(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0), 100, 50);

        assertEquals(1, transform.cropScale(), 0);
        assertArrayEquals(new float[]{.5f, .5f}, transform.sourceUv(0.5f, 0.5f), 0);
        assertArrayEquals(new float[]{1, 1}, transform.sourceUv(1, 1), 0);
    }

    @Test public void translationCropsFarEnoughToRetainEveryCorner() {
        HyperlapseCropTransform transform = HyperlapseCropTransform.fit(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 10, 0), 100, 50);

        assertTrue(transform.cropScale() < 1);
        for (float x : new float[]{0, .5f, 1}) {
            for (float y : new float[]{0, .5f, 1}) {
                float[] source = transform.sourceUv(x, y);
                assertTrue(source[0] >= -1.0e-5f && source[0] <= 1 + 1.0e-5f);
                assertTrue(source[1] >= -1.0e-5f && source[1] <= 1 + 1.0e-5f);
            }
        }
    }

    @Test public void rotationAndTranslationRemainFiniteAndCropBounded() {
        double cosine = Math.cos(.1);
        double sine = Math.sin(.1);
        HyperlapseCropTransform transform = HyperlapseCropTransform.fit(
                new HyperlapsePathSmoother.Affine2D(
                        cosine, -sine, sine, cosine, 3, -2), 1920, 1080);

        assertTrue(transform.cropScale() > 0 && transform.cropScale() <= 1);
        for (float x : new float[]{0, 1}) {
            for (float y : new float[]{0, 1}) {
                float[] source = transform.sourceUv(x, y);
                assertTrue(Float.isFinite(source[0]));
                assertTrue(Float.isFinite(source[1]));
                assertTrue(source[0] >= -1.0e-5f && source[0] <= 1 + 1.0e-5f);
                assertTrue(source[1] >= -1.0e-5f && source[1] <= 1 + 1.0e-5f);
            }
        }
    }

    @Test public void singularAndUncoverableTransformsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapseCropTransform.fit(
                        new HyperlapsePathSmoother.Affine2D(1, 0, 1, 0, 0, 0),
                        100, 50));
        assertThrows(IllegalArgumentException.class,
                () -> HyperlapseCropTransform.fit(
                        new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 60, 0),
                        100, 50));
    }

    @Test public void inverseMatrixIsDefensivelyOwned() {
        HyperlapseCropTransform transform = HyperlapseCropTransform.fit(
                new HyperlapsePathSmoother.Affine2D(1, 0, 0, 1, 0, 0), 100, 50);
        float[] inverse = transform.inverseMatrix();
        inverse[0] = 9;
        assertEquals(1, transform.inverseMatrix()[0], 0);
    }
}
