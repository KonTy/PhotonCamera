import com.particlesdevs.photoncamera.processing.panorama.*;
import com.particlesdevs.photoncamera.processing.panorama.PanoramaSession.State;
import java.util.*;

/** Progressive-preview and cancel latency through StitchPipeline with a work-simulating engine. */
public class LatencyTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }
    static final int TILE_MS = 30;

    static class SlowEngine implements StitchPipeline.Engine {
        void work(StitchPipeline.StageSink k, int ms) throws Exception {
            for (int t = 0; t < ms; t += 5) { Thread.sleep(5); }
            k.progress(1.0);
        }
        public void features(List<String> f, StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
        public void matchAndHomography(StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
        public void bundleAdjust(StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
        public void exposureCompensation(StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
        public void findSeams(StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
        public void blendTile(int t, int n, StitchPipeline.StageSink k) { try { work(k, TILE_MS); } catch (Exception e) { throw new RuntimeException(e); } k.preview("tile" + t); }
        public void encode(String o, StitchPipeline.StageSink k) { try { work(k, 10); } catch (Exception e) { throw new RuntimeException(e); } }
    }

    static PanoramaSession ready() {
        PanoramaSession s = new PanoramaSession(3);
        s.arm(); s.frameCaptured(); s.frameCaptured(); s.frameCaptured(); s.finishCapture(2);
        return s;
    }

    public static void main(String[] args) throws Exception {
        // first progressive preview arrives after the setup stages + one tile, long before the full run ends
        PanoramaSession s = ready();
        final long t0 = System.nanoTime();
        final long[] firstPreview = {-1};
        final int[] previews = {0};
        StitchPipeline p = new StitchPipeline(s, new SlowEngine(), new StitchPipeline.Listener() {
            public void onStage(String x) {}
            public void onPreview(Object o) { if (firstPreview[0] < 0) firstPreview[0] = System.nanoTime(); previews[0]++; }
        });
        boolean ok = p.run(Arrays.asList("a", "b", "c"), 10, "o");
        double total = (System.nanoTime() - t0) / 1e6, first = (firstPreview[0] - t0) / 1e6;
        System.out.printf("total %.0f ms, first preview %.0f ms, previews %d%n", total, first, previews[0]);
        check(ok && previews[0] == 10, "10 progressive previews delivered");
        check(first < total * 0.5, "first preview arrives before half of the total time");

        // cancel from another thread mid-blend: stops within one tile
        PanoramaSession c = ready();
        final long[] cancelAt = {0};
        final int[] seen = {0};
        StitchPipeline cp = new StitchPipeline(c, new SlowEngine(), new StitchPipeline.Listener() {
            public void onStage(String x) {}
            public void onPreview(Object o) { if (++seen[0] == 3) { cancelAt[0] = System.nanoTime(); new Thread(c::cancel).start(); } }
        });
        boolean r = cp.run(Arrays.asList("a", "b", "c"), 10, "o");
        double lat = (System.nanoTime() - cancelAt[0]) / 1e6;
        System.out.printf("cancel latency %.0f ms (tile = %d ms)%n", lat, TILE_MS);
        check(!r && c.state() == State.CANCELLED, "cancelled run ends CANCELLED");
        check(seen[0] <= 4, "at most one extra tile after cancel (" + seen[0] + " previews)");
        check(lat < 2 * TILE_MS + 50, "cancel latency < 2 tiles + slack");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
