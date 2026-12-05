#pragma once

#include <functional>
#include <string>
#include <vector>

// Stitches JPEG files into one panorama JPEG. Returns an empty string on success,
// otherwise the failure reason. Shared by the JNI wrapper and the host test harness.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note);
