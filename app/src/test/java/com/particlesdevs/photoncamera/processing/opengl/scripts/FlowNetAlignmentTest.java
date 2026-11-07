package com.particlesdevs.photoncamera.processing.opengl.scripts;

import com.particlesdevs.photoncamera.processing.opengl.GLTexture;
import org.junit.Test;
import java.lang.reflect.Field;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class FlowNetAlignmentTest {
    private static void setScale(FlowNetAlignment alignment, String name) throws Exception {
        Field field = FlowNetAlignment.class.getDeclaredField(name);
        field.setAccessible(true);
        field.setFloat(alignment, 1);
    }

    @Test public void successFailureSuccessCannotReuseStaleVectorsOrSuccessToken() throws Exception {
        FlowNetAlignment alignment = new FlowNetAlignment(null, new ArrayList<>(), null, null, null, 0);
        setScale(alignment, "scaleX");
        setScale(alignment, "scaleY");
        alignment.flowTex = mock(GLTexture.class);
        ArrayList<float[]> uploads = new ArrayList<>();
        doAnswer(call -> {
            FloatBuffer input = call.getArgument(0);
            float[] data = new float[input.remaining()];
            input.duplicate().get(data);
            uploads.add(data);
            return null;
        }).when(alignment.flowTex).loadData(any(FloatBuffer.class));
        float[] vectors = new float[FlowNetAlignment.FLOW_W * FlowNetAlignment.FLOW_H * 2];
        java.util.Arrays.fill(vectors, 2);
        assertTrue(alignment.uploadFlow(FloatBuffer.wrap(vectors), 1));
        assertTrue(alignment.succeededFor(1));
        alignment.computeFlow(2);
        assertFalse(alignment.succeededFor(1));
        assertFalse(alignment.succeededFor(2));
        assertEquals(2, uploads.size());
        assertEquals(2, uploads.get(0)[0], 0);
        assertEquals(0, uploads.get(1)[0], 0);
        assertTrue(alignment.uploadFlow(FloatBuffer.wrap(vectors), 3));
        assertTrue(alignment.succeededFor(3));
        vectors[0] = Float.NaN;
        assertFalse(alignment.uploadFlow(FloatBuffer.wrap(vectors), 4));
        assertFalse(alignment.succeededFor(3));
        assertFalse(alignment.succeededFor(4));
        assertEquals(4, uploads.size());
        for (int i = 0; i < uploads.get(3).length; i++) {
            assertEquals(i % 4 == 3 ? 1 : 0, uploads.get(3)[i], 0);
        }
        assertFalse(alignment.uploadFlow(FloatBuffer.allocate(2), 5));
        assertFalse(alignment.succeededFor(5));
    }
}
