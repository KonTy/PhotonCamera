package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import com.particlesdevs.photoncamera.api.CameraMode;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.concurrent.Executor;

/** One supplied-count-one request experiment, never an effective-transfer assertion. */
public final class VideoLogQualification {
    public static final String LOG = "com.oplus.log.video.mode";
    private static final long OBSERVED_VENDOR = -7904541554371515455L;
    private static final long OBSERVED_TAG_UNSIGNED = 2165899749L;
    private final CaptureRequest.Key<int[]> key;
    public final DiagnosticDrainOwner ledger;
    public final CameraDevice device;
    public final int openToken;
    private final Consumer<String> receipt;
    private final List<Sequence> sequences = new ArrayList<>();
    private boolean attemptBound;
    private int observedFrames;
    public boolean restorationOpening;
    public boolean restorationScheduled;
    public boolean restorationFrameSeen;
    public CameraDevice restorationDevice;
    public int restorationToken;
    public Runnable restoreInputMemory;
    public final Object restorationIdentity = new Object();
    public final DiagnosticDrainOwner.Obligation restoration;

    public static final class Sequence {
        private final Object nonce = new Object();
        public final Object session;
        private final DiagnosticDrainOwner.Obligation ticket;
        private Integer id;
        private Sequence(DiagnosticDrainOwner ledger, Object session, Object device) {
            this.session = session;
            ticket = ledger.expect(DiagnosticDrainOwner.Kind.SEQUENCE, nonce, device);
        }
    }

    public VideoLogQualification(Object owner, CameraDevice device, int openToken,
            VideoQualificationContext.OriginalState staged, CameraCharacteristics current,
            Consumer<String> receipt) {
        key = qualifyReturnedKey(current);
        this.device = Objects.requireNonNull(device, "device");
        this.openToken = openToken;
        this.receipt = Objects.requireNonNull(receipt, "receipt");
        ledger = new DiagnosticDrainOwner(owner, staged, receipt);
        ledger.expect(DiagnosticDrainOwner.Kind.DEVICE_CLOSE, device, device);
        restoration = ledger.expect(DiagnosticDrainOwner.Kind.RESTORATION, restorationIdentity, null);
        receipt.accept("ARMED route=ordinary_VIDEO2 supplied_count=1 requested=2"
                + " required_cardinality=UNKNOWN_ABSENT_DEFAULT curve_selection=UNKNOWN effect=UNKNOWN");
    }

    public static CaptureRequest.Key<int[]> qualifyReturnedKey(CameraCharacteristics current) {
        return qualifyReturnedKey(current, null);
    }

    public enum DescriptorBoundary { CURRENT, REQUEST, SESSION }

    public enum DescriptorStep {
        CHARACTERISTICS_SHAPE, MEMBERSHIP_LIST_READ, MEMBERSHIP_NAME_READ, MEMBERSHIP_SHAPE,
        NATIVE_KEY_LOOKUP, NATIVE_KEY_INVOKE, NATIVE_KEY_SHAPE,
        DECLARED_TYPE_LOOKUP, DECLARED_TYPE_INVOKE, DECLARED_TYPE_SHAPE,
        VENDOR_LOOKUP, VENDOR_INVOKE, VENDOR_SHAPE, TAG_LOOKUP, TAG_INVOKE, TAG_SHAPE,
        NATIVE_TYPE_CLASS_LOOKUP, NATIVE_TYPE_LOOKUP, NATIVE_TYPE_INVOKE, NATIVE_TYPE_SHAPE
    }

    public static final class DescriptorFailure extends IllegalStateException {
        public final DescriptorBoundary boundary;
        public final DescriptorStep step;
        DescriptorFailure(DescriptorBoundary boundary, DescriptorStep step) {
            super("UNKNOWN: descriptor step failed");
            this.boundary = boundary;
            this.step = step;
        }
    }

    private static final class Location {
        DescriptorBoundary boundary = DescriptorBoundary.CURRENT;
        DescriptorStep step = DescriptorStep.CHARACTERISTICS_SHAPE;
    }

    public static CaptureRequest.Key<int[]> inspectReturnedKey(CameraCharacteristics current) {
        Location location = new Location();
        try {
            return qualifyReturnedKey(current, location);
        } catch (RuntimeException | LinkageError error) {
            // This names the attempted step, not the cause or hidden-API policy.
            throw new DescriptorFailure(location.boundary, location.step);
        }
    }

    private static void at(Location location, DescriptorBoundary boundary, DescriptorStep step) {
        if (location != null) {
            location.boundary = boundary;
            location.step = step;
        }
    }

