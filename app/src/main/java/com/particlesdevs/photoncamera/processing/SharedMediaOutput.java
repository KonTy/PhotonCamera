package com.particlesdevs.photoncamera.processing;

import android.content.Context;
import android.os.Environment;
import android.os.ParcelFileDescriptor;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.SimpleStorageHelper;
import com.particlesdevs.photoncamera.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.File;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Owns MediaStore-visible output without writing encoder temporaries through
 * Android's shared-storage FUSE. Host paths retain ordinary NIO semantics.
 */
public final class SharedMediaOutput {
    private SharedMediaOutput() {}

    public static Path createTemporary(Path output, String suffix) throws IOException {
        Path absolute = requireOutput(output);
        Path root;
        if (isSharedStorage(absolute)) {
            Context context = PhotonCamera.getAppContext();
            if (context == null)
                throw new IOException("Shared-output cache is unavailable");
            root = context.getCacheDir().toPath().resolve("media-output");
        } else {
            root = absolute.getParent();
            if (root == null)
                throw new IOException("Output has no parent: " + absolute);
        }
        Files.createDirectories(root);
        String name = absolute.getFileName().toString();
        return Files.createTempFile(root, name + ".", suffix);
    }

    public static void publish(Path temporary, Path output) throws IOException {
        Objects.requireNonNull(temporary, "temporary");
        Path absolute = requireOutput(output);
        if (!Files.isRegularFile(temporary))
            throw new IOException("Owned media temporary is unavailable: " + temporary);
        if (!isSharedStorage(absolute)) {
            if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS))
                throw new FileAlreadyExistsException(absolute.toString());
            Files.move(temporary, absolute);
            return;
        }

        int fd = SimpleStorageHelper.openFdForNewFile(absolute.toString());
        if (fd < 0)
            throw new IOException("Shared output reservation failed: " + absolute);
        boolean copied = false;
        try (ParcelFileDescriptor destination = ParcelFileDescriptor.adoptFd(fd);
             InputStream input = Files.newInputStream(temporary);
             OutputStream outputStream =
                     new ParcelFileDescriptor.AutoCloseOutputStream(destination.dup())) {
            byte[] buffer = new byte[256 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                if (count == 0) continue;
                outputStream.write(buffer, 0, count);
            }
            outputStream.flush();
            destination.getFileDescriptor().sync();
            copied = true;
        } catch (IOException error) {
            try {
                SimpleStorageHelper.deleteFileByAbsPath(absolute.toString());
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
        if (copied) {
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanup) {
                Log.w("SharedMediaOutput",
                        "Published media but could not remove cache temporary: "
                                + temporary, cleanup);
            }
        }
    }

    public static void deleteIfOwned(Path output) throws IOException {
        if (output == null) return;
        Path absolute = output.toAbsolutePath();
        if (isSharedStorage(absolute)) {
            SimpleStorageHelper.deleteFileByAbsPath(absolute.toString());
        } else {
            Files.deleteIfExists(absolute);
        }
    }

    static boolean isSharedStorage(Path output) {
        Context context = PhotonCamera.getAppContext();
        if (context == null) return false;
        File sharedDirectory = Environment.getExternalStorageDirectory();
        if (sharedDirectory == null) return false;
        Path sharedRoot = sharedDirectory.toPath().toAbsolutePath().normalize();
        return inMediaStore(sharedRoot, output.toAbsolutePath().normalize());
    }

    /** True for shared storage that needs MediaStore; app-specific Android/ directories take plain file access. */
    static boolean inMediaStore(Path sharedRoot, Path normalizedOutput) {
        if (!normalizedOutput.startsWith(sharedRoot)) return false;
        Path relative = sharedRoot.relativize(normalizedOutput);
        return !(relative.getNameCount() > 1 && relative.getName(0).toString().equals("Android"));
    }

    private static Path requireOutput(Path output) throws IOException {
        Path absolute = Objects.requireNonNull(output, "output").toAbsolutePath();
        if (absolute.getFileName() == null)
            throw new IOException("Output is not a file path: " + output);
        if (absolute.getParent() == null)
            throw new IOException("Output has no parent: " + output);
        return absolute;
    }
}
