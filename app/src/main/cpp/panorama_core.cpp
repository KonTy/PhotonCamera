#include "panorama_core.h"

#include <opencv2/core.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/stitching.hpp>
#include <opencv2/stitching/warpers.hpp>
#include <opencv2/stitching/detail/warpers.hpp>
#include <opencv2/stitching/detail/seam_finders.hpp>
#include <opencv2/stitching/detail/blenders.hpp>
#include <opencv2/stitching/detail/util.hpp>

#include <algorithm>
#include <stdexcept>
#include <opencv2/imgproc.hpp>
#include <cmath>
#include <cstdio>

namespace {

constexpr double kPi = 3.14159265358979323846;

// Wraps the block gain compensator and bounds the per-pixel correction so an overlap
// mismatch can never brighten/darken the result by more than a fixed ratio.
class BoundedGainCompensator : public cv::detail::ExposureCompensator {
public:
    static constexpr double kMinGain = 0.75, kMaxGain = 1.33;
    BoundedGainCompensator()
            : inner_(cv::makePtr<cv::detail::BlocksGainCompensator>(16, 16)) {}
    void feed(const std::vector<cv::Point>& corners, const std::vector<cv::UMat>& images,
              const std::vector<std::pair<cv::UMat, uchar>>& masks) override {
        inner_->feed(corners, images, masks);
    }
    void apply(int index, cv::Point corner, cv::InputOutputArray image,
               cv::InputArray mask) override {
        cv::Mat original = image.getMat().clone();
        inner_->apply(index, corner, image, mask);
        cv::Mat corrected = image.getMat();
        cv::Mat lowest, highest;
        original.convertTo(lowest, -1, kMinGain);
        original.convertTo(highest, -1, kMaxGain);
        cv::max(corrected, lowest, corrected);
        cv::min(corrected, highest, corrected);
    }
    void getMatGains(std::vector<cv::Mat>& gains) override { inner_->getMatGains(gains); }
    void setMatGains(std::vector<cv::Mat>& gains) override { inner_->setMatGains(gains); }
private:
    cv::Ptr<cv::detail::ExposureCompensator> inner_;
};

// Largest axis-aligned rectangle of non-zero pixels (histogram method).
cv::Rect largestValidRect(const cv::Mat& mask) {
    std::vector<int> heights(mask.cols, 0);
    cv::Rect best;
    long bestArea = 0;
    for (int y = 0; y < mask.rows; ++y) {
        for (int x = 0; x < mask.cols; ++x)
            heights[x] = mask.at<uchar>(y, x) ? heights[x] + 1 : 0;
        std::vector<int> stack;
        for (int x = 0; x <= mask.cols; ++x) {
            const int current = x == mask.cols ? 0 : heights[x];
            while (!stack.empty() && heights[stack.back()] >= current) {
                const int height = heights[stack.back()];
                stack.pop_back();
                const int left = stack.empty() ? 0 : stack.back() + 1;
                const long area = static_cast<long>(height) * (x - left);
                if (area > bestArea) {
                    bestArea = area;
                    best = cv::Rect(left, y - height + 1, x - left, height);
                }
            }
            stack.push_back(x);
        }
    }
    return best;
}

// Crops to the largest rectangle that contains only warped (real) pixels. The decision is
// made on the warp validity mask, never on pixel darkness, so true black scene content is kept.
// The crop is skipped when it would lose more than the bounded share of the field of view.
cv::Mat autoCrop(const cv::Mat& panorama, const cv::Mat& validity, PanoramaGeometry& geometry,
                 std::string& note) {
    geometry.canvasWidth = panorama.cols;
    geometry.canvasHeight = panorama.rows;
    if (validity.empty() || validity.size() != panorama.size()) return panorama;
    const cv::Rect content = cv::boundingRect(validity);
    if (content.area() <= 0) return panorama;
    geometry.canvasWidth = content.width;
    geometry.canvasHeight = content.height;
    const double shrink = std::max(1.0, std::max(content.width, content.height) / 640.0);
    cv::Mat small;
    cv::resize(validity(content), small, cv::Size(), 1.0 / shrink, 1.0 / shrink, cv::INTER_AREA);
    cv::threshold(small, small, 250, 255, cv::THRESH_BINARY);
    cv::Rect inner = largestValidRect(small);
    cv::Rect rect(content.x + static_cast<int>(inner.x * shrink) + 2,
                  content.y + static_cast<int>(inner.y * shrink) + 2,
                  static_cast<int>(inner.width * shrink) - 4,
                  static_cast<int>(inner.height * shrink) - 4);
    rect &= content;
    // The proposal came from a downsampled mask; confirm it against the full-resolution mask and
    // pull the edges in until every pixel really is warped content.
    int guard = 0;
    while (rect.area() > 0 && cv::countNonZero(validity(rect)) != rect.area() && guard++ < 64) {
        const int step = std::max(2, static_cast<int>(std::ceil(shrink)));
        rect = cv::Rect(rect.x + step, rect.y + step, rect.width - 2 * step, rect.height - 2 * step);
    }
    if (rect.area() <= 0 || cv::countNonZero(validity(rect)) != rect.area()) {
        note += "auto-crop skipped (no fully valid rectangle); ";
        geometry.cropX = content.x;
        geometry.cropY = content.y;
        return panorama(content).clone();
    }
    if (rect.width < content.width * 0.8 || rect.height < content.height * 0.5) {
        note += "auto-crop skipped (would keep " + std::to_string(rect.width) + "x"
                + std::to_string(rect.height) + " of " + std::to_string(content.width) + "x"
                + std::to_string(content.height) + "); ";
        geometry.cropX = content.x;
        geometry.cropY = content.y;
        return panorama(content).clone();
    }
    geometry.cropped = rect.width != content.width || rect.height != content.height;
    geometry.cropX = rect.x;
    geometry.cropY = rect.y;
    return panorama(rect).clone();
}

// Reproduces the stitcher's compositing canvas from its estimated cameras so the output can be
// placed exactly inside the full sphere. Returns false when the reproduced canvas does not match.
bool sphericalCanvas(const cv::Ptr<cv::Stitcher>& stitcher, const cv::Size& imageSize,
                     const cv::Size& canvas, PanoramaGeometry& geometry) {
    const auto cameras = stitcher->cameras();
    const auto indices = stitcher->component();
    const double workScale = stitcher->workScale();
    if (cameras.empty() || indices.empty() || workScale <= 0) return false;
    std::vector<double> focals;
    for (int index : indices) {
        if (index < 0 || static_cast<size_t>(index) >= cameras.size()) return false;
        focals.push_back(cameras[index].focal);
    }
    std::sort(focals.begin(), focals.end());
    const size_t n = focals.size();
    const double warped = n % 2 == 1 ? focals[n / 2] : (focals[n / 2 - 1] + focals[n / 2]) * 0.5;
    const double aspect = 1.0 / workScale;
    const double scale = warped * aspect;
    if (!(scale > 0)) return false;
    cv::detail::SphericalWarper warper(static_cast<float>(scale));
    cv::Rect roi;
    bool first = true;
    for (int index : indices) {
        cv::Mat K, R;
        cameras[index].K().convertTo(K, CV_32F);
        cameras[index].R.convertTo(R, CV_32F);
        K.at<float>(0, 0) *= static_cast<float>(aspect);
        K.at<float>(0, 2) *= static_cast<float>(aspect);
        K.at<float>(1, 1) *= static_cast<float>(aspect);
        K.at<float>(1, 2) *= static_cast<float>(aspect);
        const cv::Rect r = warper.warpRoi(imageSize, K, R);
        roi = first ? r : (roi | r);
        first = false;
    }
    if (std::abs(roi.width - canvas.width) > 2 || std::abs(roi.height - canvas.height) > 2)
        return false;
    geometry.canvasX = roi.x;
    geometry.canvasY = roi.y;
    geometry.fullWidth = static_cast<int>(std::lround(2.0 * kPi * scale));
    geometry.fullHeight = static_cast<int>(std::lround(kPi * scale));
    return geometry.fullWidth > 0 && geometry.fullHeight > 0;
}

// Sweeps up to this yaw span keep vertical lines straight on a cylinder; the equirectangular
// sphere bows every horizontal line and reads as stacked fisheye frames on ordinary sweeps.
constexpr double kCylindricalMaxSpanDegrees = 140.0;

cv::Ptr<cv::Stitcher> makeStitcher(double confidence, int features, bool allPairs, bool cylindrical) {
    auto stitcher = cv::Stitcher::create(cv::Stitcher::PANORAMA);
    stitcher->setRegistrationResol(allPairs ? 1.0 : 0.6);
    stitcher->setSeamEstimationResol(0.1);
    stitcher->setCompositingResol(cv::Stitcher::ORIG_RESOL);
    stitcher->setPanoConfidenceThresh(confidence);
    stitcher->setWaveCorrection(true);
    stitcher->setFeaturesFinder(cv::SIFT::create(features));
    if (allPairs)
        stitcher->setFeaturesMatcher(cv::makePtr<cv::detail::BestOf2NearestMatcher>(false, 0.2f));
    else
        stitcher->setFeaturesMatcher(
                cv::makePtr<cv::detail::BestOf2NearestRangeMatcher>(2, false, 0.3f, 6, 6));
    stitcher->setBundleAdjuster(cv::makePtr<cv::detail::BundleAdjusterRay>());
    if (cylindrical) stitcher->setWarper(cv::makePtr<cv::CylindricalWarper>());
    else stitcher->setWarper(cv::makePtr<cv::SphericalWarper>());
    stitcher->setExposureCompensator(cv::makePtr<BoundedGainCompensator>());
    stitcher->setSeamFinder(cv::makePtr<cv::detail::GraphCutSeamFinder>(
            cv::detail::GraphCutSeamFinder::COST_COLOR_GRAD));
    stitcher->setBlender(cv::makePtr<cv::detail::MultiBandBlender>());
    return stitcher;
}

// Per-frame brightness gains for the sensor fallback, matched on the real overlap of neighbouring
// frames (valid and unclipped pixels only), chained, centred so the sweep is not globally
// brightened, bounded, and never pushed into clipping.
std::vector<double> overlapGains(const std::vector<cv::Mat>& gray, const cv::Mat& coverage,
                                 const std::vector<cv::Point>& origin, int w, int h) {
    const size_t count = gray.size();
    std::vector<double> gains(count, 1.0);
    for (size_t i = 1; i < count; ++i) {
        const cv::Rect overlap = cv::Rect(origin[i - 1], cv::Size(w, h)) & cv::Rect(origin[i], cv::Size(w, h));
        double ratio = 1.0;
        if (overlap.area() > 0) {
            const cv::Rect a(overlap.x - origin[i - 1].x, overlap.y - origin[i - 1].y, overlap.width, overlap.height);
            const cv::Rect b(overlap.x - origin[i].x, overlap.y - origin[i].y, overlap.width, overlap.height);
            cv::Mat mask = (coverage(a) & coverage(b)) & (gray[i - 1](a) > 8) & (gray[i - 1](a) < 247)
                    & (gray[i](b) > 8) & (gray[i](b) < 247);
            if (cv::countNonZero(mask) >= 2000) {
                const double previous = cv::mean(gray[i - 1](a), mask)[0];
                const double current = cv::mean(gray[i](b), mask)[0];
                if (current > 1.0) ratio = std::min(1.25, std::max(0.8, previous / current));
            }
        }
        gains[i] = gains[i - 1] * ratio;
    }
    double logMean = 0;
    for (double g : gains) logMean += std::log(g);
    const double centre = std::exp(logMean / count);
    for (size_t i = 0; i < count; ++i) {
        double g = std::min(1.33, std::max(0.75, gains[i] / centre));
        if (g > 1.0) {
            // Do not lift a frame whose highlights would clip.
            cv::Mat valid = coverage > 0;
            int histogram[256] = {0};
            long total = 0;
            for (int y = 0; y < gray[i].rows; ++y)
                for (int x = 0; x < gray[i].cols; ++x)
                    if (valid.at<uchar>(y, x)) {
                        histogram[std::min(255, static_cast<int>(gray[i].at<float>(y, x)))]++;
                        total++;
                    }
            long seen = 0;
            int p99 = 255;
            for (int v = 0; v < 256; ++v) {
                seen += histogram[v];
                if (seen >= total * 0.99) { p99 = v; break; }
            }
            if (p99 > 0) g = std::min(g, std::max(1.0, 250.0 / p99));
        }
        gains[i] = g;
    }
    return gains;
}

// Place frames by the recorded yaw, refine each seam by phase correlation and feather-blend.
// flat keeps every frame rectangular (ordinary phone sweeps; a cylinder bends a close desk).
// The cylindrical remap is only for a wide distant sweep. Always produces an image for 2+ frames.
cv::Mat sensorStitch(const std::vector<cv::Mat>& originals, const std::vector<double>& yawDegrees,
                     double fieldOfViewDegrees, cv::Mat& validityOut, bool flat) {
    const size_t count = originals.size();
    const double scale = std::min(1.0, 2000.0 / originals[0].cols);
    const int w = static_cast<int>(originals[0].cols * scale);
    const int h = static_cast<int>(originals[0].rows * scale);
    const double focal = (w / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
    const double limit = flat ? 1e9 : std::atan((w / 2.0) / focal);
    cv::Mat coverage;
    std::vector<cv::Mat> warped(count), gray(count);
    if (flat) {
        coverage = cv::Mat(h, w, CV_8U, cv::Scalar(255));
        for (size_t i = 0; i < count; ++i) {
            cv::resize(originals[i], warped[i], cv::Size(w, h), 0, 0, cv::INTER_AREA);
            cv::cvtColor(warped[i], gray[i], cv::COLOR_BGR2GRAY);
            gray[i].convertTo(gray[i], CV_32F);
        }
    } else {
        cv::Mat mapX(h, w, CV_32F), mapY(h, w, CV_32F);
        for (int y = 0; y < h; ++y) {
            for (int x = 0; x < w; ++x) {
                const double theta = (x - w / 2.0) / focal;
                const double height = (y - h / 2.0) / focal;
                mapX.at<float>(y, x) = static_cast<float>(focal * std::tan(theta) + w / 2.0);
                mapY.at<float>(y, x) = static_cast<float>(focal * height / std::cos(theta) + h / 2.0);
            }
        }
        cv::remap(cv::Mat(h, w, CV_8U, cv::Scalar(255)), coverage, mapX, mapY, cv::INTER_NEAREST,
                  cv::BORDER_CONSTANT, cv::Scalar(0));
        cv::erode(coverage, coverage, cv::Mat::ones(5, 5, CV_8U));
        for (size_t i = 0; i < count; ++i) {
            cv::Mat small;
            cv::resize(originals[i], small, cv::Size(w, h), 0, 0, cv::INTER_AREA);
            cv::remap(small, warped[i], mapX, mapY, cv::INTER_LINEAR, cv::BORDER_CONSTANT);
            cv::cvtColor(warped[i], gray[i], cv::COLOR_BGR2GRAY);
            gray[i].convertTo(gray[i], CV_32F);
        }
    }
    auto delta = [&](size_t i) {
        double d = yawDegrees[i] - yawDegrees[i - 1];
        while (d > 180) d -= 360;
        while (d < -180) d += 360;
        return d * kPi / 180.0 * focal;
    };
    // Pick the sweep direction whose predicted overlap matches best.
    auto score = [&](double sign) {
        double total = 0;
        for (size_t i = 1; i < count; ++i) {
            const int dx = static_cast<int>(std::lround(sign * delta(i)));
            if (std::abs(dx) >= w - 16) return 1e9;
            const int ax = dx > 0 ? dx : 0, bx = dx > 0 ? 0 : -dx;
            cv::Rect a(ax, 0, w - std::abs(dx), h), b(bx, 0, w - std::abs(dx), h);
            cv::Mat both = coverage(a) & coverage(b);
            if (cv::countNonZero(both) < 64) return 1e9;
            total += cv::mean(cv::abs(gray[i - 1](a) - gray[i](b)), both)[0];
        }
        return total;
    };
    const double sign = score(1.0) <= score(-1.0) ? 1.0 : -1.0;
    std::vector<cv::Point> origin(count, cv::Point(0, 0));
    cv::Point minimum(0, 0), maximum(0, 0);
    for (size_t i = 1; i < count; ++i) {
        double dx = sign * delta(i), dy = 0;
        const int rx = static_cast<int>(std::lround(dx));
        if (std::abs(rx) < w - 32) {
            const int ax = rx > 0 ? rx : 0, bx = rx > 0 ? 0 : -rx;
            cv::Rect a(ax, 0, w - std::abs(rx), h), b(bx, 0, w - std::abs(rx), h);
            double response = 0;
            cv::Mat window;
            cv::createHanningWindow(window, cv::Size(w - std::abs(rx), h), CV_32F);
            window.setTo(0, (coverage(a) & coverage(b)) == 0);
            const cv::Point2d shift = cv::phaseCorrelate(gray[i - 1](a), gray[i](b), window, &response);
            if (response > 0.05 && std::abs(shift.x) < w * 0.15 && std::abs(shift.y) < h * 0.15) {
                // phaseCorrelate returns the shift of the second image relative to the first.
                dx += shift.x;
                dy -= shift.y;
            }
        }
        origin[i] = origin[i - 1] + cv::Point(static_cast<int>(std::lround(dx)),
                                              static_cast<int>(std::lround(dy)));
        minimum.x = std::min(minimum.x, origin[i].x);
        minimum.y = std::min(minimum.y, origin[i].y);
        maximum.x = std::max(maximum.x, origin[i].x);
        maximum.y = std::max(maximum.y, origin[i].y);
    }
    const int width = maximum.x - minimum.x + w, height = maximum.y - minimum.y + h;
    if (static_cast<int64_t>(width) * height > 120000000)
        throw std::runtime_error("Sensor panorama canvas too large");
    cv::Mat accumulator = cv::Mat::zeros(height, width, CV_32FC3);
    cv::Mat weights = cv::Mat::zeros(height, width, CV_32F);
    cv::Mat ramp(h, w, CV_32F);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const float wx = std::min(x + 1, w - x) / (w / 2.0f);
            const float wy = std::min(y + 1, h - y) / (h / 2.0f);
            const double theta = std::fabs((x - w / 2.0) / focal);
            ramp.at<float>(y, x) = coverage.at<uchar>(y, x) && theta < limit - 0.01
                    ? std::min(1.0f, wx * 12) * std::min(1.0f, wy * 4) : 0.0f;
        }
    }
    const std::vector<double> gains = overlapGains(gray, coverage, origin, w, h);
    for (size_t i = 0; i < count; ++i) {
        cv::Rect roi(origin[i] - minimum, cv::Size(w, h));
        cv::Mat f;
        warped[i].convertTo(f, CV_32FC3, gains[i]);
        cv::Mat channels[3], weighted;
        cv::split(f, channels);
        for (auto& c : channels) c = c.mul(ramp);
        cv::merge(channels, 3, weighted);
        accumulator(roi) += weighted;
        weights(roi) += ramp;
    }
    cv::Mat valid = weights > 1e-3f;
    cv::Mat wchan[3] = {weights, weights, weights}, w3;
    cv::merge(wchan, 3, w3);
    cv::Mat result;
    cv::max(w3, 1e-6f, w3);
    cv::divide(accumulator, w3, result);
    cv::Mat out8;
    result.convertTo(out8, CV_8UC3);
    validityOut = valid;
    return out8;
}

