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
    CHECK(e.empty() && !g.reprojected, "featureless sweep falls back and is not tagged spherical");
    CHECK(note.find("sensor-guided") != std::string::npos, "fallback is reported");
    printf(failures ? "FAILED %d\n" : "OK\n", failures);
    return failures ? 1 : 0;
}
