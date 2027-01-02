package com.particlesdevs.photoncamera.processing.opengl.postpipeline;

import android.hardware.camera2.CaptureResult;
import com.particlesdevs.photoncamera.util.Log;

import com.particlesdevs.photoncamera.processing.opengl.nodes.Node;
import com.particlesdevs.photoncamera.processing.ShotSettings;

public class Sharpen extends Node {
    public Sharpen(String rid) {
        super(rid, "Sharpening");
    }
    @Override
    public void Run() {
        float sharpnessLevel = (float) Math.sqrt((ShotSettings.captureResult().get(CaptureResult.SENSOR_SENSITIVITY)) * ShotSettings.isoMultiplier() - 50.) / 14.2f;
        sharpnessLevel = Math.max(0.5f, sharpnessLevel);
        sharpnessLevel = Math.min(1.5f, sharpnessLevel);
        Log.d("PostNode:" + Name, "sharpnessLevel:" + sharpnessLevel + " iso:" + ShotSettings.captureResult().get(CaptureResult.SENSOR_SENSITIVITY));
        glProg.setVar("size", 1.75f);
        glProg.setVar("strength", ShotSettings.sharpness());
        glProg.setTexture("InputBuffer", previousNode.WorkingTexture);
        WorkingTexture = basePipeline.getMain();
    }
}
