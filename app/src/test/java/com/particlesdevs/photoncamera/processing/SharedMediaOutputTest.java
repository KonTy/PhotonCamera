package com.particlesdevs.photoncamera.processing;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SharedMediaOutputTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void hostPublicationKeepsExclusiveDestinationSemantics()
            throws Exception {
        Path output = temporary.getRoot().toPath().resolve("movie.mp4");
        Path owned = SharedMediaOutput.createTemporary(output, ".tmp");
        Files.write(owned, new byte[]{1, 2, 3});

        SharedMediaOutput.publish(owned, output);

        assertTrue(Arrays.equals(new byte[]{1, 2, 3}, Files.readAllBytes(output)));
        assertFalse(Files.exists(owned));
        Path later = Files.write(
                temporary.getRoot().toPath().resolve("later.tmp"),
                new byte[]{4, 5, 6});
        assertThrows(IOException.class,
                () -> SharedMediaOutput.publish(later, output));
        assertTrue(Arrays.equals(new byte[]{1, 2, 3}, Files.readAllBytes(output)));
        assertTrue(Files.exists(later));
    }

    @Test public void hostTemporaryUsesDestinationDirectoryAndDeleteIsExact()
            throws Exception {
        Path output = temporary.getRoot().toPath().resolve("PANORAMA.jpg.json");
        Path owned = SharedMediaOutput.createTemporary(output, ".tmp");

        assertEquals(output.getParent(), owned.getParent());
        Files.write(owned, new byte[]{7});
        SharedMediaOutput.deleteIfOwned(owned);
        assertFalse(Files.exists(owned));
    }

    @Test public void appSpecificAndroidDirectoriesAreNotMediaStoreOutputs() {
        java.nio.file.Path root = java.nio.file.Paths.get("/storage/emulated/0");
        org.junit.Assert.assertTrue(SharedMediaOutput.inMediaStore(root, root.resolve("DCIM/Camera/a.mp4")));
        org.junit.Assert.assertFalse(SharedMediaOutput.inMediaStore(root,
                root.resolve("Android/data/pkg/files/lapse-queue/parts/x/p.mp4")));
        org.junit.Assert.assertFalse(SharedMediaOutput.inMediaStore(root, java.nio.file.Paths.get("/data/x")));
    }
}
