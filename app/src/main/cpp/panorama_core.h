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
    int cropX = 0;            // crop offset inside the pre-crop canvas
    int cropY = 0;
    int canvasX = 0;          // pre-crop canvas origin in the full sphere (spherical path only)
    int canvasY = 0;
    // Exact placement of the output inside the full equirectangular sphere; only valid when the
    // spherical stitch could reproduce its canvas from the estimated cameras.
    bool gpanoValid = false;
    int sweepAxis = 0;        // 0 horizontal, 1 vertical (stitched rotated, output rotated back)
    int fullWidth = 0;
    int fullHeight = 0;
    int cropLeft = 0;
    int cropTop = 0;
    // 0 feature registration, 1 gyro cameras, 2 gyro registered seam, 3 sensor paste.
    int method = 0;
    // Per neighbouring pair (rotation stitch): turn in degrees, RMS ray residual in pixels
    // (-1 when the gyro was used) and RANSAC inliers.
    std::vector<double> pairDegrees;
    std::vector<double> pairResidualPx;
    std::vector<int> pairInliers;
};

// Stitches JPEG files into one panorama JPEG. Returns an empty string on success,
// otherwise the failure reason. Shared by the JNI wrapper and the host test harness.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note,
                           PanoramaGeometry& geometry, int sweepAxis = 0,
                           const std::vector<double>& pitchDegrees = {},
                           const std::vector<double>& rollDegrees = {});
