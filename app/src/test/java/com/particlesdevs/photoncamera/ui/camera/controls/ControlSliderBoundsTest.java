package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The adjuster is a child of the R4 host that fills it, so it always occupies the R4 bounds. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
public class ControlSliderBoundsTest {
    @Test public void scaleTravelsWithFingerAndCentreMarkerStaysFixed() {
        Application app = ApplicationProvider.getApplicationContext();
        for (boolean vertical : new boolean[]{true, false}) {
            TickDialView dial = new TickDialView(app);
            new FrameLayout(app).addView(dial);
            dial.setVertical(vertical);
            dial.layout(0, 0, vertical ? 120 : 900, vertical ? 900 : 120);
            dial.setScale(DialScale.of(0, 1000, 1));
            dial.setIndex(500);
            dial.setHapticsEnabled(false);
            java.util.List<Float> ticks = new java.util.ArrayList<>();
            android.graphics.Canvas canvas = new android.graphics.Canvas() {
                @Override public void drawLine(float x, float y, float x2, float y2, android.graphics.Paint paint) {
                    ticks.add(vertical ? y : x);
                }
            };
            for (int delta : new int[]{5, -5}) {
                ticks.clear();
                android.view.MotionEvent event = android.view.MotionEvent.obtain(1, 1, 0, 60, 60, 0);
                dial.onTouchEvent(event);
                event.setAction(android.view.MotionEvent.ACTION_MOVE);
                event.setLocation(vertical ? 60 : 60 + delta, vertical ? 60 + delta : 60);
                dial.onTouchEvent(event);
                dial.onDraw(canvas);
                assertEquals(450f, ticks.remove(ticks.size() - 1), .01f);
                float closest = ticks.stream().min(java.util.Comparator.comparingDouble(p -> Math.abs(p - 450))).get();
                assertEquals(450f + delta, closest, .01f);
                event.setAction(android.view.MotionEvent.ACTION_CANCEL);
                dial.onTouchEvent(event);
                event.recycle();
                dial.setIndex(500);
            }
        }
    }

    @Test public void interruptedFlingCannotChangeNewControl() {
        Application app = ApplicationProvider.getApplicationContext();
        FrameLayout host = new FrameLayout(app);
        TickDialView dial = new TickDialView(app);
        host.addView(dial);
        dial.setScale(DialScale.of(0, 100, 1));
        dial.setIndex(10);
        dial.onTouchEvent(android.view.MotionEvent.obtain(1,1,0,500,10,0));
        dial.onTouchEvent(android.view.MotionEvent.obtain(1,31,2,300,10,0));
        dial.onTouchEvent(android.view.MotionEvent.obtain(1,41,1,150,10,0));
        dial.setScale(DialScale.of(0, 5, 1));
        dial.setIndex(2);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(300));
        dial.computeScroll();
        assertEquals(2,dial.index());
    }

    @Test public void videoShutterDialHasOneDistinctNotchPerSpeed() {
        for (int fps : new int[]{24,25,30,50,60}) {
            DialScale scale = DialScale.videoShutter(.00001f,1f,fps);
            int previous = Integer.MAX_VALUE;
            for (int i=0; i<scale.size(); i++) {
                int denominator = Math.round(1f/scale.value(i));
                org.junit.Assert.assertTrue(denominator < previous);
                assertEquals(0, denominator % fps);
                previous = denominator;
            }
            assertEquals(fps,previous);
        }
    }
    private void check(boolean vertical, int w, int h) {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        FrameLayout host = new FrameLayout(app);
        ControlStripView r4 = new ControlStripView(app, false);
        r4.setVertical(vertical);
        ControlSliderView slider = new ControlSliderView(app);
        slider.setVertical(vertical);
        host.addView(r4, new FrameLayout.LayoutParams(-1, -1));
        host.addView(slider, new FrameLayout.LayoutParams(-1, -1));
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, w, h);
        assertEquals(r4.getLeft(), slider.getLeft());
        assertEquals(r4.getTop(), slider.getTop());
        assertEquals(r4.getRight(), slider.getRight());
        assertEquals(r4.getBottom(), slider.getBottom());
        assertEquals(w, slider.getWidth());
        assertEquals(h, slider.getHeight());
    }

    @Test public void portraitSliderFillsR4Row() { check(false, 1000, 160); }

    @Test public void landscapeSliderFillsR4Column() { check(true, 160, 900); }

    private static void collect(View v, java.util.List<View> out) {
        out.add(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++)
            collect(((ViewGroup) v).getChildAt(i), out);
    }

    /** A wrap-content host (as in landscape) must stay as wide as the R4 strip, with all parts inside it. */
    @Test public void wrapHostKeepsAdjusterInsideR4Column() {
        Application app = ApplicationProvider.getApplicationContext();
        app.setTheme(com.particlesdevs.photoncamera.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
        int colW = 180;
        FrameLayout host = new FrameLayout(app);
        ControlStripView r4 = new ControlStripView(app, false);
        r4.setVertical(true);
        ControlSliderView slider = new ControlSliderView(app);
        slider.setVertical(true);
        host.addView(r4, new FrameLayout.LayoutParams(colW, -1));
        host.addView(slider, new FrameLayout.LayoutParams(colW, -1));
        host.measure(View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, host.getMeasuredWidth(), 900);
        assertEquals(colW, host.getMeasuredWidth());
        float dp = app.getResources().getDisplayMetrics().density;
        java.util.List<View> all = new java.util.ArrayList<>();
        collect(slider, all);
        for (View v : all) {
            if (v == slider || v.getVisibility() != View.VISIBLE) continue;
            int[] at = new int[2];
            at[0] = v.getLeft(); at[1] = v.getTop();
            org.junit.Assert.assertTrue(v.getWidth() <= colW);
            if (v instanceof android.widget.TextView && "Auto".contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription())) {
                assertEquals(v.getWidth(), v.getHeight());
                org.junit.Assert.assertTrue(v.getWidth() >= 48 * dp - 1);
            }
        }
    }
}
