#pragma once

#include <functional>
#include <string>
#include <vector>

struct PanoramaGeometry {
    int canvasWidth = 0;      // valid-pixel bounding width before the inscribed crop
    int canvasHeight = 0;
    bool reprojected = false; // true only for the spherical (equirectangular-like) stitch
    bool cropped = false;
    int framesUsed = 0;
};

// Stitches JPEG files into one panorama JPEG. Returns an empty string on success,
// otherwise the failure reason. Shared by the JNI wrapper and the host test harness.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note,
                           PanoramaGeometry& geometry);
