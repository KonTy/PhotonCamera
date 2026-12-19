// Host harness: runs the exact production stitcher (panorama_core.cpp) without a phone.
//
//   harness synth <outdir> [frames=6] [fov=70] [overlap=0.38] [source.jpg|-] [screen|screen-rot270]
//       screen: each frame is rendered as the 3168x1440 landscape screen (4:3 viewfinder,
//       rounded corners, blurred letterbox) and cropped with the app's content-rect rule.
//       screen-rot270: additionally rotated 270 degrees like the first broken build.
//       A 9th argument "tilt" makes the sweep dip and roll; the horizon must stay level.
//       Renders a horizontal sweep of pinhole frames (1440x1080, like the preview grab) from a
//       procedural scene or from source.jpg treated as a 360x90 degree equirectangular image,
//       adds gyro noise, stitches them and checks size, aspect and black borders.
//   harness replay <dir>
//       Re-stitches a kept sweep (files/panorama-debug/<ts>/ with manifest.json) and checks
//       optional expect.txt lines "pair minDeg maxDeg maxResidualPx" (pair k = frames k-1..k).
//   harness stitch <out.jpg> <fov> <yaw[:pitch:roll],...> <frame1.jpg> ...
//       Stitches real frames (for example pulled from a sweep workspace) with their yaw angles.
#include "../../../app/src/main/cpp/panorama_core.h"

#include <opencv2/core.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/imgproc.hpp>

#include <chrono>
#include <cmath>
#include <cstdio>
#include <algorithm>
#include <random>
#include <fstream>
#include <iterator>
#include <sstream>

namespace {

constexpr double kPi = 3.14159265358979323846;
#ifndef ROLL_SIGN
#define ROLL_SIGN 1.0
#endif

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
        if (std::abs(p.y - height / 2) < height / 7) continue;  // keep the horizon measurable
        switch (i % 3) {
            case 0: cv::rectangle(scene, p, p + cv::Point(size(rng), size(rng)), c, cv::FILLED); break;
            case 1: cv::circle(scene, p, size(rng) / 2, c, cv::FILLED); break;
            default: cv::line(scene, p, p + cv::Point(size(rng), size(rng) - 60), c, 3); break;
        }
    }
    for (int x = 0; x < width; x += width / 24)  // vertical "building edges" reveal bent warps
        cv::line(scene, {x, height / 5}, {x, height * 4 / 5}, cv::Scalar(20, 20, 20), 6);
    // Horizon texture so feature matching still works around it.
    std::uniform_int_distribution<int> gap(20, 70), tall(4, 60);
    for (int x = 0; x < width; x += gap(rng))
        cv::rectangle(scene, {x, height / 2 - 3 - tall(rng)}, {x + 4 + tall(rng) / 4, height / 2 - 3},
                      cv::Scalar(color(rng) / 2, color(rng) / 2, color(rng)), cv::FILLED);
    return scene;
}

// Pinhole view from an equirectangular scene spanning 360 x 90 degrees. The camera turns by yaw
// about the vertical, then tilts by pitch (lens up positive) and rolls about the optical axis.
cv::Mat render(const cv::Mat& scene, double yawDegrees, double fovDegrees, int w, int h,
               double pitchDegrees = 0.0, double rollDegrees = 0.0) {
    const double f = (w / 2.0) / std::tan(fovDegrees * kPi / 360.0);
    cv::Mat mapX(h, w, CV_32F), mapY(h, w, CV_32F);
    const double yaw = yawDegrees * kPi / 180.0;
    const double cp = std::cos(pitchDegrees * kPi / 180.0), sp = std::sin(pitchDegrees * kPi / 180.0);
    const double cr = std::cos(rollDegrees * kPi / 180.0), sr = std::sin(rollDegrees * kPi / 180.0);
    for (int y = 0; y < h; ++y)
        for (int x = 0; x < w; ++x) {
            double dx = x - w / 2.0, dy = y - h / 2.0, dz = f;
            const double rx = dx * cr - dy * sr, ry = dx * sr + dy * cr;  // roll
            dx = rx; dy = ry;
            const double ty = dy * cp - dz * sp, tz = dy * sp + dz * cp;  // pitch (y down)
            dy = ty; dz = tz;
            const double az = yaw + std::atan2(dx, dz);
            const double el = std::atan2(dy, std::hypot(dx, dz));
            mapX.at<float>(y, x) = static_cast<float>(std::fmod(az / (2 * kPi) + 10.0, 1.0) * scene.cols);
            mapY.at<float>(y, x) = static_cast<float>((el / (kPi / 2) + 0.5) * scene.rows);
        }
    cv::Mat out;
    cv::remap(scene, out, mapX, mapY, cv::INTER_LINEAR, cv::BORDER_REFLECT);
    return out;
}

