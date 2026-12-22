package com.particlesdevs.photoncamera.ui.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.particlesdevs.photoncamera.probe.DeviceProbes;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard;
import com.particlesdevs.photoncamera.probe.ProbeSuite;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Debug-only: runs one Quick-suite probe (extra probe=lens1|lens6|hfr120|hfr240|...) and logs the result
 * under {@link #TAG}. Needs the DUMP permission (adb shell) and the debug override file; stores nothing.
 */
public final class DebugProbeReceiver extends BroadcastReceiver {
    static final String TAG = "PhotonProbeDebug";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !DebugProbeCommand.ACTION.equals(intent.getAction())) return;
        if (!DebugProbeCommand.gateOpen(context.getExternalFilesDir(null))) {
            Log.w(TAG, "ignored: override file absent");
            return;
        }
        String query = intent.getStringExtra("rateQuery");
        if (query != null && android.os.Build.VERSION.SDK_INT >= 35) {
            Context app = context.getApplicationContext();
            PendingResult result = goAsync();
            new Thread(() -> {
                try {
                    result.setResultData(RateQuery.inspect(app, query));
                } catch (Exception e) {
                    result.setResultData("query failed: " + e);
                } finally {
                    result.finish();
                }
            }, "video-rate-query").start();
            return;
        }
        String trial = intent.getStringExtra("trial");
        if (trial != null) {
            CameraActivity host = CameraActivity.debugHost();
            try {
                if (host != null && host.hasWindowFocus()
                        && host.getSupportFragmentManager().findFragmentById(com.particlesdevs.photoncamera.R.id.container)
                        instanceof CameraFragment fragment && fragment.isResumed() && fragment.captureController != null
                        && fragment.captureController.armVideoTrial(
                        com.particlesdevs.photoncamera.processing.encoder.VideoTrial.parse(trial))) {
                    setResultData("armed:" + trial);
                }
            } catch (IllegalArgumentException e) { Log.e(TAG, "Rejected trial", e); }
            return;
        }
        String idle = intent.getStringExtra("idle");
        if (idle != null) {
            Log.i(TAG, "idle variant " + idle + " -> "
                    + com.particlesdevs.photoncamera.capture.IdleDebug.set(idle));
            return;
        }
        if ("prefs".equals(intent.getStringExtra("dump"))) {
            Log.i(TAG, "prefs sequence=" + PreferenceKeys.getIntervalCaptureCount()
                    + " intervalSec=" + PreferenceKeys.getIntervalCapturePeriodMillis() / 1000
                    + " fpsMode=" + PreferenceKeys.getFpsMode()
                    + " bitrateAuto=" + PreferenceKeys.isVideoBitrateAuto()
                    + " bitrateMbps=" + PreferenceKeys.getVideoBitrateMbps());
            return;
        }
        String mode = intent.getStringExtra("mode");
        if (mode != null) {
            try {
                String modeId = DebugProbeCommand.modeId(mode);
                CameraActivity host = CameraActivity.debugHost();
                CameraUIViewImpl ui = host == null ? null : host.debugUi();
                long t0 = android.os.SystemClock.uptimeMillis();
                Log.i(TAG, "mode " + mode + " begin");
                boolean ok = ui != null && ui.selectCaptureMode(modeId);
                Log.i(TAG, "mode " + mode + " selected=" + ok + " call_ms="
                        + (android.os.SystemClock.uptimeMillis() - t0));
            } catch (IllegalArgumentException e) {
                Log.e(TAG, "rejected: " + e.getMessage());
            }
            return;
        }
        final String id;
        try {
            id = DebugProbeCommand.probeId(intent.getStringExtra("probe"));
        } catch (IllegalArgumentException e) {
            Log.e(TAG, "rejected: " + e.getMessage());
            return;
        }
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                List<ProbeSuite.Probe> one = new ArrayList<>();
                for (ProbeSuite.Probe p : DeviceProbes.quick(app)) if (p.id().equals(id)) one.add(p);
                if (one.isEmpty()) {
                    Log.e(TAG, "no such probe on this phone: " + id);
                    return;
                }
                Log.i(TAG, "start " + id);
                if (HighSpeedGuard.blocked() && id.startsWith("hfr")) {
                    Log.w(TAG, HighSpeedGuard.REASON);
                    return;
                }
                new ProbeSuite(p -> null, System::currentTimeMillis).run(one, new ProbeSuite.Listener() {
                    @Override public void onStart(int i, int n, ProbeSuite.Probe p) { }
                    @Override public void onResult(int i, int n, ProbeSuite.Result r) {
                        Log.i(TAG, "result " + r.id + " " + r.state + " " + r.phase + " " + r.detail
                                + " (" + r.durationMs + " ms)");
                    }
                });
                Log.i(TAG, "done " + id);
            } catch (RuntimeException e) {
                Log.e(TAG, "failed " + id, e);
            } finally {
                pending.finish();
            }
        }, "debug-probe").start();
    }
}
