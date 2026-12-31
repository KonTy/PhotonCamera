/*
 *
 *  PhotonCamera
 *  AuxButtonsLayout.java
 *  Copyright (C) 2020 - 2021  Vibhor
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 * /
 */

package com.particlesdevs.photoncamera.ui.camera.views;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.circularbarlib.util.Motion;
import com.particlesdevs.photoncamera.ui.camera.binding.CustomBinding;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.ui.camera.model.AuxButtonsModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * Container for multi-camera buttons.
 * <p>
 * This layout's functionality is dependent on {@link AuxButtonsModel} which is provided
 * through DataBinding {@link CustomBinding#setAuxButtonModel(AuxButtonsLayout, AuxButtonsModel)}.
 */
public class AuxButtonsLayout extends LinearLayout {

    /**
     * this map stores dynamically generated view-ids and corresponding camera-ids attached to that view(or button)
     * for functional purpose
     */
    private final HashMap<Integer, String> auxButtonsMap = new HashMap<>();

    private final LinearLayout.LayoutParams buttonParams;
    private AuxButtonListener auxButtonListener;
    private AuxButtonsModel auxButtonsModel;
    private boolean hiddenBySettings;
    private boolean verticalOrder;
    private String activeCameraId;
    /** Non-null while the highlight follows the zoom the user chose instead of the open camera id. */
    private java.util.function.Function<String, Float> zoomOf;
    private float zoomRatio;
    private String tappedId;
    private long tappedUntil;

public AuxButtonsLayout(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        int size = Math.round(48 * context.getResources().getDisplayMetrics().density);
        buttonParams = new LinearLayout.LayoutParams(size, size);

        // The layout editor runs this constructor but not the data-binding adapters,
        // so populate a few sample buttons so the host preview shows the aux palette.
        if (isInEditMode()) {
            addNewButton("0", "1x");
            addNewButton("1", "2x");
            addNewButton("2", "5x");
            setListenerAndSelected("0");
            updateVisibility();
        }
    }

    private static String getAuxButtonName(float zoomFactor) {
        return String.format(Locale.US, "%.1fx", zoomFactor).replace(".0", "");
    }

    public void setAuxButtonsModel(AuxButtonsModel auxButtonsModel) {
        this.auxButtonsModel = auxButtonsModel;
        auxButtonListener = auxButtonsModel.getAuxButtonListener();
    }

    public void setActiveId(String activeId) {
        activeCameraId = activeId;
        refresh(activeId);
    }

    /**
     * Sets the pill's reading order. Horizontal reads ascending zoom from left
     * to right (ultra-wide to tele); vertical reads tele at the top through
     * ultra-wide at the bottom, matching the pre-216133f2 vertical pill.
     */
    public void setVerticalOrder(boolean vertical) {
        if (verticalOrder == vertical) return;
        verticalOrder = vertical;
        if (activeCameraId != null) refresh(activeCameraId);
    }

    /**
     * In video one camera covers several lens buttons, and the sensor the HAL uses may differ
     * from the chosen zoom (a close subject keeps the main sensor at 3x). The highlight follows
     * the zoom; pass a null {@code ratioOf} to follow the open camera id again.
     */
    public void followZoom(float ratio, java.util.function.Function<String, Float> ratioOf) {
        zoomRatio = ratio;
        zoomOf = ratioOf;
        if (ratioOf == null) {
            tappedId = null;
            return;
        }
        String chosen = chosenByZoom();
        if (chosen != null) select(chosen);
    }

    private String chosenByZoom() {
        if (tappedId != null) {
            float target = zoomOf.apply(tappedId);
            if (Math.abs(zoomRatio - target) <= target * 0.02f
                    || android.os.SystemClock.uptimeMillis() > tappedUntil) tappedId = null;
            else return tappedId;
        }
        String best = null, lowest = null;
        float bestRatio = 0f, lowestRatio = Float.MAX_VALUE;
        for (String id : auxButtonsMap.values()) {
            float ratio = zoomOf.apply(id);
            if (!Float.isFinite(ratio)) continue;
            if (ratio < lowestRatio) {
                lowestRatio = ratio;
                lowest = id;
            }
            if (ratio <= zoomRatio * 1.02f && ratio > bestRatio) {
                bestRatio = ratio;
                best = id;
            }
        }
        return best != null ? best : lowest;
    }

    private void select(String cameraId) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            child.setSelected(cameraId.equals(auxButtonsMap.get(child.getId())));
        }
        setLockBadge(lockBadge);
    }

    private void refresh(String cameraId) {
        if (auxButtonsModel == null) return;
        List<CameraLensData> front = auxButtonsModel.getFrontCameras();
        List<CameraLensData> back = auxButtonsModel.getBackCameras();
        if (front == null || back == null) return;
        if (!isFront(cameraId, front))
            this.setAuxButtons(back, cameraId);
        else
            this.setAuxButtons(front, cameraId);
    }

    private boolean isFront(String cameraId, List<CameraLensData> frontCameras) {
        return frontCameras.stream().anyMatch(cameraLensData -> cameraLensData.getCameraId().equals(cameraId));
    }

    private void setAuxButtons(List<CameraLensData> cameraLensDataList, String activeId) {
        removeAllViews();
        auxButtonsMap.clear();
        List<CameraLensData> ordered = cameraLensDataList;
        if (verticalOrder) {
            ordered = new ArrayList<>(cameraLensDataList);
            Collections.reverse(ordered);
        }
        for (CameraLensData cameraLensData : ordered) {
            addNewButton(cameraLensData.getCameraId(), getAuxButtonName(cameraLensData.getZoomFactor()));
        }
        setListenerAndSelected(activeId);
        if (zoomOf != null) followZoom(zoomRatio, zoomOf);
        updateVisibility();
    }

    private void setListenerAndSelected(String activeId) {
        View.OnClickListener auxButtonListener = this::onAuxButtonClick;
        for (int i = 0; i < getChildCount(); i++) {
            View button = getChildAt(i);
            button.setOnClickListener(auxButtonListener);
            button.setOnLongClickListener(this::onAuxButtonLongClick);
            if (activeId.equals(auxButtonsMap.get(button.getId())))
                button.setSelected(true);
        }
    }

    private void updateVisibility() {
        boolean onlyCurrentLens = getChildCount() == 1
                && activeCameraId != null
                && activeCameraId.equals(auxButtonsMap.get(getChildAt(0).getId()));
        setVisibility(hiddenBySettings || getChildCount() == 0 || onlyCurrentLens
                ? View.INVISIBLE : View.VISIBLE);
    }

    public void setAuxButtonsHidden(boolean hidden) {
        hiddenBySettings = hidden;
        if (hidden) {
            animate().setDuration(Motion.durationShort4(getContext()))
                    .setInterpolator(Motion.emphasizedDecelerate(getContext()))
                    .alpha(0).scaleX(0).scaleY(0)
                    .withEndAction(() -> setVisibility(View.INVISIBLE)).start();
        } else {
            updateVisibility();
            animate().setDuration(Motion.durationShort4(getContext()))
                    .setInterpolator(Motion.emphasized(getContext()))
                    .alpha(1).scaleX(1).scaleY(1).start();
        }
    }

    private Runnable longPressListener;
    private boolean lockBadge;

    /** Long-press on the active lens button runs this (zoom-lock toggle). */
    public void setLongPressListener(Runnable listener) {
        longPressListener = listener;
    }

    /** Draws an opaque lock badge on the active lens button only while the zoom is locked. */
    public void setLockBadge(boolean locked) {
        lockBadge = locked;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!(child instanceof Button)) continue;
            android.graphics.drawable.Drawable d = null;
            if (locked && child.isSelected()) {
                d = androidx.core.content.ContextCompat.getDrawable(getContext(), R.drawable.ic_zoom_lock);
                if (d != null) {
                    int size = Math.round(12 * getResources().getDisplayMetrics().density);
                    d = d.mutate();
                    d.setBounds(0, 0, size, size);
                }
            }
            ((Button) child).setCompoundDrawablesRelative(null, null, d, null);
        }
    }

    private boolean onAuxButtonLongClick(View view) {
        if (!view.isSelected() || longPressListener == null) return false;
        longPressListener.run();
        return true;
    }

    private void onAuxButtonClick(View view) {
        if (auxButtonsModel == null || !auxButtonsModel.isEnabled()
                || auxButtonListener == null) return;
        String cameraId = auxButtonsMap.get(view.getId());
        if (cameraId == null || !auxButtonListener.onAuxButtonClicked(cameraId)) return;
        if (zoomOf != null) {
            tappedId = cameraId;
            tappedUntil = android.os.SystemClock.uptimeMillis() + 3000;
        }
        select(cameraId);
    }

    private void addNewButton(String cameraId, String buttonText) {
        Button b = new Button(getContext()) {
            @Override public void setSelected(boolean selected) {
                super.setSelected(selected);
                setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            }
        };
        b.setLayoutParams(buttonParams);
        b.setText(buttonText);
        b.setTextAppearance(R.style.AuxButtonText);
        b.setTextColor(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_selected}, {}}, new int[]{com.particlesdevs.photoncamera.ui.camera.controls.ControlStripView.MANUAL,
                        android.graphics.Color.WHITE}));
        b.setPadding(0, 0, 0, 0);
        b.setBackground(null);
        b.setStateListAnimator(null);
        b.setTransformationMethod(null);
        int buttonId = View.generateViewId();
        b.setId(buttonId);
        this.auxButtonsMap.put(buttonId, cameraId);
        addView(b);
    }

    public interface AuxButtonListener {
        /** Acceptance for dispatch, not proof that the HAL route changed. */
        boolean onAuxButtonClicked(String cameraId);
    }
}
