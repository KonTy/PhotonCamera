package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.IOException;

/**
 * Whether a recording can be played. MediaRecorder.stop() throws (-1004) when a slow time-lapse source
 * stalls while stopping, although the writer has already finished a complete file.
 */
public final class PlayableMovie {
    private PlayableMovie() { }

    public static boolean check(File file) {
        if (file == null || file.length() == 0) return false;
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(file.getAbsolutePath());
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("video/")) continue;
                extractor.selectTrack(i);
                return extractor.getSampleTime() >= 0 && format.containsKey(MediaFormat.KEY_DURATION)
                        && format.getLong(MediaFormat.KEY_DURATION) > 0;
            }
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            extractor.release();
        }
    }
}
