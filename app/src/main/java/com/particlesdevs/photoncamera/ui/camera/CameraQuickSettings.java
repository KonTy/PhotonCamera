package com.particlesdevs.photoncamera.ui.camera;

import com.particlesdevs.photoncamera.processing.parameters.EvBracket;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.DynamicRangeProfiles;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Range;
import android.util.Size;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.capture.SubjectAutoFocus;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingLease;
import com.particlesdevs.photoncamera.capture.BestSpecDefaults;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.PhotoResolutionOptions;
import com.particlesdevs.photoncamera.capture.PhotoStabilization;
import com.particlesdevs.photoncamera.capture.StillFrameOptions;
import com.particlesdevs.photoncamera.capture.UltraHdrOutput;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;
import com.particlesdevs.photoncamera.control.AutoFocusStateLabel;
import com.particlesdevs.photoncamera.processing.encoder.HeicSupport;
import com.particlesdevs.photoncamera.processing.eis.SuperSteadyResolver;
import com.particlesdevs.photoncamera.processing.encoder.VideoFraming;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver;
import com.particlesdevs.photoncamera.settings.FocusSettings;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;
import com.particlesdevs.photoncamera.processing.encoder.VideoRules;
import com.particlesdevs.photoncamera.processing.encoder.VideoTrial;
import com.particlesdevs.photoncamera.settings.LabRollback;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import com.particlesdevs.photoncamera.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Production quick controls: descriptors are not a successful-recording or measured-FPS claim. */
final class CameraQuickSettings {
    enum Field {
        PIPELINE(R.string.quick_pipeline), RESOLUTION(R.string.quick_resolution),
        OUTPUT(R.string.quick_output), COLOR(R.string.quick_color), FPS(R.string.quick_fps),
        ASPECT(R.string.quick_aspect), FOCUS(R.string.quick_focus), AF_AREA(R.string.quick_af_area),
        METERING(R.string.quick_metering), BRACKET(R.string.quick_bracket),
        STABILIZATION(R.string.quick_stabilization), BITRATE(R.string.quick_bitrate),
        SCREEN_OFF(R.string.quick_screen_off_recording), HYPERLAPSE_SPEED(R.string.quick_hyperlapse_speed),
        SUPER_STEADY_PRESET(R.string.quick_super_steady_preset),
        SUBJECT(R.string.quick_subject), RESPONSE(R.string.quick_subject_response),
        SEQUENCE(R.string.quick_interval_count), INTERVAL(R.string.quick_interval_period),
        TIMELAPSE(R.string.quick_timelapse_movie), ASTRO(R.string.quick_astro),
        FRAMES(R.string.quick_frames), RANGE(R.string.quick_range);
        final int title;
        Field(int title) { this.title = title; }
    }

    static final class Choice {
        final String value, label;
        final boolean enabled;
        /** Selectable, but needs other settings changed (confirmed by the user) or Video Lab. */
        boolean conflict;
        /** How a video choice is expected to behave; null for everything else. */
        VideoRules.Ruling ruling;
        Choice(String value, String label, boolean enabled) {
            this.value = value;
            this.label = label;
            this.enabled = enabled;
        }
    }

    static final class Entry {
        final Field field;
        final String value, detail;
        final List<Choice> choices;
        Entry(Field field, String value, String detail, List<Choice> choices) {
            this.field = field;
            this.value = value;
            this.detail = detail;
            this.choices = choices;
        }
        String label() {
            for (Choice choice : choices) if (choice.value.equals(value)) return choice.label;
            return value;
        }
    }

    private final CameraFragment fragment;
    private final CameraUIViewImpl owner;
    private final Context context;

    CameraQuickSettings(CameraFragment fragment, CameraUIViewImpl owner) {
        this.fragment = fragment;
        this.owner = owner;
        context = fragment.requireContext();
    }

