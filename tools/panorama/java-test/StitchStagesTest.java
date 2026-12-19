import com.particlesdevs.photoncamera.processing.panorama.*;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaSession.State;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;

public class StitchStagesTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }

    static PanoramaSession ready() {
        PanoramaSession s = new PanoramaSession(3);
        s.arm(); s.frameCaptured(); s.frameCaptured(); s.frameCaptured(); s.finishCapture(2);
        return s;
    }

    static final StitchPipeline.Listener NOOP = new StitchPipeline.Listener() {
        public void onStage(String x) {}
        public void onPreview(Object o) {}
    };

    static class FakeEngine implements StitchPipeline.Engine {
        final List<String> calls = new ArrayList<>();
        final String cancelAt; final PanoramaSession s;
        FakeEngine(PanoramaSession s, String cancelAt) { this.s = s; this.cancelAt = cancelAt; }
        void hit(String n, StitchPipeline.StageSink k) { calls.add(n); if (n.equals(cancelAt)) s.cancel(); k.progress(0.5); }
        public void features(List<String> f, StitchPipeline.StageSink k) { hit("features", k); }
        public void matchAndHomography(StitchPipeline.StageSink k) { hit("match", k); }
        public void bundleAdjust(StitchPipeline.StageSink k) { hit("adjust", k); }
        public void exposureCompensation(StitchPipeline.StageSink k) { hit("exposure", k); }
        public void findSeams(StitchPipeline.StageSink k) { hit("seams", k); }
        public void blendTile(int t, int n, StitchPipeline.StageSink k) { hit("blend" + t, k); k.preview("p" + t); }
        public void encode(String o, StitchPipeline.StageSink k) { hit("encode", k); }
    }

    public static void main(String[] a) throws Exception {
        PanoramaSession s = ready();
        FakeEngine e = new FakeEngine(s, "");
        List<String> previews = new ArrayList<>(), stages = new ArrayList<>();
        List<Double> prog = new ArrayList<>();
        StitchPipeline p = new StitchPipeline(s, e, new StitchPipeline.Listener() {
            public void onStage(String st) { stages.add(st); prog.add(s.progress()); }
            public void onPreview(Object o) { previews.add((String) o); prog.add(s.progress()); }
        });
        boolean ok = p.run(Arrays.asList("a", "b", "c"), 3, "out.jpg");
        check(ok && s.state() == State.DONE && s.progress() == 1.0, "pipeline completes");
        check(stages.equals(Arrays.asList("features", "match", "adjust", "exposure", "seams", "blend", "encode")), "stage order");
        check(previews.equals(Arrays.asList("p0", "p1", "p2")), "progressive preview per tile");
        boolean mono = true; for (int i = 1; i < prog.size(); i++) mono &= prog.get(i) >= prog.get(i - 1);
        check(mono && prog.get(0) >= 0.25, "progress monotonic");

        PanoramaSession c = ready(); FakeEngine ce = new FakeEngine(c, "blend1");
        boolean r = new StitchPipeline(c, ce, NOOP).run(Arrays.asList("a", "b"), 3, "o");
        check(!r && c.state() == State.CANCELLED && !ce.calls.contains("blend2") && !ce.calls.contains("encode"), "cancel mid-blend stops tiles");
        PanoramaSession c2 = ready(); FakeEngine ce2 = new FakeEngine(c2, "features");
        new StitchPipeline(c2, ce2, NOOP).run(Arrays.asList("a", "b"), 1, "o");
        check(c2.state() == State.CANCELLED && ce2.calls.size() == 1, "cancel after first stage");
        PanoramaSession f = ready();
        StitchPipeline.Engine bad = new FakeEngine(f, "") {
            public void matchAndHomography(StitchPipeline.StageSink k) { throw new RuntimeException("no overlap"); }
        };
        boolean fr = new StitchPipeline(f, bad, NOOP).run(Arrays.asList("a", "b"), 1, "o");
        check(!fr && f.state() == State.FAILED, "engine failure -> FAILED");

        double[] truth = {1.0, 0.8, 1.1};
        double[][] m = new double[3][3]; boolean[][] v = new boolean[3][3];
        for (int[] pr : new int[][]{{0, 1}, {1, 2}}) {
            v[pr[0]][pr[1]] = v[pr[1]][pr[0]] = true;
            m[pr[0]][pr[1]] = 100 * truth[pr[0]]; m[pr[1]][pr[0]] = 100 * truth[pr[1]];
        }
        double[] g = ExposureGains.solve(m, v);
        check(Math.abs(g[1] / g[0] * truth[1] / truth[0] - 1) < 1e-6 && Math.abs(g[2] / g[0] * truth[2] / truth[0] - 1) < 1e-6,
                "gain compensation equalises overlaps");

        float[][] cost = new float[20][15];
        for (float[] row : cost) Arrays.fill(row, 10f);
        for (int y = 0; y < 20; y++) cost[y][5 + y / 5] = 0f;
        int[] seam = DpSeam.find(cost); boolean on = true;
        for (int y = 0; y < 20; y++) on &= seam[y] == 5 + y / 5;
        check(on, "DP seam follows valley");

        String pk = XmpGPano.buildPacket(15000, 3000, 270, 123.4, 5);
        byte[] jpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        byte[] out = XmpGPano.insert(jpeg, pk);
        String txt = new String(out, StandardCharsets.UTF_8);
        String xml = txt.substring(txt.indexOf("<x:xmpmeta"), txt.indexOf("</x:xmpmeta>") + 12);
        DocumentBuilderFactory df = DocumentBuilderFactory.newInstance(); df.setNamespaceAware(true);
        org.w3c.dom.Element d = (org.w3c.dom.Element) df.newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
                .getElementsByTagNameNS("http://www.w3.org/1999/02/22-rdf-syntax-ns#", "Description").item(0);
        String ns = "http://ns.google.com/photos/1.0/panorama/";
        int fw = Integer.parseInt(d.getAttributeNS(ns, "FullPanoWidthPixels")), fh = Integer.parseInt(d.getAttributeNS(ns, "FullPanoHeightPixels"));
        int cl = Integer.parseInt(d.getAttributeNS(ns, "CroppedAreaLeftPixels")), ct = Integer.parseInt(d.getAttributeNS(ns, "CroppedAreaTopPixels"));
        int cw = Integer.parseInt(d.getAttributeNS(ns, "CroppedAreaImageWidthPixels")), ch = Integer.parseInt(d.getAttributeNS(ns, "CroppedAreaImageHeightPixels"));
        check(fw == 20000 && fh == 10000 && cw == 15000 && ch == 3000 && cl + cw <= fw && ct + ch <= fh && cl == 2500
                && "True".equals(d.getAttributeNS(ns, "UsePanoramaViewer"))
                && "equirectangular".equals(d.getAttributeNS(ns, "ProjectionType")),
                "GPano parses as XML, fields consistent");
        int len = ((out[4] & 0xFF) << 8) | (out[5] & 0xFF);
        check(out[2] == (byte) 0xFF && out[3] == (byte) 0xE1 && out.length == jpeg.length + 2 + len, "APP1 length matches payload");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
