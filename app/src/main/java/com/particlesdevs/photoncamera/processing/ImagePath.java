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

    public static Path newImageFilePath() {
        return getNewImageFilePath("");
    }

    public static Path getNewImageFilePath(String extension) {
        return getImageFilePath(generateNewFileName("IMG"), extension);
    }

    static Path getImageFilePath(String name, String extension) {
        File dir = FileManager.sDCIM_CAMERA;
        if (extension.equalsIgnoreCase("dng")) {
            dir = FileManager.sPHOTON_RAW_DIR;
        }
        return getImageFilePath(dir.toPath(), name, extension);
    }

    static Path getImageFilePath(Path directory, String name, String extension) {
        if (directory == null || name == null || extension == null)
            throw new IllegalArgumentException("Image output parts are required");
        return directory.resolve(extension.isEmpty() ? name : name + '.' + extension);
    }

    public static Path getNewImageFolderPath() {
        File dir = FileManager.sPHOTON_RAW_DIR;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("IMG"));
    }

    public static Path getNewVideoFolderPath() {
        File dir = FileManager.sPHOTON_RAW_DIR;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("VID"));
    }

    public static Path newTimelapseFilePath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(), generateNewFileName("TIMELAPSE") + ".mp4");
    }

    public static Path newHyperlapseFilePath() {
        File dir = FileManager.sDCIM_CAMERA;
        return Paths.get(dir.getAbsolutePath(),
                generateNewFileName("HYPERLAPSE") + "_"
                        + java.util.UUID.randomUUID() + ".mp4");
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
