package com.particlesdevs.photoncamera.ui.camera;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.provider.Settings;
import com.particlesdevs.photoncamera.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingLease;
import com.particlesdevs.photoncamera.app.base.BaseActivity;
import com.particlesdevs.photoncamera.ui.SplashActivity;
import com.particlesdevs.photoncamera.settings.MigrationManager;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.anggrayudi.storage.contract.RequestStorageAccessContract;
import com.anggrayudi.storage.contract.RequestStorageAccessResult;
import com.anggrayudi.storage.file.StorageType;
import com.particlesdevs.photoncamera.util.FileManager;
import com.particlesdevs.photoncamera.util.SecureCameraHelper;
import com.particlesdevs.photoncamera.util.SimpleStorageHelper;
import com.particlesdevs.photoncamera.util.SystemBarsHelper;
import com.particlesdevs.photoncamera.util.log.FragmentLifeCycleMonitor;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static android.os.Build.VERSION.SDK_INT;


public class CameraActivity extends BaseActivity {
    private final ViewfinderBrightnessController viewfinderBrightness = new ViewfinderBrightnessController(this);

    private static final int CODE_REQUEST_PERMISSIONS = 1;
    private static final int CODE_REQUEST_MEDIA = 2;
    private static final int CODE_REQUEST_AUDIO = 3;
    private static final int EXTERNAL_THUMBNAIL_MAX_DIMENSION = 320;
    private static final String[] PERMISSIONS = {
            // Never list INTERNET here: a ROM may withhold it, and the camera must still open.
            Manifest.permission.CAMERA
    };
    private static final String[] AUDIO_PERMISSIONS = {
            Manifest.permission.RECORD_AUDIO
    };
    /** Legacy storage for Android 10 and below */
    private static final String[] PERMISSIONS2 = {
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE,
    };
    /** Media read for gallery (system camera images) on Android 13+ */
    private static final String[] PERMISSIONS_MEDIA_33 = {
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
    };
    /** Media read for gallery on Android 11-12 */
    private static final String[] PERMISSIONS_MEDIA_30 = {
            Manifest.permission.READ_EXTERNAL_STORAGE,
    };
    private static int requestCount;
    private ActivityResultLauncher<RequestStorageAccessContract.Options> storageAccessLauncher;
    private AlertDialog screenOffRecordingConsent;

    private boolean rationaleShownCamera = false;
    private boolean rationaleShownAudio = false;
    private boolean rationaleShownStorage = false;
    private boolean rationaleShownMedia = false;
    private boolean rationaleShownDcim = false;
    private final AtomicBoolean externalCaptureCompleting = new AtomicBoolean();
    private Path externalCaptureWorkDirectory;

