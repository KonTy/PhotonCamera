package com.particlesdevs.photoncamera.ui.camera.controls;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.function.Consumer;

/** Generic option list for any chip control: shows what the binding offers, marks the current value. */
public final class OverlayOptionsPopup {
    private final PopupWindow window;

    private OverlayOptionsPopup(PopupWindow window) { this.window = window; }

    public void dismiss() { window.dismiss(); }

    public boolean isShowing() { return window.isShowing(); }

    /** Shows the options below the overlay row, under the tapped chip (screen rect {@code chip}); tapping an option reports its value and closes. */
    public static OverlayOptionsPopup show(View host, android.graphics.Rect chip, int rowBottom, String title, List<ControlOption> options,
                                           Consumer<String> onPick, Runnable onDismiss) {
        Context c = host.getContext();
        float dp = c.getResources().getDisplayMetrics().density;
        LinearLayout list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(8 * dp);
        list.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(14 * dp);
        bg.setColor(com.particlesdevs.photoncamera.ui.camera.BarStyle.popupColor());
        list.setBackground(bg);
        TextView head = text(c, title, 10, 0xFFC8C8C8);
        head.setPadding(pad, 0, pad, Math.round(4 * dp));
        list.addView(head);
        PopupWindow[] self = new PopupWindow[1];
        for (ControlOption o : options) {
            TextView row = text(c, (o.current ? "\u2713  " : "     ") + o.label, 15,
                    !o.enabled ? 0xFF9AA0A6 : o.current ? 0xFFA8C7FA : Color.WHITE);
            row.setMinHeight(Math.round(44 * dp));
            row.setPadding(pad, 0, pad * 2, 0);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setEnabled(o.enabled);
            if (!o.enabled) row.setPaintFlags(row.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            row.setContentDescription(o.label);
            row.setOnClickListener(v -> {
                self[0].dismiss();
                onPick.accept(o.value);
            });
            list.addView(row);
        }
        ScrollView scroll = new ScrollView(c);
        scroll.addView(list);
        int maxHeight = Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.6f);
        PopupWindow w = new PopupWindow(scroll, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        w.setHeight(Math.min(maxHeight, ViewGroup.LayoutParams.WRAP_CONTENT));
        w.setOutsideTouchable(true);
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setOnDismissListener(onDismiss::run);
        self[0] = w;
        scroll.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int screenW = c.getResources().getDisplayMetrics().widthPixels;
        int x = Math.max(0, Math.min(chip.left, screenW - scroll.getMeasuredWidth()));
        w.showAtLocation(host, Gravity.TOP | Gravity.START, x, rowBottom + Math.round(4 * dp));
        return new OverlayOptionsPopup(w);
    }

    private static TextView text(Context c, String s, int sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine();
        return t;
    }
}
