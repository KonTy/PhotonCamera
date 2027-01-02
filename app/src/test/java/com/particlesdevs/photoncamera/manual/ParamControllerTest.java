package com.particlesdevs.photoncamera.manual;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ParamControllerTest {
    @Test public void autoIsStoredAsUnset() {
        assertEquals(-1, ParamController.unsetWhenAuto(0));
        assertEquals(-1, ParamController.unsetWhenAuto(-1));
        assertEquals(800, ParamController.unsetWhenAuto(800));
    }
}
