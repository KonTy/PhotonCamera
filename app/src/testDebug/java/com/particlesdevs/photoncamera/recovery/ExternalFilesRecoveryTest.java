package com.particlesdevs.photoncamera.recovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ExternalFilesRecoveryTest {
    @Rule
    public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void runWritesExactArchiveManifestAndOnlySuccessMarker() throws Exception {
        Path root = temporary.newFolder("external").toPath();
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        Path directory = root.resolve("saved");
        Files.createDirectories(directory);
        byte[] payload = "bounded export\n".getBytes(StandardCharsets.UTF_8);
        Files.write(directory.resolve("record.txt"), payload);

        ExternalFilesRecovery.Result result =
                ExternalFilesRecovery.run(root, parent, uid,
                        ExternalFilesRecovery.currentGid(parent),
                        "test-build-sha");
        Path output = parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME);
        Path archive = output.resolve(ExternalFilesRecovery.ARCHIVE_NAME);
        Path manifestPath = output.resolve(ExternalFilesRecovery.MANIFEST_NAME);

        assertEquals(2, result.entryCount());
        assertEquals(payload.length, result.fileBytes());
        assertEquals(ExternalFilesRecovery.shaFile(archive), result.archiveSha256());
        Set<String> names = new HashSet<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
                if ("saved/record.txt".equals(entry.getName())) {
                    assertArrayEquals(payload, zip.readAllBytes());
                }
            }
        }
        assertTrue(names.contains("saved/"));
        assertTrue(names.contains("saved/record.txt"));

        JsonObject manifest = JsonParser.parseString(
                new String(Files.readAllBytes(manifestPath), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertEquals(2, manifest.get("entryCount").getAsInt());
        assertEquals(payload.length, manifest.get("fileBytes").getAsLong());
        assertEquals(root.toAbsolutePath().normalize().toString(),
                manifest.get("externalRoot").getAsString());
        JsonArray entries = manifest.getAsJsonArray("entries");
        assertEquals("directory", entries.get(0).getAsJsonObject().get("kind").getAsString());
        assertEquals("file", entries.get(1).getAsJsonObject().get("kind").getAsString());
        assertEquals(ExternalFilesRecovery.shaFile(directory.resolve("record.txt")),
                entries.get(1).getAsJsonObject().get("sha256").getAsString());
        assertTrue(Files.exists(output.resolve(ExternalFilesRecovery.SUCCESS_NAME)));
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.ERROR_NAME)));
    }

    @Test
    public void symlinkFailureWritesOnlyErrorMarker() throws Exception {
        Path root = temporary.newFolder("external").toPath();
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        Path outside = temporary.newFile("outside.txt").toPath();
        Files.createSymbolicLink(root.resolve("linked.txt"), outside);

        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.run(root, parent, uid,
                        ExternalFilesRecovery.currentGid(parent),
                        "test-build-sha"));

        Path output = parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME);
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.ARCHIVE_NAME)));
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.MANIFEST_NAME)));
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.SUCCESS_NAME)));
        assertTrue(Files.exists(output.resolve(ExternalFilesRecovery.ERROR_NAME)));
    }

    @Test
    public void duplicateRetryCannotReplaceOrAddTerminalState() throws Exception {
        Path root = temporary.newFolder("external").toPath();
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        Files.write(root.resolve("record.txt"), new byte[]{1});
        ExternalFilesRecovery.run(root, parent, uid,
                ExternalFilesRecovery.currentGid(parent),
                "test-build-sha");
        Path output = parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME);
        byte[] archive = Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.ARCHIVE_NAME));
        byte[] marker = Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.SUCCESS_NAME));

        assertThrows(ExternalFilesRecovery.InvocationAlreadyUsedException.class,
                () -> ExternalFilesRecovery.run(root, parent, uid,
                        ExternalFilesRecovery.currentGid(parent),
                        "test-build-sha"));

        assertArrayEquals(archive, Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.ARCHIVE_NAME)));
        assertArrayEquals(marker, Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.SUCCESS_NAME)));
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.ERROR_NAME)));
    }

    @Test
    public void invalidServiceActionDoesNotCreateInvocation() throws Exception {
        Path root = temporary.newFolder("external").toPath();
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);

        assertThrows(ExternalFilesRecoveryService.InvalidRecoveryActionException.class,
                () -> ExternalFilesRecoveryService.runLiteralInvocation(
                        "com.particlesdevs.photoncamera.INVALID", root, parent, uid,
                        ExternalFilesRecovery.currentGid(parent),
                        "test-build-sha"));

        assertFalse(Files.exists(
                parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME)));
    }

    @Test
    public void outputParentRejectsSymlinkWrongModeAndWrongUid() throws Exception {
        Path source = temporary.newFolder("external").toPath();
        Path actual = secureParent("actual");
        Path link = temporary.getRoot().toPath().resolve("linked-output");
        Files.createSymbolicLink(link, actual);
        int uid = ExternalFilesRecovery.currentUid(actual);

        int gid = ExternalFilesRecovery.currentGid(actual);
        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.run(source, link, uid, gid,
                        "test-build-sha"));
        Files.setAttribute(actual, "unix:mode", 0755);
        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.run(source, actual, uid, gid,
                        "test-build-sha"));
        Files.setAttribute(actual, "unix:mode", 0771);
        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.run(source, actual, uid + 1, gid,
                        "test-build-sha"));
        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.run(source, actual, uid, gid + 1,
                        "test-build-sha"));
        assertFalse(Files.exists(
                actual.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME)));
    }

    @Test
    public void actualCeLike0771ParentIsAcceptedAndChildIs0700() throws Exception {
        Path root = temporary.newFolder("external").toPath();
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        int gid = ExternalFilesRecovery.currentGid(parent);
        Files.setAttribute(parent, "unix:mode", 0771);

        ExternalFilesRecovery.run(root, parent, uid, gid, "test-build-sha");

        assertEquals(0771, mode(parent));
        assertEquals(0700, mode(parent.resolve(
                ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME)));
    }

    @Test
    public void foregroundRunsBeforeWorkerAndWorkerLeavesMainThread() throws Exception {
        AtomicBoolean admitted = new AtomicBoolean();
        List<String> events = new CopyOnWriteArrayList<>();
        TestExecutor executor = new TestExecutor();

        ExternalFilesRecoveryService.AdmissionResult result =
                ExternalFilesRecoveryService.foregroundThenAdmit(
                        () -> events.add("foreground"), admitted,
                        ExternalFilesRecoveryService.ACTION_RECOVER);
        executor.execute(() -> events.add(Thread.currentThread().getName()));
        executor.await();

        assertEquals(ExternalFilesRecoveryService.AdmissionResult.ACCEPTED, result);
        assertEquals("foreground", events.get(0));
        assertFalse(events.get(1).contains("main"));
    }

    @Test
    public void thrownStartForegroundProducesOneSanitizedPreInvocationError()
            throws Exception {
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        int gid = ExternalFilesRecovery.currentGid(parent);
        AtomicBoolean admitted = new AtomicBoolean();

        Throwable failure = assertThrows(IllegalStateException.class,
                () -> ExternalFilesRecoveryService.foregroundThenAdmit(
                        () -> { throw new IllegalStateException("private detail\nsecret"); },
                        admitted, ExternalFilesRecoveryService.ACTION_RECOVER));
        assertTrue(ExternalFilesRecovery.recordPreInvocationFailure(
                parent, uid, gid, "fixed-apk-sha", "foreground", failure, 1234L));
        Path output = parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME);
        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.SUCCESS_NAME)));
        String marker = new String(Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.ERROR_NAME)), StandardCharsets.UTF_8);
        assertTrue(marker.contains("buildVersion=27360\n"));
        assertTrue(marker.contains("apkSha256=fixed-apk-sha\n"));
        assertTrue(marker.contains("phase=foreground\n"));
        assertTrue(marker.contains("exceptionClass=java.lang.IllegalStateException\n"));
        assertFalse(marker.contains("secret"));
        assertFalse(ExternalFilesRecovery.recordPreInvocationFailure(
                parent, uid, gid, "fixed-apk-sha", "retry", failure, 1235L));
        assertEquals(marker, new String(Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.ERROR_NAME)), StandardCharsets.UTF_8));
    }

    @Test
    public void nullExternalRootWorkerProducesOnlyErrorForReservedInvocation()
            throws Exception {
        Path parent = secureParent("internal");
        Path output = ExternalFilesRecovery.reserveInvocation(
                parent, ExternalFilesRecovery.currentUid(parent),
                ExternalFilesRecovery.currentGid(parent));

        assertNull(ExternalFilesRecoveryService.runWorker(
                null, output, "fixed-apk-sha"));

        assertFalse(Files.exists(output.resolve(ExternalFilesRecovery.SUCCESS_NAME)));
        assertTrue(Files.exists(output.resolve(ExternalFilesRecovery.ERROR_NAME)));
        String marker = new String(Files.readAllBytes(
                output.resolve(ExternalFilesRecovery.ERROR_NAME)), StandardCharsets.UTF_8);
        assertTrue(marker.contains("phase=external_root\n"));
        assertTrue(marker.contains("exceptionCode=IO\n"));
        assertTrue(marker.contains("externalRoot=unavailable\n"));
    }

    @Test
    public void outputCreationFailureCannotReplaceExistingVersionedDirectory()
            throws Exception {
        Path parent = secureParent("internal");
        int uid = ExternalFilesRecovery.currentUid(parent);
        int gid = ExternalFilesRecovery.currentGid(parent);
        Path spent = parent.resolve(ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME);
        Files.createDirectory(spent);
        Files.setAttribute(spent, "unix:mode", 0700);
        Files.write(spent.resolve("sentinel"), new byte[]{7});

        assertThrows(ExternalFilesRecovery.InvocationAlreadyUsedException.class,
                () -> ExternalFilesRecovery.reserveInvocation(parent, uid, gid));
        assertFalse(ExternalFilesRecovery.recordPreInvocationFailure(
                parent, uid, gid, "fixed-apk-sha", "reserve",
                new IOException("creation failed"), 1234L));

        assertArrayEquals(new byte[]{7}, Files.readAllBytes(spent.resolve("sentinel")));
        assertFalse(Files.exists(spent.resolve(ExternalFilesRecovery.ERROR_NAME)));
    }

    @Test
    public void spentPriorDirectoryFromAnotherBuildDoesNotCollideWithV27360()
            throws Exception {
        Path parent = secureParent("internal");
        Path prior = parent.resolve("recovery-external-one-shot");
        Files.createDirectory(prior);
        Files.write(prior.resolve("sentinel"), new byte[]{9});

        ExternalFilesRecovery.reserveInvocation(
                parent, ExternalFilesRecovery.currentUid(parent),
                ExternalFilesRecovery.currentGid(parent));

        assertTrue(Files.exists(prior.resolve("sentinel")));
        assertTrue(Files.exists(parent.resolve(
                ExternalFilesRecovery.INVOCATION_DIRECTORY_NAME)));
    }

    @Test
    public void invalidAndConcurrentDuplicateStartsCannotSubmitAnotherWorker()
            throws Exception {
        AtomicBoolean admitted = new AtomicBoolean();
        TestExecutor executor = new TestExecutor();

        assertEquals(ExternalFilesRecoveryService.AdmissionResult.INVALID,
                ExternalFilesRecoveryService.foregroundThenAdmit(
                        () -> {}, admitted, "invalid"));
        assertEquals(0, executor.tasks());
        assertEquals(ExternalFilesRecoveryService.AdmissionResult.ACCEPTED,
                ExternalFilesRecoveryService.foregroundThenAdmit(
                        () -> {}, admitted,
                        ExternalFilesRecoveryService.ACTION_RECOVER));
        executor.execute(() -> {});
        assertEquals(ExternalFilesRecoveryService.AdmissionResult.DUPLICATE,
                ExternalFilesRecoveryService.foregroundThenAdmit(
                        () -> {}, admitted,
                        ExternalFilesRecoveryService.ACTION_RECOVER));
        executor.await();
        assertEquals(1, executor.tasks());
    }

    @Test
    public void relativePathRejectsTraversalAndRootEntry() throws Exception {
        Path root = temporary.newFolder("external").toPath();

        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.safeRelativePath(root, root));
        assertThrows(java.io.IOException.class,
                () -> ExternalFilesRecovery.safeRelativePath(root, root.resolve("../outside")));
    }

    @Test
    public void mergedDebugManifestContainsOnlyInertApplicationAndRecoveryService()
            throws Exception {
        Path repo = repositoryRoot();
        Path build = repo.resolve("app/build/intermediates");
        Path manifest = findMergedManifest(build);
        assertNotNull("merged debug manifest missing", manifest);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Element document = factory.newDocumentBuilder()
                .parse(manifest.toFile()).getDocumentElement();
        assertEquals(2, elementsNamed(document, "uses-permission").size());
        assertEquals(0, elementsNamed(document, "permission").size());
        assertEquals(0, elementsNamed(document, "uses-feature").size());
        Element application = firstElement(document, "application");
        assertEquals("com.particlesdevs.photoncamera.recovery.RecoveryApplication",
                application.getAttributeNS(
                        "http://schemas.android.com/apk/res/android", "name"));
        assertEquals(1, elementsNamed(document, "service").size());
        assertEquals(0, elementsNamed(document, "activity").size());
        assertEquals(0, elementsNamed(document, "activity-alias").size());
        assertEquals(0, elementsNamed(document, "receiver").size());
        assertEquals(0, elementsNamed(document, "provider").size());
        assertEquals(0, elementsNamed(document, "uses-library").size());
        Element service = elementsNamed(document, "service").get(0);
        assertEquals("com.particlesdevs.photoncamera.recovery.ExternalFilesRecoveryService",
                service.getAttributeNS(
                        "http://schemas.android.com/apk/res/android", "name"));
        assertEquals("true", service.getAttributeNS(
                "http://schemas.android.com/apk/res/android", "exported"));
        assertEquals("android.permission.DUMP", service.getAttributeNS(
                "http://schemas.android.com/apk/res/android", "permission"));
        assertEquals("specialUse", service.getAttributeNS(
                "http://schemas.android.com/apk/res/android", "foregroundServiceType"));
        assertEquals("false", service.getAttributeNS(
                "http://schemas.android.com/apk/res/android", "stopWithTask"));
        assertEquals(0, elementsNamed(document, "intent-filter").size());
    }

    private Path secureParent(String name) throws Exception {
        Path path = temporary.newFolder(name).toPath();
        Files.setAttribute(path, "unix:mode", 0700);
        return path;
    }

    private static int mode(Path path) throws Exception {
        return ((Number) Files.getAttribute(path, "unix:mode")).intValue() & 07777;
    }

    private static final class TestExecutor extends AbstractExecutorService {
        private final java.util.concurrent.ExecutorService delegate =
                java.util.concurrent.Executors.newSingleThreadExecutor(
                        runnable -> new Thread(runnable, "recovery-worker"));
        private int tasks;

        @Override public synchronized void execute(Runnable command) {
            tasks++;
            delegate.execute(command);
        }

        synchronized int tasks() {
            return tasks;
        }

        void await() throws Exception {
            delegate.submit(() -> {}).get(5, TimeUnit.SECONDS);
        }

        @Override public void shutdown() {
            delegate.shutdown();
        }

        @Override public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override public boolean awaitTermination(long timeout, TimeUnit unit)
                throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("app"))
                    && Files.exists(current.resolve("settings.gradle.kts"))
                    || Files.exists(current.resolve("settings.gradle"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new AssertionError("repository root not found from " + System.getProperty("user.dir"));
    }

    private static Path findMergedManifest(Path build) throws Exception {
        try (var paths = Files.walk(build)) {
            return paths.filter(path -> path.getFileName().toString().equals("AndroidManifest.xml"))
                    .filter(path -> path.toString().contains("/debug/"))
                    .filter(path -> path.toString().contains("merged"))
                    .findFirst()
                    .orElse(null);
        }
    }

    private static java.util.List<Element> elementsNamed(Element root, String name) {
        java.util.List<Element> result = new java.util.ArrayList<>();
        NodeList children = root.getElementsByTagName(name);
        for (int index = 0; index < children.getLength(); index++) {
            Node child = children.item(index);
            if (child instanceof Element) result.add((Element) child);
        }
        return result;
    }

    private static Element firstElement(Element root, String name) {
        return elementsNamed(root, name).get(0);
    }
}