// Mean absolute difference of two equal-sized gray frames at a translation. 1e9 when the
// overlap is too thin to trust.
double pairSad(const cv::Mat& a, const cv::Mat& b, int dx, int dy) {
    const int w = a.cols, h = a.rows;
    const int ow = w - std::abs(dx), oh = h - std::abs(dy);
    if (ow < w / 10 || oh < h / 3) return 1e9;
    const int ax = std::max(0, dx), bx = std::max(0, -dx);
    const int ay = std::max(0, dy), by = std::max(0, -dy);
    double sum = 0;
    int n = 0;
    for (int y = 0; y < oh; y += 4) {
        const uchar* pa = a.ptr<uchar>(ay + y);
        const uchar* pb = b.ptr<uchar>(by + y);
        for (int x = 0; x < ow; x += 4) {
            sum += std::abs(int(pa[ax + x]) - int(pb[bx + x]));
            ++n;
        }
    }
    return n < 32 ? 1e9 : sum / n;
}

struct Shift { int dx, dy; double error; };

// Gyro gives the first guess. A close desk moves far less than that angle, so every legal
// overlap is scored. The guess is kept unless the pictures clearly match better somewhere else.
Shift searchShift(const cv::Mat& a, const cv::Mat& b, int predDx, int predDy) {
    const int w = a.cols, h = a.rows;
    const int maxDx = w - std::max(32, w / 8);
    Shift best{predDx, predDy, pairSad(a, b, predDx, predDy)};
    const int step = std::max(4, w / 64);
    const int yRadius = std::max(step, h / 8);
    for (int dy = predDy - yRadius; dy <= predDy + yRadius; dy += step) {
        for (int dx = -maxDx; dx <= maxDx; dx += step) {
            const double error = pairSad(a, b, dx, dy);
            if (error + 1.5 < best.error) best = {dx, dy, error};
        }
    }
    const int fine = std::max(1, step / 3);
    const int fx = best.dx, fy = best.dy;
    for (int dy = fy - step; dy <= fy + step; dy += fine) {
        for (int dx = fx - step; dx <= fx + step; dx += fine) {
            const double error = pairSad(a, b, dx, dy);
            if (error < best.error) best = {dx, dy, error};
        }
    }
    return best;
}

