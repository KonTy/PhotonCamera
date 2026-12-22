package com.particlesdevs.photoncamera.ui.camera;

import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlBinding;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlOption;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.BindingKey;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** The only place where registry controls touch capture parameters and quick settings. */
final class CameraControlBindings {
    private CameraControlBindings() {}

    static Map<BindingKey, ControlBinding> create(CameraFragment fragment, ManualParamModel model,
                                                  CameraQuickSettings quick, Runnable openQuick) {
        Map<BindingKey, ControlBinding> map = new EnumMap<>(BindingKey.class);
        android.view.View root = fragment.cameraFragmentBinding.getRoot();
        android.content.res.Resources res = root.getResources();
        map.put(BindingKey.TIMER, new Legacy(root.findViewById(com.particlesdevs.photoncamera.R.id.countdown_timer_button),
                () -> {
                    int[] secs = res.getIntArray(com.particlesdevs.photoncamera.R.array.countdowntimer_entryvalues);
                    java.util.List<String> labels = new java.util.ArrayList<>();
                    for (int s : secs) labels.add(s == 0 ? res.getString(com.particlesdevs.photoncamera.R.string.off) : s + " s");
                    return labels;
                }, () -> PreferenceKeys.getCountdownTimerIndex()));
        map.put(BindingKey.GRID, new Legacy(root.findViewById(com.particlesdevs.photoncamera.R.id.grid_toggle_button),
                () -> java.util.Arrays.asList(res.getStringArray(com.particlesdevs.photoncamera.R.array.vf_grid_entries)),
                () -> PreferenceKeys.getGridValue()));
        // aeMode: 0 = torch, 1 = off
        map.put(BindingKey.FLASH, new Legacy(root.findViewById(com.particlesdevs.photoncamera.R.id.flash_button),
                () -> java.util.Arrays.asList(res.getString(com.particlesdevs.photoncamera.R.string.torch),
                        res.getString(com.particlesdevs.photoncamera.R.string.off)),
                () -> PreferenceKeys.getAeMode()));
        map.put(BindingKey.FPS, new Legacy(root.findViewById(com.particlesdevs.photoncamera.R.id.fps_toggle_button),
                () -> java.util.Arrays.asList("Auto", "24", "30", "60"),
                () -> PreferenceKeys.getFpsMode()));
        map.put(BindingKey.QUAD, new Legacy(root.findViewById(com.particlesdevs.photoncamera.R.id.quad_res_toggle_button), null, null));
        map.put(BindingKey.SETTINGS, new ControlBinding() {
            @Override public void apply(float value) {}
            @Override public void setAuto() {}
            @Override public float current() { return 0; }
            @Override public boolean isAuto() { return true; }
            @Override public boolean available() { return true; }
            @Override public void activate() { fragment.launchSettings(); }
        });
        map.put(BindingKey.NIGHT_PRESET, new NightPreset());
        map.put(BindingKey.CODEC, new Codec(fragment, quick));
        map.put(BindingKey.BITRATE, new Bitrate(quick));
        map.put(BindingKey.SPEED, new HyperlapseSpeed());
        map.put(BindingKey.SCREEN_OFF, new ScreenOff());
        map.put(BindingKey.BIT_DEPTH, new BitDepth());
        map.put(BindingKey.EV, new Manual(model, Kind.EV));
        map.put(BindingKey.ISO, new Manual(model, Kind.ISO));
        map.put(BindingKey.SHUTTER, new Manual(model, Kind.SHUTTER));
        map.put(BindingKey.WB, new Manual(model, Kind.WB));
        map.put(BindingKey.FOCUS, new Manual(model, Kind.FOCUS));
        map.put(BindingKey.HISTOGRAM, new ControlBinding() {
            @Override public void apply(float value) {}
            @Override public void setAuto() {}
            @Override public float current() { return 0; }
            @Override public boolean isAuto() { return true; }
            @Override public boolean available() { return false; }
        });
        map.put(BindingKey.APERTURE, new Aperture(fragment));
        map.put(BindingKey.OVERFLOW, new ControlBinding() {
            @Override public void apply(float value) {}
            @Override public void setAuto() {}
            @Override public float current() { return 0; }
            @Override public boolean isAuto() {
                for (String id : com.particlesdevs.photoncamera.ui.camera.controls.ControlLayoutConfig.overflow()) {
                    var d = com.particlesdevs.photoncamera.ui.camera.controls.CameraControlRegistry.get(id);
                    ControlBinding b = d == null ? null : map.get(d.binding);
                    if (b != null && b.available() && d.autoCapable && !b.isAuto()) return false;
                }
                return true;
            }
            @Override public String label() { return "\u22EF"; }
        });
        if (quick != null) {
            ControlBinding legacyFps = map.get(BindingKey.FPS);
            ControlBinding quickFps = new Quick(quick, CameraQuickSettings.Field.FPS, null);
            map.put(BindingKey.FPS, new ControlBinding() {
                private ControlBinding on() { return quick.formatChipHidden() ? quickFps : legacyFps; }
                @Override public void apply(float v) { on().apply(v); }
                @Override public void setAuto() { on().setAuto(); }
                @Override public float current() { return on().current(); }
                @Override public boolean isAuto() { return on().isAuto(); }
                @Override public String label() { return on().label(); }
                @Override public boolean available() { return !PreferenceKeys.isHyperlapse() && on().available(); }
                @Override public android.graphics.drawable.Drawable icon() { return on().icon(); }
                @Override public void activate() { on().activate(); }
                @Override public java.util.List<ControlOption> options() { return on().options(); }
                @Override public boolean select(String v) { return on().select(v); }
            });
            map.put(BindingKey.FORMAT, new Quick(quick, CameraQuickSettings.Field.OUTPUT, null));
            ControlBinding quickRes = new Quick(quick, CameraQuickSettings.Field.RESOLUTION, null);
            map.put(BindingKey.RESOLUTION, new ControlBinding() {
                private ControlBinding on() { return quickRes; }
                @Override public void apply(float v) { on().apply(v); }
                @Override public void setAuto() { on().setAuto(); }
                @Override public float current() { return on().current(); }
                @Override public boolean isAuto() { return on().isAuto(); }
                // Hyperlapse renders the Lapse resolution setting; the chip states the real output, never the video setting.
                @Override public String label() {
                    return PreferenceKeys.isHyperlapse()
                            ? com.particlesdevs.photoncamera.capture.LapseResolution.label(PreferenceKeys.getLapseResolution())
                            : on().label();
                }
                @Override public boolean available() { return on().available(); }
                @Override public android.graphics.drawable.Drawable icon() { return on().icon(); }
                @Override public void activate() { if (!PreferenceKeys.isHyperlapse()) on().activate(); }
                @Override public java.util.List<ControlOption> options() {
                    return PreferenceKeys.isHyperlapse() ? new java.util.ArrayList<>() : on().options();
                }
                @Override public boolean select(String v) {
                    return !PreferenceKeys.isHyperlapse() && on().select(v);
                }
            });
            map.put(BindingKey.ASPECT, new Quick(quick, CameraQuickSettings.Field.ASPECT, null));
            map.put(BindingKey.FOCUS_AREA, new Quick(quick, CameraQuickSettings.Field.AF_AREA, null));
            map.put(BindingKey.STABILIZATION, new Quick(quick, CameraQuickSettings.Field.STABILIZATION, null));
            map.put(BindingKey.FRAMES, new Quick(quick, CameraQuickSettings.Field.FRAMES, null));
            map.put(BindingKey.BRACKET, new Quick(quick, CameraQuickSettings.Field.BRACKET, null));
            // Video's dynamic range is its colour choice; it sits in the RANGE slot, not at the pinned end.
            ControlBinding videoRange = new Quick(quick, CameraQuickSettings.Field.COLOR, null) {
                @Override public boolean available() { return videoColor() && super.available(); }
            };
            ControlBinding stillRange = new Quick(quick, CameraQuickSettings.Field.RANGE, null) {
                @Override public boolean available() { return !videoColor() && super.available(); }
            };
            map.put(BindingKey.RANGE, new ControlBinding() {
                private ControlBinding on() { return videoColor() ? videoRange : stillRange; }
                @Override public void apply(float v) { on().apply(v); }
                @Override public void setAuto() { on().setAuto(); }
                @Override public float current() { return on().current(); }
                @Override public boolean isAuto() { return on().isAuto(); }
                @Override public String label() { return on().label(); }
                @Override public boolean available() { return on().available(); }
                @Override public android.graphics.drawable.Drawable icon() { return on().icon(); }
                @Override public void activate() { on().activate(); }
                @Override public java.util.List<ControlOption> options() { return on().options(); }
                @Override public boolean select(String v) { return on().select(v); }
            });
            map.put(BindingKey.COLOR_PROFILE, new Quick(quick, CameraQuickSettings.Field.COLOR, null) {
                @Override public boolean available() { return !videoColor() && super.available(); }
            });
        }
        return map;
    }

