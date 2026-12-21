package com.particlesdevs.photoncamera.gallery;

import android.net.Uri;
import android.widget.ImageView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.gallery.binding.CustomBinding;
import com.particlesdevs.photoncamera.gallery.files.ImageFile;
import com.particlesdevs.photoncamera.gallery.files.MediaFile;
import com.particlesdevs.photoncamera.gallery.model.GalleryItem;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class LargeRawGalleryTest {
    @Test public void filmstripClearsRecycledCellWithoutStartingRawDecode() {
        ImageView view = mock(ImageView.class);
        RequestManager requests = mock(RequestManager.class);
        Uri uri = mock(Uri.class);
        try (var glide = mockStatic(Glide.class)) {
            glide.when(() -> Glide.with(view)).thenReturn(requests);
            for (long bytes : new long[]{400041218L, MediaFile.MAX_EXIF_BYTES + 1, 0, -1}) {
                ImageFile file = new ImageFile(1, uri, "IMG.DnG", 0, bytes, "");
                CustomBinding.loadImage(view, new GalleryItem(file));
            }
            verify(requests, times(4)).clear(view);
            verify(requests, never()).asBitmap();
            verify(view, times(4)).setImageResource(R.drawable.ic_raw);
        }
    }

    @Test public void leavesOrdinaryPhotosAlone() {
        assertFalse(new ImageFile(1,null,"pic.jpg",0,100000000L,"").skipRawDecode());
        assertFalse(new ImageFile(1,null,"pic.dng",0,24000000L,"").skipRawDecode());
        assertTrue(new ImageFile(1,null,null,0,400041218L,"/DCIM/Camera/pic.dng").skipRawDecode());
    }
}
