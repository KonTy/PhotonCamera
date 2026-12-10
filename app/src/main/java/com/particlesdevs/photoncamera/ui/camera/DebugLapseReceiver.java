package com.particlesdevs.photoncamera.ui.camera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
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
            DebugLapseCommand cmd = DebugLapseCommand.parse(key -> {
                Object v = b.get(key);
                return v == null ? null : v.toString();
            });
            apply(dir, cmd);
        } catch (RuntimeException | IOException error) {
            Log.e(TAG, "rejected: " + error);
        }
    }

    private static void apply(File dir, DebugLapseCommand cmd) throws IOException {
        if (cmd.finishLater != null) PreferenceKeys.setLapseFinishLater(cmd.finishLater);
        if (cmd.processWhileRecording != null)
            PreferenceKeys.setLapseProcessWhileRecording(cmd.processWhileRecording);
        if (cmd.timelapseInService != null)
            PreferenceKeys.setTimelapseEncodeInService(cmd.timelapseInService);
        if (cmd.speed != null) PreferenceKeys.setHyperlapseSpeed(cmd.speed);
        if (cmd.segSeconds != null) {
            Files.write(new File(dir, DebugLapseCommand.GATE_FILE).toPath(),
                    Integer.toString(cmd.segSeconds).getBytes());
        }
        CameraActivity host = CameraActivity.debugHost();
        if (cmd.mode != null) {
            CameraUIViewImpl ui = host == null ? null : host.debugUi();
            boolean ok = ui != null && ui.selectCaptureMode(cmd.mode == DebugLapseCommand.Mode.HYPERLAPSE
                    ? CaptureModeIds.HYPERLAPSE : CaptureModeIds.TIMELAPSE);
            Log.i(TAG, "mode " + cmd.mode + " selected=" + ok);
        }
        CaptureController cc = PhotonCamera.getCaptureController();
        if (cmd.cmd == DebugLapseCommand.Cmd.START || cmd.cmd == DebugLapseCommand.Cmd.STOP) {
            boolean recording = cc != null && (cc.mIsRecordingVideo
                    || cc.getTimelapseCaptureState().active());
            boolean want = cmd.cmd == DebugLapseCommand.Cmd.START;
            View shutter = host == null ? null : host.findViewById(R.id.shutter_button);
            if (shutter != null && recording != want) shutter.post(shutter::performClick);
            Log.i(TAG, "cmd " + cmd.cmd + " clicked=" + (shutter != null && recording != want));
        }
        Log.i(TAG, "state hyperlapse=" + PreferenceKeys.isHyperlapse()
                + " timelapse=" + PreferenceKeys.isTimelapseMovie()
                + " speed=" + safeSpeed()
                + " pwr=" + PreferenceKeys.isLapseProcessWhileRecording()
                + " tlService=" + PreferenceKeys.isTimelapseEncodeInService()
                + " finishLater=" + PreferenceKeys.isLapseFinishLater()
                + " seg=" + segFile(dir)
                + " recording=" + (cc != null && cc.mIsRecordingVideo)
                + " timelapseActive=" + (cc != null && cc.getTimelapseCaptureState().active()));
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
