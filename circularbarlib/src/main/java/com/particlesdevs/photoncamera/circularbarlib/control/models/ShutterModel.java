package com.particlesdevs.photoncamera.circularbarlib.control.models;

import android.content.Context;
import android.graphics.drawable.StateListDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Vibrator;
import android.util.Log;
import android.util.Range;

import com.particlesdevs.photoncamera.circularbarlib.R;
import com.particlesdevs.photoncamera.circularbarlib.camera.ExposureIndex;
import com.particlesdevs.photoncamera.circularbarlib.camera.IsoExpoSelector;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.circularbarlib.control.ShutterStops;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.KnobInfo;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.KnobItemInfo;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.KnobView;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.ShadowTextDrawable;

import java.util.ArrayList;

/**
 * Created by killerink, vibhorSrv, eszdman
 */
public class ShutterModel extends ManualModel<Long> {

    public ShutterModel(Context context, CameraCharacteristics cameraCharacteristics, Range<Long> range,
                        ManualParamModel manualParamModel, ValueChangedEvent valueChangedEvent, Vibrator v) {
        super(context, cameraCharacteristics, range, manualParamModel, valueChangedEvent,v);
    }

    @Override
    protected void fillKnobInfoList() {

        long exposureTimeValue;
        Range<Long> range = super.range;
        if (range == null || (range.getLower() == 0 && range.getUpper() == 0)) {
            return;
        }

        KnobItemInfo auto = getNewAutoItem(ManualParamModel.EXPOSURE_AUTO, null);
        getKnobInfoList().add(auto);
        currentInfo = auto;

        int fps = ShutterStops.videoFps();
        long minexp = Math.max(range.getLower(), 1000L);
        java.util.List<Long> stops = ShutterStops.stops(minexp, range.getUpper(), fps);
        int indicatorCount = 0;
        for (int tick = 0; tick < stops.size(); tick++) {
            long ns = stops.get(tick);
            boolean is180 = ShutterStops.is180(ns, fps);
            String text = ShutterStops.format(ns);
            String label = ShutterStops.label(ns, fps);
            ShadowTextDrawable drawable = new ShadowTextDrawable();
            drawable.setTextAppearance(context, R.style.ManualModeKnobText);
            ShadowTextDrawable drawableSelected = new ShadowTextDrawable();
            drawableSelected.setTextAppearance(context, R.style.ManualModeKnobTextSelected);
            if (is180 || tick % 4 == 0) {
                String shown = is180 ? text + "\u25c6" : text;
                drawable.setText(shown);
                drawableSelected.setText(shown);
                indicatorCount++;
            }
            StateListDrawable stateDrawable = new StateListDrawable();
            stateDrawable.addState(new int[]{-android.R.attr.state_selected}, drawable);
            stateDrawable.addState(new int[]{android.R.attr.state_selected}, drawableSelected);
            getKnobInfoList().add(new KnobItemInfo(stateDrawable, label, tick + 1, (double) ns));
        }
        final java.util.List<Long> candidates = stops;
        int angle = findPreferredKnobViewAngle(indicatorCount);
        int angleMax = context.getResources().getInteger(R.integer.manual_exposure_knob_view_angle_half);
        if (angle > angleMax) {
            angle = angleMax;
        }
        knobInfo = new KnobInfo(0, angle, 0, candidates.size(), context.getResources().getInteger(R.integer.manual_exposure_knob_view_auto_angle));
    }

    @Override
    public void onRotationStateChanged(KnobView knobView, KnobView.RotationState rotationState) {

    }

    public static volatile android.view.View hapticView;

    @Override
    public void onSelectedKnobItemChanged(KnobItemInfo knobItemInfo) {
        currentInfo = knobItemInfo;
        int fps = ShutterStops.videoFps();
        if (manualParamModel.dialHapticsEnabled() && fps > 0 && knobItemInfo.value > 0 && ShutterStops.is180((long) knobItemInfo.value, fps)) {
            android.view.View v = hapticView;
            if (v != null) v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        }
        manualParamModel.setCurrentExposureValue(knobItemInfo.value);
    }

    /** Applies a free (off-stop) exposure exactly as entered, clamped to sensor range and frame duration. */
    public void markActive() { active = this; }

    public void retire() {
        if (active == this) {
            active = null;
            hapticView = null;
        }
    }

    public long applyExact(long ns) {
        int fps = ShutterStops.videoFps();
        long v = ShutterStops.clamp(ns, Math.max(range.getLower(), 1000L), range.getUpper(), fps);
        manualParamModel.setCurrentExposureValue((double) v);
        requestedNs = v;
        fireValueChangedEvent(ShutterStops.label(v, fps));
        return v;
    }

    private static volatile ShutterModel active;
    private volatile long requestedNs;
    private volatile long lastReportMs;
    private volatile String lastShown = "";

    /** Shows the exposure the sensor really used when the HAL rounds the requested manual value. */
    public static void reportActual(Long actualNs) {
        ShutterModel m = active;
        if (m == null || actualNs == null || actualNs <= 0) return;
        double cur = m.manualParamModel.getCurrentExposureValue();
        if (cur <= 0) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - m.lastReportMs < 300) return;
        m.lastReportMs = now;
        long req = (long) cur;
        if (Math.abs(actualNs - req) * 50 < req) return;
        String text = ShutterStops.label(actualNs, ShutterStops.videoFps());
        if (text.equals(m.lastShown)) return;
        android.view.View host = hapticView;
        if (host == null) return;
        host.post(() -> {
            if (active != m || host != hapticView || !host.isAttachedToWindow()
                    || (long) m.manualParamModel.getCurrentExposureValue() != req) return;
            m.lastShown = text;
            m.fireValueChangedEvent(text);
        });
    }

    private int findPreferredIntervalCount(int totalCount) {
        int result = 12;
        int minRemainder = Integer.MAX_VALUE;
        int i = 9;
        while (i >= 5 && (((float) (totalCount - 1)) / ((float) i)) + 1.0f <= 7.0f) {
            int remainder = ((totalCount % i) + (i - 1)) % i;
            if (minRemainder > remainder) {
                minRemainder = remainder;
                result = i;
            }
            i--;
        }
        return result;
    }

    private int findPreferredKnobViewAngle(int indicatorCount) {
        return (indicatorCount - 1) * 30;
    }
}
