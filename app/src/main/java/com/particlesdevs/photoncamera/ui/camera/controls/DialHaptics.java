package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/** Dial notch tick: primitive tick, else predefined TICK, else a short one-shot (view haptics fail on some HALs). */
final class DialHaptics {
    enum Kind { PRIMITIVE_TICK, PRIMITIVE_LOW_TICK, EFFECT_TICK, ONE_SHOT }

    private final Vibrator vibrator;
    private final VibrationEffect effect;
    private final Kind kind;

    DialHaptics(Context c) {
        Vibrator v = null;
        if (Build.VERSION.SDK_INT >= 31) {
            VibratorManager m = (VibratorManager) c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            if (m != null) v = m.getDefaultVibrator();
        } else {
            v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        }
        vibrator = v;
        boolean ok = v != null && v.hasVibrator();
        boolean tick = false, low = false, eff = false;
        if (ok && Build.VERSION.SDK_INT >= 30) {
            tick = v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK);
            low = v.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK);
        }
        if (ok && Build.VERSION.SDK_INT >= 29) {
            eff = v.areEffectsSupported(VibrationEffect.EFFECT_TICK)[0] == Vibrator.VIBRATION_EFFECT_SUPPORT_YES;
        }
        kind = choose(tick, low, eff);
        VibrationEffect e = null;
        if (ok) {
            switch (kind) {
                case PRIMITIVE_TICK:
                    e = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK).compose();
                    break;
                case PRIMITIVE_LOW_TICK:
                    e = VibrationEffect.startComposition().addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK).compose();
                    break;
                case EFFECT_TICK:
                    e = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK);
                    break;
                default:
                    e = VibrationEffect.createOneShot(8, VibrationEffect.DEFAULT_AMPLITUDE);
            }
        }
        effect = e;
    }

    static Kind choose(boolean primitiveTick, boolean primitiveLowTick, boolean effectTick) {
        if (primitiveTick) return Kind.PRIMITIVE_TICK;
        if (primitiveLowTick) return Kind.PRIMITIVE_LOW_TICK;
        if (effectTick) return Kind.EFFECT_TICK;
        return Kind.ONE_SHOT;
    }

    void tick() {
        if (vibrator == null || effect == null) return;
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
        } else {
            vibrator.vibrate(effect);
        }
    }
}
