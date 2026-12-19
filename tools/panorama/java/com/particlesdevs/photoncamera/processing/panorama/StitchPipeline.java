package com.particlesdevs.photoncamera.processing.panorama;

import java.util.List;

/**
 * Orchestrates the offline full-resolution stitch over a native engine (OpenCV detail pipeline via JNI),
 * wiring stage progress, progressive preview and cancel into {@link PanoramaSession}.
 * Stage order and weights mirror tools/panorama/panorama_core/session.py.
 */
public final class StitchPipeline {
    /** Implemented by the JNI wrapper; each call must check {@link PanoramaSession#checkCancel()} internally for long loops. */
    public interface Engine {
        void features(List<String> frames, StageSink sink);          // SIFT/ORB on ~0.6 MP copies
        void matchAndHomography(StageSink sink);                      // BestOf2Nearest + RANSAC H, biggest component
        void bundleAdjust(StageSink sink);                            // ray BA + wave correction
        void exposureCompensation(StageSink sink);                    // gains (blocks) at seam scale
        void findSeams(StageSink sink);                               // DP / graph-cut at ~0.1 MP
        void blendTile(int tile, int tiles, StageSink sink);          // full-res multiband strip; may emit preview
        void encode(String outputPath, StageSink sink);               // strip-wise JPEG + EXIF + GPano
    }

    public interface StageSink {
        void progress(double fracWithinStage);
        void preview(Object lowResPreview);
    }

    public interface Listener {
        void onStage(String stage);
        void onPreview(Object preview);
    }

    private static final String[] STAGES = {"features", "match", "adjust", "exposure", "seams", "blend", "encode"};
    private static final double[] W = {0.15, 0.10, 0.10, 0.05, 0.10, 0.20, 0.05};

    private final PanoramaSession session;
    private final Engine engine;
    private final Listener listener;

    public StitchPipeline(PanoramaSession session, Engine engine, Listener listener) {
        this.session = session; this.engine = engine; this.listener = listener;
    }

    /** Runs on a worker thread. Returns true on DONE, false on cancel/failure (session state set accordingly). */
    public boolean run(List<String> frames, int tiles, String out) {
        try {
            for (int s = 0; s < STAGES.length; s++) {
                session.checkCancel();
                listener.onStage(STAGES[s]);
                final double base = cumulative(s), w = W[s] / 0.75;
                StageSink sink = new StageSink() {
                    public void progress(double f) { session.stitchProgress(base / 0.75 + w * Math.min(Math.max(f, 0), 1)); }
                    public void preview(Object p) { listener.onPreview(p); }
                };
                switch (s) {
                    case 0: engine.features(frames, sink); break;
                    case 1: engine.matchAndHomography(sink); break;
                    case 2: engine.bundleAdjust(sink); break;
                    case 3: engine.exposureCompensation(sink); break;
                    case 4: engine.findSeams(sink); break;
                    case 5:
                        for (int t = 0; t < tiles; t++) {
                            session.checkCancel();
                            final int tt = t;
                            engine.blendTile(t, tiles, new StageSink() {
                                public void progress(double f) { sink.progress((tt + f) / tiles); }
                                public void preview(Object p) { sink.preview(p); }
                            });
                            sink.progress((t + 1.0) / tiles);
                        }
                        break;
                    default: engine.encode(out, sink);
                }
                sink.progress(1.0);
            }
            session.complete();
            return session.state() == PanoramaSession.State.DONE;
        } catch (PanoramaSession.CancelledException c) {
            session.acknowledgeCancel();
            return false;
        } catch (RuntimeException e) {
            session.fail();
            return false;
        }
    }

    private static double cumulative(int s) { double c = 0; for (int i = 0; i < s; i++) c += W[i]; return c; }
}
