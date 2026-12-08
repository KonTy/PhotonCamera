package com.particlesdevs.photoncamera.capture;

import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.Face;
import android.hardware.camera2.params.MeteringRectangle;
import android.os.Build;

import com.particlesdevs.photoncamera.control.SubjectFrameMapping;
import com.particlesdevs.photoncamera.control.SubjectFocusPolicy;
import com.particlesdevs.photoncamera.control.TappedSubjectTracker;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Called only inside the controller's ordinary admission and video-owner lock. */
public final class SubjectAutoFocus {
    enum Status { OFF, READY, EYE, FACE, FACE_SELECTED, LOST, SEARCHING, AMBIGUOUS, UNSUPPORTED, MAPPING_UNKNOWN, OWNER_CHANGED, CONTINUOUS_REQUIRED }
    private static final long TAP_MAX_AGE_NS = 250_000_000L;
    /** The AF region stays on the last known spot this long after the person leaves, so AF does not hunt. */
    static final long HOLD_NS = 3_000_000_000L;
    private SubjectFocusPolicy.Target targetPolicy = SubjectFocusPolicy.Target.EYE;
    private SubjectFocusPolicy.Response response = SubjectFocusPolicy.Response.NORMAL;
    private final TappedSubjectTracker tracker = new TappedSubjectTracker();
    private final ArrayDeque<Frame> frames = new ArrayDeque<>();
    private Object session;
    private CaptureRequest.Builder builder;
    private CameraCharacteristics characteristics;
    private long epoch, lastFrame = -1, lastTimestamp = -1, lastReceived, lastWrite;
    private int detectionMode, continuousMode;
    private Integer savedAfMode;
    private Integer savedDetectionMode;
    private Integer savedRotateAndCrop;
    private boolean ownsRotateAndCrop;
    private MeteringRectangle[] savedAfRegions, writtenRegions;
    private Status status = Status.OFF;
    private boolean configured;
    private boolean video;
    private SubjectFrameMapping selectedMapping;
    private boolean searching;
    private long searchSince;
    private TappedSubjectTracker.Box lastRegion;

    private static final class Frame {
        final long epoch, number, timestamp, received;
        final Integer afState, afMode;
        final TappedSubjectTracker.Box crop;
        final List<TappedSubjectTracker.Face> faces;
        Frame(long epoch, long number, long timestamp, long received,
              TappedSubjectTracker.Box crop, List<TappedSubjectTracker.Face> faces, Integer afState, Integer afMode) {
            this.epoch = epoch; this.number = number; this.timestamp = timestamp;
            this.received = received; this.crop = crop; this.faces = faces;
            this.afState = afState;
            this.afMode = afMode;
        }
    }

    /** Colour histogram of a surface-space {l,t,r,b} face rect, or null when no frame is available. */
    interface AppearanceSampler { float[] histogram(float[] surfaceRect); }
    private AppearanceSampler sampler;
    void setSampler(AppearanceSampler s) { sampler = s; }

    private void bindAppearance(SubjectFrameMapping mapping, TappedSubjectTracker.Box crop, int w, int h) {
        AppearanceSampler s = sampler;
        if (s == null || mapping == null || crop == null) { tracker.setAppearance(null); return; }
        tracker.setFrame(crop);
        tracker.setAppearance(b -> {
            float[] r = mapping.surfaceRect(b, crop, w, h);
            return r == null ? null : s.histogram(r);
        });
    }

    Status status() { return status; }

    /** Box for the UI: surface rect {l,t,r,b} plus state; rect null when there is nothing to draw. */
    static final class TrackSnapshot {
        static final int NONE = 0, ACQUIRING = 1, LOCKED = 2, LOST = 3, SEARCHING = 4;
        final int state; final float[] rect;
        TrackSnapshot(int state, float[] rect) { this.state = state; this.rect = rect; }
    }

