// Host harness: runs the exact production stitcher (panorama_core.cpp) without a phone.
//
//   harness synth <outdir> [frames=6] [fov=70] [overlap=0.38] [source.jpg|-] [screen|screen-rot270]
//       screen: each frame is rendered as the 3168x1440 landscape screen (4:3 viewfinder,
//       rounded corners, blurred letterbox) and cropped with the app's content-rect rule.
//       screen-rot270: additionally rotated 270 degrees like the first broken build.
//       Renders a horizontal sweep of pinhole frames (1440x1080, like the preview grab) from a
//       procedural scene or from source.jpg treated as a 360x90 degree equirectangular image,
//       adds gyro noise, stitches them and checks size, aspect and black borders.
//   harness stitch <out.jpg> <fov> <yaw1,yaw2,...> <frame1.jpg> ...
//       Stitches real frames (for example pulled from a sweep workspace) with their yaw angles.
#include "../../../app/src/main/cpp/panorama_core.h"

#include <opencv2/core.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/imgproc.hpp>

#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>
#include <sstream>

namespace {

constexpr double kPi = 3.14159265358979323846;

cv::Mat proceduralScene(int width, int height) {
    cv::Mat scene(height, width, CV_8UC3);
    std::mt19937 rng(7);
    for (int y = 0; y < height; ++y)
        for (int x = 0; x < width; ++x)
            scene.at<cv::Vec3b>(y, x) = y < height / 2
                    ? cv::Vec3b(230 - y * 80 / height, 190, 150)
                    : cv::Vec3b(70, 110 + y * 40 / height, 60);
    std::uniform_int_distribution<int> px(0, width - 1), py(0, height - 1), size(8, 120), color(0, 255);
    for (int i = 0; i < 1600; ++i) {
        cv::Scalar c(color(rng), color(rng), color(rng));
        cv::Point p(px(rng), py(rng));
        switch (i % 3) {
            case 0: cv::rectangle(scene, p, p + cv::Point(size(rng), size(rng)), c, cv::FILLED); break;
            case 1: cv::circle(scene, p, size(rng) / 2, c, cv::FILLED); break;
            default: cv::line(scene, p, p + cv::Point(size(rng), size(rng) - 60), c, 3); break;
        }
    }
    for (int x = 0; x < width; x += width / 24)  // vertical "building edges" reveal bent warps
        cv::line(scene, {x, height / 5}, {x, height * 4 / 5}, cv::Scalar(20, 20, 20), 6);
    return scene;
}

// Pinhole view at the given yaw from an equirectangular scene spanning 360 x 90 degrees.
cv::Mat render(const cv::Mat& scene, double yawDegrees, double fovDegrees, int w, int h) {
    const double f = (w / 2.0) / std::tan(fovDegrees * kPi / 360.0);
    cv::Mat mapX(h, w, CV_32F), mapY(h, w, CV_32F);
    const double yaw = yawDegrees * kPi / 180.0;
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x) {
            const double dx = x - w / 2.0, dy = y - h / 2.0;
            const double az = yaw + std::atan2(dx, f);
            const double el = std::atan2(dy, std::hypot(dx, f));
            mapX.at<float>(y, x) = static_cast<float>(std::fmod(az / (2 * kPi) + 10.0, 1.0) * scene.cols);
            mapY.at<float>(y, x) = static_cast<float>((el / (kPi / 2) + 0.5) * scene.rows);
        }
    cv::Mat out;
    cv::remap(scene, out, mapX, mapY, cv::INTER_LINEAR, cv::BORDER_REFLECT);
    return out;
}

// Emulates the on-device grab: the 4:3 viewfinder is letterboxed into a 3168x1440 screen with a
// blurred backdrop and rounded corners; GLPreview.cameraContentRect() keeps the sharp rect inset
// by ceil(0.3 * radius) + 1 so neither the letterbox nor the corner cut-outs reach a frame.
constexpr int kScreenW = 3168, kScreenH = 1440, kCornerRadius = 40;
cv::Rect sharpRect() { return {(kScreenW - 1920) / 2, 0, 1920, kScreenH}; }
cv::Rect contentRectRule() {
    const int inset = static_cast<int>(std::ceil(kCornerRadius * 0.3)) + 1;
    const cv::Rect r = sharpRect();
    return {r.x + inset, r.y + inset, r.width - 2 * inset, r.height - 2 * inset};
}
double contentWidth() { return contentRectRule().width; }
double contentHeight() { return contentRectRule().height; }

cv::Mat screenGrab(const cv::Mat& cameraFrame) {
    cv::Mat screen(kScreenH, kScreenW, CV_8UC3);
    cv::Mat backdrop;
    cv::resize(cameraFrame, backdrop, screen.size());
    cv::GaussianBlur(backdrop, backdrop, cv::Size(0, 0), 25);
    backdrop.copyTo(screen);
    const cv::Rect sharp = sharpRect();
    cv::Mat viewfinder;
    cv::resize(cameraFrame, viewfinder, sharp.size(), 0, 0, cv::INTER_LINEAR);
    cv::Mat mask(sharp.size(), CV_8U, cv::Scalar(255));
    for (int cy : {kCornerRadius, sharp.height - kCornerRadius - 1})
        for (int cx : {kCornerRadius, sharp.width - kCornerRadius - 1})
            for (int y = 0; y < sharp.height; ++y)
                for (int x = 0; x < sharp.width; ++x)
                    if ((x < kCornerRadius || x >= sharp.width - kCornerRadius)
                            && (y < kCornerRadius || y >= sharp.height - kCornerRadius)
                            && std::abs(x - cx) <= kCornerRadius && std::abs(y - cy) <= kCornerRadius
                            && std::hypot(x - cx, y - cy) > kCornerRadius)
                        mask.at<uchar>(y, x) = 0;
    for (int y = 0; y < sharp.height; ++y)  // corner cut-outs show pure magenta so leaks are obvious
        for (int x = 0; x < sharp.width; ++x)
            if (!mask.at<uchar>(y, x)) viewfinder.at<cv::Vec3b>(y, x) = cv::Vec3b(255, 0, 255);
    viewfinder.copyTo(screen(sharp));
    return screen(contentRectRule()).clone();
}

