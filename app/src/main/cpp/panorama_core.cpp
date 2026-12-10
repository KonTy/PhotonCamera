#include "panorama_core.h"

#include <opencv2/core.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/stitching.hpp>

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
    if (rect.width < content.width * 0.8 || rect.height < content.height * 0.5) {
        note += "auto-crop skipped (would keep " + std::to_string(rect.width) + "x"
                + std::to_string(rect.height) + " of " + std::to_string(content.width) + "x"
                + std::to_string(content.height) + "); ";
        return panorama(content).clone();
    }
    geometry.cropped = rect.width != content.width || rect.height != content.height;
    return panorama(rect).clone();
}

cv::Ptr<cv::Stitcher> makeStitcher(double confidence, int features, bool allPairs) {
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
    stitcher->setWarper(cv::makePtr<cv::SphericalWarper>());
    stitcher->setExposureCompensator(cv::makePtr<BoundedGainCompensator>());
    stitcher->setSeamFinder(cv::makePtr<cv::detail::GraphCutSeamFinder>(
            cv::detail::GraphCutSeamFinder::COST_COLOR_GRAD));
    stitcher->setBlender(cv::makePtr<cv::detail::MultiBandBlender>());
    return stitcher;
}

// Last resort when feature matching fails (blank walls, night, motion blur): place the
// frames on a cylinder using the recorded yaw, refine each seam by phase correlation and
// feather-blend. Always produces an image for 2 or more frames.
cv::Mat sensorStitch(const std::vector<cv::Mat>& originals, const std::vector<double>& yawDegrees,
                     double fieldOfViewDegrees, cv::Mat& validityOut) {
    const size_t count = originals.size();
    const double scale = std::min(1.0, 2000.0 / originals[0].cols);
    const int w = static_cast<int>(originals[0].cols * scale);
    const int h = static_cast<int>(originals[0].rows * scale);
    const double focal = (w / 2.0) / std::tan(fieldOfViewDegrees * kPi / 360.0);
    cv::Mat mapX(h, w, CV_32F), mapY(h, w, CV_32F);
    const double limit = std::atan((w / 2.0) / focal);
    for (int y = 0; y < h; ++y) {
        for (int x = 0; x < w; ++x) {
            const double theta = (x - w / 2.0) / focal;
            const double height = (y - h / 2.0) / focal;
            mapX.at<float>(y, x) = static_cast<float>(focal * std::tan(theta) + w / 2.0);
            mapY.at<float>(y, x) = static_cast<float>(focal * height / std::cos(theta) + h / 2.0);
        }
    }
    // Remap coverage: only samples that really come from inside the source frame are valid.
    cv::Mat coverage;
    cv::remap(cv::Mat(h, w, CV_8U, cv::Scalar(255)), coverage, mapX, mapY, cv::INTER_NEAREST,
              cv::BORDER_CONSTANT, cv::Scalar(0));
    cv::erode(coverage, coverage, cv::Mat::ones(5, 5, CV_8U));
    std::vector<cv::Mat> warped(count), gray(count);
    for (size_t i = 0; i < count; ++i) {
        cv::Mat small;
        cv::resize(originals[i], small, cv::Size(w, h), 0, 0, cv::INTER_AREA);
        cv::remap(small, warped[i], mapX, mapY, cv::INTER_LINEAR, cv::BORDER_CONSTANT);
        cv::cvtColor(warped[i], gray[i], cv::COLOR_BGR2GRAY);
        gray[i].convertTo(gray[i], CV_32F);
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
            window.setTo(0, coverage(a) == 0);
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
                    ? std::min(1.0f, wx * 4) * std::min(1.0f, wy * 4) : 0.0f;
        }
    }
    for (size_t i = 0; i < count; ++i) {
        cv::Rect roi(origin[i] - minimum, cv::Size(w, h));
        cv::Mat f;
        warped[i].convertTo(f, CV_32FC3);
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

}  // namespace

// Returns an empty string on success, otherwise the failure reason.
std::string panoramaStitch(const std::vector<std::string>& sources, const std::vector<double>& yawDegrees,
                           double fieldOfViewDegrees, const std::string& output,
                           const std::function<void(int)>& progress,
                           const std::function<bool()>& isCancelled,
                           int& width, int& height, std::string& note,
                           PanoramaGeometry& geometry) {
    if (!std::isfinite(fieldOfViewDegrees) || fieldOfViewDegrees < 20.0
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
        struct Attempt { double confidence; int features; bool allPairs; };
        const Attempt attempts[] = {{0.8, 5000, false}, {0.3, 8000, true}};
        progress(30);
        for (size_t attempt = 0; attempt < 2 && panorama.empty(); ++attempt) {
            auto stitcher = makeStitcher(attempts[attempt].confidence,
                    attempts[attempt].features, attempts[attempt].allPairs);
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
                } else validity = stitcher->resultMask().getMat(cv::ACCESS_READ).clone();
            }
            if (panorama.empty() && !partial)
                reasons += "feature stitch " + std::to_string(attempt + 1) + " failed ("
                        + std::to_string(static_cast<int>(status)) + "); ";
        }
        if (panorama.empty()) {
            if (isCancelled()) return std::string("Panorama stitching cancelled");
            if (yawDegrees.size() != images.size())
                return std::string("Panorama registration failed: ") + reasons;
            progress(70);
            panorama = sensorStitch(images, yawDegrees, fieldOfViewDegrees, validity);
            if (panorama.empty())
                return std::string("Panorama failed: ") + reasons + "sensor stitch empty";
            note = reasons + "sensor-guided stitch used";
            geometry.reprojected = false;
            panorama = autoCrop(panorama, validity, geometry, note);
        } else {
            geometry.reprojected = true;
            panorama = autoCrop(panorama, validity, geometry, note);
        }
        geometry.framesUsed = static_cast<int>(images.size());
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
