package com.particlesdevs.photoncamera.processing.opengl.postpipeline;

import android.hardware.camera2.CaptureResult;
import com.particlesdevs.photoncamera.util.Log;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.processing.opengl.nodes.Node;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.processing.ShotSettings;

public class ContrastLimitedSharpening extends Node {

    public ContrastLimitedSharpening() {
        super("", "Sharpening");
    }

    @Override
    public void Compile() {
    }

    float sharpSize = 0.9f;
    @Override
    public void Run() {
        sharpSize = getTuning("SharpSize", sharpSize);
        glProg.useAssetProgram("lsharpening");
        float sharpnessLevel = (float) Math.sqrt((ShotSettings.captureResult().get(CaptureResult.SENSOR_SENSITIVITY)) * IsoExpoSelector.getMPY() - 50.) / 14.2f;
        sharpnessLevel = Math.max(0.5f, sharpnessLevel);
        sharpnessLevel = Math.min(1.5f, sharpnessLevel);
        Log.d("PostNode:" + Name, "sharpnessLevel:" + sharpnessLevel + " iso:" + ShotSettings.captureResult().get(CaptureResult.SENSOR_SENSITIVITY));
        glProg.setVar("size", sharpSize);
        glProg.setVar("strength", PreferenceKeys.getSharpnessValue());
        glProg.setTexture("InputBuffer", previousNode.WorkingTexture);
        WorkingTexture = basePipeline.getMain();
        glProg.drawBlocks(WorkingTexture);
        glProg.closed = true;
    }
}
