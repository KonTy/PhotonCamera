package com.particlesdevs.photoncamera.processing.supersteady;

import android.os.ParcelFileDescriptor;

import com.particlesdevs.photoncamera.util.SimpleStorageHelper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

final class SuperSteadyFileReservation
        implements SuperSteadyEncoderAdapter.Reservation<SuperSteadyFileReservation.Target> {
    static final class Target {
        final Path source;
        final Path output;
        final Path temporary;
        final Path manifestOutput;
        final Path manifestTemporary;
        final int orientationHint;
        final Object outputFileKey;
        final Object manifestFileKey;
        final boolean sharedStorage;

        Target(
                Path source,
                Path output,
                Path temporary,
                Path manifestOutput,
                Path manifestTemporary,
                int orientationHint,
                Object outputFileKey,
                Object manifestFileKey,
                boolean sharedStorage) {
            this.source = Objects.requireNonNull(source, "source");
            this.output = Objects.requireNonNull(output, "output");
            this.temporary = Objects.requireNonNull(temporary, "temporary");
            this.manifestOutput =
                    Objects.requireNonNull(manifestOutput, "manifestOutput");
            this.manifestTemporary =
                    Objects.requireNonNull(manifestTemporary, "manifestTemporary");
            this.orientationHint = orientationHint;
            this.outputFileKey = outputFileKey;
            this.manifestFileKey = manifestFileKey;
            this.sharedStorage = sharedStorage;
        }
    }

    private final String destinationKey;
    private final Target target;
    private ParcelFileDescriptor outputReservation;
    private ParcelFileDescriptor manifestReservation;
    private boolean committed;
    private boolean aborted;
    private boolean closed;

    private SuperSteadyFileReservation(
            String destinationKey,
            Target target,
            ParcelFileDescriptor outputReservation,
            ParcelFileDescriptor manifestReservation) {
        this.destinationKey = destinationKey;
        this.target = target;
        this.outputReservation = outputReservation;
        this.manifestReservation = manifestReservation;
    }

    static SuperSteadyFileReservation reserveNew(
            SuperSteadyOutputPlan plan,
            Path source,
            Path output,
            Path scratchRoot,
            int orientationHint,
            boolean sharedStorage) throws IOException {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(scratchRoot, "scratchRoot");
        Path absolute = output.toAbsolutePath();
        Path manifestOutput = manifestPath(absolute);
        Files.createDirectories(scratchRoot);
        Path temporary = Files.createTempFile(
                scratchRoot,
                absolute.getFileName().toString() + ".",
                ".tmp");
        Path manifestTemporary = null;
        ParcelFileDescriptor outputReservation = null;
        ParcelFileDescriptor manifestReservation = null;
        Object outputKey = null;
        Object manifestKey = null;
        try {
            manifestTemporary = Files.createTempFile(
                    scratchRoot,
                    absolute.getFileName().toString() + ".super-steady.json.",
                    ".tmp");
            if (sharedStorage) {
                outputReservation = adoptNewSharedFile(absolute);
                manifestReservation = adoptNewSharedFile(manifestOutput);
            } else {
                if (Files.exists(absolute, LinkOption.NOFOLLOW_LINKS)
                        || Files.exists(manifestOutput, LinkOption.NOFOLLOW_LINKS)) {
                    throw new SuperSteadyException(
                            SuperSteadyException.Code.OUTPUT_EXISTS,
                            "Super Steady destination is already owned: " + absolute);
                }
                Path parent = absolute.getParent();
                if (parent == null)
                    throw new IOException("Super Steady output has no parent: " + output);
                Files.createDirectories(parent);
                Files.createFile(absolute);
                Files.createFile(manifestOutput);
                outputKey = Files.readAttributes(
                        absolute, BasicFileAttributes.class).fileKey();
                manifestKey = Files.readAttributes(
                        manifestOutput, BasicFileAttributes.class).fileKey();
            }
            return new SuperSteadyFileReservation(
                    plan.destinationKey(),
                    new Target(
                            source,
                            absolute,
                            temporary,
                            manifestOutput,
                            manifestTemporary,
                            orientationHint,
                            outputKey,
                            manifestKey,
                            sharedStorage),
                    outputReservation,
                    manifestReservation);
        } catch (IOException | RuntimeException error) {
            closeDescriptor(manifestReservation, error);
            closeDescriptor(outputReservation, error);
            if (sharedStorage) {
                cleanupSharedFile(absolute, error);
                cleanupSharedFile(manifestOutput, error);
            } else {
                try {
                    Files.deleteIfExists(manifestOutput);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
                try {
                    Files.deleteIfExists(absolute);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            if (manifestTemporary != null) {
                try {
                    Files.deleteIfExists(manifestTemporary);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            try {
                Files.deleteIfExists(temporary);
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    @Override public String destinationKey() {
        return destinationKey;
    }

    @Override public Target encoderTarget() {
        return target;
    }

    @Override
    public void commit(
            SuperSteadyExport.Provenance provenance,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        requireReserved();
        Objects.requireNonNull(provenance, "provenance");
        cancellationToken.throwIfCancelled();
        if (!Files.isRegularFile(target.temporary)
                || Files.size(target.temporary) <= 0L
                || !Files.isRegularFile(target.manifestTemporary)
                || Files.size(target.manifestTemporary) <= 0L) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady encoder did not finish a complete video/manifest pair");
        }
        cancellationToken.throwIfCancelled();
        if (target.sharedStorage) {
            copyReserved(
                    target.manifestTemporary,
                    manifestReservation,
                    cancellationToken);
            try {
                copyReserved(
                        target.temporary,
                        outputReservation,
                        cancellationToken);
            } catch (IOException | RuntimeException error) {
                throw error;
            }
            Files.deleteIfExists(target.manifestTemporary);
            Files.deleteIfExists(target.temporary);
        } else {
            requireOwnedPlaceholder(target.output, target.outputFileKey);
            requireOwnedPlaceholder(
                    target.manifestOutput, target.manifestFileKey);
            publishOwned(target.manifestTemporary, target.manifestOutput);
            try {
                cancellationToken.throwIfCancelled();
                publishOwned(target.temporary, target.output);
            } catch (IOException | RuntimeException error) {
                Files.deleteIfExists(target.manifestOutput);
                throw error;
            }
        }
        committed = true;
    }

    @Override public void abort() throws IOException {
        if (committed || aborted) return;
        aborted = true;
        IOException failure = null;
        failure = deleteTemporary(target.temporary, failure);
        failure = deleteTemporary(target.manifestTemporary, failure);
        if (target.sharedStorage) {
            failure = closeReservation(manifestReservation, failure);
            manifestReservation = null;
            failure = closeReservation(outputReservation, failure);
            outputReservation = null;
            failure = deleteShared(target.manifestOutput, failure);
            failure = deleteShared(target.output, failure);
        } else {
            failure = deleteOwnedPlaceholder(
                    target.manifestOutput, target.manifestFileKey, failure);
            failure = deleteOwnedPlaceholder(
                    target.output, target.outputFileKey, failure);
        }
        if (failure != null) throw failure;
    }

    @Override public void close() throws IOException {
        if (closed) return;
        closed = true;
        IOException failure = null;
        failure = closeReservation(manifestReservation, failure);
        manifestReservation = null;
        failure = closeReservation(outputReservation, failure);
        outputReservation = null;
        if (failure != null) throw failure;
    }

    boolean committed() {
        return committed;
    }

    private void requireReserved() throws IOException {
        if (closed || committed || aborted)
            throw new IOException("Super Steady destination reservation is no longer open");
    }

    private static ParcelFileDescriptor adoptNewSharedFile(Path output)
            throws IOException {
        int fd = SimpleStorageHelper.openFdForNewFile(output.toString());
        if (fd < 0) throw new IOException("Super Steady SAF reservation failed: " + output);
        return ParcelFileDescriptor.adoptFd(fd);
    }

    private static void copyReserved(
            Path source,
            ParcelFileDescriptor destination,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        if (destination == null)
            throw new IOException("Super Steady shared destination reservation is unavailable");
        try (InputStream input = Files.newInputStream(source);
             OutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(
                     destination.dup())) {
            byte[] buffer = new byte[256 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) {
                cancellationToken.throwIfCancelled();
                if (count == 0) continue;
                output.write(buffer, 0, count);
            }
            output.flush();
            destination.getFileDescriptor().sync();
        }
    }

    private static Path manifestPath(Path output) {
        return output.resolveSibling(
                output.getFileName().toString() + ".super-steady.json");
    }

    private static void publishOwned(Path source, Path destination) throws IOException {
        try {
            Files.move(
                    source,
                    destination,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void requireOwnedPlaceholder(Path path, Object fileKey)
            throws IOException {
        if (!ownsPlaceholder(path, fileKey) || Files.size(path) != 0L) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_EXISTS,
                    "Super Steady reserved destination no longer belongs to this job: "
                            + path);
        }
    }

    private static boolean ownsPlaceholder(Path path, Object expectedFileKey) {
        try {
            BasicFileAttributes attributes =
                    Files.readAttributes(path, BasicFileAttributes.class);
            return attributes.isRegularFile()
                    && (expectedFileKey == null
                    || Objects.equals(expectedFileKey, attributes.fileKey()));
        } catch (IOException error) {
            return false;
        }
    }

    private static IOException closeReservation(
            ParcelFileDescriptor descriptor, IOException failure) {
        if (descriptor == null) return failure;
        try {
            descriptor.close();
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static IOException deleteOwnedPlaceholder(
            Path path, Object key, IOException failure) {
        if (!ownsPlaceholder(path, key)) return failure;
        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static IOException deleteShared(Path path, IOException failure) {
        try {
            SimpleStorageHelper.deleteFileByAbsPath(path.toString());
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static IOException deleteTemporary(Path path, IOException failure) {
        if (path == null) return failure;
        try {
            Files.deleteIfExists(path);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static void cleanupSharedFile(Path path, Exception failure) {
        try {
            SimpleStorageHelper.deleteFileByAbsPath(path.toString());
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }

    private static void closeDescriptor(
            ParcelFileDescriptor descriptor, Exception failure) {
        if (descriptor == null) return;
        try {
            descriptor.close();
        } catch (IOException cleanup) {
            failure.addSuppressed(cleanup);
        }
    }
}
