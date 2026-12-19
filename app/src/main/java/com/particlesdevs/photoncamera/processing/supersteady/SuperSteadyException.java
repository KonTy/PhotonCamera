package com.particlesdevs.photoncamera.processing.supersteady;

/** Failure that makes a Super Steady result ineligible for export. */
public class SuperSteadyException extends RuntimeException {
    public enum Code {
        UNSUPPORTED_CAPABILITY,
        INVALID_MOTION_EVIDENCE,
        INVALID_TIMING,
        GUARDRAIL,
        OUTPUT_EXISTS,
        OUTPUT_FAILURE
    }

    private final Code code;

    public SuperSteadyException(Code code, String message) {
        super(message);
        this.code = code;
    }

    public SuperSteadyException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
