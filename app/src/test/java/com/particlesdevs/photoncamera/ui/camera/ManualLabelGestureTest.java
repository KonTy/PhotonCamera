package com.particlesdevs.photoncamera.ui.camera;

import android.os.Handler;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import com.particlesdevs.photoncamera.util.Log;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class ManualLabelGestureTest {
    private static final class Fixture implements AutoCloseable {
        final View label = mock(View.class);
        final AtomicBoolean supported = new AtomicBoolean(true);
        final AtomicBoolean doubleTap = new AtomicBoolean();
        final MockedConstruction<Handler> handlers = mockConstruction(Handler.class);
        final MockedStatic<Log> log = mockStatic(Log.class);
        final MockedStatic<MotionEvent> events = mockStatic(MotionEvent.class);
        final MockedConstruction<GestureDetector> detectors;
        final View.OnTouchListener touch;
        GestureDetector.SimpleOnGestureListener listener;

        Fixture() {
            when(label.isEnabled()).thenReturn(true);
            when(label.performLongClick()).thenReturn(true);
            events.when(() -> MotionEvent.obtain(any(MotionEvent.class))).thenAnswer(i -> mock(MotionEvent.class));
            detectors = mockConstruction(GestureDetector.class, (detector, context) -> {
                listener = (GestureDetector.SimpleOnGestureListener) context.arguments().get(1);
                when(detector.onTouchEvent(any())).thenAnswer(i -> {
                    MotionEvent event = i.getArgument(0);
                    if (doubleTap.getAndSet(false)) listener.onDoubleTap(event);
                    return listener.onDoubleTapEvent(event);
                });
            });
            ManualLabelGesture.install(label, supported::get);
            var capture = ArgumentCaptor.forClass(View.OnTouchListener.class);
            verify(label).setOnTouchListener(capture.capture());
            touch = capture.getValue();
        }

        boolean event(int action) {
            MotionEvent event = mock(MotionEvent.class);
            when(event.getActionMasked()).thenReturn(action);
            return touch.onTouch(label, event);
        }

        @Override public void close() {
            detectors.close();
            events.close();
            log.close();
            handlers.close();
        }
    }

    @Test public void firstTapRetainsNativeClickHandlingWithoutResetting() {
        try (var f = new Fixture()) {
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            assertFalse(f.event(MotionEvent.ACTION_UP));
            verify(f.label, never()).performLongClick();
            verify(f.label, never()).setOnClickListener(any());
        }
    }

    @Test public void doubleTapConsumesOnlySecondStreamAndResetsOnceThroughExistingHandler() {
        try (var f = new Fixture()) {
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            assertFalse(f.event(MotionEvent.ACTION_UP));
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            assertTrue(f.event(MotionEvent.ACTION_MOVE));
            assertTrue(f.event(MotionEvent.ACTION_UP));
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            verify(f.label).performLongClick();
            verify(f.label).cancelLongPress();
            verify(f.label).setPressed(false);
        }
    }

    @Test public void longPressRemainsViewsOwnHandlerNotAnotherDetectorReset() {
        try (var f = new Fixture()) {
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            f.listener.onLongPress(mock(MotionEvent.class));
            assertFalse(f.event(MotionEvent.ACTION_UP));
            verify(f.label, never()).performLongClick();
            verify(f.label, never()).setOnLongClickListener(any());
        }
    }

    @Test public void unsupportedFixedControlDoesNotGainAuto() {
        try (var f = new Fixture()) {
            f.supported.set(false);
            f.doubleTap.set(true);
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            assertFalse(f.event(MotionEvent.ACTION_UP));
            verify(f.label, never()).performLongClick();
        }
    }

    @Test public void disabledLabelCancelsRecognitionWithoutReset() {
        try (var f = new Fixture()) {
            when(f.label.isEnabled()).thenReturn(false);
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            verify(f.label, never()).performLongClick();
            verify(f.label).cancelLongPress();
        }
    }

    @Test public void disabledAncestorPreservesRecordingAndModeRestrictions() {
        try (var f = new Fixture()) {
            LinearLayout parent = mock(LinearLayout.class);
            when(f.label.getParent()).thenReturn(parent);
            when(parent.isEnabled()).thenReturn(false);
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            verify(f.label, never()).performLongClick();
        }
    }

    @Test public void cancellationClearsSecondStreamConsumption() {
        try (var f = new Fixture()) {
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            assertTrue(f.event(MotionEvent.ACTION_CANCEL));
            assertFalse(f.event(MotionEvent.ACTION_MOVE));
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            verify(f.label).performLongClick();
        }
    }

    @Test public void missingResetHandlerIsExplicitlyReported() {
        try (var f = new Fixture()) {
            when(f.label.performLongClick()).thenReturn(false);
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            f.log.verify(() -> Log.w("ManualLabelGesture",
                    "Double tap has no existing manual Auto/reset handler"));
        }
    }

    @Test public void supportedStateIsCheckedAtGestureTimeNotInstallationTime() {
        try (var f = new Fixture()) {
            f.supported.set(false);
            f.doubleTap.set(true);
            assertFalse(f.event(MotionEvent.ACTION_DOWN));
            f.event(MotionEvent.ACTION_UP);
            f.supported.set(true);
            f.doubleTap.set(true);
            assertTrue(f.event(MotionEvent.ACTION_DOWN));
            verify(f.label).performLongClick();
        }
    }

    @Test public void productionWiringInstallsOnlyFiveLabelsAfterCurrentModelsInitialize() throws Exception {
        java.nio.file.Path root = java.nio.file.Paths.get("src/main/java");
        if (!java.nio.file.Files.isDirectory(root)) root = java.nio.file.Paths.get("app/src/main/java");
        String fragment = new String(java.nio.file.Files.readAllBytes(root.resolve(
                "com/particlesdevs/photoncamera/ui/camera/CameraFragment.java")),
                java.nio.charset.StandardCharsets.UTF_8);
        java.util.function.Predicate<String> initializesBeforeInstalling = source -> {
            String code = source.replaceAll(
                    "(?s)/\\*.*?\\*/|//[^\\r\\n]*|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'", " ");
            java.util.regex.Matcher callback = java.util.regex.Pattern.compile(
                    "\\bpublic\\s+void\\s+onCharacteristicsUpdated\\s*\\(\\s*CameraCharacteristics\\s+"
                            + "characteristics\\s*\\)\\s*\\{").matcher(code);
            if (!callback.find()) return false;
            int bodyStart = callback.end();
            if (callback.find()) return false;
            int depth = 1;
            int bodyEnd = bodyStart;
            while (bodyEnd < code.length() && depth > 0) {
                char token = code.charAt(bodyEnd++);
                if (token == '{') depth++;
                else if (token == '}') depth--;
            }
            if (depth != 0) return false;
            String body = code.substring(bodyStart, bodyEnd - 1).replaceAll("\\s+", "");
            String init = "manualModeConsole.init(activity,characteristics);";
            String install = "installManualLabelGestures();";
            String flow = "try\\(var\\w+=captureController\\.traceStartupInitialManualUi\\(\\)\\)\\{"
                    + "try\\{(?:[^;]*ShutterStops\\.setVideoFps\\([^;]*\\);)?if\\(!preserveIntervalManual\\)" + java.util.regex.Pattern.quote(init) + "\\}finally\\{"
                    + "captureController\\.traceStartupManualUiEnd\\(\\);\\}\\}"
                    + java.util.regex.Pattern.quote(install)
                    + "captureController\\.setManualModeConsole\\(manualModeConsole\\);"
                    + "manualModeConsole\\.onResume\\(\\);";
            return body.indexOf(init) >= 0 && body.indexOf(init) == body.lastIndexOf(init)
                    && body.indexOf(install) >= 0 && body.indexOf(install) == body.lastIndexOf(install)
                    && java.util.regex.Pattern.compile(flow).matcher(body).find();
        };
        assertTrue(initializesBeforeInstalling.test(fragment));
        java.util.regex.Matcher callbackHeader = java.util.regex.Pattern.compile(
                "\\bpublic\\s+void\\s+onCharacteristicsUpdated\\s*\\(\\s*CameraCharacteristics\\s+"
                        + "characteristics\\s*\\)\\s*\\{").matcher(fragment);
        assertTrue(callbackHeader.find());
        int callbackStart = callbackHeader.start();
        java.util.regex.Matcher nextOverride = java.util.regex.Pattern.compile("@Override\\b").matcher(fragment);
        assertTrue(nextOverride.find(callbackHeader.end()));
        int nextCallback = nextOverride.start();
        String callback = fragment.substring(callbackStart, nextCallback);
        String init = "manualModeConsole.init(activity, characteristics);";
        String install = "installManualLabelGestures();";
        String initPattern = "manualModeConsole\\s*\\.\\s*init\\s*\\(\\s*activity\\s*,\\s*characteristics\\s*\\)\\s*;";
        String installPattern = "installManualLabelGestures\\s*\\(\\s*\\)\\s*;";
        assertTrue(java.util.regex.Pattern.compile(initPattern).matcher(callback).find());
        assertTrue(java.util.regex.Pattern.compile(installPattern).matcher(callback).find());
        String prefix = fragment.substring(0, callbackStart);
        String suffix = fragment.substring(nextCallback);
        assertFalse(initializesBeforeInstalling.test(prefix + callback.replaceAll(initPattern, "") + suffix));
        assertFalse(initializesBeforeInstalling.test(prefix + callback.replaceAll(installPattern, "") + suffix));
        assertFalse(initializesBeforeInstalling.test(prefix + callback.replaceAll(initPattern, "__INIT__")
                .replaceAll(installPattern, init).replace("__INIT__", install) + suffix));
        assertFalse(initializesBeforeInstalling.test(prefix + "/*" + callback + "*/" + suffix));
        assertTrue(initializesBeforeInstalling.test(fragment.replace("\n", "\n\t ")));
        int start = fragment.indexOf("private void installManualLabelGestures()");
        int end = fragment.indexOf("\n    public ", start);
        String wiring = fragment.substring(start, end);
        for (String id : new String[]{"focus_option_tv", "exposure_option_tv", "iso_option_tv",
                "ev_option_tv", "wb_option_tv"}) {
            assertTrue(wiring.contains("R.id." + id));
        }
        assertTrue(wiring.contains("cameraFragmentBinding.manualMode.findViewById(id)"));
        assertTrue(wiring.contains("ManualLabelGesture.install(label, () -> console.supportsAutoReset(id))"));
        assertFalse(wiring.contains("UNIFIED_CAMERA"));
        assertFalse(wiring.contains("knobView"));
    }
}