    /**
     * True while running as a lockscreen ("secure camera") session: launched via
     * STILL_IMAGE_CAMERA_SECURE / IMAGE_CAPTURE_SECURE, or while the keyguard is
     * locked. While true the gallery shows no pre-lock content and settings are blocked.
     * Cleared when the device is unlocked (ACTION_USER_PRESENT).
     */
    private boolean secureSession = false;
    private BroadcastReceiver unlockReceiver;
    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) { }
        @Override public void onDisplayRemoved(int displayId) { }
        @Override public void onDisplayChanged(int displayId) {
            if (getWindowManager().getDefaultDisplay().getDisplayId() == displayId) {
                updateCameraDisplay();
            }
        }
    };

    private void updateCameraDisplay() {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (fragment instanceof CameraFragment) {
            ((CameraFragment) fragment).onDisplayRotationChanged();
        }
    }

    @Override public void onConfigurationChanged(@NonNull Configuration configuration) {
        super.onConfigurationChanged(configuration);
        hideSystemUI();
        updateCameraDisplay();
    }

    @Override
    public void dump(String prefix, java.io.FileDescriptor fd, java.io.PrintWriter writer, String[] args) {
        if (args == null || args.length == 0 || !"--video-log-qualification".equals(args[0])) {
            super.dump(prefix, fd, writer, args);
            return;
        }
        // Only the framework's DUMP-gated activity path dispatches this; there is no Intent entry.
        if (!BuildConfig.DEBUG || !"manualPhoto".equals(BuildConfig.BUILD_TYPE)
                || secureSession || args.length != 2) {
            writer.println("UNKNOWN: explicit DEBUG/manualPhoto non-secure qualification dump required");
            return;
        }
        com.particlesdevs.photoncamera.capture.CaptureController controller = PhotonCamera.getCaptureController();
        if (controller == null || !controller.isDiagnosticActivityOwner(this)) {
            writer.println("UNKNOWN: current activity-owned controller absent");
            return;
        }
        controller.dumpLogQualification(writer, args[1]);
    }

    /** Whether this activity is currently in a lockscreen secure-camera session. */
    public boolean isSecureSession() {
        return secureSession;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_ACTIVITY_BEGIN);
        super.onCreate(savedInstanceState);
        Log.d("CameraActivity", "Called onCreate()");
        // Must be visible over the keyguard for lockscreen launches.
        SecureCameraHelper.applyLockscreenFlags(this);
        secureSession = SecureCameraHelper.isSecureSession(this);
        Log.d("CameraActivity", "secureSession=" + secureSession
                + " action=" + (getIntent() != null ? getIntent().getAction() : null));
        // Hide system UI immediately to prevent flickering (like gallery view)
        hideSystemUI();
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        setContentView(R.layout.activity_camera);
        getWindow().getDecorView().postDelayed(() -> {
            if (!isFinishing()) com.particlesdevs.photoncamera.app.LapseRenderService.resumeIfDue(this);
        }, 5000);
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_ACTIVITY_LAYOUT_READY);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        screenOffHost = new java.lang.ref.WeakReference<>(this);

        PreferenceManager.setDefaultValues(this, R.xml.preferences, MigrationManager.readAgain);
        PreferenceKeys.setDefaults(this);
        PhotonCamera.getSettings().loadCache();
        applyExternalCaptureMode();
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_ACTIVITY_SETTINGS_READY);

        storageAccessLauncher = registerForActivityResult(
                new RequestStorageAccessContract(this, StorageType.EXTERNAL, SimpleStorageHelper.DCIM_BASE_PATH),
                result -> {
                    if (result instanceof RequestStorageAccessResult.RootPathPermissionGranted) {
                        Log.d("CameraActivity", "Storage access granted (SimpleStorage)");
                        SimpleStorageHelper.updateFileManagerPaths(CameraActivity.this);
                        tryLoad();
                    } else {
                        Log.e("CameraActivity", "Storage access denied or wrong folder");
                        requestPermission();
                    }
                });

        getSupportFragmentManager().registerFragmentLifecycleCallbacks(new FragmentLifeCycleMonitor(), true);

        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_USER_PRESENT.equals(intent.getAction()) && secureSession) {
                    Log.d("CameraActivity", "Device unlocked, leaving secure session");
                    setSecureSession(false);
                }
            }
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_PRESENT),
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlockReceiver, new IntentFilter(Intent.ACTION_USER_PRESENT));
        }

        if (hasAllPermissions()) {
            tryLoad();
        } else {
            requestPermission();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (SplashActivity.isPlainLauncherIntent(intent)) {
            // A launcher resume must not replace an external capture's intent/result owner.
            if (!secureSession && SecureCameraHelper.isDeviceLocked(this)) {
                setSecureSession(true);
            }
            return;
        }
        setIntent(intent);
        if (isExternalImageCaptureRequest(intent)) {
            cleanupExternalCaptureWork();
            externalCaptureCompleting.set(false);
            applyExternalCaptureMode();
            Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
            if (fragment instanceof CameraFragment) {
                ((CameraFragment) fragment).onExternalImageCaptureRequested();
            }
        }
        boolean nowSecure = SecureCameraHelper.isSecureSession(this);
        if (nowSecure != secureSession) {
            setSecureSession(nowSecure);
        }
    }

    static boolean isExternalImageCaptureRequest(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        return MediaStore.ACTION_IMAGE_CAPTURE.equals(action)
                || SecureCameraHelper.ACTION_IMAGE_CAPTURE_SECURE.equals(action);
    }

    public boolean isExternalImageCaptureRequest() {
        return isExternalImageCaptureRequest(getIntent());
    }

    private void applyExternalCaptureMode() {
        if (isExternalImageCaptureRequest()) {
            PhotonCamera.getSettings().selectedMode = CameraMode.PHOTO;
        }
    }

    public Path beginExternalStillCapture() {
        if (!isExternalImageCaptureRequest()) return null;
        cleanupExternalCaptureWork();
        Path directory = new File(getCacheDir(), "external-capture-" + UUID.randomUUID())
                .toPath();
        try {
            Files.createDirectories(directory);
            synchronized (this) {
                externalCaptureWorkDirectory = directory;
            }
            externalCaptureCompleting.set(false);
            return directory.resolve("capture");
        } catch (IOException error) {
            Log.e("CameraActivity", "External capture workspace unavailable", error);
            onStillImageSaveFailed(null);
            return null;
        }
    }

    void onStillImageSaved(Path savedFilePath) {
        if (isFinishing() || isDestroyed()) {
            cleanupExternalCaptureWork();
            return;
        }
        if (!isExternalImageCaptureRequest(getIntent()) || savedFilePath == null
                || savedFilePath.getFileName() == null) return;
        String name = savedFilePath.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".heic")) return;
        if (!externalCaptureCompleting.compareAndSet(false, true)) return;
        try {
            Intent result = externalCaptureResult(savedFilePath);
            finishExternalCapture(Activity.RESULT_OK, result);
        } catch (IOException | IllegalStateException error) {
            Log.e("CameraActivity", "External capture completion failed", error);
            finishExternalCapture(Activity.RESULT_CANCELED, null);
        }
    }

    void onStillImageSaveFailed(Path savedFilePath) {
        if (!isExternalImageCaptureRequest(getIntent())) return;
        if (savedFilePath != null && savedFilePath.getFileName() != null) {
            String name = savedFilePath.getFileName().toString().toLowerCase(Locale.ROOT);
            if (!name.endsWith(".jpg") && !name.endsWith(".jpeg") && !name.endsWith(".heic")) return;
        }
        if (externalCaptureCompleting.compareAndSet(false, true)) {
            finishExternalCapture(Activity.RESULT_CANCELED, null);
        }
    }

    public void cancelExternalStillCapture() {
        onStillImageSaveFailed(null);
    }

    private Intent externalCaptureResult(Path savedFilePath) throws IOException {
        Intent request = getIntent();
        Uri output = request == null ? null
                : request.getParcelableExtra(MediaStore.EXTRA_OUTPUT);
        Intent result = new Intent();
        if (output != null) {
            copyExternalCapture(savedFilePath, output);
            if (request.getType() != null) result.setDataAndType(output, request.getType());
            else result.setData(output);
            return result;
        }
        Bitmap thumbnail = decodeExternalThumbnail(savedFilePath);
        result.putExtra("data", thumbnail);
        return result;
    }

    private void copyExternalCapture(Path source, Uri destination) throws IOException {
        if (!Files.isRegularFile(source) || Files.size(source) <= 0)
            throw new IOException("Captured JPEG is missing or empty");
        if (Uri.fromFile(source.toFile()).equals(destination)) return;
        try (InputStream input = Files.newInputStream(source);
             OutputStream output = openExternalOutput(destination)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            output.flush();
        }
    }

    private OutputStream openExternalOutput(Uri destination) throws IOException {
        if ("file".equalsIgnoreCase(destination.getScheme())) {
            File file = new File(destination.getPath());
            File parent = file.getParentFile();
            if (parent != null) Files.createDirectories(parent.toPath());
            return Files.newOutputStream(file.toPath());
        }
        OutputStream output = getContentResolver().openOutputStream(destination, "w");
        if (output == null) throw new IOException("Caller output URI is not writable");
        return output;
    }

    private Bitmap decodeExternalThumbnail(Path source) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.toString(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            throw new IOException("Captured JPEG cannot be decoded");
        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = 1;
        while (bounds.outWidth / decode.inSampleSize > EXTERNAL_THUMBNAIL_MAX_DIMENSION
                || bounds.outHeight / decode.inSampleSize > EXTERNAL_THUMBNAIL_MAX_DIMENSION) {
            decode.inSampleSize <<= 1;
        }
        Bitmap thumbnail = BitmapFactory.decodeFile(source.toString(), decode);
        if (thumbnail == null) throw new IOException("Captured JPEG thumbnail is unavailable");
        return thumbnail;
    }

    private void finishExternalCapture(int resultCode, Intent result) {
        cleanupExternalCaptureWork();
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            setResult(resultCode, result);
            finish();
        });
    }

    private void cleanupExternalCaptureWork() {
        Path directory;
        synchronized (this) {
            directory = externalCaptureWorkDirectory;
            externalCaptureWorkDirectory = null;
        }
        if (directory == null) return;
        try {
            if (Files.exists(directory)) {
                try (DirectoryStream<Path> files = Files.newDirectoryStream(directory)) {
                    for (Path file : files) Files.deleteIfExists(file);
                }
                Files.deleteIfExists(directory);
            }
        } catch (IOException error) {
            Log.e("CameraActivity", "External capture workspace cleanup failed", error);
        }
    }

    private void setSecureSession(boolean secure) {
        secureSession = secure;
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (fragment instanceof CameraFragment) {
            ((CameraFragment) fragment).onSecureSessionChanged(secure);
        }
    }

    private void requestPermission() {
        // Step 1: Camera and internet. Microphone is requested only when audio
        // recording is first initiated.
        if (Arrays.stream(PERMISSIONS).anyMatch(p -> checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED)) {
            if (!rationaleShownCamera) {
                rationaleShownCamera = true;
                showRationale(
                        getString(R.string.perm_rationale_camera_title),
                        getString(R.string.perm_rationale_camera_message),
                        () -> requestPermissions(PERMISSIONS, CODE_REQUEST_PERMISSIONS)
                );
            } else {
                requestPermissions(PERMISSIONS, CODE_REQUEST_PERMISSIONS);
            }
            return;
        }
        if (!requiresLibraryAccessForStartup(BuildConfig.BUILD_TYPE, secureSession, SDK_INT)) {
            // manualPhoto on Android 11+ writes its own new image media through the
            // existing file path saver; gallery reads and a SAF tree are not prerequisites.
            // Secure sessions retain their existing library isolation.
            tryLoad();
            return;
        }
        if (SDK_INT < Build.VERSION_CODES.R) {
            // Step 2: Legacy storage (Android 10 and below)
            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                if (!rationaleShownStorage) {
                    rationaleShownStorage = true;
                    showRationale(
                            getString(R.string.perm_rationale_storage_title),
                            getString(R.string.perm_rationale_storage_message),
                            () -> requestPermissions(PERMISSIONS2, CODE_REQUEST_PERMISSIONS + 1)
                    );
                } else {
                    requestPermissions(PERMISSIONS2, CODE_REQUEST_PERMISSIONS + 1);
                }
            } else {
                tryLoad();
            }
            return;
        }
        // Step 3: Media read for gallery (Android 11+)
        if (!hasMediaReadPermission()) {
            if (!rationaleShownMedia) {
                rationaleShownMedia = true;
                showRationale(
                        getString(R.string.perm_rationale_media_title),
                        getString(R.string.perm_rationale_media_message),
                        this::doRequestMediaPermission
                );
            } else {
                doRequestMediaPermission();
            }
            return;
        }
        // Step 4: SAF DCIM folder access for RAW video and device configs
        if (!SimpleStorageHelper.hasStorageAccess(this)) {
            if (!rationaleShownDcim) {
                rationaleShownDcim = true;
                showRationale(
                        getString(R.string.perm_rationale_dcim_title),
                        getString(R.string.perm_rationale_dcim_message),
                        () -> storageAccessLauncher.launch(new RequestStorageAccessContract.Options(SimpleStorageHelper.createDcimInitialPath(this)))
                );
            } else {
                storageAccessLauncher.launch(new RequestStorageAccessContract.Options(SimpleStorageHelper.createDcimInitialPath(this)));
            }
        } else {
            tryLoad();
        }
    }

    private void doRequestMediaPermission() {
        if (SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(PERMISSIONS_MEDIA_33, CODE_REQUEST_MEDIA);
        } else {
            requestPermissions(PERMISSIONS_MEDIA_30, CODE_REQUEST_MEDIA);
        }
    }

    public boolean requestVideoAudioPermission() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) return true;
        Runnable request = () ->
                requestPermissions(AUDIO_PERMISSIONS, CODE_REQUEST_AUDIO);
        if (!rationaleShownAudio) {
            rationaleShownAudio = true;
            showRationale(
                    getString(R.string.perm_rationale_audio_title),
                    getString(R.string.perm_rationale_audio_message),
                    request);
        } else {
            request.run();
        }
        return false;
    }

    public boolean requestScreenOffRecordingConsent(boolean withAudio, Runnable proceed) {
        if (isFinishing() || isDestroyed() || proceed == null) return false;
        if (screenOffRecordingConsent != null && screenOffRecordingConsent.isShowing())
            return false;
        screenOffRecordingConsent = new AlertDialog.Builder(this)
                .setTitle(R.string.screen_off_recording_consent_title)
                .setMessage(withAudio
                        ? R.string.screen_off_recording_consent_audio
                        : R.string.screen_off_recording_consent_silent)
                .setNegativeButton(android.R.string.cancel, (dialog, which) ->
                        ScreenOffRecordingLease.cancelVisibleConsent(this))
                .setPositiveButton(
                        R.string.screen_off_recording_consent_start,
                        (dialog, which) -> {
                            if (ScreenOffRecordingLease.grantVisibleConsent(
                                    this, withAudio)) {
                                proceed.run();
                            }
                        })
                .create();
        screenOffRecordingConsent.setOnDismissListener(dialog ->
                screenOffRecordingConsent = null);
        screenOffRecordingConsent.show();
        return true;
    }

    private void showRationale(String title, String message, Runnable onProceed) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.ok, (dialog, which) -> onProceed.run())
                .setCancelable(false)
                .show();
    }

    private void showSettingsRedirectDialog(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.perm_open_settings, (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(intent);
                })
                .setNegativeButton(R.string.cancel, (dialog, which) -> System.exit(0))
                .setCancelable(false)
                .show();
    }
    
    /** Gallery needs this to show system camera images via MediaStore */
    private boolean hasMediaReadPermission() {
        if (SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
        }
        if (SDK_INT >= Build.VERSION_CODES.R) {
            return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    static boolean requiresLibraryAccessForStartup(String buildType, boolean secureSession, int sdkInt) {
        return !secureSession
                && !(sdkInt >= Build.VERSION_CODES.R && "manualPhoto".equals(buildType));
    }

    private boolean hasAllPermissions() {
        boolean basicPermissions = Arrays.stream(PERMISSIONS).allMatch(permission -> checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED);

        if (!requiresLibraryAccessForStartup(BuildConfig.BUILD_TYPE, secureSession, SDK_INT)) {
            return basicPermissions;
        }
        if (SDK_INT >= Build.VERSION_CODES.R) {
            return basicPermissions
                    && hasMediaReadPermission()
                    && SimpleStorageHelper.hasStorageAccess(this);
        } else {
            // Android 10 and below - legacy storage
            return basicPermissions
                    && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
                    && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void tryLoad() {
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_TRY_LOAD_BEGIN);
        if (SDK_INT >= Build.VERSION_CODES.R) {
            SimpleStorageHelper.updateFileManagerPaths(this);
        }
        FileManager.useAppStorage(getApplicationContext());
        FileManager.CreateFolders();
        Log.setLogFolder(getApplicationContext());
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_STORAGE_READY);
        PhotonCamera photonCamera = PhotonCamera.getInstance(this);
        if (photonCamera != null) {
            photonCamera.getSupportedDevice().loadCheck();
        }
        com.particlesdevs.photoncamera.util.CameraBootTiming.markMain(
                com.particlesdevs.photoncamera.util.CameraBootTiming.MAIN_DEVICE_SETTINGS_READY);
        if (getSupportFragmentManager().findFragmentById(R.id.container) == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.container, CameraFragment.newInstance())
                    .commit();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        Log.d("CameraActivity", "onRequestPermissionsResult() requestCode=" + requestCode + " grantResults=" + Arrays.toString(grantResults));

        boolean anyDenied = Arrays.stream(grantResults).asLongStream().anyMatch(v -> v == PackageManager.PERMISSION_DENIED);

        if (requestCode == CODE_REQUEST_PERMISSIONS || requestCode == CODE_REQUEST_PERMISSIONS + 1) {
            if (anyDenied) {
                requestCount++;
                if (requestCount > 15) System.exit(0);
            }
            requestPermission();
        } else if (requestCode == CODE_REQUEST_AUDIO) {
            if (anyDenied && !shouldShowRequestPermissionRationale(
                    Manifest.permission.RECORD_AUDIO)) {
                com.particlesdevs.photoncamera.util.UserMessages.show(
                        this, R.string.perm_rationale_audio_settings,
                        android.widget.Toast.LENGTH_LONG);
            }
        } else if (requestCode == CODE_REQUEST_MEDIA) {
            if (anyDenied) {
                requestCount++;
                if (requestCount > 15) System.exit(0);
                // If user denied or selected limited access, check if we can still ask
                boolean canAskAgain = SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? Arrays.stream(PERMISSIONS_MEDIA_33).anyMatch(this::shouldShowRequestPermissionRationale)
                        : shouldShowRequestPermissionRationale(Manifest.permission.READ_EXTERNAL_STORAGE);
                if (!canAskAgain) {
                    // Permanently denied or limited selection chosen — redirect to settings
                    showSettingsRedirectDialog(
                            getString(R.string.perm_rationale_media_title),
                            getString(R.string.perm_rationale_media_settings)
                    );
                    return;
                }
            }
            requestPermission();
        }
    }

    /**
     * The window stays landscape and only the control labels follow the phone (see UiOrientation).
     * "Force UI orientation" (advanced) still pins either window layout for debugging.
     */
    private void applyForcedOrientation() {
        String forced = PreferenceManager.getDefaultSharedPreferences(this)
                .getString("pref_force_ui_orientation", "auto");
        setRequestedOrientation("landscape".equals(forced) ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : "portrait".equals(forced) ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                : windowReverse ? ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    }

    private boolean windowReverse;

    /** Called by the camera fragment when the phone is held landscape with USB left/right. */
    void setWindowReverse(boolean reverse) {
        if (windowReverse == reverse) return;
        windowReverse = reverse;
        applyForcedOrientation();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (screenOffOverlay == null) {
            // Back from a screen-off recording without the cover: reattach the preview.
            com.particlesdevs.photoncamera.capture.CaptureController cr = PhotonCamera.getCaptureController();
            if (cr != null && cr.screenOffLease) {
                cr.setScreenOffPreviewDetached(false);
                setShowWhenLocked(false);
            }
        }
        com.particlesdevs.photoncamera.util.UserMessages.setBanner(
                com.particlesdevs.photoncamera.util.NoticeBanner.attach(this));
        applyForcedOrientation();
        // Apply hideSystemUI in onResume to prevent flickering when returning to the camera
        hideSystemUI();
        getSystemService(DisplayManager.class).registerDisplayListener(displayListener, null);
        updateCameraDisplay();
        viewfinderBrightness.start();
        getWindow().getDecorView().post(() -> {
            if (getSupportFragmentManager().findFragmentById(R.id.container) instanceof CameraFragment camera)
                excludeUprightBottomEdge(camera.uiRotationDegrees());
        });
        // If the user unlocked while we were paused, leave the secure session so the
        // gallery thumbnail and settings become available without a restart.
        if (secureSession && !SecureCameraHelper.isDeviceLocked(this)) {
            Log.d("CameraActivity", "Device unlocked, leaving secure session (onResume)");
            setSecureSession(false);
        }
    }

    private float swipeDownX, swipeDownY;
    private boolean swipeWatched;

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent event) {
        switch (event.getActionMasked()) {
            case android.view.MotionEvent.ACTION_DOWN -> {
                swipeDownX = event.getRawX();
                swipeDownY = event.getRawY();
                swipeWatched = isKeyguardShowing();
            }
            case android.view.MotionEvent.ACTION_POINTER_DOWN -> swipeWatched = false;
            case android.view.MotionEvent.ACTION_UP -> {
                if (swipeWatched && leaveLockScreenCamera(event.getRawX(), event.getRawY())) {
                    event.setAction(android.view.MotionEvent.ACTION_CANCEL);
                }
            }
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean isKeyguardShowing() {
        android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked();
    }

    private boolean leaveLockScreenCamera(float x, float y) {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (!(fragment instanceof CameraFragment camera)) return false;
        com.particlesdevs.photoncamera.capture.CaptureController controller =
                PhotonCamera.getCaptureController();
        // Leaving would end a take.
        if (controller != null && controller.hasOwnedVideoAttempt()) return false;
        android.view.View decor = getWindow().getDecorView();
        if (!UprightSwipe.leaves(camera.uiRotationDegrees(), swipeDownX, swipeDownY, x, y,
                decor.getWidth(), decor.getHeight())) return false;
        android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
        // With a PIN the lock screen itself is shown, upright; without one, unlock straight away.
        if (keyguard != null && !keyguard.isDeviceSecure()) keyguard.requestDismissKeyguard(this, null);
        moveTaskToBack(true);
        return true;
    }

    /** Keeps the system's side gesture off the edge that is at the bottom while upright. */
    void excludeUprightBottomEdge(int rotation) {
        android.view.View decor = getWindow().getDecorView();
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return;
        int width = decor.getWidth(), height = decor.getHeight();
        decor.setSystemGestureExclusionRects(Math.abs(rotation) != 90 || !isKeyguardShowing()
                ? java.util.List.of()
                : java.util.List.of(rotation == 90 ? new android.graphics.Rect(0, 0, 120, height)
                        : new android.graphics.Rect(width - 120, 0, width, height)));
    }

    @Override protected void onPause() {
        hardwareShutter.reset();
        com.particlesdevs.photoncamera.util.UserMessages.setBanner(null);
        viewfinderBrightness.stop();
        getSystemService(DisplayManager.class).unregisterDisplayListener(displayListener);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ScreenOffRecordingLease.cancelVisibleConsent(this);
        if (screenOffRecordingConsent != null) {
            screenOffRecordingConsent.dismiss();
            screenOffRecordingConsent = null;
        }
        cleanupExternalCaptureWork();
        if (unlockReceiver != null) {
            try {
                unregisterReceiver(unlockReceiver);
            } catch (IllegalArgumentException ignored) {
                // Already unregistered.
            }
            unlockReceiver = null;
        }
        super.onDestroy();
    }

    private static java.lang.ref.WeakReference<CameraActivity> screenOffHost;
    private ScreenOffOverlayView screenOffOverlay;

    static CameraActivity debugHost() {
        CameraActivity activity = screenOffHost != null ? screenOffHost.get() : null;
        return activity == null || activity.isFinishing() ? null : activity;
    }

    CameraUIViewImpl debugUi() {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (fragment instanceof CameraFragment f && f.getCameraUIView() instanceof CameraUIViewImpl ui)
            return ui;
        return null;
    }

    /** Enters the screen-off cover over the live viewfinder; recording keeps running underneath. */
    static boolean enterScreenOff() {
        CameraActivity activity = screenOffHost != null ? screenOffHost.get() : null;
        if (activity == null || activity.isFinishing()) return false;
        activity.runOnUiThread(activity::armOrShowScreenOff);
        return true;
    }

    private boolean screenOffArmed;

    /**
     * Not recording: arm the recorder-only (no preview surface) path so Power cannot end the clip, and
     * cover the screen as soon as recording starts. Already recording: cover immediately.
     */
    private void armOrShowScreenOff() {
        com.particlesdevs.photoncamera.capture.CaptureController cc = PhotonCamera.getCaptureController();
        if (cc == null || cc.mIsRecordingVideo) {
            showScreenOff();
            return;
        }
        if (screenOffArmed) return;
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(
                android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7311);
            return;
        }
        cc.setScreenOffRecordingRequested(true);
        screenOffArmed = true;
        android.widget.Toast.makeText(this, "Screen off armed: start recording, the screen goes black",
                android.widget.Toast.LENGTH_LONG).show();
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final long armedAt = android.os.SystemClock.elapsedRealtime();
        h.post(new Runnable() {
            boolean shown;
            @Override public void run() {
                com.particlesdevs.photoncamera.capture.CaptureController c = PhotonCamera.getCaptureController();
                boolean rec = c != null && c.mIsRecordingVideo;
                if (!shown && !rec) {
                    com.particlesdevs.photoncamera.app.ScreenOffRecordingLease.grantVisibleConsent(
                            CameraActivity.this, true);
                    if (android.os.SystemClock.elapsedRealtime() - armedAt > 120_000L) {
                        disarm(c);
                        return;
                    }
                } else if (!shown) {
                    shown = true;
                    showScreenOff();
                } else if (!rec) {
                    disarm(c);
                    return;
                }
                if (!isDestroyed()) h.postDelayed(this, 250L);
            }
        });
    }

    private void disarm(com.particlesdevs.photoncamera.capture.CaptureController c) {
        screenOffArmed = false;
        if (c != null) c.setScreenOffRecordingRequested(
                com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoScreenOffRecording());
    }

    private void showScreenOff() {
        setShowWhenLocked(true);
        com.particlesdevs.photoncamera.capture.CaptureController cc0 = PhotonCamera.getCaptureController();
        if (cc0 != null && cc0.mIsRecordingVideo && !cc0.isRecorderOnlyScreenOffRecording()
                && cc0.setScreenOffPreviewDetached(true) && !cc0.screenOffLease) {
            if (com.particlesdevs.photoncamera.app.ScreenOffRecordingLease.grantVisibleConsent(this, true))
                cc0.screenOffLease = com.particlesdevs.photoncamera.app.ScreenOffRecordingLease.start(this, true);
        }
        if (screenOffOverlay != null
                || !com.particlesdevs.photoncamera.settings.PreferenceKeys.isScreenOffIndicator()) return;
        screenOffOverlay = new ScreenOffOverlayView(this, () -> {
            com.particlesdevs.photoncamera.capture.CaptureController c = PhotonCamera.getCaptureController();
            return c != null && c.mIsRecordingVideo;
        }, this::hideScreenOff);
        ((android.view.ViewGroup) getWindow().getDecorView()).addView(screenOffOverlay,
                new android.view.ViewGroup.LayoutParams(-1, -1));
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 0.3f;
        getWindow().setAttributes(lp);
    }

    private void hideScreenOff() {
        if (screenOffOverlay == null) return;
        ((android.view.ViewGroup) getWindow().getDecorView()).removeView(screenOffOverlay);
        screenOffOverlay = null;
        setShowWhenLocked(false);
        com.particlesdevs.photoncamera.capture.CaptureController cc1 = PhotonCamera.getCaptureController();
        if (cc1 != null) cc1.setScreenOffPreviewDetached(false);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    @Override
    public void onBackPressed() {
        if (screenOffOverlay != null) {
            hideScreenOff();
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (screenOffOverlay != null && (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP
                || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            // Every volume key is consumed; only a long press exits, so a chord or a pocket press does not.
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.isLongPress()) hideScreenOff();
            return true;
        }
        com.particlesdevs.photoncamera.capture.CaptureController hiking = PhotonCamera.getCaptureController();
        if (hiking != null && com.particlesdevs.photoncamera.capture.HyperlapseRules.swallowsKey(
                event.getKeyCode(), hiking.isRecordingHikeHyperlapse())) {
            return true;
        }
        if (dispatchCameraZoomKey(event, this::performCameraHardwareZoom)) {
            return true;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_CAMERA) {
            hardwareShutter.onKey(event.getAction() == KeyEvent.ACTION_DOWN,
                    event.getRepeatCount(), event.isCanceled());
            return true;
        }
        if (dispatchCameraHardwareKey(event, this::performCameraHardwareShutter,
                this::performCameraHardwareFocus)) {
            return true;
        }
        int action = event.getAction();
        int keyCode = event.getKeyCode();
        switch (keyCode) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                if (action == KeyEvent.ACTION_DOWN) {
                    View view = findViewById(R.id.shutter_button);
                    if (view.isClickable())
                        view.performClick();
                }
                return true;
            default:
                return super.dispatchKeyEvent(event);
        }
    }

    static boolean dispatchCameraHardwareKey(KeyEvent event, Runnable shutter, Runnable focus) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_CAMERA:
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    shutter.run();
                }
                return true;
            case KeyEvent.KEYCODE_FOCUS:
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    focus.run();
                }
                return true;
            default:
                return false;
        }
    }

    /** KEYCODE_ZOOM_IN and KEYCODE_ZOOM_OUT: one step per press, from a zoom strip or a remote. */
    static boolean dispatchCameraZoomKey(KeyEvent event, java.util.function.IntConsumer zoom) {
        int keyCode = event.getKeyCode();
        if (keyCode != KeyEvent.KEYCODE_ZOOM_IN && keyCode != KeyEvent.KEYCODE_ZOOM_OUT) return false;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            zoom.accept(keyCode == KeyEvent.KEYCODE_ZOOM_IN ? 1 : -1);
        }
        return true;
    }

    private void performCameraHardwareZoom(int direction) {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (fragment instanceof CameraFragment camera) camera.stepHardwareZoom(direction);
    }

    private final HardwareShutterKey hardwareShutter = new HardwareShutterKey(
            new HardwareShutterKey.Host() {
                @Override public void postDelayed(Runnable r, long delayMillis) {
                    getWindow().getDecorView().postDelayed(r, delayMillis);
                }

                @Override public void remove(Runnable r) {
                    getWindow().getDecorView().removeCallbacks(r);
                }

                @Override public void takeShot() {
                    performCameraHardwareShutter();
                }

                @Override public boolean startHold() {
                    CameraFragment camera = hardwareCamera();
                    return camera != null && camera.startHardwareHold();
                }

                @Override public void endHold() {
                    CameraFragment camera = hardwareCamera();
                    if (camera != null) camera.endHardwareHold();
                }
            });

    private CameraFragment hardwareCamera() {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        return fragment instanceof CameraFragment camera ? camera : null;
    }

    private void performCameraHardwareShutter() {
        View view = findViewById(R.id.shutter_button);
        if (view != null && view.isClickable()) view.performClick();
    }

    private void performCameraHardwareFocus() {
        Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.container);
        if (fragment instanceof CameraFragment) {
            ((CameraFragment) fragment).processHardwareFocus();
        }
    }


    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUI();
        }
    }

    /**
     * Traditional camera behavior: status bar hidden, navigation bar visible and
     * transparent so a single swipe goes home. Delegates to {@link SystemBarsHelper}.
     */
    private void hideSystemUI() {
        SystemBarsHelper.applyCameraBars(this, true);
    }

}
