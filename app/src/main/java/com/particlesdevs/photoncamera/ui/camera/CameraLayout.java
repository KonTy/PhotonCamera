package com.particlesdevs.photoncamera.ui.camera;

import static androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET;

import android.content.Context;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.ui.camera.binding.CustomBinding;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Reflows the existing camera controls without replacing views or their camera/recording owners. */
public class CameraLayout extends ConstraintLayout {
    private final Map<View, LayoutParams> portraitParams = new LinkedHashMap<>();
    private final Map<View, String> savedAspects = new LinkedHashMap<>();
    private boolean landscapeLayout;
    private Insets safeInsets = Insets.NONE;
    private int portraitSideItems;
    private Consumer<Boolean> orientationLayoutChanged;
    private final QuickControlsViewport quickControlsViewport = new QuickControlsViewport();
    private final Map<View, Integer> intervalAccessibility = new LinkedHashMap<>();
    private boolean intervalInputLocked, intervalShutterGesture;

    public CameraLayout(@NonNull Context context) {
        super(context);
    }

    public CameraLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public CameraLayout(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void rememberAspect(View view, String ratio) {
        savedAspects.put(view, ratio);
    }

    public void setOrientationLayoutChanged(@Nullable Consumer<Boolean> listener) {
        orientationLayoutChanged = listener;
        if (listener != null) listener.accept(landscapeLayout);
    }

    public void rememberPortraitContainerAnchor(int topToTop, int topToBottom) {
        LayoutParams portrait = portraitParams.get(findViewById(R.id.camera_container));
        if (portrait != null) {
            portrait.topToTop = topToTop;
            portrait.topToBottom = topToBottom;
        }
    }

    public boolean isLandscapeLayout() {
        return landscapeLayout;
    }

    boolean syncQuickControlsViewport() {
        return quickControlsViewport.update(this);
    }

    void setIntervalCaptureInputLocked(boolean locked) {
        if (intervalInputLocked == locked) return;
        cancelIntervalGesture();
        intervalInputLocked = locked;
        View shutter = findViewById(R.id.shutter_button);
        if (locked) {
            hideIntervalSiblings(this, shutter);
            if (shutter != null) shutter.requestFocus();
        } else {
            for (Map.Entry<View, Integer> entry : intervalAccessibility.entrySet())
                entry.getKey().setImportantForAccessibility(entry.getValue());
            intervalAccessibility.clear();
        }
    }

    private void hideIntervalSiblings(ViewGroup parent, View shutter) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child == shutter) continue;
            if (shutter != null && child instanceof ViewGroup
                    && child.findViewById(R.id.shutter_button) == shutter) {
                hideIntervalSiblings((ViewGroup) child, shutter);
            } else {
                intervalAccessibility.put(child, child.getImportantForAccessibility());
                child.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            }
        }
    }

    private void cancelIntervalGesture() {
        long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try { super.dispatchTouchEvent(cancel); }
        finally { cancel.recycle(); }
        intervalShutterGesture = false;
    }

    private View dismissTarget;
    private Runnable dismissAction;
    private boolean swallowingDismissTap;

    private java.util.function.BooleanSupplier recording;

    /** Outside taps close the slider. Only an active recording's Stop also receives the gesture. */
    public void setOutsideDismiss(View target, Runnable action, java.util.function.BooleanSupplier recording) {
        dismissTarget = target;
        dismissAction = action;
        this.recording = recording;
    }

    private final Rect dismissRect = new Rect();
    private final int[] dismissLoc = new int[2];

    private boolean hitInScreen(View v, float rawX, float rawY) {
        if (v == null || v.getVisibility() != VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) return false;
        v.getLocationOnScreen(dismissLoc);
        dismissRect.set(dismissLoc[0], dismissLoc[1], dismissLoc[0] + v.getWidth(), dismissLoc[1] + v.getHeight());
        return dismissRect.contains((int) rawX, (int) rawY);
    }

    private boolean consumeOutsideTap(MotionEvent event) {
        int a = event.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            swallowingDismissTap = false;
            if (dismissTarget != null && dismissAction != null && dismissTarget.getVisibility() == VISIBLE) {
                boolean inside = hitInScreen(dismissTarget, event.getRawX(), event.getRawY());
                if (!inside) {
                    View stop = recording != null && recording.getAsBoolean() ? findViewById(R.id.shutter_button) : null;
                    swallowingDismissTap = !(stop != null && stop.isEnabled() && stop.isClickable()
                            && hitInScreen(stop, event.getRawX(), event.getRawY()));
                    dismissAction.run();
                }
            }
        }
        boolean swallow = swallowingDismissTap;
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) swallowingDismissTap = false;
        return swallow;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (consumeOutsideTap(event)) return true;
        if (!intervalInputLocked) return super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            View shutter = findViewById(R.id.shutter_button);
            Rect bounds = new Rect();
            intervalShutterGesture = shutter != null && shutter.isEnabled() && shutter.isClickable()
                    && shutter.getGlobalVisibleRect(bounds)
                    && bounds.contains((int) event.getRawX(), (int) event.getRawY());
        }
        if (!intervalShutterGesture) return true;
        if (event.getPointerCount() > 1) {
            cancelIntervalGesture();
            return true;
        }
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
            safeInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars()
                    | WindowInsetsCompat.Type.displayCutout());
            applySafeInsets();
            return landscapeLayout ? new WindowInsetsCompat.Builder(insets)
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.NONE).build() : insets;
        });
        if (isInEditMode()) CameraFragment.preparePreviewLayout(this);
    }

    private void applySafeInsets() {
        // Keep the root edge-to-edge; individual controls account for system insets.
        setPadding(0, 0, 0, 0);
        if (!landscapeLayout) return;
        int right = Math.max(safeInsets.right, 0), bottom = Math.max(safeInsets.bottom, 0);
        View bar = findViewById(R.id.layout_bottombar);
        View lens = findViewById(R.id.lens_zoom_bar);
        View r4 = findViewById(R.id.controls_r4_host);
        if (bar == null || lens == null || r4 == null) return;
        LayoutParams barParams = (LayoutParams) bar.getLayoutParams();
        barParams.rightMargin = right;
        barParams.bottomMargin = bottom;
        bar.setLayoutParams(barParams);
        for (View column : new View[]{lens, r4}) {
            LayoutParams params = (LayoutParams) column.getLayoutParams();
            params.bottomMargin = bottom;
            column.setLayoutParams(params);
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        boolean landscape = MeasureSpec.getSize(widthSpec) > MeasureSpec.getSize(heightSpec);
        if (landscape != landscapeLayout && findViewById(R.id.camera_container) != null) {
            landscapeLayout = landscape;
            if (landscape) arrangeLandscape(MeasureSpec.getSize(heightSpec));
            else {
                for (Map.Entry<View, LayoutParams> entry : portraitParams.entrySet()) {
                    if (savedAspects.containsKey(entry.getKey())) {
                        entry.getValue().dimensionRatio = savedAspects.get(entry.getKey());
                    }
                    entry.getKey().setLayoutParams(entry.getValue());
                }
                portraitParams.clear();
                HorizontalPicker picker = findViewById(R.id.mode_picker_view);
                picker.setSideItems(portraitSideItems);
                View modeBox = findViewById(R.id.mode_switcher);
                modeBox.setRotation(0);
                modeBox.setTranslationX(0);
                CustomBinding.adjustTopBar(findViewById(R.id.layout_topbar),
                        (float) Math.max(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec))
                                / Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec)));
            }
            applySafeInsets();
            if (orientationLayoutChanged != null) orientationLayoutChanged.accept(landscape);
            ViewCompat.requestApplyInsets(this);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (landscapeLayout) placeModeStrip();
    }

    /** Pins the rotated mode list's centre 24dp inside the bottom bar's right edge, wherever the bar landed. */
    private void placeModeStrip() {
        View modeBox = findViewById(R.id.mode_switcher), bar = findViewById(R.id.layout_bottombar);
        if (modeBox == null || bar == null || modeBox.getWidth() == 0) return;
        int length = ((View) modeBox.getParent()).getHeight();
        if (length > 0 && modeBox.getWidth() != length) {
            // The rotated list spans the whole control column, edge to edge.
            LayoutParams params = (LayoutParams) modeBox.getLayoutParams();
            params.width = length;
            modeBox.setPivotX(length / 2f);
            modeBox.setLayoutParams(params);
            return;
        }
        float center = modeBox.getLeft() + modeBox.getWidth() / 2f;
        for (View v = (View) modeBox.getParent(); v != null && v != this; v = (View) v.getParent()) {
            center += v.getLeft();
        }
        float translation = bar.getRight() - dp(24) - center;
        if (Math.abs(modeBox.getTranslationX() - translation) > 0.5f) modeBox.setTranslationX(translation);
    }

    private LayoutParams edit(View view) {
        LayoutParams original = (LayoutParams) view.getLayoutParams();
        portraitParams.put(view, new LayoutParams(original));
        LayoutParams changed = new LayoutParams(original);
        view.setLayoutParams(changed);
        return changed;
    }

    private LayoutParams edit(int id) {
        return edit(findViewById(id));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    /** The mode strip owns the right-most column; the shutter column sits left of it with a clear gap. */
    private static final int MODE_COLUMN_DP = 52;
    private static final int SHUTTER_GAP_DP = 24;

    /** Shutter column width: shutter + gap + mode column; the lens bar sits flush against it. */
    private int barWidthPx() {
        return Math.round(getResources().getDimension(R.dimen.shutter_button_size))
                + dp(MODE_COLUMN_DP + SHUTTER_GAP_DP);
    }

    private void arrangeLandscape(int screenHeight) {
        HorizontalPicker picker = findViewById(R.id.mode_picker_view);
        portraitSideItems = picker.getSideItems();
        picker.setSideItems(2);
        LayoutParams top = edit(R.id.layout_topbar);
        top.topMargin = 0;
        LayoutParams container = edit(R.id.camera_container);
        // Fit the whole image in the space below the chips, rather than covering its top.
        container.topToTop = UNSET;
        container.topToBottom = R.id.controls_overlay_host;
        container.topMargin = 0;
        LayoutParams bar = edit(R.id.layout_bottombar);
        bar.width = barWidthPx();
        bar.height = 0;
        bar.startToStart = UNSET;
        bar.topToBottom = UNSET;
        bar.topToTop = LayoutParams.PARENT_ID;
        bar.setMarginStart(0);

        LayoutParams finderFrame = edit(R.id.viewfinder_frame);
        finderFrame.horizontalBias = 0f;
        for (int id : new int[]{R.id.layout_viewfinder, R.id.dummy_reference_view}) {
            LayoutParams frame = edit(id);
            frame.dimensionRatio = null;
            frame.width = frame.height = 0;
            frame.endToEnd = UNSET;
            frame.endToStart = R.id.layout_bottombar;
            frame.bottomToBottom = LayoutParams.PARENT_ID;
            frame.baselineToBottom = UNSET;
        }
        for (int id : new int[]{R.id.manual_mode, R.id.settings_bar, R.id.open_close_manual}) {
            LayoutParams panel = edit(id);
            panel.bottomToTop = UNSET;
            panel.bottomToBottom = LayoutParams.PARENT_ID;
            panel.endToEnd = UNSET;
            panel.endToStart = R.id.layout_bottombar;
        }
        // Columns from the bottom bar's edge inward: shutter column, lens column, R4 column (the adjuster replaces it in place).
        LayoutParams lens = edit(R.id.lens_zoom_bar);
        lens.width = LayoutParams.WRAP_CONTENT;
        lens.height = 0;
        lens.topToTop = LayoutParams.PARENT_ID;
        lens.bottomToTop = UNSET;
        lens.bottomToBottom = LayoutParams.PARENT_ID;
        lens.startToStart = UNSET;
        lens.endToEnd = UNSET;
        lens.endToStart = R.id.layout_bottombar;
        LayoutParams r4 = edit(R.id.controls_r4_host);
        r4.width = LayoutParams.WRAP_CONTENT;
        r4.height = 0;
        r4.topToTop = LayoutParams.PARENT_ID;
        r4.bottomToTop = UNSET;
        r4.bottomToBottom = LayoutParams.PARENT_ID;
        r4.startToStart = UNSET;
        r4.endToEnd = UNSET;
        r4.endToStart = R.id.lens_zoom_bar;

        ViewGroup barRoot = findViewById(R.id.layout_bottombar);
        ViewGroup stack = (ViewGroup) barRoot.getChildAt(0);
        LayoutParams stackParams = edit(stack);
        stackParams.width = barWidthPx();
        stackParams.height = 0;
        stackParams.horizontalBias = 0f;
        stackParams.startToStart = stackParams.endToEnd = LayoutParams.PARENT_ID;
        stackParams.setMarginStart(0);
        stackParams.setMarginEnd(0);
        stackParams.leftMargin = stackParams.rightMargin = 0;
        LayoutParams buttonParams = edit(R.id.bottom_buttons);
        buttonParams.height = 0;
        buttonParams.topMargin = 0;
        buttonParams.bottomToTop = UNSET;
        buttonParams.bottomToBottom = LayoutParams.PARENT_ID;
        LayoutParams modes = edit(R.id.mode_switcher);
        // Rotated 270 degrees so the scrolling picker becomes a vertical list on the far-right edge.
        int listLength = Math.max(dp(160), screenHeight - dp(200));
        modes.width = listLength;
        modes.height = dp(48);
        modes.topMargin = modes.bottomMargin = 0;
        modes.startToStart = LayoutParams.PARENT_ID;
        modes.endToEnd = UNSET;
        modes.topToBottom = UNSET;
        modes.topToTop = LayoutParams.PARENT_ID;
        modes.bottomToBottom = LayoutParams.PARENT_ID;
        modes.horizontalBias = 0f;
        View modeBox = findViewById(R.id.mode_switcher);
        modeBox.setPivotX(listLength / 2f);
        modeBox.setPivotY(dp(24));
        modeBox.setRotation(270);
        modeBox.setTranslationX(barWidthPx() - dp(28) - listLength / 2f);
        int[] controls = {R.id.camera_switch_container, R.id.shutter_button_container, R.id.galery_button_container};
        for (int index = 0; index < controls.length; index++) {
            LayoutParams control = edit(controls[index]);
            control.height = control.width;
            control.dimensionRatio = null;
            control.startToEnd = control.endToStart = UNSET;
            control.startToStart = control.endToEnd = LayoutParams.PARENT_ID;
            control.topToTop = index == 0 ? LayoutParams.PARENT_ID : UNSET;
            control.topToBottom = index == 0 ? UNSET : controls[index - 1];
            control.bottomToBottom = index == controls.length - 1 ? LayoutParams.PARENT_ID : UNSET;
            control.bottomToTop = index == controls.length - 1 ? UNSET : controls[index + 1];
            control.verticalChainStyle = LayoutParams.CHAIN_SPREAD;
            control.setMarginEnd(dp(MODE_COLUMN_DP));
        }
    }
}
