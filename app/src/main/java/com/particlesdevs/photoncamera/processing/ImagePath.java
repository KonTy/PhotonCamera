package com.particlesdevs.photoncamera.processing;

import com.particlesdevs.photoncamera.util.FileManager;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ImagePath {
    public static String generateNewFileName(String prefix) {
        return prefix + "_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
    }



    public static Path newDNGFilePath() {
        return getNewImageFilePath("dng");
    }

    /** Debug copy of a multi-cell RAW frame with its native CFA. */
    public static Path newNativeCfaDngFilePath() {
        return getImageFilePath(generateNewFileName("IMG") + "_NATIVECFA", "dng");
    }

    /** Debug copy of one remosaiced bracket frame. */
    public static Path newBracketFrameDngFilePath(String base, int index) {
        return getImageFilePath(base + "_BRK" + index, "dng");
    }

    public static String newImageBaseName() {
        return generateNewFileName("IMG");
    }

    public static Path newImageFilePath() {
        return getNewImageFilePath("");
    }

    public static Path getNewImageFilePath(String extension) {
        return getImageFilePath(generateNewFileName("IMG"), extension);
    }

    static Path getImageFilePath(String name, String extension) {
        File dir = FileManager.sDCIM_CAMERA;
        return getImageFilePath(dir.toPath(), name, extension);
    }

    static Path getImageFilePath(Path directory, String name, String extension) {
        if (directory == null || name == null || extension == null)
            throw new IllegalArgumentException("Image output parts are required");
        return directory.resolve(extension.isEmpty() ? name : name + '.' + extension);
    }

    public static Path getNewImageFolderPath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("IMG"));
    }

    public static Path getNewVideoFolderPath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("VID"));
    }

    public static Path newTimelapseFilePath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("TIMELAPSE") + ".mp4");
    }

    /** Short readable name, e.g. HYPERLAPSE_20261209_203122_60x.mp4; a numeric suffix avoids collisions. */
    public static Path newHyperlapseFilePath(int speed) {
        File dir = FileManager.sDCIM_CAMERA;
        String base = generateNewFileName("HYPERLAPSE") + "_" + speed + "x";
        Path path = Paths.get(dir.getAbsolutePath(), base + ".mp4");
        for (int n = 2; path.toFile().exists(); n++)
            path = Paths.get(dir.getAbsolutePath(), base + "_" + n + ".mp4");
        return path;
    }

    /** Unrendered hyperlapse sources and .lapse sidecars live directly in the one media folder. */
    public static Path lapseSourceDir() {
        return FileManager.sDCIM_CAMERA.toPath();
    }

    public static String lapseSourceName(int speed) {
        return generateNewFileName("HYPERLAPSE_SOURCE") + "_" + speed + "x";
    }

    public static Path newSuperSteadyFilePath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(),
                generateNewFileName("SUPER_STEADY") + "_"
                        + java.util.UUID.randomUUID() + ".mp4");
    }

    public static Path newPanoramaFilePath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("PANORAMA") + ".jpg");
    }
}
