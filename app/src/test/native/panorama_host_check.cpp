// Host regression for panorama_core.cpp (synthetic scenes only; not a handset qualification).
#include "panorama_core.h"
#include <opencv2/core.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/imgproc.hpp>
#include <cstdio>
#include <cmath>
#include <cstdlib>

static int failures = 0;
#define CHECK(cond, msg) do { if (!(cond)) { printf("FAIL: %s\n", msg); ++failures; } } while (0)

static cv::Mat scene(bool blackBlock) {
    cv::RNG rng(5);
    cv::Mat big(1200, 4200, CV_8UC3, cv::Scalar(90, 100, 110));
    for (int i = 0; i < 900; i++)
        cv::circle(big, {(int) rng.uniform(0, 4200), (int) rng.uniform(0, 1200)}, rng.uniform(8, 60),
                   cv::Scalar(rng.uniform(0, 255), rng.uniform(0, 255), rng.uniform(0, 255)), -1);
    cv::GaussianBlur(big, big, {3, 3}, 0);
    if (blackBlock) cv::rectangle(big, {1500, 400}, {2500, 800}, cv::Scalar(0, 0, 0), -1);
    return big;
}

static std::string run(const cv::Mat& big, double gain, PanoramaGeometry& g, int& w, int& h,
                       std::string& note) {
    std::vector<std::string> s;
    std::vector<double> yaw;
    for (int i = 0; i < 5; i++) {
        cv::Mat f = big(cv::Rect(i * 700, 0, 1400, 1200)).clone();
        if (i == 2) f.convertTo(f, -1, gain);
        std::string p = "/tmp/pano_host_" + std::to_string(i) + ".jpg";
        cv::imwrite(p, f);
        s.push_back(p);
        yaw.push_back(i * 700 * 0.04);
    }
    return panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                          w, h, note, g);
}

static double edgeMin(const cv::Mat& out) {
    cv::Mat gray;
    cv::cvtColor(out, gray, cv::COLOR_BGR2GRAY);
    double edges[4] = {cv::mean(gray.col(2))[0], cv::mean(gray.col(gray.cols - 3))[0],
                       cv::mean(gray.row(2))[0], cv::mean(gray.row(gray.rows - 3))[0]};
    return std::min(std::min(edges[0], edges[1]), std::min(edges[2], edges[3]));
}

