package com.particlesdevs.photoncamera.recovery;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class ExternalFilesRecovery {
    private static final int BUFFER_SIZE = 64 * 1024;

    static final int BUILD_VERSION = 27360;
    static final String INVOCATION_DIRECTORY_NAME =
            "recovery-external-v" + BUILD_VERSION;
    static final String ARCHIVE_NAME = "recovery-external.zip";
    static final String MANIFEST_NAME = "recovery-external.json";
    static final String SUCCESS_NAME = "recovery-external.success";
    static final String ERROR_NAME = "recovery-external.error";

    private ExternalFilesRecovery() {
    }

    static Result run(Path sourceRoot, Path outputParent, int expectedUid, int expectedGid,
                      String buildApkSha256)
            throws IOException {
        Path root = sourceRoot.toAbsolutePath().normalize();
        Path output = reserveInvocation(outputParent, expectedUid, expectedGid);
        try {
            Result result = export(root, output);
            publishSuccess(output, result, root);
            return result;
        } catch (Exception error) {
            recordFailure(output, buildApkSha256, root.toString(),
                    "archive", error, System.currentTimeMillis());
            throw asIOException(error);
        }
    }

    static Path reserveInvocation(Path outputParent, int expectedUid, int expectedGid)
            throws IOException {
        Path parent = validateOutputParent(outputParent, expectedUid, expectedGid);
        Path output = parent.resolve(INVOCATION_DIRECTORY_NAME);
        try {
            Files.createDirectory(output);
        } catch (java.nio.file.FileAlreadyExistsException error) {
            throw new InvocationAlreadyUsedException("recovery invocation directory already exists");
        }
        setMode(output, 0700);
        validateOutputDirectory(output, parent, expectedUid, expectedGid);
        return output;
    }

    static boolean recordPreInvocationFailure(Path outputParent, int expectedUid,
                                              int expectedGid, String buildApkSha256,
                                              String phase, Throwable failure,
                                              long timestampMs) throws IOException {
        try {
            Path output = reserveInvocation(outputParent, expectedUid, expectedGid);
            recordFailure(output, buildApkSha256, "unavailable", phase,
                    failure, timestampMs);
            return true;
        } catch (InvocationAlreadyUsedException spent) {
            return false;
        }
    }

    static Result export(Path sourceRoot, Path output) throws IOException {
        Path root = sourceRoot.toAbsolutePath().normalize();
        BasicFileAttributes rootAttributes = Files.readAttributes(
                root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (rootAttributes.isSymbolicLink() || !rootAttributes.isDirectory()) {
            throw new IOException("external files root is not a real directory");
        }

        Path finalArchive = output.resolve(ARCHIVE_NAME);
        Path finalManifest = output.resolve(MANIFEST_NAME);
        Path archiveTemp = newTemporaryFile(output, ".recovery-archive-");
        Path manifestTemp = null;
        try {
            List<SourceEntry> entries = collectEntries(root);
            long totalBytes = 0;
            try (ZipOutputStream zip = new ZipOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(
                            archiveTemp, StandardOpenOption.TRUNCATE_EXISTING)))) {
                for (SourceEntry entry : entries) {
                    if (entry.directory) {
                        ZipEntry zipEntry = new ZipEntry(entry.relativePath + "/");
                        zipEntry.setTime(0);
                        zip.putNextEntry(zipEntry);
                        zip.closeEntry();
                        continue;
                    }
                    ZipEntry zipEntry = new ZipEntry(entry.relativePath);
                    zipEntry.setTime(0);
                    zip.putNextEntry(zipEntry);
                    try (InputStream input = new BufferedInputStream(
                            Files.newInputStream(entry.source, LinkOption.NOFOLLOW_LINKS))) {
                        MessageDigest digest = sha256();
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int count;
                        long copied = 0;
                        while ((count = input.read(buffer)) != -1) {
                            zip.write(buffer, 0, count);
                            digest.update(buffer, 0, count);
                            copied += count;
                        }
                        if (copied != entry.size) {
                            throw new IOException("file changed while exporting: "
                                    + entry.relativePath);
                        }
                        entry.sha256 = hex(digest.digest());
                        totalBytes += copied;
                    }
                    zip.closeEntry();
                }
            }

            manifestTemp = newTemporaryFile(output, ".recovery-manifest-");
            Files.write(manifestTemp, manifest(root, entries, totalBytes)
                            .getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.TRUNCATE_EXISTING);

            forceFile(archiveTemp);
            forceFile(manifestTemp);
            moveNoReplace(archiveTemp, finalArchive);
            moveNoReplace(manifestTemp, finalManifest);
            return new Result(entries.size(), totalBytes, shaFile(finalArchive));
        } catch (IOException error) {
            Files.deleteIfExists(archiveTemp);
            if (manifestTemp != null) Files.deleteIfExists(manifestTemp);
            throw error;
        }
    }

    static Path validateOutputParent(Path requestedParent, int expectedUid, int expectedGid)
            throws IOException {
        Path parent = requestedParent.toAbsolutePath().normalize();
        BasicFileAttributes attributes = Files.readAttributes(
                parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || !attributes.isDirectory()) {
            throw new IOException("output parent is not a real directory");
        }
        if (!parent.equals(parent.toRealPath())) {
            throw new IOException("output parent is not canonical");
        }
        requireOwner(parent, expectedUid, expectedGid, "output parent");
        int parentMode = requiredMode(parent);
        if (parentMode != 0700 && parentMode != 0771) {
            throw new IOException("output parent mode is not 0700 or 0771");
        }
        return parent;
    }

    static void validateOutputDirectory(Path output, Path parent, int expectedUid,
                                        int expectedGid)
            throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(
                output, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || !attributes.isDirectory()) {
            throw new IOException("invocation output is not a real directory");
        }
        if (!output.getParent().equals(parent) || !output.equals(output.toRealPath())) {
            throw new IOException("invocation output is outside its canonical parent");
        }
        requireOwner(output, expectedUid, expectedGid, "invocation output");
        if (requiredMode(output) != 0700) {
            throw new IOException("invocation output mode is not 0700");
        }
    }

    static List<SourceEntry> collectEntries(Path root) throws IOException {
        List<SourceEntry> entries = new ArrayList<>();
        Files.walkFileTree(root, new FileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes)
                    throws IOException {
                if (attributes.isSymbolicLink()) {
                    throw new IOException("symlink directory rejected");
                }
                if (!directory.equals(root)) {
                    entries.add(SourceEntry.from(root, directory, attributes));
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes)
                    throws IOException {
                entries.add(SourceEntry.from(root, file, attributes));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException error)
                    throws IOException {
                throw error;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException error)
                    throws IOException {
                if (error != null) throw error;
                return FileVisitResult.CONTINUE;
            }
        });
        entries.sort(Comparator.comparing(entry -> entry.relativePath));
        return entries;
    }

    static String safeRelativePath(Path root, Path file) throws IOException {
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path normalizedFile = file.toAbsolutePath().normalize();
        if (!normalizedFile.startsWith(normalizedRoot) || normalizedFile.equals(normalizedRoot)) {
            throw new IOException("entry escapes external files root");
        }
        Path relative = normalizedRoot.relativize(normalizedFile);
        if (relative.isAbsolute() || relative.getNameCount() == 0) {
            throw new IOException("unsafe relative path");
        }
        for (Path component : relative) {
            String name = component.toString();
            if (name.isEmpty() || ".".equals(name) || "..".equals(name)
                    || name.indexOf('\\') >= 0) {
                throw new IOException("unsafe path component");
            }
            for (int index = 0; index < name.length(); index++) {
                if (Character.isISOControl(name.charAt(index))) {
                    throw new IOException("control character in path");
                }
            }
        }
        return relative.toString().replace(java.io.File.separatorChar, '/');
    }

    private static void requireOwner(Path path, int expectedUid, int expectedGid,
                                     String label) throws IOException {
        Integer uid = unixInteger(path, "uid");
        Integer gid = unixInteger(path, "gid");
        if (uid == null || uid != expectedUid || gid == null || gid != expectedGid) {
            throw new IOException(label + " owner is not secure");
        }
    }

    private static int requiredMode(Path path) throws IOException {
        Integer mode = unixInteger(path, "mode");
        if (mode == null) {
            throw new IOException("Unix mode unavailable");
        }
        return mode & 07777;
    }

    static void publishSuccess(Path output, Result result, Path root) throws IOException {
        publishTerminal(output.resolve(SUCCESS_NAME), successMarker(result, root));
    }

    static void recordFailure(Path output, String buildApkSha256, String externalRoot,
                              String phase, Throwable failure, long timestampMs)
            throws IOException {
        publishTerminal(output.resolve(ERROR_NAME), failureMarker(
                buildApkSha256, externalRoot, phase, failure, timestampMs));
    }

    private static void publishTerminal(Path terminal, String content) throws IOException {
        Path temporary = newTemporaryFile(terminal.getParent(), ".recovery-terminal-");
        Files.write(temporary, content.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.TRUNCATE_EXISTING);
        forceFile(temporary);
        moveNoReplace(temporary, terminal);
    }

    private static Path newTemporaryFile(Path directory, String prefix) throws IOException {
        Path temporary = Files.createTempFile(directory, prefix, ".tmp");
        setMode(temporary, 0600);
        return temporary;
    }

    private static String successMarker(Result result, Path root) {
        return "status=ok\n"
                + "externalRoot=" + jsonEscape(root.toString()) + "\n"
                + "archiveSha256=" + result.archiveSha256() + "\n"
                + "entryCount=" + result.entryCount() + "\n"
                + "fileBytes=" + result.fileBytes() + "\n";
    }

    private static String failureMarker(String buildApkSha256, String externalRoot,
                                        String phase, Throwable failure, long timestampMs) {
        return "status=error\n"
                + "buildVersion=" + BUILD_VERSION + "\n"
                + "apkSha256=" + safeMarkerValue(buildApkSha256) + "\n"
                + "externalRoot=" + safeMarkerValue(externalRoot) + "\n"
                + "phase=" + safeMarkerValue(phase) + "\n"
                + "exceptionClass=" + safeMarkerValue(
                        failure == null ? "unknown" : failure.getClass().getName()) + "\n"
                + "exceptionCode=" + safeMarkerValue(errorCode(failure)) + "\n"
                + "timestampMs=" + timestampMs + "\n";
    }

    private static String safeMarkerValue(String value) {
        if (value == null) return "unavailable";
        StringBuilder clean = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '\n' || character == '\r' || Character.isISOControl(character)) {
                clean.append('_');
            } else {
                clean.append(character);
            }
        }
        return clean.toString();
    }

    private static String errorCode(Throwable failure) {
        if (failure instanceof InvocationAlreadyUsedException) return "INVOCATION_ALREADY_USED";
        if (failure instanceof java.nio.file.FileAlreadyExistsException) return "FILE_ALREADY_EXISTS";
        if (failure instanceof java.nio.file.AccessDeniedException) return "ACCESS_DENIED";
        if (failure instanceof SecurityException) return "SECURITY";
        if (failure instanceof IOException) return "IO";
        return "RUNTIME";
    }

    private static String manifest(Path root, List<SourceEntry> entries, long fileBytes) {
        StringBuilder json = new StringBuilder();
        json.append("{\"schema\":1,\"externalRoot\":\"")
                .append(jsonEscape(root.toString()))
                .append("\",\"entryCount\":").append(entries.size())
                .append(",\"fileBytes\":").append(fileBytes)
                .append(",\"entries\":[");
        for (int index = 0; index < entries.size(); index++) {
            if (index > 0) json.append(',');
            SourceEntry entry = entries.get(index);
            json.append("{\"path\":\"").append(jsonEscape(entry.relativePath))
                    .append("\",\"kind\":\"").append(entry.directory ? "directory" : "file")
                    .append("\",\"mode\":").append(entry.mode)
                    .append(",\"uid\":").append(nullable(entry.uid))
                    .append(",\"gid\":").append(nullable(entry.gid))
                    .append(",\"size\":").append(entry.size)
                    .append(",\"sha256\":").append(entry.sha256 == null
                            ? "null" : "\"" + entry.sha256 + "\"")
                    .append('}');
        }
        return json.append("]}\n").toString();
    }

    private static String nullable(Integer value) {
        return value == null ? "null" : value.toString();
    }

    static String jsonEscape(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                default:
                    if (character < 0x20) {
                        escaped.append(String.format(Locale.US, "\\u%04x",
                                (int) character));
                    } else {
                        escaped.append(character);
                    }
            }
        }
        return escaped.toString();
    }

    private static Integer unixInteger(Path path, String name) {
        try {
            Object value = Files.getAttribute(path, "unix:" + name, LinkOption.NOFOLLOW_LINKS);
            return value instanceof Number ? ((Number) value).intValue() : null;
        } catch (IOException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    static int currentUid(Path existingPath) throws IOException {
        Integer uid = unixInteger(existingPath, "uid");
        if (uid == null) throw new IOException("UID attribute unavailable");
        return uid;
    }

    static int currentGid(Path existingPath) throws IOException {
        Integer gid = unixInteger(existingPath, "gid");
        if (gid == null) throw new IOException("GID attribute unavailable");
        return gid;
    }

    private static void setMode(Path path, int mode) throws IOException {
        try {
            Files.setAttribute(path, "unix:mode", mode, LinkOption.NOFOLLOW_LINKS);
        } catch (UnsupportedOperationException error) {
            throw new IOException("required Unix mode support unavailable", error);
        }
    }

    private static void forceFile(Path path) throws IOException {
        try (java.nio.channels.FileChannel channel =
                     java.nio.channels.FileChannel.open(path, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static void moveNoReplace(Path source, Path target) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("target already exists");
        }
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(source, target);
        }
    }

    static String shaFile(Path path) throws IOException {
        try (InputStream input = Files.newInputStream(path)) {
            MessageDigest digest = sha256();
            byte[] buffer = new byte[BUFFER_SIZE];
            int count;
            while ((count = input.read(buffer)) != -1) {
                digest.update(buffer, 0, count);
            }
            return hex(digest.digest());
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required", impossible);
        }
    }

    private static String hex(byte[] digest) {
        StringBuilder value = new StringBuilder(digest.length * 2);
        for (byte single : digest) {
            value.append(String.format(Locale.US, "%02x", single & 0xff));
        }
        return value.toString();
    }

    private static IOException asIOException(Exception error) {
        return error instanceof IOException
                ? (IOException) error
                : new IOException("recovery failed", error);
    }

    static final class InvocationAlreadyUsedException extends IOException {
        InvocationAlreadyUsedException(String message) {
            super(message);
        }
    }

    static final class SourceEntry {
        final Path source;
        final String relativePath;
        final boolean directory;
        final int mode;
        final Integer uid;
        final Integer gid;
        final long size;
        String sha256;

        private SourceEntry(Path source, String relativePath, boolean directory, int mode,
                            Integer uid, Integer gid, long size) {
            this.source = source;
            this.relativePath = relativePath;
            this.directory = directory;
            this.mode = mode;
            this.uid = uid;
            this.gid = gid;
            this.size = size;
        }

        static SourceEntry from(Path root, Path source, BasicFileAttributes attributes)
                throws IOException {
            String relative = safeRelativePath(root, source);
            boolean directory = attributes.isDirectory();
            if (attributes.isSymbolicLink()) {
                throw new IOException("symlink rejected: " + relative);
            }
            if (!directory && !attributes.isRegularFile()) {
                throw new IOException("special file rejected: " + relative);
            }
            Integer linkCount = unixInteger(source, "nlink");
            if (!directory && linkCount != null && linkCount > 1) {
                throw new IOException("hard link rejected: " + relative);
            }
            return new SourceEntry(source, relative, directory, permissions(source),
                    unixInteger(source, "uid"), unixInteger(source, "gid"),
                    directory ? 0 : attributes.size());
        }
    }

    private static int permissions(Path path) throws IOException {
        Integer mode = unixInteger(path, "mode");
        return mode == null ? 0600 : mode & 07777;
    }

    record Result(int entryCount, long fileBytes, String archiveSha256) {
    }
}