    private CameraMode mode() { return CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal()); }
    private boolean rawVideo() { return mode() == CameraMode.RAWVIDEO; }
    private boolean video() { return mode() == CameraMode.VIDEO; }
    /** Video codec lives in the CODEC chip, so the FORMAT chip is redundant there. */
    boolean formatChipHidden() { return video(); }
    private boolean panorama() { return mode() == CameraMode.PANORAMA; }
    private boolean hyperlapse() { return video() && PreferenceKeys.isHyperlapse(); }
    private boolean slowMotion() {
        return video() && PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoLabSlowMotion();
    }
    private boolean superSteady() { return video() && PreferenceKeys.isSuperSteady(); }
    private String text(int id) { return context.getString(id); }
    private Choice choice(String value, String label) { return new Choice(value, label, true); }
    private CameraCharacteristics characteristics() {
        return video() && fragment.captureController != null
                ? fragment.captureController.getVideoModeCharacteristics()
                : CaptureController.mCameraCharacteristics;
    }
    private List<PhotoResolutionOptions.Option> photoResolutionOptions() {
        StreamConfigurationMap map = streams();
        CameraCharacteristics chars = characteristics();
        int format = fragment.captureController == null ? android.graphics.ImageFormat.RAW_SENSOR
                : fragment.captureController.getCaptureFormat();
        Size[] sizes = map == null ? null : map.getOutputSizes(format);
        int[][] binned = new int[sizes == null ? 0 : sizes.length][];
        for (int i = 0; i < binned.length; i++) binned[i] = new int[]{sizes[i].getWidth(), sizes[i].getHeight()};
        Size auto = fragment.captureController == null ? null : fragment.captureController.getAutomaticRawSize();
        return PhotoResolutionOptions.build(binned,
                mode() == CameraMode.PHOTO ? CaptureController.maxResJpegSizes(chars) : null,
                mode() == CameraMode.PHOTO ? CaptureController.maxResRawSizes(chars) : null,
                auto == null ? 0 : auto.getWidth(), auto == null ? 0 : auto.getHeight());
    }
    static final String SDR = "sdr", ULTRA_HDR = "ultrahdr";

    /** Output pixels of the current still resolution, for the FRAMES soft cap. */
    private long stillPixels() {
        PhotoResolutionOptions.Parsed p = PhotoResolutionOptions.parse(PreferenceKeys.getPhotoResolution());
        if (p.width > 0) return (long) p.width * p.height;
        Size auto = fragment.captureController == null ? null : fragment.captureController.getAutomaticRawSize();
        return auto == null ? 0 : (long) auto.getWidth() * auto.getHeight();
    }

    private long stillFrameDurationNs() {
        StreamConfigurationMap map = streams();
        Size auto = fragment.captureController == null ? null : fragment.captureController.getAutomaticRawSize();
        if (map == null || auto == null) return 0;
        try {
            return map.getOutputMinFrameDuration(fragment.captureController.getCaptureFormat(), auto);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private boolean maxResolutionPhoto() {
        return mode() == CameraMode.PHOTO
                && PhotoResolutionOptions.parse(PreferenceKeys.getPhotoResolution()).maxRes;
    }

    private void applyBracketing(int bracket) {
        PreferenceKeys.setBracketingMode(bracket);
        PhotonCamera.getSettings().loadCache();
        com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector.HDR = bracket > 0;
    }

    /** Frame counts that need other chips changed say so and ask first. */
    private boolean selectFrames(Field field, String value) {
        int frames = StillFrameOptions.parse(value);
        long pixels = stillPixels();
        if (frames > 0 && StillFrameOptions.exceedsCap(frames, pixels) && !confirmedConflict) {
            long exposureNs = fragment.captureController == null ? 0
                    : fragment.captureController.mPreviewExposureTime;
            String estimate = StillFrameOptions.formatEstimate(
                    StillFrameOptions.estimateNanos(frames, stillFrameDurationNs(), exposureNs));
            ConflictConfirm.ask(context.getString(R.string.quick_frames_over_cap, frames,
                    PhotoResolutionOptions.megapixelsLabel(pixels), StillFrameOptions.softCap(pixels),
                    estimate.isEmpty() ? "?" : estimate), () -> {
                confirmedConflict = true;
                try { select(field, value); } finally { confirmedConflict = false; }
            });
            return false;
        }
        boolean ultra = mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave();
        boolean bracketed = PreferenceKeys.getBracketingMode() > 0;
        String reason = null;
        if (frames > 1 && ultra) reason = text(R.string.quick_frames_needs_sdr);
        else if (frames > 1 && maxResolutionPhoto() && !bracketed) reason = text(R.string.quick_frames_needs_bracket);
        else if (frames == 1 && bracketed) reason = text(R.string.quick_frames_bracket_off);
        if (reason != null && !confirmedConflict) {
            ConflictConfirm.ask(reason, () -> {
                confirmedConflict = true;
                try { select(field, value); } finally { confirmedConflict = false; }
            });
            return false;
        }
        PreferenceKeys.setStillFrames(frames > 0 ? Integer.toString(frames) : StillFrameOptions.AUTO);
        if (frames == 1 && bracketed) applyBracketing(0);
        else if (frames > 1 && maxResolutionPhoto() && !bracketed) applyBracketing(1);
        if (frames > 1 && ultra && !select(Field.RANGE, SDR)) return false;
        owner.refreshCaptureSettings();
        return true;
    }

    private void photoResolutionChoices(List<Choice> choices) {
        for (PhotoResolutionOptions.Option option : photoResolutionOptions())
            choices.add(choice(option.id, option.label));
    }
    private static final String LEDGER_FILE = "best_spec_settled_v1";
    private static final String LEDGER_KEY = "settled";
    private static final String LEDGER_SEEDED = "seeded";
    private static final String PHOTO_LEDGER = "PHOTO", VIDEO_LEDGER = "VIDEO";
    private final VideoProfile PROFILE = VideoProfile.current();
    private SharedPreferences ledgerPrefs() {
        SharedPreferences ledger = context.getSharedPreferences(LEDGER_FILE, Context.MODE_PRIVATE);
        if (!ledger.getBoolean(LEDGER_SEEDED, false)) {
            // Resolutions stored before this feature are the user's choice and stay as they are.
            SharedPreferences stored = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences();
            java.util.Set<String> seeded = new java.util.HashSet<>();
            if (BestSpecDefaults.storedByUser(stored.getString(Key.KEY_VIDEO_RESOLUTION.mValue, null),
                    text(R.string.pref_video_resolution_default)))
                seeded.add(BestSpecDefaults.key(VIDEO_LEDGER, BestSpecDefaults.ANY_LENS));
            if (BestSpecDefaults.storedByUser(stored.getString(Key.KEY_PHOTO_RESOLUTION.mValue, null),
                    PhotoResolutionOptions.NATIVE))
                seeded.add(BestSpecDefaults.key(PHOTO_LEDGER, BestSpecDefaults.ANY_LENS));
            ledger.edit().putStringSet(LEDGER_KEY, seeded).putBoolean(LEDGER_SEEDED, true).apply();
        }
        return ledger;
    }

    private String ledgerMode() {
        return mode() == CameraMode.PHOTO ? PHOTO_LEDGER : video() && !rawVideo() ? VIDEO_LEDGER : null;
    }

    /** From now on the stored per-mode value is the user's; the best-spec default never reapplies. */
    void settleBestSpec() {
        String ledgerMode = ledgerMode();
        if (ledgerMode == null) return;
        SharedPreferences ledger = ledgerPrefs();
        java.util.Set<String> now = new java.util.HashSet<>(ledger.getStringSet(LEDGER_KEY, java.util.Set.of()));
        if (now.add(BestSpecDefaults.key(ledgerMode, PreferenceKeys.getCameraID())))
            ledger.edit().putStringSet(LEDGER_KEY, now).apply();
    }

    /**
     * Photo and Video start at the best spec the selected lens offers, once per mode and lens,
     * until the user picks something else.
     */
    void applyBestDefaults() {
        String ledgerMode = ledgerMode();
        CaptureController camera = fragment.captureController;
        if (ledgerMode == null || camera == null || characteristics() == null
                || !camera.canEditCaptureConfiguration() || camera.mIsRecordingVideo) return;
        String lens = PreferenceKeys.getCameraID();
        if (BestSpecDefaults.settled(ledgerPrefs().getStringSet(LEDGER_KEY, java.util.Set.of()),
                ledgerMode, lens)) return;
        if (ledgerMode.equals(PHOTO_LEDGER)) {
            if (camera.getAutomaticRawSize() == null) return;
            // Maximum-resolution streams use a different session and are selected explicitly.
            String best = BestSpecDefaults.bestPhoto(photoResolutionOptions().stream()
                    .filter(option -> !option.maxRes).collect(java.util.stream.Collectors.toList()));
            settleBestSpec();
            if (!best.equals(PreferenceKeys.getPhotoResolution())) select(Field.RESOLUTION, best);
            return;
        }
        if (PreferenceKeys.isVideoLab() || hyperlapse() || superSteady()
                || camera.getVideoModeCameraId() == null) return;
        List<String> resolutions = new ArrayList<>();
        for (Choice c : safeEntry(Field.RESOLUTION).choices) resolutions.add(c.value);
        resolutions.sort((a, b) -> VideoRules.pixels(b) - VideoRules.pixels(a));
        List<Integer> rates = new ArrayList<>();
        for (int rate : PROFILE.rates()) if (rate <= PROFILE.regularMax()) rates.add(rate);
        VideoPickResolver.Combo now = currentVideoCombo();
        VideoRules rules = rules();
        // A default has to be known to work; untried modes stay the user's choice.
        VideoPickResolver.Combo best = BestSpecDefaults.bestVideo(resolutions, rates, now, c -> {
            VideoRules.Ruling ruling = rules.evaluate(c);
            return !ruling.recordOnly() && (ruling.verdict() == VideoRules.Verdict.PROVEN
                    || ruling.verdict() == VideoRules.Verdict.LISTED);
        });
        settleBestSpec();
        if (best == null || best.equals(now)) return;
        applyVideo(camera, now, best, VideoPickResolver.Dimension.RESOLUTION,
                rules.evaluate(best), false, PreferenceKeys.isVideoBitrateAuto(), false);
        // A default is not a size change the next pick should undo.
        PhotonCamera.getSettingsManagerStatic().getDefaultPreferences().edit().remove(RESIZE_MEMORY).apply();
    }

    private VideoPickResolver.Combo currentVideoCombo() {
        String size = VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution())
                ? VideoCodecSupport.EIGHT_K_OUTPUT : PreferenceKeys.getVideoResolution();
        // Slow motion forces H.264; leaving it returns to the ordinary codec.
        if (slowMotion()) return new VideoPickResolver.Combo(size, fps(), "sdr8", "hevc", bitrate() / 1_000_000);
        return new VideoPickResolver.Combo(size, fps(),
                "sdr8".equals(color()) && PreferenceKeys.isVideoApv() ? "sdr10" : color(),
                PreferenceKeys.isVideoApv() ? "apv" : PreferenceKeys.isVideoHevc() ? "hevc" : "avc",
                bitrate() / 1_000_000);
    }
    private StreamConfigurationMap streams() {
        return characteristics() == null ? null
                : characteristics().get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    }

    List<Entry> entries() {
        List<Entry> result = new ArrayList<>();
        for (Field field : ModeChipPolicy.visible(mode(), hyperlapse(), superSteady(), slowMotion()))
            result.add(safeEntry(field));
        return result;
    }

    List<String> savedModeRestoreProblems(CameraMode expectedMode) {
        CameraMode current = mode();
        List<String> problems = new ArrayList<>();
        if (current != expectedMode) {
            problems.add(text(Field.PIPELINE.title) + " (" + current.name() + ")");
            return problems;
        }
        // The FORMAT chip has no APV entry; the codec chip owns it.
        boolean apv = current == CameraMode.VIDEO && PreferenceKeys.isVideoApv();
        requireSavedChoice(problems, Field.RESOLUTION);
        if (current != CameraMode.PANORAMA && !apv) requireSavedChoice(problems, Field.OUTPUT);
        // A DNG-only still has no developed image. Keep the dormant colour preference
        // for JPEG without treating its unavailable control as a failed RAW recall.
        if ((video() || rawVideo() || panorama() || PreferenceKeys.isSaveRaw() != 2))
            requireSavedChoice(problems, Field.COLOR);
        if (current != CameraMode.PANORAMA) requireSavedChoice(problems, Field.FPS);
        if (current == CameraMode.VIDEO) {
            // Stabilization is not checked: lenses differ (the ultra-wide has no optical
            // stabilizer) and the recording applies whatever this lens supports.
            requireSavedChoice(problems, Field.BITRATE);
        }
        if (current == CameraMode.VIDEO && PreferenceKeys.isHyperlapse())
            requireSavedChoice(problems, Field.HYPERLAPSE_SPEED);
        if (current == CameraMode.VIDEO && PreferenceKeys.isSuperSteady())
            requireSavedChoice(problems, Field.SUPER_STEADY_PRESET);
        if (current == CameraMode.PHOTO || current == CameraMode.NIGHT
                || current == CameraMode.PANORAMA) {
            String requested = PreferenceKeys.getPhotoResolution();
            PhotoResolutionOptions.Parsed parsed = PhotoResolutionOptions.parse(requested);
            if (!PhotoResolutionOptions.NATIVE.equals(parsed.sizeId) && !parsed.maxRes) {
                Size configured = fragment.captureController == null ? null
                        : fragment.captureController.getConfiguredRawSize();
                Size expected = Size.parseSize(parsed.sizeId);
                if (!expected.equals(configured)) {
                    problems.add(text(Field.RESOLUTION.title) + " (" + requested
                            + "; session uses " + (configured == null ? "none" : configured) + ")");
                }
            }
        }
        if (current == CameraMode.PHOTO || current == CameraMode.NIGHT) {
            if (PreferenceKeys.getIntervalCaptureCount() > 1) {
                int reason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getIntervalCaptureUnavailableReason();
                if (reason != 0) {
                    problems.add(text(Field.SEQUENCE.title) + " / " + text(Field.INTERVAL.title)
                            + " (" + PreferenceKeys.getIntervalCaptureCount() + " @ "
                            + PreferenceKeys.getIntervalCapturePeriodMillis() / 1000
                            + "s): " + text(reason));
                }
            }
            requireSavedChoice(problems, Field.TIMELAPSE);
        }
        return problems;
    }

    private void requireSavedChoice(List<String> problems, Field field) {
        String label = text(field.title);
        try {
            Entry entry = entry(field);
            boolean supported = entry.choices.stream()
                    .anyMatch(choice -> choice.value.equals(entry.value) && choice.enabled
                            && (choice.ruling == null ? !choice.conflict
                            : choice.ruling.verdict() != VideoRules.Verdict.CONFLICT));
            if (!supported) problems.add(label + " (" + entry.label() + ")");
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException error) {
            String detail = error.getMessage();
            problems.add(detail == null || detail.isEmpty() ? label : label + ": " + detail);
        }
    }

    private Entry safeEntry(Field field) {
        try {
            return entry(field);
        } catch (IllegalArgumentException | IllegalStateException | ClassCastException error) {
            Log.e("CameraQuickSettings", "Cannot establish quick-control capabilities: " + field, error);
            return new Entry(field, text(R.string.quick_unknown), text(R.string.quick_unavailable),
                    java.util.Collections.singletonList(new Choice("unknown", text(R.string.quick_unavailable), false)));
        }
    }

    Entry entry(Field field) {
        List<Choice> choices = new ArrayList<>();
        String value, detail = text(R.string.quick_settings_requested);
        switch (field) {
            case SEQUENCE:
                int intervalReason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getIntervalCaptureUnavailableReason();
                value = Integer.toString(PreferenceKeys.getIntervalCaptureCount());
                choices.add(choice("1", text(R.string.subject_controls_off)));
                for (int count : new int[]{2, 10, 30, 60, 120, 300})
                    choices.add(new Choice(Integer.toString(count),
                            context.getString(R.string.interval_capture_count, count), intervalReason == 0));
                detail = text(intervalReason == 0 ? R.string.interval_capture_detail : intervalReason);
                break;
            case ASTRO:
                value = PreferenceKeys.isAstrophotographyEnabled() ? "ON" : "OFF";
                choices.add(choice("OFF", text(R.string.quick_astro_off)));
                choices.add(choice("ON", text(R.string.quick_astro_on)));
                detail = text(R.string.quick_astro_detail);
                break;
            case HYPERLAPSE_SPEED:
                value = Integer.toString(PreferenceKeys.getHyperlapseSpeed());
                for (int speed : com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.allSpeeds())
                    choices.add(choice(Integer.toString(speed),
                            context.getString(speed == 2 ? R.string.hyperlapse_speed_2
                                    : speed == 4 ? R.string.hyperlapse_speed_4
                                    : speed == 8 ? R.string.hyperlapse_speed_8
                                    : speed == 16 ? R.string.hyperlapse_speed_16
                                    : speed == 30 ? R.string.hyperlapse_speed_30
                                    : speed == 60 ? R.string.hyperlapse_speed_60
                                    : R.string.hyperlapse_speed_120)));
                detail = text(R.string.hyperlapse_speed_detail);
                break;
            case SUPER_STEADY_PRESET:
                value = PreferenceKeys.getSuperSteadyPreset();
                choices.add(new Choice(
                        SuperSteadyCaptureSpec.HIKE_RUN_PRESET,
                        text(R.string.super_steady_hike_run),
                        rules().evaluate(new VideoPickResolver.Combo(SuperSteadyCaptureSpec.SOURCE_SIZE.toString(),
                                SuperSteadyCaptureSpec.FRAMES_PER_SECOND, "sdr8", "hevc", bitrate() / 1_000_000)).verdict()
                                != VideoRules.Verdict.CONFLICT));
                detail = text(R.string.super_steady_preset_detail);
                break;
            case INTERVAL:
                int periodReason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getIntervalCaptureUnavailableReason();
                value = Long.toString(PreferenceKeys.getIntervalCapturePeriodMillis() / 1000);
                for (int seconds : new int[]{1, 5, 10, 30, 60, 300})
                    choices.add(new Choice(Integer.toString(seconds),
                            context.getString(R.string.interval_capture_period, seconds),
                            periodReason == 0 && PreferenceKeys.getIntervalCaptureCount() > 1));
                detail = text(periodReason == 0 ? R.string.interval_capture_detail : periodReason);
                break;
            case TIMELAPSE:
                value = PreferenceKeys.isTimelapseMovie() ? "1" : "0";
                boolean timelapseAvailable = PreferenceKeys.getIntervalCaptureCount() > 1
                        && fragment.captureController != null
                        && fragment.captureController.getIntervalCaptureUnavailableReason() == 0;
                if (timelapseAvailable) {
                    try {
                        CameraUIController.timelapseSpec(mode());
                    } catch (IllegalArgumentException | IllegalStateException
                             | ArithmeticException | ClassCastException error) {
                        timelapseAvailable = false;
                    }
                }
                choices.add(choice("0", text(R.string.quick_timelapse_stills)));
                choices.add(new Choice("1", text(R.string.quick_timelapse_movie_on),
                        timelapseAvailable));
                detail = text(R.string.quick_timelapse_detail);
                break;
            case SUBJECT:
                int reason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getSubjectFocusUnavailableReason();
                value = PreferenceKeys.isTappedSubjectFocus() ? PreferenceKeys.getSubjectFocusTarget().name() : "OFF";
                choices.add(choice("OFF", text(R.string.subject_controls_off)));
                choices.add(new Choice("BODY", text(R.string.subject_controls_body), reason == 0));
                choices.add(new Choice("AUTO_BODY", text(R.string.subject_controls_auto_body), reason == 0));
                choices.add(new Choice("FACE", text(R.string.subject_controls_face), reason == 0));
                choices.add(new Choice("EYE", text(R.string.subject_controls_eye), reason == 0));
                choices.add(new Choice("AUTO_FACE", text(R.string.subject_controls_auto_face), reason == 0));
                choices.add(new Choice("AUTO_EYE", text(R.string.subject_controls_auto_eye), reason == 0));
                detail = text(reason == 0 ? R.string.subject_controls_tap : reason);
                break;
            case RESPONSE:
                value = PreferenceKeys.getSubjectFocusResponse().name();
                int responseReason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getSubjectFocusUnavailableReason();
                boolean responseAvailable = PreferenceKeys.isTappedSubjectFocus() && responseReason == 0;
                choices.add(new Choice("SLOW", text(R.string.subject_response_slow), responseAvailable));
                choices.add(new Choice("NORMAL", text(R.string.subject_response_normal), responseAvailable));
                choices.add(new Choice("FAST", text(R.string.subject_response_fast), responseAvailable));
                detail = text(responseReason != 0 ? responseReason : R.string.subject_response_detail);
                break;
            case PIPELINE:
                CameraMode[] modes = CameraUIViewImpl.videoFamily(mode())
                        ? new CameraMode[]{CameraMode.VIDEO, CameraMode.RAWVIDEO}
                        : new CameraMode[]{CameraMode.PHOTO, CameraMode.PANORAMA,
                        CameraMode.NIGHT, CameraMode.MOTION, CameraMode.UNLIMITED};
                for (CameraMode item : modes) choices.add(choice(item.name(), owner.modeName(item)));
                value = mode().name();
                break;
            case RESOLUTION:
                if (rawVideo()) {
                    value = PreferenceKeys.isRawVideoDownscale4x() ? "quarter" : "native";
                    choices.add(choice("native", text(R.string.quick_native)));
                    choices.add(choice("quarter", text(R.string.rawvideo_downscale_4x)));
                } else if (video()) {
                    value = PreferenceKeys.getVideoResolution();
                    // Slow motion records at the size this lens offers for the chosen rate.
                    if (PreferenceKeys.isVideoLabSlowMotion() && !PreferenceKeys.isVideoLabRegularSlowMotion()
                            && fragment.captureController != null) {
                        VideoModeSupport.HighSpeedRange route = VideoModeSupport.slowMotionRoute(
                                VideoModeSupport.constrainedHighSpeedRanges(
                                        fragment.captureController.getVideoModeCharacteristics()),
                                Integer.parseInt(PreferenceKeys.getVideoLabFps()));
                        if (route != null) value = route.size().toString();
                    }
                    for (String size : videoSizes()) {
                        choices.add(choice(size, size));
                    }
                } else if (panorama()) {
                    value = "jpeg0";
                    choices.add(choice("jpeg0", "JPEG"));
                } else {
                    if (mode() != CameraMode.UNLIMITED) {
                        photoResolutionChoices(choices);
                        value = PhotoResolutionOptions.combine(
                                PreferenceKeys.getPhotoResolution(), PreferenceKeys.isAspect169On());
                        detail = text(R.string.photo_resolution_summary);
                        break;
                    }
                    value = "native";
                    choices.add(choice("native", text(R.string.quick_native)));
                    StreamConfigurationMap map = streams();
                    Size[] sizes = map == null || fragment.captureController == null ? null
                            : map.getOutputSizes(fragment.captureController.getCaptureFormat());
                    if (mode() != CameraMode.UNLIMITED && sizes != null) {
                        sizes = sizes.clone();
                        Arrays.sort(sizes, Comparator.comparingLong(s -> -(long) s.getWidth() * s.getHeight()));
                        for (Size size : sizes) choices.add(choice(size.toString(), size.toString()));
                    }
                }
                break;
            case OUTPUT:
                if (rawVideo()) {
                    value = PreferenceKeys.getRawVideoContainer();
                    choices.add(choice(PreferenceKeys.CONTAINER_DNG, text(R.string.rawvideo_container_dng)));
                    choices.add(choice(PreferenceKeys.CONTAINER_ZIP, text(R.string.rawvideo_container_zip)));
                    choices.add(choice(PreferenceKeys.CONTAINER_MCRAW, text(R.string.rawvideo_container_mcraw)));
                } else if (video()) {
                    value = PreferenceKeys.isVideoHevc() ? "hevc" : "avc";
                    choices.add(choice("avc", "AVC / H.264"));
                    choices.add(choice("hevc", "HEVC / H.265"));
                } else {
                    value = PreferenceKeys.isSaveRaw() == 2 ? "jpeg2"
                            : (PreferenceKeys.isHeicSave() ? "heic" : "jpeg") + PreferenceKeys.isSaveRaw();
                    // The large sizes save one file type whatever the setting says; show that one.
                    String size = PreferenceKeys.getPhotoResolution();
                    if (PhotoResolutionOptions.requiresDng(size)) value = "jpeg2";
                    else if (PhotoResolutionOptions.parse(size).maxRes
                            && !com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard
                                    .binsMaximumStillFromFullRaw(PreferenceKeys.getCameraID(), size))
                        value = "jpeg0";
                    boolean raw = fragment.captureController != null
                            && fragment.captureController.getCaptureFormat() == CaptureController.RAW_FORMAT;
                    choices.add(choice("jpeg0", "JPEG"));
                    choices.add(new Choice("jpeg1", "RAW + JPEG", raw));
                    choices.add(new Choice("jpeg2", "RAW", raw));
                    boolean heic = HeicSupport.isHeicEncodeSupported();
                    choices.add(new Choice("heic0", "HEIC", heic));
                    choices.add(new Choice("heic1", "RAW + HEIC", raw && heic));
                    // TODO: 10-bit HEIC needs a P010/HEIC_ULTRAHDR encode path; the HEIC saver is 8-bit only.
                }
                break;
            case COLOR:
                if (rawVideo()) {
                    value = "raw";
                    choices.add(choice("raw", "Sensor RAW"));
                    detail = text(R.string.quick_raw_color);
                } else if (video()) {
                    value = color();
                    // APV is always 10-bit 4:2:2, so the chip must agree with BIT DEPTH.
                    if ("sdr8".equals(value) && PreferenceKeys.isVideoApv()) value = "sdr10";
                    for (int index = PROFILE.colors().size() - 1; index >= 0; index--) {
                        String color = PROFILE.colors().get(index);
                        choices.add(choice(color, videoColorLabel(color)));
                    }
                    choices.add(new Choice("olog2", "O-Log2 (unavailable)", false));
                    detail += "\n" + text(R.string.quick_olog_unavailable);
                } else {
                    value = Integer.toString(PreferenceKeys.getColorMethodValue());
                    String[] labels = context.getResources().getStringArray(R.array.colorset_entries);
                    String[] values = context.getResources().getStringArray(R.array.colorset_entryValues);
                    for (int i = 0; i < values.length; i++) choices.add(new Choice(values[i], labels[i],
                            panorama() || PreferenceKeys.isSaveRaw() != 2));
                    detail = text(R.string.quick_photo_color);
                }
                break;
            case FPS:
                value = video() && PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabFps()
                        : Integer.toString(!video() && PreferenceKeys.getFpsMode() >= 4 ? 0 : PreferenceKeys.getFpsMode());
                if (video() && exactRecorder()) {
                    for (int index = PROFILE.rates().size() - 1; index >= 0; index--) {
                        int rate = PROFILE.rates().get(index);
                        if (VideoModeSupport.offered(rate)) choices.add(choice(Integer.toString(rate), rate + " fps"));
                    }
                } else {
                    choices.add(choice("0", "Auto"));
                    for (int i = 1; i < (video() ? VideoModeSupport.modeCount() : 4); i++) {
                        int rate = VideoModeSupport.fpsForMode(i);
                        if (video() && (!PROFILE.rates().contains(rate) || !VideoModeSupport.offered(rate))) continue;
                        choices.add(new Choice(Integer.toString(i), rate + " fps", video() || advertisedFps(rate)));
                    }
                    if (!rawVideo() && !video()) detail = text(R.string.quick_preview_fps);
                }
                    if (video()) {
                        java.util.List<VideoModeSupport.HighSpeedRange> hs =
                                VideoModeSupport.constrainedHighSpeedRanges(characteristics());
                        for (int i = PROFILE.slowMotion().size() - 1; i >= 0; i--) {
                            int rate = PROFILE.slowMotion().get(i).fps();
                            if (com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked())
                                continue;
                            boolean ok = VideoModeSupport.slowMotionRoute(hs, rate) != null;
                            // 480 exists only where the OS lists it; do not show a dead entry elsewhere.
                            if (!ok && rate > VideoModeSupport.SLOW_MOTION_CAPTURE_FPS) continue;
                            choices.add(new Choice("slow" + rate, rate + " fps slow-mo"
                                    + (ok ? "" : " (not on this lens)"), ok));
                        }
                        if (PreferenceKeys.isVideoLabSlowMotion())
                            value = VideoModeSupport.fpsChipValue(true,
                                    !com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked(),
                                    PreferenceKeys.getVideoLabFps());
                    }
                break;
            case ASPECT:
                if (video()) {
                    value = VideoFraming.aspect(PreferenceKeys.getVideoResolution());
                    choices.add(new Choice("full", "Full frame (4:3)", true));
                    choices.add(new Choice("wide", "16:9", true));
                    choices.add(new Choice("scope", "Scope 2.39:1", true));
                    detail = text(R.string.quick_video_native_aspect);
                } else {
                    value = rawVideo() ? (PreferenceKeys.isRawVideoCrop169() ? "wide" : "native")
                            : (PreferenceKeys.isAspect169On() ? "wide" : "native");
                    choices.add(new Choice("native", text(R.string.quick_native), true));
                    choices.add(new Choice("wide", "16:9", true));
                }
                break;
            case FOCUS:
                value = Integer.toString(video() ? PreferenceKeys.getVideoAfMode() : PreferenceKeys.getAfMode());
                int[] available = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                for (int af : new int[]{CaptureRequest.CONTROL_AF_MODE_AUTO,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO})
                    choices.add(new Choice(Integer.toString(af), focusLabel(af), contains(available, af)));
                detail = text(R.string.quick_focus_detail);
                break;
            case AF_AREA:
                value = FocusSettings.menuValue(PreferenceKeys.getAfRegionPolicy(), PreferenceKeys.getAfSubject());
                Integer maximum = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
                choices.add(choice("auto", text(R.string.quick_auto_area)));
                choices.add(new Choice("wide", text(R.string.quick_wide_area), maximum != null && maximum >= 1));
                choices.add(new Choice("zone", text(R.string.quick_zone_area), maximum != null && maximum >= 1));
                choices.add(new Choice("center", text(R.string.quick_center_area), maximum != null && maximum >= 1));
                choices.add(new Choice("spot", text(R.string.quick_spot_area), maximum != null && maximum >= 1));
                choices.add(choice("legacy", text(R.string.quick_legacy_area)));
                choices.add(new Choice("person", text(R.string.quick_person_eye_area), maximum != null && maximum >= 1));
                detail = text(R.string.quick_af_area_detail);
                break;
            case METERING:
                value = Integer.toString(PreferenceKeys.getAeMeteringStd());
                Integer aeRegions = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE);
                boolean canMeter = aeRegions != null && aeRegions > 0;
                choices.add(choice("-1", text(R.string.ae_metering_off)));
                choices.add(new Choice("0", text(R.string.ae_metering_center), canMeter));
                choices.add(new Choice("1", text(R.string.ae_metering_average), canMeter));
                choices.add(new Choice("2", text(R.string.ae_metering_spot), canMeter));
                break;
            case BRACKET:
                value = Integer.toString(PreferenceKeys.getBracketingMode());
                choices.add(choice("0", text(R.string.bracketing_off)));
                choices.add(choice("1", text(R.string.bracketing_normal)));
                choices.add(choice("2", text(R.string.bracketing_high)));
                break;
            case FRAMES: {
                value = PreferenceKeys.getStillFrames();
                // Report what the next shot really takes: a maximum-resolution or Ultra HDR photo
                // is one frame, or three to five when bracketed.
                if (mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave()) value = "1";
                else if (maxResolutionPhoto()) value = PreferenceKeys.getBracketingMode() > 0
                        ? Integer.toString(EvBracket.hiResFrames(StillFrameOptions.parse(value))) : "1";
                long pixels = stillPixels();
                long frameNs = stillFrameDurationNs();
                long exposureNs = fragment.captureController == null ? 0
                        : fragment.captureController.mPreviewExposureTime;
                if (mode() != CameraMode.PHOTO)
                    choices.add(choice(StillFrameOptions.AUTO, text(R.string.quick_frames_auto)));
                int[] counts = StillFrameOptions.counts(mode());
                int saved = StillFrameOptions.parse(value);
                if (saved > 0 && Arrays.stream(counts).noneMatch(n -> n == saved)) {
                    counts = Arrays.copyOf(counts, counts.length + 1);
                    counts[counts.length - 1] = saved;
                    Arrays.sort(counts);
                }
                for (int n : counts) {
                    String estimate = StillFrameOptions.formatEstimate(
                            StillFrameOptions.estimateNanos(n, frameNs, exposureNs));
                    Choice c = choice(Integer.toString(n), n + (estimate.isEmpty() ? "" : " \u00b7 " + estimate)
                            + (n > 1 ? " \u00b7 " + text(R.string.quick_hold_still) : "")
                            + (StillFrameOptions.exceedsCap(n, pixels) ? " \u26a0" : ""));
                    c.conflict = StillFrameOptions.exceedsCap(n, pixels);
                    choices.add(c);
                }
                detail = text(R.string.quick_frames_detail);
                break;
            }
            case RANGE:
                value = mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave() ? ULTRA_HDR : SDR;
                choices.add(choice(SDR, "SDR"));
                if (mode() == CameraMode.PHOTO
                        && CaptureController.ultraHdrSizes(characteristics()).length > 0) {
                    choices.add(choice(ULTRA_HDR, text(R.string.quick_ultra_hdr)));
                }
                break;
            case STABILIZATION:
                if (!video() && !rawVideo()) {
                    value = PreferenceKeys.getPhotoStabilization(mode());
                    choices.add(choice(PhotoStabilization.ON, text(R.string.quick_steady_on)));
                    choices.add(choice(PhotoStabilization.AUTO, text(R.string.quick_steady_auto)));
                    choices.add(choice(PhotoStabilization.OFF, text(R.string.quick_steady_off)));
                    detail = text(R.string.quick_steady_detail);
                    break;
                }
                value = video() ? Integer.toString(PreferenceKeys.getVideoStabilization()) : "n/a";
                int[] eis = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
                Integer facing = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.LENS_FACING);
                Integer tsSource = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
                choices.add(new Choice("0", text(R.string.off), video()));
                choices.add(new Choice("1", text(R.string.eis_standard), video()
                        && contains(eis, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)));
                choices.add(new Choice("2", text(R.string.eis_super_steady), video() && !rawVideo()
                        && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK
                        && tsSource != null
                        && tsSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME));
                choices.add(new Choice("3", text(R.string.eis_horizon_lock), video() && !rawVideo()
                        && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK
                        && tsSource != null
                        && tsSource == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME));
                choices.add(new Choice("4", text(R.string.eis_auto_frame), video() && !rawVideo()));
                choices.add(new Choice("5", text(R.string.eis_optical), video() && !rawVideo()
                        && fragment.captureController != null
                        && fragment.captureController.hasConfirmedOpticalStabilization()));
                if (!video()) choices.add(new Choice("n/a", text(R.string.quick_raw_color), false));
                break;
            case BITRATE:
                value = !video() ? "raw" : PreferenceKeys.isVideoBitrateAuto() && !PreferenceKeys.isVideoLab()
                        ? "0" : Integer.toString(bitrate() / 1_000_000);
                if (video() && !PreferenceKeys.isVideoLab())
                    choices.add(new Choice("0", "Auto (" + PreferenceKeys.getVideoBitrateMbps() + " Mbit/s)", true));
                if (video()) {
                    int selected = Integer.parseInt(value);
                    // Encoder clamping can persist a supported rate between the preset steps.
                    for (int mbps : java.util.stream.IntStream.concat(PROFILE.bitrates().stream().mapToInt(Integer::intValue), java.util.stream.IntStream.of(selected))
                            .filter(rate -> rate > 0).distinct().sorted().toArray()) {
                        choices.add(choice(Integer.toString(mbps), mbps + " Mbit/s"));
                    }
                } else choices.add(choice("raw", "Lossless RAW"));
                break;
            case SCREEN_OFF:
                value = video() && PreferenceKeys.isVideoScreenOffRecording() ? "1" : "0";
                choices.add(new Choice("0", text(R.string.quick_screen_off_recording_off),
                        video()));
                choices.add(new Choice("1", text(R.string.quick_screen_off_recording_on),
                        video() && ScreenOffRecordingLease.canRequest(
                                context, !PreferenceKeys.isVideoLabSlowMotion())));
                detail = text(R.string.quick_screen_off_recording_detail);
                break;
            default: throw new IllegalArgumentException("Unknown quick control");
        }
        if (video() && (field == Field.RESOLUTION || field == Field.FPS || field == Field.COLOR
                || field == Field.OUTPUT || field == Field.BITRATE)) {
            detail += "\n" + text(R.string.quick_verified_video_detail);
            if (PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoLabSlowMotion())
                detail = text(R.string.video_lab_slow_motion_detail) + "\n" + detail;
            else if (PreferenceKeys.isVideoLabRecordOnlyHdr())
                detail = text(R.string.video_lab_record_only_hdr) + "\n" + detail;
            else if (field == Field.COLOR && recordedWithoutPreview("hlg10"))
                detail = text(R.string.quick_recorder_only_hdr_available) + "\n" + detail;
        }
        if (video() && !rawVideo() && (field == Field.RESOLUTION || field == Field.FPS
                || field == Field.COLOR || field == Field.OUTPUT || field == Field.BITRATE)) {
            for (Choice c : choices) {
                if (!c.enabled || c.value.startsWith("slow")) continue;
                c.ruling = rules().evaluate(VideoPickResolver.with(currentVideoCombo(), dimension(field), picked(field, c.value)));
                c.conflict = !c.ruling.direct() || c.ruling.recordOnly() && !PreferenceKeys.isVideoLabRecordOnlyHdr();
            }
        }
        return new Entry(field, value == null ? text(R.string.quick_unknown) : value, detail, choices);
    }

    private static VideoPickResolver.Dimension dimension(Field field) {
        switch (field) {
            case RESOLUTION: return VideoPickResolver.Dimension.RESOLUTION;
            case FPS: return VideoPickResolver.Dimension.FPS;
            case COLOR: return VideoPickResolver.Dimension.COLOR;
            case OUTPUT: return VideoPickResolver.Dimension.CODEC;
            case BITRATE: return VideoPickResolver.Dimension.BITRATE;
            default: return null;
        }
    }

    /** True while frame rates are stored as exact values rather than as menu indices. */
    private static boolean exactRecorder() {
        return PreferenceKeys.isVideoLab() && !PreferenceKeys.isVideoLabSlowMotion();
    }

    /** The setting a menu value stands for. */
    private Object picked(Field field, String value) {
        int number;
        switch (field) {
            case FPS:
                number = Integer.parseInt(value);
                int rate = exactRecorder() ? number : VideoModeSupport.fpsForMode(number);
                return rate == 0 ? PROFILE.defaultFps() : rate;
            case BITRATE:
                number = Integer.parseInt(value);
                return number == 0 ? bitrate() / 1_000_000 : number;
            default: return value;
        }
    }

    private static String measuredLens(CaptureController camera) {
        String member = camera.seamlessVideoLensId();
        if (member != null) return member;
        return camera.isDirectVideoCameraRoute() ? camera.getVideoModeCameraId() : null;
    }

    private VideoRules rules() {
        CaptureController camera = fragment.captureController;
        return new VideoRules(PROFILE, Build.FINGERPRINT, camera == null ? null : measuredLens(camera),
                new VideoRules.Facts() {
                    @Override public boolean listed(VideoPickResolver.Combo c, boolean recordOnly) {
                        return advertised(c, recordOnly);
                    }
                    @Override public boolean probeFailed(VideoPickResolver.Combo c) {
                        return com.particlesdevs.photoncamera.probe.ProbeGate.blockedNow(
                                context, c.resolution, c.fps, c.codec, VideoRules.hdr(c.color));
                    }
                });
    }

    private boolean recordedWithoutPreview(String color) {
        CaptureController camera = fragment.captureController;
        return camera != null && PROFILE.evidence(Build.FINGERPRINT, measuredLens(camera),
                PreferenceKeys.getVideoResolution(), fps(), "hevc", color, true, bitrate())
                == VideoProfile.Evidence.SUPPORTED;
    }

    boolean select(Field field, String value) {
        if (field == Field.RESOLUTION || field == Field.FPS) settleBestSpec();
        CaptureController camera = fragment.captureController;
        if (camera == null) {
            PhotonCamera.showToast(R.string.quick_busy);
            return false;
        }
        synchronized (camera.getPreviewRequestLock()) {
            if (field == Field.BITRATE && "0".equals(value) && video() && !PreferenceKeys.isVideoLab()) {
                PreferenceKeys.setVideoBitrateMbps(0);
                camera.clearVideoStartFailures();
                PhotonCamera.getSettings().loadCache();
                camera.beginPreviewModeChange();
                camera.restartCamera();
                owner.refreshCaptureSettings();
                return true;
            }
            return selectOwned(camera, field, value);
        }
    }

    private final PendingSelection<Field> pending = new PendingSelection<>();
    private final android.os.Handler pendingHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable pendingRetry = new Runnable() {
        @Override public void run() {
            CaptureController camera = fragment.captureController;
            if (camera == null) { pending.clear(); return; }
            if (pending.poll(new PendingSelection.Env<Field>() {
                @Override public boolean idle() { return camera.canEditCaptureConfiguration(); }
                @Override public boolean recording() { return camera.mIsRecordingVideo; }
                @Override public void apply(Field f, String v) { select(f, v); }
                @Override public void failed(boolean rec) {
                    PhotonCamera.showToast(rec ? R.string.quick_stop_recording : R.string.quick_busy);
                }
            })) pendingHandler.postDelayed(this, 150);
        }
    };

    /** A change requested while the session reconfigures is applied once idle; the latest request wins. */
    private void deferSelection(Field field, String value) {
        pickRetry.cancel();
        pending.queue(field, value);
        pendingHandler.removeCallbacks(pendingRetry);
        pendingHandler.postDelayed(pendingRetry, 150);
    }

    /** Auto-adjustment notes from one change, shown as a single notice. */
    private final java.util.List<String> notices = new java.util.ArrayList<>();
    private boolean confirmedConflict;
    private final java.util.List<String> infoNotices = new java.util.ArrayList<>();

    private boolean selectOwned(CaptureController camera, Field field, String value) {
        final String pickedValue = value;
        notices.clear();
        infoNotices.clear();
        if (!camera.canEditCaptureConfiguration()) {
            if (camera.mIsRecordingVideo) PhotonCamera.showToast(R.string.quick_stop_recording);
            else deferSelection(field, value);
            return false;
        }
        pending.clear();
        pickRetry.cancel();
        Entry entry = safeEntry(field);
        Choice selected = null;
        for (Choice choice : entry.choices) if (choice.value.equals(value)) selected = choice;
        if (field == Field.AF_AREA && selected != null && !selected.enabled) {
            ConflictConfirm.ask(selected.label + " isn’t supported by this lens. Switch to Auto area instead?",
                    () -> select(Field.AF_AREA, "auto"));
            return false;
        }
        if (selected == null || !selected.enabled) {
            Log.w("CameraQuickSettings", "Rejected unsupported quick setting: " + field);
            PhotonCamera.showToast(R.string.quick_unavailable);
            return false;
        }
        if (value.equals(entry.value)) return true;
        if (video() && field == Field.FPS && value.startsWith("slow")) {
            if (com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked()) {
                int fallback = VideoRules.capFps(PROFILE, PreferenceKeys.getVideoResolution(),
                        currentVideoCombo().codec, PROFILE.regularMax());
                ConflictConfirm.ask(value.substring(4) + " fps cannot use this phone’s high-speed camera session. Use regular video at "
                        + fallback + " fps instead?", () -> pickVideo(VideoPickResolver.Dimension.FPS, fallback));
                return false;
            }
            if (selected.conflict) {
                PhotonCamera.showToast(R.string.quick_unavailable);
                return false;
            }
        }
        if (field == Field.RESOLUTION && mode() == CameraMode.PHOTO
                && com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard
                        .hasKnownMaximumStillFailure(PreferenceKeys.getCameraID(), value)) {
            ConflictConfirm.ask(text(R.string.photo_max_capture_provider_failure),
                    text(R.string.photo_use_standard_resolution),
                    () -> select(Field.RESOLUTION, PhotoResolutionOptions.NATIVE));
            return false;
        }
        if (field == Field.RESOLUTION && PhotoResolutionOptions.requiresDng(value) && !confirmedConflict) {
            SharedPreferences prefs = context.getSharedPreferences("photo_format_notices", Context.MODE_PRIVATE);
            if (!prefs.getBoolean("skip_max_raw_notice", false)) {
                var checkbox = new android.widget.CheckBox(context);
                checkbox.setText(R.string.photo_max_raw_skip_notice);
                new android.app.AlertDialog.Builder(context)
                        .setTitle(R.string.photo_max_raw_title)
                        .setMessage(R.string.photo_max_raw_message)
                        .setView(checkbox)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(android.R.string.ok, (dialog, button) -> {
                            confirmedConflict = true;
                            try {
                                if (select(field, pickedValue) && checkbox.isChecked()) {
                                    prefs.edit().putBoolean("skip_max_raw_notice", true).apply();
                                }
                            } finally {
                                confirmedConflict = false;
                            }
                        }).show();
                return false;
            }
        }
        if (video() && field == Field.ASPECT) {
            String target = videoResolutionForAspect(value);
            if (target == null) {
                PhotonCamera.showToast(R.string.quick_unavailable);
                return false;
            }
            return selectOwned(camera, Field.RESOLUTION, target);
        }
        if (field == Field.ASPECT && (mode() == CameraMode.PHOTO || mode() == CameraMode.NIGHT)) {
            String current = PreferenceKeys.getPhotoResolution();
            var target = PhotoResolutionOptions.forAspect(photoResolutionOptions(), current, "wide".equals(value));
            if (target == null) {
                PhotonCamera.showToast(R.string.quick_unavailable);
                return false;
            }
            if (PhotoResolutionOptions.parse(current).maxRes && !confirmedConflict) {
                ConflictConfirm.ask("Maximum resolution uses the native frame. Switch to " + target.label + "?",
                        () -> select(Field.RESOLUTION, target.id));
                return false;
            }
            if (!current.equals(target.id)) return selectOwned(camera, Field.RESOLUTION, target.id);
        }
        if (video() && dimension(field) != null && !value.startsWith("slow"))
            return pickVideo(camera, dimension(field), picked(field, value), field == Field.FPS && "0".equals(value));
        if (field == Field.PIPELINE) return owner.selectMoreMode(CameraMode.valueOf(value));
        if (field == Field.FRAMES) return selectFrames(field, pickedValue);
        if (field == Field.STABILIZATION && !video() && !rawVideo()) {
            PreferenceKeys.setPhotoStabilization(mode(), value);
            camera.applyPhotoStabilization();
            owner.refreshCaptureSettings();
            return true;
        }
        Map<Key, String> changes = new LinkedHashMap<>();
        switch (field) {
            case SEQUENCE:
                changes.put(Key.KEY_INTERVAL_CAPTURE_COUNT, value);
                if ("1".equals(value)) changes.put(Key.KEY_TIMELAPSE_MOVIE, "0");
                break;
            case INTERVAL:
                changes.put(Key.KEY_INTERVAL_CAPTURE_PERIOD, value);
                break;
            case TIMELAPSE:
                changes.put(Key.KEY_TIMELAPSE_MOVIE, "1".equals(value) ? "1" : "0");
                break;
            case ASTRO:
                changes.put(Key.KEY_ASTROPHOTOGRAPHY, "ON".equals(value) ? "1" : "0");
                break;
            case SUBJECT:
                changes.put(Key.KEY_TAPPED_SUBJECT_FOCUS, "OFF".equals(value) ? "0" : "1");
                if (!"OFF".equals(value)) changes.put(Key.KEY_SUBJECT_FOCUS_TARGET, value);
                break;
            case RESPONSE:
                changes.put(Key.KEY_SUBJECT_FOCUS_RESPONSE, value);
                break;
            case RESOLUTION:
                if (PhotoResolutionOptions.requiresDng(value)) {
                    changes.put(Key.KEY_SAVE_RAW, "2");
                    changes.put(Key.KEY_SAVE_HEIC, "0");
                } else if (PhotoResolutionOptions.parse(value).maxRes && !video()
                        && !com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard
                                .binsMaximumStillFromFullRaw(PreferenceKeys.getCameraID(), value)
                        && (PreferenceKeys.isSaveRaw() != 0 || PreferenceKeys.isHeicSave())) {
                    infoNotices.add(text(R.string.photo_max_jpeg_format));
                    changes.put(Key.KEY_SAVE_RAW, "0");
                    changes.put(Key.KEY_SAVE_HEIC, "0");
                } else if (!video() && PhotoResolutionOptions.requiresDng(PreferenceKeys.getPhotoResolution())
                        && PreferenceKeys.isSaveRaw() == 2) {
                    // RAW only was forced by the size being left; do not let it stick.
                    changes.put(Key.KEY_SAVE_RAW, "1");
                }
                if (mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave()
                        && !UltraHdrOutput.compatible(value, CaptureController.ultraHdrSizes(characteristics()))) {
                    infoNotices.add(context.getString(R.string.quick_ultra_hdr_off, selected.label));
                    changes.put(Key.KEY_SAVE_ULTRA_HDR, "0");
                }
                if (!rawVideo() && !video() && !panorama() && mode() != CameraMode.UNLIMITED) {
                    changes.put(Key.KEY_WIDE169, PhotoResolutionOptions.impliesWide169(value) ? "1" : "0");
                }
                changes.put(rawVideo() ? Key.KEY_RAWVIDEO_DOWNSCALE_4X
                        : Key.KEY_PHOTO_RESOLUTION,
                        rawVideo() ? ("quarter".equals(value) ? "1" : "0") : value);
                break;
            case RANGE:
                if (ULTRA_HDR.equals(value)) {
                    String resolution = PreferenceKeys.getPhotoResolution();
                    int[][] jpegR = CaptureController.ultraHdrSizes(characteristics());
                    if (!UltraHdrOutput.compatible(resolution, jpegR)) {
                        List<String> offered = new ArrayList<>();
                        for (PhotoResolutionOptions.Option option : photoResolutionOptions()) offered.add(option.id);
                        String target = UltraHdrOutput.compatibleResolution(resolution, jpegR, offered);
                        int[] big = UltraHdrOutput.largest(jpegR);
                        infoNotices.add(context.getString(R.string.quick_ultra_hdr_resolution,
                                big[0] + "\u00d7" + big[1]));
                        changes.put(Key.KEY_PHOTO_RESOLUTION, target);
                        changes.put(Key.KEY_WIDE169, PhotoResolutionOptions.impliesWide169(target) ? "1" : "0");
                    }
                    changes.put(Key.KEY_SAVE_ULTRA_HDR, "1");
                    changes.put(Key.KEY_SAVE_HEIC, "0");
                    changes.put(Key.KEY_SAVE_RAW, "0");
                    if (PreferenceKeys.getBracketingMode() > 0) {
                        infoNotices.add(text(R.string.quick_range_bracket_off));
                        changes.put(Key.KEY_BRACKETING_MODE, "0");
                    }
                } else changes.put(Key.KEY_SAVE_ULTRA_HDR, "0");
                break;
            case OUTPUT:
                if (rawVideo()) changes.put(Key.KEY_RAWVIDEO_CONTAINER, value);
                else {
                    if (mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave())
                        infoNotices.add(text(R.string.quick_format_range_sdr));
                    changes.put(Key.KEY_SAVE_ULTRA_HDR, "0");
                    String resolution = PreferenceKeys.getPhotoResolution();
                    if (mode() == CameraMode.PHOTO && PhotoResolutionOptions.parse(resolution).maxRes
                            && !com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard
                                    .binsMaximumStillFromFullRaw(PreferenceKeys.getCameraID(), resolution)
                            && !(PhotoResolutionOptions.requiresDng(resolution) ? "jpeg2" : "jpeg0").equals(value)) {
                        infoNotices.add(text(R.string.photo_max_format_exit));
                        changes.put(Key.KEY_PHOTO_RESOLUTION, PhotoResolutionOptions.NATIVE);
                    }
                    changes.put(Key.KEY_SAVE_HEIC, value.startsWith("heic") ? "1" : "0");
                    changes.put(Key.KEY_SAVE_RAW, value.substring(4));
                }
                break;
            case COLOR:
                changes.put(Key.KEY_COLOR_METHOD, value);
                break;
            case FPS:
                if (value.startsWith("slow")) {
                    VideoModeSupport.HighSpeedRange route = VideoModeSupport.slowMotionRoute(
                            VideoModeSupport.constrainedHighSpeedRanges(characteristics()),
                            Integer.parseInt(value.substring(4)));
                    if (route == null) {
                        PhotonCamera.showToast(R.string.quick_unavailable);
                        return false;
                    }
                    com.particlesdevs.photoncamera.processing.encoder.VideoLab.Preset p =
                            com.particlesdevs.photoncamera.processing.encoder.VideoLab.requirePreset(
                                    VideoModeSupport.slowMotionPreset(route));
                    changes.put(Key.KEY_VIDEO_LAB, "1");
                    changes.put(Key.KEY_VIDEO_HEVC, "0");
                    changes.put(Key.KEY_VIDEO_APV, "0");
                    changes.put(Key.KEY_VIDEO_RESOLUTION, p.resolution);
                    changes.put(Key.KEY_VIDEO_LAB_FPS, p.fps);
                    changes.put(Key.KEY_VIDEO_BITRATE, p.mbps);
                    changes.put(Key.KEY_VIDEO_LAB_COLOR, p.color);
                    changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, p.recordOnlyHdr ? "1" : "0");
                    changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "1");
                    changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                    changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
                    changes.put(Key.KEY_VIDEO_HDR_SESSION_TYPE, "0");
                    changes.put(Key.KEY_VIDEO_HDR, "0");
                    String slowFps = value.substring(4);
                    if (!p.resolution.equals(PreferenceKeys.getVideoResolution()))
                        infoNotices.add(slowFps + " fps slow motion is only supported at " + p.resolution + ".");
                    if (PreferenceKeys.isVideoHevc() || PreferenceKeys.isVideoApv())
                        infoNotices.add(slowFps + " fps slow motion uses H.264; codec switched.");
                    if (!p.color.equals(color()))
                        infoNotices.add("Colour switched to " + p.color + " for " + slowFps + " fps.");
                    if (Integer.parseInt(p.mbps) != bitrate() / 1_000_000)
                        infoNotices.add("Bitrate set to " + p.mbps + " Mbit/s.");
                    break;
                }
                changes.put(Key.KEY_FPS_PREVIEW, value);
                break;
            case ASPECT:
                changes.put(rawVideo() ? Key.KEY_RAWVIDEO_CROP_169 : Key.KEY_WIDE169, "wide".equals(value) ? "1" : "0");
                break;
            case FOCUS: changes.put(video() ? Key.KEY_VIDEO_AF_MODE : Key.KEY_AF_MODE, value); break;
            case AF_AREA:
                FocusSettings.Update focus = FocusSettings.pick(PreferenceKeys.getAfRegionPolicy(), value);
                changes.put(Key.KEY_AF_REGION_POLICY, focus.area);
                changes.put(Key.KEY_AF_SUBJECT, focus.subject);
                changes.put(Key.KEY_TAPPED_SUBJECT_FOCUS, "0");
                if (FocusSettings.SUBJECT_PERSON.equals(focus.subject)) changes.put(Key.KEY_SUBJECT_FOCUS_TARGET, "AUTO_EYE");
                break;
            case METERING: changes.put(Key.KEY_AE_METERING_STD, value); break;
            case BRACKET:
                changes.put(Key.KEY_BRACKETING_MODE, value);
                if (!"0".equals(value)) {
                    if (mode() == CameraMode.PHOTO && PreferenceKeys.isUltraHdrSave()) {
                        infoNotices.add(text(R.string.quick_bracket_range_sdr));
                        changes.put(Key.KEY_SAVE_ULTRA_HDR, "0");
                    }
                    int frames = StillFrameOptions.parse(PreferenceKeys.getStillFrames());
                    if (frames > 0 && frames < 3) infoNotices.add(text(R.string.quick_bracket_frames));
                }
                break;
            case STABILIZATION:
                // Stabilization picks never ask: the required settings follow silently and a
                // neutral toast states the resulting mode (user rule, overrides confirm-on-conflict).
                changes.put(Key.KEY_EIS_PHOTO, value);
                int stab = Integer.parseInt(value);
                // Leaving a tripod preset must not leave the lens parked in Standard.
                // Gyro-based warping assumes fixed intrinsics and no independent lens motion.
                if (stab != PreferenceKeys.STABILIZATION_AUTO_FRAME)
                    changes.put(Key.KEY_VIDEO_OIS, (stab == PreferenceKeys.STABILIZATION_STANDARD
                            || stab == PreferenceKeys.STABILIZATION_OPTICAL)
                            && camera.hasConfirmedOpticalStabilization() ? "1" : "0");
                if (stab == PreferenceKeys.STABILIZATION_SUPER || stab == PreferenceKeys.STABILIZATION_HORIZON)
                    resolveSuperSteady(changes);
                if (stab == PreferenceKeys.STABILIZATION_AUTO_FRAME) resolveAutoFrame(changes);
                infoNotices.clear();
                stabilizationToast = stabilizationSummary(stab, changes);
                break;
            case SCREEN_OFF:
                changes.put(Key.KEY_VIDEO_SCREEN_OFF, "1".equals(value) ? "1" : "0");
                break;
            case HYPERLAPSE_SPEED:
                changes.put(Key.KEY_HYPERLAPSE_SPEED, value);
                break;
            case SUPER_STEADY_PRESET:
                changes.put(Key.KEY_SUPER_STEADY_PRESET, value);
                break;
            default: throw new IllegalArgumentException("Control has no mutable setting");
        }
        return commit(camera, field, pickedValue, changes, false, () -> select(field, pickedValue));
    }

    /** Asks about side effects, stores the changes together and applies them, or puts everything back. */
    private boolean commit(CaptureController camera, Field field, String value, Map<Key, String> changes,
                           boolean restart, java.util.function.BooleanSupplier again) {
        if (field != Field.STABILIZATION && video()
                && PreferenceKeys.isSuperSteadyEis()
                && !SuperSteadyResolver.fits(resultingVideoSettings(changes))) {
            changes.put(Key.KEY_EIS_PHOTO, Integer.toString(PreferenceKeys.STABILIZATION_STANDARD));
            changes.put(Key.KEY_VIDEO_OIS, camera.hasConfirmedOpticalStabilization() ? "1" : "0");
            infoNotices.add("Super steady needs " + PROFILE.steadyMax() + " fps or lower SDR: steadiness switched to Standard.");
        }
        if (field == Field.STABILIZATION) infoNotices.clear();
        if (!infoNotices.isEmpty()) {
            String body = android.text.TextUtils.join("\n- ", infoNotices);
            infoNotices.clear();
            if (!confirmedConflict) {
                notices.clear();
                final boolean[] applied = {false};
                ConflictConfirm.ask("This option is only supported with other settings:\n- " + body
                        + "\nSwitch them?", () -> {
                    confirmedConflict = true;
                    try { applied[0] = again.getAsBoolean(); } finally { confirmedConflict = false; }
                    if (applied[0]) com.particlesdevs.photoncamera.util.UserMessages.info("Adjusted: " + body);
                });
                return applied[0];
            }
        }
        if (!notices.isEmpty()) {
            com.particlesdevs.photoncamera.util.UserMessages.info(android.text.TextUtils.join("\n", notices));
            notices.clear();
        }
        SharedPreferences prefs = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences();
        Map<String, ?> before = prefs.getAll();
        boolean eisBefore = PreferenceKeys.isEisPhotoOn();
        boolean ultraHdrBefore = PreferenceKeys.isUltraHdrSave();
        if (changes.containsKey(Key.KEY_VIDEO_LAB)) {
            SharedPreferences rollback = PhotonCamera.getAppContext().getSharedPreferences(LabRollback.FILE, Context.MODE_PRIVATE);
            if (!"1".equals(changes.get(Key.KEY_VIDEO_LAB))) LabRollback.clear(rollback);
            else if (!PreferenceKeys.isVideoLab()) LabRollback.save(prefs, rollback, LabRollback.keys());
        }
        SharedPreferences.Editor edit = prefs.edit();
        for (Map.Entry<Key, String> change : changes.entrySet()) edit.putString(change.getKey().mValue, change.getValue());
        edit.apply();
        if (video()) camera.clearVideoStartFailures();
        try {
            PhotonCamera.getSettings().loadCache();
            if (field == Field.SUBJECT || field == Field.RESPONSE) camera.applySubjectFocusConfiguration();
            else if (field == Field.FOCUS || field == Field.AF_AREA) {
                camera.applyFocusConfiguration(field == Field.FOCUS);
                if (field == Field.AF_AREA) camera.applySubjectFocusConfiguration();
            }
            else if (restart || field == Field.FPS && changes.containsKey(Key.KEY_VIDEO_LAB_SLOW_MOTION)) {
                camera.beginPreviewModeChange();
                camera.restartCamera();
            }
            else if (field == Field.FPS && !(video() && PreferenceKeys.isVideoLab())) camera.applyFpsRange();
            else if (field == Field.STABILIZATION && (eisBefore != PreferenceKeys.isEisPhotoOn()
                    || changes.containsKey(Key.KEY_VIDEO_RESOLUTION)
                    || changes.containsKey(Key.KEY_FPS_PREVIEW) || changes.containsKey(Key.KEY_VIDEO_LAB)
                    || changes.containsKey(Key.KEY_VIDEO_HDR) || changes.containsKey(Key.KEY_VIDEO_APV))) {
                camera.beginPreviewModeChange();
                camera.restartCamera();
            }
            else if (field == Field.STABILIZATION) camera.applyVideoStabilization();
            else if (field == Field.SCREEN_OFF)
                camera.setScreenOffRecordingRequested(PreferenceKeys.isVideoScreenOffRecording());
            else if (field == Field.METERING) camera.applyAeMetering();
            else if ((field == Field.RESOLUTION && !rawVideo()) || field == Field.ASPECT
                    || (field == Field.OUTPUT && changes.containsKey(Key.KEY_PHOTO_RESOLUTION))
                    || (!video() && !rawVideo() && changes.containsKey(Key.KEY_SAVE_ULTRA_HDR)
                    && ultraHdrBefore != PreferenceKeys.isUltraHdrSave())) {
                camera.beginPreviewModeChange();
                camera.restartCamera();
            }
            if (field == Field.BRACKET)
                com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector.HDR = Integer.parseInt(value) > 0;
            if (changes.containsKey(Key.KEY_PHOTO_RESOLUTION) || changes.containsKey(Key.KEY_WIDE169)) {
                PreferenceKeys.rememberStillResolution();
            }
            owner.refreshCaptureSettings();
            if (field == Field.STABILIZATION && stabilizationToast != null) {
                com.particlesdevs.photoncamera.util.UserMessages.info(stabilizationToast);
                stabilizationToast = null;
            }
            return true;
        } catch (IllegalArgumentException | IllegalStateException error) {
            SharedPreferences.Editor restore = prefs.edit();
            for (Key key : changes.keySet()) {
                Object old = before.get(key.mValue);
                if (old == null) restore.remove(key.mValue);
                else if (old instanceof String) restore.putString(key.mValue, (String) old);
                else if (old instanceof Boolean) restore.putBoolean(key.mValue, (Boolean) old);
                else throw new IllegalStateException("Unexpected capture preference representation", error);
            }
            restore.apply();
            PhotonCamera.getSettings().loadCache();
            Log.e("CameraQuickSettings", "Capture setting application failed", error);
            PhotonCamera.showToast(R.string.quick_apply_failed);
            owner.refreshCaptureSettings();
            return false;
        }
    }

    /** A video setting picked outside the Fn menu, in the same way as a menu pick. */
    boolean pickVideo(VideoPickResolver.Dimension dimension, Object value) {
        CaptureController camera = fragment.captureController;
        if (camera == null || !camera.canEditCaptureConfiguration()) {
            PhotonCamera.showToast(camera != null && camera.mIsRecordingVideo
                    ? R.string.quick_stop_recording : R.string.quick_busy);
            return false;
        }
        synchronized (camera.getPreviewRequestLock()) {
            notices.clear();
            infoNotices.clear();
            return pickVideo(camera, dimension, value, false);
        }
    }

    /** The codec chip picks a codec together with its bit depth. */
    boolean pickCodec(String codec, String color) {
        return whenEditable(camera -> pick(camera, new VideoPickResolver.Combo(PreferenceKeys.getVideoResolution(),
                        fps(), color, codec, bitrate() / 1_000_000), "apv".equals(codec),
                // As in a menu pick, Auto frame rate stays Auto.
                !PreferenceKeys.isVideoLab() && PreferenceKeys.getFpsMode() == 0));
    }

    /** One of the combinations listed by {@link #apvChoices}. */
    boolean selectApv(VideoTrial route) {
        return whenEditable(camera -> pick(camera, new VideoPickResolver.Combo(route.size(), route.fps(),
                route.color(), route.codec(), route.mbps()), false, false));
    }

    private boolean pick(CaptureController camera, VideoPickResolver.Combo picked, boolean autoBitrate,
                         boolean autoFps) {
        if (!video()) return false;
        VideoPickResolver.Combo now = currentVideoCombo();
        notices.clear();
        infoNotices.clear();
        return pickVideo(camera, now, picked, VideoPickResolver.Dimension.CODEC, autoFps,
                autoBitrate || PreferenceKeys.isVideoBitrateAuto() && picked.mbps == now.mbps, exactRecorder());
    }

    private final DeferredAction pickRetry = new DeferredAction(new DeferredAction.Host() {
        @Override public long now() { return android.os.SystemClock.uptimeMillis(); }
        @Override public void postDelayed(Runnable r, long delayMillis) { pendingHandler.postDelayed(r, delayMillis); }
        @Override public void remove(Runnable r) { pendingHandler.removeCallbacks(r); }
    }, PendingSelection.MAX_TRIES * DeferredAction.RETRY_MS);

    /**
     * Runs a codec or confirmed video pick now, or once the camera has finished reconfiguring.
     * False when it did not run now.
     */
    private boolean whenEditable(java.util.function.Predicate<CaptureController> action) {
        pending.clear();
        pickRetry.cancel();
        return runWhenEditable(action);
    }

    private boolean runWhenEditable(java.util.function.Predicate<CaptureController> action) {
        CaptureController camera = fragment.captureController;
        if (camera != null && camera.canEditCaptureConfiguration()) {
            synchronized (camera.getPreviewRequestLock()) {
                return action.test(camera);
            }
        }
        if (camera != null && camera.mIsRecordingVideo) PhotonCamera.showToast(R.string.quick_stop_recording);
        else if (camera == null || !pickRetry.retryLater("video", () -> runWhenEditable(action)))
            PhotonCamera.showToast(R.string.quick_busy);
        return false;
    }

    private boolean pickVideo(CaptureController camera, VideoPickResolver.Dimension dimension, Object value,
                              boolean autoFps) {
        VideoPickResolver.Combo now = currentVideoCombo();
        VideoPickResolver.Combo picked = VideoPickResolver.with(now, dimension, value);
        boolean keepAutoFps = autoFps || dimension != VideoPickResolver.Dimension.FPS
                && !PreferenceKeys.isVideoLab() && PreferenceKeys.getFpsMode() == 0;
        boolean autoBitrate = dimension != VideoPickResolver.Dimension.BITRATE && PreferenceKeys.isVideoBitrateAuto();
        Remembered back = dimension == VideoPickResolver.Dimension.RESOLUTION ? remembered(now) : null;
        if (back != null && !((String) value).equals(now.resolution)) {
            picked = back.restore(picked, now);
            keepAutoFps |= back.autoFps && picked.fps == back.before.fps;
            autoBitrate |= back.autoBitrate && picked.mbps == back.before.mbps;
        }
        return pickVideo(camera, now, picked, dimension, keepAutoFps, autoBitrate, exactRecorder() && (back == null || back.lab));
    }

    private boolean pickVideo(CaptureController camera, VideoPickResolver.Combo now, VideoPickResolver.Combo picked,
                              VideoPickResolver.Dimension dimension, boolean autoFps, boolean autoBitrate,
                              boolean keepLab) {
        VideoRules.Plan plan = rules().plan(picked, dimension, options(now, dimension));
        VideoPickResolver.Combo target = plan.combo();
        VideoRules.Ruling ruling = plan.ruling();
        boolean pausesPreview = ruling.recordOnly() && !PreferenceKeys.isVideoLabRecordOnlyHdr();
        List<String> changed = VideoPickResolver.describe(picked, target);
        final boolean[] applied = {false};
        Runnable apply = () -> whenEditable(current -> {
            if (!video()) return false;
            applied[0] = applyVideo(current, now, target, dimension, ruling,
                    autoFps && target.fps == picked.fps, autoBitrate && target.mbps == picked.mbps, keepLab);
            if (applied[0] && !changed.isEmpty()) com.particlesdevs.photoncamera.util.UserMessages.info(
                    "Adjusted: " + android.text.TextUtils.join(", ", changed));
            return applied[0];
        });
        if (changed.isEmpty() && ruling.direct() && !pausesPreview) {
            apply.run();
            return applied[0];
        }
        StringBuilder message = new StringBuilder();
        boolean stabilizationOff = pausesPreview
                && PreferenceKeys.getVideoStabilization() != PreferenceKeys.STABILIZATION_OFF;
        if (!changed.isEmpty()) {
            if (plan.reason() != null) message.append(plan.reason()).append('\n');
            message.append("This option is only supported with other settings:\n- ")
                    .append(android.text.TextUtils.join("\n- ", changed)).append('\n');
        }
        if (pausesPreview) {
            message.append("Live preview pauses during recording.\n");
            if (stabilizationOff) message.append("Stabilization switches off.\n");
        }
        if (ruling.verdict() == VideoRules.Verdict.FAILED_BEFORE) {
            message.append("This mode failed when it was tested. It is tried again when you record; "
                    + "if it still fails, the closest mode that works is recorded.\n");
        } else if (ruling.verdict() == VideoRules.Verdict.UNLISTED) {
            message.append("The camera does not list this mode. It is tried when you record; "
                    + "if it fails, the closest mode that works is recorded.\n");
        }
        String question = message.append("Use these settings?").toString();
        String topic = VideoNotice.hideableTopic(!changed.isEmpty() || stabilizationOff, pausesPreview,
                ruling.verdict());
        if (topic == null) ConflictConfirm.ask(question, apply);
        else ConflictConfirm.askOnce(topic, question, apply);
        return applied[0];
    }

    private VideoPickResolver.Options options(VideoPickResolver.Combo now, VideoPickResolver.Dimension dimension) {
        List<String> sizes = videoSizes();
        sizes.sort((a, b) -> VideoRules.pixels(b) - VideoRules.pixels(a));
        // A framing conflict is not a request to change transfer function. Prefer
        // the current color, rate and bitrate before other ranked profile values.
        boolean framing = dimension == VideoPickResolver.Dimension.RESOLUTION;
        return new VideoPickResolver.Options(prefer(sizes, now.resolution),
                framing ? prefer(PROFILE.rates(), now.fps) : PROFILE.rates(),
                prefer(PROFILE.colors(), now.color), prefer(PROFILE.codecs(), now.codec),
                framing ? prefer(PROFILE.bitrates(), now.mbps) : PROFILE.bitrates());
    }

    /** Writes one combination to the settings the recorder reads. */
    private boolean applyVideo(CaptureController camera, VideoPickResolver.Combo now, VideoPickResolver.Combo c,
                               VideoPickResolver.Dimension dimension, VideoRules.Ruling ruling,
                               boolean autoFps, boolean autoBitrate, boolean keepLab) {
        Map<Key, String> changes = new LinkedHashMap<>();
        boolean wasLab = exactRecorder(), wasSlow = PreferenceKeys.isVideoLabSlowMotion();
        boolean apv = "apv".equals(c.codec), hevc = "hevc".equals(c.codec);
        // The ordinary recorder cannot start a mode the camera does not list, except 8-bit 8K.
        boolean lab = apv ? VideoRules.hdr(c.color) || keepLab : hevc && (keepLab || !"sdr8".equals(c.color)
                || !VideoCodecSupport.isEightKOutput(c.resolution) && !advertised(c, false));
        changes.put(Key.KEY_VIDEO_RESOLUTION, c.resolution);
        changes.put(Key.KEY_VIDEO_APV, apv ? "1" : "0");
        changes.put(Key.KEY_VIDEO_HEVC, "avc".equals(c.codec) ? "0" : "1");
        changes.put(Key.KEY_VIDEO_HDR, "0");
        changes.put(Key.KEY_VIDEO_LAB, lab ? "1" : "0");
        changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, ruling.recordOnly() ? "1" : "0");
        changes.put(Key.KEY_VIDEO_BITRATE, autoBitrate ? "0" : Integer.toString(c.mbps));
        if (lab) {
            changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(c.fps));
            changes.put(Key.KEY_VIDEO_LAB_COLOR, c.color);
            changes.put(Key.KEY_VIDEO_HDR_SESSION_TYPE, "0");
        }
        if (lab || VideoCodecSupport.isEightKOutput(c.resolution)) changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
        // The APV recorder reads the menu rate even for an exact request.
        if (!lab || apv) changes.put(Key.KEY_FPS_PREVIEW, autoFps ? "0" : Integer.toString(VideoModeSupport.modeForFps(c.fps)));
        if (wasSlow) {
            changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
            changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
        }
        if (ruling.recordOnly() && !PreferenceKeys.isVideoLabRecordOnlyHdr()) {
            changes.put(Key.KEY_EIS_PHOTO, Integer.toString(PreferenceKeys.STABILIZATION_OFF));
            changes.put(Key.KEY_VIDEO_OIS, "0");
        }
        boolean restart = !c.resolution.equals(now.resolution) || apv != "apv".equals(now.codec) || wasSlow
                || dimension == VideoPickResolver.Dimension.FPS && lab && !wasLab;
        if (apv && !"apv".equals(now.codec)) notices.add("APV can use over 10 GB per minute.");
        Remembered memory = new Remembered(now, c, wasLab, !wasLab && PreferenceKeys.getFpsMode() == 0,
                PreferenceKeys.isVideoBitrateAuto(), camera.getVideoModeCameraId());
        Field field = dimension == VideoPickResolver.Dimension.RESOLUTION ? Field.RESOLUTION
                : dimension == VideoPickResolver.Dimension.FPS ? Field.FPS
                : dimension == VideoPickResolver.Dimension.COLOR ? Field.COLOR
                : dimension == VideoPickResolver.Dimension.CODEC ? Field.OUTPUT : Field.BITRATE;
        if (!commit(camera, field, Integer.toString(c.fps), changes, restart, () -> applyVideo(
                camera, now, c, dimension, ruling, autoFps, autoBitrate, keepLab))) return false;
        if (dimension == VideoPickResolver.Dimension.RESOLUTION) memory.store();
        return true;
    }

    private static final String RESIZE_MEMORY = "pref_video_resize_memory";

    /** What a size pick had to change, so that the next size pick can put it back. */
    private static final class Remembered {
        final VideoPickResolver.Combo before, after;
        final boolean lab, autoFps, autoBitrate;
        final String lens;

        Remembered(VideoPickResolver.Combo before, VideoPickResolver.Combo after, boolean lab, boolean autoFps,
                   boolean autoBitrate, String lens) {
            this.before = before;
            this.after = after;
            this.lab = lab;
            this.autoFps = autoFps;
            this.autoBitrate = autoBitrate;
            this.lens = lens;
        }

        /** Settings the user changed since then stay as they are. */
        VideoPickResolver.Combo restore(VideoPickResolver.Combo picked, VideoPickResolver.Combo now) {
            return new VideoPickResolver.Combo(picked.resolution,
                    now.fps == after.fps ? before.fps : picked.fps,
                    now.color.equals(after.color) ? before.color : picked.color,
                    now.codec.equals(after.codec) ? before.codec : picked.codec,
                    now.mbps == after.mbps ? before.mbps : picked.mbps);
        }

        void store() {
            SharedPreferences.Editor edit = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences().edit();
            if (VideoFraming.aspect(before.resolution).equals(VideoFraming.aspect(after.resolution)) && !autoFps
                    && VideoPickResolver.with(before, VideoPickResolver.Dimension.RESOLUTION, after.resolution).equals(after))
                edit.remove(RESIZE_MEMORY);
            else edit.putString(RESIZE_MEMORY, String.join("|", String.valueOf(lens), encode(before), encode(after),
                    lab ? "1" : "0", autoFps ? "1" : "0", autoBitrate ? "1" : "0"));
            edit.apply();
        }
    }

    private static String encode(VideoPickResolver.Combo c) {
        return c.resolution + "," + c.fps + "," + c.color + "," + c.codec + "," + c.mbps;
    }

    private static VideoPickResolver.Combo decode(String saved) {
        String[] p = saved.split(",");
        return new VideoPickResolver.Combo(p[0], Integer.parseInt(p[1]), p[2], p[3], Integer.parseInt(p[4]));
    }

    private Remembered remembered(VideoPickResolver.Combo now) {
        String saved = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences().getString(RESIZE_MEMORY, null);
        String[] p = saved == null ? new String[0] : saved.split("\\|");
        if (p.length != 6 || !p[0].equals(String.valueOf(fragment.captureController.getVideoModeCameraId()))) return null;
        try {
            Remembered memory = new Remembered(decode(p[1]), decode(p[2]), "1".equals(p[3]), "1".equals(p[4]),
                    "1".equals(p[5]), p[0]);
            return memory.after.resolution.equals(now.resolution) ? memory : null;
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException damaged) {
            return null;
        }
    }

    /** APV variants for the codec chip, one per color, at the current size and the fastest usable rate. */
    List<VideoTrial> apvChoices() {
        List<VideoTrial> result = new ArrayList<>();
        if (!video() || hyperlapse() || superSteady()) return result;
        VideoPickResolver.Combo now = currentVideoCombo();
        String lens = fragment.captureController == null ? null : measuredLens(fragment.captureController);
        VideoRules rules = rules();
        for (int i = PROFILE.colors().size() - 1; i >= 0; i--) {
            String color = PROFILE.colors().get(i);
            if ("sdr8".equals(color)) continue;
            VideoPickResolver.Combo c = rules.fit(new VideoPickResolver.Combo(now.resolution, now.fps, color, "apv", now.mbps),
                    VideoPickResolver.Dimension.CODEC);
            // A bitrate that was measured for this exact mode is a better start than the current one.
            VideoTrial route = PROFILE.measuredRoute(Build.FINGERPRINT, lens, c.resolution, c.fps, "apv", color, c.mbps);
            if (route == null) for (int rate : PROFILE.rates()) {
                if (rate >= c.fps || rules.evaluate(c).verdict() != VideoRules.Verdict.FAILED_BEFORE) continue;
                route = PROFILE.measuredRoute(Build.FINGERPRINT, lens, c.resolution, rate, "apv", color, c.mbps);
                if (route != null) break;
            }
            if (route == null) route = rules.trial(c, rules.evaluate(c).recordOnly());
            if (route != null) result.add(route);
        }
        return result;
    }

    private static <T> List<T> prefer(List<T> ranked, T current) {
        if (!ranked.contains(current) || ranked.get(0).equals(current)) return ranked;
        List<T> result = new ArrayList<>(ranked);
        result.remove(current);
        result.add(0, current);
        return result;
    }

    private SuperSteadyResolver.Settings resultingVideoSettings(Map<Key, String> changes) {
        boolean lab = "1".equals(changes.getOrDefault(Key.KEY_VIDEO_LAB, PreferenceKeys.isVideoLab() ? "1" : "0"));
        String modeText = changes.get(Key.KEY_FPS_PREVIEW);
        int mode = modeText == null ? PreferenceKeys.getFpsMode() : Integer.parseInt(modeText);
        int ordinaryFps = VideoModeSupport.fpsForMode(mode);
        int fps = lab ? Integer.parseInt(changes.getOrDefault(Key.KEY_VIDEO_LAB_FPS, PreferenceKeys.getVideoLabFps()))
                : ordinaryFps == 0 ? 30 : ordinaryFps;
        boolean hdr = "1".equals(changes.getOrDefault(Key.KEY_VIDEO_HDR, PreferenceKeys.isVideoHdr() ? "1" : "0"));
        return new SuperSteadyResolver.Settings(
                changes.getOrDefault(Key.KEY_VIDEO_RESOLUTION, PreferenceKeys.getVideoResolution()), fps, hdr, lab);
    }

    /** Selecting Super steady moves resolution/fps/colour into its supported envelope, never disabling options. */
    /** Auto framing crops a 4K window from 8K HEVC, so it moves resolution and codec there. */
    private void resolveAutoFrame(Map<Key, String> changes) {
        if (PreferenceKeys.isVideoLab()) {
            changes.put(Key.KEY_VIDEO_LAB, "0");
            changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
            changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
            changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "0");
        }
        if (PreferenceKeys.isVideoApv()) {
            changes.put(Key.KEY_VIDEO_APV, "0");
            infoNotices.add("Auto framing records H.265: APV switched off.");
        }
        if (!VideoCodecSupport.EIGHT_K_OUTPUT.equals(PreferenceKeys.getVideoResolution())) {
            VideoPickResolver.Combo now = currentVideoCombo();
            VideoPickResolver.Combo source = rules().fit(new VideoPickResolver.Combo(VideoCodecSupport.EIGHT_K_OUTPUT,
                    now.fps, "sdr8", "hevc", now.mbps), VideoPickResolver.Dimension.RESOLUTION);
            changes.put(Key.KEY_VIDEO_RESOLUTION, source.resolution);
            changes.put(Key.KEY_VIDEO_HEVC, "1");
            changes.put(Key.KEY_VIDEO_HDR, "0");
            changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
            changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(VideoModeSupport.modeForFps(source.fps)));
            if (!PreferenceKeys.isVideoBitrateAuto()) changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(source.mbps));
        }
        infoNotices.add("Auto framing captures 8K but the recording is 4K (a window that follows the subject).");
    }

    private void resolveSuperSteady(Map<Key, String> changes) {
        SuperSteadyResolver.Settings now = resultingVideoSettings(changes);
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(now);
        if (r.changes.isEmpty()) return;
        if (now.hdr) {
            changes.put(Key.KEY_VIDEO_HDR, "0");
            if (now.lab) changes.put(Key.KEY_VIDEO_LAB_COLOR, "sdr10");
            changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "0");
        }
        if (now.fps != r.settings.fps) {
            if (now.lab) {
                changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(r.settings.fps));
                changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
            } else {
                int mode;
                try {
                    mode = VideoModeSupport.modeForFps(r.settings.fps);
                } catch (IllegalArgumentException e) {
                    mode = VideoModeSupport.modeForFps(SuperSteadyResolver.MAX_FPS);
                }
                changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(mode));
            }
        }
        Log.d("CameraQuickSettings", "Super steady adjusted: " + android.text.TextUtils.join(", ", r.changes));
    }

    /** Pending neutral toast for the last stabilization pick, shown once the settings are applied. */
    private String stabilizationToast;

    private String stabilizationSummary(int stab, Map<Key, String> changes) {
        String resolution = changes.getOrDefault(Key.KEY_VIDEO_RESOLUTION, PreferenceKeys.getVideoResolution());
        int fps = resultingVideoSettings(changes).fps;
        switch (stab) {
            case PreferenceKeys.STABILIZATION_SUPER:
                return SuperSteadyResolver.summary("Super Steady", resolution, fps);
            case PreferenceKeys.STABILIZATION_HORIZON:
                return SuperSteadyResolver.summary("Horizon lock", resolution, fps);
            case PreferenceKeys.STABILIZATION_AUTO_FRAME:
                return "Auto framing on \u00b7 4K window from 8K";
            case PreferenceKeys.STABILIZATION_STANDARD:
                return SuperSteadyResolver.summary("Standard stabilization", resolution, fps);
            case PreferenceKeys.STABILIZATION_OPTICAL:
                return SuperSteadyResolver.summary(text(R.string.eis_optical), resolution, fps);
            default:
                return "Stabilization off";
        }
    }

    private String color() {
        return PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabColor()
                : PreferenceKeys.isVideoHdr() ? ("pq".equals(PreferenceKeys.getVideoHdrTransfer()) ? "hdr10" : "hlg10") : "sdr8";
    }
    private int fps() {
        if (PreferenceKeys.isVideoLab() && video()) return Integer.parseInt(PreferenceKeys.getVideoLabFps());
        int mode = PreferenceKeys.getFpsMode();
        int selected = VideoModeSupport.fpsForMode(mode);
        return selected == 0 ? 30 : selected;
    }
    private int bitrate() {
        return Math.multiplyExact(video() && PreferenceKeys.isVideoLab()
                ? Integer.parseInt(PreferenceKeys.getVideoLabBitrate()) : PreferenceKeys.getVideoBitrateMbps(), 1_000_000);
    }
    private boolean advertisedFps(int fps) {
        Range<Integer>[] ranges = characteristics() == null ? null
                : characteristics().get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if (ranges != null) for (Range<Integer> range : ranges) if (range.contains(fps)) return true;
        return false;
    }
    /** The camera and the encoder both list this combination. Absence proves nothing. */
    private boolean advertised(VideoPickResolver.Combo c, boolean recordOnly) {
        if ("apv".equals(c.codec)) return false;
        boolean hevc = "hevc".equals(c.codec), hdr = VideoRules.hdr(c.color);
        Size size = Size.parseSize(c.resolution);
        try {
            Range<Integer> highSpeed = VideoModeSupport.requireCameraRoute(characteristics(), size, c.fps,
                    hdr || exactRecorder());
            if (highSpeed != null && (fragment.captureController == null
                    || !fragment.captureController.isDirectVideoCameraRoute())) return false;
        } catch (IllegalArgumentException unavailable) {
            return false;
        }
        if (hdr) {
            if (Build.VERSION.SDK_INT < 33) return false;
            DynamicRangeProfiles profiles = characteristics().get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            long profile = "hlg10".equals(c.color) ? DynamicRangeProfiles.HLG10 : DynamicRangeProfiles.HDR10;
            if (profiles == null || !profiles.getSupportedProfiles().contains(profile)) return false;
            if (!recordOnly) {
                java.util.Set<Long> compatible = profiles.getProfileCaptureRequestConstraints(profile);
                if (!compatible.isEmpty() && !compatible.contains(DynamicRangeProfiles.STANDARD)) return false;
            }
        }
        boolean main10 = !"sdr8".equals(c.color);
        return VideoCodecSupport.advertisesQuickVideoFormat(size.getWidth(), size.getHeight(), c.fps,
                Math.multiplyExact(c.mbps, 1_000_000), hevc, main10,
                c.fps > PROFILE.regularMax() || main10 || exactRecorder() && hevc);
    }
    private List<String> videoSizes() {
        List<String> sizes = new ArrayList<>(PROFILE.sizes());
        for (String aspect : List.of("full", "scope")) {
            String nativeSize = videoResolutionForAspect(aspect);
            if (nativeSize == null || sizes.contains(nativeSize)) continue;
            int slot = -1;
            for (int i = 0; i < sizes.size(); i++) {
                if (aspect.equals(VideoFraming.aspect(sizes.get(i)))) { slot = i; break; }
            }
            if (slot < 0) sizes.add(nativeSize);
            else sizes.set(slot, nativeSize);
        }
        return sizes;
    }

    private String videoResolutionForAspect(String aspect) {
        if ("wide".equals(aspect)) {
            Remembered back = remembered(currentVideoCombo());
            return back != null && "wide".equals(VideoFraming.aspect(back.before.resolution))
                    ? back.before.resolution : PROFILE.wideFallback();
        }
        StreamConfigurationMap map = streams();
        Size best = map == null ? null : VideoFraming.largest(map.getOutputSizes(MediaRecorder.class), aspect);
        return best == null ? null : best.toString();
    }

    private static boolean contains(int[] values, int value) {
        if (values != null) for (int available : values) if (available == value) return true;
        return false;
    }
    private static String focusLabel(int mode) {
        return mode == CaptureRequest.CONTROL_AF_MODE_AUTO ? "AF-S"
                : mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO ? "AF-C video"
                : mode == CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE ? "AF-C photo" : "MF";
    }
    private static String videoColorLabel(String color) {
        switch (color) {
            case "sdr8": return "SDR 8-bit";
            case "sdr10": return "Main10 SDR (input precision unknown)";
            case "hlg10": return "HLG10";
            case "hdr10": return "HDR10 PQ";
            default: return color;
        }
    }
    String configurationLabel(CaptureResult result) {
        CaptureController camera = fragment.captureController;
        Size input = camera == null ? null : camera.getConfiguredRawSize();
        String resolution = video() ? PreferenceKeys.getVideoResolution()
                : input == null ? text(R.string.quick_native) : context.getString(R.string.quick_input_size, input.toString());
        String frameRate = video() && PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabFps()
                : PreferenceKeys.getFpsMode() == 0 || (!video() && PreferenceKeys.getFpsMode() >= 4)
                        ? "Auto" : Integer.toString(fps());
        if (video() && PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoLabSlowMotion()) {
            frameRate += " capture / 30 playback, silent trial";
        }
        Integer actualAf = result == null ? null : result.get(CaptureResult.CONTROL_AF_MODE);
        int configuredAf = video() ? PreferenceKeys.getVideoAfMode() : PreferenceKeys.getAfMode();
        String focus = focusLabel(actualAf == null ? configuredAf : actualAf);
        Integer afState = result == null ? null : result.get(CaptureResult.CONTROL_AF_STATE);
        String stateLabel = AutoFocusStateLabel.of(afState);
        if (!stateLabel.isEmpty()) focus += " " + stateLabel;
        Float aperture = result == null ? null : result.get(CaptureResult.LENS_APERTURE);
        if (aperture != null && aperture > 0) focus += String.format(Locale.ROOT, " f/%.1f", aperture);
        return context.getString(R.string.quick_cfg_hud, resolution, frameRate + " fps", focus);
    }
}