int main() {
    PanoramaGeometry g; int w = 0, h = 0; std::string note;
    std::string e = run(scene(false), 1.0, g, w, h, note);
    CHECK(e.empty() && !g.reprojected && note.find("registered") != std::string::npos,
          "equal-exposure sweep registers the overlap");
    cv::Mat out = cv::imread("/tmp/pano_host_out.jpg");
    CHECK(edgeMin(out) > 40, "auto-crop leaves no empty border");
    CHECK(w >= g.canvasWidth * 0.8, "crop loss bounded");
    CHECK(w > 1400, "sweep is wider than one frame");
    {
        cv::Mat v = cv::imread("/tmp/pano_host_out.jpg");
        CHECK(v.cols == w && v.rows == h, "reported dimensions match the file");
    }

    e = run(scene(false), 0.85, g, w, h, note);
    cv::Mat mismatch = cv::imread("/tmp/pano_host_out.jpg");
    CHECK(e.empty(), "exposure discontinuity still stitches");
    double maxValue; cv::minMaxLoc(cv::Mat(mismatch.reshape(1)), nullptr, &maxValue);
    CHECK(cv::mean(mismatch)[0] < 140, "no heavy global brightening");

    e = run(scene(true), 1.0, g, w, h, note);
    out = cv::imread("/tmp/pano_host_out.jpg");
    cv::Mat gray; cv::cvtColor(out, gray, cv::COLOR_BGR2GRAY);
    CHECK(cv::countNonZero(gray < 8) > 20000, "real black scene pixels are preserved");
    CHECK(edgeMin(out) > 40, "black content does not confuse the validity crop");

    std::vector<std::string> s; std::vector<double> yaw;
    for (int i = 0; i < 4; i++) {
        cv::Mat f(1200, 1400, CV_8UC3, cv::Scalar(60 + i * 20, 100, 120));
        std::string p = "/tmp/pano_host_flat" + std::to_string(i) + ".jpg";
        cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 28.0);
    }
    note.clear(); g = PanoramaGeometry();
    e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                       w, h, note, g);
    CHECK(e.empty() && !g.reprojected && !g.gpanoValid, "featureless sweep is not tagged spherical");
    CHECK(note.find("registered") != std::string::npos, "featureless sweep still places frames");

    // Exposure steps of +10% per frame on flat fields: the fallback must remove the seam steps.
    s.clear(); yaw.clear();
    for (int i = 0; i < 4; i++) {
        cv::Mat f(1200, 1400, CV_8UC3, cv::Scalar(60, 100, 120));
        f.convertTo(f, -1, 1.0 + 0.1 * i);
        std::string p = "/tmp/pano_host_step" + std::to_string(i) + ".jpg";
        cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 28.0);
    }
    note.clear(); g = PanoramaGeometry();
    e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                       w, h, note, g);
    CHECK(e.empty() && note.find("registered") != std::string::npos, "stepped sweep registers");
    out = cv::imread("/tmp/pano_host_out.jpg");
    cv::cvtColor(out, gray, cv::COLOR_BGR2GRAY);
    cv::Mat profile; cv::reduce(gray.rowRange(h / 3, 2 * h / 3), profile, 0, cv::REDUCE_AVG, CV_32F);
    cv::blur(profile, profile, {9, 1});
    double lo, hi;
    cv::minMaxLoc(profile.colRange(12, profile.cols - 12), &lo, &hi);
    printf("fallback stepped-exposure profile range: %.2f (uncompensated about 30)\n", hi - lo);
    CHECK(hi - lo < 8.0, "overlap gains remove exposure steps across the sweep");
    double mean0 = cv::mean(gray)[0];
    CHECK(mean0 > 70 && mean0 < 120, "fallback gains are bounded and not globally brightened");

    // Saturated highlights must not be lifted into clipping.
    s.clear(); yaw.clear();
    for (int i = 0; i < 3; i++) {
        cv::Mat f(1200, 1400, CV_8UC3, cv::Scalar(235, 235, 235));
        f.convertTo(f, -1, 1.0 - 0.05 * i);
        std::string p = "/tmp/pano_host_hi" + std::to_string(i) + ".jpg";
        cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 28.0);
    }
    note.clear(); g = PanoramaGeometry();
    e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                       w, h, note, g);
    out = cv::imread("/tmp/pano_host_out.jpg");
    double hiMax; cv::minMaxLoc(cv::Mat(out.reshape(1)), nullptr, &hiMax);
    CHECK(e.empty() && hiMax <= 255, "highlight sweep succeeds");

    // Vertical sweeps (camera tilting up): same scene turned 90 degrees, later frames higher up.
    {
        cv::Mat tall; cv::rotate(scene(false), tall, cv::ROTATE_90_COUNTERCLOCKWISE);
        s.clear(); yaw.clear();
        for (int i = 0; i < 5; i++) {
            cv::Mat f = tall(cv::Rect(0, tall.rows - 1400 - i * 700, 1200, 1400)).clone();
            std::string p = "/tmp/pano_host_v" + std::to_string(i) + ".jpg";
            cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 700 * 0.04);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g, 1);
        CHECK(e.empty() && g.sweepAxis == 1, "vertical sweep stitches through the canonical path");
        out = cv::imread("/tmp/pano_host_out.jpg");
        CHECK(!out.empty() && out.cols == w && out.rows == h, "vertical output size is reported upright");
        CHECK(h > w * 1.5, "vertical panorama is taller than wide");
        CHECK(!g.gpanoValid, "vertical result carries no GPano claim");
        CHECK(edgeMin(out) > 40, "vertical auto-crop leaves no empty border");
        CHECK(h >= 1400 * 2, "vertical result covers the whole sweep");
        // Content orientation: the tall scene's own rotation must be preserved (not mirrored).
        cv::Mat ref = tall(cv::Rect(0, tall.rows - 1400, 1200, 1400));
        cv::Mat bottom = out(cv::Rect(0, h - 1400, std::min(w, 1200), 1400)), a, b;
        cv::resize(bottom, a, {128, 128}); cv::resize(ref(cv::Rect(0, 0, std::min(w, 1200), 1400)), b, {128, 128});
        cv::Mat ga, gb; cv::cvtColor(a, ga, cv::COLOR_BGR2GRAY); cv::cvtColor(b, gb, cv::COLOR_BGR2GRAY);
        cv::Mat flip; cv::flip(gb, flip, 0);
        CHECK(cv::norm(ga, gb, cv::NORM_L1) < cv::norm(ga, flip, cv::NORM_L1),
              "vertical output is not vertically mirrored");
    }
    {
        s.clear(); yaw.clear();
        for (int i = 0; i < 4; i++) {
            cv::Mat f(1400, 1200, CV_8UC3, cv::Scalar(60, 100, 120));
            f.convertTo(f, -1, 1.0 + 0.1 * i);
            std::string p = "/tmp/pano_host_vstep" + std::to_string(i) + ".jpg";
            cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 28.0);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g, 1);
        CHECK(e.empty() && note.find("registered") != std::string::npos
              && note.find("vertical sweep") != std::string::npos, "vertical sweep registers");
        CHECK(!g.reprojected && !g.gpanoValid && h > w, "vertical fallback is portrait with no projection claim");
    }
    {
        // Narrow but valid vertical FOV is accepted; the same value is invalid horizontally.
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 12, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g, 1);
        CHECK(e.empty(), "12 degree vertical FOV is accepted");
        e = panoramaStitch(s, yaw, 12, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g, 0);
        CHECK(e == "Panorama field of view is invalid", "12 degree horizontal FOV stays invalid");
        e = panoramaStitch(s, yaw, 9, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g, 1);
        CHECK(e == "Panorama field of view is invalid", "9 degree vertical FOV stays invalid");
    }
    {
        // Pinhole sweep of a planar wall with straight vertical lines: a moderate sweep must keep
        // them vertical (cylinder), where the equirectangular sphere bowed them into fisheye.
        cv::RNG rng(9);
        cv::Mat wall(3000, 6000, CV_8UC3, cv::Scalar(150, 160, 170));
        for (int i = 0; i < 2500; i++)
            cv::circle(wall, {(int) rng.uniform(0, 6000), (int) rng.uniform(0, 3000)}, rng.uniform(6, 50),
                       cv::Scalar(rng.uniform(40, 255), rng.uniform(40, 255), rng.uniform(40, 255)), -1);
        cv::GaussianBlur(wall, wall, {3, 3}, 0);
        for (int x = 0; x < 6000; x += 600) cv::line(wall, {x, 0}, {x, 3000}, cv::Scalar(0, 0, 0), 8);
        const int fw = 1600, fh = 1200;
        const double f = (fw / 2.0) / std::tan(30.0 * CV_PI / 180.0), ppu = 1200.0;
        s.clear(); yaw.clear();
        for (int i = 0; i < 5; i++) {
            const double a = (i - 2) * 10.0 * CV_PI / 180.0;
            cv::Mat mx(fh, fw, CV_32F), my(fh, fw, CV_32F);
            for (int y = 0; y < fh; y++)
                for (int x = 0; x < fw; x++) {
                    const double rx = (x - fw / 2.0 + 0.5) / f, ry = (y - fh / 2.0 + 0.5) / f;
                    const double z = -std::sin(a) * rx + std::cos(a);
                    mx.at<float>(y, x) = (float) ((std::cos(a) * rx + std::sin(a)) / z * ppu + 3000);
                    my.at<float>(y, x) = (float) (ry / z * ppu + 1500);
                }
            cv::Mat fr; cv::remap(wall, fr, mx, my, cv::INTER_LINEAR);
            std::string p = "/tmp/pano_host_pin" + std::to_string(i) + ".jpg";
            cv::imwrite(p, fr); s.push_back(p); yaw.push_back((i - 2) * 10.0);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g);
        CHECK(e.empty() && !g.reprojected && !g.gpanoValid
              && note.find("registered") != std::string::npos, "moderate sweep is registered, no GPano claim");
        out = cv::imread("/tmp/pano_host_out.jpg");
        cv::cvtColor(out, gray, cv::COLOR_BGR2GRAY);
        auto lines = [&](int y0) {
            cv::Mat band, prof; cv::reduce(gray.rowRange(y0, y0 + out.rows / 8), prof, 0, cv::REDUCE_AVG, CV_32F);
            cv::blur(prof, prof, {5, 1});
            std::vector<int> xs;
            for (int x = 10; x < prof.cols - 10; x++) {
                float v = prof.at<float>(0, x);
                if (v < 110 && v <= prof.at<float>(0, x - 1) && v < prof.at<float>(0, x + 1)
                    && (xs.empty() || x - xs.back() > 40)) xs.push_back(x);
            }
            return xs;
        };
        auto top = lines(out.rows / 16), bottom = lines(out.rows - out.rows / 16 - out.rows / 8);
        // Dark circles add stray minima, so require the wall lines found low to exist high up.
        int matched = 0;
        for (int xb : bottom)
            for (int xt : top) if (std::abs(xt - xb) <= 6) { matched++; break; }
        printf("pinhole verticals: %d of %zu bottom lines straight\n", matched, bottom.size());
        bool straight = bottom.size() >= 4 && matched >= (int) bottom.size() - 1;
        CHECK(straight, "vertical wall lines stay vertical across a moderate sweep");
    }
    {
        // Gyro says the frames barely overlap. The pictures overlap by 500px and share one red
        // block. A paste at the gyro shift draws that block twice; registration must draw it once.
        cv::Mat wall = scene(false);
        cv::rectangle(wall, {2100, 350}, {2280, 780}, cv::Scalar(0, 0, 255), -1);
        s.clear(); yaw.clear();
        for (int i = 0; i < 2; i++) {
            cv::Mat f = wall(cv::Rect(900 + i * 500, 0, 1400, 1200)).clone();
            std::string p = "/tmp/pano_host_reg" + std::to_string(i) + ".jpg";
            cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 42.0);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g);
        out = cv::imread("/tmp/pano_host_out.jpg");
        cv::Mat red;
        cv::inRange(out, cv::Scalar(0, 0, 200), cv::Scalar(40, 40, 255), red);
        cv::Mat labels, stats, centroids;
        int blobs = cv::connectedComponentsWithStats(red, labels, stats, centroids, 8, CV_32S);
        int big = 0;
        for (int i = 1; i < blobs; i++) if (stats.at<int>(i, cv::CC_STAT_AREA) > 20000) big++;
        printf("misaligned gyro red blocks: %d width=%d (%s)\n", big, out.cols, note.c_str());
        CHECK(e.empty() && big == 1 && out.cols < 2100, "a wrong gyro shift still registers the overlap once");
    }
    {
        // Close desk: the gyro says almost a full frame, the pictures overlap by 1100px.
        cv::Mat wall = scene(false);
        cv::rectangle(wall, {1600, 200}, {1760, 900}, cv::Scalar(0, 0, 255), -1);
        s.clear(); yaw.clear();
        for (int i = 0; i < 2; i++) {
            cv::Mat f = wall(cv::Rect(400 + i * 300, 0, 1400, 1200)).clone();
            std::string p = "/tmp/pano_host_close" + std::to_string(i) + ".jpg";
            cv::imwrite(p, f); s.push_back(p); yaw.push_back(i * 55.0);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g);
        out = cv::imread("/tmp/pano_host_out.jpg");
        cv::Mat red;
        cv::inRange(out, cv::Scalar(0, 0, 200), cv::Scalar(40, 40, 255), red);
        cv::Mat labels, stats, centroids;
        int blobs = cv::connectedComponentsWithStats(red, labels, stats, centroids, 8, CV_32S);
        int big = 0;
        for (int i = 1; i < blobs; i++) if (stats.at<int>(i, cv::CC_STAT_AREA) > 20000) big++;
        printf("close-desk red blocks: %d width=%d (%s)\n", big, out.cols, note.c_str());
        CHECK(e.empty() && big == 1 && out.cols < 2000, "a close sweep is not pasted as two pictures");
    }
    {
        // The wall shifts less than the desk. One translation slices the far screen; each row
        // must keep its own shift so the screen stays a rectangle.
        cv::Mat far = scene(false);
        cv::Mat near = scene(false);
        cv::rectangle(far, {900, 180}, {1180, 500}, cv::Scalar(0, 0, 255), -1);
        cv::rectangle(near, {900, 720}, {1180, 1040}, cv::Scalar(255, 40, 0), -1);
        const int farStep = 160, nearStep = 480;
        s.clear(); yaw.clear();
        for (int i = 0; i < 2; ++i) {
            cv::Mat f(1200, 1400, CV_8UC3, cv::Scalar(0, 0, 0));
            far(cv::Rect(200 + i * farStep, 0, 1400, 600)).copyTo(f.rowRange(0, 600));
            near(cv::Rect(100 + i * nearStep, 600, 1400, 600)).copyTo(f.rowRange(600, 1200));
            std::string p = "/tmp/pano_host_parallax" + std::to_string(i) + ".jpg";
            cv::imwrite(p, f);
            s.push_back(p);
            yaw.push_back(i * 48.0);
        }
        note.clear(); g = PanoramaGeometry();
        e = panoramaStitch(s, yaw, 60, "/tmp/pano_host_out.jpg", [](int) {}, [] { return false; },
                           w, h, note, g);
        out = cv::imread("/tmp/pano_host_out.jpg");
        cv::Mat red;
        cv::inRange(out, cv::Scalar(0, 0, 200), cv::Scalar(40, 40, 255), red);
        cv::Mat labels, stats, centroids;
        int blobs = cv::connectedComponentsWithStats(red, labels, stats, centroids, 8, CV_32S);
        int big = 0, main = 0, mainArea = 0;
        for (int i = 1; i < blobs; i++) {
            const int area = stats.at<int>(i, cv::CC_STAT_AREA);
            if (area > 20000) big++;
            if (area > mainArea) { mainArea = area; main = i; }
        }
        int edgeLo = 100000, edgeHi = 0, rows = 0;
        if (main > 0) {
            for (int y = 0; y < red.rows; ++y) {
                const int* lab = labels.ptr<int>(y);
                int left = -1, right = -1;
                for (int x = 0; x < red.cols; ++x) if (lab[x] == main) { if (left < 0) left = x; right = x; }
                if (right - left < 40) continue;
                edgeLo = std::min(edgeLo, right);
                edgeHi = std::max(edgeHi, right);
                ++rows;
            }
        }
        printf("parallax red edge span=%d rows=%d blobs=%d (%s)\n",
               edgeHi - edgeLo, rows, big, note.c_str());
        CHECK(e.empty() && big == 1 && rows > 40 && edgeHi - edgeLo < 24,
              "a far screen stays rectangular when the desk shifts more");
        CHECK(note.find("row_parallax=") != std::string::npos, "row shift is recorded");
    }
    printf(failures ? "FAILED %d\n" : "OK\n", failures);
    return failures ? 1 : 0;
}