    private static boolean videoColor() {
        CameraMode mode = CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
        return mode == CameraMode.VIDEO || mode == CameraMode.RAWVIDEO;
    }

    /** Night exposure-by-frames preset; listed in the overlay picker instead of cycling. */
    private static final class NightPreset implements ControlBinding {
        @Override public List<ControlOption> options() {
            var now = com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.preset();
            List<ControlOption> out = new java.util.ArrayList<>();
            for (var p : com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.Preset.values())
                out.add(new ControlOption(p.name(),
                        com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.label(p), true, p == now));
            return out;
        }
        @Override public boolean select(String value) {
            com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.savePreset(
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.Preset.parse(value));
            return true;
        }
        @Override public String label() {
            return com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.label(
                    com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.preset());
        }
        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return 0; }
        @Override public boolean isAuto() { return true; }
    }

    private static abstract class VideoPref implements ControlBinding {
        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return 0; }
        @Override public boolean isAuto() { return true; }
    }

    private static String codecId() {
        if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoApv()
                && com.particlesdevs.photoncamera.processing.encoder.ApvRecorder.isAvailable()) return "apv";
        if (!com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoHevc()) return "avc";
        // Hyperlapse records 8-bit SDR whatever the video colour settings say.
        if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isHyperlapse()) return "hevc";
        // Video Lab records with its own colour, so the chips must show that effective depth.
        if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab())
            return "sdr8".equals(com.particlesdevs.photoncamera.settings.PreferenceKeys.getVideoLabColor()) ? "hevc" : "hevc10";
        return com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoHdr() ? "hevc10" : "hevc";
    }

    private static void setLabColor(String color) {
        com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoLabColor(color);
    }

    private static boolean camera10Bit() {
        CameraCharacteristics c = CaptureController.mCameraCharacteristics;
        if (c == null) return false;
        int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (caps == null) return false;
        for (int x : caps)
            if (x == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) return true;
        return false;
    }

    /** Codec picker listing only encoders the device reports; 10-bit also needs a 10-bit camera output. */
    private static final class Codec extends VideoPref {
        private final CameraFragment fragment;
        private final CameraQuickSettings quick;
        Codec(CameraFragment fragment, CameraQuickSettings quick) { this.fragment = fragment; this.quick = quick; }

        private void confirmCodec(String value, int mode) {
            CaptureController camera = fragment.captureController;
            if (camera == null || !camera.canEditCaptureConfiguration()) return;
            PreferenceKeys.setFpsMode(mode);
            if (!apply(value)) return;
            com.particlesdevs.photoncamera.app.PhotonCamera.getSettings().loadCache();
            camera.applyFpsRange();
            if (fragment.getCameraUIView() instanceof CameraUIViewImpl ui) ui.refreshCaptureSettings();
        }
        private final java.util.List<com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.Encoder> encoders =
                com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.fromSystem();
        @Override public List<ControlOption> options() {
            List<ControlOption> out = new java.util.ArrayList<>();
            boolean tenBit = camera10Bit();
            for (var c : com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.codecs(encoders)) {
                if (c.id.equals("hevc10") && !tenBit) continue;
                if (!c.enabled) continue;
                if (c.id.equals("apv") && !com.particlesdevs.photoncamera.processing.encoder.ApvRecorder.isAvailable()) continue;
                if (!"apv".equals(c.id) || quick == null) {
                    out.add(new ControlOption(c.id, c.label, true, c.id.equals(codecId())));
                    continue;
                }
                var routes = quick.apvChoices();
                if (routes.stream().noneMatch(route -> "sdr10".equals(route.color())))
                    out.add(new ControlOption(c.id, c.label, true, c.id.equals(codecId())));
                for (var route : routes) {
                    String color = switch (route.color()) {
                        case "hdr10" -> "HDR10 PQ";
                        case "hlg10" -> "HLG10";
                        default -> "SDR 10-bit";
                    };
                    out.add(new ControlOption("measured:" + route.spec(), "APV " + color + " · 4:2:2 · " + route.fps()
                            + " fps" + (route.recordOnly() ? " · preview pauses" : " · live"), true,
                            PreferenceKeys.isVideoApv() && route.color().equals(PreferenceKeys.getVideoLabColor())
                                    && Integer.toString(route.fps()).equals(PreferenceKeys.getVideoLabFps())
                                    && route.recordOnly() == PreferenceKeys.isVideoLabRecordOnlyHdr()));
                }
            }
            return out;
        }
        @Override public boolean select(String value) {
            // H.264 has fewer sizes and rates: the quick-settings path asks before changing them.
            if ("avc".equals(value) && quick != null) return quick.select(CameraQuickSettings.Field.OUTPUT, value);
            if (value.startsWith("measured:") && quick != null)
                return quick.selectMeasured(com.particlesdevs.photoncamera.processing.encoder.VideoTrial.parse(value.substring(9)));
            if ("apv".equals(value)) {
                var profile = com.particlesdevs.photoncamera.processing.encoder.VideoProfile.current();
                int requested = PreferenceKeys.isVideoLab() ? Integer.parseInt(PreferenceKeys.getVideoLabFps())
                        : com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode());
                String size = PreferenceKeys.getVideoResolution();
                int rate = requested == 0 ? profile.defaultFps() : requested;
                int target = com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isEightKOutput(size)
                        ? profile.eightKRate(rate, true) : Math.min(profile.framingFps(size, rate), profile.apvMax());
                if (requested != target) {
                    ConflictConfirm.ask("APV 4:2:2 at " + size + " uses " + target + " fps and Auto bitrate. Switch?",
                            () -> confirmCodec(value, com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.modeForFps(target)));
                    return false;
                }
                PreferenceKeys.setFpsMode(com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.modeForFps(target));
                return apply(value);
            }
            if (!com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab()
                    && com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport.isEightKOutput(
                            com.particlesdevs.photoncamera.settings.PreferenceKeys.getVideoResolution())) {
                int mode = com.particlesdevs.photoncamera.settings.PreferenceKeys.getFpsMode();
                var r = com.particlesdevs.photoncamera.processing.encoder.VideoCapabilityMatrix.resolve(true,
                        com.particlesdevs.photoncamera.processing.encoder.VideoCapabilityMatrix.Codec.HEVC,
                        mode, com.particlesdevs.photoncamera.processing.encoder.VideoCapabilityMatrix.Changed.CODEC);
                if (r.fpsMode != mode) {
                    ConflictConfirm.ask("This option is only supported with other settings:\n- "
                            + String.join("\n- ", r.notices) + "\nSwitch them?", () -> confirmCodec(value, r.fpsMode));
                    return false;
                }
            }
            return apply(value);
        }
        private boolean apply(String value) {
            if (PreferenceKeys.isVideoApv() || "apv".equals(value)) {
                com.particlesdevs.photoncamera.app.PhotonCamera.getSettingsManagerStatic().getDefaultPreferences().edit()
                        .putString(PreferenceKeys.Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.mValue, "0").apply();
                if ("apv".equals(value)) setLabColor("sdr10");
            }
            switch (value) {
                case "apv": com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(true);
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoBitrateMbps(0); return true;
                case "avc": com.particlesdevs.photoncamera.settings.PreferenceKeys.leaveVideoLab();
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(false);
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHevc(false);
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHdr(false); return true;
                case "hevc": com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(false);
                    if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab()) setLabColor("sdr8");
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHevc(true);
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHdr(false); return true;
                case "hevc10": com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(false);
                    if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab()) setLabColor("sdr10");
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHevc(true);
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHdr(true); return true;
                default: return false;
            }
        }
        @Override public String label() {
            switch (codecId()) { case "apv": return "APV 422"; case "hevc10": return "H.265 10-bit"; case "hevc": return "H.265"; default: return "H.264"; }
        }
    }

    /** Hyperlapse speed chip, shown only while Hyperlapse is on; 30x and up are battery-saving hike speeds. */
    private static final class HyperlapseSpeed extends VideoPref {
        private static final int[] SPEEDS = {2, 4, 8, 16, 30, 60, 120};
        @Override public boolean available() {
            return com.particlesdevs.photoncamera.settings.PreferenceKeys.isHyperlapse();
        }
        @Override public List<ControlOption> options() {
            int now = com.particlesdevs.photoncamera.settings.PreferenceKeys.getHyperlapseSpeed();
            List<ControlOption> out = new java.util.ArrayList<>();
            for (int s : SPEEDS)
                out.add(new ControlOption(String.valueOf(s), s + "x" + (s >= 30 ? " hike" : ""), true, s == now));
            return out;
        }
        @Override public boolean select(String value) {
            try {
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setHyperlapseSpeed(Integer.parseInt(value));
                return true;
            } catch (IllegalArgumentException e) { return false; }
        }
        @Override public String label() {
            return com.particlesdevs.photoncamera.settings.PreferenceKeys.getHyperlapseSpeed() + "x";
        }
    }

    /**
     * Screen-off chip. Settings > Video decides whether a black cover with a blinking red dot is shown or the
     * screen is left to the Power button; recording survives either way, before or during a clip.
     */
    private static final class ScreenOff extends VideoPref {
        @Override public List<ControlOption> options() {
            boolean dot = com.particlesdevs.photoncamera.settings.PreferenceKeys.isScreenOffIndicator();
            List<ControlOption> out = new java.util.ArrayList<>();
            out.add(new ControlOption("go", dot ? "Black screen + red dot" : "Keep recording with screen off", true, false));
            return out;
        }
        @Override public boolean select(String value) { return CameraActivity.enterScreenOff(); }
        @Override public String label() { return "Off"; }
    }

    /** Keep measured profile steps alongside the encoder's advertised choices. */
    private static final class Bitrate extends VideoPref {
        private final CameraQuickSettings quick;
        Bitrate(CameraQuickSettings quick) { this.quick = quick; }
        private final java.util.List<com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.Encoder> encoders =
                com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.fromSystem();
        @Override public List<ControlOption> options() {
                boolean auto = com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoBitrateAuto();
            int now = com.particlesdevs.photoncamera.settings.PreferenceKeys.getVideoBitrateMbps();
            String mime = "avc".equals(codecId()) ? "video/avc" : "apv".equals(codecId()) ? "video/apv" : "video/hevc";
            boolean apv = "apv".equals(codecId());
            List<ControlOption> out = new java.util.ArrayList<>();
            java.util.TreeSet<Integer> steps = new java.util.TreeSet<>(
                    com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.bitrateStepsMbps(encoders, mime));
            if ("video/hevc".equals(mime) || apv)
                steps.addAll(com.particlesdevs.photoncamera.processing.encoder.VideoProfile.current().bitrates());
            for (int m : steps)
                out.add(m == 0 ? new ControlOption("0", "Auto", true, auto)
                        : new ControlOption(String.valueOf(m), m + " Mbit/s" + (apv ? " target" : ""), true, !auto && m == now));
            return out;
        }
        @Override public boolean select(String value) {
            try {
                int target = Integer.parseInt(value);
                if (quick != null && PreferenceKeys.isVideoApv() && !quick.acceptApvBitrate(target)) return false;
                PreferenceKeys.setVideoBitrateMbps(target);
                if (quick != null) quick.manualBitrateChanged();
                return true;
            } catch (NumberFormatException e) { return false; }
        }
        @Override public String label() {
            if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isHyperlapse()) {
                int cap = com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.isHikeSpeed(
                        com.particlesdevs.photoncamera.settings.PreferenceKeys.getHyperlapseSpeed())
                        ? com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.HIKE_SOURCE_MAX_MBPS
                        : com.particlesdevs.photoncamera.capture.HyperlapseCaptureSpec.SOURCE_MAX_MBPS;
                return Math.min(com.particlesdevs.photoncamera.settings.PreferenceKeys.getVideoBitrateMbps(), cap) + " Mbit/s";
            }
            return com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoBitrateAuto()
                    ? "AUTO " + PreferenceKeys.getVideoBitrateMbps() + "M"
                    : PreferenceKeys.getVideoBitrateMbps() + " Mbit/s";
        }
    }

    /** Bit depth chip; 10-bit switches HEVC to Main10 with a 10-bit camera output, 12-bit needs an encoder that reports it. */
    private static final class BitDepth extends VideoPref {
        private final java.util.List<com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.Encoder> encoders = com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.fromSystem();
        private boolean tenOk() { return camera10Bit() && com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions.supportsTenBit(encoders); }
        private int depth() { return "hevc10".equals(codecId()) || "apv".equals(codecId()) ? 10 : 8; }
        @Override public List<ControlOption> options() {
            List<ControlOption> out = new java.util.ArrayList<>();
            out.add(new ControlOption("8", "8-bit", true, depth() == 8));
            out.add(new ControlOption("10", tenOk() ? "10-bit" : "10-bit (no 10-bit camera or encoder)", tenOk(), depth() == 10));
            return out;
        }
        @Override public boolean select(String value) {
            if (com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab() && ("8".equals(value) || tenOk())) {
                setLabColor("8".equals(value) ? "sdr8" : "sdr10");
                return true;
            }
            if ("8".equals(value)) {
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(false);
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHdr(false);
                return true;
            }
            if ("10".equals(value) && tenOk()) {
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoApv(false);
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHevc(true);
                com.particlesdevs.photoncamera.settings.PreferenceKeys.setVideoHdr(true);
                return true;
            }
            return false;
        }
        @Override public String label() { return depth() + "-bit"; }
    }

    private enum Kind { EV, ISO, SHUTTER, WB, FOCUS }

    private static CameraCharacteristics chars() {
        return CaptureController.mCameraCharacteristics;
    }

    /** Shown only when the active lens lists more than one aperture; fixed-aperture lenses have nothing to control. */
    private static final class Aperture implements ControlBinding {
        private final CameraFragment fragment;

        Aperture(CameraFragment fragment) { this.fragment = fragment; }

        private static float fNumber() {
            float[] a = apertures();
            return a == null || a.length == 0 ? 0f : a[0];
        }

        private static float[] apertures() {
            CameraCharacteristics c = chars();
            return c == null ? null : c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES);
        }

        static String text(float f) { return String.format(java.util.Locale.US, "f/%.1f", f); }

        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return fNumber(); }
        @Override public boolean isAuto() { return true; }
        @Override public boolean available() { float[] a = apertures(); return a != null && a.length > 1; }
        @Override public String label() { float f = fNumber(); return f > 0 ? text(f) : "\u2014"; }
        @Override public String stateDescription() { return "fixed"; }
    }

    private static final class Manual implements ControlBinding {
        private final ManualParamModel model;
        private final Kind kind;

        Manual(ManualParamModel model, Kind kind) {
            this.model = model;
            this.kind = kind;
        }

        private float evStep() {
            CameraCharacteristics c = chars();
            android.util.Rational r = c == null ? null : c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP);
            return r == null || r.floatValue() <= 0 ? 1f / 3f : r.floatValue();
        }

        @Override public void apply(float v) {
            switch (kind) {
                case EV: model.setCurrentEvValue(Math.round(v / evStep())); break;
                case ISO: model.setCurrentISOValue(Math.round(v)); break;
                case SHUTTER: {
                    long ns = Math.round(v * 1e9);
                    int fps = com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops.videoFps();
                    if (fps > 0) {
                        float[] r = range();
                        long minNs = r != null ? Math.round(r[0] * 1e9) : 1000L;
                        long maxNs = r != null ? Math.round(r[1] * 1e9) : 1_000_000_000L;
                        ns = com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops
                                .nearestFpsMultiple(ns, minNs, maxNs, fps);
                    }
                    model.setCurrentExposureValue(ns);
                    break;
                }
                case WB: model.setCurrentWbValue(Math.round(v / 50f) * 50); break;
                case FOCUS: model.setCurrentFocusValue(v); break;
            }
        }

        @Override public void setAuto() {
            switch (kind) {
                case EV: model.setCurrentEvValue(ManualParamModel.EV_AUTO); break;
                case ISO: model.setCurrentISOValue(ManualParamModel.ISO_AUTO); break;
                case SHUTTER: model.setCurrentExposureValue(ManualParamModel.EXPOSURE_AUTO); break;
                case WB: model.setCurrentWbValue(ManualParamModel.WB_AUTO); break;
                case FOCUS: model.setCurrentFocusValue(ManualParamModel.FOCUS_AUTO); break;
            }
        }

        @Override public float current() {
            switch (kind) {
                case EV: return (float) model.getCurrentEvValue() * evStep();
                case ISO: return (float) model.getCurrentISOValue();
                case SHUTTER: return (float) (model.getCurrentExposureValue() / 1e9);
                case WB: return (float) model.getCurrentWbValue();
                default: return (float) model.getCurrentFocusValue();
            }
        }

        @Override public boolean isAuto() {
            switch (kind) {
                case EV: return model.getCurrentEvValue() == ManualParamModel.EV_AUTO;
                case ISO: return model.getCurrentISOValue() == ManualParamModel.ISO_AUTO;
                case SHUTTER: return model.getCurrentExposureValue() == ManualParamModel.EXPOSURE_AUTO;
                case WB: return model.getCurrentWbValue() == ManualParamModel.WB_AUTO;
                default: return model.getCurrentFocusValue() == ManualParamModel.FOCUS_AUTO;
            }
        }

        @Override public String label() {
            if (!isAuto() || kind == Kind.EV) return null;
            switch (kind) {
                case ISO: return CaptureController.liveIso > 0 ? String.valueOf(CaptureController.liveIso) : "\u2014";
                case SHUTTER: return CaptureController.liveExposureNs > 0
                        ? shutterText(CaptureController.liveExposureNs) : "\u2014";
                case WB: return CaptureController.liveCct > 0 ? CaptureController.liveCct + "K" : "\u2014";
                default: return focusText(CaptureController.liveFocusDiopter);
            }
        }

        static String focusText(float diopter) {
            if (diopter < 0f) return "\u2014";
            if (diopter < 0.05f) return "\u221E";
            return String.format(java.util.Locale.US, "%.1fm", 1f / diopter);
        }

        static String shutterText(long ns) {
            return ns >= 500_000_000L ? String.format(java.util.Locale.US, "%.1fs", ns / 1e9)
                    : "1/" + Math.max(1, Math.round(1e9 / ns));
        }

        @Override public boolean available() {
            return kind != Kind.FOCUS || (chars() != null && minFocus() > 0);
        }

        private float minFocus() {
            Float f = chars().get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
            return f == null ? 0 : f;
        }

        @Override public float[] range() {
            CameraCharacteristics c = chars();
            if (c == null) return null;
            switch (kind) {
                case EV: {
                    Range<Integer> r = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE);
                    return r == null ? null : new float[]{r.getLower() * evStep(), r.getUpper() * evStep()};
                }
                case ISO: {
                    Range<Integer> r = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
                    return r == null ? null : new float[]{r.getLower(), r.getUpper()};
                }
                case SHUTTER: {
                    Range<Long> r = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
                    return r == null ? null : new float[]{r.getLower() / 1e9f, Math.min(1f, r.getUpper() / 1e9f)};
                }
                case FOCUS: return new float[]{0f, minFocus()};
                default: return null;
            }
        }
    }

    /** Chip mirroring an inflated legacy top bar button, which keeps holding the real state. */
    private static final class Legacy implements ControlBinding {
        private final android.view.View button;
        private final java.util.function.Supplier<List<String>> labels;
        private final java.util.function.IntSupplier index;

        Legacy(android.view.View button, java.util.function.Supplier<List<String>> labels,
               java.util.function.IntSupplier index) {
            this.button = button;
            this.labels = labels;
            this.index = index;
        }

        @Override public List<ControlOption> options() {
            if (labels == null) return null;
            List<String> names = labels.get();
            int now = index.getAsInt();
            List<ControlOption> out = new java.util.ArrayList<>();
            for (int i = 0; i < names.size(); i++) out.add(new ControlOption(Integer.toString(i), names.get(i), true, i == now));
            return out;
        }

        /** The legacy button owns the side effects, so step it until the stored index matches. */
        @Override public boolean select(String value) {
            if (button == null || labels == null) return false;
            int target = Integer.parseInt(value);
            int n = labels.get().size();
            for (int i = 0; i < n && index.getAsInt() != target; i++) {
                int before = index.getAsInt();
                button.performClick();
                if (index.getAsInt() == before) return false;
            }
            return index.getAsInt() == target;
        }

        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return 0; }
        @Override public boolean isAuto() { return true; }

        @Override public boolean available() {
            return button != null && button.getVisibility() == android.view.View.VISIBLE;
        }

        @Override public String label() {
            if (button != null && button.getId() == com.particlesdevs.photoncamera.R.id.grid_toggle_button) {
                int current = index.getAsInt();
                List<String> names = labels.get();
                if (current >= 0 && current < names.size()) return names.get(current);
            }
            if (button instanceof android.widget.TextView t && t.getText().length() > 0) return t.getText().toString();
            return null;
        }

        @Override public android.graphics.drawable.Drawable icon() {
            android.graphics.drawable.Drawable bg = button == null ? null : button.getBackground();
            if (bg == null || bg.getConstantState() == null || label() != null) return null;
            android.graphics.drawable.Drawable d = bg.getConstantState().newDrawable().mutate();
            d.setState(button.getDrawableState());
            return d;
        }

        @Override public void activate() {
            if (button != null) button.performClick();
        }
    }

    private static String shortOption(CameraQuickSettings.Field field, CameraQuickSettings.Choice c) {
        return field == CameraQuickSettings.Field.AF_AREA ? shortLabel(field, c.value, c.label) : c.label;
    }

    private static String shortLabel(CameraQuickSettings.Field field, String value, String label) {
        if (label == null) return null;
        if (field == CameraQuickSettings.Field.AF_AREA) {
            switch (value) {
                case "legacy": return "Tap-track";
                case "person": return "Person";
                case "auto": return "Auto";
                case "center": return "Center";
                case "spot": return "Spot";
                case "zone": return "Zone";
                case "wide": return "Wide";
                default: return label;
            }
        }
        if (field == CameraQuickSettings.Field.FPS && value != null && value.startsWith("slow"))
            return value.substring(4) + " slow";
        if (field == CameraQuickSettings.Field.RESOLUTION) {
            int paren = label.indexOf(" (");
            if (paren > 0) label = label.substring(0, paren);
            int dot = label.indexOf(" \u00b7 ");
            if (dot > 0) label = label.substring(0, dot);
        }
        if (field == CameraQuickSettings.Field.FRAMES && !"auto".equals(value)) return value;
        if (field == CameraQuickSettings.Field.COLOR && value != null) {
            // Video's RANGE chip; bit depth has its own chip.
            switch (value) {
                case "sdr8": case "sdr10": return "SDR";
                case "hlg10": return "HLG";
                case "hdr10": return "HDR10";
                default: break;
            }
        }
        if (field == CameraQuickSettings.Field.ASPECT) {
            int slash = label.indexOf(" / ");
            if (slash > 0) label = label.substring(0, slash);
        }
        if (field == CameraQuickSettings.Field.BRACKET || field == CameraQuickSettings.Field.STABILIZATION) {
            int paren = label.indexOf(" (");
            if (paren > 0) label = label.substring(0, paren);
        }
        return label;
    }

    /** Chip backed by a quick-settings field: tap cycles to the next enabled choice. */
    private static class Quick implements ControlBinding {
        private final CameraQuickSettings quick;
        private final CameraQuickSettings.Field field;
        private final Runnable open;

        Quick(CameraQuickSettings quick, CameraQuickSettings.Field field, Runnable open) {
            this.quick = quick;
            this.field = field;
            this.open = open;
        }

        private CameraQuickSettings.Entry entry() {
            // Build only this field: one failing sibling entry must not hide every quick chip.
            try {
                return quick.entry(field);
            } catch (RuntimeException ignored) {
                return null;
            }
        }

        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return 0; }
        @Override public boolean isAuto() { return true; }

        @Override public boolean available() {
            if (field == CameraQuickSettings.Field.OUTPUT && quick.formatChipHidden()) return false;
            return open != null || entry() != null;
        }

        @Override public String label() {
            CameraQuickSettings.Entry e = entry();
            return e == null ? null : shortLabel(field, e.value, e.label());
        }

        @Override public List<ControlOption> options() {
            CameraQuickSettings.Entry e = open != null ? null : entry();
            if (e == null) return null;
            List<ControlOption> out = new java.util.ArrayList<>();
            for (CameraQuickSettings.Choice c : e.choices) {
                out.add(new ControlOption(c.value, shortOption(field, c), field == CameraQuickSettings.Field.AF_AREA || c.enabled, c.value.equals(e.value)));
            }
            return out;
        }

        @Override public boolean select(String value) {
            return quick.select(field, value);
        }

        @Override public void activate() {
            if (open != null) {
                open.run();
                return;
            }
            CameraQuickSettings.Entry e = entry();
            if (e == null) return;
            List<CameraQuickSettings.Choice> choices = e.choices;
            int at = 0;
            for (int i = 0; i < choices.size(); i++) if (choices.get(i).value.equals(e.value)) at = i;
            for (int step = 1; step <= choices.size(); step++) {
                CameraQuickSettings.Choice next = choices.get((at + step) % choices.size());
                if (next.enabled && quick.select(field, next.value)) return;
            }
        }
    }
}
