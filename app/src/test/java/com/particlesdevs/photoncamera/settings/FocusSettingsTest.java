package com.particlesdevs.photoncamera.settings;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FocusSettingsTest {
    @Test public void legacyPersonPolicySplitsIntoAreaAndSubject() {
        assertEquals("auto", FocusSettings.area("person"));
        assertEquals("person", FocusSettings.subject(null, "person"));
    }

    @Test public void plainAreaKeepsSubjectOff() {
        assertEquals("spot", FocusSettings.area("spot"));
        assertEquals("off", FocusSettings.subject(null, "spot"));
        assertEquals("legacy", FocusSettings.area(null));
    }

    @Test public void explicitSubjectWinsOverLegacyArea() {
        assertEquals("off", FocusSettings.subject("off", "person"));
    }

    @Test public void pickingSubjectKeepsAreaAndPickingAreaClearsSubject() {
        FocusSettings.Update person = FocusSettings.pick("spot", "person");
        assertEquals("spot", person.area);
        assertEquals("person", person.subject);
        FocusSettings.Update wide = FocusSettings.pick("spot", "wide");
        assertEquals("wide", wide.area);
        assertEquals("off", wide.subject);
        assertEquals("person", FocusSettings.menuValue("spot", "person"));
        assertEquals("spot", FocusSettings.menuValue("spot", "off"));
    }
}
