package com.particlesdevs.photoncamera.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public class CameraSingleInstanceManifestTest {
    private static final String NS = "http://schemas.android.com/apk/res/android";

    private Element activity(String suffix) throws Exception {
        File manifest = new File("src/main/AndroidManifest.xml");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        NodeList list = factory.newDocumentBuilder()
                .parse(manifest).getElementsByTagName("activity");
        for (int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);
            if (e.getAttributeNS(NS, "name").endsWith(suffix)) return e;
        }
        throw new AssertionError(suffix);
    }

    @Test public void cameraIsSingleTaskSharingTheSplashAffinity() throws Exception {
        Element camera = activity(".camera.CameraActivity");
        assertEquals("singleTask", camera.getAttributeNS(NS, "launchMode"));
        assertEquals(camera.getAttributeNS(NS, "taskAffinity"),
                activity(".SplashActivity").getAttributeNS(NS, "taskAffinity"));
        assertEquals("true", activity(".SplashActivity").getAttributeNS(NS, "excludeFromRecents"));
    }

    @Test public void resultCaptureUsesItsOwnTask() throws Exception {
        Element external = activity(".ExternalCaptureActivity");
        assertNotEquals("singleTask", external.getAttributeNS(NS, "launchMode"));
        assertNotEquals(activity(".camera.CameraActivity").getAttributeNS(NS, "taskAffinity"),
                external.getAttributeNS(NS, "taskAffinity"));
    }
}
