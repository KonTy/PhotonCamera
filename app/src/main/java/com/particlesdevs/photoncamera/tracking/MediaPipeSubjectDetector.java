package com.particlesdevs.photoncamera.tracking;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.graphics.RectF;

import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.framework.image.MPImage;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.NormalizedKeypoint;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector;
import com.google.mediapipe.tasks.vision.facedetector.FaceDetectorResult;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector;
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetectorResult;
import com.particlesdevs.photoncamera.control.AppearanceHistogram;

import java.util.ArrayList;
import java.util.List;

/**
 * On-device face (with eye keypoints) and person detection, MediaPipe Tasks (Apache-2.0), no Play
 * Services. Call {@link #detect} from one background thread; it is not thread safe.
 */
public final class MediaPipeSubjectDetector implements AutoCloseable {
    private static final String FACE_MODEL = "tracking/blaze_face_short_range.tflite";
    private static final String PERSON_MODEL = "tracking/efficientdet_lite0.tflite";

    private final FaceDetector faces;
    private final ObjectDetector persons;

    public MediaPipeSubjectDetector(Context context) {
        faces = FaceDetector.createFromOptions(context, FaceDetector.FaceDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(FACE_MODEL).build())
                .setRunningMode(RunningMode.IMAGE).setMinDetectionConfidence(0.2f).build());
        persons = ObjectDetector.createFromOptions(context, ObjectDetector.ObjectDetectorOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(PERSON_MODEL).build())
                .setRunningMode(RunningMode.IMAGE).setCategoryAllowlist(java.util.Collections.singletonList("person"))
                .setScoreThreshold(0.2f).setMaxResults(6).build());
    }

    /** Detect faces and people in an upright ARGB bitmap; boxes come back normalised to its size. */
    public List<Detection> detect(Bitmap bmp) {
        List<Detection> out = new ArrayList<>();
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        MPImage img = new BitmapImageBuilder(bmp).build();
        FaceDetectorResult fr = faces.detect(img);
        for (com.google.mediapipe.tasks.components.containers.Detection d : fr.detections()) {
            Box b = norm(d.boundingBox(), w, h);
            if (!b.valid()) continue;
            float score = score(d.categories());
            double[] l = null, r = null;
            if (d.keypoints().isPresent() && d.keypoints().get().size() >= 2) {
                List<NormalizedKeypoint> k = d.keypoints().get();
                double[] e0 = {k.get(0).x(), k.get(0).y()}, e1 = {k.get(1).x(), k.get(1).y()};
                l = e0[0] <= e1[0] ? e0 : e1;
                r = e0[0] <= e1[0] ? e1 : e0;
            }
            out.add(new Detection(Detection.Kind.FACE, b, score, l, r, embed(px, w, h, b, true)));
        }
        ObjectDetectorResult pr = persons.detect(img);
        for (com.google.mediapipe.tasks.components.containers.Detection d : pr.detections()) {
            Box b = norm(d.boundingBox(), w, h);
            if (!b.valid()) continue;
            out.add(new Detection(Detection.Kind.PERSON, b, score(d.categories()), null, null,
                    embed(px, w, h, b, false)));
        }
        return out;
    }

    private static float score(List<Category> c) { return c.isEmpty() ? 0f : c.get(0).score(); }

    private static Box norm(RectF r, int w, int h) {
        return new Box(clamp(r.left / w), clamp(r.top / h), clamp(r.right / w), clamp(r.bottom / h));
    }

    private static double clamp(double v) { return Math.max(0, Math.min(1, v)); }

    /** Pseudo face rect for person boxes: the top fifth of the body, centred, like a head. */
    private static float[] embed(int[] px, int w, int h, Box b, boolean face) {
        float l = (float) (b.left * w), t = (float) (b.top * h), r = (float) (b.right * w), bt = (float) (b.bottom * h);
        float[] rect;
        if (face) rect = new float[]{l, t, r, bt};
        else {
            float side = Math.min(r - l, (bt - t) * 0.2f);
            float cx = (l + r) / 2;
            rect = new float[]{cx - side / 2, t, cx + side / 2, t + side};
        }
        return AppearanceHistogram.compute(px, w, h, rect);
    }

    @Override public void close() {
        faces.close();
        persons.close();
    }
}
