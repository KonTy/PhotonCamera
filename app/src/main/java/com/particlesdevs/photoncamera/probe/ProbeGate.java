package com.particlesdevs.photoncamera.probe;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.preference.PreferenceManager;
import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;

import java.util.List;
import java.util.Map;

/**
 * Maps a video combination to its Quick-suite capability and says whether the stored probe
 * result for this phone, ROM and app build rules it out. Pickers keep the option selectable and
 * route it through the confirm dialog; nothing is greyed out.
 */
public final class ProbeGate {
    public static final String PREF_KEY = "probe_results_v1";

    private ProbeGate() { }

    /** Capability id of a video combination, or null when no probe covers it. */
    public static String capabilityId(String resolution, int fps, String codec, boolean hdr) {
        for (VideoProfile.Probe probe : VideoProfile.current().probes()) {
            if (fps == probe.fps() && hdr == probe.hdr() && probe.codec().equals(codec)
                    && (probe.highSpeed() || probe.size().equals(resolution))) return probe.id();
        }
        return null;
    }

    public static boolean blocked(Map<String, ProbeSuite.Result> results, List<String> disabled, String id) {
        if (id == null) return false;
        if (disabled != null && disabled.contains(id)) return true;
        ProbeSuite.Result r = results == null ? null : results.get(id);
        return r != null && (r.state == ProbeSuite.State.FAILED || r.state == ProbeSuite.State.UNSTABLE);
    }

    public static ProbeSuite.Store store(Context c) {
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(c.getApplicationContext());
        return new ProbeSuite.Store(new ProbeSuite.Store.Backing() {
            public String read() { return sp.getString(PREF_KEY, null); }
            public void write(String v) { sp.edit().putString(PREF_KEY, v).apply(); }
        });
    }

    private record Snapshot(String raw, Map<String, ProbeSuite.Result> results, List<String> disabled) {}
    private static volatile Snapshot cached;

    /** Re-read only the preference string on picker refresh. Never re-query CameraManager per candidate. */
    public static boolean blockedNow(Context c, String resolution, int fps, String codec, boolean hdr) {
        String id = capabilityId(resolution, fps, codec, hdr);
        if (id == null) return false;
        String raw = PreferenceManager.getDefaultSharedPreferences(c.getApplicationContext()).getString(PREF_KEY, null);
        if (raw == null) return false;
        Snapshot snapshot = cached;
        if (snapshot == null || !raw.equals(snapshot.raw)) {
            String fp = DeviceProbes.fingerprint(c);
            ProbeSuite.Store s = new ProbeSuite.Store(new ProbeSuite.Store.Backing() {
                public String read() { return raw; }
                public void write(String value) { throw new UnsupportedOperationException(); }
            });
            cached = snapshot = new Snapshot(raw, s.load(fp), s.loadDisabled(fp));
        }
        return blocked(snapshot.results, snapshot.disabled, id);
    }
}
