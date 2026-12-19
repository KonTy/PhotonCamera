package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * Admissible dynamic crop and row-aware warp. Corners of the stabilized crop
 * are checked against the physical source for the top and bottom of rolling
 * shutter readout before this object can be constructed.
 */
public final class SuperSteadyFrameTransform {
    public enum EvidenceKind {
        SESSION_ANCHOR,
        GYRO_ROTATION_OPTICAL_FLOW
    }

    public static final class Evidence {
        public final EvidenceKind kind;
        public final double gyroWeight;
        public final double opticalFlowWeight;
        public final double opticalFlowConfidence;
        public final double opticalFlowInlierRatio;

        public Evidence(
                EvidenceKind kind,
                double gyroWeight,
                double opticalFlowWeight,
                double opticalFlowConfidence,
                double opticalFlowInlierRatio) {
            this.kind = Objects.requireNonNull(kind, "kind");
            this.gyroWeight = gyroWeight;
            this.opticalFlowWeight = opticalFlowWeight;
            this.opticalFlowConfidence = opticalFlowConfidence;
            this.opticalFlowInlierRatio = opticalFlowInlierRatio;
        }

        public static Evidence anchor() {
            return new Evidence(EvidenceKind.SESSION_ANCHOR, 1.0, 0.0, 0.0, 0.0);
        }
    }

    public static final class Crop {
        public final int left;
        public final int top;
        public final int width;
        public final int height;
        public final double widthCropFraction;
        public final double heightCropFraction;

        private Crop(
                int left,
                int top,
                int width,
                int height,
                double widthCropFraction,
                double heightCropFraction) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
            this.widthCropFraction = widthCropFraction;
            this.heightCropFraction = heightCropFraction;
        }

        public int right() {
            return left + width;
        }

        public int bottom() {
            return top + height;
        }