    @SuppressWarnings("unchecked")
    private static CaptureRequest.Key<int[]> qualifyReturnedKey(CameraCharacteristics current, Location location) {
        if (current == null) throw new IllegalStateException("UNKNOWN: current characteristics absent");
        at(location, DescriptorBoundary.REQUEST, DescriptorStep.MEMBERSHIP_LIST_READ);
        CaptureRequest.Key<?> request = unique(current.getAvailableCaptureRequestKeys(), location, DescriptorBoundary.REQUEST);
        at(location, DescriptorBoundary.SESSION, DescriptorStep.MEMBERSHIP_LIST_READ);
        CaptureRequest.Key<?> session = unique(current.getAvailableSessionKeys(), location, DescriptorBoundary.SESSION);
        verifyDescriptor(request, location, DescriptorBoundary.REQUEST);
        verifyDescriptor(session, location, DescriptorBoundary.SESSION);
        // The cast is constrained by each actual returned native key's declared Class and JNI type.
        return (CaptureRequest.Key<int[]>) request;
    }

    static boolean permitsReadOnlyRegularContext(Object hdr, Object lab, Object sdrSession) {
        return "0".equals(hdr) && "0".equals(lab) && "0".equals(sdrSession);
    }

    private static CaptureRequest.Key<?> unique(List<CaptureRequest.Key<?>> keys,
            Location location, DescriptorBoundary boundary) {
        CaptureRequest.Key<?> found = null;
        at(location, boundary, DescriptorStep.MEMBERSHIP_SHAPE);
        if (keys != null) for (CaptureRequest.Key<?> candidate : keys) {
            at(location, boundary, DescriptorStep.MEMBERSHIP_NAME_READ);
            if (candidate != null && LOG.equals(candidate.getName())) {
                at(location, boundary, DescriptorStep.MEMBERSHIP_SHAPE);
                if (found != null) throw new IllegalStateException("UNKNOWN: duplicate returned Log descriptor");
                found = candidate;
            }
            at(location, boundary, DescriptorStep.MEMBERSHIP_SHAPE);
        }
        at(location, boundary, DescriptorStep.MEMBERSHIP_SHAPE);
        if (found == null) throw new IllegalStateException("UNKNOWN: exact returned Log membership absent");
        return found;
    }

    private static void verifyDescriptor(CaptureRequest.Key<?> actual, Location location,
            DescriptorBoundary boundary) {
        try {
            at(location, boundary, DescriptorStep.NATIVE_KEY_LOOKUP);
            Method nativeGetter = actual.getClass().getMethod("getNativeKey");
            at(location, boundary, DescriptorStep.NATIVE_KEY_INVOKE);
            Object nativeKey = nativeGetter.invoke(actual);
            at(location, boundary, DescriptorStep.NATIVE_KEY_SHAPE);
            if (nativeKey == null) throw new IllegalStateException("UNKNOWN: native key absent");
            Class<?> nativeClass = nativeKey.getClass();
            at(location, boundary, DescriptorStep.DECLARED_TYPE_LOOKUP);
            Method typeGetter = nativeClass.getMethod("getType");
            at(location, boundary, DescriptorStep.DECLARED_TYPE_INVOKE);
            Object type = typeGetter.invoke(nativeKey);
            at(location, boundary, DescriptorStep.VENDOR_LOOKUP);
            Method vendorGetter = nativeClass.getMethod("getVendorId");
            at(location, boundary, DescriptorStep.VENDOR_INVOKE);
            Object vendor = vendorGetter.invoke(nativeKey);
            at(location, boundary, DescriptorStep.TAG_LOOKUP);
            Method tagGetter = nativeClass.getMethod("getTag");
            at(location, boundary, DescriptorStep.TAG_INVOKE);
            Object tag = tagGetter.invoke(nativeKey);
            at(location, boundary, DescriptorStep.DECLARED_TYPE_SHAPE);
            if (type != int[].class) {
                throw new IllegalStateException("UNKNOWN: fresh Log descriptor identity/type mismatch");
            }
            at(location, boundary, DescriptorStep.VENDOR_SHAPE);
            if (!(vendor instanceof Long)) throw new IllegalStateException("UNKNOWN: fresh Log descriptor identity/type mismatch");
            at(location, boundary, DescriptorStep.TAG_SHAPE);
            if (!(tag instanceof Integer)) throw new IllegalStateException("UNKNOWN: fresh Log descriptor identity/type mismatch");
            at(location, boundary, DescriptorStep.VENDOR_SHAPE);
            if (((Long) vendor).longValue() != OBSERVED_VENDOR) throw new IllegalStateException("UNKNOWN: fresh Log descriptor identity/type mismatch");
            at(location, boundary, DescriptorStep.TAG_SHAPE);
            if (Integer.toUnsignedLong((Integer) tag) != OBSERVED_TAG_UNSIGNED) throw new IllegalStateException("UNKNOWN: fresh Log descriptor identity/type mismatch");
            at(location, boundary, DescriptorStep.NATIVE_TYPE_CLASS_LOOKUP);
            Class<?> metadataClass = Class.forName("android.hardware.camera2.impl.CameraMetadataNative");
            at(location, boundary, DescriptorStep.NATIVE_TYPE_LOOKUP);
            Method nativeTypeGetter = metadataClass.getMethod("getNativeType", int.class, long.class);
            at(location, boundary, DescriptorStep.NATIVE_TYPE_INVOKE);
            Object nativeType = nativeTypeGetter.invoke(null, tag, vendor);
            at(location, boundary, DescriptorStep.NATIVE_TYPE_SHAPE);
            if (!(nativeType instanceof Integer) || ((Integer) nativeType).intValue() != 1) {
                throw new IllegalStateException("UNKNOWN: fresh Log JNI TYPE_INT32 agreement absent");
            }
        } catch (InvocationTargetException error) {
            throw new IllegalStateException("UNKNOWN ACCESS_ERROR: Log native descriptor getter", error.getCause());
        } catch (ReflectiveOperationException | SecurityException error) {
            throw new IllegalStateException("UNKNOWN ACCESS_ERROR: Log native descriptor getter", error);
        }
    }