    TrackSnapshot snapshot(int streamWidth, int streamHeight) {
        if (!active()) return new TrackSnapshot(status == Status.LOST ? TrackSnapshot.LOST : TrackSnapshot.NONE, null);
        Frame last = frames.peekLast();
        TappedSubjectTracker.Box region = searching ? lastRegion : tracker.region();
        if (last == null || selectedMapping == null || region == null) return new TrackSnapshot(TrackSnapshot.NONE, null);
        float[] rect = selectedMapping.surfaceRect(region, last.crop, streamWidth, streamHeight);
        if (searching) return new TrackSnapshot(rect == null ? TrackSnapshot.NONE : TrackSnapshot.SEARCHING, rect);
        Integer af = last.afState;
        boolean locked = af != null && (af == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED
                || af == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED);
        return new TrackSnapshot(rect == null ? TrackSnapshot.NONE : locked && !tracker.provisional() ? TrackSnapshot.LOCKED
                : TrackSnapshot.ACQUIRING, rect);
    }
    boolean active() { return tracker.active() || searching; }
    /** Drops the remembered person, e.g. when the user takes over focus. */
    void forgetPerson() { tracker.forgetPerson(); }
    long epoch() { return epoch; }
    long lastReceived() { return lastReceived; }
    int platformApiLevel() { return Build.VERSION.SDK_INT; }

    boolean setPolicy(SubjectFocusPolicy.Target target, SubjectFocusPolicy.Response response) {
        if (target == null || response == null)
            throw new IllegalArgumentException("Missing subject focus policy");
        if (targetPolicy == target && this.response == response) return false;
        boolean changed = cancel(Status.READY, true);
        clearHistory();
        tracker.setTargetPolicy(target);
        targetPolicy = target;
        this.response = response;
        return changed;
    }

    void invalidate() {
        epoch++; searching = false; tracker.reset(); tracker.forgetPerson(); frames.clear(); session = null; builder = null;
        characteristics = null; configured = false; writtenRegions = null;
        savedAfRegions = null; savedAfMode = null;
        savedDetectionMode = null;
        savedRotateAndCrop = null; ownsRotateAndCrop = false;
        lastFrame = -1; lastTimestamp = -1; lastWrite = 0; lastReceived = 0;
        status = Status.OFF;
        selectedMapping = null;
    }

    void clearHistory() {
        epoch++; frames.clear(); selectedMapping = null;
    }

    void suspend(Status reason) {
        if (status == reason && !active() && frames.isEmpty()) return;
        epoch++; searching = false; tracker.reset(); frames.clear(); selectedMapping = null;
        // Keep request-ownership snapshots for a later admitted restore.
        status = reason;
    }

    public static int detectionMode(int[] modes) {
        if (contains(modes, CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL))
            return CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL;
        if (contains(modes, CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE))
            return CaptureRequest.STATISTICS_FACE_DETECT_MODE_SIMPLE;
        return CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF;
    }

