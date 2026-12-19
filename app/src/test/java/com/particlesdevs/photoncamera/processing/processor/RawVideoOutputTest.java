package com.particlesdevs.photoncamera.processing.processor;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import androidx.documentfile.provider.DocumentFile;
import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;
import com.anggrayudi.storage.file.StorageId;
import com.particlesdevs.photoncamera.util.McrawWriter;
import com.particlesdevs.photoncamera.util.SimpleStorageHelper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.rules.TemporaryFolder;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = android.app.Application.class,
        instrumentedPackages = "com.particlesdevs.photoncamera.util",
        shadows = RawVideoOutputTest.McrawLibraryShadow.class)
public class RawVideoOutputTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Implements(value = McrawWriter.class, isInAndroidSdk = false)
    public static class McrawLibraryShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static long nativeCreate(int fd, String metadata) { return 7L; }
        @Implementation protected static void nativeClose(long pointer) {}
    }

    @Test public void actualSuffixedContainerCollisionPreservesEveryExistingByte() throws Exception {
        Path root = temporary.getRoot().toPath();
        Path base = root.resolve("VID_same_second");
        byte[] previous = {4, 3, 2, 1};
        Files.write(root.resolve("VID_same_second.mcraw"), previous);
        Files.write(root.resolve("VID_same_second_1.mcraw"), previous);
        Object context = ReflectionHelpers.getStaticField(SimpleStorageHelper.class, "sContext");
        ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", null);
        try (MockedStatic<android.os.ParcelFileDescriptor> descriptors =
                     mockStatic(android.os.ParcelFileDescriptor.class, CALLS_REAL_METHODS);
             MockedStatic<android.system.Os> os = mockStatic(android.system.Os.class)) {
            java.util.Map<java.io.FileDescriptor, java.nio.channels.SeekableByteChannel> reservations =
                    new java.util.IdentityHashMap<>();
            os.when(() -> android.system.Os.open(anyString(), anyInt(), anyInt())).thenAnswer(call -> {
                int flags = call.getArgument(1);
                assertTrue((flags & android.system.OsConstants.O_EXCL) != 0);
                assertEquals(0, flags & android.system.OsConstants.O_TRUNC);
                try {
                    String path = call.getArgument(0);
                    java.nio.channels.SeekableByteChannel channel = Files.newByteChannel(
                            java.nio.file.Paths.get(path), java.nio.file.StandardOpenOption.CREATE_NEW,
                            java.nio.file.StandardOpenOption.WRITE);
                    java.io.FileDescriptor raw = new java.io.FileDescriptor();
                    reservations.put(raw, channel);
                    return raw;
                } catch (java.nio.file.FileAlreadyExistsException occupied) {
                    throw new android.system.ErrnoException("open", android.system.OsConstants.EEXIST);
                }
            });
            os.when(() -> android.system.Os.close(any())).thenAnswer(call -> {
                reservations.remove(call.getArgument(0)).close();
                return null;
            });
            android.os.ParcelFileDescriptor descriptor = mock(android.os.ParcelFileDescriptor.class);
            when(descriptor.getFd()).thenReturn(7);
            descriptors.when(() -> android.os.ParcelFileDescriptor.dup(any(java.io.FileDescriptor.class)))
                    .thenReturn(descriptor);
            try (McrawWriter writer = McrawWriter.openUnique(base, "{}")) {
                assertTrue(writer.isOpen());
                assertTrue(Files.exists(root.resolve("VID_same_second_2.mcraw")));
                assertArrayEquals(previous, Files.readAllBytes(root.resolve("VID_same_second.mcraw")));
                assertArrayEquals(previous, Files.readAllBytes(root.resolve("VID_same_second_1.mcraw")));
            }
            assertTrue(reservations.isEmpty());
        } finally {
            ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", context);
        }
    }

    @Test public void dngAndZipRecordingReservationsNeverReuseExistingFrameAudioOrArchive() throws Exception {
        Path base = temporary.getRoot().toPath().resolve("VID_same_second");
        Files.createDirectory(base);
        Files.createDirectory(base.resolve(".dng"));
        byte[] previous = {9, 8, 7};
        for (String file : new String[]{".dng/RAW_00000.dng", "RAW_MIC.flac", "dng.zip"})
            Files.write(base.resolve(file), previous);
        Path next = RawVideoProcessor.createRecordingDirectory(base);
        Path third = RawVideoProcessor.createRecordingDirectory(base);
        assertEquals(base.resolveSibling("VID_same_second_1"), next);
        assertEquals(base.resolveSibling("VID_same_second_2"), third);
        for (String file : new String[]{".dng/RAW_00000.dng", "RAW_MIC.flac", "dng.zip"})
            assertArrayEquals(previous, Files.readAllBytes(base.resolve(file)));
        assertEquals(0, next.toFile().list().length);
        assertEquals(0, third.toFile().list().length);
    }

    @Test public void unprovableDirectoryReservationDoesNotReuseOrModifyExistingOutput() throws Exception {
        Path occupiedParent = temporary.getRoot().toPath().resolve("not_a_directory");
        byte[] previous = {6, 5, 4};
        Files.write(occupiedParent, previous);
        try {
            RawVideoProcessor.createRecordingDirectory(occupiedParent.resolve("VID"));
            fail("unprovable reservation must fail closed");
        } catch (IOException expected) {
            assertArrayEquals(previous, Files.readAllBytes(occupiedParent));
        }
    }

    @Test public void unavailableSafCollisionLookupNeverFallsThroughToDirectOrDestructiveOpen() throws Exception {
        assertSafLookupFailsClosed(false);
    }

    @Test public void deniedSafCollisionLookupNeverFallsThroughToDirectOrDestructiveOpen() throws Exception {
        assertSafLookupFailsClosed(true);
    }

    @Test public void gyroSidecarKeepsItsGcsvNameThroughSafCreation() throws Exception {
        Context context = mock(Context.class);
        ContentResolver resolver = mock(ContentResolver.class);
        when(context.getContentResolver()).thenReturn(resolver);
        DocumentFile directory = mock(DocumentFile.class);
        when(directory.exists()).thenReturn(true);
        java.util.List<String> createdNames = new java.util.ArrayList<>();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        when(directory.createFile(anyString(), anyString())).thenAnswer(call -> {
            String mime = call.getArgument(0);
            String requested = call.getArgument(1);
            String actual = "text/csv".equals(mime) && !requested.endsWith(".csv")
                    ? requested + ".csv" : requested;
            createdNames.add(actual);
            DocumentFile created = mock(DocumentFile.class);
            when(created.getUri()).thenReturn(Uri.parse("content://fixture/" + actual));
            when(resolver.openOutputStream(created.getUri(), "w")).thenReturn(bytes);
            return created;
        });
        Object previous = ReflectionHelpers.getStaticField(SimpleStorageHelper.class, "sContext");
        ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", context);
        try (MockedStatic<DocumentFileCompat> documents = mockStatic(DocumentFileCompat.class)) {
            documents.when(() -> DocumentFileCompat.fromSimplePath(eq(context), eq(StorageId.PRIMARY),
                    anyString(), eq(DocumentFileType.FOLDER), eq(true))).thenReturn(directory);
            for (String name : new String[]{"GYROFLOW.gcsv", "controls.csv"}) {
                try (java.io.OutputStream output = SimpleStorageHelper.openOutputStreamByAbsPath(
                        Environment.getExternalStorageDirectory() + "/DCIM/Raw/new/" + name)) {
                    assertNotNull(output);
                    output.write(7);
                }
            }
            assertEquals(java.util.Arrays.asList("GYROFLOW.gcsv", "controls.csv"), createdNames);
            assertArrayEquals(new byte[]{7, 7}, bytes.toByteArray());
            verify(directory, never()).delete();
        } finally {
            ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", previous);
        }
    }

    private void assertSafLookupFailsClosed(boolean denied) throws Exception {
        Context context = mock(Context.class);
        ContentResolver resolver = mock(ContentResolver.class);
        when(context.getContentResolver()).thenReturn(resolver);
        DocumentFile directory = mock(DocumentFile.class);
        when(directory.exists()).thenReturn(true);
        Uri tree = DocumentsContract.buildTreeDocumentUri("fixture", "primary:DCIM");
        when(directory.getUri()).thenReturn(DocumentsContract.buildDocumentUriUsingTree(tree, "primary:DCIM"));
        if (denied) when(resolver.query(any(), any(), any(), any(), any()))
                .thenThrow(new SecurityException("fixture denied"));
        Object previous = ReflectionHelpers.getStaticField(SimpleStorageHelper.class, "sContext");
        ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", context);
        try (MockedStatic<DocumentFileCompat> documents = mockStatic(DocumentFileCompat.class);
             MockedStatic<android.system.Os> os = mockStatic(android.system.Os.class)) {
            documents.when(() -> DocumentFileCompat.fromSimplePath(eq(context), eq(StorageId.PRIMARY),
                    anyString(), eq(DocumentFileType.FOLDER), eq(true))).thenReturn(directory);
            try {
                McrawWriter.openUnique(Environment.getExternalStorageDirectory().toPath()
                        .resolve("DCIM/VID_same_second"), "{}");
                fail("unknown lookup must not become an overwrite fallback");
            } catch (IOException expected) {
                verify(directory, never()).createFile(anyString(), anyString());
                verify(directory, never()).delete();
                os.verifyNoInteractions();
            }
        } finally {
            ReflectionHelpers.setStaticField(SimpleStorageHelper.class, "sContext", previous);
        }
    }
}
