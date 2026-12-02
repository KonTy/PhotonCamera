package com.particlesdevs.photoncamera.util;

import android.content.Context;
import android.database.Cursor;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;

import androidx.documentfile.provider.DocumentFile;

import com.anggrayudi.storage.file.DocumentFileCompat;
import com.anggrayudi.storage.file.DocumentFileType;
import com.anggrayudi.storage.file.FileFullPath;
import com.anggrayudi.storage.file.StorageId;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Wrapper around SimpleStorage library for folder access and path resolution.
 * Uses DCIM/PhotonCamera as the target path; persists via SAF so export/import and native writing work.
 *
 * <p>Call {@link #init(Context)} once from {@code PhotonCamera.initModules()} so all
 * methods can operate without a per-call Context parameter.
 *
 * @see <a href="https://github.com/anggrayudi/SimpleStorage">SimpleStorage</a>
 */
public final class SimpleStorageHelper {

    private static final String TAG = "SimpleStorageHelper";

    private static Context sContext;

    /** Initialize the module. Call once from {@code PhotonCamera.initModules()}. */
    public static void init(Context context) {
        sContext = context.getApplicationContext();
    }

    /** Base path we request access to (picker opens here when supported). */
    public static final String DCIM_BASE_PATH = "DCIM";

    /** Relative path for settings backup/restore. */
    public static final String PHOTON_CAMERA_RELATIVE_PATH = "DCIM/PhotonCamera";

    /** True if the app has SAF access to DCIM/PhotonCamera on primary storage. */
    public static boolean hasStorageAccess(Context context) {
        if (context == null) return false;
        try {
            Map<String, Set<String>> pathMap = DocumentFileCompat.getAccessibleAbsolutePaths(context);
            if (pathMap == null || pathMap.isEmpty()) return false;
            for (Set<String> paths : pathMap.values()) {
                if (paths == null) continue;
                for (String path : paths) {
                    if (path != null && (path.contains("DCIM") || path.contains("PhotonCamera"))) {
                        return true;
                    }
                }
            }
            return false;
        } catch (Throwable t) {
            Log.e(TAG, "hasStorageAccess: " + t.getMessage());
            return false;
        }
    }

    /**
     * Gets the PhotonCamera folder (DCIM/PhotonCamera) for backup/restore. Returns null if no access.
     */
    public static DocumentFile getPhotonCameraFolder(Context context) {
        if (!SimpleStorageHelper.hasStorageAccess(context)) {
            return null;
        }
        return DocumentFileCompat.fromSimplePath(
                context,
                StorageId.PRIMARY,
                SimpleStorageHelper.PHOTON_CAMERA_RELATIVE_PATH,
                DocumentFileType.FOLDER,
                true
        );
    }

    /** Lists .json and .xml backup file names in DCIM/PhotonCamera. */
    public static String[] listBackupFileNames(Context context) {
        DocumentFile folder = getPhotonCameraFolder(context);
        if (folder == null || !folder.exists()) return new String[0];
        DocumentFile[] files = folder.listFiles();
        if (files == null) return new String[0];
        List<String> names = new ArrayList<>();
        for (DocumentFile f : files) {
            if (f == null || f.isDirectory()) continue;
            String name = f.getName();
            if (name != null && (name.endsWith(".json") || name.endsWith(".xml")))
                names.add(name);
        }
        names.sort(String::compareToIgnoreCase);
        return names.toArray(new String[0]);
    }

    /** Opens an OutputStream to create/overwrite a file in DCIM/PhotonCamera. Caller must close it. */
    public static OutputStream openOutputStream(Context context, String fileName) throws Exception {
        DocumentFile folder = getPhotonCameraFolder(context);
        if (folder == null || !folder.exists())
            throw new SecurityException("No storage access to DCIM/PhotonCamera");
        if (fileName == null || fileName.isEmpty())
            throw new IllegalArgumentException("fileName is empty");
        DocumentFile file = folder.findFile(fileName);
        if (file != null && file.exists()) file.delete();
        file = folder.createFile("application/json", fileName);
        if (file == null) throw new IOException("Failed to create file: " + fileName);
        OutputStream os = context.getContentResolver().openOutputStream(file.getUri(), "w");
        if (os == null) throw new IOException("Failed to open output stream for: " + fileName);
        return os;
    }

    /** Opens an InputStream to read a file from DCIM/PhotonCamera. Caller must close it. */
    public static InputStream openInputStream(Context context, String fileName) throws Exception {
        return openInputStreamByPath(context, PHOTON_CAMERA_RELATIVE_PATH + "/" + fileName);
    }

    /** Updates FileManager static paths from SAF accessible paths. */
    public static void updateFileManagerPaths(Context context) {
        if (context == null) return;
        try {
            Map<String, Set<String>> pathMap = DocumentFileCompat.getAccessibleAbsolutePaths(context);
            if (pathMap == null || pathMap.isEmpty()) return;
            for (Set<String> paths : pathMap.values()) {
                if (paths == null || paths.isEmpty()) continue;
                String base = paths.iterator().next();
                if (base == null) continue;
                if (!base.endsWith("/")) base += "/";
                String dcimPath = base.contains("DCIM") ? base : base + "DCIM/";
                if (!dcimPath.endsWith("/")) dcimPath += "/";
                FileManager.sDCIM_CAMERA    = new File(dcimPath + "Camera");
                FileManager.sPHOTON_DIR     = new File(dcimPath + "PhotonCamera");
                FileManager.sPHOTON_RAW_DIR = new File(dcimPath + "PhotonCamera/Raw");
                FileManager.sPHOTON_TUNING_DIR = new File(dcimPath + "PhotonCamera/Tuning");
                Log.d(TAG, "Updated paths from SAF: DCIM_CAMERA=" + FileManager.sDCIM_CAMERA);
                return;
            }
        } catch (Throwable t) {
            Log.e(TAG, "updateFileManagerPaths: " + t.getMessage());
        }
    }

    /** True if a file at the given path (relative to primary storage root) exists and is accessible. */
    public static boolean fileExistsByPath(Context context, String relativePath) {
        try {
            DocumentFile file = DocumentFileCompat.INSTANCE.fromSimplePath(context, StorageId.PRIMARY, relativePath);
            return file != null && file.exists();
        } catch (Throwable t) {
            Log.e(TAG, "fileExistsByPath: " + t.getMessage());
            return false;
        }
    }

    /** Opens an InputStream for a file at the given path relative to primary storage root. Caller must close it. */
    public static InputStream openInputStreamByPath(Context context, String relativePath) throws Exception {
        DocumentFile file = DocumentFileCompat.INSTANCE.fromSimplePath(context, StorageId.PRIMARY, relativePath);
        if (file == null || !file.exists())
            throw new java.io.FileNotFoundException("File not found: " + relativePath);
        InputStream is = context.getContentResolver().openInputStream(file.getUri());
        if (is == null) throw new IOException("Failed to open stream for: " + relativePath);
        return is;
    }

    /** Builds the initial path for RequestStorageAccessContract so the picker opens at DCIM. */
    public static FileFullPath createDcimInitialPath(Context context) {
        return new FileFullPath(context, StorageId.PRIMARY, DCIM_BASE_PATH);
    }

    /**
     * Creates a file at {@code absolutePath} via SAF and returns a detached raw POSIX fd for
     * native writing. Required on Android 11+ where the FUSE MediaProvider blocks {@code fopen()}
     * for non-image file types (e.g. {@code .flac}) inside DCIM directories.
     *
     * <p>SimpleStorage's {@code fromSimplePath} automatically resolves the SAF-granted tree and
     * navigates to any subdirectory under the granted root — no manual tree walking needed.
     *
     * @return raw file descriptor ≥ 0, or -1 on failure
     */
    public static int openFdForWrite(String absolutePath) {
        if (sContext == null || absolutePath == null) return -1;
        try {
            DocumentFile newFile = createDocumentFile(absolutePath);
            if (newFile == null) return -1;

            ParcelFileDescriptor pfd = sContext.getContentResolver()
                    .openFileDescriptor(newFile.getUri(), "w");
            if (pfd == null) return -1;
            return pfd.detachFd();

        } catch (Exception e) {
            Log.e(TAG, "openFdForWrite: " + e.getMessage());
            return -1;
        }
    }

    /** Creates only a new document; lookup/creation errors must not become an overwrite fallback. */
    public static int openFdForNewFile(String absolutePath) throws IOException {
        if (sContext == null) return -1;
        File target = new File(absolutePath);
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        String parent = target.getParent();
        if (parent == null || !parent.startsWith(root + File.separator)) return -1;
        DocumentFile created = null;
        try {
            DocumentFile directory = DocumentFileCompat.fromSimplePath(sContext, StorageId.PRIMARY,
                    parent.substring(root.length()).replaceAll("^/+", ""), DocumentFileType.FOLDER, true);
            if (directory == null || !directory.exists()) throw new IOException("RAW output directory unavailable");
            android.net.Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(
                    directory.getUri(), DocumentsContract.getDocumentId(directory.getUri()));
            try (Cursor cursor = sContext.getContentResolver().query(children,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                if (cursor == null) throw new IOException("RAW output collision lookup unavailable");
                while (cursor.moveToNext()) {
                    String name = cursor.getString(0);
                    if (name == null) throw new IOException("RAW output collision name unavailable");
                    if (target.getName().equals(name))
                        throw new java.nio.file.FileAlreadyExistsException(absolutePath);
                }
            }
            created = directory.createFile(guessMime(target.getName()), target.getName());
            if (created == null || !target.getName().equals(created.getName()))
                throw new IOException("RAW output could not be exclusively named");
            ParcelFileDescriptor fd = sContext.getContentResolver().openFileDescriptor(created.getUri(), "w");
            if (fd == null) throw new IOException("New RAW output could not be opened");
            try (ParcelFileDescriptor owned = fd) {
                return owned.detachFd();
            }
        } catch (IOException error) {
            if (created != null) {
                try {
                    if (!created.delete())
                        error.addSuppressed(
                                new IOException(
                                        "RAW output reservation cleanup failed"));
                } catch (RuntimeException cleanup) {
                    error.addSuppressed(cleanup);
                }
            }
            throw error;
        } catch (RuntimeException error) {
            IOException failure = new IOException(
                    "RAW output reservation failed", error);
            if (created != null) {
                try {
                    if (!created.delete())
                        failure.addSuppressed(
                                new IOException(
                                        "RAW output reservation cleanup failed"));
                } catch (RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /** Deletes one exact SAF-owned file without resolving or deleting any sibling. */
    public static void deleteFileByAbsPath(String absolutePath) throws IOException {
        if (sContext == null || absolutePath == null)
            throw new IOException("Storage helper is unavailable");
        File target = new File(absolutePath);
        String root = Environment.getExternalStorageDirectory().getAbsolutePath();
        String parent = target.getParent();
        if (parent == null || !parent.startsWith(root + File.separator))
            throw new IOException("Output is outside shared storage: " + absolutePath);
        DocumentFile directory;
        try {
            directory = DocumentFileCompat.fromSimplePath(
                    sContext,
                    StorageId.PRIMARY,
                    parent.substring(root.length()).replaceAll("^/+", ""),
                    DocumentFileType.FOLDER,
                    true);
            if (directory == null || !directory.exists())
                throw new IOException("Output directory unavailable");
            DocumentFile owned = directory.findFile(target.getName());
            if (owned == null) return;
            if (!owned.delete())
                throw new IOException("Owned output could not be deleted: " + absolutePath);
        } catch (IOException error) {
            throw error;
        } catch (RuntimeException error) {
            throw new IOException("Owned output lookup failed: " + absolutePath, error);
        }
    }

    /**
     * Creates a file at {@code absolutePath} via SAF and returns an {@link OutputStream} for
     * Java-side writing (text, JSON, CSV, etc.). Required on Android 11+ for the same FUSE
     * reasons as {@link #openFdForWrite}.
     *
     * <p>Falls back to {@code null} on failure; callers should fall back to
     * {@link java.nio.file.Files#newOutputStream} for app-specific directories.
     *
     * @return writable {@link OutputStream}, or {@code null} on failure
     */
    public static OutputStream openOutputStreamByAbsPath(String absolutePath) {
        if (sContext == null || absolutePath == null) return null;
        try {
            DocumentFile newFile = createDocumentFile(absolutePath);
            if (newFile == null) return null;
            return sContext.getContentResolver().openOutputStream(newFile.getUri(), "w");
        } catch (Exception e) {
            Log.e(TAG, "openOutputStreamByAbsPath: " + e.getMessage());
            return null;
        }
    }

    /**
     * Resolves the parent directory via SAF, deletes any pre-existing file with the same name,
     * and creates a new {@link DocumentFile} ready for writing.
     *
     * @return the new {@link DocumentFile}, or {@code null} on any failure
     */
    private static DocumentFile createDocumentFile(String absolutePath) {
        File target = new File(absolutePath);
        String fileName = target.getName();
        String parentAbs = target.getParent();
        if (parentAbs == null) return null;

        String storageRoot = Environment.getExternalStorageDirectory().getAbsolutePath();
        if (!parentAbs.startsWith(storageRoot)) return null;
        String relativeParent = parentAbs.substring(storageRoot.length()).replaceAll("^/+", "");

        DocumentFile parentDir = DocumentFileCompat.fromSimplePath(
                sContext, StorageId.PRIMARY, relativeParent, DocumentFileType.FOLDER, true);
        if (parentDir == null || !parentDir.exists()) {
            Log.e(TAG, "createDocumentFile: folder not found via SAF: " + relativeParent);
            return null;
        }

        DocumentFile existing = parentDir.findFile(fileName);
        if (existing != null) existing.delete();

        DocumentFile newFile = parentDir.createFile(guessMime(fileName), fileName);
        if (newFile == null)
            Log.e(TAG, "createDocumentFile: createFile failed for " + fileName);
        return newFile;
    }

    private static String guessMime(String fileName) {
        String lower = fileName.toLowerCase();
        if (lower.endsWith(".flac"))             return "audio/flac";
        if (lower.endsWith(".png"))              return "image/png";
        if (lower.endsWith(".jpg")
                || lower.endsWith(".jpeg"))      return "image/jpeg";
        if (lower.endsWith(".mp4"))              return "video/mp4";
        // SAF appends ".csv" to the unregistered ".gcsv" suffix for text/csv.
        if (lower.endsWith(".csv"))              return "text/csv";
        if (lower.endsWith(".txt"))              return "text/plain";
        if (lower.endsWith(".json"))             return "application/json";
        return "application/octet-stream";
    }
}
