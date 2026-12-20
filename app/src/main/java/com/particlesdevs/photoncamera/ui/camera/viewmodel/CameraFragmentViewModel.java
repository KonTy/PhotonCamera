package com.particlesdevs.photoncamera.ui.camera.viewmodel;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.particlesdevs.photoncamera.gallery.files.GalleryFileOperations;
import com.particlesdevs.photoncamera.gallery.files.ImageFile;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;

/**
 * Class get used to update the Models binded to the ui
 * it should not contain any ref to ui
 */
public class CameraFragmentViewModel extends AndroidViewModel {

    //Model binded to the ui
    private final CameraFragmentModel cameraFragmentModel;


    public CameraFragmentViewModel(@NonNull Application application) {
        super(application);
        cameraFragmentModel = new CameraFragmentModel();
    }

    public CameraFragmentModel getCameraFragmentModel() {
        return cameraFragmentModel;
    }

    public void onResume() {
        cameraFragmentModel.setSettingsBarVisibility(false);
    }

    public void onPause() {
    }
    private final QuickThumbGate quickGate = new QuickThumbGate();

    /** Preview-derived stand-in shown right after the shutter; ignored once the saved image's thumb is requested. */
    public void showQuickThumb(Bitmap preview) {
        if (preview != null && quickGate.allowed()) cameraFragmentModel.setBitmap(preview);
    }

    /** Marks a new shot: the next quick thumb is valid until its final thumb is requested. */
    public void beginShot() {
        quickGate.begin();
    }

    /** Above this a saved DNG keeps the preview quick thumb: decoding 200 MP RAW churns the heap into GC stalls. */
    static final long MAX_DNG_THUMB_BYTES = 64L * 1024 * 1024;

    static boolean keepsQuickThumb(@Nullable String path, long bytes) {
        return path != null && path.toLowerCase(java.util.Locale.US).endsWith(".dng") && bytes > MAX_DNG_THUMB_BYTES;
    }

    public void updateGalleryThumb(@Nullable Uri uri) {
        if (uri != null && "file".equals(uri.getScheme()) && uri.getPath() != null) {
            long bytes = new java.io.File(uri.getPath()).length();
            if (keepsQuickThumb(uri.getPath(), bytes)) {
                com.particlesdevs.photoncamera.util.Log.d("CameraFragmentViewModel",
                        "Keeping quick thumb for " + (bytes >> 20) + " MB DNG");
                quickGate.finalRequested();
                return;
            }
        }
        quickGate.finalRequested();
        Uri lastImageUri = uri;
        if (lastImageUri == null) {
            ImageFile lastImage = GalleryFileOperations.fetchLatestImage(getApplication().getContentResolver());
            if (lastImage != null) {
                if (keepsQuickThumb(lastImage.getDisplayName(), lastImage.getSize())) {
                    com.particlesdevs.photoncamera.util.Log.d("CameraFragmentViewModel",
                            "Skipping Glide thumb decode for " + (lastImage.getSize() >> 20) + " MB DNG");
                    return;
                }
                lastImageUri = lastImage.getFileUri();
            }
        } else if ("content".equals(lastImageUri.getScheme())) {
            try (android.os.ParcelFileDescriptor pfd = getApplication().getContentResolver()
                    .openFileDescriptor(lastImageUri, "r")) {
                if (pfd != null && pfd.getStatSize() > MAX_DNG_THUMB_BYTES) {
                    com.particlesdevs.photoncamera.util.Log.d("CameraFragmentViewModel",
                            "Skipping Glide thumb decode for " + (pfd.getStatSize() >> 20) + " MB content file");
                    return;
                }
            } catch (Throwable ignored) {}
        }
        if (lastImageUri != null) {
            Glide.with(getApplication())
                    .asBitmap()
                    .load(lastImageUri)
                    .override(200)
                    .into(new CustomTarget<Bitmap>() {
                        @Override
                        public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                            cameraFragmentModel.setBitmap(resource);
                        }

                        @Override
                        public void onLoadCleared(@Nullable Drawable placeholder) {

                        }
                    });
        }
    }

    /**
     * Clears the gallery-button thumbnail so no pre-lock photo is visible while
     * the device is locked. The next {@link #updateGalleryThumb} call repopulates it
     * (history query after unlock, or explicit session-capture Uri while locked).
     */
    public void clearGalleryThumb() {
        cameraFragmentModel.setBitmap(null);
    }

    public void setScreenAspectRatio(float aspectRatio){
        cameraFragmentModel.setScreenAspectRatio(aspectRatio);
    }

    public void setZoomRatio(float zoomRatio) {
        cameraFragmentModel.setZoomRatio(zoomRatio);
    }

    public void setZoomOffNative(boolean offNative) {
        cameraFragmentModel.setZoomOffNative(offNative);
    }

    public float getZoomRatio() {
        return cameraFragmentModel.getZoomRatio();
    }

    public boolean isSettingsBarVisible() {
        return cameraFragmentModel.isSettingsBarVisibility();
    }

    public void setSettingsBarVisible(boolean visible) {
        cameraFragmentModel.setSettingsBarVisibility(visible);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
    }
}
