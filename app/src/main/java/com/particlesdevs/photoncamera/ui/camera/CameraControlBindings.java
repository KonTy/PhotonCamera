package com.particlesdevs.photoncamera.ui.camera;

import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;

import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlBinding;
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
        if (quick != null) {
            map.put(BindingKey.FORMAT, new Quick(quick, CameraQuickSettings.Field.OUTPUT, null));
            map.put(BindingKey.RESOLUTION, new Quick(quick, CameraQuickSettings.Field.RESOLUTION, null));
            map.put(BindingKey.ASPECT, new Quick(quick, CameraQuickSettings.Field.ASPECT, null));
            map.put(BindingKey.FOCUS_AREA, new Quick(quick, CameraQuickSettings.Field.AF_AREA, null));
            map.put(BindingKey.STABILIZATION, new Quick(quick, CameraQuickSettings.Field.STABILIZATION, null));
            map.put(BindingKey.COLOR_PROFILE, new Quick(quick, CameraQuickSettings.Field.COLOR, openQuick));
        }
        return map;
    }

    private enum Kind { EV, ISO, SHUTTER, WB, FOCUS }

    private static CameraCharacteristics chars() {
        return CaptureController.mCameraCharacteristics;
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
                case SHUTTER: model.setCurrentExposureValue(Math.round(v * 1e9)); break;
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
            return isAuto() && kind != Kind.EV ? "A" : null;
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

    /** Chip backed by a quick-settings field: tap cycles to the next enabled choice. */
    private static final class Quick implements ControlBinding {
        private final CameraQuickSettings quick;
        private final CameraQuickSettings.Field field;
        private final Runnable open;

        Quick(CameraQuickSettings quick, CameraQuickSettings.Field field, Runnable open) {
            this.quick = quick;
            this.field = field;
            this.open = open;
        }

        private CameraQuickSettings.Entry entry() {
            try {
                for (CameraQuickSettings.Entry e : quick.entries()) if (e.field == field) return e;
            } catch (RuntimeException ignored) {
            }
            return null;
        }

        @Override public void apply(float value) {}
        @Override public void setAuto() {}
        @Override public float current() { return 0; }
        @Override public boolean isAuto() { return true; }

        @Override public boolean available() {
            return open != null || entry() != null;
        }

        @Override public String label() {
            CameraQuickSettings.Entry e = entry();
            return e == null ? null : e.label();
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
