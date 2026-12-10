package com.particlesdevs.photoncamera.ui.settings;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.Lifecycle;
import androidx.preference.PreferenceManager;

import com.particlesdevs.photoncamera.probe.DeviceProbes;
import com.particlesdevs.photoncamera.probe.ProbeSuite;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Extended-settings entry that runs the Quick capability suite and shows persisted evidence. */
public final class CapabilityProbeDialog {
    private static final String KEY = "probe_results_v1";
    private static volatile ProbeSuite running;

    private CapabilityProbeDialog() { }

    private static ProbeSuite.Store store(Context c) {
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(c.getApplicationContext());
        return new ProbeSuite.Store(new ProbeSuite.Store.Backing() {
            public String read() { return sp.getString(KEY, null); }
            public void write(String v) { sp.edit().putString(KEY, v).apply(); }
        });
    }

    public static void show(Activity a) {
        String fp = DeviceProbes.fingerprint(a);
        ProbeSuite.Store store = store(a);
        Map<String, ProbeSuite.Result> stored = store.load(fp);
        List<String> disabled = store.loadDisabled(fp);
        StringBuilder sb = new StringBuilder();
        if (stored.isEmpty()) sb.append("No results for this phone, ROM and app build yet.\n");
        for (ProbeSuite.Result r : stored.values()) {
            sb.append(r.id).append(": ").append(r.state);
            if (disabled.contains(r.id)) sb.append(" (disabled)");
            if (!r.phase.isEmpty()) sb.append(" at ").append(r.phase);
            if (!r.detail.isEmpty()) sb.append(" - ").append(r.detail);
            sb.append('\n');
        }
        new AlertDialog.Builder(a).setTitle("Device capability test").setMessage(sb.toString())
                .setPositiveButton("Run Quick suite", (d, w) -> run(a, fp, store, stored, disabled))
                .setNegativeButton("Close", null).show();
    }

    private static void run(Activity a, String fp, ProbeSuite.Store store,
                            Map<String, ProbeSuite.Result> prior, List<String> disabled) {
        List<ProbeSuite.Probe> probes = DeviceProbes.quick(a);
        ProbeSuite suite = new ProbeSuite(DeviceProbes.preflight(a,
                () -> a.isFinishing() ? false : ((androidx.fragment.app.FragmentActivity) a).getLifecycle()
                        .getCurrentState().isAtLeast(Lifecycle.State.RESUMED)), System::currentTimeMillis);
        running = suite;
        AlertDialog progress = new AlertDialog.Builder(a).setTitle("Quick suite").setMessage("Starting")
                .setCancelable(false)
                .setNegativeButton("Cancel", (d, w) -> suite.cancel()).show();
        long t0 = System.currentTimeMillis();
        new Thread(() -> {
            Map<String, ProbeSuite.Result> got = suite.run(probes, new ProbeSuite.Listener() {
                public void onStart(int i, int n, ProbeSuite.Probe p) {
                    a.runOnUiThread(() -> progress.setMessage((i + 1) + "/" + n + "  " + p.label()));
                }
                public void onResult(int i, int n, ProbeSuite.Result r) {
                    android.util.Log.i("CapabilityProbe", r.id + " " + r.state + " " + r.phase + " "
                            + r.detail + " " + r.durationMs + "ms");
                }
            });
            running = null;
            Map<String, ProbeSuite.Result> merged = new LinkedHashMap<>(prior);
            merged.putAll(got);
            store.save(fp, merged, disabled);
            long secs = (System.currentTimeMillis() - t0 + 500) / 1000;
            a.runOnUiThread(() -> {
                progress.dismiss();
                if (a.isFinishing()) return;
                List<String> failed = new ArrayList<>();
                for (ProbeSuite.Result r : got.values())
                    if (r.state == ProbeSuite.State.FAILED) failed.add(r.id);
                if (failed.isEmpty()) {
                    new AlertDialog.Builder(a).setTitle("Quick suite done in " + secs + " s")
                            .setMessage(summary(got)).setPositiveButton("OK", null).show();
                    return;
                }
                new AlertDialog.Builder(a).setTitle("Failed: " + String.join(", ", failed))
                        .setMessage(summary(got))
                        .setPositiveButton("Retry", (d, w) -> run(a, fp, store, merged, disabled))
                        .setNeutralButton("Disable mode", (d, w) -> {
                            List<String> off = new ArrayList<>(disabled);
                            for (String id : failed) if (!off.contains(id)) off.add(id);
                            store.save(fp, merged, off);
                        })
                        .setNegativeButton("Keep unstable", (d, w) -> {
                            Map<String, ProbeSuite.Result> m2 = new LinkedHashMap<>(merged);
                            for (String id : failed) {
                                ProbeSuite.Result r = m2.get(id);
                                m2.put(id, new ProbeSuite.Result(id, ProbeSuite.State.UNSTABLE, r.phase,
                                        r.detail, r.timestampMs, r.durationMs));
                            }
                            store.save(fp, m2, disabled);
                        }).show();
            });
        }, "probe-run").start();
    }

    private static String summary(Map<String, ProbeSuite.Result> m) {
        StringBuilder sb = new StringBuilder();
        for (ProbeSuite.Result r : m.values()) {
            sb.append(r.id).append(": ").append(r.state);
            if (!r.phase.isEmpty()) sb.append(" at ").append(r.phase);
            if (!r.detail.isEmpty()) sb.append(" - ").append(r.detail);
            sb.append(" (").append(r.durationMs).append(" ms)\n");
        }
        return sb.toString();
    }
}
