package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * Fail-closed resource, timing and crop limits for real-time stabilization.
 * A rejected frame is never silently exported as ordinary EIS.
 */
public final class SuperSteadyGuardrails {
    public enum DecisionCode {
        CONTINUE,
        STOP_THERMAL,
        STOP_BATTERY,
        STOP_POWER_SAVER,
        STOP_MEMORY_PRESSURE,
        STOP_TRANSFORM,
        STOP_TIMING
    }

    public static final class Decision {
        private final DecisionCode code;
        private final String detail;

        private Decision(DecisionCode code, String detail) {
            this.code = code;
            this.detail = detail;
        }

        public static Decision continueRunning() {
            return new Decision(DecisionCode.CONTINUE, "within guardrails");
        }

        public static Decision stop(DecisionCode code, String detail) {
            Objects.requireNonNull(code, "code");
            if (code == DecisionCode.CONTINUE) {
                throw new IllegalArgumentException("use continueRunning()");
            }
            return new Decision(code, Objects.requireNonNull(detail, "detail"));
        }

        public boolean mayContinue() {
            return code == DecisionCode.CONTINUE;
        }

        public DecisionCode code() {
            return code;
        }

        public String detail() {
            return detail;
        }

        @Override
        public String toString() {
            return code + ": " + detail;
        }
    }

    /**
     * Values supplied by the canonical camera/thermal/battery surfaces. An
     * unknown thermal state is fail-closed by {@link #evaluate(RuntimeState)}.
     */
    public static final class RuntimeState {
        public static final int THERMAL_UNKNOWN = -1;
        public static final int THERMAL_NONE = 0;
        public static final int THERMAL_LIGHT = 1;
        public static final int THERMAL_MODERATE = 2;
        public static final int THERMAL_SEVERE = 3;
        public static final int THERMAL_CRITICAL = 4;

        public final int thermalLevel;
        public final int batteryPercent;
        public final boolean charging;
        public final boolean powerSaverActive;
        public final int framesInFlight;

        public RuntimeState(
                int thermalLevel,
                int batteryPercent,
                boolean charging,
                boolean powerSaverActive,
                int framesInFlight) {
            if (thermalLevel < THERMAL_UNKNOWN || thermalLevel > THERMAL_CRITICAL) {
                throw new IllegalArgumentException("invalid thermal level");
            }
            if (batteryPercent < 0 || batteryPercent > 100) {
                throw new IllegalArgumentException("batteryPercent must be 0..100");
            }
            if (framesInFlight < 0) {
                throw new IllegalArgumentException("framesInFlight must be non-negative");
            }
            this.thermalLevel = thermalLevel;
            this.batteryPercent = batteryPercent;
            this.charging = charging;
            this.powerSaverActive = powerSaverActive;
            this.framesInFlight = framesInFlight;
        }
    }

    private final double nominalCropFraction;
    private final double maximumCropFraction;
    private final double maximumCorrectionAngleRad;
    private final double maximumHorizonCorrectionRad;
    private final double maximumTimingJitterFraction;
    private final double minimumFlowConfidence;
    private final double minimumFlowInlierRatio;
    private final double maximumFlowWeight;
    private final double intentionalMotionSeconds;
    private final int maximumRetainedGyroSamples;
    private final int maximumRetainedRotationSamples;
    private final long maximumReadoutNs;
    private final int stopBelowBatteryPercent;
    private final int stopAtThermalLevel;
    private final int maximumFramesInFlight;

