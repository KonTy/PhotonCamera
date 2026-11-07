package com.particlesdevs.photoncamera.ui.camera;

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
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.processing.encoder.HeicSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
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
        SUBJECT(R.string.quick_subject), RESPONSE(R.string.quick_subject_response),
        SEQUENCE(R.string.quick_interval_count), INTERVAL(R.string.quick_interval_period);
        final int title;
        Field(int title) { this.title = title; }
    }

    static final class Choice {
        final String value, label;
        final boolean enabled;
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
    private String text(int id) { return context.getString(id); }
    private Choice choice(String value, String label) { return new Choice(value, label, true); }
    private CameraCharacteristics characteristics() { return CaptureController.mCameraCharacteristics; }
    private StreamConfigurationMap streams() {
        return characteristics() == null ? null
                : characteristics().get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    }

    List<Entry> entries() {
        List<Entry> result = new ArrayList<>();
        Field[] fields = CameraUIViewImpl.videoFamily(mode())
                ? new Field[]{Field.PIPELINE, Field.RESOLUTION, Field.OUTPUT, Field.COLOR, Field.FPS,
                Field.ASPECT, Field.FOCUS, Field.AF_AREA, Field.STABILIZATION, Field.BITRATE}
                : new Field[]{Field.PIPELINE, Field.RESOLUTION, Field.OUTPUT, Field.COLOR, Field.FPS,
                Field.ASPECT, Field.FOCUS, Field.AF_AREA, Field.METERING, Field.BRACKET};
        for (Field field : fields) result.add(safeEntry(field));
        if (mode() == CameraMode.PHOTO || mode() == CameraMode.VIDEO) {
            result.add(safeEntry(Field.SUBJECT));
            result.add(safeEntry(Field.RESPONSE));
        }
        if (mode() == CameraMode.PHOTO || mode() == CameraMode.NIGHT) {
            result.add(safeEntry(Field.SEQUENCE));
            result.add(safeEntry(Field.INTERVAL));
        }
        return result;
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
            case SUBJECT:
                int reason = fragment.captureController == null ? R.string.quick_busy
                        : fragment.captureController.getSubjectFocusUnavailableReason();
                value = PreferenceKeys.isTappedSubjectFocus() ? PreferenceKeys.getSubjectFocusTarget().name() : "OFF";
                choices.add(choice("OFF", text(R.string.subject_controls_off)));
                choices.add(new Choice("FACE", text(R.string.subject_controls_face), reason == 0));
                choices.add(new Choice("EYE", text(R.string.subject_controls_eye), reason == 0));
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
                        : new CameraMode[]{CameraMode.PHOTO, CameraMode.NIGHT, CameraMode.MOTION, CameraMode.UNLIMITED};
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
                    String[] sizes = context.getResources().getStringArray(R.array.video_resolution_entryvalues);
                    for (String size : sizes) {
                        if (VideoCodecSupport.FORCED_EIGHT_K_OUTPUT.equals(size)) continue;
                        choices.add(new Choice(size, size, advertisedVideo(size, fps(), color(),
                                PreferenceKeys.isVideoHevc(), bitrate())));
                    }
                } else {
                    value = mode() == CameraMode.UNLIMITED ? "native" : PreferenceKeys.getPhotoResolution();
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
                            && (fps() == 24 || fps() == 30 || fps() == 60)
                            && advertisedVideo(PreferenceKeys.getVideoResolution(),
                            fps(), "sdr8", false, bitrate())));
                    choices.add(new Choice("hevc", "HEVC / H.265", advertisedVideo(
                            PreferenceKeys.getVideoResolution(), fps(), color(), true, bitrate())));
                } else {
                    value = PreferenceKeys.isSaveRaw() == 2 ? "jpeg2"
                            : (PreferenceKeys.isHeicSave() ? "heic" : "jpeg") + PreferenceKeys.isSaveRaw();
                    boolean raw = fragment.captureController != null
                            && fragment.captureController.getCaptureFormat() == CaptureController.RAW_FORMAT;
                    choices.add(choice("jpeg0", "JPEG"));
                    choices.add(new Choice("jpeg1", "RAW + JPEG", raw));
                    choices.add(new Choice("jpeg2", "RAW", raw));
                    boolean heic = HeicSupport.isHeicEncodeSupported();
                    choices.add(new Choice("heic0", "HEIC", heic));
                    choices.add(new Choice("heic1", "RAW + HEIC", raw && heic));
                }
                break;
            case COLOR:
                if (rawVideo()) {
                    value = "raw";
                    choices.add(choice("raw", "Sensor RAW"));
                    detail = text(R.string.quick_raw_color);
                } else if (video()) {
                    value = color();
                    for (String color : new String[]{"sdr8", "sdr10", "hlg10", "hdr10"})
                        choices.add(new Choice(color, videoColorLabel(color), advertisedVideo(
                                PreferenceKeys.getVideoResolution(), fps(), color,
                                !"sdr8".equals(color) || PreferenceKeys.isVideoHevc(), bitrate())));
                    choices.add(new Choice("olog2", "O-Log2 (unavailable)", false));
                    detail += "\n" + text(R.string.quick_olog_unavailable);
                } else {
                    value = Integer.toString(PreferenceKeys.getColorMethodValue());
                    String[] labels = context.getResources().getStringArray(R.array.colorset_entries);
                    String[] values = context.getResources().getStringArray(R.array.colorset_entryValues);
                    for (int i = 0; i < values.length; i++) choices.add(new Choice(values[i], labels[i],
                            PreferenceKeys.isSaveRaw() != 2));
                    detail = text(R.string.quick_photo_color);
                }
                break;
            case FPS:
                value = video() && PreferenceKeys.isVideoLab()
                        ? PreferenceKeys.getVideoLabFps() : Integer.toString(PreferenceKeys.getFpsMode());
                if (video() && PreferenceKeys.isVideoLab()) {
                    for (String fps : new String[]{"24", "30", "50", "60", "90", "120"})
                        choices.add(new Choice(fps, fps + " fps", advertisedVideo(
                                PreferenceKeys.getVideoResolution(), Integer.parseInt(fps), color(),
                                PreferenceKeys.isVideoHevc(), bitrate())));
                } else {
                    choices.add(new Choice("0", "Auto", !video() || advertisedVideo(
                            PreferenceKeys.getVideoResolution(), 30, color(),
                            PreferenceKeys.isVideoHevc(), bitrate(), 0)));
                    for (int i = 1; i <= 3; i++) {
                        int rate = new int[]{0, 24, 30, 60}[i];
                        choices.add(new Choice(Integer.toString(i), rate + " fps",
                                video() ? advertisedVideo(PreferenceKeys.getVideoResolution(), rate,
                                        color(), PreferenceKeys.isVideoHevc(), bitrate(), i) : advertisedFps(rate)));
                    }
                    if (!rawVideo() && !video()) detail = text(R.string.quick_preview_fps);
                }
                break;
            case ASPECT:
                value = video() ? "wide" : rawVideo() ? (PreferenceKeys.isRawVideoCrop169() ? "wide" : "native")
                        : (PreferenceKeys.isAspect169On() ? "wide" : "native");
                choices.add(new Choice("native", text(R.string.quick_native), !video()));
                choices.add(new Choice("wide", "16:9", !video()));
                if (video()) detail = text(R.string.quick_video_native_aspect);
                break;
            case FOCUS:
                value = Integer.toString(video() ? PreferenceKeys.getVideoAfMode() : PreferenceKeys.getAfMode());
                int[] available = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                for (int af : new int[]{CaptureRequest.CONTROL_AF_MODE_AUTO,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO})
                    choices.add(new Choice(Integer.toString(af), focusLabel(af), contains(available, af)));
                break;
            case AF_AREA:
                value = PreferenceKeys.getAfRegionPolicy();
                Integer maximum = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
                choices.add(choice("legacy", text(R.string.quick_legacy_area)));
                choices.add(choice("auto", text(R.string.quick_auto_area)));
                choices.add(new Choice("center", text(R.string.quick_center_area), maximum != null && maximum >= 1));
                choices.add(new Choice("regions", text(R.string.quick_multi_area), maximum != null && maximum >= 3));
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
            case STABILIZATION:
                value = video() ? (PreferenceKeys.isEisPhotoOn() ? "1" : "0") : "n/a";
                int[] eis = characteristics() == null ? null
                        : characteristics().get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES);
                choices.add(new Choice("0", "EIS off", video()));
                choices.add(new Choice("1", "EIS on", video()
                        && contains(eis, CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON)));
                if (!video()) choices.add(new Choice("n/a", text(R.string.quick_raw_color), false));
                break;
            case BITRATE:
                value = video() ? Integer.toString(bitrate() / 1_000_000) : "raw";
                if (video()) for (int mbps : new int[]{15, 30, 50, 100, 150, 200})
                    choices.add(new Choice(Integer.toString(mbps), mbps + " Mbit/s",
                            advertisedVideo(PreferenceKeys.getVideoResolution(), fps(), color(),
                                    PreferenceKeys.isVideoHevc(), mbps * 1_000_000)));
                else choices.add(choice("raw", "Lossless RAW"));
                break;
            default: throw new IllegalArgumentException("Unknown quick control");
        }
        return new Entry(field, value == null ? text(R.string.quick_unknown) : value, detail, choices);
    }

    boolean select(Field field, String value) {
        CaptureController camera = fragment.captureController;
        if (camera == null) {
            PhotonCamera.showToast(R.string.quick_busy);
            return false;
        }
        synchronized (camera.getPreviewRequestLock()) {
            return selectOwned(camera, field, value);
        }
    }

    private boolean selectOwned(CaptureController camera, Field field, String value) {
        if (!camera.canEditCaptureConfiguration()) {
            PhotonCamera.showToast(R.string.quick_busy);
            return false;
        }
        Entry entry = safeEntry(field);
        Choice selected = null;
        for (Choice choice : entry.choices) if (choice.value.equals(value)) selected = choice;
        if (selected == null || !selected.enabled) {
            Log.w("CameraQuickSettings", "Rejected unsupported quick setting: " + field);
            PhotonCamera.showToast(R.string.quick_unavailable);
            return false;
        }
        if (value.equals(entry.value)) return true;
        if (field == Field.PIPELINE) return owner.selectMoreMode(CameraMode.valueOf(value));
        Map<Key, String> changes = new LinkedHashMap<>();
        switch (field) {
            case SEQUENCE:
                changes.put(Key.KEY_INTERVAL_CAPTURE_COUNT, value);
                break;
            case INTERVAL:
                changes.put(Key.KEY_INTERVAL_CAPTURE_PERIOD, value);
                break;
            case SUBJECT:
                changes.put(Key.KEY_TAPPED_SUBJECT_FOCUS, "OFF".equals(value) ? "0" : "1");
                if (!"OFF".equals(value)) changes.put(Key.KEY_SUBJECT_FOCUS_TARGET, value);
                break;
            case RESPONSE:
                changes.put(Key.KEY_SUBJECT_FOCUS_RESPONSE, value);
                break;
            case RESOLUTION:
                changes.put(rawVideo() ? Key.KEY_RAWVIDEO_DOWNSCALE_4X
                        : video() ? Key.KEY_VIDEO_RESOLUTION : Key.KEY_PHOTO_RESOLUTION,
                        rawVideo() ? ("quarter".equals(value) ? "1" : "0") : value);
                break;
            case OUTPUT:
                if (rawVideo()) changes.put(Key.KEY_RAWVIDEO_CONTAINER, value);
                else if (video()) {
                    changes.put(Key.KEY_VIDEO_HEVC, "hevc".equals(value) ? "1" : "0");
                    if ("avc".equals(value) && PreferenceKeys.isVideoLab()) {
                        changes.put(Key.KEY_VIDEO_LAB, "0");
                        changes.put(Key.KEY_VIDEO_HDR, "0");
                        changes.put(Key.KEY_FPS_PREVIEW, fps() == 24 ? "1" : fps() == 60 ? "3" : "2");
                        changes.put(Key.KEY_VIDEO_BITRATE, Integer.toString(bitrate() / 1_000_000));
                    }
                }
                else {
                    changes.put(Key.KEY_SAVE_HEIC, value.startsWith("heic") ? "1" : "0");
                    changes.put(Key.KEY_SAVE_RAW, value.substring(4));
                }
                break;
            case COLOR:
                if (!video()) changes.put(Key.KEY_COLOR_METHOD, value);
                else if (PreferenceKeys.isVideoLab() || !"sdr8".equals(value)) {
                    if (!PreferenceKeys.isVideoLab()) {
                        changes.put(Key.KEY_VIDEO_LAB_FPS, Integer.toString(fps()));
                        changes.put(Key.KEY_VIDEO_LAB_BITRATE, Integer.toString(bitrate() / 1_000_000));
                    }
                    changes.put(Key.KEY_VIDEO_LAB, "1");
                    changes.put(Key.KEY_VIDEO_HEVC, "1");
                    changes.put(Key.KEY_VIDEO_LAB_COLOR, value);
                } else changes.put(Key.KEY_VIDEO_HDR, "0");
                break;
            case FPS:
                changes.put(video() && PreferenceKeys.isVideoLab() ? Key.KEY_VIDEO_LAB_FPS : Key.KEY_FPS_PREVIEW, value);
                break;
            case ASPECT:
                changes.put(rawVideo() ? Key.KEY_RAWVIDEO_CROP_169 : Key.KEY_WIDE169, "wide".equals(value) ? "1" : "0");
                break;
            case FOCUS: changes.put(video() ? Key.KEY_VIDEO_AF_MODE : Key.KEY_AF_MODE, value); break;
            case AF_AREA: changes.put(Key.KEY_AF_REGION_POLICY, value); break;
            case METERING: changes.put(Key.KEY_AE_METERING_STD, value); break;
            case BRACKET: changes.put(Key.KEY_BRACKETING_MODE, value); break;
            case STABILIZATION: changes.put(Key.KEY_EIS_PHOTO, value); break;
            case BITRATE: changes.put(PreferenceKeys.isVideoLab() ? Key.KEY_VIDEO_LAB_BITRATE : Key.KEY_VIDEO_BITRATE, value); break;
            default: throw new IllegalArgumentException("Control has no mutable setting");
        }
        SharedPreferences prefs = PhotonCamera.getSettingsManagerStatic().getDefaultPreferences();
        Map<String, ?> before = prefs.getAll();
        SharedPreferences.Editor edit = prefs.edit();
        for (Map.Entry<Key, String> change : changes.entrySet()) edit.putString(change.getKey().mValue, change.getValue());
        edit.apply();
        try {
            PhotonCamera.getSettings().loadCache();
            if (field == Field.SUBJECT || field == Field.RESPONSE) camera.applySubjectFocusConfiguration();
            else if (field == Field.FOCUS || field == Field.AF_AREA) camera.applyFocusConfiguration(field == Field.FOCUS);
            else if (field == Field.FPS && !(video() && PreferenceKeys.isVideoLab())) camera.applyFpsRange();
            else if (field == Field.STABILIZATION) camera.applyVideoStabilization();
            else if (field == Field.METERING) camera.applyAeMetering();
            else if ((field == Field.RESOLUTION && !rawVideo()) || (field == Field.ASPECT && !video())) {
                camera.beginPreviewModeChange();
                camera.restartCamera();
            }
            if (field == Field.BRACKET)
                com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector.HDR = Integer.parseInt(value) > 0;
            owner.refreshCaptureSettings();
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

    private String color() {
        return PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabColor()
                : PreferenceKeys.isVideoHdr() ? ("pq".equals(PreferenceKeys.getVideoHdrTransfer()) ? "hdr10" : "hlg10") : "sdr8";
    }
    private int fps() {
        if (PreferenceKeys.isVideoLab() && video()) return Integer.parseInt(PreferenceKeys.getVideoLabFps());
        int mode = PreferenceKeys.getFpsMode();
        return mode == 1 ? 24 : mode == 3 ? 60 : 30;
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
        if (resolution == null || !advertisedFps(fps)) return false;
        Size size = Size.parseSize(resolution);
        if (!PreferenceKeys.isVideoLab() && VideoCodecSupport.isEightKOutput(resolution)) {
            String saved = PreferenceKeys.getVideoSdrSessionType();
            int session = saved == null || saved.isEmpty()
                    ? fragment.captureController.sessionType : Integer.parseInt(saved);
            if (fps != 30 || !VideoCodecSupport.matchesEightKSettings(
                    hevc, !"sdr8".equals(color), fpsMode, session, bitrate / 1_000_000)) return false;
        }
        StreamConfigurationMap map = streams();
        Size[] sizes = map == null ? null : map.getOutputSizes(MediaRecorder.class);
        if (sizes == null || !Arrays.asList(sizes).contains(size)) return false;
        boolean hdr = "hlg10".equals(color) || "hdr10".equals(color);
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
        long minimum = map.getOutputMinFrameDuration(MediaRecorder.class, size);
        if (minimum > 0 && minimum > (1_000_000_000L + fps - 1) / fps) return false;
        return VideoCodecSupport.advertisesQuickVideoFormat(size.getWidth(), size.getHeight(), fps,
                bitrate, hevc, !"sdr8".equals(color),
                (PreferenceKeys.isVideoLab() && hevc) || !"sdr8".equals(color));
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
                : PreferenceKeys.getFpsMode() == 0 ? "Auto" : Integer.toString(fps());
        Integer actualAf = result == null ? null : result.get(CaptureResult.CONTROL_AF_MODE);
        int configuredAf = video() ? PreferenceKeys.getVideoAfMode() : PreferenceKeys.getAfMode();
        String focus = focusLabel(actualAf == null ? configuredAf : actualAf);
        Integer afState = result == null ? null : result.get(CaptureResult.CONTROL_AF_STATE);
        if (afState != null) {
            if (afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
                    || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN) focus += " SCAN";
            else if (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                    || afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED) focus += " LOCK";
        }
        Float aperture = result == null ? null : result.get(CaptureResult.LENS_APERTURE);
        if (aperture != null && aperture > 0) focus += String.format(Locale.ROOT, " f/%.1f", aperture);
        return context.getString(R.string.quick_cfg_hud, resolution, frameRate + " fps", focus);
    }
}
