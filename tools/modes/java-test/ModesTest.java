import com.particlesdevs.photoncamera.processing.modes.*;
import java.util.*;

public class ModesTest {
    static int failed;
    static void check(boolean ok, String n) { System.out.println((ok ? "PASS " : "FAIL ") + n); if (!ok) failed++; }

    public static void main(String[] a) {
        TimelapseScheduler t = new TimelapseScheduler(1000, 5);
        t.start(0);
        int fired = 0; long now = 0;
        // slow shots (1.3 s) must not drift the schedule: slots skipped, not delayed
        List<Long> times = new ArrayList<>();
        for (now = 0; !t.finished() && now < 20_000_000_000L; now += 50_000_000L) {
            if (t.poll(now)) { times.add(now); fired++; if (fired % 2 == 0) t.shotDone(); }
            if (now % 1_300_000_000L < 50_000_000L) t.shotDone();
        }
        boolean aligned = true; for (long x : times) aligned &= x % 1_000_000_000L < 50_000_000L;
        check(t.finished() && t.issued() + t.skipped() == 5 && aligned, "timelapse shots stay on the 1 s grid (issued " + t.issued() + ", skipped " + t.skipped() + ")");
        TimelapseScheduler c = new TimelapseScheduler(1000, 5); c.start(0); c.cancel();
        check(!c.poll(5_000_000_000L) && c.finished(), "timelapse cancel stops scheduling");
        check(Math.abs(TimelapseScheduler.videoSeconds(120, 24) - 5.0) < 1e-9, "120 frames @24fps = 5 s");

        double npf = NightSkyPlan.maxExposureSeconds(1.8, 1.0, 5.6);
        check(npf > 8 && npf < 20, "NPF exposure plausible for phone main camera (" + npf + " s)");
        check(NightSkyPlan.clampExposure(30, npf, 10) == Math.min(npf, 10), "exposure clamped by NPF and sensor limit");
        check(NightSkyPlan.framesFor(1800, 15) == 120 && Math.abs(NightSkyPlan.stackSnrGain(100) - 10) < 1e-9, "stack count and SNR gain");
        check(NightSkyPlan.trailPixels(15, 4000) < 6, "15 s trail under ~6 px at 4000 px focal");

        int n = 400; double[][] ypr = new double[n][3]; Random r = new Random(2);
        for (int i = 0; i < n; i++) { ypr[i][0] = i * 0.002; ypr[i][1] = 0.0005 * i; ypr[i][2] = (r.nextDouble() - 0.5) * 0.03; }
        List<Integer> naive = new ArrayList<>(); for (int i = 0; i < n; i += 8) naive.add(i);
        List<Integer> sel = HyperlapseSelector.select(ypr, 8, 4);
        check(sel.get(0) == 0 && sel.size() >= 45 && HyperlapseSelector.jitter(ypr, sel) < HyperlapseSelector.jitter(ypr, naive),
                "hyperlapse selection is smoother than fixed stride (" + HyperlapseSelector.jitter(ypr, sel) + " < " + HyperlapseSelector.jitter(ypr, naive) + ")");
        boolean mono = true; for (int i = 1; i < sel.size(); i++) mono &= sel.get(i) > sel.get(i - 1);
        check(mono, "selected frames strictly increasing");

        int[][] ranges = {{30, 120}, {120, 120}, {240, 240}};
        check(Arrays.equals(SlowMoPlan.pick(ranges, 240), new int[]{240, 240}) && Arrays.equals(SlowMoPlan.pick(ranges, 200), new int[]{120, 120}), "slow-mo picks best fixed range <= wanted");
        check(SlowMoPlan.pick(new int[][]{{30, 60}}, 240) == null && !SlowMoPlan.supported(new int[0][]), "slow-mo hidden without a high-speed range");
        check(SlowMoPlan.slowdown(240, 30) == 8.0, "240 fps played at 30 = 8x");

        ScreenOffPolicy p = new ScreenOffPolicy(15, 500_000_000L, 20_000_000L);
        check(p.check(80, false, 0, 5_000_000_000L) == ScreenOffPolicy.Stop.NONE && p.running(), "screen-off runs when healthy");
        check(p.check(14, false, 0, 5_000_000_000L) == ScreenOffPolicy.Stop.LOW_BATTERY, "stops on low battery");
        check(p.check(80, true, 0, 5_000_000_000L) == ScreenOffPolicy.Stop.LOW_BATTERY, "stop is latched");
        ScreenOffPolicy q = new ScreenOffPolicy(15, 500_000_000L, 20_000_000L);
        check(q.check(14, true, 0, 5_000_000_000L) == ScreenOffPolicy.Stop.NONE, "charging ignores battery floor");
        check(q.check(90, true, 4, 5_000_000_000L) == ScreenOffPolicy.Stop.THERMAL, "stops on severe thermal");
        ScreenOffPolicy s = new ScreenOffPolicy(15, 500_000_000L, 20_000_000L);
        check(s.check(90, true, 0, 510_000_000L) == ScreenOffPolicy.Stop.STORAGE_FULL, "stops before storage floor");

        SavedModes m = new SavedModes("TIMELAPSE").put("interval_ms", "5000").put("shots", "120").put("future_key", "x");
        SavedModes back = SavedModes.parse(m.serialize());
        check(back != null && back.mode.equals("TIMELAPSE") && back.params.equals(m.params), "saved mode round-trips incl. unknown keys");
        check(SavedModes.parse("v2;X") == null && SavedModes.parse("v1;X;bad") == null && SavedModes.parse(null) == null && SavedModes.parse("") == null, "malformed/unknown-version presets rejected");

        List<ModeCatalog.Tile> all = ModeCatalog.tiles(true, true, true), min = ModeCatalog.tiles(false, false, false);
        check(all.size() == 6 && min.size() == 2, "catalog gates tiles by capability (" + all.size() + "/" + min.size() + ")");
        System.out.println(failed == 0 ? "ALL PASSED" : failed + " FAILED");
        System.exit(failed == 0 ? 0 : 1);
    }
}
