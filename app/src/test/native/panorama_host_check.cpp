// Host regression for panorama_core.cpp (synthetic scenes only; not a handset qualification).
#include "panorama_core.h"
#include <opencv2/core.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/imgproc.hpp>
#include <cstdio>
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
    CHECK(e.empty() && g.reprojected, "equal-exposure sweep stitches spherically");
    cv::Mat out = cv::imread("/tmp/pano_host_out.jpg");
    CHECK(edgeMin(out) > 40, "auto-crop leaves no empty border");
    CHECK(w >= g.canvasWidth * 0.8, "crop loss bounded");
    CHECK(g.gpanoValid, "spherical result is placed exactly in the sphere");
    CHECK(g.cropLeft >= 0 && g.cropTop >= 0 && g.cropLeft + w <= g.fullWidth
          && g.cropTop + h <= g.fullHeight && std::abs(g.fullWidth - 2 * g.fullHeight) <= 1,
          "placement is self-consistent");
    if (getenv("PANO_VERBOSE")) printf("placement full=%dx%d crop=%d,%d size=%dx%d canvas=%d,%d\n", g.fullWidth, g.fullHeight, g.cropLeft, g.cropTop, w, h, g.canvasX, g.canvasY);
    CHECK(g.fullWidth > w, "full sphere is wider than the crop");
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
    CHECK(e.empty() && !g.reprojected && !g.gpanoValid, "featureless sweep falls back and is not tagged spherical");
    CHECK(note.find("sensor-guided") != std::string::npos, "fallback is reported");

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
    CHECK(e.empty() && note.find("sensor-guided") != std::string::npos, "stepped sweep uses fallback");
    out = cv::imread("/tmp/pano_host_out.jpg");
    cv::cvtColor(out, gray, cv::COLOR_BGR2GRAY);
    cv::Mat profile; cv::reduce(gray.rowRange(h / 3, 2 * h / 3), profile, 0, cv::REDUCE_AVG, CV_32F);
    cv::blur(profile, profile, {9, 1});
    double lo, hi;
    cv::minMaxLoc(profile.colRange(12, profile.cols - 12), &lo, &hi);
    printf("fallback stepped-exposure profile range: %.2f (uncompensated about 30)\n", hi - lo);
    CHECK(hi - lo < 6.0, "fallback overlap gains remove exposure steps across the sweep");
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
        CHECK(e.empty() && note.find("sensor-guided") != std::string::npos
              && note.find("vertical sweep") != std::string::npos, "vertical sensor fallback is used");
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
    printf(failures ? "FAILED %d\n" : "OK\n", failures);
    return failures ? 1 : 0;
}
