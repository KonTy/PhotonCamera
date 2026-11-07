package com.particlesdevs.photoncamera.capture;

import android.view.View;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;

import java.util.Objects;
import java.util.Observer;

final class IntervalManualRecovery implements AutoCloseable {
    private final ManualModeConsoleImpl console;
    private final View view;
    private final String route;
    private final CameraMode mode;
    private final int originToken, originGeneration;
    private volatile boolean invalid;
    private final Observer changed = (model, value) -> invalid = true;
    private boolean uiConsumed, previewApplied;
    private int recoveryToken = -1, recoveryGeneration = -1;

    IntervalManualRecovery(ManualModeConsoleImpl console, View view, String route, CameraMode mode,
                           int token, int generation) {
        this.console = console;
        this.view = view;
        this.route = route;
        this.mode = mode;
        originToken = token;
        originGeneration = generation;
        console.getManualParamModel().addObserver(changed);
        console.getKnobModel().addObserver(changed);
        console.getManualModeModel().addObserver(changed);
    }

    boolean bind(ManualModeConsole current, View currentView, String currentRoute, CameraMode currentMode,
                 int token, int generation) {
        if (!matches(current, currentView, currentRoute, currentMode)
                || token != originToken || generation != originGeneration + 1 || recoveryToken != -1)
            return false;
        recoveryToken = token + 1;
        recoveryGeneration = generation;
        return true;
    }

    boolean current(ManualModeConsole current, View currentView, String currentRoute, CameraMode currentMode,
                    int token, int generation) {
        return matches(current, currentView, currentRoute, currentMode)
                && token == recoveryToken && generation == recoveryGeneration;
    }

    boolean consumeUi() {
        if (uiConsumed) return false;
        uiConsumed = true;
        return true;
    }

    boolean needsPreview() { return !previewApplied; }
    void previewApplied() { previewApplied = true; }
    boolean complete() { return uiConsumed && previewApplied; }

    private boolean matches(ManualModeConsole current, View currentView, String currentRoute, CameraMode currentMode) {
        return !invalid && current == console && currentView == view
                && Objects.equals(route, currentRoute) && mode == currentMode;
    }

    @Override public void close() {
        invalid = true;
        console.getManualParamModel().deleteObserver(changed);
        console.getKnobModel().deleteObserver(changed);
        console.getManualModeModel().deleteObserver(changed);
    }
}
