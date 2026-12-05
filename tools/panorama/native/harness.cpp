// Host harness: runs the exact production stitcher (panorama_core.cpp) on JPEG frames.
// usage: harness out.jpg frame1.jpg frame2.jpg ...
#include "../../../app/src/main/cpp/panorama_core.h"

#include <chrono>
#include <cstdio>

int main(int argc, char** argv) {
    if (argc < 4) return 2;
    std::vector<std::string> frames(argv + 2, argv + argc);
    std::vector<double> yaws;
    for (size_t i = 0; i < frames.size(); ++i) yaws.push_back(30.0 * i);
    int w = 0, h = 0;
    std::string note;
    auto t0 = std::chrono::steady_clock::now();
    std::string error = panoramaStitch(frames, yaws, 66.0, argv[1], [](int) {},
            [] { return false; }, w, h, note);
    double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    if (!error.empty()) { std::printf("FAIL: %s (%.1fs)\n", error.c_str(), s); return 1; }
    std::printf("OK %dx%d (%.1fs) %s\n", w, h, s, note.c_str());
    return 0;
}
