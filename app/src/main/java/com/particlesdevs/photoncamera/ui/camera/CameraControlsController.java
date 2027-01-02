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
    private final android.widget.TextView batteryBadge;
    private final android.content.BroadcastReceiver batteryReceiver;
    private final android.content.Context appContext;
    private final ControlSliderView slider;
    private final Observer observer = (o, arg) -> renderLive();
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
        if (com.particlesdevs.photoncamera.processing.encoder.HighSpeedGuard.slowMotionBlocked())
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
        float density = root.getResources().getDisplayMetrics().density;
        appContext = root.getContext().getApplicationContext();
        batteryBadge = new android.widget.TextView(root.getContext());
        batteryBadge.setTextColor(0xFFFFFFFF);
        batteryBadge.setTextSize(12);
        batteryBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        batteryBadge.setGravity(android.view.Gravity.CENTER);
        batteryBadge.setPadding(Math.round(6 * density), 0, Math.round(4 * density), 0);
        batteryBadge.setContentDescription("Battery");
        batteryReceiver = new android.content.BroadcastReceiver() {
            @Override public void onReceive(android.content.Context ctx, android.content.Intent intent) {
                updateBattery(intent);
            }
        };
        android.content.Intent sticky = appContext.registerReceiver(batteryReceiver,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) updateBattery(sticky);

        android.widget.LinearLayout overlayRow = new android.widget.LinearLayout(root.getContext());
        overlayRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        overlayRow.addView(overlay, new android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        overlayRow.addView(batteryBadge, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        overlayRow.addView(pinned, new android.widget.LinearLayout.LayoutParams(
                Math.round(112 * density), ViewGroup.LayoutParams.WRAP_CONTENT));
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
        // A manual adjustment updates the dial itself; don't rebuild the hidden strip and menus.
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
            }, () -> {
                popup = null;
                overlay.setSelectedId(null);
            });
            return;
        }
        if (b != null) b.activate();
        refresh();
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
    private View pullPanel;
    private android.widget.FrameLayout pullHost;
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
            @Override public void set(float v) { model.setCurrentFocusValue(v); slider.refresh(); }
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
            @Override public void set(float v) { cc.pullZoom(v); }
            @Override public long clockNanos(long now) { return cc.zoomPullClockNanos(); }
            @Override public void schedule(Runnable step) { cc.onNextZoomFrame(step); }
            @Override public String format(float v) { return String.format(java.util.Locale.US, "%.1fx", v); }
        };
    }

    /** The activity stays landscape, so the panel turns with the other controls. */
    void onUiRotation(int degrees) {
        if (pullPopup != null) turnPullPanel(degrees);
    }

    private void turnPullPanel(int degrees) {
        var size = (android.widget.FrameLayout.LayoutParams) pullPanel.getLayoutParams();
        boolean sideways = Math.abs(degrees % 180) == 90;
        pullPanel.setRotation(degrees);
        if (pullPopup.isShowing()) {
            pullPopup.update(sideways ? size.height : size.width, sideways ? size.width : size.height);
        } else {
            pullPopup.setWidth(sideways ? size.height : size.width);
            pullPopup.setHeight(sideways ? size.width : size.height);
        }
    }

    private void showPull(com.particlesdevs.photoncamera.ui.camera.pull.PullTarget t, View anchor) {
        if (pullPopup != null) pullPopup.dismiss();
        var settings = t.name().equals("zoom") ? zoomRamp : focusRamp;
        var panel = new com.particlesdevs.photoncamera.ui.camera.pull.RockerPullView(anchor.getContext(), t, settings,
                () -> { if (pullPopup != null) pullPopup.dismiss(); });
        int w = Math.round(296 * anchor.getResources().getDisplayMetrics().density);
        pullPanel = panel;
        pullHost = new android.widget.FrameLayout(anchor.getContext());
        pullHost.setClipChildren(false);
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        pullHost.addView(panel, new android.widget.FrameLayout.LayoutParams(
                w, panel.getMeasuredHeight(), android.view.Gravity.CENTER));
        pullPopup = new android.widget.PopupWindow(pullHost, w, panel.getMeasuredHeight(), true);
        turnPullPanel(fragment.uiRotationDegrees());
        pullPopup.setElevation(16f);
        pullPopup.setOnDismissListener(() -> pullPopup = null);
        View root = fragment.cameraFragmentBinding.getRoot();
        boolean land = root.getWidth() > root.getHeight();
        float dp = root.getResources().getDisplayMetrics().density;
        // Clear of the screen edge; the lens column stays usable for focus pulls.
        int rightMargin = Math.round(56 * dp);
        View bar = root.findViewById(R.id.lens_zoom_bar);
        if (!t.name().equals("zoom") && land) {
            rightMargin = Math.round(165 * dp);
            if (bar != null && bar.getWidth() > 0 && root.getWidth() > 0) {
                int[] loc = new int[2], rloc = new int[2];
                bar.getLocationInWindow(loc);
                root.getLocationInWindow(rloc);
                int barLeftFromRight = root.getWidth() - (loc[0] - rloc[0]);
                if (barLeftFromRight > 0 && barLeftFromRight < root.getWidth() - w) {
                    rightMargin = barLeftFromRight + Math.round(8 * dp);
                }
            }
        }
        int[] saved = com.particlesdevs.photoncamera.ui.camera.pull.PullSettings.position(
                anchor.getContext(), t.name());
        int[] at = saved != null ? saved : new int[]{rightMargin, 0};
        var popup = pullPopup;
        Runnable place = () -> {
            // Never off screen, whichever way the panel is turned.
            at[0] = Math.max(0, Math.min(at[0], root.getWidth() - popup.getWidth()));
            int slack = Math.max(0, (root.getHeight() - popup.getHeight()) / 2);
            at[1] = Math.max(-slack, Math.min(at[1], slack));
        };
        place.run();
        panel.setMover(new com.particlesdevs.photoncamera.ui.camera.pull.RockerPullView.Mover() {
            @Override public void moveBy(float dx, float dy) {
                at[0] -= Math.round(dx);
                at[1] += Math.round(dy);
                place.run();
                popup.update(at[0], at[1], popup.getWidth(), popup.getHeight());
            }
            @Override public void moved() {
                com.particlesdevs.photoncamera.ui.camera.pull.PullSettings.savePosition(
                        anchor.getContext(), t.name(), at[0], at[1]);
            }
        });
        popup.showAtLocation(root, android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL,
                at[0], at[1]);
    }

    /** Zoom pull button beside the shutter and R4 collapse toggle at the end of the lens bar. */
    private void installZoomMore(View root) {
        android.widget.LinearLayout bar = root.findViewById(R.id.lens_zoom_bar);
        if (bar == null) return;
        float dp = root.getResources().getDisplayMetrics().density;
        installPullButton(root);
        int px = Math.round(44 * dp);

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

    /** Takes the front-camera switch's place, under the thumb. */
    private void installPullButton(View root) {
        android.widget.FrameLayout slot = root.findViewById(R.id.camera_switch_container);
        View flip = root.findViewById(R.id.flip_camera_button);
        if (slot == null || flip == null) return;
        // A front camera remembered from an older version still needs the way back.
        var lenses = fragment.mCameraLensDataMap;
        var lens = lenses == null ? null : lenses.get(
                com.particlesdevs.photoncamera.settings.PreferenceKeys.getCameraID());
        if (lens != null && lens.getFacing()
                == android.hardware.camera2.CameraCharacteristics.LENS_FACING_FRONT) return;
        flip.setVisibility(View.GONE);
        float dp = root.getResources().getDisplayMetrics().density;
        android.widget.TextView pull = new android.widget.TextView(root.getContext());
        pull.setText("PULL");
        pull.setTextColor(0xFFFFFFFF);
        pull.setTextSize(13);
        pull.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        pull.setGravity(android.view.Gravity.CENTER);
        pull.setContentDescription("Zoom pull");
        android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
        ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ring.setStroke(Math.round(2 * dp), 0xFFFFFFFF);
        pull.setBackground(ring);
        pull.setOnClickListener(v -> showPull(zoomTarget(), v));
        slot.addView(pull, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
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
        slider.dismiss();
        r4.setVisibility(View.VISIBLE);
        r4.setSelectedId(null);
        if (was && onAdjusterChanged != null) onAdjusterChanged.run();
    }

    private final java.util.concurrent.atomic.AtomicBoolean renderQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private void renderLive() {
        if (!renderQueued.compareAndSet(false, true)) return;
        r4.postOnAnimation(() -> {
            renderQueued.set(false);
            if (!destroyed && openId == null && !r4Collapsed) r4.updateValues();
        });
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

    private final java.util.concurrent.atomic.AtomicBoolean refreshQueued = new java.util.concurrent.atomic.AtomicBoolean();
    void refresh() {
        if (destroyed) return;
        if (!refreshQueued.compareAndSet(false, true)) return;
        r4.post(() -> {
            refreshQueued.set(false);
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
    }

    private void updateBattery(android.content.Intent intent) {
        if (destroyed || intent == null) return;
        int level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return;
        int pct = Math.round(100f * level / scale);
        int status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
        String text = (charging ? "\u26A1" : "") + pct + "%";
        int color = pct <= 10 ? 0xFFFF453A : pct <= 20 ? 0xFFFFD60A : 0xFFFFFFFF;
        batteryBadge.post(() -> {
            if (destroyed) return;
            batteryBadge.setText(text);
            batteryBadge.setTextColor(color);
            batteryBadge.setContentDescription("Battery " + pct + " percent" + (charging ? ", charging" : ""));
        });
    }

    void destroy() {
        destroyed = true;
        try { appContext.unregisterReceiver(batteryReceiver); } catch (IllegalArgumentException ignored) {}
        if (pullPopup != null) pullPopup.dismiss();
        if (com.particlesdevs.photoncamera.capture.CaptureController.liveValuesListener == liveListener)
            com.particlesdevs.photoncamera.capture.CaptureController.liveValuesListener = null;
        if (popup != null) popup.dismiss();
        model.deleteObserver(observer);
    }
}
