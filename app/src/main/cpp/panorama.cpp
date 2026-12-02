#include <jni.h>

#include <opencv2/core.hpp>
#include <opencv2/features2d.hpp>
#include <opencv2/imgcodecs.hpp>
#include <opencv2/stitching.hpp>

#include <algorithm>
#include <string>
#include <vector>

namespace {

using ProgressArray = jintArray;

jstring javaString(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}

std::string jstringValue(JNIEnv* env, jstring value) {
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars == nullptr ? std::string() : std::string(chars);
    if (chars != nullptr) env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool cancelled(JNIEnv* env, jintArray cancel) {
    if (cancel == nullptr) return false;
    jint value = 0;
    env->GetIntArrayRegion(cancel, 0, 1, &value);
    return value != 0;
}

void reportProgress(JNIEnv* env, jintArray progress, jint value) {
    if (progress != nullptr) env->SetIntArrayRegion(progress, 0, 1, &value);
}

jstring fail(JNIEnv* env, const std::string& detail) {
    return javaString(env, detail);
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_particlesdevs_photoncamera_processing_PanoramaNative_stitch(
        JNIEnv* env, jclass,
        jobjectArray sourcePaths, jlongArray timestampsNs,
        jdoubleArray yawDegrees, jdoubleArray pitchDegrees, jdoubleArray rollDegrees,
        jdouble fieldOfViewDegrees, jstring outputPath,
        jintArray progress, jintArray cancel, jintArray dimensions) {
    const jsize frameCount = env->GetArrayLength(sourcePaths);
    if (frameCount < 2 || frameCount > 16)
        return fail(env, "Panorama frame count is outside 2-16");
    if (frameCount != env->GetArrayLength(timestampsNs)
            || frameCount != env->GetArrayLength(yawDegrees)
            || frameCount != env->GetArrayLength(pitchDegrees)
            || frameCount != env->GetArrayLength(rollDegrees))
        return fail(env, "Panorama frame metadata is incomplete");
    if (!std::isfinite(fieldOfViewDegrees) || fieldOfViewDegrees < 20.0
            || fieldOfViewDegrees > 120.0)
        return fail(env, "Panorama field of view is invalid");

    reportProgress(env, progress, 1);
    std::vector<cv::Mat> images;
    images.reserve(static_cast<size_t>(frameCount));
    size_t inputBytes = 0;
    constexpr size_t kMaximumInputBytes =
            static_cast<size_t>(768) * 1024 * 1024;
    std::vector<jlong> timestamps(static_cast<size_t>(frameCount));
    std::vector<jdouble> yaw(static_cast<size_t>(frameCount));
    env->GetLongArrayRegion(timestampsNs, 0, frameCount, timestamps.data());
    env->GetDoubleArrayRegion(yawDegrees, 0, frameCount, yaw.data());
    try {
        for (jsize index = 0; index < frameCount; ++index) {
            if (cancelled(env, cancel)) return fail(env, "Panorama stitching cancelled");
            const auto path = static_cast<jstring>(
                    env->GetObjectArrayElement(sourcePaths, index));
            const std::string source = jstringValue(env, path);
            env->DeleteLocalRef(path);
            if (source.empty())
                return fail(env, "Panorama source path is missing");
            cv::Mat image = cv::imread(source, cv::IMREAD_COLOR);
            if (image.empty())
                return fail(env, "Panorama JPEG could not be decoded");
            const size_t frameBytes = image.total() * image.elemSize();
            if (frameBytes > kMaximumInputBytes - inputBytes)
                return fail(env, "Panorama source memory budget exceeded");
            inputBytes += frameBytes;
            images.emplace_back(std::move(image));
            reportProgress(env, progress,
                    static_cast<jint>(5 + (20 * (index + 1)) / frameCount));
        }

        if (cancelled(env, cancel)) return fail(env, "Panorama stitching cancelled");
        cv::setNumThreads(std::min(4, std::max(1, cv::getNumberOfCPUs())));
        auto stitcher = cv::Stitcher::create(cv::Stitcher::PANORAMA);
        if (stitcher == nullptr)
            return fail(env, "Panorama stitcher could not be created");
        stitcher->setRegistrationResol(0.6);
        stitcher->setSeamEstimationResol(0.1);
        stitcher->setCompositingResol(cv::Stitcher::ORIG_RESOL);
        stitcher->setPanoConfidenceThresh(0.8);
        stitcher->setWaveCorrection(true);
        stitcher->setFeaturesFinder(cv::SIFT::create(5000));
        stitcher->setFeaturesMatcher(
                cv::makePtr<cv::detail::BestOf2NearestRangeMatcher>(2, false, 0.3f, 6, 6));
        stitcher->setBundleAdjuster(cv::makePtr<cv::detail::BundleAdjusterRay>());
        stitcher->setWarper(cv::makePtr<cv::SphericalWarper>());
        stitcher->setExposureCompensator(
                cv::makePtr<cv::detail::BlocksGainCompensator>(16, 16));
        stitcher->setSeamFinder(cv::makePtr<cv::detail::GraphCutSeamFinder>(
                cv::detail::GraphCutSeamFinder::COST_COLOR_GRAD));
        stitcher->setBlender(cv::makePtr<cv::detail::MultiBandBlender>());

        reportProgress(env, progress, 30);
        cv::Stitcher::Status registration = stitcher->estimateTransform(images);
        if (registration != cv::Stitcher::OK)
            return fail(env, "Panorama registration failed (" +
                    std::to_string(static_cast<int>(registration)) + ")");
        if (cancelled(env, cancel)) return fail(env, "Panorama stitching cancelled");
        reportProgress(env, progress, 65);

        cv::Mat panorama;
        cv::Stitcher::Status composition = stitcher->composePanorama(panorama);
        if (composition != cv::Stitcher::OK || panorama.empty())
            return fail(env, "Panorama composition failed (" +
                    std::to_string(static_cast<int>(composition)) + ")");
        if (cancelled(env, cancel)) return fail(env, "Panorama stitching cancelled");
        reportProgress(env, progress, 90);

        std::string output = jstringValue(env, outputPath);
        if (output.empty())
            return fail(env, "Panorama output path is missing");
        std::vector<int> parameters{
                cv::IMWRITE_JPEG_QUALITY, 94,
                cv::IMWRITE_JPEG_OPTIMIZE, 1
        };
        if (!cv::imwrite(output, panorama, parameters))
            return fail(env, "Panorama JPEG could not be written");
        jint outputSize[] = {panorama.cols, panorama.rows};
        env->SetIntArrayRegion(dimensions, 0, 2, outputSize);
        reportProgress(env, progress, 100);
        return nullptr;
    } catch (const cv::Exception& error) {
        return fail(env, std::string("OpenCV: ") + error.what());
    } catch (const std::exception& error) {
        return fail(env, error.what());
    } catch (...) {
        return fail(env, "Unknown native panorama failure");
    }
}
