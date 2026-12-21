package com.particlesdevs.photoncamera.gallery.files;

import android.net.Uri;

/**
 * Created by Vibhor Srivastava on October 14, 2021
 */
public abstract class MediaFile {
    public static final long MAX_EXIF_BYTES = 64L * 1024 * 1024;

    /** Glide's requested output size does not bound the bytes buffered by a RAW decoder.
     * Consult the existing MediaStore row before opening a stream, even for thumbnails. */
    public final boolean skipRawDecode() {
        String name = getDisplayName();
        if (name == null || name.isEmpty()) name = getAbsolutePath();
        return name != null && name.regionMatches(true, name.length() - 4, ".dng", 0, 4)
                && (getSize() <= 0 || getSize() > MAX_EXIF_BYTES);
    }

    public abstract long getId();

    public abstract Uri getFileUri();

    public abstract long getLastModified();

    public abstract String getDisplayName();

    public abstract long getSize();

    public abstract String getAbsolutePath();

}
