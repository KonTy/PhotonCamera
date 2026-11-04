package com.particlesdevs.photoncamera.ui.camera;

import android.graphics.drawable.Drawable;
import android.os.Vibrator;
import android.view.View;
import com.particlesdevs.photoncamera.circularbarlib.R;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.circularbarlib.control.models.*;
import com.particlesdevs.photoncamera.circularbarlib.ui.views.knobview.KnobItemInfo;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import java.lang.reflect.Field;
import java.util.List;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ManualParameterResetTest {
    private static final int[] IDS = {R.id.focus_option_tv, R.id.exposure_option_tv,
            R.id.iso_option_tv, R.id.ev_option_tv, R.id.wb_option_tv};
    private static final String[] FIELDS = {"mfModel", "expoTimeModel", "isoModel", "evModel", "wbModel"};
    private static final double[] VALUES = {2, 30_000_000, 800, 2, 4800};
    private static final double[] AUTO = {-1, 0, 0, 0, 0};

    private static void field(Class<?> owner, Object target, String name, Object value) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static double[] values(ManualParamModel params) {
        return new double[]{params.getCurrentFocusValue(), params.getCurrentExposureValue(),
                params.getCurrentISOValue(), params.getCurrentEvValue(), params.getCurrentWbValue()};
    }

    private static void manualValues(ManualParamModel params) {
        params.setCurrentFocusValue(VALUES[0]);
        params.setCurrentExposureValue(VALUES[1]);
        params.setCurrentISOValue(VALUES[2]);
        params.setCurrentEvValue(VALUES[3]);
        params.setCurrentWbValue(VALUES[4]);
    }

    private static ManualModel<?> model(int index, ManualParamModel params) throws Exception {
        ManualModel<?> model = switch (index) {
            case 0 -> mock(FocusModel.class, CALLS_REAL_METHODS);
            case 1 -> mock(ShutterModel.class, CALLS_REAL_METHODS);
            case 2 -> mock(IsoModel.class, CALLS_REAL_METHODS);
            case 3 -> mock(EvModel.class, CALLS_REAL_METHODS);
            case 4 -> mock(WbModel.class, CALLS_REAL_METHODS);
            default -> throw new IllegalArgumentException("Unknown fixture parameter");
        };
        var auto = new KnobItemInfo(mock(Drawable.class), "A", 0, AUTO[index]);
        field(ManualModel.class, model, "manualParamModel", params);
        field(ManualModel.class, model, "autoModel", auto);
        field(ManualModel.class, model, "vibrator", mock(Vibrator.class));
        field(ManualModel.class, model, "knobInfoList",
                List.of(auto, new KnobItemInfo(mock(Drawable.class), "manual", 1, VALUES[index])));
        if (model instanceof EvModel ev) ev.setEvStep(1);
        return model;
    }

    private static View.OnLongClickListener existingHandler(ManualModeConsoleImpl console, int id,
                                                           ManualModel<?> model) throws Exception {
        View label = mock(View.class);
        when(label.getId()).thenReturn(id);
        var method = ManualModeConsoleImpl.class.getDeclaredMethod("setListeners", View.class, ManualModel.class);
        method.setAccessible(true);
        method.invoke(console, label, model);
        var capture = ArgumentCaptor.forClass(View.OnLongClickListener.class);
        verify(label).setOnLongClickListener(capture.capture());
        return capture.getValue();
    }

    @Test public void eachActualModelsExistingResetChangesOnlyItsOwnParameter() throws Exception {
        for (int index = 0; index < IDS.length; index++) {
            var console = (ManualModeConsoleImpl) ManualModeConsoleImpl.newInstance();
            var params = console.getManualParamModel();
            manualValues(params);
            var model = model(index, params);
            field(ManualModeConsoleImpl.class, console, FIELDS[index], model);
            assertTrue(console.supportsAutoReset(IDS[index]));
            var reset = existingHandler(console, IDS[index], model);
            assertTrue(reset.onLongClick(mock(View.class)));
            double[] expected = VALUES.clone();
            expected[index] = AUTO[index];
            assertArrayEquals(expected, values(params), 0);
            assertEquals(AUTO[index], model.getCurrentInfo().value, 0);
            verify(model).resetModel();
            assertTrue(console.getKnobModel().isKnobResetCalled());
        }
    }

    @Test public void rememberedInnerRulerResetKeepsPrimaryValueAndRebindsItsOwnWheel() throws Exception {
        var console = (ManualModeConsoleImpl) ManualModeConsoleImpl.newInstance();
        var params = console.getManualParamModel();
        manualValues(params);
        var iso = model(2, params);
        var exposure = model(1, params);
        var resetIso = existingHandler(console, IDS[2], iso);
        existingHandler(console, IDS[1], exposure);
        assertTrue(resetIso.onLongClick(mock(View.class)));
        assertEquals(0, params.getCurrentISOValue(), 0);
        assertEquals(VALUES[1], params.getCurrentExposureValue(), 0);
        assertSame(exposure, console.getKnobModel().getManualModel());
        assertSame(iso, console.getKnobModel().getSecondaryManualModel());
        verify(exposure, never()).resetModel();
    }

    @Test public void fixedOrUninitializedControlsDoNotAdvertiseAutoReset() throws Exception {
        var console = (ManualModeConsoleImpl) ManualModeConsoleImpl.newInstance();
        for (int id : IDS) assertFalse(console.supportsAutoReset(id));
        var focus = model(0, console.getManualParamModel());
        field(ManualModel.class, focus, "knobInfoList", List.of(focus.getKnobInfoList().get(0)));
        field(ManualModeConsoleImpl.class, console, "mfModel", focus);
        assertFalse(console.supportsAutoReset(IDS[0]));
        assertThrows(IllegalArgumentException.class, () -> console.supportsAutoReset(-999));
    }
}
