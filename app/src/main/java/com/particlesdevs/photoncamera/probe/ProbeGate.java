package com.particlesdevs.photoncamera.probe;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.preference.PreferenceManager;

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
        int w = 0;
        if (resolution != null) {
            int x = resolution.indexOf('x');
            try { w = Integer.parseInt(x > 0 ? resolution.substring(0, x) : resolution); }
            catch (NumberFormatException ignored) { }
        }
        boolean apv = "apv".equals(codec);
        if (w >= 7680) return apv ? "apv-8k30" : fps > 30 ? "video-8k60" : "video-8k30";
        if (fps >= 240) return "hfr-240";
        if (fps >= 120) return "hfr-120";
        if (hdr) return "hdr-hlg";
        if (w >= 3840) return apv ? "apv-4k30" : fps == 60 ? "video-4k60" : null;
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

    /** True when the stored probe results for this exact device build rule the combination out. */
    public static boolean blockedNow(Context c, String resolution, int fps, String codec, boolean hdr) {
        String id = capabilityId(resolution, fps, codec, hdr);
        if (id == null) return false;
        String fp = DeviceProbes.fingerprint(c);
        ProbeSuite.Store s = store(c);
        return blocked(s.load(fp), s.loadDisabled(fp), id);
    }
}
