package com.particlesdevs.photoncamera.ui.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * Debug-only phone-test control. Protected by the DUMP permission (held by adb shell, not by apps) and
 * ignored unless the lapse_segment_seconds override file exists. Everything goes through the same
 * preference setters and mode/shutter paths as the UI. Results are logged under {@link #TAG}.
 */
public final class DebugLapseReceiver extends BroadcastReceiver {
    static final String TAG = "PhotonLapseDebug";
    private static final DebugSession SESSION = new DebugSession();
    private static final DebugFocusOverride FOCUS = SESSION.focus;
    private static final DebugSessionOverrides OVERRIDES = SESSION.overrides;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !DebugLapseCommand.ACTION.equals(intent.getAction())) return;
        File dir = context.getExternalFilesDir(null);
        if (!DebugLapseCommand.gateOpen(dir)) {
            Log.w(TAG, "ignored: override file absent");
            return;
        }
        final Bundle b = intent.getExtras() == null ? new Bundle() : intent.getExtras();
        try {
            DebugLapseCommand.Extras extras = key -> {
                Object v = b.get(key);
                return v == null ? null : v.toString();
            };
            DebugLapseCommand.PanoRun pano = DebugLapseCommand.parsePano(extras);
            if (pano != null) {
                com.particlesdevs.photoncamera.capture.PanoramaDebugRun.start(
                        PhotonCamera.getCaptureController(), context.getApplicationContext(),
                        pano.frames(), pano.width(), pano.height(), pano.cancelAfterMs());
                return;
            }
            apply(dir, DebugLapseCommand.parse(extras));
        } catch (RuntimeException | IOException error) {
            Log.e(TAG, "rejected: " + error);
        }
    }

    private static void apply(File dir, DebugLapseCommand cmd) throws IOException {
        // Priors are captured before the mode switch so its own baseline journal never sees the overrides.
        OVERRIDES.remember("finishLater", PreferenceKeys::isLapseFinishLater, PreferenceKeys::setLapseFinishLater);
        OVERRIDES.remember("pwr", PreferenceKeys::isLapseProcessWhileRecording, PreferenceKeys::setLapseProcessWhileRecording);
        OVERRIDES.remember("tlService", PreferenceKeys::isTimelapseEncodeInService, PreferenceKeys::setTimelapseEncodeInService);
        OVERRIDES.remember("speed", PreferenceKeys::getHyperlapseSpeed, PreferenceKeys::setHyperlapseSpeed);
        OVERRIDES.remember("tlCount", PreferenceKeys::getIntervalCaptureCount, v -> PreferenceKeys.setIntervalCapture(v, null));
        OVERRIDES.remember("tlPeriod", () -> (int) (PreferenceKeys.getIntervalCapturePeriodMillis() / 1000),
                v -> PreferenceKeys.setIntervalCapture(null, v));
        if (cmd.segSeconds != null) {
            Files.write(new File(dir, DebugLapseCommand.GATE_FILE).toPath(),
                    Integer.toString(cmd.segSeconds).getBytes());
        }
        CameraActivity host = CameraActivity.debugHost();
        CaptureController cc = PhotonCamera.getCaptureController();
        if (cmd.mode == DebugLapseCommand.Mode.NIGHTSKY) {
            ManualParamModel model = cc == null || cc.getManualModeConsole() == null
                    ? null : cc.getManualModeConsole().getManualParamModel();
            if (model != null) FOCUS.begin(model::getCurrentFocusValue, model::setCurrentFocusValue);
            else Log.e(TAG, "nightsky focus override unavailable");
        }
        if (cmd.mode != null) {
            CameraUIViewImpl ui = host == null ? null : host.debugUi();
            boolean ok = ui != null && ui.selectCaptureMode(switch (cmd.mode) {
                case HYPERLAPSE -> CaptureModeIds.HYPERLAPSE;
                case NIGHTSKY -> CaptureModeIds.NIGHT_TIMELAPSE;
                default -> CaptureModeIds.TIMELAPSE;
            });
            Log.i(TAG, "mode " + cmd.mode + " selected=" + ok);
            if (!ok) {
                Log.e(TAG, "start rejected: mode switch refused; session overrides released=" + SESSION.release());
                return;
            }
        }
        if (cmd.finishLater != null) PreferenceKeys.setLapseFinishLater(cmd.finishLater);
        if (cmd.processWhileRecording != null)
            PreferenceKeys.setLapseProcessWhileRecording(cmd.processWhileRecording);
        if (cmd.timelapseInService != null)
            PreferenceKeys.setTimelapseEncodeInService(cmd.timelapseInService);
        if (cmd.speed != null) PreferenceKeys.setHyperlapseSpeed(cmd.speed);
        PreferenceKeys.setIntervalCapture(cmd.tlCount, cmd.tlPeriod);
        if (cmd.cmd == DebugLapseCommand.Cmd.START) {
            startWhenReady(host, cc, cmd.mode);
        } else if (cmd.cmd == DebugLapseCommand.Cmd.STOP) {
            boolean recording = cc != null && !"none".equals(cc.activeRecordPath());
            View shutter = host == null ? null : host.findViewById(R.id.shutter_button);
            if (recording) Log.i(TAG, "stop clip=" + cc.activeRecordOutputName());
            if (shutter != null && recording) shutter.post(shutter::performClick);
            Log.i(TAG, "cmd STOP clicked=" + (shutter != null && recording));
            if (FOCUS.restore()) Log.i(TAG, "nightsky focus restored");
            Log.i(TAG, "session overrides restored=" + OVERRIDES.restoreAll());
        }
        Log.i(TAG, "state hyperlapse=" + PreferenceKeys.isHyperlapse()
                + " timelapse=" + PreferenceKeys.isTimelapseMovie()
                + " speed=" + safeSpeed()
                + " tlCount=" + PreferenceKeys.getIntervalCaptureCount()
                + " tlPeriod=" + PreferenceKeys.getIntervalCapturePeriodMillis() / 1000
                + " pwr=" + PreferenceKeys.isLapseProcessWhileRecording()
                + " tlService=" + PreferenceKeys.isTimelapseEncodeInService()
                + " finishLater=" + PreferenceKeys.isLapseFinishLater()
                + " seg=" + segFile(dir)
                + " recording=" + (cc != null && cc.mIsRecordingVideo)
                + " recordPath=" + (cc == null ? "none" : cc.activeRecordPath())
                + " timelapseActive=" + (cc != null && cc.getTimelapseCaptureState().active()));
    }

    private static final long START_WAIT_MS = 20_000L;

    /** Waits for the settled preview session after a mode commit, clicks the shutter, then verifies the record path. */
    private static void startWhenReady(CameraActivity host, CaptureController cc, DebugLapseCommand.Mode mode) {
        View shutter = host == null ? null : host.findViewById(R.id.shutter_button);
        if (shutter == null || cc == null) {
            Log.e(TAG, "start rejected: camera not available; session overrides released=" + SESSION.release());
            return;
        }
        String rejection = DebugLapseCommand.startRejection(mode,
                PreferenceKeys.isHyperlapse(), PreferenceKeys.isTimelapseMovie());
        if (rejection != null) {
            Log.e(TAG, "start rejected: " + rejection + "; session overrides released=" + SESSION.release());
            return;
        }
        final long deadline = SystemClock.uptimeMillis() + START_WAIT_MS;
        shutter.post(new Runnable() {
            int stable;
            boolean clicked;
            long verifyDeadline;
            @Override public void run() {
                if (!clicked) {
                    stable = cc.isVideoStartReady() && !cc.isLivePreviewChangePending() ? stable + 1 : 0;
                    if (stable >= 3) {
                        clicked = true;
                        verifyDeadline = SystemClock.uptimeMillis() + 8_000L;
                        if (FOCUS.reapply()) Log.i(TAG, "nightsky focus re-applied before start");
                        shutter.performClick();
                    } else if (SystemClock.uptimeMillis() < deadline) {
                        shutter.postDelayed(this, 150);
                    } else {
                        Log.e(TAG, "start rejected: camera never became ready; session overrides released=" + SESSION.release());
                        return;
                    }
                    if (!clicked) return;
                }
                String path = cc.activeRecordPath();
                if (!"none".equals(path)) {
                    String mismatch = DebugLapseCommand.pathMismatch(mode, path);
                    Log.i(TAG, "start recordPath=" + path + " clip=" + cc.activeRecordOutputName());
                    if (mismatch != null) {
                        Log.e(TAG, "start mismatch, stopping: " + mismatch);
                        shutter.performClick();
                    }
                } else if (SystemClock.uptimeMillis() < verifyDeadline) {
                    shutter.postDelayed(this, 150);
                } else {
                    Log.e(TAG, "start rejected: recording did not begin"
                            + (mode == DebugLapseCommand.Mode.NIGHTSKY ? " (interval start may have been refused: see CaptureController 'Interval capture could not start')" : "")
                            + "; session overrides released=" + SESSION.release());
                }
            }
        });
    }

    private static String safeSpeed() {
        try {
            return Integer.toString(PreferenceKeys.getHyperlapseSpeed());
        } catch (RuntimeException e) {
            return "invalid";
        }
    }

    private static String segFile(File dir) {
        try {
            return new String(Files.readAllBytes(new File(dir, DebugLapseCommand.GATE_FILE).toPath())).trim();
        } catch (IOException e) {
            return "none";
        }
    }
}