// Spread (px) of the procedural horizon (sky above, green below) across the panorama: a level,
// step-free result keeps it near zero.
int horizonSpread(const cv::Mat& image) {
    std::vector<int> medians;
    for (int x0 = 0; x0 + 40 <= image.cols; x0 += 40) {
        std::vector<int> rows;
        for (int x = x0; x < x0 + 40; ++x)
            for (int y = 0; y + 12 < image.rows; ++y) {
                bool ground = true;
                for (int k = 0; k < 12 && ground; ++k) {
                    const cv::Vec3b p = image.at<cv::Vec3b>(y + k, x);
                    ground = std::abs(p[0] - 70) < 30 && std::abs(p[2] - 60) < 30
                            && p[1] > 95 && p[1] < 175;
                }
                if (ground) { rows.push_back(y); break; }
            }
        if (rows.size() < 10) continue;
        std::nth_element(rows.begin(), rows.begin() + rows.size() / 2, rows.end());
        medians.push_back(rows[rows.size() / 2]);
    }
    if (medians.size() < 3) return -1;
    std::sort(medians.begin(), medians.end());
    // Ignore the outer tenth: drawn shapes can sit on the horizon in a few bins.
    const size_t cut = medians.size() / 10;
    return medians[medians.size() - 1 - cut] - medians[cut];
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
           const std::string& out, int& w, int& h, const std::vector<double>& pitch = {},
           const std::vector<double>& roll = {}, PanoramaGeometry* geometryOut = nullptr) {
    std::string note;
    PanoramaGeometry local;
    PanoramaGeometry& geometry = geometryOut ? *geometryOut : local;
    const auto t0 = std::chrono::steady_clock::now();
    const std::string error = panoramaStitch(frames, yaws, fov, out, [](int) {},
            [] { return false; }, w, h, note, geometry, 0, pitch, roll);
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
        const std::string screen = argc > 7 && std::string(argv[7]) != "-" ? argv[7] : "";
        // tilt: the sweep dips and rolls (pitch 4..10 deg, roll -3..3 deg) like a hand-held phone.
        const bool tilted = argc > 8 && std::string(argv[8]) == "tilt";
        std::vector<double> pitches, rolls;
        if (scene.empty()) return 2;
        const double step = fov * (1.0 - overlap);
        std::mt19937 rng(11);
        std::normal_distribution<double> gyroNoise(0.0, 1.0);
        std::vector<std::string> frames;
        std::vector<double> yaws;
        for (int i = 0; i < count; ++i) {
            const double truth = 20.0 + i * step;
            const std::string path = dir + "/f" + std::to_string(i) + ".jpg";
            const double pitch = tilted ? 7.0 + 3.0 * std::sin(i * 1.3) : 0.0;
            const double roll = tilted ? 3.0 * std::cos(i * 0.9) : 0.0;
            cv::Mat frame = render(scene, truth, fov, 1440, 1080, pitch, roll);
            // Same sign the device sweeps showed: the photometric search on real frames
            // (20261218_150249) converged to the gyro's own pitch, uncorrected.
            pitches.push_back(pitch + 0.3 * gyroNoise(rng));
            rolls.push_back(ROLL_SIGN * roll + 0.3 * gyroNoise(rng));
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
        if (stitch(frames, yaws, fov, out, w, h, pitches, rolls) != 0) return 1;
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
        cv::Mat color = cv::imread(out);
        const int spread = argc > 6 && std::string(argv[6]) != "-" ? 0 : horizonSpread(color);
        const bool ok = w > expectedWidth * 0.6 && w < expectedWidth * 1.6 && h > frameHeight * 0.5
                && h < frameHeight * 1.6 && darkShare < 0.01 && spread >= 0 && spread < h * 0.025;  // 2.5% of the height
        std::printf("%s width %d (expected ~%.0f), height %d, black %.2f%%, horizon spread %dpx\n",
                    ok ? "PASS" : "FAIL", w, expectedWidth, h, darkShare * 100.0, spread);
        return ok ? 0 : 1;
    }
    if (argc >= 3 && std::string(argv[1]) == "replay") {
        // replay <dir>: runs the kept sweep's manifest "harness" line on its frames, writes
        // <dir>/out.jpg and checks <dir>/expect.txt lines "pair minDeg maxDeg maxResidualPx".
        const std::string dir = argv[2];
        std::ifstream in(dir + "/manifest.json");
        std::string json((std::istreambuf_iterator<char>(in)), std::istreambuf_iterator<char>());
        const size_t key = json.find("\"harness\"");
        const size_t colon = key == std::string::npos ? key : json.find(':', key);
        const size_t quote = colon == std::string::npos ? colon : json.find('"', colon);
        if (quote == std::string::npos) { std::printf("FAIL no harness line in %s\n", dir.c_str()); return 1; }
        const size_t start = quote + 1, end = json.find('"', start);
        std::stringstream line(json.substr(start, end - start));
        std::vector<std::string> words;
        for (std::string word; line >> word;) words.push_back(word);
        if (words.size() < 6) return 1;
        std::vector<double> yaws, pitches, rolls;
        std::stringstream list(words[4]);
        for (std::string item; std::getline(list, item, ',');) {
            double v[3] = {0, 0, 0};
            std::stringstream parts(item);
            std::string part;
            for (int k = 0; k < 3 && std::getline(parts, part, ':'); ++k) v[k] = std::atof(part.c_str());
            yaws.push_back(v[0]);
            pitches.push_back(v[1]);
            rolls.push_back(v[2]);
        }
        std::vector<std::string> frames;
        for (size_t k = 5; k < words.size(); ++k) frames.push_back(dir + "/" + words[k]);
        int w = 0, h = 0;
        PanoramaGeometry geometry;
        if (stitch(frames, yaws, std::atof(words[3].c_str()), dir + "/out.jpg", w, h, pitches, rolls,
                   &geometry) != 0) return 1;
        cv::Mat result = cv::imread(dir + "/out.jpg", cv::IMREAD_GRAYSCALE);
        const double darkShare = cv::countNonZero(result <= 2) / static_cast<double>(result.total());
        bool ok = darkShare < 0.01;
        std::ifstream expect(dir + "/expect.txt");
        for (int pair; expect >> pair;) {
            double lo, hi, residual;
            expect >> lo >> hi >> residual;
            const size_t k = static_cast<size_t>(pair - 1);
            const bool have = k < geometry.pairDegrees.size();
            const double deg = have ? geometry.pairDegrees[k] : -1, res = have ? geometry.pairResidualPx[k] : -1;
            const bool pass = have && deg >= lo && deg <= hi && res >= 0 && res <= residual;
            std::printf("  pair %d-%d %.1fdeg residual %.1fpx (want %.0f..%.0f, <%.1f) %s\n", pair - 1, pair,
                        deg, res, lo, hi, residual, pass ? "ok" : "BAD");
            ok = ok && pass;
        }
        std::printf("%s replay %s -> %dx%d, black %.2f%%\n", ok ? "PASS" : "FAIL", dir.c_str(), w, h,
                    darkShare * 100.0);
        return ok ? 0 : 1;
    }
    if (argc >= 6 && std::string(argv[1]) == "stitch") {
        // Each angle is yaw or yaw:pitch:roll (degrees), as in the kept sweep's manifest.
        std::vector<double> yaws, pitches, rolls;
        std::stringstream list(argv[4]);
        for (std::string item; std::getline(list, item, ',');) {
            double v[3] = {0, 0, 0};
            std::stringstream parts(item);
            std::string part;
            for (int k = 0; k < 3 && std::getline(parts, part, ':'); ++k) v[k] = std::atof(part.c_str());
            yaws.push_back(v[0]);
            pitches.push_back(v[1]);
            rolls.push_back(v[2]);
        }
        std::vector<std::string> frames(argv + 5, argv + argc);
        int w = 0, h = 0;
        return stitch(frames, yaws, std::atof(argv[3]), argv[2], w, h, pitches, rolls);
    }
    std::fprintf(stderr, "usage: harness synth <dir> [frames] [fov] [overlap] [source.jpg]\n"
                         "       harness stitch <out.jpg> <fov> <yaw,...> <frame.jpg>...\n");
    return 2;
}
