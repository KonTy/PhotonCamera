package com.particlesdevs.photoncamera.ui.camera.pull;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

/**
 * Opaque pull panel shared by focus and zoom: hold NEAR/FAR buttons, a spring-loaded rocker whose deflection sets
 * the speed, A/B marks with an eased PULL, and a settings button. All motion goes through one {@link RampController}.
 */
public final class RockerPullView extends LinearLayout implements Choreographer.FrameCallback {
    private static final int MANUAL = 0xFFFFD60A;
    private final PullTarget target;
    private final RampController ramp;
    private final RampController.Settings settings;
    private final String titlePrefix;
    private String lastReadoutText;
    private final TextView readout;
    private final TextView markA, markB;
    private float a = Float.NaN, b = Float.NaN;
    private boolean running;

    public RockerPullView(Context c, PullTarget target, RampController.Settings settings, Runnable onClose) {
        super(c);
        this.target = target;
        this.settings = settings;
        this.titlePrefix = target.name().toUpperCase(java.util.Locale.ROOT) + "  ";
        if (settings.rate == 0f) settings.rate = target.defaultRate();
        PullSettings.load(c, target.name(), settings);
        ramp = new RampController(new RampController.Target(target.min(), target.max(), target.log()), settings, target.get());
        setOrientation(VERTICAL);
        int pad = dp(8);
        setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(com.particlesdevs.photoncamera.ui.camera.BarStyle.popupColor());
        bg.setCornerRadius(dp(16));
        setBackground(bg);

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        lastReadoutText = titlePrefix + target.format(target.get());
        readout = text(lastReadoutText, 16, true);
        top.addView(readout, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        top.addView(button("\u2699", v -> SettingsDialog.show(c, target.name(), settings)));
        top.addView(button("\u2715", v -> { stop(); onClose.run(); }));
        addView(top);

        LinearLayout mid = new LinearLayout(c);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.addView(holdButton("\u2212", -1));
        Rocker rocker = new Rocker(c);
        mid.addView(rocker, new LayoutParams(0, dp(48), 1f));
        mid.addView(holdButton("+", 1));
        addView(mid);

        LinearLayout marks = new LinearLayout(c);
        marks.setGravity(Gravity.CENTER);
        markA = button("A", null);
        markA.setOnClickListener(v -> { a = ramp.value(); markA.setTextColor(MANUAL); });
        markB = button("B", null);
        markB.setOnClickListener(v -> { b = ramp.value(); markB.setTextColor(MANUAL); });
        marks.addView(markA);
        marks.addView(markB);
        marks.addView(button("PULL A\u2192B", v -> pull()));
        marks.addView(button("PULL B\u2192A", v -> pullBack()));
        addView(marks);

        LinearLayout curves = new LinearLayout(c);
        curves.setGravity(Gravity.CENTER_VERTICAL);
        curves.setPadding(dp(4), dp(4), dp(4), 0);
        curves.addView(text("In", 12, true));
        curves.addView(curveDropdown(c, true), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        curves.addView(text("Out", 12, true));
        curves.addView(curveDropdown(c, false), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        addView(curves);
    }

    private Spinner curveDropdown(Context c, boolean easeIn) {
        Spinner sp = new Spinner(c, Spinner.MODE_DROPDOWN);
        String[] labels = EasingCurve.Preset.labels();
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, labels) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(13);
                tv.setPadding(dp(6), dp(6), dp(6), dp(6));
                return tv;
            }
            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getDropDownView(position, convertView, parent);
                tv.setTextColor(Color.WHITE);
                tv.setBackgroundColor(0xFF202124);
                tv.setTextSize(14);
                tv.setPadding(dp(12), dp(10), dp(12), dp(10));
                return tv;
            }
        };
        sp.setAdapter(adapter);
        sp.setContentDescription(easeIn ? "Ease in curve" : "Ease out curve");
        EasingCurve.Preset current = EasingCurve.Preset.nearest(
                easeIn ? settings.curve.easeIn : settings.curve.easeOut);
        sp.setSelection(current.ordinal(), false);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int pos, long id) {
                float strength = EasingCurve.Preset.values()[pos].strength;
                settings.curve = easeIn
                        ? new EasingCurve(strength, settings.curve.easeOut)
                        : new EasingCurve(settings.curve.easeIn, strength);
                PullSettings.save(c, target.name(), settings);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        return sp;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextColor(Color.WHITE);
        t.setTextSize(sp);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView button(String s, OnClickListener l) {
        TextView t = text(s, 16, true);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(48));
        t.setMinHeight(dp(44));
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setOnClickListener(l);
        return t;
    }

    @SuppressLint("ClickableViewAccessibility")
    private TextView holdButton(String s, int dir) {
        TextView t = button(s, null);
        t.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { ramp.hold(dir); start(); }
            else if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) ramp.hold(0);
            return true;
        });
        return t;
    }

    private void pull() {
        if (!Float.isNaN(a) && !Float.isNaN(b)) {
            ramp.jumpTo(a);
            target.set(a);
            ramp.pullTo(b, now());
            start();
        }
    }

    private void pullBack() {
        if (!Float.isNaN(a) && !Float.isNaN(b)) {
            ramp.jumpTo(b);
            target.set(b);
            ramp.pullTo(a, now());
            start();
        }
    }

    private static long now() { return System.nanoTime(); }

    private void start() {
        if (running) return;
        running = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void stop() {
        ramp.stop();
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
    }

    @Override public void doFrame(long frameTimeNanos) {
        float v = ramp.tick(frameTimeNanos);
        target.set(v);
        String nextText = titlePrefix + target.format(v);
        if (!nextText.equals(lastReadoutText)) {
            lastReadoutText = nextText;
            readout.setText(nextText);
        }
        if (ramp.active()) Choreographer.getInstance().postFrameCallback(this);
        else running = false;
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    /** Spring-loaded bar: the thumb follows the finger and snaps to the centre on release. */
    private final class Rocker extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float deflection;
        private boolean atEnd;

        Rocker(Context c) {
            super(c);
            setHapticFeedbackEnabled(com.particlesdevs.photoncamera.settings.PreferenceKeys.isDialHaptics());
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    // fall through
                case MotionEvent.ACTION_MOVE: {
                    float half = (getWidth() - getHeight()) / 2f;
                    deflection = Math.max(-1f, Math.min(1f, (e.getX() - getWidth() / 2f) / half));
                    boolean end = Math.abs(deflection) >= 1f;
                    if (end && !atEnd) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    atEnd = end;
                    ramp.rocker(deflection);
                    start();
                    break;
                }
                default:
                    deflection = 0f;
                    atEnd = false;
                    ramp.rocker(0f);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            }
            invalidate();
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            p.setColor(0xFF3A3A3C);
            c.drawRoundRect(0, h * 0.3f, w, h * 0.7f, r, r, p);
            p.setColor(0xFF8E8E93);
            c.drawRect(w / 2f - dp(1), h * 0.15f, w / 2f + dp(1), h * 0.85f, p);
            float x = w / 2f + deflection * (w - h) / 2f;
            p.setColor(deflection == 0f ? Color.WHITE : MANUAL);
            c.drawCircle(x, h / 2f, r * 0.8f, p);
        }
    }
}
