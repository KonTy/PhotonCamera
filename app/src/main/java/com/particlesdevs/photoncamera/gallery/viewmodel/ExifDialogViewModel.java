package com.particlesdevs.photoncamera.gallery.viewmodel;


import android.annotation.SuppressLint;
import android.app.Application;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.AttributeSet;
import android.util.Rational;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.exifinterface.media.ExifInterface;
import androidx.lifecycle.AndroidViewModel;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.bumptech.glide.signature.ObjectKey;
import com.particlesdevs.photoncamera.api.ParseExif;
import com.particlesdevs.photoncamera.gallery.files.ImageFile;
import com.particlesdevs.photoncamera.gallery.files.MediaFile;
import static com.particlesdevs.photoncamera.gallery.files.MediaFile.MAX_EXIF_BYTES;
import com.particlesdevs.photoncamera.gallery.model.ExifDialogModel;
import com.particlesdevs.photoncamera.gallery.views.Histogram;
import com.particlesdevs.photoncamera.util.Utilities;

import org.apache.commons.io.FileUtils;

import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The View Model class which updates the {@link ExifDialogModel}
 */
public class ExifDialogViewModel extends AndroidViewModel {
    private static final String TAG = ExifDialogViewModel.class.getSimpleName();
    private final ExifDialogModel exifDialogModel;
    private final Handler histoHandler = new Handler(Looper.getMainLooper());
    private Runnable histoRunnable;
    // Request currently owned by the histogram view; replaced on every image
    // change so a slow decode of a previous image cannot overwrite the
    // histogram of the image on screen (fast cache hits made that race
    // permanent: the stale result landed last and won).
    private CustomTarget<Bitmap> histoTarget;
    // One compute helper for the ViewModel's lifetime: each request used to
    // build a new Histogram, leaking a worker thread + EGL context per open.
    private Histogram histogram;
    private final ExecutorService exifExecutor = Executors.newSingleThreadExecutor();
    private final AtomicLong exifGeneration = new AtomicLong();

    public ExifDialogViewModel(Application application) {
        super(application);
        this.exifDialogModel = new ExifDialogModel();
    }

    public ExifDialogModel getExifDataModel() {
        return exifDialogModel;
    }

    /**
     * Updates the ExifDialogModel using exif attributes stored in the Image File.
     * Runs off the main thread using a seekable FileDescriptor so large 200 MP DNGs
     * never buffer the whole file into heap or block UI input.
     *
     * @param imageFile the image imageFile whose exif data is to be read
     */

