package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import android.util.Rational;
import android.widget.TextView;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "mdpi")
public class ManualConsoleLifecycleTest {
    private static final int TRANSITIONS = 160;
    private final List<ActivityController<Activity>> activities = new ArrayList<>();
    private ShadowSensorManager sensors;
    private ManualModeConsoleImpl console;
    private CameraCharacteristics characteristics;
    private Activity activity;

    @Before public void createRealConsoleAndOrientationSensor() {
        SensorManager manager = (SensorManager) RuntimeEnvironment.getApplication()
                .getSystemService(Context.SENSOR_SERVICE);
        sensors = shadowOf(manager);
        sensors.addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER));
        assertEquals(0, sensors.getListeners().size());
        activity = newActivity();
        console = (ManualModeConsoleImpl) ManualModeConsoleImpl.newInstance();
        characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(2f);
        when(characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)).thenReturn(new Rational(1, 3));
        when(characteristics.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)).thenReturn(new Range<>(-3, 3));
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)).thenReturn(new Range<>(100, 800));
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE))
                .thenReturn(new Range<>(1_000_000L, 100_000_000L));
    }

    private Activity newActivity() {
        ActivityController<Activity> lifecycle = Robolectric.buildActivity(Activity.class).setup();
        activities.add(lifecycle);
        Activity result = lifecycle.get();
        result.setTheme(R.style.Theme_Photon_BaseApp);
        result.setContentView(com.particlesdevs.photoncamera.circularbarlib.R.layout.manual_palette);
        return result;
    }

    @After public void releaseConsoleAndActivities() {
        if (console != null) console.onDestroy();
        for (ActivityController<Activity> lifecycle : activities) {
            lifecycle.pause().stop().destroy();
        }
        if (sensors != null) assertRegistrations(0);
    }

    private void assertRegistrations(int expected) {
        assertEquals("live framework SensorEventListener registrations", expected, sensors.getListeners().size());
    }

    @Test public void characteristicsReinitializationBeyond128RetiresEachPreviousListener() {
        console.init(activity, characteristics);
        console.onResume();
        assertRegistrations(1);
        for (int i = 0; i < TRANSITIONS; i++) {
            SensorEventListener previous = sensors.getListeners().get(0);
            console.init(activity, characteristics);
            console.onResume();
            assertRegistrations(1);
            assertFalse(sensors.hasListener(previous));
            console.onResume();
            assertRegistrations(1);
            assertEquals(1, console.getKnobModel().countObservers());
            assertEquals(1, console.getManualModeModel().countObservers());
        }
        console.onPause();
        assertRegistrations(0);
        console.onResume();
        assertRegistrations(1);
        console.onDestroy();
        assertRegistrations(0);
    }

    @Test public void pausedReinitializationBeyond128DoesNotEnableReplacementListeners() {
        console.init(activity, characteristics);
        console.onResume();
        assertRegistrations(1);
        console.onPause();
        for (int i = 0; i < TRANSITIONS; i++) {
            console.init(activity, characteristics);
            assertRegistrations(0);
        }
        console.onResume();
        assertRegistrations(1);
        console.onPause();
        console.onPause();
        assertRegistrations(0);
        assertEquals(0, console.getKnobModel().countObservers());
        assertEquals(0, console.getManualModeModel().countObservers());
    }

    @Test public void repeatedNormalResumePauseIsIdempotentAndDoesNotResetManualValues() {
        console.onResume();
        assertRegistrations(0);
        console.init(activity, characteristics);
        assertRegistrations(1);
        console.getManualParamModel().setCurrentISOValue(400);
        for (int i = 0; i < TRANSITIONS; i++) {
            console.onResume();
            console.onResume();
            assertRegistrations(1);
            assertEquals(1, console.getKnobModel().countObservers());
            assertEquals(1, console.getManualModeModel().countObservers());
            console.onPause();
            console.onPause();
            assertRegistrations(0);
            assertEquals(0, console.getKnobModel().countObservers());
            assertEquals(0, console.getManualModeModel().countObservers());
            assertEquals(400, console.getManualParamModel().getCurrentISOValue(), 0);
        }
    }

    @Test public void destroyWithoutPauseReleasesListenerAndObserversThenAllowsNormalRecovery() {
        AtomicInteger parameterChanges = new AtomicInteger();
        console.addParamObserver((model, value) -> parameterChanges.incrementAndGet());
        console.init(activity, characteristics);
        console.onResume();
        console.getManualParamModel().setCurrentISOValue(400);
        int changesBeforeDestroy = parameterChanges.get();
        assertRegistrations(1);
        console.onDestroy();
        console.onDestroy();
        assertRegistrations(0);
        assertEquals(0, console.getKnobModel().countObservers());
        assertEquals(0, console.getManualModeModel().countObservers());
        assertEquals(0, console.getManualParamModel().countObservers());
        assertNull(ReflectionHelpers.getField(console, "viewObserver"));
        assertEquals(changesBeforeDestroy, parameterChanges.get());
        assertEquals(400, console.getManualParamModel().getCurrentISOValue(), 0);
        console.init(activity, characteristics);
        assertRegistrations(0);
        console.onResume();
        assertRegistrations(1);
        console.onPause();
        assertRegistrations(0);
    }

    @Test public void replacementActivityOwnsOnlyCurrentObserverAndPreservesExistingWbPolicy() {
        console.setPreserveManualWb(true);
        console.init(activity, characteristics);
        console.onResume();
        console.setManualWbValue(4800);
        TextView oldLabel = activity.findViewById(R.id.wb_option_tv);
        String oldText = oldLabel.getText().toString();
        SensorEventListener previous = sensors.getListeners().get(0);
        Activity replacement = newActivity();
        console.init(replacement, characteristics);
        assertRegistrations(1);
        assertFalse(sensors.hasListener(previous));
        assertEquals(4800, console.getManualParamModel().getCurrentWbValue(), 0);
        assertEquals(oldText, ((TextView) replacement.findViewById(R.id.wb_option_tv)).getText().toString());
        console.setManualWbValue(5000);
        assertEquals(oldText, oldLabel.getText().toString());
        assertEquals("5000K", ((TextView) replacement.findViewById(R.id.wb_option_tv)).getText().toString());
        console.onPause();
        assertRegistrations(0);
        console.setPreserveManualWb(false);
        console.init(replacement, characteristics);
        assertRegistrations(0);
        assertEquals(ManualParamModel.WB_AUTO, console.getManualParamModel().getCurrentWbValue(), 0);
    }

    @Test public void failedReinitializationRetiresOldListenerAndPropagatesBeforeRecovery() {
        console.init(activity, characteristics);
        console.onResume();
        SensorEventListener previous = sensors.getListeners().get(0);
        assertThrows(NullPointerException.class, () -> console.init(activity, null));
        assertRegistrations(0);
        assertFalse(sensors.hasListener(previous));
        console.init(activity, characteristics);
        assertRegistrations(1);
        console.onPause();
        assertRegistrations(0);
    }
}