    public synchronized void bindAttempt(Object owner, Object attempt, Object actualDevice,
            int generation, int token, CameraMode actualMode) {
        if (attemptBound || actualDevice != device || token != openToken) {
            throw new IllegalStateException("UNKNOWN: diagnostic attempt/epoch identity mismatch");
        }
        ledger.context().bindAttempt(owner, attempt, actualDevice, generation, token, actualMode, "2");
        attemptBound = true;
    }

    public void apply(CaptureRequest.Builder builder, Object actualDevice) {
        if (actualDevice != device || !attemptBound || ledger.context().phase()
                != VideoQualificationContext.Phase.RECORDING) {
            throw new IllegalStateException("UNKNOWN: Log request does not belong to the bound attempt");
        }
        builder.set(key, new int[]{2});
        receipt.accept("REQUEST_SHAPE declared=[I native=TYPE_INT32 supplied_count=1 requested=2"
                + " required_cardinality=UNKNOWN_ABSENT_DEFAULT effective_curve=UNKNOWN");
    }

    public synchronized void frameObserved(int[] requested, long frame, Long exposureNs, Integer sensitivity) {
        if (requested == null || requested.length != 1 || requested[0] != 2) {
            throw new IllegalStateException("UNKNOWN: delivered frame request shape differs");
        }
        observedFrames++;
        if (observedFrames <= 8) receipt.accept("CAPTURE_FRAME frame=" + frame
                + " associated_request=2 supplied_count=1 exposure_ns="
                + (exposureNs == null ? "UNKNOWN_NULL" : exposureNs)
                + " sensitivity=" + (sensitivity == null ? "UNKNOWN_NULL" : sensitivity)
                + " HAL_effect=UNKNOWN encoded_transfer=UNKNOWN");
    }

    public int[] requestedValue(CaptureRequest request) { return request.get(key); }

    public synchronized int observedFrames() { return observedFrames; }

    public synchronized Sequence beforeSequence(Object session, Object actualDevice) {
        if (session == null || actualDevice != device) {
            throw new IllegalStateException("UNKNOWN: foreign sequence producer");
        }
        Sequence sequence = new Sequence(ledger, session, actualDevice);
        sequences.add(sequence);
        return sequence;
    }

    public synchronized void sequenceReturned(Sequence sequence, int actualId) {
        if (!sequences.contains(sequence) || sequence.id != null) {
            throw new IllegalStateException("UNKNOWN: foreign/duplicate returned sequence id");
        }
        sequence.id = actualId;
        receipt.accept("CAPTURE_SEQUENCE_ACCEPTED id=" + actualId + " effect=UNKNOWN");
    }

    public synchronized void sequenceEnded(Object session, int actualId, boolean aborted) {
        for (Sequence sequence : sequences) {
            if (sequence.session == session && sequence.id != null && sequence.id == actualId) {
                ledger.completedCallback(sequence.ticket, DiagnosticDrainOwner.Kind.SEQUENCE, sequence.nonce);
                receipt.accept("CAPTURE_SEQUENCE_TERMINAL id=" + actualId + " aborted=" + aborted
                        + " effect=UNKNOWN");
                return;
            }

        }
        throw new IllegalStateException("UNKNOWN: unbound capture-sequence completion");
    }

    public synchronized boolean sequencesPending() {
        for (Sequence sequence : sequences) if (ledger.pending(sequence.nonce) != null) return true;
        return false;
    }

    public Executor callbackExecutor(Executor delegate, boolean ordinaryHandoff) {
        return task -> {
            if (ordinaryHandoff && ledger.submissionsSealed()) delegate.execute(task);
            else delegate.execute(ledger.retainedContinuation(task));
        };
    }
}
