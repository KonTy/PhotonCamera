package com.particlesdevs.photoncamera.processing.opengl;

import android.app.Application;
import android.graphics.Point;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.util.FileManager;
import com.particlesdevs.photoncamera.util.Log;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Properties;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class OptionalTuningFileTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File originalTuningDirectory;
    private MockedStatic<Log> logging;

    @Before public void setup() {
        originalTuningDirectory = FileManager.sPHOTON_TUNING_DIR;
        FileManager.sPHOTON_TUNING_DIR = temporary.getRoot();
        logging = mockStatic(Log.class);
    }

    @After public void close() {
        FileManager.sPHOTON_TUNING_DIR = originalTuningDirectory;
        logging.close();
    }

    @Test public void policyCoversAllModernBuildsButPreservesOlderAndroid() {
        for (int sdk : new int[]{30, 33, 36}) {
            assertTrue(GLBasePipeline.usesOptionalTuningFile(sdk));
        }
        for (int sdk : new int[]{26, 28, 29}) {
            assertFalse(GLBasePipeline.usesOptionalTuningFile(sdk));
        }
    }

    @Test public void canonicalConstructorsDoNotCreateMissingPublicTuningFile() {
        assertEquals("debug", BuildConfig.BUILD_TYPE);
        GLBasePipeline pipeline = new GLBasePipeline("Node");
        GLOneScript script = script();
        assertEquals(7, pipeline.getTuning("Value", 7));
        assertEquals(7, script.getTuning("Value", 7));
        assertArrayEquals(new String[0], temporary.getRoot().list());
        logging.verify(() -> Log.i(eq("PostPipeline"), contains("Optional PhotonCameraTuning.ini absent")));
        logging.verify(() -> Log.i(eq("GLOneScript"), contains("Optional PhotonCameraTuning.ini absent")));
        logging.verify(() -> Log.e(anyString(), anyString()), never());
    }

    @Test public void canonicalConstructorsBothHonorReadableCustomTuningWithoutChangingIt() throws Exception {
        File file = temporary.newFile("PhotonCameraTuning.ini");
        byte[] content = "Node_Value=42\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file.toPath(), content);
        assertEquals(42, new GLBasePipeline("Node").getTuning("Value", 7));
        assertEquals(42, script().getTuning("Value", 7));
        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
        logging.verify(() -> Log.e(anyString(), anyString()), never());
    }

    @Test public void canonicalConstructorsReportPresentUnreadableInputAsError() throws Exception {
        File directory = temporary.newFolder("PhotonCameraTuning.ini");
        assertEquals(7, new GLBasePipeline("Node").getTuning("Value", 7));
        assertEquals(7, script().getTuning("Value", 7));
        assertTrue(directory.isDirectory());
        assertBothErrors();
        logging.verify(() -> Log.i(anyString(), contains("absent")), never());
    }

    @Test public void canonicalConstructorsReportMalformedInputAsErrorAndPreserveBytes() throws Exception {
        File file = temporary.newFile("PhotonCameraTuning.ini");
        byte[] content = "Node_Value=\\uINVALID\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file.toPath(), content);
        new GLBasePipeline("Node");
        script();
        assertBothErrors();
        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
        logging.verify(() -> Log.i(anyString(), contains("absent")), never());
    }

    @Test @Config(sdk = 28) public void legacyConstructorsRetainFileCreationBehavior() {
        File file = new File(temporary.getRoot(), "PhotonCameraTuning.ini");
        new GLBasePipeline("Node");
        assertTrue(file.isFile());
        assertTrue(file.delete());
        script();
        assertTrue(file.isFile());
        logging.verify(() -> Log.e(anyString(), anyString()), never());
    }

    private GLOneScript script() {
        return new GLOneScript(new Point(1, 1), mock(GLCoreBlockProcessing.class), "test", "Node", true);
    }

    private void assertBothErrors() {
        logging.verify(() -> Log.e(eq("PostPipeline"), contains("Error at loading properties:")));
        logging.verify(() -> Log.e(eq("GLOneScript"), contains("Error at loading properties:")));
    }

    @Test public void absentFileIsReportedWithoutCreatingOpeningOrLoadingIt() throws Exception {
        File file = new File(temporary.getRoot(), "PhotonCameraTuning.ini");
        Properties properties = mock(Properties.class);
        ArrayList<String> reports = new ArrayList<>();
        GLBasePipeline.loadOptionalTuning(file, properties, reports::add);
        assertFalse(file.exists());
        verifyNoInteractions(properties);
        assertEquals(1, reports.size());
        assertEquals("Optional PhotonCameraTuning.ini absent; using built-in tuning defaults", reports.get(0));
    }

    @Test public void existingFileLoadsOverridesAndPreservesBytes() throws Exception {
        File file = temporary.newFile("PhotonCameraTuning.ini");
        byte[] content = "Node_Value=42\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file.toPath(), content);
        Properties properties = new Properties();
        ArrayList<String> reports = new ArrayList<>();
        GLBasePipeline.loadOptionalTuning(file, properties, reports::add);
        assertEquals("42", properties.getProperty("Node_Value", "7"));
        assertEquals("7", properties.getProperty("Node_Missing", "7"));
        assertTrue(reports.isEmpty());
        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
    }

    @Test public void existingUnreadableInputDoesNotBecomeAbsentSuccess() throws Exception {
        File directory = temporary.newFolder("PhotonCameraTuning.ini");
        Properties properties = new Properties();
        ArrayList<String> reports = new ArrayList<>();
        assertThrows(IOException.class,
                () -> GLBasePipeline.loadOptionalTuning(directory, properties, reports::add));
        assertTrue(reports.isEmpty());
        assertTrue(directory.isDirectory());
    }

    @Test public void parseFailureIsNotReportedAsAbsentOrSuccessfulDefaults() throws Exception {
        File file = temporary.newFile("PhotonCameraTuning.ini");
        byte[] content = "Node_Value=\\uINVALID\n".getBytes(StandardCharsets.ISO_8859_1);
        Files.write(file.toPath(), content);
        ArrayList<String> reports = new ArrayList<>();
        assertThrows(IllegalArgumentException.class,
                () -> GLBasePipeline.loadOptionalTuning(file, new Properties(), reports::add));
        assertTrue(reports.isEmpty());
        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
    }
}
