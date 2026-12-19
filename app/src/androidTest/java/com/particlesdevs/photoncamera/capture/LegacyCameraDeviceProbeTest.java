package com.particlesdevs.photoncamera.capture;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Process;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.diagnostics.LegacyCameraProbe;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
public class LegacyCameraDeviceProbeTest {
    @Test(timeout = 30_000)
    public void inspectRearWithoutPreviewOrRecording() throws Exception {
        admit();
        publish(LegacyCameraProbe.inspectRear());
    }

    @Test(timeout = 30_000)
    public void request720p240UsingPublicParameters() throws Exception {
        admit();
        assumeTrue("Requires explicit bounded public-parameter forcing admission",
                "true".equals(InstrumentationRegistry.getArguments().getString(
                        "cameraLegacyForce240Authorized")));
        JSONObject result = LegacyCameraProbe.request720p240();
        assertTrue(result.getJSONObject("ordinary720p30PreviewParameters")
                .getBoolean("originalParametersRestored"));
        for (String key : new String[]{"forced720p240PreviewParameters",
                "forced720p240ScalarParameters", "forced720p240CombinedParameters"}) {
            JSONObject request = result.getJSONObject(key);
            assertTrue(request.getBoolean("originalParametersRestored"));
            assertTrue(request.getString("status").equals("PUBLIC_PARAMETER_REQUEST_REJECTED")
                    || request.getString("status").equals(
                            "PUBLIC_PARAMETERS_ACCEPTED_CAPTURE_UNQUALIFIED"));
        }
        publish(result);
    }

    private void admit() {
        assumeTrue("Requires explicit idle-writer and verified-data device-probe admission",
                "true".equals(InstrumentationRegistry.getArguments().getString(
                        "cameraLegacyProbeAuthorized")));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("com.particlesdevs.photoncamera", context.getPackageName());
        assertEquals(context.getApplicationInfo().uid, Process.myUid());
        assertEquals(PackageManager.PERMISSION_GRANTED,
                context.checkSelfPermission(Manifest.permission.CAMERA));
        assertNotNull(context.getApplicationContext());
        assertNull("An existing canonical controller must not compete with this probe",
                PhotonCamera.getCaptureController());
    }

    private void publish(JSONObject result) throws Exception {
        assertEquals("REAR_CAMERA1_PARAMETERS_READ_NOT_RECORDING_QUALIFICATION",
                result.getString("status"));
        assertTrue(result.getBoolean("cameraReleased"));
        assertEquals(0, result.getInt("framesCaptured"));
        assertFalse(result.getBoolean("highFrameRateQualified"));
        Bundle status = new Bundle();
        status.putString("legacyRearCapabilities", result.toString());
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
    }
}
