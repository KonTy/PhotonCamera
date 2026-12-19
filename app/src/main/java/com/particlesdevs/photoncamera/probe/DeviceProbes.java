package com.particlesdevs.photoncamera.probe;

import com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard;
import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.DynamicRangeProfiles;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.StatFs;
import android.util.Range;
import android.util.Size;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.capture.CameraProviderRouteGuard;
import com.particlesdevs.photoncamera.processing.encoder.ApvRecorder;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import com.particlesdevs.photoncamera.probe.ProbeSuite.Outcome;
import com.particlesdevs.photoncamera.probe.ProbeSuite.Probe;
import com.particlesdevs.photoncamera.probe.ProbeSuite.ProbeFailure;
import com.particlesdevs.photoncamera.probe.ProbeSuite.State;
import com.particlesdevs.photoncamera.probe.ProbeSuite.Token;

/** Android-side probes: each runs a real Camera2 open/configure/capture-or-encode path. */
public final class DeviceProbes {
    private DeviceProbes() { }

    public static String fingerprint(Context c) {
        int version = 0;
        try {
            version = (int) androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
                    c.getPackageManager().getPackageInfo(c.getPackageName(), 0));
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        StringBuilder ids = new StringBuilder();
        try {
            for (String id : ((CameraManager) c.getSystemService(Context.CAMERA_SERVICE)).getCameraIdList())
                ids.append(id).append(',');
        } catch (Exception ignored) {
        }
        return Build.MODEL + "|" + Build.FINGERPRINT + "|" + ids + "|app" + version;
    }