struct PlacedFrame { cv::Mat image, mask; cv::Point corner; };

// Gyro-initialised placement, then a real overlap search, then one seam. A flat paste is kept
// when it lines up: a cylinder bends a close desk. The cylinder is used only when it matches
// the overlap better, which is a distant wall. The seam is a cut, not an average.
cv::Mat registeredSeamStitch(const std::vector<cv::Mat>& originals, const std::vector<double>& yawDegrees,
                             double fieldOfViewDegrees, cv::Mat& validityOut, std::string& note) {
    try {
    const size_t count = originals.size();
    if (count < 2 || yawDegrees.size() != count) return {};
    const double longSide = std::max(originals[0].cols, originals[0].rows);
    const double outScale = std::min(1.0, 2800.0 / longSide);
    const int outW = std::max(2, static_cast<int>(std::lround(originals[0].cols * outScale)));
    const int outH = std::max(2, static_cast<int>(std::lround(originals[0].rows * outScale)));
    const double searchScale = std::min(outScale, 720.0 / std::max(2, originals[0].cols));
    const int searchW = std::max(2, static_cast<int>(std::lround(originals[0].cols * searchScale)));
    const int searchH = std::max(2, static_cast<int>(std::lround(originals[0].rows * searchScale)));
    const float searchFocal = static_cast<float>(
            (searchW / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0));
    if (!(searchFocal > 1.f)) return {};
    std::vector<cv::Mat> searchColor(count), searchGray(count);
    for (size_t i = 0; i < count; ++i) {
        cv::resize(originals[i], searchColor[i], cv::Size(searchW, searchH), 0, 0, cv::INTER_AREA);
        cv::cvtColor(searchColor[i], searchGray[i], cv::COLOR_BGR2GRAY);
    }
    auto yawDelta = [&](size_t i) {
        double d = yawDegrees[i] - yawDegrees[i - 1];
        while (d > 180.0) d -= 360.0;
        while (d < -180.0) d += 360.0;
        return d * kPi / 180.0 * searchFocal;
    };
    auto flatError = [&](double sign, std::vector<Shift>& shifts) {
        shifts.assign(count, Shift{0, 0, 0});
        double total = 0;
        int pairs = 0;
        for (size_t i = 1; i < count; ++i) {
            const int pred = static_cast<int>(std::lround(sign * yawDelta(i)));
            shifts[i] = searchShift(searchGray[i - 1], searchGray[i], pred, 0);
            if (shifts[i].error >= 1e8) return 1e9;
            total += shifts[i].error;
            ++pairs;
        }
        return pairs == 0 ? 1e9 : total / pairs;
    };
    std::vector<Shift> positiveShifts, negativeShifts;
    const double positiveError = flatError(1.0, positiveShifts);
    const double negativeError = flatError(-1.0, negativeShifts);
    const double sign = positiveError <= negativeError ? 1.0 : -1.0;
    const std::vector<Shift>& flatShifts = sign > 0 ? positiveShifts : negativeShifts;
    const double flatErr = std::min(positiveError, negativeError);
    cv::Mat K = cv::Mat::eye(3, 3, CV_32F);
    K.at<float>(0, 0) = searchFocal;
    K.at<float>(1, 1) = searchFocal;
    K.at<float>(0, 2) = searchW / 2.f;
    K.at<float>(1, 2) = searchH / 2.f;
    auto rotation = [](float radians) {
        cv::Mat R = cv::Mat::eye(3, 3, CV_32F);
        const float c = std::cos(radians), s = std::sin(radians);
        R.at<float>(0, 0) = c;
        R.at<float>(0, 2) = s;
        R.at<float>(2, 0) = -s;
        R.at<float>(2, 2) = c;
        return R;
    };
    std::vector<PlacedFrame> cyl(count);
    std::vector<Shift> cylExtra(count, Shift{0, 0, 0});
    double cylErr = 1e9;
    try {
        cv::detail::CylindricalWarper warper(searchFocal);
        const double origin = yawDegrees[0];
        for (size_t i = 0; i < count; ++i) {
            double rel = yawDegrees[i] - origin;
            while (rel > 180.0) rel -= 360.0;
            while (rel < -180.0) rel += 360.0;
            cv::Mat R = rotation(static_cast<float>(sign * rel * kPi / 180.0));
            cyl[i].corner = warper.warp(searchColor[i], K, R, cv::INTER_LINEAR, cv::BORDER_CONSTANT,
                                        cyl[i].image);
            cv::Mat solid(searchColor[i].size(), CV_8U, cv::Scalar(255));
            warper.warp(solid, K, R, cv::INTER_NEAREST, cv::BORDER_CONSTANT, cyl[i].mask);
            cv::threshold(cyl[i].mask, cyl[i].mask, 0, 255, cv::THRESH_BINARY);
        }
        double total = 0;
        int pairs = 0;
        bool ok = true;
        for (size_t i = 1; i < count && ok; ++i) {
            cv::Mat leftGray, rightGray;
            cv::cvtColor(cyl[i - 1].image, leftGray, cv::COLOR_BGR2GRAY);
            cv::cvtColor(cyl[i].image, rightGray, cv::COLOR_BGR2GRAY);
            auto cylSad = [&](int extraX, int extraY) {
                const cv::Point rightCorner = cyl[i].corner + cv::Point(extraX, extraY);
                const cv::Rect overlap = cv::Rect(cyl[i - 1].corner, cyl[i - 1].image.size())
                        & cv::Rect(rightCorner, cyl[i].image.size());
                if (overlap.area() < 64) return 1e9;
                const cv::Rect ra = overlap - cyl[i - 1].corner;
                const cv::Rect rb = overlap - rightCorner;
                cv::Mat both = cyl[i - 1].mask(ra) & cyl[i].mask(rb);
                if (cv::countNonZero(both) < 64) return 1e9;
                return cv::mean(cv::abs(leftGray(ra) - rightGray(rb)), both)[0];
            };
            Shift extra{0, 0, cylSad(0, 0)};
            const int step = std::max(4, searchW / 48);
            const int radius = searchW / 5;
            for (int dy = -radius / 4; dy <= radius / 4; dy += step) {
                for (int dx = -radius; dx <= radius; dx += step) {
                    const double found = cylSad(dx, dy);
                    if (found < extra.error) extra = {dx, dy, found};
                }
            }
            if (extra.error >= 1e8) ok = false;
            else {
                cylExtra[i] = extra;
                cyl[i].corner += cv::Point(extra.dx, extra.dy);
                total += extra.error;
                ++pairs;
            }
        }
        if (ok && pairs > 0) cylErr = total / pairs;
    } catch (const cv::Exception&) {
        cylErr = 1e9;
    }
    const bool useCylinder = cylErr + 4.0 < flatErr;
    const double error = useCylinder ? cylErr : flatErr;
    if (error >= 1e8) return {};
    const double toOut = static_cast<double>(outW) / searchW;
    std::vector<PlacedFrame> frames(count);
    if (!useCylinder) {
        cv::Point at(0, 0), minimum(0, 0);
        std::vector<cv::Point> origins(count);
        for (size_t i = 0; i < count; ++i) {
            if (i > 0) {
                at.x += static_cast<int>(std::lround(flatShifts[i].dx * toOut));
                at.y += static_cast<int>(std::lround(flatShifts[i].dy * toOut));
            }
            origins[i] = at;
            minimum.x = std::min(minimum.x, at.x);
            minimum.y = std::min(minimum.y, at.y);
        }
        for (size_t i = 0; i < count; ++i) {
            cv::resize(originals[i], frames[i].image, cv::Size(outW, outH), 0, 0, cv::INTER_AREA);
            frames[i].mask = cv::Mat(outH, outW, CV_8U, cv::Scalar(255));
            frames[i].corner = origins[i] - minimum;
        }
    } else {
        const float outFocal = static_cast<float>(
                (outW / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0));
        cv::Mat outK = cv::Mat::eye(3, 3, CV_32F);
        outK.at<float>(0, 0) = outFocal;
        outK.at<float>(1, 1) = outFocal;
        outK.at<float>(0, 2) = outW / 2.f;
        outK.at<float>(1, 2) = outH / 2.f;
        cv::detail::CylindricalWarper warper(outFocal);
        const double originYaw = yawDegrees[0];
        for (size_t i = 0; i < count; ++i) {
            cv::Mat full;
            cv::resize(originals[i], full, cv::Size(outW, outH), 0, 0, cv::INTER_AREA);
            double rel = yawDegrees[i] - originYaw;
            while (rel > 180.0) rel -= 360.0;
            while (rel < -180.0) rel += 360.0;
            cv::Mat R = rotation(static_cast<float>(sign * rel * kPi / 180.0));
            frames[i].corner = warper.warp(full, outK, R, cv::INTER_LINEAR, cv::BORDER_CONSTANT,
                                           frames[i].image);
            cv::Mat solid(full.size(), CV_8U, cv::Scalar(255));
            warper.warp(solid, outK, R, cv::INTER_NEAREST, cv::BORDER_CONSTANT, frames[i].mask);
            cv::threshold(frames[i].mask, frames[i].mask, 0, 255, cv::THRESH_BINARY);
            frames[i].corner += cv::Point(static_cast<int>(std::lround(cylExtra[i].dx * toOut)),
                                          static_cast<int>(std::lround(cylExtra[i].dy * toOut)));
        }
    }
    // Match neighbouring brightness on the real overlap before the seam is cut.
    std::vector<double> gains(count, 1.0);
    for (size_t i = 1; i < count; ++i) {
        const cv::Rect overlap = cv::Rect(frames[i - 1].corner, frames[i - 1].image.size())
                & cv::Rect(frames[i].corner, frames[i].image.size());
        double ratio = 1.0;
        if (overlap.area() > 64) {
            const cv::Rect ra = overlap - frames[i - 1].corner;
            const cv::Rect rb = overlap - frames[i].corner;
            cv::Mat left, right;
            cv::cvtColor(frames[i - 1].image(ra), left, cv::COLOR_BGR2GRAY);
            cv::cvtColor(frames[i].image(rb), right, cv::COLOR_BGR2GRAY);
            cv::Mat both = (frames[i - 1].mask(ra) & frames[i].mask(rb))
                    & (left > 8) & (left < 247) & (right > 8) & (right < 247);
            if (cv::countNonZero(both) >= 2000) {
                const double current = cv::mean(right, both)[0];
                if (current > 1.0)
                    ratio = std::min(1.25, std::max(0.8, cv::mean(left, both)[0] / current));
            }
        }
        gains[i] = gains[i - 1] * ratio;
    }
    double logMean = 0;
    for (double g : gains) logMean += std::log(g);
    const double centre = std::exp(logMean / count);
    for (size_t i = 0; i < count; ++i) {
        const double g = std::min(1.33, std::max(0.75, gains[i] / centre));
        if (std::abs(g - 1.0) > 0.01) frames[i].image.convertTo(frames[i].image, -1, g);
    }
    std::vector<cv::UMat> seamImages, seamMasks;
    std::vector<cv::Point> corners;
    std::vector<cv::Size> sizes;
    seamImages.reserve(count);
    for (auto& frame : frames) {
        seamImages.push_back(frame.image.getUMat(cv::ACCESS_READ));
        seamMasks.push_back(frame.mask.getUMat(cv::ACCESS_RW));
        corners.push_back(frame.corner);
        sizes.push_back(frame.image.size());
    }
    try {
        cv::detail::DpSeamFinder seam(cv::detail::DpSeamFinder::COLOR_GRAD);
        seam.find(seamImages, corners, seamMasks);
    } catch (const cv::Exception&) {
        cv::detail::VoronoiSeamFinder seam;
        seam.find(seamImages, corners, seamMasks);
    }
    std::vector<cv::Mat> hardMasks(count);
    for (size_t i = 0; i < count; ++i) {
        cv::Mat small;
        seamMasks[i].copyTo(small);
        cv::resize(small, hardMasks[i], frames[i].image.size(), 0, 0, cv::INTER_NEAREST);
        hardMasks[i] &= frames[i].mask;
    }
    const cv::Rect roi = cv::detail::resultRoi(corners, sizes);
    if (roi.area() <= 0) return {};
    cv::Mat acc(roi.size(), CV_32FC3, cv::Scalar(0, 0, 0));
    cv::Mat weight(roi.size(), CV_32F, cv::Scalar(0));
    for (size_t i = 0; i < count; ++i) {
        cv::Mat soft;
        cv::GaussianBlur(hardMasks[i], soft, cv::Size(0, 0), 1.4);
        soft.setTo(0, frames[i].mask == 0);
        cv::Mat softF;
        soft.convertTo(softF, CV_32F, 1.0 / 255.0);
        cv::Mat color;
        frames[i].image.convertTo(color, CV_32FC3);
        std::vector<cv::Mat> channels(3);
        cv::split(color, channels);
        for (auto& channel : channels) channel = channel.mul(softF);
        cv::merge(channels, color);
        const cv::Rect dest(frames[i].corner - roi.tl(), frames[i].image.size());
        acc(dest) += color;
        weight(dest) += softF;
    }
    cv::Mat covered = weight > 0.02f;
    cv::Mat weight3;
    cv::merge(std::vector<cv::Mat>{weight, weight, weight}, weight3);
    cv::max(weight3, 1e-4f, weight3);
    cv::Mat result;
    cv::divide(acc, weight3, result);
    cv::Mat out;
    result.convertTo(out, CV_8UC3);
    validityOut = cv::Mat::zeros(out.size(), CV_8U);
    validityOut.setTo(255, covered);
    note = std::string("registered seam; model=") + (useCylinder ? "cylindrical" : "flat")
            + "; overlap_error=" + std::to_string(static_cast<int>(error)) + "; ";
    return out;
    } catch (const cv::Exception& error) {
        note = std::string("registered seam failed: ") + error.what();
        return {};
    }
}

