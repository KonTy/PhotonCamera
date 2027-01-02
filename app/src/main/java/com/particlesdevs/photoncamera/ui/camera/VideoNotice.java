package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.processing.encoder.VideoRules;

/** Which video dialogs only explain something, and so may offer "Don't show again". */
final class VideoNotice {
    private VideoNotice() {}

    /**
     * The topic under which the dialog can be hidden, or null when the pick changes other
     * settings and must always be confirmed. Notices shown together are hidden together only.
     */
    static String hideableTopic(boolean changesSettings, boolean previewPauses, VideoRules.Verdict verdict) {
        if (changesSettings) return null;
        String topic = previewPauses ? "preview_pauses" : null;
        String mode = verdict == VideoRules.Verdict.FAILED_BEFORE ? "failed_before"
                : verdict == VideoRules.Verdict.UNLISTED ? "unlisted" : null;
        if (mode != null) topic = topic == null ? mode : topic + "+" + mode;
        return topic == null ? "video_settings" : topic;
    }
}
