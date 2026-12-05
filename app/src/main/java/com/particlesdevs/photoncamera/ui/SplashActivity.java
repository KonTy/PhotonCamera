package com.particlesdevs.photoncamera.ui;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.particlesdevs.photoncamera.ui.camera.CameraActivity;
import com.particlesdevs.photoncamera.ui.camera.ExternalCaptureActivity;
import com.particlesdevs.photoncamera.util.SecureCameraHelper;

@SuppressLint("CustomSplashScreen")
public class SplashActivity extends AppCompatActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Must be able to show over the keyguard for STILL_IMAGE_CAMERA_SECURE launches.
        SecureCameraHelper.applyLockscreenFlags(this);
        // Ensure splash screen starts in portrait mode
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        forwardToCamera(getIntent());
        finish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        forwardToCamera(intent);
        finish();
    }

    public static boolean isPlainLauncherIntent(Intent intent) {
        return intent != null
                && Intent.ACTION_MAIN.equals(intent.getAction())
                && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
                && intent.getData() == null
                && intent.getType() == null
                && intent.getClipData() == null
                && (intent.getExtras() == null || intent.getExtras().isEmpty())
                && (intent.getFlags() & (Intent.FLAG_ACTIVITY_FORWARD_RESULT
                | Intent.FLAG_ACTIVITY_NEW_DOCUMENT | Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) == 0;
    }

    private void forwardToCamera(Intent source) {
        Intent next = source == null ? new Intent() : new Intent(source);
        boolean forResult = getCallingActivity() != null;
        next.setClass(this, forResult ? ExternalCaptureActivity.class : CameraActivity.class);
        next.setFlags(next.getFlags()
                & (Intent.FLAG_ACTIVITY_FORWARD_RESULT
                | Intent.FLAG_ACTIVITY_PREVIOUS_IS_TOP
                | Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
        if (getCallingActivity() != null) {
            next.addFlags(Intent.FLAG_ACTIVITY_FORWARD_RESULT);
        } else {
            // CameraActivity is singleTask: bring the one existing camera forward.
            next.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        }
        startActivity(next);
    }
}