    /** Returns true only when an admitted builder was changed. */
    boolean configure(Object session, CaptureRequest.Builder builder, CameraCharacteristics c,
                      boolean enabled, boolean video) {
        if (this.session != session || this.builder != builder || characteristics != c) {
            invalidate(); this.session = session; this.builder = builder; characteristics = c;
        }
        boolean pendingRestore = !active() && writtenRegions != null && cancel(status, true);
        if (!enabled) {
            boolean changed = cancel(Status.OFF, true) || pendingRestore;
            frames.clear();
            if (configured) {
                if (Integer.valueOf(detectionMode).equals(builder.get(CaptureRequest.STATISTICS_FACE_DETECT_MODE)))
                    builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, savedDetectionMode);
                restoreRotation();
                configured = false; epoch++; changed = true;
            }
            status = Status.OFF;
            return changed;
        }
        if (configured && this.video != video) {
            return configure(session, builder, c, false, video) || pendingRestore;
        }
        if (configured) return pendingRestore;
        if (platformApiLevel() < 31) { status = Status.UNSUPPORTED; return false; }
        if (c == null) { status = Status.UNSUPPORTED; return false; }
        detectionMode = detectionMode(c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES));
        this.video = video;
        Float minimum = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE);
        Integer regions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF);
        int[] af = c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
        continuousMode = video ? CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                : CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE;
        if (detectionMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF || minimum == null
                || !Float.isFinite(minimum) || minimum <= 0 || regions == null || regions <= 0
                || !contains(af, continuousMode)) {
            status = Status.UNSUPPORTED;
            return false;
        }
        int[] rotations = c.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES);
        if (rotations != null && !contains(rotations, CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)) {
            status = Status.UNSUPPORTED;
            return false;
        }
        savedDetectionMode = builder.get(CaptureRequest.STATISTICS_FACE_DETECT_MODE);
        if (rotations != null) {
            savedRotateAndCrop = builder.get(CaptureRequest.SCALER_ROTATE_AND_CROP);
            builder.set(CaptureRequest.SCALER_ROTATE_AND_CROP, CaptureRequest.SCALER_ROTATE_AND_CROP_NONE);
            ownsRotateAndCrop = true;
        }
        builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, detectionMode);
        configured = true; status = Status.READY;
        return true;
    }

    boolean observe(CaptureRequest request, CaptureResult result, long received,
                    boolean routeQualified, int streamWidth, int streamHeight, SubjectFrameMapping mapping) {
        if (!configured || result.getRequest() != request) return false;
        long number = result.getFrameNumber();
        Long timestamp = result.get(CaptureResult.SENSOR_TIMESTAMP);
        if (timestamp == null || number <= lastFrame || timestamp <= lastTimestamp) return false;
        lastFrame = number; lastTimestamp = timestamp;
        Integer reportedDetection = result.get(CaptureResult.STATISTICS_FACE_DETECT_MODE);
        TappedSubjectTracker.Box crop = qualifiedCrop(characteristics, request, result, routeQualified);
        if (reportedDetection == null || reportedDetection != detectionMode
                || !Integer.valueOf(detectionMode).equals(request.get(CaptureRequest.STATISTICS_FACE_DETECT_MODE))
                || crop == null
                || streamWidth <= 0 || streamHeight <= 0) {
            frames.clear();
            return cancel(Status.MAPPING_UNKNOWN, true);
        }
        Face[] metadata = result.get(CaptureResult.STATISTICS_FACES);
        List<TappedSubjectTracker.Face> faces = scalarFaces(metadata, crop);
        if (faces == null) {
            frames.clear();
            return cancel(Status.MAPPING_UNKNOWN, true);
        }
        Frame previous = frames.peekLast();
        Frame frame = new Frame(epoch, number, timestamp, received, crop, faces,
                result.get(CaptureResult.CONTROL_AF_STATE), result.get(CaptureResult.CONTROL_AF_MODE));
        if (frames.size() == 8) frames.removeFirst();
        frames.addLast(frame);
        bindAppearance(mapping, crop, streamWidth, streamHeight);
        if (!active()) {
            if (tracker.memory().expired(timestamp)) {
                tracker.forgetPerson();
                if (status == Status.SEARCHING) status = Status.LOST;
            }
            return (targetPolicy.automatic() || tracker.memory().isSet())
                    && acquireAutomatic(request, frame, mapping, received,
                    streamWidth, streamHeight);
        }
        if (previous == null || !crop.same(previous.crop) || selectedMapping == null
                || !selectedMapping.sameGeometry(mapping))
            return cancel(Status.MAPPING_UNKNOWN, true);
        if (!ownsAf()) return cancel(Status.OWNER_CHANGED, false);
        if (!Integer.valueOf(continuousMode).equals(frame.afMode)
                || !Integer.valueOf(continuousMode).equals(request.get(CaptureRequest.CONTROL_AF_MODE)))
            return cancel(Status.MAPPING_UNKNOWN, true);
        lastReceived = received;
        if (searching) return search(frame, received);
        TappedSubjectTracker.Box before = tracker.region();
        tracker.update(tracker.generation(), faces, number, timestamp);
        if (!tracker.active()) {
            if (tracker.memory().isSet() && before != null) {
                // The chosen person is remembered: hold the region and keep looking for them.
                searching = true; searchSince = received; lastRegion = before;
                status = Status.SEARCHING;
                return false;
            }
            return cancel(tracker.state() == TappedSubjectTracker.State.AMBIGUOUS
                    ? Status.AMBIGUOUS : Status.LOST, true);
        }
        status = trackingStatus();
        if (received - lastWrite < response.intervalNs) return false;
        return writeRegion(received);
    }

    private boolean search(Frame frame, long received) {
        if (tracker.selectAutomatic(frame.faces, detectionMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL,
                frame.number, frame.timestamp)) {
            searching = false;
            return writeRegion(received);
        }
        if (received - searchSince > HOLD_NS) return cancel(Status.SEARCHING, true);
        return false;
    }

    private boolean acquireAutomatic(CaptureRequest request, Frame frame,
                                     SubjectFrameMapping mapping, long now,
                                     int streamWidth, int streamHeight) {
        if (mapping == null || !mapping.valid() || mapping.timestamp != frame.timestamp
                || streamWidth <= 0 || streamHeight <= 0) return false;
        Rect currentCrop = builder.get(CaptureRequest.SCALER_CROP_REGION);
        if (currentCrop == null || !frame.crop.same(box(currentCrop))) return false;
        Integer mode = builder.get(CaptureRequest.CONTROL_AF_MODE);
        Integer trigger = builder.get(CaptureRequest.CONTROL_AF_TRIGGER);
        if (mode == null || mode != continuousMode || trigger == null
                || trigger != CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                || frame.afMode == null || !frame.afMode.equals(mode)
                || frame.afState == null
                || frame.afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
                || frame.afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                || frame.afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                || !Integer.valueOf(detectionMode).equals(
                        builder.get(CaptureRequest.STATISTICS_FACE_DETECT_MODE))) {
            return false;
        }
        if (!tracker.selectAutomatic(frame.faces,
                detectionMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL,
                frame.number, frame.timestamp)) return false;
        savedAfMode = mode;
        MeteringRectangle[] regions = builder.get(CaptureRequest.CONTROL_AF_REGIONS);
        savedAfRegions = regions == null ? null : regions.clone();
        epoch++;
        frames.clear();
        frames.add(new Frame(epoch, frame.number, frame.timestamp, frame.received, frame.crop,
                frame.faces, frame.afState, frame.afMode));
        selectedMapping = mapping;
        lastReceived = now;
        return writeRegion(now);
    }

    boolean select(SubjectFrameMapping mapping, double surfaceX, double surfaceY, long now,
                   int streamWidth, int streamHeight, boolean ordinaryTapOwned) {
        if (!configured || mapping == null || !mapping.valid() || ordinaryTapOwned
                || now < mapping.drawnAt || now - mapping.drawnAt > TAP_MAX_AGE_NS) {
            if (configured) status = Status.MAPPING_UNKNOWN;
            return false;
        }
        Frame frame = null;
        for (Frame candidate : frames) if (candidate.epoch == epoch && candidate.timestamp == mapping.timestamp)
            frame = candidate;
        if (frame == null || now < frame.received || now - frame.received > TAP_MAX_AGE_NS) {
            status = Status.MAPPING_UNKNOWN; return false;
        }
        Rect currentCrop = builder.get(CaptureRequest.SCALER_CROP_REGION);
        if (currentCrop == null || !frame.crop.same(box(currentCrop))) {
            status = Status.MAPPING_UNKNOWN; return false;
        }
        double[] point = mapping.sensorPoint(surfaceX, surfaceY, frame.crop, streamWidth, streamHeight);
        Integer mode = builder.get(CaptureRequest.CONTROL_AF_MODE);
        Integer trigger = builder.get(CaptureRequest.CONTROL_AF_TRIGGER);
        boolean compatibleFrameMode = frame.afMode != null && (frame.afMode.equals(mode)
                || (active() && ownsAf() && frame.afMode.equals(savedAfMode)));
        if (!video && Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_AUTO).equals(mode)
                && compatibleFrameMode && trigger != null && trigger == CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                && (Integer.valueOf(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED).equals(frame.afState)
                    || Integer.valueOf(CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED).equals(frame.afState))) {
            status = Status.CONTINUOUS_REQUIRED;
            return false;
        }
        if (point == null || mode == null || mode == CaptureRequest.CONTROL_AF_MODE_OFF
                || mode == CaptureRequest.CONTROL_AF_MODE_EDOF
                || (video && mode != continuousMode)
                || trigger == null || trigger != CaptureRequest.CONTROL_AF_TRIGGER_IDLE
                || !compatibleFrameMode
                || !Integer.valueOf(detectionMode).equals(builder.get(CaptureRequest.STATISTICS_FACE_DETECT_MODE))
                || frame.afState == null
                || frame.afState == CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN
                || frame.afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED
                || frame.afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) {
            status = Status.MAPPING_UNKNOWN; return false;
        }
        if (active()) {
            cancel(Status.READY, true);
            mode = builder.get(CaptureRequest.CONTROL_AF_MODE);
        }
        bindAppearance(mapping, frame.crop, streamWidth, streamHeight);
        if (!tracker.select(frame.faces, point[0], point[1],
                detectionMode == CaptureRequest.STATISTICS_FACE_DETECT_MODE_FULL,
                frame.number, frame.timestamp)) {
            status = tracker.state() == TappedSubjectTracker.State.AMBIGUOUS ? Status.AMBIGUOUS : Status.MAPPING_UNKNOWN;
            return false;
        }
        savedAfMode = mode;
        MeteringRectangle[] regions = builder.get(CaptureRequest.CONTROL_AF_REGIONS);
        savedAfRegions = regions == null ? null : regions.clone();
        epoch++;
        frames.clear();
        frames.add(new Frame(epoch, frame.number, frame.timestamp, frame.received, frame.crop, frame.faces,
                frame.afState, frame.afMode));
        builder.set(CaptureRequest.CONTROL_AF_MODE, continuousMode);
        selectedMapping = mapping;
        lastReceived = now;
        writeRegion(now);
        return true;
    }

    boolean expire(long expectedEpoch, long now) {
        return expectedEpoch == epoch && active() && now - lastReceived > TappedSubjectTracker.MAX_GAP_NS
                && cancel(Status.LOST, true);
    }

    boolean cancel(Status reason, boolean restore) {
        boolean changed = writtenRegions != null && restore && ownsAf();
        if (changed) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, savedAfMode);
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, savedAfRegions != null && savedAfRegions.length > 0
                    ? savedAfRegions : new MeteringRectangle[]{new MeteringRectangle(0, 0, 0, 0, 0)});
        }
        if (writtenRegions != null || active()) epoch++;
        searching = false; lastRegion = null;
        if (reason == Status.OFF || reason == Status.OWNER_CHANGED) tracker.forgetPerson();
        tracker.reset(); writtenRegions = null; savedAfMode = null; savedAfRegions = null;
        selectedMapping = null;
        status = reason;
        return changed;
    }

    private boolean ownsAf() {
        if (builder == null || writtenRegions == null
                || !Integer.valueOf(continuousMode).equals(builder.get(CaptureRequest.CONTROL_AF_MODE))) return false;
        MeteringRectangle[] regions = builder.get(CaptureRequest.CONTROL_AF_REGIONS);
        return regions != null && regions.length == 1 && regions[0].equals(writtenRegions[0]);
    }

    private void restoreRotation() {
        if (ownsRotateAndCrop && Integer.valueOf(CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)
                .equals(builder.get(CaptureRequest.SCALER_ROTATE_AND_CROP)))
            builder.set(CaptureRequest.SCALER_ROTATE_AND_CROP, savedRotateAndCrop);
        ownsRotateAndCrop = false;
        savedRotateAndCrop = null;
    }

    private boolean writeRegion(long now) {
        TappedSubjectTracker.Box box = tracker.region();
        MeteringRectangle next = new MeteringRectangle(box.left, box.top, box.right - box.left,
                box.bottom - box.top, MeteringRectangle.METERING_WEIGHT_MAX);
        status = trackingStatus();
        lastWrite = now;
        if (writtenRegions != null && writtenRegions[0].equals(next)) return false;
        writtenRegions = new MeteringRectangle[]{next};
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, writtenRegions);
        // Continuous AF remains IDLE; no START/CANCEL and no AE/AWB ownership transfer.
        return true;
    }

    private Status trackingStatus() {
        return tracker.state() == TappedSubjectTracker.State.EYE ? Status.EYE
                : !targetPolicy.usesEye() ? Status.FACE_SELECTED : Status.FACE;
    }

    static TappedSubjectTracker.Box qualifiedCrop(CameraCharacteristics c, CaptureRequest request,
                                                   CaptureResult result, boolean routeQualified) {
        if (Build.VERSION.SDK_INT < 31 || !routeQualified) return null;
        Integer stabilization = result.get(CaptureResult.CONTROL_VIDEO_STABILIZATION_MODE);
        Integer requestedStabilization = request.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE);
        Integer ois = result.get(CaptureResult.LENS_OPTICAL_STABILIZATION_MODE);
        Integer requestedOis = request.get(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE);
        if (stabilization == null || stabilization != CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                || requestedStabilization == null
                || requestedStabilization != CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF
                || ois == null || ois != CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
                || requestedOis == null || requestedOis != CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF) return null;
        int[] rotations = c.get(CameraCharacteristics.SCALER_AVAILABLE_ROTATE_AND_CROP_MODES);
        Integer requestedRotation = request.get(CaptureRequest.SCALER_ROTATE_AND_CROP);
        Integer actualRotation = result.get(CaptureResult.SCALER_ROTATE_AND_CROP);
        if ((rotations != null || requestedRotation != null || actualRotation != null)
                && (requestedRotation == null || actualRotation == null
                || requestedRotation != CaptureRequest.SCALER_ROTATE_AND_CROP_NONE
                || actualRotation != CaptureRequest.SCALER_ROTATE_AND_CROP_NONE)) return null;
        Float zoom = result.get(CaptureResult.CONTROL_ZOOM_RATIO);
        Float requestedZoom = request.get(CaptureRequest.CONTROL_ZOOM_RATIO);
        if ((zoom != null && zoom != 1f) || (requestedZoom != null && requestedZoom != 1f)) return null;
        Integer distortion = result.get(CaptureResult.DISTORTION_CORRECTION_MODE);
        Integer requestedDistortion = request.get(CaptureRequest.DISTORTION_CORRECTION_MODE);
        Rect active = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
        Rect pre = c.get(CameraCharacteristics.SENSOR_INFO_PRE_CORRECTION_ACTIVE_ARRAY_SIZE);
        Rect array;
        if (distortion == null) {
            if (requestedDistortion != null || active == null || !active.equals(pre)) return null;
            array = active;
        } else {
            if (requestedDistortion == null || !requestedDistortion.equals(distortion)
                    || distortion < CaptureRequest.DISTORTION_CORRECTION_MODE_OFF
                    || distortion > CaptureRequest.DISTORTION_CORRECTION_MODE_HIGH_QUALITY) return null;
            array = distortion == CaptureRequest.DISTORTION_CORRECTION_MODE_OFF ? pre : active;
        }
        Rect crop = result.get(CaptureResult.SCALER_CROP_REGION);
        Rect requestedCrop = request.get(CaptureRequest.SCALER_CROP_REGION);
        if (array == null || crop == null || requestedCrop == null || !crop.equals(requestedCrop)
                || crop.width() <= 0 || crop.height() <= 0 || !array.contains(crop)) return null;
        return box(crop);
    }

    static List<TappedSubjectTracker.Face> scalarFaces(Face[] metadata, TappedSubjectTracker.Box crop) {
        if (metadata == null || metadata.length > TappedSubjectTracker.MAX_FACES) return null;
        List<TappedSubjectTracker.Face> faces = new ArrayList<>(metadata.length);
        for (Face face : metadata) {
            if (face == null) return null;
            Rect rect = face.getBounds();
            if (rect == null || rect.width() <= 0 || rect.height() <= 0
                    || rect.left < crop.left || rect.top < crop.top
                    || rect.right > crop.right || rect.bottom > crop.bottom) return null;
            if (face.getScore() < 1 || face.getScore() > 100) return null;
            faces.add(new TappedSubjectTracker.Face(box(rect), face.getId(), face.getScore(),
                    point(face.getLeftEyePosition()), point(face.getRightEyePosition())));
        }
        return faces;
    }

    private static TappedSubjectTracker.Box box(Rect r) {
        return new TappedSubjectTracker.Box(r.left, r.top, r.right, r.bottom);
    }
    private static int[] point(Point p) { return p == null ? null : new int[]{p.x, p.y}; }
    private static boolean contains(int[] modes, int wanted) {
        if (modes != null) for (int mode : modes) if (mode == wanted) return true;
        return false;
    }
}
