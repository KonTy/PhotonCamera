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
import com.particlesdevs.photoncamera.processing.encoder.EightKResolver;
import com.particlesdevs.photoncamera.processing.encoder.VideoCapabilityMatrix;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoPickResolver;
import com.particlesdevs.photoncamera.settings.FocusSettings;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;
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
    private record WideSelection(String resolution, int fpsMode, int labFps, boolean lab,
                                 boolean apv, String color, int adjustedRate, int bitrate, boolean autoBitrate) {}
    private final Map<String, WideSelection> wideSelections = new LinkedHashMap<>();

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
        resolutions.sort((a, b) -> pixels(b) - pixels(a));
        List<Integer> rates = new ArrayList<>();
        for (int rate : PROFILE.rates()) if (rate <= PROFILE.regularMax()) rates.add(rate);
        VideoPickResolver.Combo best = BestSpecDefaults.bestVideo(resolutions, rates, currentVideoCombo(),
                c -> comboOk(c, true));
        settleBestSpec();
        if (best != null && !best.equals(currentVideoCombo())) applyVideoCombo(camera, best, false);
    }

    private VideoPickResolver.Combo currentVideoCombo() {
        return new VideoPickResolver.Combo(PreferenceKeys.getVideoResolution(), fps(),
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
        boolean measuredApv = current == CameraMode.VIDEO && PreferenceKeys.isVideoApv()
                && measuredHere(PreferenceKeys.getVideoResolution(), fps(), "apv", color(),
                        PreferenceKeys.isVideoLabRecordOnlyHdr(), bitrate() / 1_000_000);
        if (!measuredApv) requireSavedChoice(problems, Field.RESOLUTION);
        if (current != CameraMode.PANORAMA && !measuredApv) requireSavedChoice(problems, Field.OUTPUT);
        // A DNG-only still has no developed image. Keep the dormant colour preference
        // for JPEG without treating its unavailable control as a failed RAW recall.
        if (!measuredApv && (video() || rawVideo() || panorama() || PreferenceKeys.isSaveRaw() != 2))
            requireSavedChoice(problems, Field.COLOR);
        if (current != CameraMode.PANORAMA && !measuredApv) requireSavedChoice(problems, Field.FPS);
        if (current == CameraMode.VIDEO) {
            // Stabilization is not checked: lenses differ (the ultra-wide has no optical
            // stabilizer) and the recording applies whatever this lens supports.
            if (!measuredApv) requireSavedChoice(problems, Field.BITRATE);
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
                    .anyMatch(choice -> choice.value.equals(entry.value) && choice.enabled && !choice.conflict);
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
                for (int speed : new int[]{2, 4, 8, 16, 30, 60, 120})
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
                        advertisedVideo(
                                SuperSteadyCaptureSpec.SOURCE_SIZE.toString(),
                                SuperSteadyCaptureSpec.FRAMES_PER_SECOND,
                                "sdr8", true, bitrate(), VideoModeSupport.modeForFps(30))));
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
                        boolean eightK = PROFILE.allowUnlistedEightK() && VideoCodecSupport.isEightKOutput(size) && !PreferenceKeys.isVideoLab();
                        choices.add(new Choice(size, size, eightK || advertisedVideo(size, fps(), color(),
                                PreferenceKeys.isVideoHevc(), bitrate())));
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
                    choices.add(new Choice("avc", "AVC / H.264", "sdr8".equals(color())
                            && VideoModeSupport.hasOrdinarySelection(fps())
                            && advertisedVideo(PreferenceKeys.getVideoResolution(),
                            fps(), "sdr8", false, bitrate())));
                    choices.add(new Choice("hevc", "HEVC / H.265", advertisedVideo(
                            PreferenceKeys.getVideoResolution(), fps(), color(), true, bitrate())));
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
                        choices.add(new Choice(color, videoColorLabel(color), advertisedVideo(
                                PreferenceKeys.getVideoResolution(), fps(), color,
                                !"sdr8".equals(color) || PreferenceKeys.isVideoHevc(), bitrate())));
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
                value = video() && PreferenceKeys.isVideoLab()
                        ? PreferenceKeys.getVideoLabFps() : Integer.toString(
                        !video() && PreferenceKeys.getFpsMode() >= 4 ? 0 : video()
                                ? com.particlesdevs.photoncamera.processing.encoder.EightKResolver.capFpsMode(
                                        PreferenceKeys.getVideoResolution(), PreferenceKeys.getFpsMode(), PreferenceKeys.isVideoApv())
                                : PreferenceKeys.getFpsMode());
                if (video() && PreferenceKeys.isVideoLab() && !PreferenceKeys.isVideoLabSlowMotion()
                        && PreferenceKeys.isVideoApv()) {
                    // The APV recorder runs at the capped fps; the chip shows what is recorded.
                    int labFps = Integer.parseInt(value);
                    boolean eightK = VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution());
                    if (!measuredHere(PreferenceKeys.getVideoResolution(), labFps, "apv", color(),
                            PreferenceKeys.isVideoLabRecordOnlyHdr(), bitrate() / 1_000_000))
                        value = Integer.toString(eightK ? PROFILE.eightKRate(labFps, true) : Math.min(labFps, PROFILE.apvMax()));
                }
                if (video() && PreferenceKeys.isVideoLab() && !PreferenceKeys.isVideoLabSlowMotion()) {
                    for (int index = PROFILE.rates().size() - 1; index >= 0; index--) {
                        if (!VideoModeSupport.offered(PROFILE.rates().get(index))) continue;
                        String fps = PROFILE.rates().get(index).toString();
                        choices.add(new Choice(fps, fps + " fps", advertisedVideo(
                                PreferenceKeys.getVideoResolution(), Integer.parseInt(fps), color(),
                                PreferenceKeys.isVideoHevc(), bitrate())));
                    }
                } else {
                    choices.add(new Choice("0", "Auto", !video() || advertisedVideo(
                            PreferenceKeys.getVideoResolution(), 30, color(),
                            PreferenceKeys.isVideoHevc(), bitrate(), 0)));
                    for (int i = 1; i < (video() ? VideoModeSupport.modeCount() : 4); i++) {
                        int rate = VideoModeSupport.fpsForMode(i);
                        if (video() && (!PROFILE.rates().contains(rate) || !VideoModeSupport.offered(rate))) continue;
                        boolean fpsOk = video() ? (!PreferenceKeys.isVideoLab()
                                && VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution())
                                || advertisedVideo(PreferenceKeys.getVideoResolution(), rate,
                                        color(), PreferenceKeys.isVideoHevc(), bitrate(), i)) : advertisedFps(rate);
                        choices.add(new Choice(Integer.toString(i), rate + " fps"
                                + (!fpsOk && rate >= 90 ? " (needs OS camera update)" : ""), fpsOk));
                    }
                    if (!rawVideo() && !video()) detail = text(R.string.quick_preview_fps);
                }
                    if (video()) {
                        java.util.List<VideoModeSupport.HighSpeedRange> hs =
                                VideoModeSupport.constrainedHighSpeedRanges(characteristics());
                        for (int rate : new int[]{120, 240, 480}) {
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
                        choices.add(new Choice(Integer.toString(mbps), mbps + " Mbit/s",
                                advertisedVideo(PreferenceKeys.getVideoResolution(), fps(), color(),
                                        PreferenceKeys.isVideoHevc(), mbps * 1_000_000)));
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
            else if (field == Field.COLOR && verifiedVideo(PreferenceKeys.getVideoResolution(),
                    fps(), "hlg10", true, true))
                detail = text(R.string.quick_recorder_only_hdr_available) + "\n" + detail;
        }
        if (video() && !rawVideo() && (field == Field.RESOLUTION || field == Field.FPS
                || field == Field.COLOR || field == Field.OUTPUT || field == Field.BITRATE)) {
            for (int i = 0; i < choices.size(); i++) {
                Choice c = choices.get(i);
                boolean probeBlocked = c.enabled && (probeBlockedChoice(field, c.value) || knownFailedChoice(field, c.value));
                if ((c.enabled && !probeBlocked) || "olog2".equals(c.value)) continue;
                Choice open = new Choice(c.value, c.label.replace(" (needs OS camera update)", ""), true);
                open.conflict = true;
                choices.set(i, open);
            }
        }
        return new Entry(field, value == null ? text(R.string.quick_unknown) : value, detail, choices);
    }

    /** The stored device probe says this exact combination does not work: keep it selectable, via the confirm dialog. */
    private boolean probeBlockedChoice(Field field, String value) {
        String resolution = PreferenceKeys.getVideoResolution();
        int requestedFps = fps();
        String codec = PreferenceKeys.isVideoApv() ? "apv" : PreferenceKeys.isVideoHevc() ? "hevc" : "avc";
        boolean hdr = !"sdr8".equals(color()) && !"sdr10".equals(color());
        try {
            switch (field) {
                case RESOLUTION: resolution = value; break;
                case FPS:
                    if (value.startsWith("slow")) return false;
                    requestedFps = PreferenceKeys.isVideoLab() ? Integer.parseInt(value)
                            : VideoModeSupport.fpsForMode(Integer.parseInt(value));
                    if (requestedFps == 0) requestedFps = 30;
                    break;
                case COLOR: hdr = !"sdr8".equals(value) && !"sdr10".equals(value); break;
                case OUTPUT: codec = value; break;
                default: return false;
            }
        } catch (RuntimeException e) {
            return false;
        }
        return com.particlesdevs.photoncamera.probe.ProbeGate.blockedNow(context, resolution, requestedFps, codec, hdr);
    }

    private boolean knownFailedChoice(Field field, String value) {
        String resolution = PreferenceKeys.getVideoResolution(), requestedColor = color();
        int requestedFps = fps(), requestedBitrate = bitrate();
        boolean hevc = PreferenceKeys.isVideoHevc();
        switch (field) {
            case RESOLUTION: resolution = value; break;
            case FPS:
                if (value.startsWith("slow")) return false;
                requestedFps = PreferenceKeys.isVideoLab() ? Integer.parseInt(value)
                        : VideoModeSupport.fpsForMode(Integer.parseInt(value));
                if (requestedFps == 0) return false;
                break;
            case COLOR:
                requestedColor = value;
                hevc = !"sdr8".equals(value) || hevc;
                break;
            case OUTPUT: hevc = "hevc".equals(value); break;
            case BITRATE: requestedBitrate = Math.multiplyExact(Integer.parseInt(value), 1_000_000); break;
            default: return false;
        }
        return knownFailedVideo(resolution, requestedFps, requestedColor, hevc, requestedBitrate);
    }

    private static String measuredLens(CaptureController camera) {
        String member = camera.seamlessVideoLensId();
        if (member != null) return member;
        return camera.isDirectVideoCameraRoute() ? camera.getVideoModeCameraId() : null;
    }

    private boolean knownFailedVideo(String resolution, int fps, String color, boolean hevc, int bitrate) {
        CaptureController camera = fragment.captureController;
        return camera != null && measuredLens(camera) != null
                && PROFILE.evidence(Build.FINGERPRINT, measuredLens(camera), resolution, fps,
                hevc ? "hevc" : "avc", color, PreferenceKeys.isVideoLabRecordOnlyHdr(), bitrate) == VideoProfile.Evidence.FAILED;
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
        pending.queue(field, value);
        pendingHandler.removeCallbacks(pendingRetry);
        pendingHandler.postDelayed(pendingRetry, 150);
    }

    /** Auto-adjustment notes from one change, shown as a single notice. */
    private final java.util.List<String> notices = new java.util.ArrayList<>();
    private boolean confirmedConflict;
    private final java.util.List<String> infoNotices = new java.util.ArrayList<>();

    private boolean selectOwned(CaptureController camera, Field field, String value) {
        return selectOwned(camera, field, value, null);
    }

    private boolean selectOwned(CaptureController camera, Field field, String value, WideSelection wide) {
        final String pickedValue = value;
        notices.clear();
        infoNotices.clear();
        if (!camera.canEditCaptureConfiguration()) {
            if (camera.mIsRecordingVideo) PhotonCamera.showToast(R.string.quick_stop_recording);
            else deferSelection(field, value);
            return false;
        }
        pending.clear();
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
        if (video() && !rawVideo() && field == Field.FPS) {
            boolean slow = value.startsWith("slow");
            int index = Integer.parseInt(slow ? value.substring(4) : value);
            int rate = slow || (PreferenceKeys.isVideoLab() && !PreferenceKeys.isVideoLabSlowMotion())
                    ? index : VideoModeSupport.fpsForMode(index);
            if (rate > PROFILE.regularMax() && (slow
                    ? com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked()
                    : VideoModeSupport.halHfrBroken())) {
                int fallback = PROFILE.framingFps(PreferenceKeys.getVideoResolution(), PROFILE.regularMax());
                if (PreferenceKeys.isVideoApv() && apvRoute(PreferenceKeys.getVideoResolution(), fallback, color()) == null)
                    fallback = Math.min(fallback, PROFILE.apvMax());
                String replacement = Integer.toString(PreferenceKeys.isVideoLab() && !PreferenceKeys.isVideoLabSlowMotion()
                        ? fallback : VideoModeSupport.modeForFps(fallback));
                ConflictConfirm.ask(rate + " fps cannot use this phone’s high-speed camera session. Use regular video at "
                        + fallback + " fps instead?", () -> select(Field.FPS, replacement));
                return false;
            }
            if (slow && selected.conflict) {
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
            WideSelection previous = "wide".equals(value) ? wideSelections.get(camera.getVideoModeCameraId()) : null;
            if (previous != null && (!target.equals(previous.resolution) || previous.adjustedRate != fps()
                    || previous.apv != PreferenceKeys.isVideoApv()
                    || !previous.color.equals(color()))) previous = null;
            return selectOwned(camera, Field.RESOLUTION, target, previous);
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
        boolean framed = video() && field == Field.RESOLUTION && !"wide".equals(VideoFraming.aspect(value));
        if (video() && !rawVideo() && !PreferenceKeys.isVideoApv() && camera.isDirectVideoCameraRoute()
                && (field == Field.COLOR || field == Field.RESOLUTION || field == Field.FPS && !value.startsWith("slow"))
                && "hdr10".equals(field == Field.COLOR ? value : color())) {
            String size = field == Field.RESOLUTION ? value : PreferenceKeys.getVideoResolution();
            int rate = field == Field.FPS ? (PreferenceKeys.isVideoLab() ? Integer.parseInt(value)
                    : VideoModeSupport.fpsForMode(Integer.parseInt(value))) : fps();
            VideoTrial pq = PROFILE.measuredRoute(Build.FINGERPRINT, camera.getVideoModeCameraId(), size,
                    rate, "hevc", "hdr10", bitrate() / 1_000_000);
            if (pq != null && (pq.recordOnly() != PreferenceKeys.isVideoLabRecordOnlyHdr() || selected.conflict))
                return selectMeasured(pq);
            if (pq == null && (selected.conflict || framed)) {
                VideoTrial apv = apvRoute(size, rate, "hdr10");
                if (apv != null) return selectMeasured(apv);
            }
        }
        if (video() && !rawVideo() && PreferenceKeys.isVideoApv() && (!framed || PreferenceKeys.isVideoLabRecordOnlyHdr())
                && (field == Field.COLOR || field == Field.RESOLUTION || (field == Field.FPS && !value.startsWith("slow")))) {
            String size = field == Field.RESOLUTION ? value : PreferenceKeys.getVideoResolution();
            int rate = field == Field.FPS ? (PreferenceKeys.isVideoLab() ? Integer.parseInt(value)
                    : VideoModeSupport.fpsForMode(Integer.parseInt(value))) : fps();
            String transfer = field == Field.COLOR ? value : currentVideoCombo().color;
            VideoTrial route = apvRoute(size, rate, transfer);
            if (route != null) return selectMeasured(route);
        }
        WideSelection remember = null;
        if (!framed && wide == null && selected.conflict && !confirmedConflict && video() && !rawVideo()) return resolveVideoPick(camera, field, pickedValue);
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
                if (framed) {
                    StreamConfigurationMap map = streams();
                    Size output = Size.parseSize(value);
                    if (map == null || map.getOutputSizes(MediaRecorder.class) == null
                            || !Arrays.asList(map.getOutputSizes(MediaRecorder.class)).contains(output)) {
                        PhotonCamera.showToast(R.string.quick_unavailable);
                        return false;
                    }
                    long period = map.getOutputMinFrameDuration(MediaRecorder.class, output);
                    int requested = fps();
                    VideoPickResolver.Combo current = currentVideoCombo();
                    int rate = PROFILE.framingRate(value, requested, period);
                    if (rate != requested && camera.isDirectVideoCameraRoute()) {
                        VideoTrial exact = PROFILE.measuredRoute(Build.FINGERPRINT, camera.getVideoModeCameraId(),
                                value, requested, current.codec, current.color, current.mbps);
                        if (exact != null && !exact.recordOnly()) {
                            rate = requested;
                            if (current.mbps != exact.mbps() || PreferenceKeys.isVideoBitrateAuto())
                                infoNotices.add("Use " + exact.mbps() + " Mbit/s target for " + value + " at " + rate + " fps");
                            changes.put(Key.KEY_VIDEO_LAB, "1");
                            changes.put(Key.KEY_VIDEO_LAB_COLOR, current.color);
                            changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(exact.mbps()));
                            changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
                            changes.put(Key.KEY_VIDEO_HDR_SESSION_TYPE, "0");
                        }
                    }
                    if (rate == 0) {
                        PhotonCamera.showToast(R.string.quick_unavailable);
                        return false;
                    }
                    if (rate != requested) {
                        infoNotices.add(value + " requires " + rate + " fps");
                    }
                    if (PreferenceKeys.isVideoLabSlowMotion() || PreferenceKeys.isVideoLabRecordOnlyHdr()) {
                        infoNotices.add("Use regular video with preview");
                        changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                        changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                        changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "0");
                    }
                    changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(VideoModeSupport.modeForFps(rate)));
                    changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(rate));
                    String old = PreferenceKeys.getVideoResolution();
                    if ("wide".equals(VideoFraming.aspect(old)) && PROFILE.sizes().contains(old)
                            && !PreferenceKeys.isVideoLabSlowMotion() && !PreferenceKeys.isVideoLabRecordOnlyHdr()) {
                        remember = new WideSelection(old, PreferenceKeys.getFpsMode(), requested,
                                PreferenceKeys.isVideoLab(), PreferenceKeys.isVideoApv(), color(), rate,
                                current.mbps, PreferenceKeys.isVideoBitrateAuto());
                    }
                } else if (wide != null) {
                    changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(wide.fpsMode));
                    changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(wide.labFps));
                    changes.put(Key.KEY_VIDEO_LAB, wide.lab ? "1" : "0");
                    changes.put(Key.KEY_VIDEO_BITRATE, wide.autoBitrate ? "0" : Integer.toString(wide.bitrate));
                } else if (video() && !rawVideo() && !PreferenceKeys.isVideoLab()) resolveEightK(changes, value);
                changes.put(rawVideo() ? Key.KEY_RAWVIDEO_DOWNSCALE_4X
                        : video() ? Key.KEY_VIDEO_RESOLUTION : Key.KEY_PHOTO_RESOLUTION,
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
                else if (video()) {
                    changes.put(Key.KEY_VIDEO_HEVC, "hevc".equals(value) ? "1" : "0");
                    if ("avc".equals(value)) changes.put(Key.KEY_VIDEO_HDR, "0");
                    if ("avc".equals(value) && PreferenceKeys.isVideoLab()) {
                        changes.put(Key.KEY_VIDEO_LAB, "0");
                        changes.put(Key.KEY_VIDEO_HDR, "0");
                        changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(VideoModeSupport.modeForFps(fps())));
                        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(bitrate() / 1_000_000));
                    }
                }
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
                if (!video()) changes.put(Key.KEY_COLOR_METHOD, value);
                else if (PreferenceKeys.isVideoLab() || !"sdr8".equals(value)) {
                    if (!PreferenceKeys.isVideoLab()) {
                        changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(fps()));
                        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(bitrate() / 1_000_000));
                    }
                    changes.put(Key.KEY_VIDEO_LAB, "1");
                    changes.put(Key.KEY_VIDEO_HEVC, "1");
                    changes.put(Key.KEY_VIDEO_LAB_COLOR, value);
                    changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                    changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                } else changes.put(Key.KEY_VIDEO_HDR, "0");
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
                if (video() && PreferenceKeys.isVideoLabSlowMotion()) {
                    changes.put(Key.KEY_VIDEO_LAB, "0");
                    changes.put(Key.KEY_VIDEO_HEVC, "1");
                    changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                    changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                    changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "0");
                    changes.put(Key.KEY_FPS_PREVIEW, value);
                    break;
                }
                boolean labFps = false;
                int pickedMode = -1;
                try {
                    int n = Integer.parseInt(value);
                    pickedMode = PreferenceKeys.isVideoLab() && n >= 10 ? VideoModeSupport.modeForFps(n) : n;
                } catch (IllegalArgumentException ignored) { }
                int pickedFps = pickedMode > 0 ? VideoModeSupport.fpsForMode(pickedMode) : 0;
                boolean fpsMovesRes = video() && !rawVideo() && !PreferenceKeys.isVideoLab() && pickedFps > PROFILE.regularMax();
                if (fpsMovesRes) {
                    java.util.List<int[]> hs = new java.util.ArrayList<>();
                    for (VideoModeSupport.HighSpeedRange hr : VideoModeSupport.constrainedHighSpeedRanges(characteristics()))
                        hs.add(new int[]{hr.size().getWidth(), hr.size().getHeight(), hr.lowerFps(), hr.upperFps()});
                    String want = VideoCapabilityMatrix.highSpeedResolution(pickedFps, hs);
                    String cur = PreferenceKeys.getVideoResolution();
                    if (want == null && VideoCodecSupport.isEightKOutput(cur)) want = VideoCapabilityMatrix.resolutionForFps(pickedFps, hs);
                    if (want != null && !want.equals(cur)) {
                        changes.put(Key.KEY_VIDEO_RESOLUTION, want);
                        infoNotices.add(pickedFps + " fps is only supported up to " + want + ". Resolution set to " + want + ".");
                    }
                    int mbps = bitrate() / 1_000_000;
                    if (want != null && VideoCapabilityMatrix.highSpeedResolution(pickedFps, hs) != null
                            && mbps > VideoCapabilityMatrix.HIGH_SPEED_MAX_MBPS) {
                        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(VideoCapabilityMatrix.HIGH_SPEED_MAX_MBPS));
                        infoNotices.add(pickedFps + " fps high-speed recording caps bitrate at "
                                + VideoCapabilityMatrix.HIGH_SPEED_MAX_MBPS + " Mbit/s.");
                    }
                }
                if (video() && !rawVideo() && pickedMode > 0 && !fpsMovesRes
                        && (!PreferenceKeys.isVideoLab() || PreferenceKeys.isVideoApv())
                        && VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution())) {
                    VideoCapabilityMatrix.Codec was = PreferenceKeys.isVideoApv() ? VideoCapabilityMatrix.Codec.APV
                            : PreferenceKeys.isVideoHevc() ? VideoCapabilityMatrix.Codec.HEVC : VideoCapabilityMatrix.Codec.AVC;
                    VideoCapabilityMatrix.Result r = VideoCapabilityMatrix.resolve(true, was,
                            pickedMode, VideoCapabilityMatrix.Changed.FPS);
                    value = Integer.toString(r.fpsMode);
                    changes.put(Key.KEY_VIDEO_APV, r.codec == VideoCapabilityMatrix.Codec.APV ? "1" : "0");
                    if (PreferenceKeys.isVideoLab()) {
                        if (r.codec == VideoCapabilityMatrix.Codec.APV) labFps = true;
                        else {
                            changes.put(Key.KEY_VIDEO_LAB, "0");
                            changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                            changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                            changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "0");
                        }
                    }
                    if (r.codec != VideoCapabilityMatrix.Codec.APV) {
                        changes.put(Key.KEY_VIDEO_HEVC, "1");
                        if (PreferenceKeys.isVideoHdr()) {
                            changes.put(Key.KEY_VIDEO_HDR, "0");
                            infoNotices.add("8K records 8-bit H.265. HDR switched off.");
                        }
                        changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
                        int mbps = bitrate() / 1_000_000;
                        if (mbps < EightKResolver.MIN_MBPS || mbps > EightKResolver.MAX_MBPS) {
                            int fixed = Math.max(EightKResolver.MIN_MBPS, Math.min(EightKResolver.MAX_MBPS, mbps));
                            changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(fixed));
                            infoNotices.add("8K H.265 bitrate set to " + fixed + " Mbit/s.");
                        }
                    }
                    infoNotices.addAll(r.notices);
                }
                if (labFps) changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(VideoModeSupport.fpsForMode(Integer.parseInt(value))));
                changes.put(video() && PreferenceKeys.isVideoLab() && !changes.containsKey(Key.KEY_VIDEO_LAB) && !labFps
                        ? Key.KEY_VIDEO_LAB_FPS : Key.KEY_FPS_PREVIEW, value);
                if (video() && PreferenceKeys.isVideoLab() && PreferenceKeys.isVideoApv()
                        && changes.containsKey(Key.KEY_VIDEO_LAB_FPS) && !changes.containsKey(Key.KEY_FPS_PREVIEW)) {
                    // The APV recorder reads the fps mode, not lab fps.
                    int v = Integer.parseInt(value);
                    changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(v >= 10 ? VideoModeSupport.modeForFps(v) : v));
                }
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
            case BITRATE: changes.put(PreferenceKeys.isVideoLab() ? Key.KEY_VIDEO_BITRATE : Key.KEY_VIDEO_BITRATE, value); break;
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
        if (wide == null && video() && !PreferenceKeys.isVideoLab() && !framed
                && !(field == Field.FPS && value.startsWith("slow"))
                && !(field == Field.RESOLUTION && VideoCodecSupport.isEightKOutput(value))
                && (field == Field.RESOLUTION
                || field == Field.FPS || field == Field.COLOR || field == Field.OUTPUT
                || field == Field.BITRATE)) {
            String resolution = changes.getOrDefault(Key.KEY_VIDEO_RESOLUTION, PreferenceKeys.getVideoResolution());
            int fpsMode = field == Field.FPS ? Integer.parseInt(value) : PreferenceKeys.getFpsMode();
            int requestedFps = field == Field.FPS ? VideoModeSupport.fpsForMode(fpsMode) : fps();
            String requestedColor = changes.getOrDefault(Key.KEY_VIDEO_LAB_COLOR, color());
            boolean hevc = "1".equals(changes.getOrDefault(Key.KEY_VIDEO_HEVC,
                    PreferenceKeys.isVideoHevc() ? "1" : "0"));
            int requestedBitrate = field == Field.BITRATE
                    ? Math.multiplyExact(Integer.parseInt(value), 1_000_000) : changes.containsKey(Key.KEY_VIDEO_BITRATE)
                    ? Math.multiplyExact(Integer.parseInt(changes.get(Key.KEY_VIDEO_BITRATE)), 1_000_000) : bitrate();
            if (verifiedVideo(resolution, requestedFps, requestedColor, hevc,
                    PreferenceKeys.isVideoLabRecordOnlyHdr(), requestedBitrate)
                    && !advertisedVideoOnly(resolution, requestedFps, requestedColor, hevc,
                    requestedBitrate, fpsMode)) {
                changes.remove(Key.KEY_FPS_PREVIEW);
                changes.put(Key.KEY_VIDEO_LAB, "1");
                changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(requestedFps));
                changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(requestedBitrate / 1_000_000));
                changes.put(Key.KEY_VIDEO_LAB_COLOR, requestedColor);
                changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
                changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
                changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
                changes.put(Key.KEY_VIDEO_HDR_SESSION_TYPE, "0");
                changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR,
                        PreferenceKeys.isVideoLabRecordOnlyHdr() ? "1" : "0");
            }
        }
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
                final Field f = field;
                final String v = pickedValue;
                final boolean[] applied = {false};
                ConflictConfirm.ask("This option is only supported with other settings:\n- " + body
                        + "\nSwitch them?", () -> {
                    confirmedConflict = true;
                    try { applied[0] = select(f, v); } finally { confirmedConflict = false; }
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
        SharedPreferences.Editor edit = prefs.edit();
        for (Map.Entry<Key, String> change : changes.entrySet()) edit.putString(change.getKey().mValue, change.getValue());
        edit.apply();
        try {
            PhotonCamera.getSettings().loadCache();
            if (field == Field.SUBJECT || field == Field.RESPONSE) camera.applySubjectFocusConfiguration();
            else if (field == Field.FOCUS || field == Field.AF_AREA) {
                camera.applyFocusConfiguration(field == Field.FOCUS);
                if (field == Field.AF_AREA) camera.applySubjectFocusConfiguration();
            }
            else if (field == Field.FPS && changes.containsKey(Key.KEY_VIDEO_LAB_SLOW_MOTION)) {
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
            if (video() && (field == Field.COLOR || field == Field.RESOLUTION || field == Field.FPS)
                    && PreferenceKeys.isVideoLabRecordOnlyHdr()
                    && VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution())
                    && verifiedVideo(PreferenceKeys.getVideoResolution(), fps(), color(),
                    PreferenceKeys.isVideoHevc(), true)
                    && !PreferenceKeys.isEightKPreviewWarningHidden()) {
                fragment.showEightKPreviewWarning();
            }
            if (remember != null) wideSelections.put(camera.getVideoModeCameraId(), remember);
            if (video() && (field == Field.FPS || field == Field.COLOR || field == Field.OUTPUT
                    || field == Field.BITRATE || (field == Field.RESOLUTION && !framed))) {
                wideSelections.remove(camera.getVideoModeCameraId());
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

    private boolean measuredHere(String size, int rate, String codec, String color, boolean recordOnly, int mbps) {
        CaptureController camera = fragment.captureController;
        return camera != null && measuredLens(camera) != null && PROFILE.measured(Build.FINGERPRINT,
                measuredLens(camera), size, rate, codec, color, recordOnly, mbps);
    }

    private VideoTrial apvRoute(String size, int rate, String color) {
        CaptureController camera = fragment.captureController;
        if (camera == null || !camera.isDirectVideoCameraRoute()) return null;
        return PROFILE.measuredRoute(Build.FINGERPRINT, camera.getVideoModeCameraId(), size, rate,
                "apv", color, bitrate() / 1_000_000);
    }

    List<VideoTrial> apvChoices() {
        List<VideoTrial> result = new ArrayList<>();
        if (!video() || rawVideo() || hyperlapse() || superSteady()) return result;
        String size = PreferenceKeys.getVideoResolution();
        int requested = fps();
        for (int i = PROFILE.colors().size() - 1; i >= 0; i--) {
            String color = PROFILE.colors().get(i);
            if ("sdr8".equals(color)) continue;
            VideoTrial route = apvRoute(size, requested, color);
            // Offer a slower measured HDR route explicitly instead of dropping it from
            // the menu when this lens falls short at the current rate.
            if (route == null && !"sdr10".equals(color)) {
                for (int candidate : PROFILE.rates()) {
                    if (candidate >= requested) continue;
                    route = apvRoute(size, candidate, color);
                    if (route != null) break;
                }
            }
            if (route != null) result.add(route);
        }
        return result;
    }

    boolean acceptApvBitrate(int target) {
        if (!PreferenceKeys.isVideoLab()) return true;
        String size = PreferenceKeys.getVideoResolution();
        int rate = fps();
        String transfer = currentVideoCombo().color;
        if (measuredHere(size, rate, "apv", transfer, PreferenceKeys.isVideoLabRecordOnlyHdr(), target)) return true;
        if ("sdr10".equals(transfer) && VideoCapabilityMatrix.apvKeepsCodec(rate, VideoCodecSupport.isEightKOutput(size))) return true;
        VideoTrial route = apvRoute(size, rate, transfer);
        if (route != null) selectMeasured(route);
        else PhotonCamera.showToast(R.string.quick_unavailable);
        return false;
    }

    void manualBitrateChanged() {
        if (fragment.captureController != null) wideSelections.remove(fragment.captureController.getVideoModeCameraId());
    }

    boolean selectMeasured(VideoTrial route) {
        CaptureController camera = fragment.captureController;
        if (camera == null || !camera.canEditCaptureConfiguration()) return false;
        String lens = camera.getVideoModeCameraId();
        boolean apv = "apv".equals(route.codec());
        String description = (apv ? "APV 10-bit 4:2:2" : "H.265 Main10 4:2:0") + " · " + route.size() + " · " + route.fps() + " fps · "
                + videoColorLabel(route.color()) + "\n" + route.mbps() + " Mbit/s target, not a limit."
                + (apv ? " APV may use over 10 GB/min. Frame timing can vary." : "")
                + (route.recordOnly() ? "\nLive preview pauses during recording." : "\nLive preview stays on.")
                + (PreferenceKeys.getVideoStabilization() != PreferenceKeys.STABILIZATION_OFF ? "\nStabilization switches off." : "");
        ConflictConfirm.ask(description + "\nUse these settings?", () -> {
            if (fragment.captureController != camera || !camera.canEditCaptureConfiguration() || !video()
                    || !java.util.Objects.equals(lens, camera.getVideoModeCameraId())
                    || !measuredHere(route.size(), route.fps(), route.codec(), route.color(), route.recordOnly(), route.mbps())) return;
            wideSelections.remove(lens);
            applyVideoCombo(camera, new VideoPickResolver.Combo(route.size(), route.fps(), route.color(),
                    route.codec(), route.mbps()), true, route.recordOnly(), true);
        });
        return false;
    }

    /** A pick that conflicts with the current combo: confirm the exact changes, or offer Lab. */
    private boolean resolveVideoPick(CaptureController camera, Field field, String value) {
        VideoPickResolver.Combo now = currentVideoCombo();
        if ("apv".equals(now.codec) && (field == Field.RESOLUTION || (field == Field.FPS && !value.startsWith("slow")))) {
            // APV stays APV on a resolution or fps pick while the combination is within its fps limit.
            boolean res = field == Field.RESOLUTION;
            int n = res ? 0 : Integer.parseInt(value);
            int nextFps = res ? now.fps : n >= 10 ? n : n == 0 ? 30 : VideoModeSupport.fpsForMode(n);
            if (VideoCapabilityMatrix.apvKeepsCodec(nextFps,
                    VideoCodecSupport.isEightKOutput(res ? value : now.resolution))) {
                SharedPreferences.Editor e = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences().edit();
                if (res) e.putString(Key.KEY_VIDEO_RESOLUTION.mValue, value);
                else {
                    // The APV recorder reads the fps mode; lab fps keeps the chip in step.
                    e.putString(Key.KEY_FPS_PREVIEW.mValue, Integer.toString(VideoModeSupport.modeForFps(nextFps)));
                    e.putString(Key.KEY_VIDEO_LAB_FPS.mValue, Integer.toString(nextFps));
                }
                e.apply();
                PhotonCamera.getSettings().loadCache();
                camera.beginPreviewModeChange();
                camera.restartCamera();
                owner.refreshCaptureSettings();
                return true;
            }
        }
        VideoPickResolver.Dimension dimension;
        Object picked;
        switch (field) {
            case RESOLUTION: dimension = VideoPickResolver.Dimension.RESOLUTION; picked = value; break;
            case COLOR: dimension = VideoPickResolver.Dimension.COLOR; picked = value; break;
            case OUTPUT: dimension = VideoPickResolver.Dimension.CODEC; picked = value; break;
            case BITRATE: dimension = VideoPickResolver.Dimension.BITRATE; picked = Integer.parseInt(value); break;
            default:
                dimension = VideoPickResolver.Dimension.FPS;
                int n = Integer.parseInt(value);
                picked = PreferenceKeys.isVideoLab() ? n : n == 0 ? 30 : VideoModeSupport.fpsForMode(n);
        }
        java.util.List<String> resolutions = new java.util.ArrayList<>();
        for (Choice c : safeEntry(Field.RESOLUTION).choices) resolutions.add(c.value);
        resolutions.sort((a, b) -> pixels(b) - pixels(a));
        // A framing conflict is not a request to change transfer function. Prefer
        // the current color, rate and bitrate before other ranked profile values.
        boolean framing = dimension == VideoPickResolver.Dimension.RESOLUTION;
        VideoPickResolver.Options options = new VideoPickResolver.Options(prefer(resolutions, now.resolution),
                framing ? prefer(PROFILE.rates(), now.fps) : PROFILE.rates(),
                prefer(PROFILE.colors(), now.color), prefer(PROFILE.codecs(), now.codec),
                framing ? prefer(PROFILE.bitrates(), now.mbps) : PROFILE.bitrates());
        VideoPickResolver.Result result = VideoPickResolver.resolve(now, dimension, picked, options,
                c -> comboOk(c, true), c -> comboOk(c, false));
        final VideoPickResolver.Combo target = result.combo;
        final boolean lab = result.kind == VideoPickResolver.Kind.LAB;
        String body = result.changes.isEmpty() ? "" : "\n- " + android.text.TextUtils.join("\n- ", result.changes);
        String message = lab
                ? "No verified combination supports this option. Video Lab (unverified) can try it:" + body
                        + "\nSwitch to Video Lab?"
                : "This option is only supported with other settings:" + body + "\nSwitch them?";
        ConflictConfirm.ask(message, lab ? "Use Lab (unverified)" : null,
                () -> {
                    applyVideoCombo(camera, target, lab);
                    if (!result.changes.isEmpty())
                        com.particlesdevs.photoncamera.util.UserMessages.info((lab ? "Lab: " : "Adjusted: ")
                                + android.text.TextUtils.join(", ", result.changes));
                });
        return false;
    }

    private static <T> List<T> prefer(List<T> ranked, T current) {
        if (!ranked.contains(current) || ranked.get(0).equals(current)) return ranked;
        List<T> result = new ArrayList<>(ranked);
        result.remove(current);
        result.add(0, current);
        return result;
    }

    private static int pixels(String size) {
        try { Size s = Size.parseSize(size); return s.getWidth() * s.getHeight(); }
        catch (RuntimeException e) { return 0; }
    }

    private boolean comboOk(VideoPickResolver.Combo c, boolean verified) {
        boolean hevc = !"avc".equals(c.codec);
        if ((c.fps > PROFILE.framingFps(c.resolution, c.fps)
                && !measuredHere(c.resolution, c.fps, c.codec, c.color, false, c.mbps))
                || (VideoModeSupport.halHfrBroken() && c.fps > PROFILE.regularMax())) return false;
        if (knownFailedVideo(c.resolution, c.fps, c.color, hevc, c.mbps * 1_000_000)) return false;
        if (!hevc && !"sdr8".equals(c.color)) return false;
        int bitrate = c.mbps * 1_000_000;
        if (verified && com.particlesdevs.photoncamera.probe.ProbeGate.blockedNow(context, c.resolution, c.fps,
                c.codec, !"sdr8".equals(c.color) && !"sdr10".equals(c.color))) return false;
        try {
            if (!verified) {
                Size s = Size.parseSize(c.resolution);
                return VideoCodecSupport.advertisesQuickVideoFormat(s.getWidth(), s.getHeight(), c.fps,
                        bitrate, hevc, !"sdr8".equals(c.color), true);
            }
            int mode = VideoModeSupport.modeForFps(c.fps);
            return verifiedVideo(c.resolution, c.fps, c.color, hevc, false, bitrate)
                    || advertisedVideoOnly(c.resolution, c.fps, c.color, hevc, bitrate, mode);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private void applyVideoCombo(CaptureController camera, VideoPickResolver.Combo c, boolean lab) {
        applyVideoCombo(camera, c, lab, false, false);
    }

    private void applyVideoCombo(CaptureController camera, VideoPickResolver.Combo c, boolean lab, boolean recordOnly, boolean measured) {
        Map<Key, String> changes = new LinkedHashMap<>();
        boolean sdr = "sdr8".equals(c.color);
        // Rates the ordinary recorder cannot start (4K60 here) must go to Lab, or Record does nothing.
        boolean useLab = !"avc".equals(c.codec) && (lab || !sdr || PreferenceKeys.isVideoLab()
                || "hevc".equals(c.codec) && !advertisedVideoOnly(c.resolution, c.fps, c.color, true,
                        c.mbps * 1_000_000, VideoModeSupport.modeForFps(c.fps)));
        changes.put(Key.KEY_VIDEO_RESOLUTION, c.resolution);
        changes.put(Key.KEY_VIDEO_APV, "apv".equals(c.codec) ? "1" : "0");
        changes.put(Key.KEY_VIDEO_HEVC, "avc".equals(c.codec) ? "0" : "1");
        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(c.mbps));
        changes.put(Key.KEY_VIDEO_LAB, useLab ? "1" : "0");
        changes.put(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, recordOnly ? "1" : "0");
        if (measured) {
            changes.put(Key.KEY_VIDEO_HDR, "0");
            changes.put(Key.KEY_VIDEO_HDR_SESSION_TYPE, "0");
            changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
            changes.put(Key.KEY_EIS_PHOTO, Integer.toString(PreferenceKeys.STABILIZATION_OFF));
            changes.put(Key.KEY_VIDEO_OIS, "0");
            changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(VideoModeSupport.modeForFps(c.fps)));
        }
        if (useLab) {
            changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(c.fps));
            changes.put(Key.KEY_VIDEO_LAB_COLOR, c.color);
            changes.put(Key.KEY_VIDEO_LAB_SLOW_MOTION, "0");
            changes.put(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "0");
        } else {
            changes.put(Key.KEY_VIDEO_HDR, "0");
            changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(VideoModeSupport.modeForFps(c.fps)));
        }
        SharedPreferences live = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences();
        SharedPreferences rollback = PhotonCamera.getAppContext().getSharedPreferences(LabRollback.FILE, Context.MODE_PRIVATE);
        if (!useLab) LabRollback.clear(rollback);
        else if (!PreferenceKeys.isVideoLab()) LabRollback.save(live, rollback, LabRollback.keys());
        SharedPreferences.Editor edit = live.edit();
        for (Map.Entry<Key, String> change : changes.entrySet()) edit.putString(change.getKey().mValue, change.getValue());
        edit.apply();
        PhotonCamera.getSettings().loadCache();
        camera.beginPreviewModeChange();
        camera.restartCamera();
        owner.refreshCaptureSettings();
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
            changes.put(Key.KEY_VIDEO_RESOLUTION, VideoCodecSupport.EIGHT_K_OUTPUT);
            resolveEightK(changes, VideoCodecSupport.EIGHT_K_OUTPUT);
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

    private static final String EIGHT_K_SAVED = "pref_8k_saved_settings", EIGHT_K_ENTERED = "pref_8k_entered_settings";

    private EightKResolver.Settings currentVideoSettings() {
        String ses = PreferenceKeys.getVideoSdrSessionType();
        return new EightKResolver.Settings(PreferenceKeys.isVideoHevc(), PreferenceKeys.isVideoHdr(),
                PreferenceKeys.getFpsMode(), ses == null || ses.isEmpty() ? 0 : Integer.parseInt(ses),
                PreferenceKeys.getVideoBitrateMbps());
    }

    private static String encode(EightKResolver.Settings s) {
        return (s.hevc ? 1 : 0) + "," + (s.hdr ? 1 : 0) + "," + s.fpsMode + "," + s.sessionType + "," + s.mbps;
    }

    private static EightKResolver.Settings decode(String v) {
        if (v == null) return null;
        String[] p = v.split(",");
        return new EightKResolver.Settings("1".equals(p[0]), "1".equals(p[1]), Integer.parseInt(p[2]),
                Integer.parseInt(p[3]), Integer.parseInt(p[4]));
    }

    private static void putSettings(Map<Key, String> changes, EightKResolver.Settings s) {
        changes.put(Key.KEY_VIDEO_HEVC, s.hevc ? "1" : "0");
        changes.put(Key.KEY_VIDEO_HDR, s.hdr ? "1" : "0");
        changes.put(Key.KEY_FPS_PREVIEW, Integer.toString(s.fpsMode));
        changes.put(Key.KEY_VIDEO_SDR_SESSION_TYPE, Integer.toString(s.sessionType));
        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(s.mbps));
    }

    /** Entering 8K moves the other settings to a valid set and remembers them; leaving restores them. */
    private void resolveEightK(Map<Key, String> changes, String newResolution) {
        boolean was8k = VideoCodecSupport.isEightKOutput(PreferenceKeys.getVideoResolution());
        boolean to8k = VideoCodecSupport.isEightKOutput(newResolution);
        SharedPreferences p = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences();
        EightKResolver.Settings now = currentVideoSettings();
        if (to8k && !was8k) {
            EightKResolver.Result r = EightKResolver.toEightK(now, null, PreferenceKeys.isVideoApv());
            p.edit().putString(EIGHT_K_SAVED, encode(now)).putString(EIGHT_K_ENTERED, encode(r.settings)).apply();
            putSettings(changes, r.settings);
            if (!r.changes.isEmpty()) infoNotices.add("8K: " + android.text.TextUtils.join(", ", r.changes));
        } else if (!to8k && was8k) {
            EightKResolver.Settings saved = decode(p.getString(EIGHT_K_SAVED, null));
            EightKResolver.Settings entered = decode(p.getString(EIGHT_K_ENTERED, null));
            if (saved != null && entered != null) {
                EightKResolver.Settings back = EightKResolver.restore(saved, now, entered);
                if (!back.equals(now)) {
                    putSettings(changes, back);
                    com.particlesdevs.photoncamera.util.UserMessages.info("Restored previous video settings");
                }
            }
            p.edit().remove(EIGHT_K_SAVED).remove(EIGHT_K_ENTERED).apply();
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
    private boolean advertisedVideo(String resolution, int fps, String color, boolean hevc, int bitrate) {
        return advertisedVideo(resolution, fps, color, hevc, bitrate, PreferenceKeys.getFpsMode());
    }
    private boolean advertisedVideo(String resolution, int fps, String color, boolean hevc, int bitrate, int fpsMode) {
        if (knownFailedVideo(resolution, fps, color, hevc, bitrate)) return false;
        return ((PreferenceKeys.isVideoLab() || fpsMode != 0) && verifiedVideo(resolution,
                fps, color, hevc, PreferenceKeys.isVideoLabRecordOnlyHdr(), bitrate))
                || advertisedVideoOnly(resolution, fps, color, hevc, bitrate, fpsMode);
    }
    private boolean verifiedVideo(String resolution, int fps, String color, boolean hevc,
                                  boolean recordOnlyHdr) {
        return verifiedVideo(resolution, fps, color, hevc, recordOnlyHdr, bitrate());
    }
    private boolean verifiedVideo(String resolution, int fps, String color, boolean hevc,
                                  boolean recordOnlyHdr, int bitrate) {
        CaptureController camera = fragment.captureController;
        return camera != null && measuredLens(camera) != null
                && PROFILE.evidence(Build.FINGERPRINT, measuredLens(camera), resolution, fps,
                hevc ? "hevc" : "avc", color, recordOnlyHdr, bitrate) == VideoProfile.Evidence.SUPPORTED;
    }
    private boolean advertisedVideoOnly(String resolution, int fps, String color, boolean hevc, int bitrate, int fpsMode) {
        if (resolution == null) return false;
        if (knownFailedVideo(resolution, fps, color, hevc, bitrate)) return false;
        Size size = Size.parseSize(resolution);
        if (PROFILE.allowUnlistedEightK() && !PreferenceKeys.isVideoLab() && VideoCodecSupport.isEightKOutput(resolution)) {
            String saved = PreferenceKeys.getVideoSdrSessionType();
            int session = saved == null || saved.isEmpty()
                    ? fragment.captureController.sessionType : Integer.parseInt(saved);
            if (!VideoCodecSupport.matchesEightKSettings(
                    hevc, !"sdr8".equals(color), fpsMode, session, bitrate / 1_000_000)) return false;
            return true;
        }
        boolean hdr = "hlg10".equals(color) || "hdr10".equals(color);
        StreamConfigurationMap map = streams();
        if (PreferenceKeys.isVideoLab() || !"sdr8".equals(color)) {
            // Lab requests remain regular-session probes, never an implicit high-speed substitution.
            if (!advertisedFps(fps)) return false;
            Size[] sizes = map == null ? null : map.getOutputSizes(MediaRecorder.class);
            if (sizes == null || !Arrays.asList(sizes).contains(size)) return false;
            long minimum = map.getOutputMinFrameDuration(MediaRecorder.class, size);
            if (minimum > 0 && minimum > (1_000_000_000L + fps - 1) / fps) return false;
        } else {
            try {
                Range<Integer> highSpeed = VideoModeSupport.requireCameraRoute(characteristics(), size, fps, hdr);
                if (highSpeed != null && (fragment.captureController == null
                        || !fragment.captureController.isDirectVideoCameraRoute())) return false;
            } catch (IllegalArgumentException unavailable) {
                return false;
            }
        }
        if (hdr) {
            if (Build.VERSION.SDK_INT < 33 || characteristics() == null) return false;
            DynamicRangeProfiles profiles = characteristics().get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            long profile = "hlg10".equals(color) ? DynamicRangeProfiles.HLG10 : DynamicRangeProfiles.HDR10;
            if (profiles == null || !profiles.getSupportedProfiles().contains(profile)) return false;
            if (!PreferenceKeys.isVideoLabRecordOnlyHdr()) {
                java.util.Set<Long> compatible = profiles.getProfileCaptureRequestConstraints(profile);
                if (!compatible.isEmpty() && !compatible.contains(DynamicRangeProfiles.STANDARD)) return false;
            }
        } else if (PreferenceKeys.isVideoLabRecordOnlyHdr() && PreferenceKeys.isVideoLab()) return false;
        return VideoCodecSupport.advertisesQuickVideoFormat(size.getWidth(), size.getHeight(), fps,
                bitrate, hevc, !"sdr8".equals(color),
                fps > PROFILE.regularMax() || (PreferenceKeys.isVideoLab() && hevc) || !"sdr8".equals(color));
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
            WideSelection previous = wideSelections.get(fragment.captureController.getVideoModeCameraId());
            if (previous != null && previous.apv == PreferenceKeys.isVideoApv() && previous.color.equals(color())
                    && previous.adjustedRate == fps()) return previous.resolution;
            return PROFILE.wideFallback();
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
