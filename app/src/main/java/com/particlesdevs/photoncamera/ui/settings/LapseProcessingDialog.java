package com.particlesdevs.photoncamera.ui.settings;

import android.app.Activity;
import android.content.ContentUris;
import android.content.Intent;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.appcompat.app.AlertDialog;
import com.particlesdevs.photoncamera.app.LapseRenderService;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseRenderQueue;
import com.particlesdevs.photoncamera.util.FileManager;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Lists lapse sources waiting to be processed and finished lapses, with Process, Open, Share and Delete. */
public final class LapseProcessingDialog {
    private LapseProcessingDialog() {}

    private record Item(String label, File file, Path sidecar) {}

    public static void show(Activity activity) {
        List<Item> items = new ArrayList<>();
        for (Path sidecar : LapseRenderService.pendingSidecars(activity)) {
            try {
                HyperlapseRenderQueue.Entry entry = HyperlapseRenderQueue.read(sidecar);
                File source = entry.source().toFile();
                items.add(new Item("Waiting: " + source.getName() + "\n" + entry.speed() + "x, "
                        + entry.width() + "x" + entry.height() + ", "
                        + (source.length() >> 20) + " MB", source, sidecar));
            } catch (java.io.IOException | RuntimeException unreadable) {
                items.add(new Item("Unreadable: " + sidecar.getFileName(), sidecar.toFile(), sidecar));
            }
        }
        File[] done = FileManager.sDCIM_CAMERA.listFiles((dir, name) ->
                (name.startsWith("HYPERLAPSE_") || name.startsWith("TIMELAPSE_"))
                        && !name.startsWith("HYPERLAPSE_SOURCE_") && name.endsWith(".mp4"));
        if (done != null) {
            java.util.Arrays.sort(done, (a, c) -> Long.compare(c.lastModified(), a.lastModified()));
            for (File file : done) items.add(new Item("Finished: " + file.getName(), file, null));
        }
        if (items.isEmpty()) {
            new AlertDialog.Builder(activity).setTitle("Lapse processing")
                    .setMessage("Nothing waiting. Hyperlapse and timelapse files are in DCIM/Camera.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        String[] labels = new String[items.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = items.get(i).label();
        new AlertDialog.Builder(activity).setTitle("Lapse processing")
                .setItems(labels, (d, which) -> actions(activity, items.get(which)))
                .setPositiveButton("Process all", (d, w) -> LapseRenderService.start(activity))
                .setNegativeButton("Close", null).show();
    }

    private static void actions(Activity activity, Item item) {
        List<String> names = new ArrayList<>();
        if (item.sidecar() != null) names.add("Process now");
        names.add("Open");
        names.add("Share");
        names.add("Delete");
        new AlertDialog.Builder(activity).setTitle(item.file().getName())
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    String name = names.get(which);
                    if (name.equals("Process now")) LapseRenderService.start(activity);
                    else if (name.equals("Open")) send(activity, item.file(), Intent.ACTION_VIEW);
                    else if (name.equals("Share")) send(activity, item.file(), Intent.ACTION_SEND);
                    else confirmDelete(activity, item);
                }).show();
    }

    private static void confirmDelete(Activity activity, Item item) {
        new AlertDialog.Builder(activity).setTitle("Delete " + item.file().getName() + "?")
                .setMessage(item.sidecar() != null
                        ? "This unprocessed source cannot be turned into a hyperlapse afterwards."
                        : "The file is removed from DCIM/Camera.")
                .setPositiveButton("Delete", (d, w) -> {
                    item.file().delete();
                    if (item.sidecar() != null) {
                        try {
                            Files.deleteIfExists(item.sidecar());
                        } catch (java.io.IOException ignored) {
                        }
                    }
                    android.media.MediaScannerConnection.scanFile(activity,
                            new String[]{item.file().getAbsolutePath()}, null, null);
                })
                .setNegativeButton("Keep", null).show();
    }

    private static void send(Activity activity, File file, String action) {
        Uri uri = null;
        try (android.database.Cursor cursor = activity.getContentResolver().query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, new String[]{MediaStore.Video.Media._ID},
                MediaStore.Video.Media.DATA + "=?", new String[]{file.getAbsolutePath()}, null)) {
            if (cursor != null && cursor.moveToFirst())
                uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0));
        }
        if (uri == null) {
            android.widget.Toast.makeText(activity, "Not in the gallery yet", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (Intent.ACTION_SEND.equals(action)) intent.setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri);
        else intent.setDataAndType(uri, "video/mp4");
        activity.startActivity(Intent.ACTION_SEND.equals(action) ? Intent.createChooser(intent, null) : intent);
    }
}