    public void updateModel(ContentResolver contentResolver, MediaFile imageFile) {
        if (contentResolver == null || imageFile == null || exifExecutor.isShutdown()) return;
        final long gen = exifGeneration.incrementAndGet();
        exifExecutor.execute(() -> {
            if (gen != exifGeneration.get()) return;
            ExifInterface exifInterface = imageFile.skipRawDecode() || imageFile.getSize() > MAX_EXIF_BYTES
                    ? null : openExifSeekable(contentResolver, imageFile.getFileUri());
            if (gen != exifGeneration.get()) return;
            if (exifInterface == null) {
                String sizeText = android.text.format.Formatter.formatFileSize(getApplication(), imageFile.getSize());
                histoHandler.post(() -> {
                    if (gen != exifGeneration.get()) return;
                    exifDialogModel.setTitle(imageFile.getAbsolutePath());
                    exifDialogModel.setRes("");
                    exifDialogModel.setRes_mp("");
                    exifDialogModel.setDevice("");
                    exifDialogModel.setDate("");
                    exifDialogModel.setExposure("");
                    exifDialogModel.setIso("");
                    exifDialogModel.setFnum("");
                    exifDialogModel.setFocal("");
                    exifDialogModel.setFile_size(sizeText);
                    exifDialogModel.setMiniText(imageFile.getDisplayName() + "\n" + sizeText);
                    exifDialogModel.notifyChange();
                });
                return;
            }
            String attr_make = exifInterface.getAttribute(ExifInterface.TAG_MAKE);
            String attr_model = exifInterface.getAttribute(ExifInterface.TAG_MODEL);
            String attr_exp = exifInterface.getAttribute(ExifInterface.TAG_EXPOSURE_TIME);
            String attr_width = exifInterface.getAttribute(ExifInterface.TAG_IMAGE_WIDTH);
            String attr_length = exifInterface.getAttribute(ExifInterface.TAG_IMAGE_LENGTH);
            String attr_iso = exifInterface.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY);
            String attr_fnum = exifInterface.getAttribute(ExifInterface.TAG_F_NUMBER);
            String attr_focal = exifInterface.getAttribute(ExifInterface.TAG_FOCAL_LENGTH);
            String attr_date = exifInterface.getAttribute(ExifInterface.TAG_DATETIME);

            // Fallback for files without EXIF dimensions (HEIC with stripped
            // EXIF, foreign files): seekable FD bounds decode only, no full-file buffer.
            if (attr_width == null || attr_length == null) {
                try (ParcelFileDescriptor pfd = contentResolver.openFileDescriptor(imageFile.getFileUri(), "r")) {
                    if (pfd != null) {
                        android.graphics.BitmapFactory.Options opts =
                                new android.graphics.BitmapFactory.Options();
                        opts.inJustDecodeBounds = true;
                        android.graphics.BitmapFactory.decodeFileDescriptor(pfd.getFileDescriptor(), null, opts);
                        if (opts.outWidth > 0 && opts.outHeight > 0) {
                            attr_width = String.valueOf(opts.outWidth);
                            attr_length = String.valueOf(opts.outHeight);
                        }
                    }
                } catch (Exception ignored) {
                }
            }

            final String finalWidth = attr_width;
            final String finalLength = attr_length;
            String exposure = (Utilities.formatExposureTime(Double.parseDouble(attr_exp == null ? "NaN" : attr_exp)));
            String resolution_mp = (String.format(Locale.US, "%.1f",
                    Double.parseDouble((finalWidth == null ? "NaN" : finalWidth))
                            * Double.parseDouble((finalLength == null ? "NaN" : finalLength)) / 1E6) + " MP");
            String disp_exp = exposure + "s";
            String disp_fnum = "\u0192/" + attr_fnum;
            String disp_focal = Rational.parseRational(attr_focal == null ? "NaN" : attr_focal).doubleValue() + "mm";
            String disp_iso = "ISO" + attr_iso;
            String dateText = getDateText(attr_date);
            String fileSizeText = android.text.format.Formatter.formatFileSize(getApplication(), imageFile.getSize());

            histoHandler.post(() -> {
                if (gen != exifGeneration.get()) return;
                exifDialogModel.setTitle(imageFile.getAbsolutePath());
                exifDialogModel.setRes(finalLength + "x" + finalWidth);
                exifDialogModel.setDevice(attr_make + " " + attr_model);
                exifDialogModel.setDate(dateText);
                exifDialogModel.setExposure(disp_exp);
                exifDialogModel.setIso(disp_iso);
                exifDialogModel.setFnum(disp_fnum);
                exifDialogModel.setFocal(disp_focal);
                exifDialogModel.setFile_size(fileSizeText);
                exifDialogModel.setRes_mp(resolution_mp);
                exifDialogModel.setMiniText(
                        imageFile.getDisplayName() + "\n" +
                                disp_exp + " | " +
                                disp_iso + " | " +
                                disp_fnum + " | " +
                                disp_focal + " | " +
                                resolution_mp);
                exifDialogModel.notifyChange();
            });
        });
    }

    @Nullable
    private static ExifInterface openExifSeekable(ContentResolver cr, android.net.Uri uri) {
        try (ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "r")) {
            if (pfd != null && pfd.getStatSize() > 0 && pfd.getStatSize() <= MAX_EXIF_BYTES) {
                return new ExifInterface(pfd.getFileDescriptor());
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Updates the {@link Histogram.HistogramModel} view which is associated with ExifDialogModel
     * check for more detail {@link com.particlesdevs.photoncamera.gallery.binding.CustomBinding#updateHistogram(Histogram, Histogram.HistogramModel)}
     */
    public void updateHistogramView(ImageFile imageFile) {
        if (histoRunnable != null) histoHandler.removeCallbacks(histoRunnable);
        cancelHistogramRequest();
        if (imageFile == null || imageFile.skipRawDecode()) {
            exifDialogModel.setHistogramModel(null);
            return;
        }
        if (histogram == null) {
            histogram = new Histogram(getApplication().getBaseContext(), null);
        }
        histoHandler.post(histoRunnable = () -> {
            CustomTarget<Bitmap> target = new CustomTarget<Bitmap>() {
                @Override
                public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                    if (histoTarget != this) return; // superseded by a newer image, drop the stale result
                    final CustomTarget<Bitmap> owner = this;
                    histogram.analyzeAsync(resource, model -> histoHandler.post(() -> {
                        if (histoTarget == owner) exifDialogModel.setHistogramModel(model);
                    }));
                }

                @Override
                public void onLoadCleared(@Nullable Drawable placeholder) {

                }

                @Override
                public void onLoadFailed(@Nullable Drawable errorDrawable) {
                    // Undecodable source (e.g. DNG without a RAW decoder): clear
                    // the view instead of leaving the previous image's histogram.
                    if (histoTarget == this) {
                        histoTarget = null;
                        exifDialogModel.setHistogramModel(null);
                    }
                }
            };
            histoTarget = target;
            Glide.with(getApplication())
                    .asBitmap()
                    .load(imageFile.getFileUri())
                    .apply(new RequestOptions()
                            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                            .signature(new ObjectKey("hist" + imageFile.getDisplayName() + imageFile.getLastModified()))
                            .override(800) //800*800
                            .fitCenter())
                    .into(target);
        });
    }

    private void cancelHistogramRequest() {
        if (histoTarget != null) {
            try {
                Glide.with(getApplication()).clear(histoTarget);
            } catch (Exception ignored) {
            }
            histoTarget = null;
        }
    }

    private String getDateText(String savedDate) {
        if (savedDate == null || savedDate.isEmpty()) return "";
        @SuppressLint("SimpleDateFormat")
        SimpleDateFormat exifFormat = new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US);
        @SuppressLint("SimpleDateFormat")
        SimpleDateFormat displayedDateFormat = new SimpleDateFormat("EEEE, dd MMM, yyyy \u2022 HH:mm:ss", Locale.getDefault());
        Date photoDate;
        try {
            photoDate = exifFormat.parse(savedDate);
        } catch (Exception ignored) {
            return "";
        }
        return displayedDateFormat.format(photoDate == null ? new Date() : photoDate);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        if (histoRunnable != null) {
            histoHandler.removeCallbacks(histoRunnable);
            histoRunnable = null;
        }
        cancelHistogramRequest();
        if (histogram != null) {
            histogram.release();
            histogram = null;
        }
        exifGeneration.incrementAndGet();
        exifExecutor.shutdownNow();
    }
}
