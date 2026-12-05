package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PanoramaDiagnosticsSummaryTest {
    @Test public void summaryUsesMessageOrClassName() {
        assertEquals("boom", PanoramaDiagnostics.summary(new java.io.IOException("boom")));
        assertEquals("UnsatisfiedLinkError", PanoramaDiagnostics.summary(new UnsatisfiedLinkError()));
    }
}