    public SuperSteadyGuardrails(
            double nominalCropFraction,
            double maximumCropFraction,
            double maximumCorrectionAngleRad,
            double maximumHorizonCorrectionRad,
            double maximumTimingJitterFraction,
            double minimumFlowConfidence,
            double minimumFlowInlierRatio,
            double maximumFlowWeight,
            double intentionalMotionSeconds,
            int maximumRetainedGyroSamples,
            int maximumRetainedRotationSamples,
            long maximumReadoutNs,
            int stopBelowBatteryPercent,
            int stopAtThermalLevel,
            int maximumFramesInFlight) {
        validateUnitFraction(nominalCropFraction, "nominalCropFraction");
        validateUnitFraction(maximumCropFraction, "maximumCropFraction");
        validateUnitFraction(maximumTimingJitterFraction, "maximumTimingJitterFraction");
        validateUnitFraction(minimumFlowConfidence, "minimumFlowConfidence");
        validateUnitFraction(minimumFlowInlierRatio, "minimumFlowInlierRatio");
        validateUnitFraction(maximumFlowWeight, "maximumFlowWeight");
        if (nominalCropFraction <= 0.0
                || maximumCropFraction >= 1.0
                || minimumFlowConfidence <= 0.0
                || minimumFlowInlierRatio <= 0.0
                || maximumFlowWeight <= 0.0
                || maximumCropFraction < nominalCropFraction
                || maximumCorrectionAngleRad <= 0.0
                || maximumHorizonCorrectionRad <= 0.0
                || intentionalMotionSeconds <= 0.0
                || maximumRetainedGyroSamples < 32
                || maximumRetainedRotationSamples < 4
                || maximumReadoutNs < 0
                || stopBelowBatteryPercent < 0
                || stopBelowBatteryPercent > 100
                || stopAtThermalLevel < RuntimeState.THERMAL_NONE
                || stopAtThermalLevel > RuntimeState.THERMAL_CRITICAL
                || maximumFramesInFlight < 1) {
            throw new IllegalArgumentException("invalid Super Steady guardrails");
        }
        this.nominalCropFraction = nominalCropFraction;
        this.maximumCropFraction = maximumCropFraction;
        this.maximumCorrectionAngleRad = maximumCorrectionAngleRad;
        this.maximumHorizonCorrectionRad = maximumHorizonCorrectionRad;
        this.maximumTimingJitterFraction = maximumTimingJitterFraction;
        this.minimumFlowConfidence = minimumFlowConfidence;
        this.minimumFlowInlierRatio = minimumFlowInlierRatio;
        this.maximumFlowWeight = maximumFlowWeight;
        this.intentionalMotionSeconds = intentionalMotionSeconds;
        this.maximumRetainedGyroSamples = maximumRetainedGyroSamples;
        this.maximumRetainedRotationSamples = maximumRetainedRotationSamples;
        this.maximumReadoutNs = maximumReadoutNs;
        this.stopBelowBatteryPercent = stopBelowBatteryPercent;
        this.stopAtThermalLevel = stopAtThermalLevel;
        this.maximumFramesInFlight = maximumFramesInFlight;
    }

    public static SuperSteadyGuardrails runningDefaults() {
        return new SuperSteadyGuardrails(
                0.08,
                0.18,
                Math.toRadians(4.0),
                Math.toRadians(3.0),
                0.20,
                0.55,
                0.45,
                0.55,
                0.75,
                4096,
                512,
                50_000_000L,
                12,
                RuntimeState.THERMAL_SEVERE,
                1);
    }

    public Decision evaluate(RuntimeState state) {
        Objects.requireNonNull(state, "state");
        if (state.thermalLevel == RuntimeState.THERMAL_UNKNOWN) {
            return Decision.stop(
                    DecisionCode.STOP_THERMAL,
                    "thermal state is unknown");
        }
        if (state.thermalLevel >= stopAtThermalLevel) {
            return Decision.stop(
                    DecisionCode.STOP_THERMAL,
                    "thermal level " + state.thermalLevel
                            + " reached configured stop level " + stopAtThermalLevel);
        }
        if (!state.charging && state.batteryPercent < stopBelowBatteryPercent) {
            return Decision.stop(
                    DecisionCode.STOP_BATTERY,
                    "battery " + state.batteryPercent
                            + "% is below configured floor " + stopBelowBatteryPercent + "%");
        }
        if (state.powerSaverActive) {
            return Decision.stop(
                    DecisionCode.STOP_POWER_SAVER,
                    "system power saver does not permit real-time fusion");
        }
        if (state.framesInFlight > maximumFramesInFlight) {
            return Decision.stop(
                    DecisionCode.STOP_MEMORY_PRESSURE,
                    "frames in flight " + state.framesInFlight
                            + " exceeds bounded limit " + maximumFramesInFlight);
        }
        return Decision.continueRunning();
    }

    public double nominalCropFraction() {
        return nominalCropFraction;
    }

    public double maximumCropFraction() {
        return maximumCropFraction;
    }

    public double minimumRequiredOverscanRatio() {
        return 1.0 / (1.0 - nominalCropFraction);
    }

    public double maximumCorrectionAngleRad() {
        return maximumCorrectionAngleRad;
    }

    public double maximumHorizonCorrectionRad() {
        return maximumHorizonCorrectionRad;
    }

    public double maximumTimingJitterFraction() {
        return maximumTimingJitterFraction;
    }

    public double minimumFlowConfidence() {
        return minimumFlowConfidence;
    }

    public double minimumFlowInlierRatio() {
        return minimumFlowInlierRatio;
    }

    public double maximumFlowWeight() {
        return maximumFlowWeight;
    }

    public double intentionalMotionSeconds() {
        return intentionalMotionSeconds;
    }

    public int maximumRetainedGyroSamples() {
        return maximumRetainedGyroSamples;
    }

    public int maximumRetainedRotationSamples() {
        return maximumRetainedRotationSamples;
    }

    public long maximumReadoutNs() {
        return maximumReadoutNs;
    }

    private static void validateUnitFraction(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(name + " must be a finite unit fraction");
        }
    }
}
