package com.particlesdevs.photoncamera.processing.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;
import android.opengl.GLES31;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class GLBufferBindingTest {
    @Test public void explicitBindingDoesNotUseDriverObjectNameAsBindingIndex() {
        try (MockedStatic<GLES20> gl = mockStatic(GLES20.class);
             MockedStatic<GLES30> gl30 = mockStatic(GLES30.class);
             MockedStatic<GLCoreBlockProcessing> errors = mockStatic(GLCoreBlockProcessing.class)) {
            gl.when(() -> GLES20.glGenBuffers(eq(1), any(int[].class), eq(0)))
                    .thenAnswer(call -> { call.<int[]>getArgument(1)[0] = 42; return null; });
            try (GLBuffer buffer = new GLBuffer(3, new GLFormat(GLFormat.DataType.UNSIGNED_32),
                    GLES31.GL_DYNAMIC_DRAW, 0)) {
                assertEquals(42, buffer.mBufferID);
                assertEquals(12, buffer.byteSize);
                gl30.verify(() -> GLES30.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 0, 42));
                gl30.verify(() -> GLES30.glBindBufferBase(GLES31.GL_SHADER_STORAGE_BUFFER, 42, 42), never());
            }
        }
    }
}
