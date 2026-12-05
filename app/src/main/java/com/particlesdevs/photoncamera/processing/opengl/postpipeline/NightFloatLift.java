package com.particlesdevs.photoncamera.processing.opengl.postpipeline;

import com.particlesdevs.photoncamera.processing.opengl.nodes.Node;
import com.particlesdevs.photoncamera.processing.opengl.scripts.GLHistogram;
import com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy;
import com.particlesdevs.photoncamera.util.Log;

/**
 * Night brightening in the float pipeline: measures the real tone-mapped mean
 * of the Initial output (a 256-bin histogram of the encoded FP16 image), solves
 * a gamma against that measurement and applies it before 8-bit quantisation,
 * so the post-render 8-bit lift has nothing left to spread across codes.
 */
public class NightFloatLift extends Node {
    public NightFloatLift() {
        super("", "NightFloatLift");
    }

    @Override
    public void Compile() {
    }

    @Override
    public int halo() {
        return 0;
    }

    @Override
    public void Run() {
        int[][] hist;
        GLHistogram histogram = new GLHistogram(glProg, NightHandheldPolicy.MEASURE_BINS);
        histogram.Rc = true;
        histogram.Gc = true;
        histogram.Bc = true;
        histogram.Ac = false;
        try {
            hist = histogram.Compute(previousNode.WorkingTexture);
        } finally {
            histogram.close();
        }
        double before = NightHandheldPolicy.measuredLuma(hist, 1.0f);
        float gamma = NightHandheldPolicy.measuredGamma(hist);
        double after = NightHandheldPolicy.measuredLuma(hist, gamma);
        NightHandheldPolicy.lastFloatLiftGamma = gamma;
        NightHandheldPolicy.lastStageMeans = String.format(java.util.Locale.US, "initial:%.1f,lifted:%.1f", before, after);
        Log.d(Name, "Measured Night lift: gamma=" + gamma + " meanBefore=" + before + " meanAfter=" + after
                + " predicted=" + NightHandheldPolicy.lastPredictedMean);
        if (gamma >= 0.995f) {
            WorkingTexture = previousNode.WorkingTexture;
            return;
        }
        glProg.useAssetProgram("NightLift/nightlift");
        glProg.setTexture("InputBuffer", previousNode.WorkingTexture);
        glProg.setVar("liftGamma", gamma);
        WorkingTexture = basePipeline.getMain();
        glProg.drawBlocks(WorkingTexture);
        glProg.closed = true;
    }
}
