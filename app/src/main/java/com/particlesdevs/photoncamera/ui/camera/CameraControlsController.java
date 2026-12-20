package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.ui.camera.controls.CameraControlRegistry;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlBinding;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.BindingKey;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Mode;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlDescriptor.Slot;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlLayoutConfig;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlOption;
import com.particlesdevs.photoncamera.ui.camera.controls.OverlayOptionsPopup;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlLayoutConfig.Orientation;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlSliderView;
import com.particlesdevs.photoncamera.ui.camera.controls.ControlStripView;

import java.util.Map;
import java.util.Observer;

/** Hosts the registry-driven R4 row, overlay chips and adjuster; owns no capture logic. */
final class CameraControlsController {
    private final CameraFragment fragment;
    private final ManualParamModel model;
    private final Map<BindingKey, ControlBinding> bindings;
    private FrameLayout r4Host;
    private final ControlStripView r4, overlay, pinned;
    private final ControlSliderView slider;
    private final Observer observer = (o, arg) -> refresh();
    private final Runnable allAuto;
    private Mode mode = Mode.PHOTO;
    /** The capture mode the camera actually runs; the chip strips re-sync to it on every refresh. */
    private java.util.function.Supplier<CameraMode> modeSource;

    void setModeSource(java.util.function.Supplier<CameraMode> source) {
        modeSource = source;
    }
    private Orientation orientation = Orientation.PORTRAIT;
    private String openId;
    private boolean destroyed;
    private final Runnable liveListener = this::renderLive;
    private OverlayOptionsPopup popup;
    private Runnable onAdjusterChanged;
    private final com.particlesdevs.photoncamera.ui.camera.CameraLayout layout;

