package com.particlesdevs.photoncamera.ui.camera.pull;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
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
 * Opaque pull panel shared by focus and zoom: hold NEAR/FAR buttons, a vertical spring control whose deflection sets the speed, A/B marks with an eased PULL, and a settings button. All motion goes through one {@link RampController}.
 */
public final class RockerPullView extends LinearLayout {
    /** Where the panel is dragged; distances are on screen, whatever way the panel is turned. */
    public interface Mover {
        void moveBy(float dx, float dy);
        void moved();
    }

    private static final int MANUAL = 0xFFFFD60A;
    private Mover mover;
    private float dragX, dragY;
    private final PullTarget target;
    private final RampController ramp;
    private final RampController.Settings settings;
    private final String titlePrefix;
    private String lastReadoutText;
    private final TextView readout;
    private final TextView markA, markB;
    private float a = Float.NaN, b = Float.NaN;
    private volatile boolean running;
    private volatile int generation;

    public RockerPullView(Context c, PullTarget target, RampController.Settings settings, Runnable onClose) {
        super(c);
        this.target = target;
        this.settings = settings;
        this.titlePrefix = target.name().toUpperCase(java.util.Locale.ROOT) + "  ";
        if (settings.rate == 0f) settings.rate = target.defaultRate();
        PullSettings.load(c, target.name(), settings);
        ramp = new RampController(new RampController.Target(target.min(), target.max(), target.log()), settings, target.get());
        setOrientation(HORIZONTAL);
        int pad = dp(8);
        setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(com.particlesdevs.photoncamera.ui.camera.BarStyle.popupColor());
        bg.setCornerRadius(dp(16));
        setBackground(bg);

        // Options sit left of the vertical control, which stays at the screen edge under the thumb.
        LinearLayout options = new LinearLayout(c);
        options.setOrientation(VERTICAL);
        options.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout top = new LinearLayout(c);
        top.setGravity(Gravity.CENTER_VERTICAL);
        lastReadoutText = titlePrefix + target.format(target.get());
        readout = text(lastReadoutText, 16, true);
        TextView grip = text("\u2630  ", 16, false);
        grip.setContentDescription("Move panel");
        top.addView(grip);
        top.addView(readout, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        top.addView(button("\u2699", v -> SettingsDialog.show(c, target.name(), settings)));
        top.addView(button("\u2715", v -> { stop(); onClose.run(); }));
        options.addView(top);

        LinearLayout marks = new LinearLayout(c);
        marks.setGravity(Gravity.CENTER);
        markA = button("A", null);
        markA.setOnClickListener(v -> { a = ramp.value(); markA.setTextColor(MANUAL); });
        markB = button("B", null);
        markB.setOnClickListener(v -> { b = ramp.value(); markB.setTextColor(MANUAL); });
        marks.addView(markA, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        marks.addView(markB, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        options.addView(marks);
        options.addView(button("PULL A\u2192B", v -> pull()));
        options.addView(button("PULL B\u2192A", v -> pullBack()));

        for (boolean easeIn : new boolean[]{true, false}) {
            LinearLayout curve = new LinearLayout(c);
            curve.setGravity(Gravity.CENTER_VERTICAL);
            curve.setPadding(dp(4), dp(4), dp(4), 0);
            curve.addView(text(easeIn ? "In" : "Out", 12, true), new LayoutParams(dp(32), LayoutParams.WRAP_CONTENT));
            curve.addView(curveDropdown(c, easeIn), new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
            options.addView(curve);
        }
        addView(options, new LayoutParams(dp(216), LayoutParams.MATCH_PARENT));

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        column.addView(holdButton("+", 1));
        column.addView(new Rocker(c), new LayoutParams(dp(56), dp(208)));
        column.addView(holdButton("\u2212", -1));
        addView(column, new LayoutParams(dp(64), LayoutParams.WRAP_CONTENT));
    }

    public void setMover(Mover value) { mover = value; }

    /** Any part of the panel that is not a control drags it. */
    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (mover == null) return super.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { }
            case MotionEvent.ACTION_MOVE -> mover.moveBy(e.getRawX() - dragX, e.getRawY() - dragY);
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> mover.moved();
            default -> { }
        }
        dragX = e.getRawX();
        dragY = e.getRawY();
        return true;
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

    private long now() { return target.clockNanos(System.nanoTime()); }

    private void start() {
        if (running) return;
        running = true;
        schedule(++generation);
    }

    private void stop() {
        generation++;
        ramp.stop();
        running = false;
    }

    private void schedule(int owner) {
        target.schedule(() -> step(owner));
    }

    /** May run off the UI thread, so the readout is posted back. */
    private void step(int owner) {
        if (owner != generation) return;
        float v = ramp.tick(target.clockNanos(System.nanoTime()));
        target.set(v);
        String nextText = titlePrefix + target.format(v);
        if (!nextText.equals(lastReadoutText)) {
            lastReadoutText = nextText;
            readout.post(() -> readout.setText(nextText));
        }
        if (ramp.active()) schedule(owner);
        else running = false;
    }

    @Override protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    /** Vertical spring control: up moves in, the further the faster; released, it glides to a stop. */
    private final class Rocker extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float deflection;

        Rocker(Context c) {
            super(c);
            setContentDescription("Zoom speed");
            setHapticFeedbackEnabled(com.particlesdevs.photoncamera.settings.PreferenceKeys.isDialHaptics());
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE: {
                    float half = (getHeight() - getWidth()) / 2f;
                    deflection = Math.max(-1f, Math.min(1f, (getHeight() / 2f - e.getY()) / half));
                    break;
                }
                default:
                    deflection = 0f;
                    break;
            }
            ramp.rocker(deflection);
            start();
            invalidate();
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), r = w / 2f;
            p.setColor(0xFF3A3A3C);
            c.drawRoundRect(w * 0.3f, 0, w * 0.7f, h, r, r, p);
            p.setColor(0xFF8E8E93);
            c.drawRect(w * 0.15f, h / 2f - dp(1), w * 0.85f, h / 2f + dp(1), p);
            p.setColor(deflection == 0f ? Color.WHITE : MANUAL);
            c.drawCircle(w / 2f, h / 2f - deflection * (h - w) / 2f, r * 0.8f, p);
        }
    }
}
