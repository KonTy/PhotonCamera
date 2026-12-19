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
#include <cstdlib>
#include <stdexcept>
#include <opencv2/imgproc.hpp>
#if CV_VERSION_MAJOR < 5
#include <opencv2/calib3d.hpp>  // Rodrigues
#endif
#if CV_VERSION_MAJOR >= 5
#include <opencv2/geometry.hpp>  // host harness builds against OpenCV 5
#endif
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
    // The result is always the largest fully covered rectangle: no dips, steps or black wedges.
    // Only a crop that would throw away most of the sweep is refused.
    if (rect.width < content.width * 0.5 || rect.height < content.height * 0.35) {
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

// A single-row sweep is a cylinder at any yaw span: vertical lines stay straight. The
// equirectangular sphere bows every horizontal line and reads as stacked fisheye frames.
constexpr double kCylindricalMaxSpanDegrees = 400.0;

enum class Finder { Sift, Orb, Akaze };

struct FeatureAttempt {
    const char* name;
    double confidence;
    Finder finder;
    int features;
    int range;        // 0 = match all pairs
    bool wave;
    double registrationMp;
};

// Strict first, then progressively more tolerant: lower confidence, other detectors, no wave
// correction (its assertion fails on near-degenerate rotations).
const FeatureAttempt kFeatureAttempts[] = {
        {"sift", 0.5, Finder::Sift, 4000, 2, true, 0.6},
        {"sift-nowave", 0.4, Finder::Sift, 6000, 2, false, 0.6},
        {"orb", 0.3, Finder::Orb, 8000, 2, false, 0.8},
        {"akaze", 0.3, Finder::Akaze, 0, 0, false, 0.6},
};

cv::Ptr<cv::Stitcher> makeStitcher(const FeatureAttempt& attempt, bool cylindrical) {
    auto stitcher = cv::Stitcher::create(cv::Stitcher::PANORAMA);
    stitcher->setRegistrationResol(attempt.registrationMp);
    stitcher->setSeamEstimationResol(0.1);
    // Up to ~4 MP per frame keeps the output detailed but bounded (a 16-frame sweep stays < 60 MP).
    stitcher->setCompositingResol(4.0);
    stitcher->setPanoConfidenceThresh(attempt.confidence);
    stitcher->setWaveCorrection(attempt.wave);
    switch (attempt.finder) {
        case Finder::Sift: stitcher->setFeaturesFinder(cv::SIFT::create(attempt.features)); break;
        case Finder::Orb: stitcher->setFeaturesFinder(cv::ORB::create(attempt.features)); break;
#if CV_VERSION_MAJOR < 5
        case Finder::Akaze: stitcher->setFeaturesFinder(cv::AKAZE::create()); break;
#else  // OpenCV 5 (host harness) moved AKAZE to contrib
        case Finder::Akaze: stitcher->setFeaturesFinder(cv::SIFT::create(8000)); break;
#endif
    }
    if (attempt.range <= 0)
        stitcher->setFeaturesMatcher(cv::makePtr<cv::detail::BestOf2NearestMatcher>(false, 0.3f));
    else
        stitcher->setFeaturesMatcher(cv::makePtr<cv::detail::BestOf2NearestRangeMatcher>(
                attempt.range, false, 0.3f, 6, 6));
    stitcher->setBundleAdjuster(cv::makePtr<cv::detail::BundleAdjusterRay>());
    if (cylindrical) stitcher->setWarper(cv::makePtr<cv::CylindricalWarper>());
    else stitcher->setWarper(cv::makePtr<cv::SphericalWarper>());
    stitcher->setExposureCompensator(cv::makePtr<BoundedGainCompensator>());
    stitcher->setSeamFinder(cv::makePtr<cv::detail::GraphCutSeamFinder>(
            cv::detail::GraphCutSeamFinder::COST_COLOR_GRAD));
    stitcher->setBlender(cv::makePtr<cv::detail::MultiBandBlender>());
    return stitcher;
}

cv::Mat composeCameras(const std::vector<cv::Mat>& images, std::vector<cv::detail::CameraParams> cameras,
                       bool graphCut, cv::Mat& validityOut);
bool levelPanAxis(std::vector<cv::detail::CameraParams>& cameras, std::string& note);

cv::Mat axisRotation(int axis, double radians) {
    cv::Mat R = cv::Mat::eye(3, 3, CV_32F);
    const float c = static_cast<float>(std::cos(radians)), sn = static_cast<float>(std::sin(radians));
    const int i = axis == 0 ? 1 : 0, j = axis == 2 ? 1 : 2;  // x: (y,z), y: (x,z), z: (x,y)
    R.at<float>(i, i) = c;
    R.at<float>(j, j) = c;
    R.at<float>(i, j) = axis == 1 ? sn : -sn;
    R.at<float>(j, i) = axis == 1 ? -sn : sn;
    return R;
}

// How the gyro's pitch and roll map onto the upright frame: which sensor angle tilts the
// optical axis up/down (pitch) and which turns the frame about it (roll), and their signs.
// The phone's axes depend on how it is held relative to the UI, so the mapping is chosen per
// sweep by how well the overlaps line up.
struct TiltMap { bool use; bool swap; double pitchSign, rollSign; };

std::vector<cv::Mat> gyroRotations(const std::vector<double>& yaw, const std::vector<double>& pitch,
                                   const std::vector<double>& roll, double yawSign, const TiltMap& tilt) {
    std::vector<cv::Mat> rotations;
    for (size_t i = 0; i < yaw.size(); ++i) {
        double rel = yaw[i] - yaw[0];
        while (rel > 180.0) rel -= 360.0;
        while (rel < -180.0) rel += 360.0;
        cv::Mat R = axisRotation(1, yawSign * rel * kPi / 180.0);
        if (tilt.use) {
            const double p = (tilt.swap ? roll[i] : pitch[i]) * tilt.pitchSign;
            const double r = (tilt.swap ? pitch[i] : roll[i]) * tilt.rollSign;
            R = R * axisRotation(0, p * kPi / 180.0) * axisRotation(2, r * kPi / 180.0);
        }
        rotations.push_back(R);
    }
    return rotations;
}

// Mean absolute difference over the overlaps of neighbours on a small cylinder.
double cylinderOverlapError(const std::vector<cv::Mat>& gray, double focal,
                            const std::vector<cv::Mat>& rotations) {
    cv::detail::CylindricalWarper warper(static_cast<float>(focal));
    cv::Mat K = cv::Mat::eye(3, 3, CV_32F);
    K.at<float>(0, 0) = K.at<float>(1, 1) = static_cast<float>(focal);
    K.at<float>(0, 2) = gray[0].cols / 2.f;
    K.at<float>(1, 2) = gray[0].rows / 2.f;
    std::vector<cv::Mat> warped(gray.size()), masks(gray.size());
    std::vector<cv::Point> corners(gray.size());
    for (size_t i = 0; i < gray.size(); ++i) {
        corners[i] = warper.warp(gray[i], K, rotations[i], cv::INTER_LINEAR, cv::BORDER_CONSTANT, warped[i]);
        warper.warp(cv::Mat(gray[i].size(), CV_8U, cv::Scalar(255)), K, rotations[i], cv::INTER_NEAREST,
                    cv::BORDER_CONSTANT, masks[i]);
    }
    double total = 0;
    int pairs = 0;
    for (size_t i = 1; i < gray.size(); ++i) {
        const cv::Rect overlap = cv::Rect(corners[i - 1], warped[i - 1].size())
                & cv::Rect(corners[i], warped[i].size());
        if (overlap.area() < 64) return 1e9;
        const cv::Rect a = overlap - corners[i - 1], b = overlap - corners[i];
        cv::Mat both = (masks[i - 1](a) > 0) & (masks[i](b) > 0);
        cv::erode(both, both, cv::Mat::ones(5, 5, CV_8U));
        if (cv::countNonZero(both) < 200) return 1e9;
        cv::Mat diff;
        cv::absdiff(warped[i - 1](a), warped[i](b), diff);
        total += cv::mean(diff, both)[0];
        ++pairs;
    }
    return pairs ? total / pairs : 1e9;
}

TiltMap chooseTilt(const std::vector<cv::Mat>& images, const std::vector<double>& yaw,
                   const std::vector<double>& pitch, const std::vector<double>& roll,
                   double fieldOfViewDegrees, std::string& note) {
    TiltMap none{false, false, 1, 1};
    if (pitch.size() != images.size() || roll.size() != images.size()) return none;
    const double scale = std::min(1.0, 480.0 / images[0].cols);
    std::vector<cv::Mat> gray(images.size());
    for (size_t i = 0; i < images.size(); ++i) {
        cv::resize(images[i], gray[i], cv::Size(), scale, scale, cv::INTER_AREA);
        cv::cvtColor(gray[i], gray[i], cv::COLOR_BGR2GRAY);
    }
    const double focal = (gray[0].cols / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
    double bestError = cylinderOverlapError(gray, focal, gyroRotations(yaw, pitch, roll, 1.0, none));
    const double noneError = bestError;
    TiltMap best = none;
    for (int swap = 0; swap < 2; ++swap)
        for (double ps : {1.0, -1.0})
            for (double rs : {1.0, -1.0}) {
                TiltMap candidate{true, swap == 1, ps, rs};
                const double error = cylinderOverlapError(gray, focal,
                        gyroRotations(yaw, pitch, roll, 1.0, candidate));
                if (error < bestError) { bestError = error; best = candidate; }
            }
    // A tilt mapping must clearly beat no tilt; otherwise a wrong sign would bend the horizon.
    if (best.use && bestError > noneError * 0.97) best = none;
    note += std::string("tilt ") + (best.use ? (best.swap ? "swapped " : "direct ") : "off ")
            + (best.use ? std::to_string(static_cast<int>(best.pitchSign)) + "/"
                    + std::to_string(static_cast<int>(best.rollSign)) + " " : "")
            + "(err " + std::to_string(static_cast<int>(noneError)) + "->"
            + std::to_string(static_cast<int>(bestError)) + "); ";
    return best;
}

// The preview may be cropped (zoom, distortion correction), so the lens field of view can
// overstate the frame's. Matched points between gyro-separated neighbours fix it: under a pure
// rotation, atan(x1/f) - atan(x0/f) equals the yaw step only at the true focal length.
// Returns the best-supported horizontal field of view, or the given one when evidence is thin.
double refineFieldOfView(const std::vector<cv::Mat>& images, const std::vector<double>& yawDegrees,
                         double fieldOfViewDegrees, std::string& note) {
    if (images.size() < 2 || yawDegrees.size() != images.size()) return fieldOfViewDegrees;
    const double scale = std::min(1.0, 1200.0 / images[0].cols);
    struct Pair { double x0, x1, step; };
    std::vector<Pair> samples;
    std::vector<cv::Mat> gray(images.size());
    std::vector<std::vector<cv::KeyPoint>> keys(images.size());
    std::vector<cv::Mat> descriptors(images.size());
    auto finder = cv::SIFT::create(6000);
    double width = 0;
    for (size_t i = 0; i < images.size(); ++i) {
        cv::resize(images[i], gray[i], cv::Size(), scale, scale, cv::INTER_AREA);
        cv::cvtColor(gray[i], gray[i], cv::COLOR_BGR2GRAY);
        finder->detectAndCompute(gray[i], cv::noArray(), keys[i], descriptors[i]);
        width = gray[i].cols;
    }
    cv::BFMatcher matcher(cv::NORM_L2);
    for (size_t i = 1; i < images.size(); ++i) {
        if (descriptors[i - 1].empty() || descriptors[i].empty()) continue;
        double step = yawDegrees[i] - yawDegrees[i - 1];
        while (step > 180.0) step -= 360.0;
        while (step < -180.0) step += 360.0;
        std::vector<std::vector<cv::DMatch>> matches;
        matcher.knnMatch(descriptors[i - 1], descriptors[i], matches, 2);
        for (const auto& m : matches) {
            if (m.size() < 2 || m[0].distance >= 0.75f * m[1].distance) continue;
            const cv::Point2f a = keys[i - 1][m[0].queryIdx].pt, b = keys[i][m[0].trainIdx].pt;
            if (std::abs(a.y - b.y) > gray[i].rows * 0.1) continue;
            samples.push_back({a.x - width / 2.0, b.x - width / 2.0, std::abs(step)});
        }
    }
    int bestInliers = 0;
    double bestFov = fieldOfViewDegrees;
    // The lens figure is an upper bound (the preview is cropped, never widened); a stray match
    // set must not pull the fit far outside that.
    const double low = std::max(20.0, fieldOfViewDegrees * 0.6), high = std::min(120.0, fieldOfViewDegrees * 1.05);
    for (double fov = low; fov <= high; fov += 0.5) {
        const double f = (width / 2.0) / std::tan(fov * kPi / 360.0);
        int inliers = 0;
        for (const auto& p : samples) {
            const double moved = std::abs(std::atan(p.x0 / f) - std::atan(p.x1 / f)) * 180.0 / kPi;
            if (std::abs(moved - p.step) < 2.0) ++inliers;
        }
        if (inliers > bestInliers) { bestInliers = inliers; bestFov = fov; }
    }
    if (bestInliers < 8) {
        // Too few matches (thin overlap): pick the field of view whose gyro placement lines the
        // overlaps up best, photometrically.
        std::vector<cv::Mat> small(images.size());
        for (size_t i = 0; i < images.size(); ++i) {
            cv::resize(images[i], small[i], cv::Size(), 480.0 / images[i].cols, 480.0 / images[i].cols,
                       cv::INTER_AREA);
            cv::cvtColor(small[i], small[i], cv::COLOR_BGR2GRAY);
        }
        const TiltMap none{false, false, 1, 1};
        const std::vector<cv::Mat> rotations = gyroRotations(yawDegrees, {}, {}, 1.0, none);
        double bestError = 1e9;
        for (double fov = low; fov <= high; fov += 1.0) {
            const double f = (small[0].cols / 2.0) / std::tan(fov * kPi / 360.0);
            const double error = cylinderOverlapError(small, f, rotations);
            if (error < bestError) { bestError = error; bestFov = fov; }
        }
        if (bestError >= 1e8) return fieldOfViewDegrees;
        note += "fov photometric " + std::to_string(static_cast<int>(fieldOfViewDegrees)) + "->"
                + std::to_string(static_cast<int>(bestFov)) + "; ";
        return bestFov;
    }
    if (std::abs(bestFov - fieldOfViewDegrees) < 1.0) return fieldOfViewDegrees;
    note += "fov refined " + std::to_string(static_cast<int>(fieldOfViewDegrees)) + "->"
            + std::to_string(static_cast<int>(bestFov)) + " (" + std::to_string(bestInliers)
            + " matches); ";
    return bestFov;
}

// Cameras straight from the gyro: focal from the field of view, rotation about the vertical
// axis by the recorded yaw. Composed with the same cylinder, exposure compensation, seams and
// multiband blend as the feature path; used when no feature registration holds.
// Cameras straight from the gyro: focal from the field of view, yaw relative to the first frame,
// pitch and roll absolute to gravity so the cylinder is level (horizon straight, no steps).
// Composed with the same cylinder, exposure compensation, seams and multiband blend as the
// feature path; used when no feature registration holds.
cv::Mat gyroComposeStitch(const std::vector<cv::Mat>& images, const std::vector<double>& yawDegrees,
                          const std::vector<double>& pitchDegrees, const std::vector<double>& rollDegrees,
                          double fieldOfViewDegrees, cv::Mat& validityOut, std::string& note) {
    const size_t count = images.size();
    const double longSide = std::max(images[0].cols, images[0].rows);
    const double scale = std::min(1.0, 2000.0 / longSide);
    std::vector<cv::Mat> small(count);
    for (size_t i = 0; i < count; ++i)
        cv::resize(images[i], small[i], cv::Size(), scale, scale, cv::INTER_AREA);
    const double focal = (small[0].cols / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
    // Pitch and roll by direct alignment: the phone's pitch/roll axes map onto the upright frame
    // differently for each way it is held, so the attitude is searched photometrically on the
    // overlaps (a common tilt first, which also bends the cylinder, then each frame's own dip and
    // roll), starting from the gyro read directly (pitch = lens up, roll about the lens; real
    // sweeps 20261218_1502 and _1515 converged there). A small penalty on the departure from
    // the gyro keeps flat walls from pulling frames around.
    const bool haveTilt = pitchDegrees.size() == count && rollDegrees.size() == count;
    std::vector<double> pitch = haveTilt ? pitchDegrees : std::vector<double>(count, 0.0);
    std::vector<double> roll = haveTilt ? rollDegrees : std::vector<double>(count, 0.0);
    const std::vector<double> gyroPitch = pitch, gyroRoll = roll;
    {
        const double s2 = std::min(1.0, 360.0 / images[0].cols);
        std::vector<cv::Mat> gray(count);
        for (size_t i = 0; i < count; ++i) {
            cv::resize(images[i], gray[i], cv::Size(), s2, s2, cv::INTER_AREA);
            cv::cvtColor(gray[i], gray[i], cv::COLOR_BGR2GRAY);
        }
        const double f2 = (gray[0].cols / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
        const TiltMap direct{true, false, 1, 1};
        auto error = [&](const std::vector<double>& p, const std::vector<double>& r) {
            double penalty = 0;
            for (size_t i = 0; i < count; ++i)
                penalty += 0.15 * (std::abs(p[i] - gyroPitch[i]) + std::abs(r[i] - gyroRoll[i]));
            return cylinderOverlapError(gray, f2, gyroRotations(yawDegrees, p, r, 1.0, direct)) + penalty;
        };
        const double start = error(pitch, roll);
        double best = start;
        auto common = [&](double range, double step) {
            const std::vector<double> p0 = pitch, r0 = roll;
            double bp = 0, br = 0;
            for (double dp = -range; dp <= range + 1e-9; dp += step)
                for (double dr = -range / 2; dr <= range / 2 + 1e-9; dr += step) {
                    std::vector<double> p = p0, r = r0;
                    for (size_t i = 0; i < count; ++i) { p[i] += dp; r[i] += dr; }
                    const double e = error(p, r);
                    if (e < best) { best = e; bp = dp; br = dr; }
                }
            for (size_t i = 0; i < count; ++i) { pitch[i] = p0[i] + bp; roll[i] = r0[i] + br; }
        };
        common(4.0, 1.0);
        for (int pass = 0; pass < 1; ++pass)
            for (size_t k = 1; k < count; ++k) {
                const double p0 = pitch[k], r0 = roll[k];
                double bp = p0, br = r0;
                for (double dp = -1.5; dp <= 1.5 + 1e-9; dp += 0.5)
                    for (double dr = -1.5; dr <= 1.5 + 1e-9; dr += 0.5) {
                        pitch[k] = p0 + dp;
                        roll[k] = r0 + dr;
                        const double e = error(pitch, roll);
                        if (e < best) { best = e; bp = pitch[k]; br = roll[k]; }
                    }
                pitch[k] = bp;
                roll[k] = br;
            }
        common(1.0, 0.25);
        char text[160];
        std::snprintf(text, sizeof(text), "attitude pitch %.1f..%.1f roll %.1f..%.1f (err %.0f->%.0f); ",
                      *std::min_element(pitch.begin(), pitch.end()), *std::max_element(pitch.begin(), pitch.end()),
                      *std::min_element(roll.begin(), roll.end()), *std::max_element(roll.begin(), roll.end()),
                      start, best);
        note += text;
    }
    const TiltMap tilt{true, false, 1, 1};
    const std::vector<cv::Mat> rotations = gyroRotations(yawDegrees, pitch, roll, 1.0, tilt);
    std::vector<cv::detail::CameraParams> cameras(count);
    for (size_t i = 0; i < count; ++i) {
        cameras[i].focal = focal / scale;
        cameras[i].aspect = 1.0;
        cameras[i].ppx = images[i].cols / 2.0;
        cameras[i].ppy = images[i].rows / 2.0;
        cameras[i].R = rotations[i];
    }
    (void) small;
    return composeCameras(images, cameras, false, validityOut);
}

bool rotateUpTo(std::vector<cv::detail::CameraParams>& cameras, cv::Vec3d up, const char* how,
                std::string& note) {
    if (up[1] < 0) up = -up;
    const cv::Vec3d target(0, 1, 0);
    cv::Vec3d axis = up.cross(target);
    const double sine = cv::norm(axis), cosine = up.dot(target);
    const double angle = std::atan2(sine, cosine);
    if (angle < 1e-4) return true;
    if (angle > 35.0 * kPi / 180.0) {  // not a pan: leave the solution alone
        note += std::string(how) + " " + std::to_string(static_cast<int>(angle * 180.0 / kPi))
                + "deg off, not levelled; ";
        return false;
    }
    cv::Mat G;
    cv::Rodrigues(cv::Vec3d(axis / sine * angle), G);
    for (auto& camera : cameras) {
        cv::Mat R;
        camera.R.convertTo(R, CV_64F);
        R = G * R;
        R.convertTo(camera.R, CV_32F);
    }
    note += std::string("levelled by ") + how + " " + std::to_string(angle * 180.0 / kPi).substr(0, 4) + "deg; ";
    return true;
}

// Levels a feature solution with the gyro: each frame's world-up seen from the camera (from
// its pitch and roll, under the sweep's axis mapping) pins the solution's up vector w by least
// squares. Only used when one mapping explains the frames clearly better than the others; a
// sweep at constant pitch and roll cannot tell the signs apart, and then the pan axis is used.
bool levelWithGravity(std::vector<cv::detail::CameraParams>& cameras, const std::vector<double>& pitch,
                      const std::vector<double>& roll, std::string& note) {
    if (pitch.size() != cameras.size() || roll.size() != cameras.size() || cameras.size() < 2) return false;
    struct Fit { double residual; cv::Vec3d up; };
    std::vector<Fit> fits;
    for (int swap = 0; swap < 2; ++swap)
        for (double ps : {1.0, -1.0})
            for (double rs : {1.0, -1.0}) {
                const TiltMap map{true, swap == 1, ps, rs};
                const std::vector<double> zero(cameras.size(), 0.0);
                const std::vector<cv::Mat> tilts = gyroRotations(zero, pitch, roll, 1.0, map);
                std::vector<cv::Vec3d> seen;
                cv::Vec3d w(0, 0, 0);
                for (size_t i = 0; i < cameras.size(); ++i) {
                    cv::Mat T, R;
                    tilts[i].convertTo(T, CV_64F);
                    cameras[i].R.convertTo(R, CV_64F);
                    cv::Mat u = T.t() * cv::Mat(cv::Vec3d(0, 1, 0));
                    seen.emplace_back(u.at<double>(0), u.at<double>(1), u.at<double>(2));
                    cv::Mat world = R * u;
                    w += cv::Vec3d(world.at<double>(0), world.at<double>(1), world.at<double>(2));
                }
                w *= 1.0 / cv::norm(w);
                double residual = 0;
                for (size_t i = 0; i < cameras.size(); ++i) {
                    cv::Mat R;
                    cameras[i].R.convertTo(R, CV_64F);
                    cv::Mat local = R.t() * cv::Mat(w);
                    residual += cv::norm(cv::Vec3d(local.at<double>(0), local.at<double>(1),
                                                   local.at<double>(2)) - seen[i]);
                }
                fits.push_back({residual / cameras.size(), w});
            }
    std::sort(fits.begin(), fits.end(), [](const Fit& a, const Fit& b) { return a.residual < b.residual; });
    // Residual is in radians of up-vector disagreement: 0.02 ~ 1.1 deg.
    if (!(fits[0].residual < 0.03 && fits[1].residual > fits[0].residual * 2.0)) return false;
    return rotateUpTo(cameras, fits[0].up, "gravity", note);
}

// Rotates the whole solution so the pan axis is vertical. A hand-held sweep turns about the
// vertical while pitched up or down; wave correction instead lays the cameras on a great circle,
// which bends a pitched sweep's horizon into an arc. The pan axis is the rotation axis between
// neighbouring cameras (world frame), averaged and weighted by angle.
// Rotates the whole solution so the pan axis is vertical. A hand-held sweep turns about the
// vertical while pitched up or down; wave correction instead lays the cameras on a great circle,
// which bends a pitched sweep's horizon into an arc. The pan axis is the rotation axis between
// neighbouring cameras (world frame), averaged and weighted by angle.
bool levelPanAxis(std::vector<cv::detail::CameraParams>& cameras, std::string& note) {
    if (cameras.size() < 2) return false;
    cv::Vec3d sum(0, 0, 0);
    for (size_t i = 1; i < cameras.size(); ++i) {
        cv::Mat a, b;
        cameras[i - 1].R.convertTo(a, CV_64F);
        cameras[i].R.convertTo(b, CV_64F);
        cv::Mat relative = b * a.t();
        cv::Vec3d axis;
        cv::Rodrigues(relative, axis);
        const double angle = cv::norm(axis);
        if (angle < 1e-3) continue;
        if (!(sum == cv::Vec3d(0, 0, 0)) && axis.dot(sum) < 0) axis = -axis;
        sum += axis;  // length = angle: larger turns weigh more
    }
    const double length = cv::norm(sum);
    if (length < 1e-3) return false;
    return rotateUpTo(cameras, sum / length, "pan axis", note);
}

// Cylindrical compose of full-resolution cameras: frames are reduced to <= 2000 px (cameras
// scaled to match), then exposure compensation, seams and a multiband blend.
cv::Mat composeCameras(const std::vector<cv::Mat>& images, std::vector<cv::detail::CameraParams> cameras,
                       bool graphCut, cv::Mat& validityOut) {
    const size_t count = images.size();
    const double longSide = std::max(images[0].cols, images[0].rows);
    const double scale = std::min(1.0, 2000.0 / longSide);
    std::vector<cv::Mat> small(count);
    std::vector<int> component(count);
    for (size_t i = 0; i < count; ++i) {
        cv::resize(images[i], small[i], cv::Size(), scale, scale, cv::INTER_AREA);
        cameras[i].focal *= scale;
        cameras[i].ppx *= scale;
        cameras[i].ppy *= scale;
        cameras[i].R.convertTo(cameras[i].R, CV_32F);
        component[i] = static_cast<int>(i);
    }
    auto stitcher = cv::Stitcher::create(cv::Stitcher::PANORAMA);
    stitcher->setWarper(cv::makePtr<cv::CylindricalWarper>());
    stitcher->setExposureCompensator(cv::makePtr<BoundedGainCompensator>());
    if (graphCut)
        stitcher->setSeamFinder(cv::makePtr<cv::detail::GraphCutSeamFinder>(
                cv::detail::GraphCutSeamFinder::COST_COLOR_GRAD));
    else
        stitcher->setSeamFinder(cv::makePtr<cv::detail::VoronoiSeamFinder>());
    stitcher->setBlender(cv::makePtr<cv::detail::MultiBandBlender>());
    stitcher->setWaveCorrection(false);
    // The cameras are given at the frames' own scale: no registration or compositing rescale.
    stitcher->setRegistrationResol(cv::Stitcher::ORIG_RESOL);
    stitcher->setSeamEstimationResol(0.1);
    stitcher->setCompositingResol(cv::Stitcher::ORIG_RESOL);
    cv::Mat panorama;
    if (stitcher->setTransform(small, cameras, component) != cv::Stitcher::OK) return {};
    if (stitcher->composePanorama(panorama) != cv::Stitcher::OK) return {};
    validityOut = stitcher->resultMask().getMat(cv::ACCESS_READ).clone();
    return panorama;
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

// One horizontal band. A blank wall scores the same at every shift, so only a sharp dip is kept.
double bandSad(const cv::Mat& a, const cv::Mat& b, int dx, int dy, int y0, int y1) {
    const int w = a.cols, h = a.rows;
    const int ow = w - std::abs(dx);
    if (ow < w / 10 || y1 - y0 < 8) return 1e9;
    const int ax = std::max(0, dx), bx = std::max(0, -dx);
    const int ay = std::max(0, dy), by = std::max(0, -dy);
    const int oh = h - std::abs(dy);
    const int bStart = std::max(y0, by);
    const int bEnd = std::min(y1, by + oh);
    if (bEnd - bStart < 8) return 1e9;
    double sum = 0;
    int n = 0;
    for (int y = bStart; y < bEnd; y += 2) {
        const uchar* pa = a.ptr<uchar>(ay + (y - by));
        const uchar* pb = b.ptr<uchar>(y);
        for (int x = 0; x < ow; x += 4) {
            sum += std::abs(int(pa[ax + x]) - int(pb[bx + x]));
            ++n;
        }
    }
    return n < 16 ? 1e9 : sum / n;
}

struct RowPair { Shift rigid; std::vector<float> dx; };

// A desk and the wall behind it do not move by the same number of pixels. Each band keeps
// its own horizontal shift when that shift is a real match; a blank band follows its neighbours.
RowPair alignRows(const cv::Mat& a, const cv::Mat& b, int predDx) {
    const Shift rigid = searchShift(a, b, predDx, 0);
    const int h = a.rows, w = a.cols;
    std::vector<float> dx(h, static_cast<float>(rigid.dx));
    if (rigid.error >= 1e8 || h < 32 || w < 32) return {rigid, dx};
    const int bands = 12;
    const int step = std::max(4, w / 64);
    const int maxDx = w - std::max(32, w / 8);
    const int away = std::max(step * 2, w / 6);
    struct Sample { int y; float dx; bool sure; };
    std::vector<Sample> trusted;
    for (int band = 0; band < bands; ++band) {
        const int y0 = band * h / bands;
        const int y1 = (band + 1) * h / bands;
        Shift best{rigid.dx, rigid.dy, bandSad(a, b, rigid.dx, rigid.dy, y0, y1)};
        for (int x = -maxDx; x <= maxDx; x += step) {
            const double error = bandSad(a, b, x, rigid.dy, y0, y1);
            if (error + 1.5 < best.error) best = {x, rigid.dy, error};
        }
        const int fine = std::max(1, step / 3);
        const int fx = best.dx;
        for (int x = fx - step; x <= fx + step; x += fine) {
            const double error = bandSad(a, b, x, rigid.dy, y0, y1);
            if (error < best.error) best = {x, rigid.dy, error};
        }
        const double left = bandSad(a, b, best.dx - away, rigid.dy, y0, y1);
        const double right = bandSad(a, b, best.dx + away, rigid.dy, y0, y1);
        if (best.error < 1e8 && best.error + 3.0 < std::min(left, right))
            trusted.push_back({(y0 + y1) / 2, static_cast<float>(best.dx), true});
    }
    if (trusted.size() < 2) return {rigid, dx};
    // One band that jumps away from both neighbours is a false lock, not a new depth.
    if (trusted.size() >= 3) {
        const float jump = w / 10.f;
        for (size_t i = 1; i + 1 < trusted.size(); ++i) {
            const float left = trusted[i - 1].dx, right = trusted[i + 1].dx;
            if (std::abs(left - right) < jump / 2.f
                    && std::abs(trusted[i].dx - (left + right) / 2.f) > jump)
                trusted[i].dx = (left + right) / 2.f;
        }
    }
    // A ramp between a near row and a far row shears the picture. Each row keeps the
    // nearest confident shift, so the change is a step at the depth boundary.
    for (int y = 0; y < h; ++y) {
        size_t best = 0;
        int bestDist = std::abs(y - trusted[0].y);
        for (size_t i = 1; i < trusted.size(); ++i) {
            const int dist = std::abs(y - trusted[i].y);
            if (dist < bestDist) { bestDist = dist; best = i; }
        }
        dx[y] = trusted[best].dx;
    }
    return {rigid, dx};
}

std::vector<float> scaleShiftRows(const std::vector<float>& searchDx, int outRows, double scale) {
    std::vector<float> out(std::max(0, outRows), 0.f);
    const int n = static_cast<int>(searchDx.size());
    if (n <= 0 || outRows <= 0) return out;
    for (int y = 0; y < outRows; ++y) {
        const double sy = (y + 0.5) * n / static_cast<double>(outRows) - 0.5;
        const int i0 = std::max(0, std::min(n - 1, static_cast<int>(std::floor(sy))));
        const int i1 = std::min(n - 1, i0 + 1);
        const float t = std::max(0.f, std::min(1.f, static_cast<float>(sy - i0)));
        out[y] = (searchDx[i0] * (1.f - t) + searchDx[i1] * t) * static_cast<float>(scale);
    }
    return out;
}

float medianShift(std::vector<float> values) {
    if (values.empty()) return 0.f;
    const size_t mid = values.size() / 2;
    std::nth_element(values.begin(), values.begin() + static_cast<std::ptrdiff_t>(mid), values.end());
    return values[mid];
}

// Horizontal-only remap. Rows that would sample outside the frame are masked off.
cv::Mat warpRowShift(const cv::Mat& src, const std::vector<float>& residual, cv::Mat& mask) {
    const int h = src.rows, w = src.cols;
    mask = cv::Mat(h, w, CV_8U, cv::Scalar(255));
    float peak = 0.f;
    for (float r : residual) peak = std::max(peak, std::abs(r));
    if (peak < 1.5f || h <= 0 || w <= 0) return src;
    cv::Mat mapX(h, w, CV_32F), mapY(h, w, CV_32F);
    mask.setTo(0);
    for (int y = 0; y < h; ++y) {
        const float r = y < static_cast<int>(residual.size()) ? residual[y] : 0.f;
        float* mx = mapX.ptr<float>(y);
        float* my = mapY.ptr<float>(y);
        uchar* mk = mask.ptr<uchar>(y);
        const int x0 = std::min(w, std::max(0, static_cast<int>(std::ceil(r)) + 1));
        const int x1 = std::max(x0, std::min(w, static_cast<int>(std::floor(static_cast<float>(w) + r)) - 1));
        for (int x = 0; x < w; ++x) {
            mx[x] = static_cast<float>(x) - r;
            my[x] = static_cast<float>(y);
            if (x >= x0 && x < x1) mk[x] = 255;
        }
    }
    cv::Mat dst;
    cv::remap(src, dst, mapX, mapY, cv::INTER_LINEAR, cv::BORDER_CONSTANT, cv::Scalar(0, 0, 0));
    return dst;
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
    auto flatError = [&](double sign, std::vector<Shift>& shifts,
                         std::vector<std::vector<float>>& rows) {
        shifts.assign(count, Shift{0, 0, 0});
        rows.assign(count, {});
        double total = 0;
        int pairs = 0;
        for (size_t i = 1; i < count; ++i) {
            const int pred = static_cast<int>(std::lround(sign * yawDelta(i)));
            RowPair aligned = alignRows(searchGray[i - 1], searchGray[i], pred);
            shifts[i] = aligned.rigid;
            rows[i] = std::move(aligned.dx);
            if (shifts[i].error >= 1e8) return 1e9;
            total += shifts[i].error;
            ++pairs;
        }
        return pairs == 0 ? 1e9 : total / pairs;
    };
    std::vector<Shift> positiveShifts, negativeShifts;
    std::vector<std::vector<float>> positiveRows, negativeRows;
    const double positiveError = flatError(1.0, positiveShifts, positiveRows);
    const double negativeError = flatError(-1.0, negativeShifts, negativeRows);
    const double sign = positiveError <= negativeError ? 1.0 : -1.0;
    const std::vector<Shift>& flatShifts = sign > 0 ? positiveShifts : negativeShifts;
    const std::vector<std::vector<float>>& flatRows = sign > 0 ? positiveRows : negativeRows;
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
    int rowParallax = 0;
    if (!useCylinder) {
        std::vector<float> acc(searchH, 0.f);
        std::vector<cv::Point> origins(count);
        std::vector<std::vector<float>> residual(count);
        int minX = 0, minY = 0, atY = 0;
        for (size_t i = 0; i < count; ++i) {
            if (i > 0) {
                const bool haveRows = i < flatRows.size()
                        && flatRows[i].size() == static_cast<size_t>(searchH);
                float lo = 0.f, hi = 0.f;
                for (int y = 0; y < searchH; ++y) {
                    const float step = haveRows ? flatRows[i][y]
                                                : static_cast<float>(flatShifts[i].dx);
                    if (y == 0) lo = hi = step;
                    lo = std::min(lo, step);
                    hi = std::max(hi, step);
                    acc[y] += step;
                }
                rowParallax = std::max(rowParallax, static_cast<int>(std::lround(hi - lo)));
                atY += static_cast<int>(std::lround(flatShifts[i].dy * toOut));
            }
            std::vector<float> scaled = scaleShiftRows(acc, outH, toOut);
            const int refX = static_cast<int>(std::lround(medianShift(scaled)));
            origins[i] = cv::Point(refX, atY);
            minX = std::min(minX, refX);
            minY = std::min(minY, atY);
            residual[i].resize(outH);
            for (int y = 0; y < outH; ++y) residual[i][y] = scaled[y] - refX;
        }
        const cv::Point minimum(minX, minY);
        for (size_t i = 0; i < count; ++i) {
            cv::resize(originals[i], frames[i].image, cv::Size(outW, outH), 0, 0, cv::INTER_AREA);
            frames[i].image = warpRowShift(frames[i].image, residual[i], frames[i].mask);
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
    if (!useCylinder && rowParallax > 0)
        note += "row_parallax=" + std::to_string(rowParallax) + "; ";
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

// ---------------------------------------------------------------------------------------------
// Rotation pipeline (primary). Every neighbouring pair's rotation is measured from the images:
// SIFT matches turned into viewing rays at the calibrated focal, a RANSAC rotation-only fit
// (a phone turned in the hand is a rotation, not a homography), checked against the gyro so a
// repeated pattern cannot win. Pairs without enough matches take the gyro's relative rotation.
// The chain is bundle adjusted (rays), levelled, and composed on a cylinder from the central
// strip of each frame only, with gain compensation, bisector seams and a multiband blend.

struct PairFit {
    bool fromImages = false;
    cv::Matx33d rotation = cv::Matx33d::eye();  // maps rays of frame i-1 into frame i
    int inliers = 0;
    double residualPx = 0;
    double degrees = 0;
    std::vector<cv::DMatch> matches;
    std::vector<uchar> mask;
};

cv::Matx33d kabsch(const std::vector<cv::Vec3d>& a, const std::vector<cv::Vec3d>& b) {
    cv::Matx33d h = cv::Matx33d::zeros();
    for (size_t i = 0; i < a.size(); ++i) h += cv::Matx33d(b[i] * a[i].t());
    cv::Mat w, u, vt;
    cv::SVD::compute(cv::Mat(h), w, u, vt);
    cv::Mat d = cv::Mat::eye(3, 3, CV_64F);
    if (cv::determinant(u * vt) < 0) d.at<double>(2, 2) = -1;
    cv::Mat r = u * d * vt;
    return cv::Matx33d(reinterpret_cast<double*>(r.data));
}

double rotationDegrees(const cv::Matx33d& r) {
    const double c = std::max(-1.0, std::min(1.0, (cv::trace(r) - 1.0) / 2.0));
    return std::acos(c) * 180.0 / kPi;
}

cv::Vec3d ray(const cv::Point2f& p, double cx, double cy, double f) {
    cv::Vec3d v((p.x - cx) / f, (p.y - cy) / f, 1.0);
    return v / cv::norm(v);
}

PairFit fitPair(const std::vector<cv::KeyPoint>& ka, const cv::Mat& da, const std::vector<cv::KeyPoint>& kb,
                const cv::Mat& db, cv::Size size, double f, const cv::Matx33d& gyro,
                std::vector<std::vector<cv::DMatch>>& knn) {
    PairFit fit;
    if (da.empty() || db.empty()) return fit;
    // Descriptors and their nearest neighbours do not depend on the trial focal length.
    if (knn.empty()) cv::BFMatcher(cv::NORM_L2).knnMatch(da, db, knn, 2);
    std::vector<cv::DMatch> good;
    std::vector<cv::Vec3d> ra, rb;
    const double cx = size.width / 2.0, cy = size.height / 2.0;
    for (const auto& m : knn) {
        if (m.size() < 2 || m[0].distance >= 0.75f * m[1].distance) continue;
        const cv::Vec3d a = ray(ka[m[0].queryIdx].pt, cx, cy, f), b = ray(kb[m[0].trainIdx].pt, cx, cy, f);
        // The gyro seeds the search: a match must agree with the gyro turn within ~25 deg.
        if (std::acos(std::max(-1.0, std::min(1.0, (gyro * a).dot(b)))) > 25.0 * kPi / 180.0) continue;
        good.push_back(m[0]);
        ra.push_back(a);
        rb.push_back(b);
    }
    if (good.size() < 8) return fit;
    const double threshold = 2.5 / f;  // ~2.5 px
    cv::RNG rng(1234);
    int bestCount = 0;
    cv::Matx33d best = cv::Matx33d::eye();
    for (int iteration = 0; iteration < 600; ++iteration) {
        const int i = rng.uniform(0, static_cast<int>(good.size()));
        const int j = rng.uniform(0, static_cast<int>(good.size()));
        if (i == j) continue;
        const cv::Vec3d ci = ra[i].cross(ra[j]), cj = rb[i].cross(rb[j]);
        if (cv::norm(ci) < 1e-3) continue;
        const cv::Matx33d r = kabsch({ra[i], ra[j], ci / cv::norm(ci)}, {rb[i], rb[j], cj / cv::norm(cj)});
        int count = 0;
        for (size_t k = 0; k < good.size(); ++k)
            if (cv::norm(r * ra[k] - rb[k]) < threshold) ++count;
        if (count > bestCount) { bestCount = count; best = r; }
    }
    std::vector<cv::Vec3d> ia, ib;
    fit.mask.assign(good.size(), 0);
    for (int pass = 0; pass < 2; ++pass) {
        ia.clear();
        ib.clear();
        for (size_t k = 0; k < good.size(); ++k) {
            fit.mask[k] = cv::norm(best * ra[k] - rb[k]) < threshold ? 1 : 0;
            if (fit.mask[k]) { ia.push_back(ra[k]); ib.push_back(rb[k]); }
        }
        if (ia.size() >= 3) best = kabsch(ia, ib);
    }
    double sum = 0;
    for (size_t k = 0; k < ia.size(); ++k) sum += std::pow(cv::norm(best * ia[k] - ib[k]) * f, 2);
    fit.rotation = best;
    fit.inliers = static_cast<int>(ia.size());
    fit.residualPx = ia.empty() ? 0 : std::sqrt(sum / ia.size());
    fit.degrees = rotationDegrees(best);
    fit.matches = good;
    // A strong match set may correct the gyro by up to 15 deg (a fused heading under-read ~11 deg
    // per step on real sweeps); a thin one must agree with it within 8 deg.
    const double offGyro = rotationDegrees(best * gyro.t());
    fit.fromImages = (fit.inliers >= 15 && offGyro < 15.0)
            || (fit.inliers >= 10 && fit.residualPx < 2.0 && offGyro < 8.0);
    return fit;
}

// Keeps only the central strip of each frame: from the bisector with one neighbour to the
// bisector with the other plus a blend band; the outer frames keep a little more outward.
cv::Mat stripMask(cv::Size size, double f, const cv::Matx33d* toPrevious, const cv::Matx33d* toNext) {
    const double cx = size.width / 2.0, band = size.width * 0.16;
    auto centreX = [&](const cv::Matx33d& toOther) {
        // Where the neighbour's optical axis falls in this frame.
        const cv::Vec3d axis = toOther.t() * cv::Vec3d(0, 0, 1);
        return axis[2] > 0.1 ? cx + f * axis[0] / axis[2] : (axis[0] > 0 ? 1e9 : -1e9);
    };
    double left = cx - size.width * 0.45, right = cx + size.width * 0.45;
    for (const cv::Matx33d* other : {toPrevious, toNext}) {
        if (other == nullptr) continue;
        const double x = centreX(*other);
        if (x > cx) right = std::min(right, (cx + x) / 2.0 + band);
        else left = std::max(left, (cx + x) / 2.0 - band);
    }
    cv::Mat mask(size, CV_8U, cv::Scalar(0));
    const int x0 = std::max(0, static_cast<int>(left)), x1 = std::min(size.width, static_cast<int>(right));
    if (x1 > x0) mask(cv::Rect(x0, 0, x1 - x0, size.height)).setTo(255);
    return mask;
}

// A single rotation fits distant objects, but a handheld sweep also translates the lens.
// Measure the residual displacement at textured patches across the common strip. Move
// both sides halfway, fading to zero away from the seam so corrections cannot accumulate.
void alignOverlap(cv::UMat& a, cv::UMat& b, const cv::UMat& ma, const cv::UMat& mb,
                  cv::Point ca, cv::Point cb) {
    cv::Rect common = cv::Rect(ca, a.size()) & cv::Rect(cb, b.size());
    if (common.empty()) return;
    cv::Mat mask = ma.getMat(cv::ACCESS_READ)(common - ca) & mb.getMat(cv::ACCESS_READ)(common - cb);
    cv::Rect band = cv::boundingRect(mask);
    if (band.width < 120 || band.height < 160) return;
    const cv::Rect region = band + common.tl();
    cv::Mat gray[2];
    cv::cvtColor(a.getMat(cv::ACCESS_READ)(region - ca), gray[0], cv::COLOR_BGR2GRAY);
    cv::cvtColor(b.getMat(cv::ACCESS_READ)(region - cb), gray[1], cv::COLOR_BGR2GRAY);
    constexpr int radius = 24, search = 32, margin = radius + search;
    std::vector<cv::Point2f> points, offsets;
    for (int y = margin; y + margin < band.height; y += 48) {
        for (int x = margin; x + margin < band.width; x += 48) {
            if (!mask.at<uchar>(band.y + y, band.x + x)) continue;
            auto match = [&](int from, cv::Point p, cv::Point& shift) {
                cv::Rect box(p.x - margin, p.y - margin, 2 * margin, 2 * margin);
                if ((box & cv::Rect({}, band.size())) != box) return false;
                cv::Mat patch = gray[from](cv::Rect(p.x - radius, p.y - radius, 2 * radius, 2 * radius));
                cv::Scalar mean, sigma;
                cv::meanStdDev(patch, mean, sigma);
                if (sigma[0] < 10) return false;
                cv::Mat scores;
                cv::matchTemplate(gray[1 - from](box), patch, scores, cv::TM_CCOEFF_NORMED);
                double peak;
                cv::minMaxLoc(scores, nullptr, &peak, nullptr, &shift);
                shift -= cv::Point(search, search);
                return peak > 0.82 && cv::norm(shift) < search;
            };
            cv::Point p(x, y), delta, back;
            if (match(0, p, delta) && match(1, p + delta, back) && cv::norm(delta + back) <= 2) {
                points.emplace_back(p);
                offsets.emplace_back(delta);
            }
        }
    }
    if (points.size() < 6) return;
    cv::Mat grid(band.height / 16 + 1, band.width / 16 + 1, CV_32FC2);
    for (int y = 0; y < grid.rows; ++y) for (int x = 0; x < grid.cols; ++x) {
        cv::Point2f pos((x + .5f) * band.width / grid.cols, (y + .5f) * band.height / grid.rows);
        float weights = .15f;
        cv::Point2f sum;
        for (size_t k = 0; k < points.size(); ++k) {
            auto d = points[k] - pos;
            float w = std::exp(-d.dot(d) / (2.f * 72 * 72));
            weights += w;
            sum += offsets[k] * w;
        }
        float edge = std::min({pos.x, pos.y, band.width - pos.x, band.height - pos.y});
        auto shift = sum * (.5f * std::min(1.f, edge / 80.f) / weights);
        grid.at<cv::Vec2f>(y, x) = {shift.x, shift.y};
    }
    cv::Mat field;
    cv::resize(grid, field, band.size());
    auto correct = [&](cv::UMat& image, cv::Point corner, float sign) {
        cv::Mat map = field * sign;
        for (int y = 0; y < map.rows; ++y) for (int x = 0; x < map.cols; ++x) {
            auto& uv = map.at<cv::Vec2f>(y,x);
            uv += cv::Vec2f(x,y);
        }
        cv::Mat part = image.getMat(cv::ACCESS_RW)(region - corner), corrected;
        cv::remap(part, corrected, map, cv::noArray(), cv::INTER_LINEAR, cv::BORDER_REPLICATE);
        corrected.copyTo(part, mask(band));
    };
    correct(a, ca, -1.f);
    correct(b, cb, 1.f);
}

void straightenCylinder(cv::Mat& image, double focal, std::string& note);

cv::Mat rotationStitch(const std::vector<cv::Mat>& images, const std::vector<double>& yawDegrees,
                       const std::vector<double>& pitchDegrees, const std::vector<double>& rollDegrees,
                       double fieldOfViewDegrees, cv::Mat& validityOut, std::string& note,
                       PanoramaGeometry& geometry, const std::function<bool()>& isCancelled,
                       double& cylinderFocal) {
    const size_t count = images.size();
    if (count < 2 || yawDegrees.size() != count) return {};
    const int64 started = cv::getTickCount();
    auto stamp = [&](const char* what) {
        char text[64];
        std::snprintf(text, sizeof(text), "%s@%.1fs ", what,
                      (cv::getTickCount() - started) / cv::getTickFrequency());
        note += text;
    };
    // Matching scale: ~900 px wide.
    const double ms = std::min(1.0, 900.0 / images[0].cols);
    const cv::Size msize(static_cast<int>(std::lround(images[0].cols * ms)),
                         static_cast<int>(std::lround(images[0].rows * ms)));
    double f = (msize.width / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
    auto sift = cv::SIFT::create(4000);
    std::vector<cv::detail::ImageFeatures> features(count);
    for (size_t i = 0; i < count; ++i) {
        if (isCancelled()) return {};
        cv::Mat gray;
        cv::resize(images[i], gray, msize, 0, 0, cv::INTER_AREA);
        cv::cvtColor(gray, gray, cv::COLOR_BGR2GRAY);
        features[i].img_idx = static_cast<int>(i);
        features[i].img_size = msize;
        cv::Mat descriptors;
        sift->detectAndCompute(gray, cv::noArray(), features[i].keypoints, descriptors);
        features[i].descriptors = descriptors.getUMat(cv::ACCESS_READ);
    }
    stamp("features");
    const bool haveTilt = pitchDegrees.size() == count && rollDegrees.size() == count;
    const std::vector<double> zero(count, 0.0);
    const TiltMap direct{true, false, 1, 1};
    const std::vector<cv::Mat> gyroCams = gyroRotations(yawDegrees, haveTilt ? pitchDegrees : zero,
                                                        haveTilt ? rollDegrees : zero, 1.0, direct);
    std::vector<PairFit> pairs(count);
    std::vector<std::vector<std::vector<cv::DMatch>>> neighbours(count);
    std::vector<cv::Matx33d> world(count, cv::Matx33d::eye());
    {
        cv::Mat g0;
        gyroCams[0].convertTo(g0, CV_64F);
        world[0] = cv::Matx33d(reinterpret_cast<double*>(g0.data));
    }
    // Focal check: the calibrated focal is tried against nearby ones (the preview path can crop
    // the view, which the lens figures do not show); the focal the pair matches agree with most wins.
    {
        auto turnFor = [&](size_t i) {
            double step = yawDegrees[i] - yawDegrees[i - 1];
            while (step > 180.0) step -= 360.0;
            while (step < -180.0) step += 360.0;
            cv::Mat m;
            axisRotation(1, -step * kPi / 180.0).convertTo(m, CV_64F);
            return cv::Matx33d(reinterpret_cast<double*>(m.data));
        };
        double bestScore = -1, bestF = f;
        for (double fov = fieldOfViewDegrees * 0.6; fov <= fieldOfViewDegrees * 1.08; fov += 1.0) {
            const double candidate = (msize.width / 2.0) / std::tan(fov * kPi / 360.0);
            double score = 0;
            for (size_t i = 1; i < count; ++i) {
                const PairFit fit = fitPair(features[i - 1].keypoints, features[i - 1].descriptors.getMat(cv::ACCESS_READ),
                                            features[i].keypoints, features[i].descriptors.getMat(cv::ACCESS_READ),
                                            msize, candidate, turnFor(i), neighbours[i]);
                if (fit.fromImages && fit.inliers >= 15) score += fit.inliers;
            }
            // Prefer the calibrated value on ties.
            if (score > bestScore * 1.05 || (score >= bestScore && std::abs(candidate - f) < std::abs(bestF - f))) {
                bestScore = score;
                bestF = candidate;
            }
        }
        if (bestScore > 0 && std::abs(bestF / f - 1.0) > 0.02) {
            char text[96];
            std::snprintf(text, sizeof(text), "focal %.0f->%.0f (fov %.1f->%.1f); ", f, bestF, fieldOfViewDegrees,
                          2.0 * std::atan(msize.width / 2.0 / bestF) * 180.0 / kPi);
            note += text;
            f = bestF;
        }
    }
    int imagePairs = 0;
    std::vector<cv::Matx33d> gyroRels(count, cv::Matx33d::eye());
    std::vector<double> gyroSteps(count, 0.0);
    for (size_t i = 1; i < count; ++i) {
        if (isCancelled()) return {};
        cv::Mat a, b;
        gyroCams[i - 1].convertTo(a, CV_64F);
        gyroCams[i].convertTo(b, CV_64F);
        gyroRels[i] = cv::Matx33d(reinterpret_cast<double*>(b.data)).t()
                * cv::Matx33d(reinterpret_cast<double*>(a.data));
        // The seed/check uses the gyro turn alone: its pitch/roll axes are uncertain per hold.
        double yawStep = yawDegrees[i] - yawDegrees[i - 1];
        while (yawStep > 180.0) yawStep -= 360.0;
        while (yawStep < -180.0) yawStep += 360.0;
        gyroSteps[i] = yawStep;
        cv::Mat yawOnly;
        axisRotation(1, -yawStep * kPi / 180.0).convertTo(yawOnly, CV_64F);
        const cv::Matx33d gyroTurn(reinterpret_cast<double*>(yawOnly.data));
        cv::Mat da = features[i - 1].descriptors.getMat(cv::ACCESS_READ);
        cv::Mat db = features[i].descriptors.getMat(cv::ACCESS_READ);
        pairs[i] = fitPair(features[i - 1].keypoints, da, features[i].keypoints, db, msize, f, gyroTurn, neighbours[i]);
        if (pairs[i].fromImages) ++imagePairs;
    }
    stamp("pairs");
    // The gyro's turn scale is checked against the image pairs (a fused heading near monitors
    // under-read ~30% on real sweeps); gyro-only pairs use the measured scale.
    std::vector<double> ratios;
    for (size_t i = 1; i < count; ++i)
        if (pairs[i].fromImages && std::abs(gyroSteps[i]) > 3.0)
            ratios.push_back(pairs[i].degrees / std::abs(gyroSteps[i]));
    double gyroScale = 1.0;
    if (!ratios.empty()) {
        std::sort(ratios.begin(), ratios.end());
        gyroScale = std::max(0.7, std::min(1.8, ratios[ratios.size() / 2]));
    }
    for (size_t i = 1; i < count; ++i) {
        cv::Matx33d rel = pairs[i].rotation;
        if (!pairs[i].fromImages) {
            cv::Mat yawOnly;
            axisRotation(1, -gyroSteps[i] * gyroScale * kPi / 180.0).convertTo(yawOnly, CV_64F);
            rel = cv::Matx33d(reinterpret_cast<double*>(yawOnly.data));
        }
        world[i] = world[i - 1] * rel.t();
        char text[160];
        std::snprintf(text, sizeof(text), "pair %zu-%zu %s %.1fdeg (gyro %.1f) %d inliers %.1fpx; ",
                      i - 1, i, pairs[i].fromImages ? "image" : "GYRO", rotationDegrees(rel),
                      std::abs(gyroSteps[i]), pairs[i].inliers, pairs[i].residualPx);
        note += text;
        geometry.pairDegrees.push_back(rotationDegrees(rel));
        geometry.pairResidualPx.push_back(pairs[i].fromImages ? pairs[i].residualPx : -1.0);
        geometry.pairInliers.push_back(pairs[i].inliers);
    }
    if (imagePairs == 0) {
        note += "rotation stitch: no pair matched by images; ";
        return {};  // the gyro chain (FOV and attitude fitted on the overlaps) handles it
    }
    if (std::abs(gyroScale - 1.0) > 0.05) {
        char text[64];
        std::snprintf(text, sizeof(text), "gyro scale %.2f; ", gyroScale);
        note += text;
    }
    std::vector<cv::detail::CameraParams> cameras(count);
    for (size_t i = 0; i < count; ++i) {
        cameras[i].focal = f;
        cameras[i].aspect = 1.0;
        cameras[i].ppx = msize.width / 2.0;
        cameras[i].ppy = msize.height / 2.0;
        cv::Mat(world[i]).convertTo(cameras[i].R, CV_32F);
    }
    // Bundle adjustment over the image pairs (rays), focal shared; skipped when it wanders.
    if (imagePairs >= 2 && std::getenv("PANORAMA_NO_BA") == nullptr) {
        try {
            std::vector<cv::detail::MatchesInfo> matches(count * count);
            for (size_t i = 1; i < count; ++i) {
                if (!pairs[i].fromImages) continue;
                for (int dir = 0; dir < 2; ++dir) {
                    cv::detail::MatchesInfo& m = matches[dir == 0 ? (i - 1) * count + i : i * count + i - 1];
                    m.src_img_idx = static_cast<int>(dir == 0 ? i - 1 : i);
                    m.dst_img_idx = static_cast<int>(dir == 0 ? i : i - 1);
                    for (size_t k = 0; k < pairs[i].matches.size(); ++k) {
                        cv::DMatch d = pairs[i].matches[k];
                        if (dir == 1) std::swap(d.queryIdx, d.trainIdx);
                        m.matches.push_back(d);
                    }
                    m.inliers_mask = pairs[i].mask;
                    m.num_inliers = pairs[i].inliers;
                    m.confidence = 2.0;
                    m.H = cv::Mat::eye(3, 3, CV_64F);
                }
            }
            std::vector<cv::detail::CameraParams> adjusted = cameras;
            cv::detail::BundleAdjusterRay adjuster;
            adjuster.setConfThresh(1.0);
            if (adjuster(features, matches, adjusted)) {
                bool sane = true;
                for (size_t i = 0; i < count && sane; ++i) {
                    cv::Mat x, y;
                    adjusted[i].R.convertTo(x, CV_64F);
                    cameras[i].R.convertTo(y, CV_64F);
                    // BA may rotate the whole set; compare relative turns only.
                    if (i > 0) {
                        cv::Mat px, py;
                        adjusted[i - 1].R.convertTo(px, CV_64F);
                        cameras[i - 1].R.convertTo(py, CV_64F);
                        const double before = rotationDegrees(cv::Matx33d(reinterpret_cast<double*>(cv::Mat(py.t() * y).data)));
                        const double after = rotationDegrees(cv::Matx33d(reinterpret_cast<double*>(cv::Mat(px.t() * x).data)));
                        sane = std::abs(before - after) < 3.0;
                    }
                }
                sane = sane && std::abs(adjusted[0].focal / f - 1.0) < 0.2;
                if (sane) {
                    char text[96];
                    std::snprintf(text, sizeof(text), "bundle adjusted (focal %.0f->%.0f); ", f, adjusted[0].focal);
                    note += text;
                    cameras = adjusted;
                } else note += "bundle adjustment rejected; ";
            }
        } catch (const cv::Exception& error) {
            note += std::string("bundle adjustment threw: ") + error.err + "; ";
        }
    }
    stamp("adjust");
    if (!(haveTilt && count >= 3 && levelWithGravity(cameras, pitchDegrees, rollDegrees, note)))
        levelPanAxis(cameras, note);
    // Relative rotations after adjustment, for the strip masks.
    std::vector<cv::Matx33d> R(count);
    for (size_t i = 0; i < count; ++i) {
        cv::Mat r;
        cameras[i].R.convertTo(r, CV_64F);
        R[i] = cv::Matx33d(reinterpret_cast<double*>(r.data));
    }
    // Compose at <= 2000 px.
    const double cs = std::min(1.0, 2000.0 / std::max(images[0].cols, images[0].rows));
    const double toCompose = cs / ms;
    const double focal = cameras[0].focal * toCompose;
    cv::detail::CylindricalWarper warper(static_cast<float>(focal));
    std::vector<cv::UMat> warped(count), warpedMasks(count);
    std::vector<cv::Point> corners(count);
    std::vector<cv::Size> sizes(count);
    for (size_t i = 0; i < count; ++i) {
        if (isCancelled()) return {};
        cv::Mat image;
        cv::resize(images[i], image, cv::Size(), cs, cs, cv::INTER_AREA);
        cv::Mat K = cv::Mat::eye(3, 3, CV_32F);
        K.at<float>(0, 0) = K.at<float>(1, 1) = static_cast<float>(focal);
        K.at<float>(0, 2) = image.cols / 2.f;
        K.at<float>(1, 2) = image.rows / 2.f;
        const cv::Matx33d previous = i > 0 ? R[i].t() * R[i - 1] : cv::Matx33d::eye();
        const cv::Matx33d next = i + 1 < count ? R[i].t() * R[i + 1] : cv::Matx33d::eye();
        // toOther maps this frame's rays into the other's: R_other^T R_this.
        const cv::Matx33d toPrevious = previous.t(), toNext = next.t();
        cv::Mat mask = stripMask(image.size(), focal, i > 0 ? &toPrevious : nullptr,
                                 i + 1 < count ? &toNext : nullptr);
        cv::Mat Rf;
        cameras[i].R.convertTo(Rf, CV_32F);
        cv::Mat w, wm;
        corners[i] = warper.warp(image, K, Rf, cv::INTER_LINEAR, cv::BORDER_REFLECT, w);
        warper.warp(mask, K, Rf, cv::INTER_NEAREST, cv::BORDER_CONSTANT, wm);
        warped[i] = w.getUMat(cv::ACCESS_READ).clone();
        warpedMasks[i] = wm.getUMat(cv::ACCESS_READ).clone();
        sizes[i] = w.size();
    }
    stamp("warp");
    for (size_t i = 1; i < count; ++i) {
        if (isCancelled()) return {};
        if (pairs[i].fromImages)
            alignOverlap(warped[i-1], warped[i], warpedMasks[i-1], warpedMasks[i], corners[i-1], corners[i]);
    }
    stamp("parallax");
    BoundedGainCompensator gains;
    // Gains are estimated on quarter-size warps (as stitching_detailed does at seam scale) and
    // applied at full size; full-size estimation cost ~10 s for four frames.
    std::vector<std::pair<cv::UMat, uchar>> gainMasks;
    std::vector<cv::UMat> gainImages(count);
    std::vector<cv::Point> gainCorners(count);
    for (size_t i = 0; i < count; ++i) {
        cv::UMat small, smallMask;
        cv::resize(warped[i], small, cv::Size(), 0.25, 0.25, cv::INTER_AREA);
        cv::resize(warpedMasks[i], smallMask, small.size(), 0, 0, cv::INTER_NEAREST);
        gainImages[i] = small;
        gainMasks.emplace_back(smallMask, 255);
        gainCorners[i] = cv::Point(corners[i].x / 4, corners[i].y / 4);
    }
    gains.feed(gainCorners, gainImages, gainMasks);
    std::vector<cv::UMat> seamImages(count), seamMasks(count);
    for (size_t i = 0; i < count; ++i) {
        gains.apply(static_cast<int>(i), corners[i], warped[i], warpedMasks[i]);
        warped[i].convertTo(seamImages[i], CV_32F);
        seamMasks[i] = warpedMasks[i].clone();
    }
    stamp("gain");
    // Follow low-disagreement areas instead of cutting through text and hard edges.
    cv::detail::DpSeamFinder seams(cv::detail::DpSeamFinder::COLOR_GRAD);
    seams.find(seamImages, corners, seamMasks);
    stamp("seam");
    cv::detail::MultiBandBlender blender(false, 5);
    blender.prepare(cv::detail::resultRoi(corners, sizes));
    for (size_t i = 0; i < count; ++i) {
        cv::Mat s;
        warped[i].convertTo(s, CV_16S);
        cv::Mat seamMask;
        seamMasks[i].copyTo(seamMask);
        cv::Mat dilated;
        cv::dilate(seamMask, dilated, cv::Mat());  // standard stitching_detailed treatment
        cv::Mat full;
        warpedMasks[i].copyTo(full);
        blender.feed(s, dilated & full, corners[i]);
    }
    cv::Mat result, resultMask;
    blender.blend(result, resultMask);
    result.convertTo(result, CV_8U);
    stamp("blend");
    validityOut = resultMask;
    char text[96];
    std::snprintf(text, sizeof(text), "rotation stitch %d/%zu image pairs, centre strips; ",
                  imagePairs, count - 1);
    note += text;
    geometry.method = imagePairs == static_cast<int>(count - 1) ? 0 : 1;
    cylinderFocal = focal;
    return result;
}

// On a level cylinder, straight scene lines project to y = a cos(x/f) + b sin(x/f)
// relative to the horizon. Correct only long edges consistent with that curvature;
// a global rectilinear projection would stretch the ends of a wide sweep.
void straightenCylinder(cv::Mat& image, double focal, std::string& note) {
    if (image.cols >= 32767 || image.rows >= 32767) return;
    const double scale = std::min(1., 900. / image.rows);
    const double f = focal * scale;
    if (f < 100) return;
    cv::Mat gray, edges;
    cv::resize(image, gray, {}, scale, scale, cv::INTER_AREA);
    cv::cvtColor(gray, gray, cv::COLOR_BGR2GRAY);
    cv::GaussianBlur(gray, gray, {5,5}, 1.2);
    cv::Sobel(gray, edges, CV_16S, 0, 1);
    struct Arc { int left; double slope; std::vector<int> heights; };
    std::vector<Arc> arcs;
    // Follow vertical gradient peaks rather than connected contours: at a stitch
    // boundary the same long edge can jump several pixels. Allow isolated gaps,
    // but require consistent contrast polarity and a good fit over the whole run.
    cv::Mat used = cv::Mat::zeros(gray.size(), CV_8U);
    for (int x = 0; x < gray.cols; ++x) for (int y = 2; y < gray.rows-2; ++y) {
        const int sign = edges.at<short>(y,x) > 0 ? 1 : -1;
        auto peak = [&](int col, int row) {
            if (row < 1 || row >= gray.rows-1 || used.at<uchar>(row,col)) return false;
            int g = sign * edges.at<short>(row,col);
            return g >= 95 && g > sign * edges.at<short>(row-1,col)
                    && g >= sign * edges.at<short>(row+1,col);
        };
        if (!peak(x,y)) continue;
        std::vector<int> heights;
        int row = y, lastJump = -100;
        for (int col = x; col < gray.cols; ++col) {
            int limit = col - lastJump > 80 ? 7 : 1;
            int dy = 0;
            while (dy <= limit && !peak(col,row+dy) && !peak(col,row-dy)) ++dy;
            if (dy > limit) {
                // A blended seam can erase the gradient for several columns.
                if (heights.size() < 24 || limit == 1) break;
                int gap = 1;
                for (; gap <= 10 && col + gap < gray.cols; ++gap) {
                    dy = 0;
                    while (dy <= limit && !peak(col+gap,row+dy) && !peak(col+gap,row-dy)) ++dy;
                    if (dy <= limit) break;
                }
                if (dy > limit) break;
                heights.insert(heights.end(), gap, row);
                col += gap;
                lastJump = col;
            }
            if (dy > 1) lastJump = col;
            row += peak(col,row+dy) ? dy : -dy;
            heights.push_back(row);
            used.at<uchar>(row,col) = 1;
        }
        int n = static_cast<int>(heights.size());
        if (n < gray.rows / 4 || n > f * 1.7) continue;
        double slope = (heights.back() - y) / double(n-1);
        if (std::abs(slope) > .4) continue;
        double expected = (gray.rows * .5 - heights[n/2]) * (1 - std::cos(n / (2*f)));
        if (std::abs(expected) < 2 || std::abs(expected) > .065 * gray.rows) continue;
        double error = 0, bow = 0;
        for (int k = 0; k < n; ++k) {
            double t = 2. * k / (n-1) - 1;
            double residual = y + slope * k - heights[k];
            error += std::abs(residual - expected * (1 - t*t));
            bow += residual;
        }
        if (error / n < 2 + .45 * std::abs(expected) && bow / n / expected > .16)
            arcs.push_back({x, slope, std::move(heights)});
    }
    if (arcs.empty()) return;
    note += "straightened " + std::to_string(arcs.size()) + " arcs; ";
    // Interpolate offsets on a coarse mesh. Keep the slope of each edge, pin the
    // canvas boundaries, and taper corrections in regions with no line evidence.
    cv::Mat grid(gray.rows / 8 + 1, gray.cols / 8 + 1, CV_32F);
    for (int j = 0; j < grid.rows; ++j) for (int i = 0; i < grid.cols; ++i) {
        double x = (i + .5) * gray.cols / grid.cols, y = (j + .5) * gray.rows / grid.rows;
        double sum = 0, weight = .015;
        for (const auto& a : arcs) {
            int k = static_cast<int>(x) - a.left;
            int length = static_cast<int>(a.heights.size());
            if (k < 0 || k >= length) continue;
            double line = a.heights.front() + a.slope * k;
            double dy = (y - line) / (.15 * gray.rows);
            double w = std::exp(-dy * dy) * std::pow(double(length) / gray.rows, 3);
            int radius = std::min({k, length-1-k, 8});
            double height = 0;
            for (int r = -radius; r <= radius; ++r) height += a.heights[k+r];
            sum += w * (height / (2*radius+1) - line);
            weight += w;
        }
        double fade = std::min(1., std::min(y, gray.rows-y) / (.16 * gray.rows));
        grid.at<float>(j,i) = static_cast<float>(fade * sum / (weight * scale));
    }
    // Remap in strips to limit scratch space on long sweeps.
    cv::GaussianBlur(grid, grid, {}, 1.5, 1.0);
    cv::Mat result(image.size(), image.type());
    for (int x = 0; x < image.cols; x += 256) {
        cv::Rect strip(x, 0, std::min(256, image.cols - x), image.rows);
        cv::Mat mx(strip.size(), CV_32F), my(strip.size(), CV_32F);
        for (int y = 0; y < strip.height; ++y) for (int u = 0; u < strip.width; ++u) {
            mx.at<float>(y,u) = (x+u+.5) * grid.cols / image.cols - .5;
            my.at<float>(y,u) = (y+.5) * grid.rows / image.rows - .5;
        }
        cv::Mat offset;
        cv::remap(grid, offset, mx, my, cv::INTER_LINEAR, cv::BORDER_REPLICATE);
        for (int y = 0; y < strip.height; ++y) for (int u = 0; u < strip.width; ++u) {
            mx.at<float>(y,u) = x+u;
            my.at<float>(y,u) = y + offset.at<float>(y,u);
        }
        cv::remap(image, result(strip), mx, my, cv::INTER_LINEAR, cv::BORDER_REPLICATE);
    }
    image = result;
}

}  // namespace

// Returns an empty string on success, otherwise the failure reason.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note,
                           PanoramaGeometry& geometry, int sweepAxis,
                           const std::vector<double>& pitchDegrees,
                           const std::vector<double>& rollDegrees) {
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
        double cylinderFocal = 0;
        bool gyroUsed = false;
        progress(30);
        double spanLow = 1e9, spanHigh = -1e9;
        for (double yaw : yawDegrees) { spanLow = std::min(spanLow, yaw); spanHigh = std::max(spanHigh, yaw); }
        const double span = spanHigh - spanLow;
        const bool cylindrical = yawDegrees.size() == images.size() && !yawDegrees.empty()
                && span + fieldOfViewDegrees <= kCylindricalMaxSpanDegrees;
        // Expected sweep width from the gyro. A feature result far from it is a mis-registration
        // (repeated texture, sky), so the gyro-seeded stitch is used instead.
        const double expectedSpanDegrees = span + fieldOfViewDegrees;
        const bool haveGyro = yawDegrees.size() == images.size() && span > 1.0;
        const char* forced = std::getenv("PANORAMA_FORCE_METHOD");  // host harness only
        const std::string force = forced == nullptr ? "" : forced;
        // Primary: image-measured pair rotations seeded by the gyro, centre strips, levelled.
        if (yawDegrees.size() == images.size() && sweepAxis == 0
                && (force.empty() || force == "rotation")) {
            try {
                std::string rotationNote;
                panorama = rotationStitch(images, yawDegrees, pitchDegrees, rollDegrees,
                                          fieldOfViewDegrees, validity, rotationNote, geometry, isCancelled, cylinderFocal);
                if (!panorama.empty()) {
                    note += rotationNote;
                    gyroUsed = true;  // already a cylinder; crop below, no GPano
                } else reasons += rotationNote + "rotation stitch empty; ";
            } catch (const cv::Exception& error) {
                panorama.release();
                reasons += std::string("rotation stitch threw: ") + error.err + "; ";
            }
        }
        // Feature registration (bundle adjusted, graph-cut seams, multiband blend) gives the
        // clean result. Every OpenCV failure is caught: the gyro paths below always follow.
        const size_t attemptCount = sizeof(kFeatureAttempts) / sizeof(kFeatureAttempts[0]);
        // Tolerant retries stop once the sweep has cost this long; the gyro paths are fast.
        constexpr double kFeatureBudgetSeconds = 20.0;
        const int64 featureStart = cv::getTickCount();
        for (size_t attempt = 0; attempt < attemptCount && panorama.empty()
                && (force.empty() || force == "features"); ++attempt) {
            const FeatureAttempt& spec = kFeatureAttempts[attempt];
            const std::string label = std::string("feature ") + spec.name;
            const double spent = (cv::getTickCount() - featureStart) / cv::getTickFrequency();
            if (attempt > 0 && spent > kFeatureBudgetSeconds) {
                reasons += label + " skipped (" + std::to_string(static_cast<int>(spent)) + "s spent); ";
                break;
            }
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            progress(30 + static_cast<int>(10 * attempt));
            try {
                auto stitcher = makeStitcher(spec, cylindrical);
                cv::Stitcher::Status status = stitcher->estimateTransform(images);
                if (status != cv::Stitcher::OK) {
                    reasons += label + " failed (" + std::to_string(static_cast<int>(status)) + "); ";
                    continue;
                }
                if (stitcher->component().size() < images.size()) {
                    reasons += label + " registered only " + std::to_string(stitcher->component().size())
                            + " of " + std::to_string(images.size()) + " frames; ";
                    continue;
                }
                if (isCancelled()) return std::string("Panorama stitching cancelled");
                progress(65);
                cv::Mat result;
                cv::Mat resultMask;
                std::vector<cv::detail::CameraParams> cameras = stitcher->cameras();
                if (haveGyro && cameras.size() == images.size()) {
                    // Turn between neighbouring optical axes vs the gyro, before an expensive
                    // compose of a wrong registration.
                    double turned = 0;
                    for (size_t i = 1; i < cameras.size(); ++i) {
                        cv::Mat a, b;
                        cameras[i - 1].R.convertTo(a, CV_64F);
                        cameras[i].R.convertTo(b, CV_64F);
                        const cv::Vec3d za(a.at<double>(0, 2), a.at<double>(1, 2), a.at<double>(2, 2));
                        const cv::Vec3d zb(b.at<double>(0, 2), b.at<double>(1, 2), b.at<double>(2, 2));
                        turned += std::acos(std::max(-1.0, std::min(1.0, za.dot(zb)))) * 180.0 / kPi;
                    }
                    if (turned > span * 1.6 + 3.0 || turned < span * 0.6 - 3.0) {
                        reasons += label + " turn " + std::to_string(static_cast<int>(turned))
                                + "deg disagrees with gyro " + std::to_string(static_cast<int>(span)) + "deg; ";
                        continue;
                    }
                }
                const double workScale = stitcher->workScale();
                std::string levelNote;
                if (cylindrical && cameras.size() == images.size() && workScale > 0
                        && ((sweepAxis == 0 && levelWithGravity(cameras, pitchDegrees, rollDegrees, levelNote))
                            || levelPanAxis(cameras, levelNote))) {
                    for (auto& camera : cameras) {
                        camera.focal /= workScale;
                        camera.ppx /= workScale;
                        camera.ppy /= workScale;
                    }
                    result = composeCameras(images, cameras, true, resultMask);
                    if (!result.empty()) note += levelNote;
                }
                if (result.empty()) {
                    status = stitcher->composePanorama(result);
                    if (status != cv::Stitcher::OK) {
                        reasons += label + " compose failed (" + std::to_string(static_cast<int>(status)) + "); ";
                        continue;
                    }
                    resultMask = stitcher->resultMask().getMat(cv::ACCESS_READ).clone();
                }
                if (result.cols < images[0].cols / 2 || result.rows < images[0].rows / 2) {
                    reasons += label + " degenerate " + std::to_string(result.cols) + "x"
                            + std::to_string(result.rows) + "; ";
                    continue;
                }
                const double measured = static_cast<double>(result.cols) / images[0].cols;
                const double predicted = expectedSpanDegrees / fieldOfViewDegrees;
                if (haveGyro && (measured > predicted * 1.8 || measured < predicted * 0.55)) {
                    reasons += label + " disagrees with gyro (" + std::to_string(result.cols)
                            + "px for " + std::to_string(static_cast<int>(expectedSpanDegrees)) + "deg); ";
                    continue;
                }
                panorama = result;
                note += label + " (" + (cylindrical ? "cylindrical" : "spherical")
                        + ", graph-cut seams, multiband); ";
                validity = resultMask;
                placed = !cylindrical
                        && sphericalCanvas(stitcher, images[0].size(), panorama.size(), geometry);
                geometry.method = 0;
            } catch (const cv::Exception& error) {
                panorama.release();
                reasons += label + " threw: " + error.err + "; ";
            }
        }
        const bool gyroFrames = yawDegrees.size() == images.size();
        double gyroFov = fieldOfViewDegrees;
        if (panorama.empty() && gyroFrames) {
            try {
                gyroFov = refineFieldOfView(images, yawDegrees, fieldOfViewDegrees, reasons);
            } catch (const cv::Exception&) {
                gyroFov = fieldOfViewDegrees;
            }
        }
        // Gyro cameras with the refined field of view keep the scene's geometry; the registered
        // seam can shear a close desk into a mosaic, so it comes after.
        if (panorama.empty() && gyroFrames && (force.empty() || force == "gyro")) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            progress(70);
            try {
                std::string tiltNote;
                const bool level = sweepAxis == 0;
                panorama = gyroComposeStitch(images, yawDegrees,
                        level ? pitchDegrees : std::vector<double>(),
                        level ? rollDegrees : std::vector<double>(), gyroFov, validity, tiltNote);
                if (!panorama.empty()) {
                    note = reasons + tiltNote + "gyro cameras (cylindrical, multiband); ";
                    geometry.method = 1;
                    gyroUsed = true;
                } else reasons += "gyro compose failed; ";
            } catch (const cv::Exception& error) {
                panorama.release();
                reasons += std::string("gyro compose threw: ") + error.err + "; ";
            }
        }
        if (panorama.empty() && gyroFrames && (force.empty() || force == "seam")) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            progress(75);
            std::string gyroNote;
            panorama = gyroCylinderStitch(images, yawDegrees, gyroFov, validity, gyroNote);
            if (!panorama.empty()) {
                note = reasons + gyroNote;
                geometry.method = 2;
                gyroUsed = true;
            } else {
                reasons += gyroNote.empty() ? "registered seam empty; " : gyroNote + "; ";
            }
        }
        if (panorama.empty() && gyroFrames) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            progress(80);
            try {
                panorama = sensorStitch(images, yawDegrees, gyroFov, validity, false);
                if (!panorama.empty()) {
                    note = reasons + "sensor-guided stitch; ";
                    geometry.method = 3;
                    gyroUsed = true;
                }
            } catch (const std::exception& error) {
                panorama.release();
                reasons += std::string("sensor stitch threw: ") + error.what() + "; ";
            }
        }
        if (panorama.empty())
            return std::string("Panorama failed: ") + reasons;
        if (gyroUsed) {
            note += "no gpano; ";
            geometry.reprojected = false;
            geometry.gpanoValid = false;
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
        if (sweepAxis == 0 && cylinderFocal > 0 && !isCancelled())
            straightenCylinder(panorama, cylinderFocal, note);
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