    /** Thermal, storage, battery, permission and foreground gates; returns the skip reason or null. */
    public static ProbeSuite.Preflight preflight(Context c, BooleanSupplier foreground) {
        return probe -> {
            if (probe instanceof VideoProbe && ((VideoProbe) probe).highSpeed && HighSpeedGuard.blocked())
                return HighSpeedGuard.REASON;
            if (!foreground.getAsBoolean()) return "app not in foreground";
            if (ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
                return "camera permission missing";
            if (Build.VERSION.SDK_INT >= 29) {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                if (pm != null && pm.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_SEVERE)
                    return "device too hot (thermal status severe)";
            }
            try {
                if (new StatFs(c.getCacheDir().getPath()).getAvailableBytes() < 128L << 20)
                    return "less than 128 MB free storage";
            } catch (RuntimeException ignored) {
            }
            Intent b = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, 100);
                int plugged = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                if (plugged == 0 && level < 15) return "battery below 15%";
            }
            return null;
        };
    }

    public static List<Probe> quick(Context c) {
        List<Probe> list = quickProbes(c);
        for (Probe p : list) if (p instanceof VideoProbe && !((VideoProbe) p).highSpeed)
            ((VideoProbe) p).cacheDir = c.getCacheDir();
        return list;
    }

    private static List<Probe> quickProbes(Context c) {
        CameraManager m = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        List<Probe> out = new ArrayList<>();
        String[] ids;
        try {
            ids = m.getCameraIdList();
        } catch (Exception e) {
            ids = new String[0];
        }
        Arrays.sort(ids);
        for (String id : ids) out.add(new LensProbe(m, id));
        out.add(new RawProbe(m, ids));
        out.add(new VideoProbe(m, ids, "video-4k60", "4K60 HEVC", VideoCodecOptions.HEVC, 3840, 2160, 60, false, false));
        out.add(new VideoProbe(m, ids, "video-8k30", "8K30 HEVC", VideoCodecOptions.HEVC, 7680, 4320, 30, false, false));
        out.add(new VideoProbe(m, ids, "video-8k60", "8K60 HEVC", VideoCodecOptions.HEVC, 7680, 4320, 60, false, false));
        out.add(new VideoProbe(m, ids, "apv-4k30", "APV 4K30", VideoCodecOptions.APV, 3840, 2160, 30, false, false));
        out.add(new VideoProbe(m, ids, "apv-8k30", "APV 8K30", VideoCodecOptions.APV, 7680, 4320, 30, false, false));
        out.add(new VideoProbe(m, ids, "hfr-120", "High speed 120", VideoCodecOptions.AVC, 0, 0, 120, false, true));
        out.add(new VideoProbe(m, ids, "hfr-240", "High speed 240", VideoCodecOptions.AVC, 0, 0, 240, false, true));
        out.add(new VideoProbe(m, ids, "hdr-hlg", "HDR HLG 4K30", VideoCodecOptions.HEVC, 3840, 2160, 30, true, false));
        return out;
    }

    private static CameraCharacteristics chars(CameraManager m, String id) {
        try {
            return m.getCameraCharacteristics(id);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean guarded(String id) {
        return CameraProviderRouteGuard.hasKnownProviderFailure(Build.FINGERPRINT, id);
    }

    /** One camera open with its own handler thread; always closed by the owner. */
    private static final class Rig implements AutoCloseable {
        final HandlerThread thread = new HandlerThread("probe-camera");
        final Handler handler;
        CameraDevice device;
        CameraCaptureSession session;
        final Token token;

        Rig(Token token) {
            this.token = token;
            thread.start();
            handler = new Handler(thread.getLooper());
        }

        private void await(CountDownLatch l, long ms, String phase, String what) throws ProbeFailure {
            try {
                if (!l.await(ms, TimeUnit.MILLISECONDS)) throw new ProbeFailure(phase, what + " timed out");
            } catch (InterruptedException e) {
                throw new ProbeFailure("cancelled", "interrupted");
            }
            if (token.isCancelled()) throw new ProbeFailure("cancelled", "cancelled");
        }

        void open(CameraManager m, String id) throws ProbeFailure {
            CountDownLatch l = new CountDownLatch(1);
            AtomicReference<String> err = new AtomicReference<>();
            try {
                m.openCamera(id, new CameraDevice.StateCallback() {
                    @Override public void onOpened(@NonNull CameraDevice d) { device = d; l.countDown(); }
                    @Override public void onDisconnected(@NonNull CameraDevice d) {
                        d.close(); err.set("disconnected"); l.countDown();
                    }
                    @Override public void onError(@NonNull CameraDevice d, int e) {
                        d.close(); err.set("error " + e); l.countDown();
                    }
                }, handler);
            } catch (Exception e) {
                throw new ProbeFailure("open", e.toString());
            }
            await(l, 4000, "open", "openCamera");
            if (device == null) throw new ProbeFailure("open", String.valueOf(err.get()));
        }

        void configure(List<Surface> surfaces, long dynamicProfile, boolean highSpeed) throws ProbeFailure {
            CountDownLatch l = new CountDownLatch(1);
            AtomicReference<String> err = new AtomicReference<>();
            CameraCaptureSession.StateCallback cb = new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(@NonNull CameraCaptureSession s) { session = s; l.countDown(); }
                @Override public void onConfigureFailed(@NonNull CameraCaptureSession s) {
                    err.set("configure failed"); l.countDown();
                }
            };
            try {
                if (highSpeed) {
                    if (HighSpeedGuard.blocked()) throw new ProbeFailure("open", HighSpeedGuard.REASON);
                    device.createConstrainedHighSpeedCaptureSession(surfaces, cb, handler);
                } else if (Build.VERSION.SDK_INT >= 28) {
                    List<OutputConfiguration> cfg = new ArrayList<>();
                    for (Surface s : surfaces) {
                        OutputConfiguration oc = new OutputConfiguration(s);
                        if (Build.VERSION.SDK_INT >= 33 && dynamicProfile != 0) oc.setDynamicRangeProfile(dynamicProfile);
                        cfg.add(oc);
                    }
                    device.createCaptureSession(new SessionConfiguration(
                            SessionConfiguration.SESSION_REGULAR, cfg, handler::post, cb));
                } else {
                    device.createCaptureSession(surfaces, cb, handler);
                }
            } catch (Exception e) {
                throw new ProbeFailure("configure", e.toString());
            }
            await(l, 5000, "configure", "createCaptureSession");
            if (session == null) throw new ProbeFailure("configure", String.valueOf(err.get()));
        }

        @Override public void close() {
            try { if (session != null) session.close(); } catch (RuntimeException ignored) { }
            try { if (device != null) device.close(); } catch (RuntimeException ignored) { }
            thread.quitSafely();
        }
    }

    private static Outcome captureOne(CameraManager m, String id, int format, Size size, Token token)
            throws ProbeFailure {
        long t0 = System.nanoTime();
        ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), format, 2);
        try (Rig rig = new Rig(token)) {
            CountDownLatch got = new CountDownLatch(1);
            AtomicReference<String> err = new AtomicReference<>();
            reader.setOnImageAvailableListener(r -> {
                Image img = r.acquireLatestImage();
                if (img != null) { img.close(); got.countDown(); }
            }, rig.handler);
            rig.open(m, id);
            rig.configure(Collections.singletonList(reader.getSurface()), 0, false);
            try {
                boolean preview = format == ImageFormat.YUV_420_888 || format == ImageFormat.PRIVATE;
                CaptureRequest.Builder b = rig.device.createCaptureRequest(
                        preview ? CameraDevice.TEMPLATE_PREVIEW : CameraDevice.TEMPLATE_STILL_CAPTURE);
                b.addTarget(reader.getSurface());
                CameraCaptureSession.CaptureCallback cb = new CameraCaptureSession.CaptureCallback() {
                    @Override public void onCaptureFailed(@NonNull CameraCaptureSession s,
                                                          @NonNull CaptureRequest r, @NonNull CaptureFailure f) {
                        err.set("capture failed reason " + f.getReason());
                    }
                    @Override public void onCaptureCompleted(@NonNull CameraCaptureSession s,
                                                             @NonNull CaptureRequest r, @NonNull TotalCaptureResult res) {
                        err.set(null); got.countDown();
                    }
                };
                if (preview) rig.session.setRepeatingRequest(b.build(), cb, rig.handler);
                else rig.session.capture(b.build(), cb, rig.handler);
                if (!got.await(3000, TimeUnit.MILLISECONDS)) throw new ProbeFailure("capture", err.get() != null ? err.get() : "no frame in 3 s");
            } catch (InterruptedException e) {
                throw new ProbeFailure("cancelled", "interrupted");
            } catch (ProbeFailure e) {
                throw e;
            } catch (Exception e) {
                throw new ProbeFailure("capture", e.toString());
            }
            if (err.get() != null) throw new ProbeFailure("capture", err.get());
            return new Outcome(State.VERIFIED, (format == ImageFormat.RAW_SENSOR ? "RAW "
                    : format == ImageFormat.JPEG ? "still JPEG "
                    : format == ImageFormat.PRIVATE ? "preview PRIVATE " : "preview YUV ")
                    + size + " frame in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        } finally {
            reader.close();
        }
    }

    /** Smallest advertised size that still covers the target, else the largest below it. */
    private static Size nearestTo(Size[] sizes, int w, int h) {
        if (sizes == null || sizes.length == 0) return null;
        Size best = null;
        for (Size z : sizes) {
            long px = (long) z.getWidth() * z.getHeight();
            if (px < (long) w * h) continue;
            if (best == null || px < (long) best.getWidth() * best.getHeight()) best = z;
        }
        if (best != null) return best;
        for (Size z : sizes)
            if (best == null || (long) z.getWidth() * z.getHeight() > (long) best.getWidth() * best.getHeight()) best = z;
        return best;
    }

    static final class Candidate {
        final int format; final Size size;
        Candidate(int format, Size size) { this.format = format; this.size = size; }
    }

    private static final int[] LENS_FORMATS = {ImageFormat.YUV_420_888, ImageFormat.JPEG,
            ImageFormat.PRIVATE, ImageFormat.RAW_SENSOR};
    private static final int[][] LENS_SIZES = {{640, 480}, {1280, 720}};
    private static final int MAX_LENS_ATTEMPTS = 5;

    /** Stream combinations to try for a lens, most common first: one small and one HD size per format. */
    static List<Candidate> candidates(java.util.function.IntFunction<Size[]> outputSizes) {
        List<Candidate> out = new ArrayList<>();
        for (int format : LENS_FORMATS) {
            Size[] sizes = outputSizes.apply(format);
            if (sizes == null || sizes.length == 0) continue;
            Size prev = null;
            for (int[] wh : LENS_SIZES) {
                Size z = format == ImageFormat.RAW_SENSOR ? nearestTo(sizes, 0, 0) : nearestTo(sizes, wh[0], wh[1]);
                if (z == null || z.equals(prev)) continue;
                prev = z;
                out.add(new Candidate(format, z));
                if (format == ImageFormat.RAW_SENSOR) break;
            }
        }
        return out.size() > MAX_LENS_ATTEMPTS ? out.subList(0, MAX_LENS_ATTEMPTS) : out;
    }

    private static final class LensProbe implements Probe {
        final CameraManager m; final String id;
        LensProbe(CameraManager m, String id) { this.m = m; this.id = id; }
        public String id() { return "lens-" + id; }
        public String label() {
            CameraCharacteristics c = chars(m, id);
            String facing = "";
            String focal = "";
            if (c != null) {
                Integer f = c.get(CameraCharacteristics.LENS_FACING);
                facing = f != null && f == CameraCharacteristics.LENS_FACING_FRONT ? " front" : "";
                float[] fl = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
                if (fl != null && fl.length > 0) focal = String.format(java.util.Locale.US, " %.1f mm", fl[0]);
            }
            return "Camera " + id + facing + focal;
        }
        public long deadlineMs() { return 22000; }
        public Outcome run(Token t) throws ProbeFailure {
            if (guarded(id)) return new Outcome(State.UNVERIFIED, "known stock-firmware provider crash; not opened");
            CameraCharacteristics c = chars(m, id);
            StreamConfigurationMap map = c == null ? null : c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (map == null) return new Outcome(State.UNVERIFIED, "no stream map advertised");
            ProbeFailure last = null;
            boolean any = false;
            for (Candidate cand : candidates(map::getOutputSizes)) {
                any = true;
                try {
                    return captureOne(m, id, cand.format, cand.size, t);
                } catch (ProbeFailure f) {
                    if ("cancelled".equals(f.phase)) throw f;
                    last = f;
                }
            }
            if (last != null) throw last;
            return new Outcome(State.UNVERIFIED, any ? "no output opened" : "no YUV, JPEG or PRIVATE output advertised");
        }
    }

    private static final class RawProbe implements Probe {
        final CameraManager m; final String[] ids;
        RawProbe(CameraManager m, String[] ids) { this.m = m; this.ids = ids; }
        public String id() { return "raw"; }
        public String label() { return "RAW capture"; }
        public long deadlineMs() { return 6000; }
        public Outcome run(Token t) throws ProbeFailure {
            for (String id : ids) {
                CameraCharacteristics c = chars(m, id);
                if (c == null || guarded(id)) continue;
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                int[] caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
                StreamConfigurationMap map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK || caps == null || map == null) continue;
                boolean raw = false;
                for (int cap : caps) if (cap == CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW) raw = true;
                Size[] sizes = raw ? map.getOutputSizes(ImageFormat.RAW_SENSOR) : null;
                if (sizes == null || sizes.length == 0) continue;
                return captureOne(m, id, ImageFormat.RAW_SENSOR, sizes[0], t);
            }
            return new Outcome(State.UNVERIFIED, "no RAW_SENSOR output advertised on an unguarded back camera");
        }
    }

    private static final class VideoProbe implements Probe {
        final CameraManager m; final String[] ids; final String id, label, mime;
        final int w, h, fps; final boolean hdr, highSpeed;
        java.io.File cacheDir;

        VideoProbe(CameraManager m, String[] ids, String id, String label, String mime, int w, int h,
                   int fps, boolean hdr, boolean highSpeed) {
            this.m = m; this.ids = ids; this.id = id; this.label = label; this.mime = mime;
            this.w = w; this.h = h; this.fps = fps; this.hdr = hdr; this.highSpeed = highSpeed;
        }

        public String id() { return id; }
        public String label() { return label; }
        public long deadlineMs() { return highSpeed ? 16000 : 20000; }
        /** High-speed probes first try the record surface alone, then add a drained preview. */
        private boolean withPreview;
        private boolean codecRateHints = true;

        public Outcome run(Token t) throws ProbeFailure {
            String apvName = VideoCodecOptions.APV.equals(mime) ? ApvRecorder.findEncoder() : null;
            if (VideoCodecOptions.APV.equals(mime) && apvName == null)
                return new Outcome(State.UNVERIFIED, "no hardware APV encoder");
            for (String cam : ids) {
                CameraCharacteristics c = chars(m, cam);
                if (c == null || guarded(cam)) continue;
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
                Size size = new Size(w, h);
                Range<Integer> hsRoute = null;
                boolean hs;
                try {
                    if (highSpeed) {
                        size = null;
                        for (VideoModeSupport.HighSpeedRange r : VideoModeSupport.constrainedHighSpeedRanges(c)) {
                            if (r.fixed() && r.lowerFps() == fps && r.size().getWidth() <= 1920
                                    && r.size().getHeight() <= 1080) { size = r.size(); break; }
                        }
                        if (size == null) continue;
                        hsRoute = VideoModeSupport.requireConstrainedHighSpeedRoute(c, size, fps);
                    } else {
                        if (hdr && !advertisesHlg(c)) continue;
                        hsRoute = VideoModeSupport.requireCameraRoute(c, size, fps, hdr);
                    }
                    hs = highSpeed || hsRoute != null;
                } catch (IllegalArgumentException notAdvertised) {
                    continue;
                }
                if (!highSpeed) return encode(cam, size, hsRoute, hs, apvName, t);
                ProbeFailure last = null;
                for (HfrAttempt a : HfrAttempt.plan()) {
                    withPreview = a.withPreview;
                    codecRateHints = a.rateHints;
                    try {
                        return encode(cam, size, hsRoute, hs, apvName, t);
                    } catch (ProbeFailure f) {
                        if ("cancelled".equals(f.phase)) throw f;
                        last = f;
                    }
                }
                throw last;
            }
            if (!highSpeed && !hdr) return labRoute(apvName, t);
            return new Outcome(State.UNVERIFIED, "not advertised by any unguarded back camera");
        }

        /**
         * The app admits 4K60 and 8K through an exact regular session that the camera does not
         * advertise (Video Lab route), so the probe opens the same session on each unguarded back
         * camera instead of trusting the advertisement.
         */
        private Outcome labRoute(String apvName, Token t) throws ProbeFailure {
            ProbeFailure last = null;
            int tried = 0;
            for (String cam : ids) {
                CameraCharacteristics c = chars(m, cam);
                if (c == null || guarded(cam)) continue;
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
                if (++tried > 3) break;
                try {
                    Outcome o = encode(cam, new Size(w, h), null, false, apvName, t);
                    return new Outcome(o.state, o.detail + " (exact regular session, not advertised)");
                } catch (ProbeFailure f) {
                    if ("cancelled".equals(f.phase)) throw f;
                    last = new ProbeFailure(f.phase, "cam " + cam + ": " + f.getMessage());
                }
            }
            if (last != null) throw last;
            return new Outcome(State.UNVERIFIED, "no unguarded back camera");
        }

        /** APV goes through the canonical ApvRecorder (encoder + muxer), exactly like a real clip. */
        private Outcome encodeApv(String cam, Size size, String apvName, Token t) throws ProbeFailure {
            long px = (long) size.getWidth() * size.getHeight();
            int bps = (int) Math.min(1_000_000_000L, px * fps * 4 / 5);
            ProbeClip clip = new ProbeClip(cacheDir, id);
            com.particlesdevs.photoncamera.processing.encoder.ApvRecorder rec =
                    new com.particlesdevs.photoncamera.processing.encoder.ApvRecorder(
                            clip.file().getAbsolutePath(), size.getWidth(), size.getHeight(), fps, bps, 0, -1, 0, 0, false);
            try {
                Surface input;
                try {
                    input = rec.prepare();
                    rec.start();
                } catch (Exception e) {
                    throw new ProbeFailure("encoder", e.toString());
                }
                long t0;
                try (Rig rig = new Rig(t)) {
                    rig.open(m, cam);
                    List<Surface> targets = new ArrayList<>();
                    targets.add(input);
                    rig.configure(targets, 0, false);
                    try {
                        CaptureRequest.Builder b = rig.device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
                        b.addTarget(input);
                        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, new Range<>(fps, fps));
                        rig.session.setRepeatingRequest(b.build(), null, rig.handler);
                    } catch (Exception e) {
                        throw new ProbeFailure("capture", e.toString());
                    }
                    t0 = System.nanoTime();
                    int need = Math.max(8, Math.min(30, fps / 4));
                    while (System.nanoTime() - t0 < 1_500_000_000L && !t.isCancelled()) {
                        if (rec.frameCount() >= Math.max(need, fps / 2)) break;
                        try { Thread.sleep(50); } catch (InterruptedException e) { break; }
                    }
                    if (t.isCancelled()) throw new ProbeFailure("cancelled", "cancelled");
                }
                double secs = (System.nanoTime() - t0) / 1e9;
                try { rec.stop(); } catch (RuntimeException e) { throw new ProbeFailure("mux", e.getMessage()); }
                long frames = rec.frameCount();
                String bad = ProbeClip.verify(frames, clip.size(), Math.max(8, Math.min(30, fps / 4)));
                if (bad != null) throw new ProbeFailure("mux", bad);
                return new Outcome(State.VERIFIED, String.format(java.util.Locale.US,
                        "cam %s %s %d frames muxed by ApvRecorder, %.1f fps, %d KiB clip written and deleted",
                        cam, size, frames, frames / Math.max(0.1, secs), clip.size() / 1024));
            } finally {
                rec.release();
                clip.close();
            }
        }

        private boolean advertisesHlg(CameraCharacteristics c) {
            if (Build.VERSION.SDK_INT < 33) return false;
            DynamicRangeProfiles p = c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES);
            return p != null && p.getSupportedProfiles().contains(DynamicRangeProfiles.HLG10);
        }

        private Outcome encode(String cam, Size size, Range<Integer> hsRoute, boolean hs, String apvName, Token t)
                throws ProbeFailure {
            if (apvName != null && cacheDir != null) return encodeApv(cam, size, apvName, t);
            long px = (long) size.getWidth() * size.getHeight();
            boolean apv = apvName != null;
            long bps = apv ? Math.min(1_000_000_000L, px * fps * 4 / 5)
                    : Math.max(8_000_000L, Math.min(200_000_000L, px * fps / 10));
            MediaFormat f = MediaFormat.createVideoFormat(mime, size.getWidth(), size.getHeight());
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            f.setInteger(MediaFormat.KEY_BIT_RATE, (int) bps);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, apv ? 0 : 1);
            if (highSpeed && codecRateHints) {
                f.setInteger(MediaFormat.KEY_CAPTURE_RATE, fps);
                f.setInteger(MediaFormat.KEY_OPERATING_RATE, fps);
                f.setInteger(MediaFormat.KEY_PRIORITY, 0);
            }
            if (apv) {
                try { f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.APVProfile422_10); }
                catch (RuntimeException ignored) { }
            }
            if (hdr) {
                f.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10);
                f.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020);
                f.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_HLG);
            }
            MediaCodec codec = null;
            android.media.MediaMuxer muxer = null;
            int track = -1;
            boolean muxing = false;
            ProbeClip clip = cacheDir == null ? null : new ProbeClip(cacheDir, id);
            Surface input = null;
            DrainedPreview drained = null;
            try {
                try {
                    codec = apv ? MediaCodec.createByCodecName(apvName) : MediaCodec.createEncoderByType(mime);
                    codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                    input = codec.createInputSurface();
                    codec.start();
                } catch (Exception e) {
                    throw new ProbeFailure("encoder", e.toString());
                }
                long window = 3000;
                int target = Math.max(8, Math.min(30, fps / 4));
                try (Rig rig = new Rig(t)) {
                    rig.open(m, cam);
                    List<Surface> targets = new ArrayList<>();
                    targets.add(input);
                    if (highSpeed) {
                        if (withPreview) {
                            drained = new DrainedPreview(size.getWidth(), size.getHeight());
                            if (drained.surface() != null) targets.add(drained.surface());
                        }
                    }
                    rig.configure(targets, hdr ? DynamicRangeProfiles.HLG10 : 0, hs);
                    java.util.concurrent.atomic.AtomicInteger results = new java.util.concurrent.atomic.AtomicInteger();
                    java.util.concurrent.atomic.AtomicInteger failures = new java.util.concurrent.atomic.AtomicInteger();
                    CameraCaptureSession.CaptureCallback counter = new CameraCaptureSession.CaptureCallback() {
                        @Override public void onCaptureCompleted(@NonNull CameraCaptureSession s,
                                @NonNull CaptureRequest r, @NonNull android.hardware.camera2.TotalCaptureResult res) {
                            results.incrementAndGet();
                        }
                        @Override public void onCaptureFailed(@NonNull CameraCaptureSession s,
                                @NonNull CaptureRequest r, @NonNull CaptureFailure fl) {
                            failures.incrementAndGet();
                        }
                        @Override public void onCaptureBufferLost(@NonNull CameraCaptureSession s,
                                @NonNull CaptureRequest r, @NonNull Surface target, long frame) {
                            failures.incrementAndGet();
                        }
                    };
                    try {
                        CaptureRequest.Builder b = rig.device.createCaptureRequest(
                                CameraDevice.TEMPLATE_RECORD);
                        for (Surface tgt : targets) b.addTarget(tgt);
                        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                hsRoute != null ? hsRoute : new Range<>(fps, fps));
                        if (hs) {
                            List<CaptureRequest> burst = ((CameraConstrainedHighSpeedCaptureSession) rig.session)
                                    .createHighSpeedRequestList(b.build());
                            rig.session.setRepeatingBurst(burst, counter, rig.handler);
                        } else {
                            rig.session.setRepeatingRequest(b.build(), counter, rig.handler);
                        }
                    } catch (Exception e) {
                        throw new ProbeFailure("capture", e.toString());
                    }
                    MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
                    long deadline = System.nanoTime() + window * 1_000_000L;
                    int frames = 0;
                    long firstUs = -1, lastUs = -1;
                    int want = clip != null ? Math.max(target + fps / 2, fps) : target + fps / 2;
                    while (frames < want && System.nanoTime() < deadline && !t.isCancelled()) {
                        int idx;
                        try {
                            idx = codec.dequeueOutputBuffer(info, 20_000);
                        } catch (RuntimeException e) {
                            throw new ProbeFailure("encode", e.toString());
                        }
                        if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED && clip != null && muxer == null) {
                            try {
                                muxer = new android.media.MediaMuxer(clip.file().getAbsolutePath(),
                                        android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                                track = muxer.addTrack(codec.getOutputFormat());
                                muxer.start();
                                muxing = true;
                            } catch (Exception e) {
                                muxing = false;
                            }
                        }
                        if (idx >= 0) {
                            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                                frames++;
                                if (muxing) {
                                    try { muxer.writeSampleData(track, codec.getOutputBuffer(idx), info); }
                                    catch (RuntimeException e) { muxing = false; }
                                }
                                if (firstUs < 0) firstUs = info.presentationTimeUs;
                                lastUs = info.presentationTimeUs;
                            }
                            codec.releaseOutputBuffer(idx, false);
                        }
                    }
                    if (frames < target)
                        throw new ProbeFailure("encode", frames + " encoded frames in " + window + " ms, need " + target
                                + "; camera completed " + results.get() + " capture results, " + failures.get()
                                + " failed/lost" + (highSpeed ? " (preview " + withPreview + ", rate hints "
                                + codecRateHints + ")" : ""));
                    double measured = lastUs > firstUs ? (frames - 1) * 1e6 / (lastUs - firstUs) : 0;
                    String file = "";
                    if (clip != null) {
                        if (muxer != null) {
                            try { muxer.stop(); } catch (RuntimeException ignored) { muxing = false; }
                            muxer.release();
                            muxer = null;
                        }
                        file = muxing && clip.size() > 0 ? ", clip " + clip.size() / 1024 + " KiB written and deleted"
                                : ", clip not muxed (encoder frames counted)";
                    }
                    return new Outcome(State.VERIFIED, String.format(java.util.Locale.US,
                            "cam %s %s %d frames, %.1f fps measured%s%s", cam, size, frames, measured,
                            hs ? " (constrained high speed)" : "", file));
                }
            } finally {
                if (muxer != null) {
                    try { muxer.release(); } catch (RuntimeException ignored) { }
                }
                if (clip != null) clip.close();
                if (codec != null) {
                    try { codec.stop(); } catch (RuntimeException ignored) { }
                    codec.release();
                }
                if (input != null) input.release();
                if (drained != null) drained.close();
            }
        }
    }
}