        @Override
        public String toString() {
            return "[" + left + "," + top + "," + width + "x" + height + "]";
        }
    }

    private final long sourceSequenceNumber;
    private final String sourceTimestampDomain;
    private final SuperSteadyMotion.TimestampOrigin sourceTimestampOrigin;
    private final long sourceTimestampNs;
    private final long sourceReadoutDurationNs;
    private final long outputTimestampNs;
    private final long presentationDurationNs;
    private final SuperSteadyCapability.Size sourceSize;
    private final SuperSteadyCapability.Size outputSize;
    private final Crop crop;
    private final double centerTranslationX;
    private final double centerTranslationY;
    private final double horizonCorrectionRad;
    private final double rollCorrectionRad;
    private final double topTranslationX;
    private final double topTranslationY;
    private final double bottomTranslationX;
    private final double bottomTranslationY;
    private final double minimumCornerMarginPixels;
    private final Evidence evidence;

    private SuperSteadyFrameTransform(
            long sourceSequenceNumber,
            String sourceTimestampDomain,
            SuperSteadyMotion.TimestampOrigin sourceTimestampOrigin,
            long sourceTimestampNs,
            long sourceReadoutDurationNs,
            long outputTimestampNs,
            long presentationDurationNs,
            SuperSteadyCapability.Size sourceSize,
            SuperSteadyCapability.Size outputSize,
            Crop crop,
            double centerTranslationX,
            double centerTranslationY,
            double horizonCorrectionRad,
            double rollCorrectionRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY,
            double minimumCornerMarginPixels,
            Evidence evidence) {
        this.sourceSequenceNumber = sourceSequenceNumber;
        this.sourceTimestampDomain = sourceTimestampDomain;
        this.sourceTimestampOrigin = sourceTimestampOrigin;
        this.sourceTimestampNs = sourceTimestampNs;
        this.sourceReadoutDurationNs = sourceReadoutDurationNs;
        this.outputTimestampNs = outputTimestampNs;
        this.presentationDurationNs = presentationDurationNs;
        this.sourceSize = sourceSize;
        this.outputSize = outputSize;
        this.crop = crop;
        this.centerTranslationX = centerTranslationX;
        this.centerTranslationY = centerTranslationY;
        this.horizonCorrectionRad = horizonCorrectionRad;
        this.rollCorrectionRad = rollCorrectionRad;
        this.topTranslationX = topTranslationX;
        this.topTranslationY = topTranslationY;
        this.bottomTranslationX = bottomTranslationX;
        this.bottomTranslationY = bottomTranslationY;
        this.minimumCornerMarginPixels = minimumCornerMarginPixels;
        this.evidence = evidence;
    }

    public static SuperSteadyFrameTransform create(
            long sourceSequenceNumber,
            String sourceTimestampDomain,
            SuperSteadyMotion.TimestampOrigin sourceTimestampOrigin,
            long sourceTimestampNs,
            long sourceReadoutDurationNs,
            long outputTimestampNs,
            long presentationDurationNs,
            SuperSteadyCapability.Size sourceSize,
            SuperSteadyCapability.Size outputSize,
            double centerTranslationX,
            double centerTranslationY,
            double horizonCorrectionRad,
            double rollCorrectionRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY,
            Evidence evidence,
            SuperSteadyGuardrails guardrails) {
        Objects.requireNonNull(sourceSize, "sourceSize");
        Objects.requireNonNull(outputSize, "outputSize");
        Objects.requireNonNull(evidence, "evidence");
        Objects.requireNonNull(guardrails, "guardrails");
        if (sourceSequenceNumber < 0 || sourceTimestampNs < 0
                || sourceReadoutDurationNs < 0) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "source frame sequence and sensor timestamps must be non-negative");
        }
        if (sourceTimestampDomain == null || sourceTimestampDomain.trim().isEmpty()
                || sourceTimestampOrigin
                != SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "source frame timestamp domain/origin is not the exact FIRST_ROW_START contract");
        }
        requireFinite(centerTranslationX, "centerTranslationX");
        requireFinite(centerTranslationY, "centerTranslationY");
        requireFinite(horizonCorrectionRad, "horizonCorrectionRad");
        requireFinite(rollCorrectionRad, "rollCorrectionRad");
        requireFinite(topTranslationX, "topTranslationX");
        requireFinite(topTranslationY, "topTranslationY");
        requireFinite(bottomTranslationX, "bottomTranslationX");
        requireFinite(bottomTranslationY, "bottomTranslationY");
        if (outputTimestampNs < 0 || presentationDurationNs <= 0) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "output timestamps and presentation duration must preserve monotonic 1x playback");
        }
        if (Math.abs(horizonCorrectionRad)
                > guardrails.maximumHorizonCorrectionRad()
                || Math.abs(rollCorrectionRad)
                > guardrails.maximumCorrectionAngleRad()) {
            throw guardrail("rotation correction exceeds guardrail");
        }

        Attempt attempt = findAdmissibleCrop(
                sourceSize,
                outputSize,
                centerTranslationX,
                centerTranslationY,
                horizonCorrectionRad + rollCorrectionRad,
                topTranslationX,
                topTranslationY,
                bottomTranslationX,
                bottomTranslationY,
                guardrails);
        if (attempt == null) {
            throw guardrail("transform cannot fit inside physical source without borders");
        }
        return new SuperSteadyFrameTransform(
                sourceSequenceNumber,
                sourceTimestampDomain,
                sourceTimestampOrigin,
                sourceTimestampNs,
                sourceReadoutDurationNs,
                outputTimestampNs,
                presentationDurationNs,
                sourceSize,
                outputSize,
                attempt.crop,
                centerTranslationX,
                centerTranslationY,
                horizonCorrectionRad,
                rollCorrectionRad,
                topTranslationX,
                topTranslationY,
                bottomTranslationX,
                bottomTranslationY,
                attempt.minimumCornerMargin,
                evidence);
    }

    /**
     * Pure admissibility predicate for capability and guardrail probes.
     * It tests the same physical-source corners used by {@link #create}.
     */
    public static boolean admits(
            SuperSteadyCapability.Size sourceSize,
            SuperSteadyCapability.Size outputSize,
            double centerTranslationX,
            double centerTranslationY,
            double horizonCorrectionRad,
            double rollCorrectionRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY,
            SuperSteadyGuardrails guardrails) {
        if (guardrails != null
                && (Math.abs(horizonCorrectionRad)
                > guardrails.maximumHorizonCorrectionRad()
                || Math.abs(rollCorrectionRad)
                > guardrails.maximumCorrectionAngleRad())) {
            return false;
        }
        return findAdmissibleCrop(
                sourceSize,
                outputSize,
                centerTranslationX,
                centerTranslationY,
                horizonCorrectionRad + rollCorrectionRad,
                topTranslationX,
                topTranslationY,
                bottomTranslationX,
                bottomTranslationY,
                guardrails) != null;
    }

    public boolean isAdmissible() {
        return minimumCornerMarginPixels >= 0.0
                && crop.left >= 0
                && crop.top >= 0
                && crop.right() <= sourceSize.width
                && crop.bottom() <= sourceSize.height
                && crop.width >= outputSize.width
                && crop.height >= outputSize.height;
    }

    public long sourceTimestampNs() {
        return sourceTimestampNs;
    }

    public long sourceSequenceNumber() {
        return sourceSequenceNumber;
    }

    public String sourceTimestampDomain() {
        return sourceTimestampDomain;
    }

    public SuperSteadyMotion.TimestampOrigin sourceTimestampOrigin() {
        return sourceTimestampOrigin;
    }

    public long sourceReadoutDurationNs() {
        return sourceReadoutDurationNs;
    }

    public long outputTimestampNs() {
        return outputTimestampNs;
    }

    public long presentationDurationNs() {
        return presentationDurationNs;
    }

    public SuperSteadyCapability.Size sourceSize() {
        return sourceSize;
    }

    public SuperSteadyCapability.Size outputSize() {
        return outputSize;
    }

    public Crop crop() {
        return crop;
    }

    public double centerTranslationX() {
        return centerTranslationX;
    }

    public double centerTranslationY() {
        return centerTranslationY;
    }

    public double horizonCorrectionRad() {
        return horizonCorrectionRad;
    }

    public double rollCorrectionRad() {
        return rollCorrectionRad;
    }

    public double topTranslationX() {
        return topTranslationX;
    }

    public double topTranslationY() {
        return topTranslationY;
    }

    public double bottomTranslationX() {
        return bottomTranslationX;
    }

    public double bottomTranslationY() {
        return bottomTranslationY;
    }

    public double minimumCornerMarginPixels() {
        return minimumCornerMarginPixels;
    }

    public Evidence evidence() {
        return evidence;
    }

    public double sourceToOutputScaleX() {
        return (double) outputSize.width / crop.width;
    }

    public double sourceToOutputScaleY() {
        return (double) outputSize.height / crop.height;
    }

    private static Attempt findAdmissibleCrop(
            SuperSteadyCapability.Size sourceSize,
            SuperSteadyCapability.Size outputSize,
            double centerTranslationX,
            double centerTranslationY,
            double rotationRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY,
            SuperSteadyGuardrails guardrails) {
        if (sourceSize == null
                || outputSize == null
                || guardrails == null
                || !sourceSize.contains(outputSize)
                || Math.abs(rotationRad)
                > guardrails.maximumCorrectionAngleRad()
                + guardrails.maximumHorizonCorrectionRad()) {
            return null;
        }
        for (double fraction = guardrails.nominalCropFraction();
             fraction <= guardrails.maximumCropFraction() + 1e-9;
             fraction += 0.0025) {
            Attempt attempt = attemptAtFraction(
                    sourceSize,
                    outputSize,
                    fraction,
                    centerTranslationX,
                    centerTranslationY,
                    rotationRad,
                    topTranslationX,
                    topTranslationY,
                    bottomTranslationX,
                    bottomTranslationY);
            if (attempt != null) return attempt;
        }
        if (guardrails.nominalCropFraction()
                == guardrails.maximumCropFraction()) {
            return null;
        }
        return attemptAtFraction(
                sourceSize,
                outputSize,
                guardrails.maximumCropFraction(),
                centerTranslationX,
                centerTranslationY,
                rotationRad,
                topTranslationX,
                topTranslationY,
                bottomTranslationX,
                bottomTranslationY);
    }

    private static Attempt attemptAtFraction(
            SuperSteadyCapability.Size sourceSize,
            SuperSteadyCapability.Size outputSize,
            double fraction,
            double centerTranslationX,
            double centerTranslationY,
            double rotationRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY) {
        int maxWidth = evenDown((int) Math.floor(
                sourceSize.width * (1.0 - fraction)));
        int maxHeight = evenDown((int) Math.floor(
                sourceSize.height * (1.0 - fraction)));
        double aspect = outputSize.aspectRatio();
        int cropWidth = maxWidth;
        int cropHeight = evenDown((int) Math.floor(cropWidth / aspect));
        if (cropHeight > maxHeight) {
            cropHeight = maxHeight;
            cropWidth = evenDown((int) Math.floor(cropHeight * aspect));
        }
        cropWidth = Math.min(cropWidth, evenDown(sourceSize.width));
        cropHeight = Math.min(cropHeight, evenDown(sourceSize.height));
        if (cropWidth < outputSize.width || cropHeight < outputSize.height) return null;
        int left = evenDown((sourceSize.width - cropWidth) / 2);
        int top = evenDown((sourceSize.height - cropHeight) / 2);
        Crop crop = new Crop(
                left,
                top,
                cropWidth,
                cropHeight,
                (double) (sourceSize.width - cropWidth) / sourceSize.width,
                (double) (sourceSize.height - cropHeight) / sourceSize.height);
        double margin = minimumCornerMargin(
                sourceSize,
                crop,
                centerTranslationX,
                centerTranslationY,
                rotationRad,
                topTranslationX,
                topTranslationY,
                bottomTranslationX,
                bottomTranslationY);
        return margin >= 0.0 ? new Attempt(crop, margin) : null;
    }

    private static double minimumCornerMargin(
            SuperSteadyCapability.Size sourceSize,
            Crop crop,
            double centerTranslationX,
            double centerTranslationY,
            double rotationRad,
            double topTranslationX,
            double topTranslationY,
            double bottomTranslationX,
            double bottomTranslationY) {
        double cos = Math.cos(rotationRad);
        double sin = Math.sin(rotationRad);
        double centerX = crop.left + crop.width * 0.5;
        double centerY = crop.top + crop.height * 0.5;
        double halfWidth = crop.width * 0.5;
        double halfHeight = crop.height * 0.5;
        double minimum = Double.POSITIVE_INFINITY;
        double[][] corners = {
                {-halfWidth, -halfHeight},
                {halfWidth, -halfHeight},
                {-halfWidth, halfHeight},
                {halfWidth, halfHeight}
        };
        for (double[] corner : corners) {
            boolean topEdge = corner[1] < 0.0;
            double tx = centerTranslationX
                    + (topEdge ? topTranslationX : bottomTranslationX);
            double ty = centerTranslationY
                    + (topEdge ? topTranslationY : bottomTranslationY);
            double x = centerX + cos * corner[0] - sin * corner[1] + tx;
            double y = centerY + sin * corner[0] + cos * corner[1] + ty;
            double margin = Math.min(
                    Math.min(x, sourceSize.width - 1.0 - x),
                    Math.min(y, sourceSize.height - 1.0 - y));
            minimum = Math.min(minimum, margin);
        }
        return minimum;
    }

    private static int evenDown(int value) {
        return value & ~1;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
    }

    private static SuperSteadyException guardrail(String detail) {
        return new SuperSteadyException(
                SuperSteadyException.Code.GUARDRAIL,
                "Super Steady transform rejected: " + detail);
    }

    private static final class Attempt {
        final Crop crop;
        final double minimumCornerMargin;

        Attempt(Crop crop, double minimumCornerMargin) {
            this.crop = crop;
            this.minimumCornerMargin = minimumCornerMargin;
        }
    }
}
