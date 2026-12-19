package com.particlesdevs.photoncamera.ui.camera.pull;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Speed, ease-in, ease-out and dead-zone settings for one pull target. */
final class SettingsDialog {
    private SettingsDialog() {}

    static void show(Context c, String name, RampController.Settings s) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * c.getResources().getDisplayMetrics().density);
        col.setPadding(pad, pad, pad, pad);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        // seconds 0.3..10 mapped log-ish via 0..100
        slider(c, col, "Full-range time (s)", (int) (Math.sqrt((s.fullSpanSeconds - 0.3f) / 9.7f) * 100),
                p -> s.fullSpanSeconds = 0.3f + 9.7f * (p / 100f) * (p / 100f), p -> String.format("%.1f", 0.3f + 9.7f * (p / 100f) * (p / 100f)));
        if (s.rate > 0f) slider(c, col, "Max speed (stops/s)", Math.round((s.rate - 0.25f) / 1.75f * 100),
                p -> s.rate = 0.25f + 1.75f * p / 100f, p -> String.format("%.2f", 0.25f + 1.75f * p / 100f));
        slider(c, col, "Ease-in", Math.round(s.curve.easeIn * 100),
                p -> s.curve = new EasingCurve(p / 100f, s.curve.easeOut), p -> p + "%");
        slider(c, col, "Ease-out", Math.round(s.curve.easeOut * 100),
                p -> s.curve = new EasingCurve(s.curve.easeIn, p / 100f), p -> p + "%");
        slider(c, col, "Dead zone", Math.round(s.deadZone * 100),
                p -> s.deadZone = Math.min(0.5f, p / 100f), p -> p + "%");
        new AlertDialog.Builder(c).setTitle(name.toUpperCase() + " pull").setView(col)
                .setPositiveButton(android.R.string.ok, (d, w) -> PullSettings.save(c, name, s)).show();
    }

    private interface IntSink { void set(int p); }
    private interface IntText { String text(int p); }

    private static void slider(Context c, LinearLayout col, String title, int progress, IntSink sink, IntText fmt) {
        TextView t = new TextView(c);
        t.setText(title + ": " + fmt.text(progress));
        col.addView(t);
        SeekBar sb = new SeekBar(c);
        sb.setMax(100);
        sb.setProgress(progress);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                sink.set(p);
                t.setText(title + ": " + fmt.text(p));
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        col.addView(sb, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }
}
