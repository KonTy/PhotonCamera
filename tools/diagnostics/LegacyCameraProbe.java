package com.particlesdevs.photoncamera.diagnostics;

import android.hardware.Camera;
import android.media.CamcorderProfile;
import android.os.Process;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

@SuppressWarnings("deprecation")
public final class LegacyCameraProbe {
    public static void main(String[] args) throws Exception {
        if (args.length != 0 || Process.myUid() != 2000) {
            throw new IllegalArgumentException(
                    "Run LegacyCameraProbe without arguments as the actual Android Shell UID");
        }
        inspectRear();
    }

    public static JSONObject inspectRear() throws Exception {
        return inspectRear(false);
    }

    public static JSONObject request720p240() throws Exception {
        return inspectRear(true);
    }

    private static JSONObject inspectRear(boolean force240) throws Exception {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(15_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            System.err.println("Legacy camera inspection exceeded15seconds; terminating only this probe");
            Runtime.getRuntime().halt(124);
        }, "legacy-camera-inspection-watchdog");
        watchdog.setDaemon(true);
        if (Process.myUid() == 2000) watchdog.start();
        JSONObject result = new JSONObject()
                .put("callerUid", Process.myUid())
                .put("settingsChanged", false)
                .put("previewStarted", false)
                .put("framesCaptured", 0)
                .put("highFrameRateQualified", false);
        Camera camera = null;
        try {
            int rearId = -1;
            for (int id = 0; id < Camera.getNumberOfCameras(); id++) {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(id, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) {
                    rearId = id;
                    break;
                }
            }
            if (rearId < 0) {
                throw new IllegalStateException("No rear Camera1 entry point is exposed");
            }
            result.put("legacyRearId", rearId);
            JSONArray profiles = new JSONArray();
            for (int quality : new int[]{CamcorderProfile.QUALITY_HIGH_SPEED_720P,
                    CamcorderProfile.QUALITY_HIGH_SPEED_1080P,
                    CamcorderProfile.QUALITY_HIGH_SPEED_2160P}) {
                JSONObject entry = new JSONObject().put("quality", quality);
                boolean available = CamcorderProfile.hasProfile(rearId, quality);
                entry.put("available", available);
                if (available) {
                    CamcorderProfile profile = CamcorderProfile.get(rearId, quality);
                    entry.put("width", profile.videoFrameWidth)
                            .put("height", profile.videoFrameHeight)
                            .put("declaredFps", profile.videoFrameRate);
                }
                profiles.put(entry);
            }
            result.put("declaredHighSpeedProfiles", profiles);
            camera = Camera.open(rearId);
            if (camera == null) throw new IllegalStateException("Rear Camera1 open returned null");
            result.put("cameraOpened", true);
            Camera.Parameters parameters = camera.getParameters();
            JSONArray ranges = new JSONArray();
            for (int[] range : parameters.getSupportedPreviewFpsRange()) {
                ranges.put(new JSONArray().put(range[0]).put(range[1]));
            }
            JSONObject timing = new JSONObject();
            for (String item : parameters.flatten().split(";")) {
                int separator = item.indexOf('=');
                if (separator > 0 && item.substring(0, separator).matches(
                        "(?i).*(hfr|high.?speed|slow|fps|frame.?rate|video.*size|recording.hint).*")) {
                    timing.put(item.substring(0, separator), item.substring(separator + 1));
                }
            }
            result.put("previewFpsRangesUnits", "fps_x1000")
                    .put("previewFpsRanges", ranges)
                    .put("supportedVideoSizes", sizes(parameters.getSupportedVideoSizes()))
                    .put("returnedTimingParameters", timing)
                    .put("status", "REAR_CAMERA1_PARAMETERS_READ_NOT_RECORDING_QUALIFICATION");
            if (force240) {
                JSONObject control = requestPreviewParameters(camera, parameters, 30, true, true);
                result.put("ordinary720p30PreviewParameters", control);
                if (!"PUBLIC_PARAMETERS_ACCEPTED_CAPTURE_UNQUALIFIED".equals(
                        control.getString("status"))
                        || control.getJSONArray("readbackFpsRange").getInt(0) != 30_000
                        || control.getJSONArray("readbackFpsRange").getInt(1) != 30_000
                        || control.getInt("readbackFrameRate") != 30
                        || control.getInt("readbackWidth") != 1280
                        || control.getInt("readbackHeight") != 720) {
                    throw new IllegalStateException(
                            "Ordinary720p30 public control failed; no240fps conclusion is valid");
                }
                result.put("forced720p240PreviewParameters",
                        requestPreviewParameters(camera, parameters, 240, true, false));
                result.put("forced720p240ScalarParameters",
                        requestPreviewParameters(camera, parameters, 240, false, true));
                result.put("forced720p240CombinedParameters",
                        requestPreviewParameters(camera, parameters, 240, true, true));
            }
        } catch (Exception failure) {
            result.put("status", "LEGACY_INSPECTION_FAILED")
                    .put("failureClass", failure.getClass().getName())
                    .put("failure", String.valueOf(failure.getMessage()));
            failure.printStackTrace(System.err);
            throw failure;
        } finally {
            try {
                if (camera != null) {
                    camera.release();
                    result.put("cameraReleased", true);
                }
                System.out.println(result.toString(2));
            } finally {
                watchdog.interrupt();
            }
        }
        return result;
    }

    private static JSONObject requestPreviewParameters(Camera camera, Camera.Parameters original,
            int fps, boolean range, boolean scalar) throws Exception {
        JSONObject result = new JSONObject().put("width", 1280).put("height", 720)
                .put("fps", fps).put("standardApiOnly", true)
                .put("setsFpsRange", range).put("setsScalarFrameRate", scalar);
        Camera.Parameters wanted = camera.getParameters();
        wanted.setPreviewSize(1280, 720);
        if (range) wanted.setPreviewFpsRange(fps * 1000, fps * 1000);
        if (scalar) wanted.setPreviewFrameRate(fps);
        wanted.setRecordingHint(true);
        try {
            boolean accepted = false;
            try {
                camera.setParameters(wanted);
                accepted = true;
            } catch (RuntimeException rejected) {
                result.put("status", "PUBLIC_PARAMETER_REQUEST_REJECTED")
                        .put("failureClass", rejected.getClass().getName())
                        .put("failure", String.valueOf(rejected.getMessage()));
                rejected.printStackTrace(System.err);
            }
            if (accepted) {
                int[] actual = new int[2];
                Camera.Parameters readback = camera.getParameters();
                readback.getPreviewFpsRange(actual);
                result.put("status", "PUBLIC_PARAMETERS_ACCEPTED_CAPTURE_UNQUALIFIED")
                        .put("readbackFpsRange", new JSONArray().put(actual[0]).put(actual[1]))
                        .put("readbackFrameRate", readback.getPreviewFrameRate())
                        .put("readbackWidth", readback.getPreviewSize().width)
                        .put("readbackHeight", readback.getPreviewSize().height);
            }
        } finally {
            camera.setParameters(original);
            Camera.Parameters restored = camera.getParameters();
            int[] beforeFps = new int[2];
            int[] afterFps = new int[2];
            original.getPreviewFpsRange(beforeFps);
            restored.getPreviewFpsRange(afterFps);
            if (beforeFps[0] != afterFps[0] || beforeFps[1] != afterFps[1]
                    || original.getPreviewFrameRate() != restored.getPreviewFrameRate()
                    || original.getPreviewSize().width != restored.getPreviewSize().width
                    || original.getPreviewSize().height != restored.getPreviewSize().height
                    || !String.valueOf(original.get("recording-hint")).equals(
                            String.valueOf(restored.get("recording-hint")))) {
                throw new IllegalStateException("Original public camera parameters not restored");
            }
            result.put("originalParametersRestored", true);
        }
        return result;
    }

    private static Object sizes(List<Camera.Size> sizes) throws Exception {
        if (sizes == null) return JSONObject.NULL;
        JSONArray result = new JSONArray();
        for (Camera.Size size : sizes) {
            result.put(new JSONObject().put("width", size.width).put("height", size.height));
        }
        return result;
    }
}