    CameraControlsController(CameraFragment fragment, ManualParamModel model, CameraQuickSettings quick,
                             Runnable openQuick, Runnable allAuto) {
        this.fragment = fragment;
        this.model = model;
        if (com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport.halHfrBroken())
            com.particlesdevs.photoncamera.settings.PreferenceKeys.clearStaleSlowMotion();
        this.allAuto = allAuto;
        View root = fragment.cameraFragmentBinding.getRoot();
        bindings = CameraControlBindings.create(fragment, model, quick, openQuick);
        r4 = new ControlStripView(root.getContext(), false);
        overlay = new ControlStripView(root.getContext(), true);
        slider = new ControlSliderView(root.getContext());
        r4Host = root.findViewById(R.id.controls_r4_host);
        r4Host.addView(r4,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pinned = new ControlStripView(root.getContext(), true);
        android.widget.LinearLayout overlayRow = new android.widget.LinearLayout(root.getContext());
        overlayRow.addView(overlay, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        overlayRow.addView(pinned, new android.widget.LinearLayout.LayoutParams(
                Math.round(112 * root.getResources().getDisplayMetrics().density), ViewGroup.LayoutParams.WRAP_CONTENT));
        FrameLayout overlayHost = root.findViewById(R.id.controls_overlay_host);
        overlayHost.addView(overlayRow,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Keep chips clear of the status bar and cutouts even while a transient bar is showing.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(overlayHost, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.statusBars());
            androidx.core.graphics.Insets cut = insets.getInsets(
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            v.setPadding(cut.left, Math.max(bars.top, cut.top), cut.right, 0);
            return insets;
        });
        androidx.core.view.ViewCompat.requestApplyInsets(overlayHost);
        // Landscape: the R4 column sits under the top row, so the scrolling chips stop at its left edge.
        r4Host.addOnLayoutChangeListener((v, l, t, r, bo, ol, ot, or, ob) -> {
            View rootView = fragment.cameraFragmentBinding.getRoot();
            boolean land = rootView.getWidth() > rootView.getHeight();
            int margin = 0;
            android.widget.LinearLayout.LayoutParams lp =
                    (android.widget.LinearLayout.LayoutParams) overlay.getLayoutParams();
            if (lp.rightMargin != margin) {
                lp.rightMargin = margin;
                overlay.setLayoutParams(lp);
            }
        });
        slider.setVisibility(View.GONE);
        layout = root.findViewById(R.id.textureHolder) instanceof CameraLayout
                ? (CameraLayout) root.findViewById(R.id.textureHolder) : null;
        if (layout != null) layout.setOutsideDismiss(slider, this::closeSlider,
                () -> fragment.captureController != null && fragment.captureController.mIsRecordingVideo);
        r4Host.addView(slider, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        r4.setOnTap(this::onR4Tap);
        r4.setOnAllAuto(() -> {
            allAuto.run();
            closeSlider();
            refresh();
        });
        overlay.setOnTap(d -> chipTap(d, overlay));
        pinned.setOnTap(d -> chipTap(d, pinned));
        slider.setOnChanged(this::refreshStrips);
        slider.setOnPull(() -> showPull(focusTarget(), r4Host));
        installZoomMore(root);
        model.addObserver(observer);
        com.particlesdevs.photoncamera.capture.CaptureController.liveValuesListener = liveListener;
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            Orientation now = fragment.cameraFragmentBinding.textureHolder.isLandscapeLayout()
                    ? Orientation.LANDSCAPE : Orientation.PORTRAIT;
            if (now != orientation) {
                orientation = now;
                r4.setVertical(now == Orientation.LANDSCAPE);
                slider.setVertical(now == Orientation.LANDSCAPE);
                r4Host.setTranslationX(0f);
                r4Host.setTranslationY(0f);
                r4Host.post(() -> { applyR4Collapsed(false); updateR4Arrow(); });
                refresh();
            }
        });
        refresh();
    }

    private void chipTap(ControlDescriptor d, ControlStripView strip) {
        ControlBinding b = bindings.get(d.binding);
        if (popup != null) popup.dismiss();
        java.util.List<ControlOption> options = b == null || !CameraControlRegistry.isPicker(d.id)
                ? null : b.options();
        View anchor = strip.lastTappedView();
        if (options != null && !options.isEmpty() && anchor != null) {
            // Chips are recreated by the re-render below, so measure the anchor first.
            int[] at = new int[2];
            anchor.getLocationOnScreen(at);
            android.graphics.Rect chip = new android.graphics.Rect(at[0], at[1], at[0] + anchor.getWidth(), at[1] + anchor.getHeight());
            int[] rowAt = new int[2];
            strip.getLocationOnScreen(rowAt);
            int rowBottom = strip == r4 && orientation == Orientation.LANDSCAPE
                    ? rowAt[1] : Math.max(chip.bottom, rowAt[1] + strip.getHeight());
            View host = fragment.cameraFragmentBinding.getRoot();
            overlay.setSelectedId(d.id);
            popup = OverlayOptionsPopup.show(host, chip, rowBottom, d.label, options, "focus_area".equals(d.id), value -> {
                b.select(value);
                refresh();
                overlay.postDelayed(this::refresh, 200);
            }, () -> {
                popup = null;
                overlay.setSelectedId(null);
            });
            return;
        }
        if (b != null) b.activate();
        refresh();
        overlay.postDelayed(this::refresh, 200);
    }

    static Mode toMode(CameraMode m) {
        switch (m) {
            case VIDEO: case UNLIMITED: case RAWVIDEO: return Mode.VIDEO;
            case NIGHT: return Mode.NIGHT;
            default: return Mode.PHOTO;
        }
    }

    /**
     * Re-derives the chip mode from the running capture mode, so a saved-mode recall or restart that
     * missed setMode cannot leave photo chips (FRAMES) on a video session or hide its video chips.
     */
    private void syncMode() {
        if (modeSource == null) return;
        CameraMode live = modeSource.get();
        if (live == null) return;
        Mode next = toMode(live);
        if (next != mode) {
            com.particlesdevs.photoncamera.util.Log.w("CameraControls", "Chip mode " + mode
                    + " did not match capture mode " + live + "; resynced");
            mode = next;
            if (popup != null) popup.dismiss();
            closeSlider();
        }
    }

    void setMode(CameraMode m) {
        Mode next = toMode(m);
        if (next == mode) {
            // Hyperlapse is a flag on VIDEO: chips must follow it even though the mode did not change.
            refresh();
            return;
        }
        mode = next;
        if (popup != null) popup.dismiss();
        closeSlider();
        refresh();
    }

    private void onR4Tap(ControlDescriptor d) {
        ControlBinding b = bindings.get(d.binding);
        if (b == null) return;
        if (d.binding == ControlDescriptor.BindingKey.OVERFLOW) {
            overflowOpen = !overflowOpen;
            refresh();
            return;
        }
        if (!d.adjustable() && CameraControlRegistry.isPicker(d.id)) {
            chipTap(d, r4);
            return;
        }
        if (!d.adjustable()) {
            b.activate();
            refresh();
            return;
        }
        if (d.id.equals(openId)) {
            closeSlider();
            return;
        }
        openId = d.id;
        slider.show(d, b);
        // The host wraps its content: pin the adjuster to the R4 strip's own size so a MATCH_PARENT child cannot grow it.
        ViewGroup.LayoutParams lp = slider.getLayoutParams();
        boolean land = orientation == Orientation.LANDSCAPE;
        if (land && r4.getWidth() > 0) lp.width = r4.getWidth();
        else lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        if (!land && r4.getHeight() > 0) lp.height = r4.getHeight();
        else lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
        slider.setLayoutParams(lp);
        slider.setVisibility(View.VISIBLE);
        r4.setVisibility(View.INVISIBLE);
        r4.setSelectedId(openId);
        if (onAdjusterChanged != null) onAdjusterChanged.run();
    }

    private boolean overflowOpen;
    private android.widget.PopupWindow pullPopup;
    private final com.particlesdevs.photoncamera.ui.camera.pull.RampController.Settings focusRamp =
            new com.particlesdevs.photoncamera.ui.camera.pull.RampController.Settings();
    private final com.particlesdevs.photoncamera.ui.camera.pull.RampController.Settings zoomRamp =
            new com.particlesdevs.photoncamera.ui.camera.pull.RampController.Settings();

    private com.particlesdevs.photoncamera.ui.camera.pull.PullTarget focusTarget() {
        ControlBinding fb = bindings.get(ControlDescriptor.BindingKey.FOCUS);
        float[] r = fb == null ? null : fb.range();
        float max = r != null ? r[1] : 10f;
        return new com.particlesdevs.photoncamera.ui.camera.pull.PullTarget() {
            @Override public String name() { return "focus"; }
            @Override public float min() { return r != null ? r[0] : 0f; }
            @Override public float max() { return max; }
            @Override public float get() {
                float cur = fb == null ? 0f : fb.current();
                return model.getCurrentFocusValue() == ManualParamModel.FOCUS_AUTO
                        ? Math.max(0f, Math.min(max, com.particlesdevs.photoncamera.capture.CaptureController.liveFocusDiopter)) : cur;
            }
            @Override public void set(float v) { model.setCurrentFocusValue(v); refreshStrips(); }
            @Override public String format(float v) { return v < 0.02f ? "\u221E" : String.format(java.util.Locale.US, "%.2f m", 1f / v); }
        };
    }

    /** Rocker and pulls stop at the highest optical lens-bar stop; the lens bar's max stop is the way to reach full digital zoom. */
    private static final float LENS_BAR_TOP_ZOOM = 10f;

    private com.particlesdevs.photoncamera.ui.camera.pull.PullTarget zoomTarget() {
        var cc = fragment.captureController;
        return new com.particlesdevs.photoncamera.ui.camera.pull.PullTarget() {
            @Override public String name() { return "zoom"; }
            @Override public float min() { return cc.getMinZoom(); }
            @Override public float max() { return Math.min(cc.getMaxZoom(), LENS_BAR_TOP_ZOOM); }
            @Override public boolean log() { return true; }
            @Override public float defaultRate() { return 1f; }
            @Override public float get() { return cc.getZoomRatio(); }
            @Override public void set(float v) { cc.setZoom(v, 0.5f, 0.5f, false); }
            @Override public String format(float v) { return String.format(java.util.Locale.US, "%.1fx", v); }
        };
    }

    private void showPull(com.particlesdevs.photoncamera.ui.camera.pull.PullTarget t, View anchor) {
        if (pullPopup != null) pullPopup.dismiss();
        var settings = t.name().equals("zoom") ? zoomRamp : focusRamp;
        var panel = new com.particlesdevs.photoncamera.ui.camera.pull.RockerPullView(anchor.getContext(), t, settings,
                () -> { if (pullPopup != null) pullPopup.dismiss(); });
        int w = Math.round(280 * anchor.getResources().getDisplayMetrics().density);
        pullPopup = new android.widget.PopupWindow(panel, w, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        pullPopup.setElevation(16f);
        pullPopup.setOnDismissListener(() -> pullPopup = null);
        View root = fragment.cameraFragmentBinding.getRoot();
        boolean land = root.getWidth() > root.getHeight();
        int off = Math.round(16 * root.getResources().getDisplayMetrics().density);
        pullPopup.showAtLocation(root, land ? android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL
                : android.view.Gravity.CENTER, land ? off : 0, 0);
    }

    /** The zoom pull lives behind a \u22EF at the end of the lens bar. */
    private void installZoomMore(View root) {
        android.widget.LinearLayout bar = root.findViewById(R.id.lens_zoom_bar);
        if (bar == null) return;
        android.widget.TextView more = new android.widget.TextView(root.getContext());
        more.setText("\u22EF");
        more.setTextColor(0xFFFFFFFF);
        more.setTextSize(20);
        more.setGravity(android.view.Gravity.CENTER);
        more.setContentDescription("More: zoom pull, flash, grid");
        int px = Math.round(44 * root.getResources().getDisplayMetrics().density);
        more.setOnClickListener(this::showMoreMenu);
        bar.addView(more, new android.widget.LinearLayout.LayoutParams(px, px));

        r4Arrow = new android.widget.TextView(root.getContext());
        r4Arrow.setTextSize(22);
        r4Arrow.setGravity(android.view.Gravity.CENTER);
        r4Arrow.setOnClickListener(v -> setR4Collapsed(!r4Collapsed, true));
        bar.addView(r4Arrow, new android.widget.LinearLayout.LayoutParams(px, px));
        if (bar instanceof com.particlesdevs.photoncamera.ui.camera.views.FlickLinearLayout) {
            com.particlesdevs.photoncamera.ui.camera.views.FlickLinearLayout flick =
                    (com.particlesdevs.photoncamera.ui.camera.views.FlickLinearLayout) bar;
            // Landscape: the R4 column lies to the left, so a left flick opens and a right flick closes.
            // Portrait: R4 lies above, so an up flick opens and a down flick closes.
            flick.setOnFlick(dir -> setR4Collapsed(dir > 0, true));
        }
        r4.setOnManualChanged(m -> { r4Manual = m; updateR4Arrow(); });
        r4Collapsed = com.particlesdevs.photoncamera.settings.PreferenceKeys.isR4Collapsed();
        r4Host.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r4Collapsed && !r4Animating && v.getVisibility() == View.VISIBLE && v.getTranslationX() == 0
                    && v.getTranslationY() == 0 && v.getWidth() > 0) {
                applyR4Collapsed(false);
            }
        });
        updateR4Arrow();
    }

    /** Zoom pull plus the rarely used flash and grid toggles; the toggles cycle in place. */
    private void showMoreMenu(View anchor) {
        if (popup != null) popup.dismiss();
        android.content.Context c = anchor.getContext();
        float dp = c.getResources().getDisplayMetrics().density;
        android.widget.LinearLayout col = new android.widget.LinearLayout(c);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setBackgroundColor(0xFF202124);
        col.setPadding(Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp), Math.round(8 * dp));
        android.widget.PopupWindow[] pw = new android.widget.PopupWindow[1];
        addMoreRow(col, "Zoom pull", () -> { pw[0].dismiss(); showPull(zoomTarget(), anchor); });
        for (String id : new String[]{"flash", "grid"}) {
            ControlDescriptor d = CameraControlRegistry.get(id);
            ControlBinding b = d == null ? null : bindings.get(d.binding);
            if (b == null) continue;
            java.util.List<ControlOption> opts = b.options();
            if (opts == null) continue;
            for (ControlOption o : opts) {
                addMoreRow(col, (o.current ? "\u2713 " : "") + d.label + ": " + o.label, () -> {
                    b.select(o.value);
                    pw[0].dismiss();
                });
            }
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(c);
        sv.addView(col);
        col.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int maxH = Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.85f);
        pw[0] = new android.widget.PopupWindow(sv, col.getMeasuredWidth(), Math.min(col.getMeasuredHeight(), maxH), true);
        pw[0].setElevation(16f);
        pw[0].showAtLocation(anchor.getRootView(), android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL,
                Math.round(140 * dp), 0);
    }

    private void addMoreRow(android.widget.LinearLayout col, String text, Runnable run) {
        android.widget.TextView t = new android.widget.TextView(col.getContext());
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(16);
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
        float dp = col.getResources().getDisplayMetrics().density;
        t.setPadding(Math.round(12 * dp), 0, Math.round(12 * dp), 0);
        t.setMinimumHeight(Math.round(48 * dp));
        t.setOnClickListener(v -> run.run());
        col.addView(t);
    }

    private boolean r4Collapsed, r4Manual, r4Animating;
    private android.widget.TextView r4Arrow;

    private boolean isLandscape() {
        View rootView = fragment.cameraFragmentBinding.getRoot();
        return rootView.getWidth() > rootView.getHeight();
    }

    private void setR4Collapsed(boolean collapsed, boolean animate) {
        if (collapsed && openId != null) closeSlider();
        r4Collapsed = collapsed;
        com.particlesdevs.photoncamera.settings.PreferenceKeys.setR4Collapsed(collapsed);
        updateR4Arrow();
        applyR4Collapsed(animate);
    }

    /** Slides the R4 host along the bar axis; the preview is never re-laid out. */
    private void applyR4Collapsed(boolean animate) {
        boolean land = isLandscape();
        float dist = land ? r4Host.getWidth() : r4Host.getHeight();
        float target = r4Collapsed ? dist : 0f;
        android.util.Property<View, Float> prop = land ? View.TRANSLATION_X : View.TRANSLATION_Y;
        r4Host.setTranslationX(land ? r4Host.getTranslationX() : 0f);
        r4Host.setTranslationY(land ? 0f : r4Host.getTranslationY());
        if (!r4Collapsed) r4Host.setVisibility(View.VISIBLE);
        r4Host.animate().cancel();
        if (!animate || dist == 0f) {
            r4Animating = false;
            r4Host.setTranslationX(land ? target : 0f);
            r4Host.setTranslationY(land ? 0f : target);
            r4Host.setVisibility(r4Collapsed ? View.INVISIBLE : View.VISIBLE);
            return;
        }
        r4Animating = true;
        var curve = com.particlesdevs.photoncamera.ui.camera.pull.EasingCurve.IN_OUT;
        var anim = r4Host.animate().setDuration(200).setInterpolator(curve::apply)
                .withEndAction(() -> {
                    r4Animating = false;
                    if (r4Collapsed) r4Host.setVisibility(View.INVISIBLE);
                });
        if (land) anim.translationX(target); else anim.translationY(target);
    }

    private void updateR4Arrow() {
        if (r4Arrow == null) return;
        boolean land = isLandscape();
        r4Arrow.setText(land ? (r4Collapsed ? "\u2039" : "\u203A") : (r4Collapsed ? "\u02C4" : "\u02C5"));
        r4Arrow.setTextColor(r4Collapsed && r4Manual ? 0xFFFFD54F : 0xFFFFFFFF);
        r4Arrow.setContentDescription(r4Collapsed ? "Open control bar" : "Close control bar");
    }

    boolean isAdjusterOpen() { return openId != null; }

    void closeAdjuster() { closeSlider(); }

    void setOnAdjusterChanged(Runnable r) { onAdjusterChanged = r; }

    private void closeSlider() {
        boolean was = openId != null;
        openId = null;
        slider.setVisibility(View.GONE);
        r4.setVisibility(View.VISIBLE);
        r4.setSelectedId(null);
        if (was && onAdjusterChanged != null) onAdjusterChanged.run();
    }

    private void refreshStrips() {
        r4.render();
        overlay.render();
        pinned.render();
    }

    private void renderLive() {
        r4.post(() -> { if (!destroyed) r4.render(); });
    }

    /** R4 cells: the main list, or the overflow list (led by the same "more" cell) while it is open. */
    private java.util.List<ControlDescriptor> r4Items() {
        java.util.List<ControlDescriptor> main = ControlLayoutConfig.resolve(Slot.R4, mode, orientation);
        if (!overflowOpen) return main;
        java.util.List<ControlDescriptor> out = new java.util.ArrayList<>();
        out.add(CameraControlRegistry.get("overflow"));
        for (String id : ControlLayoutConfig.overflow()) {
            ControlDescriptor d = CameraControlRegistry.get(id);
            if (d != null && d.visibleIn(mode)) out.add(d);
        }
        return out;
    }

    void refresh() {
        if (destroyed) return;
        r4.post(() -> {
            if (destroyed) return;
            syncMode();
            r4.bind(r4Items(), bindings);
            overlay.bind(ModeChipPolicy.filterOverlay(
                    ControlLayoutConfig.resolve(Slot.OVERLAY, mode, orientation), mode,
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.isHyperlapse(),
                    com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLab()
                            && com.particlesdevs.photoncamera.settings.PreferenceKeys.isVideoLabSlowMotion()), bindings);
            pinned.bind(ControlLayoutConfig.resolve(Slot.PINNED, mode, orientation), bindings);
        });
        // Cold start restores the saved mode before every chip's source is ready; render once more so no chip shows a stale value.
        r4.postDelayed(() -> { if (!destroyed) refreshStrips(); }, 800);
    }

    void destroy() {
        destroyed = true;
        if (pullPopup != null) pullPopup.dismiss();
        if (com.particlesdevs.photoncamera.capture.CaptureController.liveValuesListener == liveListener)
            com.particlesdevs.photoncamera.capture.CaptureController.liveValuesListener = null;
        if (popup != null) popup.dismiss();
        model.deleteObserver(observer);
    }
}
