package com.particlesdevs.photoncamera.ui.widget;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.util.DisplayMetrics;
import android.util.TypedValue;

import androidx.core.content.ContextCompat;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.graphics.shapes.Cubic;
import androidx.graphics.shapes.Morph;

import com.google.android.material.motion.MotionUtils;
import com.google.android.material.shape.MaterialShapes;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.R;

import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.MethodSorters;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, application = android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class MorphShapeDrawableTest {
    @Test public void concurrentPreparationTerminatesAndPublishesOneGeometry() throws Exception {
        ConcurrentLinkedQueue<Morph> results = new ConcurrentLinkedQueue<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Thread worker = new Thread(() -> {
                try {
                    MorphShapeDrawable.prepareShutterGeometry();
                    Class<?> holder = Class.forName(MorphShapeDrawable.class.getName() + "$ShutterGeometry");
                    Field field = holder.getDeclaredField("MORPH");
                    field.setAccessible(true);
                    results.add((Morph) field.get(null));
                } catch (Throwable error) {
                    failure.compareAndSet(null, error);
                }
            }, "test-shutter-geometry");
            workers.add(worker);
            worker.start();
        }
        for (Thread worker : workers) {
            worker.join(5000);
            assertFalse("Geometry preparation must finish", worker.isAlive());
        }
        assertNull(failure.get());
        assertEquals(4, results.size());
        for (Morph result : results) assertSame(results.peek(), result);
    }

    @Test public void shutterMatchesOriginalGeometryIncludingSpringOvershoot() throws Exception {
        withDrawables((first, second, animations) -> {
            Morph original = (Morph) get(new MorphShapeDrawable(
                    MaterialShapes.CIRCLE, MaterialShapes.COOKIE_9, 3f,
                    mock(ColorStateList.class), mock(ColorStateList.class), new SpringForce()), "morph");
            Morph actual = (Morph) get(first, "morph");
            if (BuildConfig.CAMERA_SHUTTER_GEOMETRY_CACHE) {
                assertSame(actual, get(second, "morph"));
            } else {
                assertNotSame(actual, get(second, "morph"));
            }
            for (float progress : new float[]{-0.2f, 0f, 0.125f, 0.5f, 0.875f, 1f, 1.2f}) {
                int[] expected = coordinates(original, progress);
                assertTrue(expected.length > 0);
                assertArrayEquals(expected, coordinates(actual, progress));
                List<Cubic> output = actual.asCubics(progress);
                assertNotSame(output, actual.asCubics(progress));
                assertNotSame(output.get(0), actual.asCubics(progress).get(0));
                assertArrayEquals(expected, coordinates(actual, progress));
            }
        });
    }

    @Test public void themesDensityAnimationAndMutableDrawingStateStayInstanceOwned() throws Exception {
        withDrawables((first, second, animations) -> {
            for (String field : new String[]{"fillColors", "strokeColors", "fillPaint",
                    "strokePaint", "path", "matrix", "progress", "progressSpring"}) {
                assertNotSame(field, get(first, field), get(second, field));
            }
            android.graphics.Paint firstStroke = (android.graphics.Paint) get(first, "strokePaint");
            android.graphics.Paint secondStroke = (android.graphics.Paint) get(second, "strokePaint");
            // Observe context-specific configuration without inspecting native Paint internals.
            verify(firstStroke).setStrokeWidth(3f);
            verify(secondStroke).setStrokeWidth(6f);
            ((FloatValueHolder) get(first, "progress")).setValue(0.625f);
            assertEquals(0f, ((FloatValueHolder) get(second, "progress")).getValue(), 0f);
            first.setAlpha(71);
            assertEquals(71, get(first, "alpha"));
            assertEquals(255, get(second, "alpha"));
            first.onStateChange(new int[]{android.R.attr.state_pressed});
            assertEquals(true, get(first, "pressed"));
            assertEquals(false, get(second, "pressed"));
            verify(animations.get(0)).animateToFinalPosition(1f);
            verify(animations.get(1), never()).animateToFinalPosition(anyFloat());
        });
    }

    private static int[] coordinates(Morph morph, float progress) {
        List<Cubic> cubics = morph.asCubics(progress);
        int[] bits = new int[cubics.size() * 8];
        int index = 0;
        for (Cubic cubic : cubics) {
            float[] values = {cubic.getAnchor0X(), cubic.getAnchor0Y(),
                    cubic.getControl0X(), cubic.getControl0Y(),
                    cubic.getControl1X(), cubic.getControl1Y(),
                    cubic.getAnchor1X(), cubic.getAnchor1Y()};
            for (float value : values) {
                assertTrue("Geometry must remain finite", Float.isFinite(value));
                bits[index++] = Float.floatToIntBits(value);
            }
        }
        return bits;
    }

    private interface DrawableAction {
        void run(MorphShapeDrawable first, MorphShapeDrawable second,
                 List<SpringAnimation> animations) throws Exception;
    }

    private static void withDrawables(DrawableAction action) throws Exception {
        Context first = context(1f), second = context(2f);
        try (MockedStatic<ContextCompat> colors = mockStatic(ContextCompat.class);
             MockedStatic<MotionUtils> motion = mockStatic(MotionUtils.class);
             MockedStatic<TypedValue> dimensions = mockStatic(TypedValue.class);
             MockedConstruction<android.graphics.Paint> paints = mockConstruction(android.graphics.Paint.class);
             MockedConstruction<SpringAnimation> animations = mockConstruction(SpringAnimation.class,
                     (animation, ignored) -> {
                         when(animation.setSpring(any(SpringForce.class))).thenReturn(animation);
                         when(animation.addUpdateListener(any())).thenReturn(animation);
                     })) {
            for (Context context : new Context[]{first, second}) {
                colors.when(() -> ContextCompat.getColorStateList(context, R.color.shutter_morph_fill))
                        .thenReturn(mock(ColorStateList.class));
                colors.when(() -> ContextCompat.getColorStateList(context, R.color.shutter_morph_stroke))
                        .thenReturn(mock(ColorStateList.class));
            }
            motion.when(() -> MotionUtils.resolveThemeSpringForce(any(Context.class), anyInt(), anyInt()))
                    .thenAnswer(ignored -> new SpringForce());
            dimensions.when(() -> TypedValue.applyDimension(eq(TypedValue.COMPLEX_UNIT_DIP),
                            eq(3f), any(DisplayMetrics.class)))
                    .thenAnswer(call -> 3f * call.getArgument(2, DisplayMetrics.class).density);
            action.run(MorphShapeDrawable.shutter(first), MorphShapeDrawable.shutter(second),
                    animations.constructed());
        }
    }

    private static Context context(float density) {
        Context context = mock(Context.class);
        Resources resources = mock(Resources.class);
        DisplayMetrics metrics = new DisplayMetrics();
        metrics.density = density;
        when(context.getResources()).thenReturn(resources);
        when(resources.getDisplayMetrics()).thenReturn(metrics);
        return context;
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }
}