bool letterboxed(const cv::Mat& frame) {
    cv::Mat magenta;
    cv::inRange(frame, cv::Scalar(250, 0, 250), cv::Scalar(255, 5, 255), magenta);
    return cv::countNonZero(magenta) > 0;
}

int stitch(const std::vector<std::string>& frames, const std::vector<double>& yaws, double fov,
           const std::string& out, int& w, int& h) {
    std::string note;
    PanoramaGeometry geometry;
    const auto t0 = std::chrono::steady_clock::now();
    const std::string error = panoramaStitch(frames, yaws, fov, out, [](int) {},
            [] { return false; }, w, h, note, geometry, 0);
    const double s = std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count();
    if (!error.empty()) {
        std::printf("FAIL: %s (%.2fs)\n", error.c_str(), s);
        return 1;
    }
    std::printf("stitched %zu frames -> %dx%d in %.2fs; %s\n", frames.size(), w, h, s, note.c_str());
    return 0;
}

}  // namespace

int main(int argc, char** argv) {
    if (argc >= 3 && std::string(argv[1]) == "synth") {
        const std::string dir = argv[2];
        const int count = argc > 3 ? std::atoi(argv[3]) : 6;
        const double fov = argc > 4 ? std::atof(argv[4]) : 70.0;
        const double overlap = argc > 5 ? std::atof(argv[5]) : 0.38;
        cv::Mat scene = argc > 6 && std::string(argv[6]) != "-" ? cv::imread(argv[6])
                                                                : proceduralScene(7200, 1800);
        const std::string screen = argc > 7 ? argv[7] : "";
        if (scene.empty()) return 2;
        const double step = fov * (1.0 - overlap);
        std::mt19937 rng(11);
        std::normal_distribution<double> gyroNoise(0.0, 1.0);
        std::vector<std::string> frames;
        std::vector<double> yaws;
        for (int i = 0; i < count; ++i) {
            const double truth = 20.0 + i * step;
            const std::string path = dir + "/f" + std::to_string(i) + ".jpg";
            cv::Mat frame = render(scene, truth, fov, 1440, 1080);
            if (!screen.empty()) {
                frame = screenGrab(frame);
                if (screen == "screen-rot270") cv::rotate(frame, frame, cv::ROTATE_90_COUNTERCLOCKWISE);
                if (screen == "screen" && (frame.cols <= frame.rows || letterboxed(frame))) {
                    std::printf("FAIL frame %d is %dx%d or contains letterbox pixels\n", i,
                                frame.cols, frame.rows);
                    return 1;
                }
            }
            cv::imwrite(path, frame, {cv::IMWRITE_JPEG_QUALITY, 92});
            frames.push_back(path);
            yaws.push_back(truth + gyroNoise(rng));
        }
        int w = 0, h = 0;
        const std::string out = dir + "/panorama.jpg";
        if (stitch(frames, yaws, fov, out, w, h) != 0) return 1;
        // A good sweep is wide, keeps most of the frame height and has no black borders.
        const double sweep = step * (count - 1) + fov;
        const double focal = 720.0 / std::tan(fov * kPi / 360.0);
        const double frameWidth = screen.empty() ? 1440.0 : contentWidth();
        const double expectedWidth = (frameWidth / 2.0) / std::tan(fov * kPi / 360.0) * sweep * kPi / 180.0;
        (void) focal;
        cv::Mat result = cv::imread(out, cv::IMREAD_GRAYSCALE);
        cv::Mat dark = result <= 2;
        const double darkShare = cv::countNonZero(dark) / static_cast<double>(result.total());
        if (screen == "screen-rot270") {  // only robustness: must not throw, must write an image
            std::printf("PASS (robustness) %dx%d\n", w, h);
            return 0;
        }
        const double frameHeight = screen.empty() ? 1080.0 : contentHeight();
        const bool ok = w > expectedWidth * 0.6 && w < expectedWidth * 1.6 && h > frameHeight * 0.6
                && h < frameHeight * 1.6 && darkShare < 0.01;
        std::printf("%s width %d (expected ~%.0f), height %d, black %.2f%%\n", ok ? "PASS" : "FAIL",
                    w, expectedWidth, h, darkShare * 100.0);
        return ok ? 0 : 1;
    }
    if (argc >= 6 && std::string(argv[1]) == "stitch") {
        std::vector<double> yaws;
        std::stringstream list(argv[4]);
        for (std::string item; std::getline(list, item, ',');) yaws.push_back(std::atof(item.c_str()));
        std::vector<std::string> frames(argv + 5, argv + argc);
        int w = 0, h = 0;
        return stitch(frames, yaws, std::atof(argv[3]), argv[2], w, h);
    }
    std::fprintf(stderr, "usage: harness synth <dir> [frames] [fov] [overlap] [source.jpg]\n"
                         "       harness stitch <out.jpg> <fov> <yaw,...> <frame.jpg>...\n");
    return 2;
}