cv::Mat gyroCylinderStitch(const std::vector<cv::Mat>& originals, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, cv::Mat& validityOut, std::string& note) {
    return registeredSeamStitch(originals, yawDegrees, fieldOfViewDegrees, validityOut, note);
}

}  // namespace

// Returns an empty string on success, otherwise the failure reason.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note,
                           PanoramaGeometry& geometry, int sweepAxis) {
    if (sweepAxis != 0 && sweepAxis != 1) return "Panorama sweep axis is invalid";
    geometry.sweepAxis = sweepAxis;
    // Field of view along the sweep axis: the short image side may be as narrow as 10 degrees.
    const double minimumFov = sweepAxis == 1 ? 10.0 : 20.0;
    if (!std::isfinite(fieldOfViewDegrees) || fieldOfViewDegrees < minimumFov
            || fieldOfViewDegrees > 120.0)
        return "Panorama field of view is invalid";
    // OpenCV probes the APK path for codec plugins and logs harmless errors for it.
    cv::redirectError([](int, const char*, const char*, const char*, int, void*) { return 0; });
    progress(1);
    std::vector<cv::Mat> images;
    images.reserve(sources.size());
    size_t inputBytes = 0;
    constexpr size_t kMaximumInputBytes =
            static_cast<size_t>(768) * 1024 * 1024;
    try {
        for (size_t index = 0; index < sources.size(); ++index) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            const std::string& source = sources[index];
            if (source.empty())
                return std::string("Panorama source path is missing");
            cv::Mat image = cv::imread(source, cv::IMREAD_COLOR);
            if (image.empty())
                return std::string("Panorama JPEG could not be decoded");
            // A vertical sweep is stitched as a horizontal one: rotating clockwise maps
            // upward camera motion to rightward motion; the result is rotated back below.
            if (sweepAxis == 1) cv::rotate(image, image, cv::ROTATE_90_CLOCKWISE);
            const size_t frameBytes = image.total() * image.elemSize();
            if (frameBytes > kMaximumInputBytes - inputBytes)
                return std::string("Panorama source memory budget exceeded");
            inputBytes += frameBytes;
            images.emplace_back(std::move(image));
            progress(static_cast<int>(5 + (20 * (index + 1)) / sources.size()));
        }

        if (isCancelled()) return std::string("Panorama stitching cancelled");
        cv::setNumThreads(std::min(4, std::max(1, cv::getNumberOfCPUs())));
        cv::Mat panorama, validity;
        std::string reasons;
        bool placed = false;
        bool gyroUsed = false;
        struct Attempt { double confidence; int features; bool allPairs; };
        const Attempt attempts[] = {{0.8, 5000, false}, {0.3, 8000, true}};
        progress(30);
        double spanLow = 1e9, spanHigh = -1e9;
        for (double yaw : yawDegrees) { spanLow = std::min(spanLow, yaw); spanHigh = std::max(spanHigh, yaw); }
        const double span = spanHigh - spanLow;
        const bool cylindrical = yawDegrees.size() == images.size() && !yawDegrees.empty()
                && span + fieldOfViewDegrees <= kCylindricalMaxSpanDegrees;
        // A rotating phone is a cylinder, not a flat paste and not a free feature warp.
        // Feature registration is only the fallback when the gyro projection produces nothing.
        if (yawDegrees.size() == images.size()) {
            std::string gyroNote;
            panorama = gyroCylinderStitch(images, yawDegrees, fieldOfViewDegrees, validity, gyroNote);
            if (!panorama.empty()) {
                note = gyroNote + "no gpano; ";
                geometry.reprojected = false;
                geometry.gpanoValid = false;
                panorama = autoCrop(panorama, validity, geometry, note);
                gyroUsed = true;
            }
        }
        for (size_t attempt = 0; attempt < 2 && panorama.empty() && !gyroUsed; ++attempt) {
            auto stitcher = makeStitcher(attempts[attempt].confidence,
                    attempts[attempt].features, attempts[attempt].allPairs, cylindrical);
            bool partial = false;
            cv::Stitcher::Status status = stitcher->estimateTransform(images);
            if (status == cv::Stitcher::OK
                    && stitcher->component().size() < images.size()) {
                reasons += "feature stitch " + std::to_string(attempt + 1) + " registered only "
                        + std::to_string(stitcher->component().size()) + " of "
                        + std::to_string(images.size()) + " frames; ";
                partial = true;
            } else if (status == cv::Stitcher::OK) {
                if (isCancelled()) return std::string("Panorama stitching cancelled");
                progress(65);
                status = stitcher->composePanorama(panorama);
                if (status != cv::Stitcher::OK) panorama.release();
                else if (panorama.cols < images[0].cols / 2 || panorama.rows < images[0].rows / 2) {
                    reasons += "feature stitch " + std::to_string(attempt + 1)
                            + " degenerate result " + std::to_string(panorama.cols) + "x"
                            + std::to_string(panorama.rows) + "; ";
                    panorama.release();
                    partial = true;
                } else {
                    validity = stitcher->resultMask().getMat(cv::ACCESS_READ).clone();
                    placed = !cylindrical
                            && sphericalCanvas(stitcher, images[0].size(), panorama.size(), geometry);
                }
            }
            if (panorama.empty() && !partial)
                reasons += "feature stitch " + std::to_string(attempt + 1) + " failed ("
                        + std::to_string(static_cast<int>(status)) + "); ";
        }
        if (gyroUsed) {
            // Already cropped and tagged. Do not reinterpret it as a feature-stitch canvas.
        } else if (panorama.empty()) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            if (yawDegrees.size() != images.size())
                return std::string("Panorama registration failed: ") + reasons;
            progress(70);
            panorama = sensorStitch(images, yawDegrees, fieldOfViewDegrees, validity, false);
            if (panorama.empty())
                return std::string("Panorama failed: ") + reasons + "sensor stitch empty";
            note = reasons + "sensor-guided stitch used";
            geometry.reprojected = false;
            panorama = autoCrop(panorama, validity, geometry, note);
        } else {
            geometry.reprojected = !cylindrical;
            panorama = autoCrop(panorama, validity, geometry, note);
            if (cylindrical) note += "cylindrical projection; no gpano; ";
            else if (placed) {
                geometry.cropLeft = geometry.fullWidth / 2 + geometry.canvasX + geometry.cropX;
                geometry.cropTop = geometry.canvasY + geometry.cropY;
                geometry.gpanoValid = geometry.cropLeft >= 0 && geometry.cropTop >= 0
                        && geometry.cropLeft + panorama.cols <= geometry.fullWidth
                        && geometry.cropTop + panorama.rows <= geometry.fullHeight;
                if (!geometry.gpanoValid) note += "gpano placement outside sphere; ";
            } else note += "gpano canvas not reproducible; ";
        }
        geometry.framesUsed = static_cast<int>(images.size());
        if (sweepAxis == 1) {
            // The rotated canvas is not an upright equirectangular projection: no GPano.
            cv::rotate(panorama, panorama, cv::ROTATE_90_COUNTERCLOCKWISE);
            geometry.gpanoValid = false;
            note += "vertical sweep; no gpano; ";
        }
        if (isCancelled()) return std::string("Panorama stitching cancelled");
        progress(90);

        if (output.empty())
            return std::string("Panorama output path is missing");
        std::vector<int> parameters{
                cv::IMWRITE_JPEG_QUALITY, 94,
                cv::IMWRITE_JPEG_OPTIMIZE, 1
        };
        if (!cv::imwrite(output, panorama, parameters))
            return std::string("Panorama JPEG could not be written");
        width = panorama.cols;
        height = panorama.rows;
        progress(100);
        return std::string();
    } catch (const cv::Exception& error) {
        return std::string("OpenCV: ") + error.what();
    } catch (const std::exception& error) {
        return std::string(error.what());
    } catch (...) {
        return std::string("Unknown native panorama failure");
    }
}
