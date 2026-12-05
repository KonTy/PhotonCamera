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
        float[] black = NightHandheldPolicy.floatBlack(hist);
        int[][] sub = NightHandheldPolicy.subtractBlack(hist, black);
        double before = NightHandheldPolicy.measuredLuma(hist, 1.0f);
        float gamma = NightHandheldPolicy.measuredGamma(sub);
        float stretch = NightHandheldPolicy.floatStretch(sub, gamma);
        double after = NightHandheldPolicy.measuredLuma(sub, gamma) * stretch;
        NightHandheldPolicy.lastFloatLiftGamma = gamma;
        NightHandheldPolicy.lastStageMeans = String.format(java.util.Locale.US,
                "initial:%.1f,lifted:%.1f floatBlack=%.3f/%.3f/%.3f floatWhite=%.2f", before, after,
                black[0], black[1], black[2], stretch);
        Log.d(Name, "Measured Night lift: gamma=" + gamma + " stretch=" + stretch + " meanBefore=" + before
                + " meanAfter=" + after + " " + NightHandheldPolicy.lastStageMeans);
        if (gamma >= 0.995f && stretch <= 1.005f && black[0] + black[1] + black[2] < 0.003f) {
            WorkingTexture = previousNode.WorkingTexture;
            return;
        }
        glProg.useAssetProgram("NightLift/nightlift");
        glProg.setTexture("InputBuffer", previousNode.WorkingTexture);
        glProg.setVar("liftGamma", gamma);
        glProg.setVar("blackPoint", black[0], black[1], black[2]);
        glProg.setVar("whiteStretch", stretch);
        WorkingTexture = basePipeline.getMain();
        glProg.drawBlocks(WorkingTexture);
        glProg.closed = true;
    }
}
