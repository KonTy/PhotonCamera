package com.particlesdevs.photoncamera.ui.settings;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.widget.Toast;
import com.particlesdevs.photoncamera.app.LapseRenderService;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue;
import java.nio.file.Path;

/** "Photon: Make hyperlapse": Share or Open with a saved lapse source starts its processing. */
public class LapseShareActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent intent = getIntent();
        Uri uri = intent.getData() != null ? intent.getData()
                : (Uri) intent.getParcelableExtra(Intent.EXTRA_STREAM);
        String path = uri == null ? null : dataPath(uri);
        boolean started = false;
        if (path != null) {
            for (Path sidecar : LapseRenderService.pendingSidecars(this)) {
                try {
                    if (HyperlapseRenderQueue.read(sidecar).source().toString().equals(path)) {
                        started = true;
                        break;
                    }
                } catch (java.io.IOException | RuntimeException ignored) {
                }
            }
        }
        if (started) LapseRenderService.start(this);
        Toast.makeText(this, started
                ? "Making the hyperlapse in the background"
                : "Only lapse sources saved by Photon (HYPERLAPSE_SOURCE_*) can be processed",
                Toast.LENGTH_LONG).show();
        finish();
    }

    private String dataPath(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri,
                new String[]{MediaStore.MediaColumns.DATA}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (RuntimeException ignored) {
        }
        return "file".equals(uri.getScheme()) ? uri.getPath() : null;
    }
}
