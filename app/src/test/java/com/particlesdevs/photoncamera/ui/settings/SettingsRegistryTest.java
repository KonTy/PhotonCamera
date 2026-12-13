package com.particlesdevs.photoncamera.ui.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

public class SettingsRegistryTest {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final File RES = new File("src/main/res");

    private static Document parse(File f) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        return dbf.newDocumentBuilder().parse(f);
    }

    private static Map<String, String> resources() throws Exception {
        Map<String, String> res = new HashMap<>();
        File[] files = new File(RES, "values").listFiles((d, n) -> n.endsWith(".xml"));
        for (File f : files) {
            Document d = parse(f);
            NodeList nl = d.getDocumentElement().getChildNodes();
            for (int i = 0; i < nl.getLength(); i++) {
                Node n = nl.item(i);
                if (!(n instanceof Element)) continue;
                Element e = (Element) n;
                String tag = e.getTagName();
                if (tag.equals("string") || tag.equals("bool") || tag.equals("integer")) {
                    res.put(tag + "/" + e.getAttribute("name"), e.getTextContent().trim());
                }
            }
        }
        return res;
    }

    private static String resolve(Map<String, String> res, String v) {
        if (v == null || v.isEmpty()) return null;
        Matcher m = Pattern.compile("@(string|bool|integer)/(.+)").matcher(v);
        if (!m.matches()) return v;
        String r = res.get(m.group(1) + "/" + m.group(2));
        assertNotNull("unresolved " + v, r);
        return r;
    }

    private static final class Xml {
        final Map<String, String> defaults = new LinkedHashMap<>();
        final Set<String> structural = new HashSet<>();
    }

    private static Xml readXml() throws Exception {
        Map<String, String> res = resources();
        Xml out = new Xml();
        Element root = parse(new File(RES, "xml/preferences.xml")).getDocumentElement();
        out.structural.add(resolve(res, root.getAttributeNS(ANDROID, "key")));
        walk(root, res, out, false);
        return out;
    }

    private static void walk(Element parent, Map<String, String> res, Xml out, boolean insideAbout) {
        NodeList nl = parent.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            if (!(nl.item(i) instanceof Element)) continue;
            Element e = (Element) nl.item(i);
            String key = resolve(res, e.getAttributeNS(ANDROID, "key"));
            String tag = e.getTagName();
            if (tag.equals("PreferenceCategory") || key.equals("pref_video_settings_submenu")) {
                out.structural.add(key);
                walk(e, res, out, insideAbout);
            } else if (insideAbout) {
                out.structural.add(key);
            } else {
                String def = resolve(res, e.getAttributeNS(ANDROID, "defaultValue"));
                assertTrue("duplicate key in XML " + key, out.defaults.put(key, def) == null
                        && !out.defaults.containsKey(key + "#"));
                if (key.equals("pref_about_key")) walk(e, res, out, true);
            }
        }
    }

    @Test
    public void everyXmlKeyRegisteredExactlyOnceWithUnchangedDefault() throws Exception {
        Xml xml = readXml();
        Map<String, SettingsRegistry.Setting> seen = new HashMap<>();
        for (SettingsRegistry.Setting s : SettingsRegistry.SETTINGS) {
            assertTrue("registered twice: " + s.key, seen.put(s.key, s) == null);
            assertTrue("unknown key " + s.key, xml.defaults.containsKey(s.key));
            assertEquals("default changed for " + s.key, xml.defaults.get(s.key), s.defaultValue);
            assertNotNull("unknown group " + s.group + " for " + s.key, SettingsRegistry.group(s.group));
        }
        Set<String> missing = new HashSet<>(xml.defaults.keySet());
        missing.removeAll(seen.keySet());
        assertTrue("keys not registered: " + missing, missing.isEmpty());
    }

    @Test
    public void pinnedKeysAreRegistered() {
        assertEquals(SettingsRegistry.MY_MENU, SettingsRegistry.myMenuKeys());
    }

    @Test
    public void pinnedKeysHaveNoDuplicates() {
        assertEquals(new HashSet<>(SettingsRegistry.MY_MENU).size(), SettingsRegistry.MY_MENU.size());
    }

    @Test
    public void lapsePrefsShareOneGroupInBothModes() {
        for (SettingsRegistry.Setting s : SettingsRegistry.SETTINGS) {
            if (s.key.startsWith("pref_lapse_")) {
                assertEquals(s.key, "lapse", s.group);
                assertEquals(s.key, SettingsRegistry.Mode.BOTH, s.mode);
            }
        }
    }

    @Test
    public void overridesMoveAndReorderWithoutChangingTheRegistry() {
        SettingsRegistry.Context ctx = new SettingsRegistry.Context(true, false, true, false);
        SettingsOverrides o = new SettingsOverrides();
        // A movie-only setting moved into a still group stays visible only in movie mode.
        o.moveToGroup("pref_video_ois_key", "zoom", new ArrayList<>());
        assertTrue(keys(SettingsRegistry.plan(new SettingsRegistry.Context(true, true, true, false), o))
                .contains("pref_video_ois_key"));
        assertFalse(keys(SettingsRegistry.plan(ctx, o)).contains("pref_video_ois_key"));
        SettingsRegistry.TabPlan shooting = SettingsRegistry.plan(
                new SettingsRegistry.Context(true, true, true, false), o).get(0);
        boolean inZoom = false;
        for (SettingsRegistry.GroupPlan gp : shooting.groups)
            if (gp.group.id.equals("zoom")) inZoom = gp.keys.contains("pref_video_ois_key");
        assertTrue(inZoom);

        List<String> zoom = new ArrayList<>();
        for (SettingsRegistry.TabPlan tp : SettingsRegistry.plan(ctx, null))
            for (SettingsRegistry.GroupPlan gp : tp.groups)
                if (gp.group.id.equals("shooting_display")) zoom = gp.keys;
        SettingsOverrides o2 = new SettingsOverrides();
        o2.shift(zoom.get(0), "shooting_display", zoom, 1);
        List<String> moved = new ArrayList<>();
        for (SettingsRegistry.TabPlan tp : SettingsRegistry.plan(ctx, o2))
            for (SettingsRegistry.GroupPlan gp : tp.groups)
                if (gp.group.id.equals("shooting_display")) moved = gp.keys;
        assertEquals(zoom.get(0), moved.get(1));
        assertEquals(zoom.get(1), moved.get(0));
    }

    @Test
    public void overridesRoundTripAndDropUnknownEntries() {
        SettingsOverrides o = new SettingsOverrides();
        o.moveToGroup("pref_horizon", "zoom", new ArrayList<>());
        SettingsOverrides back = SettingsOverrides.parse(o.serialize() + ";nope=zoom:10;pref_horizon=bad:1");
        assertEquals("zoom", back.get("pref_horizon").group);
        assertEquals(1, back.serialize().split(";").length);
        o.reset();
        assertTrue(o.isEmpty());
    }

    @Test
    public void heicBitDepthLivesUnderShootingImageQuality() {
        for (SettingsRegistry.Setting s : SettingsRegistry.SETTINGS) {
            if (s.key.equals("pref_heic_bit_depth")) {
                assertEquals("image_quality", s.group);
                assertEquals(SettingsRegistry.Tab.SHOOTING, SettingsRegistry.group(s.group).tab);
                assertFalse(s.advanced);
                return;
            }
        }
        throw new AssertionError("pref_heic_bit_depth missing");
    }

    @Test
    public void imageQualityHeaderKeepsRegistryTitle() {
        assertEquals("Image Quality", SettingsRegistry.groupTitle("image_quality", false, "0"));
        assertEquals("Image Quality\t(Lens: 2)", SettingsRegistry.groupTitle("image_quality", true, "2"));
        for (String key : new String[]{"pref_save_heic_key", "pref_heic_bit_depth", "pref_ultrahdr_key"}) {
            for (SettingsRegistry.Setting s : SettingsRegistry.SETTINGS) {
                if (s.key.equals(key)) assertEquals("image_quality", s.group);
            }
        }
    }

    private static List<String> keys(List<SettingsRegistry.TabPlan> plan) {
        List<String> out = new ArrayList<>();
        for (SettingsRegistry.TabPlan t : plan)
            for (SettingsRegistry.GroupPlan g : t.groups) out.addAll(g.keys);
        return out;
    }

    @Test
    public void advancedAndModeFilteringFollowTheContext() {
        List<String> still = keys(SettingsRegistry.plan(new SettingsRegistry.Context(true, false, true, false)));
        assertTrue(still.contains("pref_save_heic_key"));
        assertTrue(still.contains("pref_save_raw_key"));
        assertFalse("jpeg-only hidden in HDR+", still.contains("pref_enable_system_nr_key"));
        assertFalse("movie hidden in still", still.contains("pref_video_resolution_key"));
        assertFalse("advanced hidden", still.contains("pref_merge_seekbar_key"));
        assertFalse(still.contains("pref_night_debug_dump"));

        List<String> video = keys(SettingsRegistry.plan(new SettingsRegistry.Context(true, true, true, false)));
        assertTrue(video.contains("pref_video_resolution_key"));
        assertFalse(video.contains("pref_save_heic_key"));

        List<String> all = keys(SettingsRegistry.plan(new SettingsRegistry.Context(true, false, true, true)));
        assertTrue(all.contains("pref_merge_seekbar_key"));
        assertTrue(all.contains("pref_video_resolution_key"));
        assertTrue(all.contains("pref_night_debug_dump"));

        List<String> jpeg = keys(SettingsRegistry.plan(new SettingsRegistry.Context(false, false, false, false)));
        assertTrue(jpeg.contains("pref_enable_system_nr_key"));
        assertFalse(jpeg.contains("pref_save_raw_key"));
    }

    @Test
    public void itemsFollowTheirGroupAndOrder() {
        List<SettingsRegistry.TabPlan> plan = SettingsRegistry.plan(new SettingsRegistry.Context(false, false, true, true));
        for (SettingsRegistry.TabPlan t : plan) {
            int lastGroup = Integer.MIN_VALUE;
            for (SettingsRegistry.GroupPlan g : t.groups) {
                assertTrue(g.group.order >= lastGroup);
                lastGroup = g.group.order;
                assertEquals(t.tab, g.group.tab);
            }
        }
    }
}
