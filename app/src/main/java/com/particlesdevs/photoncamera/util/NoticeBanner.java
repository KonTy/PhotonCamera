package com.particlesdevs.photoncamera.util;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent opaque notice banner: shows the newest error or warning with a count,
 * collapses duplicates and stays until the user taps X. Informational notices auto-hide.
 */
public final class NoticeBanner extends LinearLayout {
    public static final long INFO_MIN_MS = 6000;

    /** Pure queue state, kept free of views so it can be tested directly. */
    static final class Queue {
        final List<String> messages = new ArrayList<>();
        final List<Integer> counts = new ArrayList<>();

        void add(String msg) {
            int i = messages.indexOf(msg);
            if (i >= 0) {
                int c = counts.remove(i) + 1;
                messages.remove(i);
                messages.add(msg);
                counts.add(c);
            } else {
                messages.add(msg);
                counts.add(1);
            }
        }

        void dismissNewest() {
            if (messages.isEmpty()) return;
            messages.remove(messages.size() - 1);
            counts.remove(counts.size() - 1);
        }

        void remove(String msg) {
            int i = messages.indexOf(msg);
            if (i < 0) return;
            messages.remove(i);
            counts.remove(i);
        }

        boolean isEmpty() { return messages.isEmpty(); }
        String newest() { return messages.get(messages.size() - 1); }
        int newestCount() { return counts.get(counts.size() - 1); }
        int pending() { return messages.size(); }
    }

    private static final android.os.Handler HANDLER = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Queue queue = new Queue();
    private final TextView text;
    private final java.util.Set<String> infos = new java.util.HashSet<>();

    public NoticeBanner(Activity activity) {
        super(activity);
        float d = activity.getResources().getDisplayMetrics().density;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setBackgroundColor(0xFF8B1A1A);
        int pad = (int) (10 * d);
        setPadding(pad, pad / 2, pad / 2, pad / 2);
        text = new TextView(activity);
        text.setTextColor(Color.WHITE);
        text.setTextSize(14);
        addView(text, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView close = new TextView(activity);
        close.setText("\u2715");
        close.setTextColor(Color.WHITE);
        close.setTextSize(20);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription(activity.getString(android.R.string.cancel));
        close.setMinWidth((int) (48 * d));
        close.setMinHeight((int) (48 * d));
        close.setOnClickListener(v -> dismissNewest());
        addView(close, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_ASSERTIVE);
        setVisibility(GONE);
    }

    /** Attaches one banner per activity content root, below the top bar and clear of shutter and zoom. */
    public static NoticeBanner attach(Activity activity) {
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) return null;
        for (int i = 0; i < root.getChildCount(); i++)
            if (root.getChildAt(i) instanceof NoticeBanner) return (NoticeBanner) root.getChildAt(i);
        NoticeBanner b = new NoticeBanner(activity);
        float d = activity.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = (int) (64 * d);
        lp.leftMargin = lp.rightMargin = (int) (96 * d);
        root.addView(b, lp);
        b.setElevation(100 * d);
        return b;
    }

    public void post(String msg, boolean persistent) {
        queue.add(msg);
        render();
        if (!persistent) HANDLER.postDelayed(() -> { queue.remove(msg); render(); }, INFO_MIN_MS);
    }

    public void postInfo(String msg) {
        infos.add(msg);
        queue.add(msg);
        render();
        HANDLER.postDelayed(() -> { queue.remove(msg); infos.remove(msg); render(); }, INFO_MIN_MS);
    }

    void progress(String msg, boolean active) {
        if (active) {
            infos.add(msg);
            queue.add(msg);
        } else {
            queue.remove(msg);
            infos.remove(msg);
        }
        render();
    }

    public void dismissNewest() {
        queue.dismissNewest();
        render();
    }

    public void dismissAll() {
        while (!queue.isEmpty()) queue.dismissNewest();
        render();
    }

    public int pendingCount() { return queue.pending(); }

    public CharSequence shownText() { return text.getText(); }

    private void render() {
        if (queue.isEmpty()) {
            setVisibility(GONE);
            return;
        }
        int c = queue.newestCount();
        int more = queue.pending() - 1;
        StringBuilder sb = new StringBuilder(queue.newest());
        if (c > 1) sb.append("  \u00d7").append(c);
        if (more > 0) sb.append("  (+").append(more).append(")");
        text.setText(sb);
        setBackgroundColor(infos.contains(queue.newest()) ? 0xFF37474F : 0xFF8B1A1A);
        setVisibility(VISIBLE);
    }
}
