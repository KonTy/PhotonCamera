#include <cassert>
#include <fstream>
#include <iostream>
#include <utility>
#include "../../app/src/main/cpp/allocator.cpp"
#undef LOGD
#include "../../app/src/main/cpp/dngCreator.cpp"
#include "../../app/src/main/cpp/rawF16.h"

int main(int argc, char** argv) {
    assert(argc == 2);
    JavaVM* vm = nullptr;
    JNIEnv* env = nullptr;
    JavaVMInitArgs args{};
    args.version = JNI_VERSION_1_8;
    assert(JNI_CreateJavaVM(&vm, reinterpret_cast<void**>(&env), &args) == JNI_OK);
    constexpr int width = 64, height = 48, stride = (width + 8) * 2;
    std::vector<uint16_t> sensor((width + 8) * height, 65535);
    for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
        sensor[y*(width+8)+x] = static_cast<uint16_t>(100 + x + 5*y);
    }
    jobject input = env->NewDirectByteBuffer(sensor.data(), sensor.size()*2);
    const long before = memoryCount;
    for (int cfa = 0; cfa < 4; cfa++) for (int origin : {0, 4}) {
        const int cw = origin == 0 ? 64 : 48, ch = 36;
        jobject buffer = Java_com_particlesdevs_photoncamera_util_Allocator_allocateAndCopyCrop(
                env, nullptr, cw*2, ch, input, stride, origin*stride + origin*2);
        assert(buffer != nullptr && env->GetDirectBufferCapacity(buffer) == cw*ch*2);
        auto* raw = static_cast<uint16_t*>(env->GetDirectBufferAddress(buffer));
        for (int y = 0; y < ch; y++) for (int x = 0; x < cw; x++) {
            assert(raw[y*cw+x] == sensor[(y+origin)*(width+8)+x+origin]);
        }
        float black[4] = {32, 33, 34, 35};
        auto* half = RawF16::normalize(raw, cw, ch, 1023, black);
        assert(half != nullptr);
        auto* encoded = RawF16::encodeU16(half, cw, ch, 1023, black);
        assert(encoded != nullptr);
        for (int i = 0; i < cw*ch; i++) assert(std::abs(int(raw[i])-int(encoded[i])) <= 1);
        DngCreator dng;
        dng.setCFAPattern(cfa);
        dng.setWhiteLevel(1023);
        unsigned short blackTag[4] = {32, 33, 34, 35};
        dng.setBlackLevel(blackTag);
        dng.setCompression(false);
        dng.setOrientation(0);
        constexpr int mw = 5, mh = 4;
        float map[mw*mh*4];
        for (int y = 0; y < mh; y++) for (int x = 0; x < mw; x++) for (int c = 0; c < 4; c++) {
            map[(y*mw+x)*4+c] = 1.f + .01f*x + .02f*y + .05f*c;
        }
        assert(dng.setGainMap(map, 0, 0, cw, ch, mw, mh, float(origin)/width, float(origin)/height,
                       float(cw)/width, float(ch)/height, true));
        assert(!dng.setGainMap(map, 0, 0, cw, ch, mw, mh, 0, 0, 0, 1, true));
        assert(!dng.setGainMap(map, 0, 0, cw, ch, mw, mh, NAN, 0, 1, 1, true));
        map[0] = NAN;
        assert(!dng.setGainMap(map, 0, 0, cw, ch, mw, mh, 0, 0, 1, 1, true));
        map[0] = 1;
        size_t bytes = 0;
        void* output = dng.createDng(encoded, cw, ch, bytes);
        assert(output != nullptr && bytes > cw*ch*2);
        std::ofstream file(std::string(argv[1]) + "/cfa" + std::to_string(cfa)
                           + "-origin" + std::to_string(origin) + ".dng", std::ios::binary);
        file.write(static_cast<const char*>(output), static_cast<std::streamsize>(bytes));
        assert(file.good());
        free(output);
        free(encoded);
        free(half);
        Java_com_particlesdevs_photoncamera_util_Allocator_free(env, nullptr, buffer);
        env->DeleteLocalRef(buffer);
    }
    struct GainCrop {
        const char* name;
        int left, top, width, height;
        bool cropped;
    };
    const GainCrop gainCrops[] = {
            {"legacy", 0, 0, 64, 48, false},
            {"identity", 0, 0, 64, 48, true},
            {"fullwidth", 0, 0, 64, 36, true},
            {"offset", 4, 4, 48, 36, true},
            {"inset", 8, 12, 32, 24, true},
    };
    for (int cfa = 0; cfa < 4; cfa++) for (auto dimensions :
            {std::pair<int, int>{2, 2}, {5, 4}, {1, 4}, {5, 1}, {1, 1}}) {
        int mw = dimensions.first, mh = dimensions.second;
        std::vector<float> map(mw * mh * 4);
        for (int y = 0; y < mh; y++) for (int x = 0; x < mw; x++) for (int c = 0; c < 4; c++) {
            map[(y*mw+x)*4+c] = 1.f + x + .125f*y + .0625f*x*y
                    + .03125f*x*(x-1) + .015625f*y*(y-1) + .25f*c;
        }
        jfloatArray javaMap = env->NewFloatArray(static_cast<jsize>(map.size()));
        assert(javaMap != nullptr);
        env->SetFloatArrayRegion(javaMap, 0, static_cast<jsize>(map.size()), map.data());
        for (const GainCrop& crop : gainCrops) {
            jobject buffer = Java_com_particlesdevs_photoncamera_util_Allocator_allocateAndCopyCrop(
                    env, nullptr, crop.width*2, crop.height, input, stride,
                    crop.top*stride + crop.left*2);
            assert(buffer != nullptr);
            DngCreator dng;
            dng.setCFAPattern(cfa);
            dng.setWhiteLevel(1023);
            dng.setCompression(false);
            Java_com_particlesdevs_photoncamera_processing_DngCreator_setGainMap(
                    env, nullptr, reinterpret_cast<jlong>(&dng), javaMap,
                    0, 0, crop.width, crop.height, mw, mh,
                    float(crop.left)/width, float(crop.top)/height,
                    float(crop.width)/width, float(crop.height)/height, crop.cropped);
            assert(!env->ExceptionCheck());
            size_t bytes = 0;
            void* output = dng.createDng(static_cast<uint16_t*>(env->GetDirectBufferAddress(buffer)),
                                        crop.width, crop.height, bytes);
            assert(output != nullptr && bytes > crop.width*crop.height*2);
            std::ofstream file(std::string(argv[1]) + "/gain-cfa" + std::to_string(cfa)
                    + "-" + std::to_string(mw) + "x" + std::to_string(mh)
                    + "-" + crop.name + ".dng", std::ios::binary);
            file.write(static_cast<const char*>(output), static_cast<std::streamsize>(bytes));
            assert(file.good());
            free(output);
            Java_com_particlesdevs_photoncamera_util_Allocator_free(env, nullptr, buffer);
            env->DeleteLocalRef(buffer);
        }
        env->DeleteLocalRef(javaMap);
    }
    assert(Java_com_particlesdevs_photoncamera_util_Allocator_allocateAndCopyCrop(
            env, nullptr, 100, 48, input, stride, stride*48-10) == nullptr);
    assert(Java_com_particlesdevs_photoncamera_util_Allocator_allocateAndCopyCrop(
            env, nullptr, 0, 1, input, stride, 0) == nullptr);
    assert(Java_com_particlesdevs_photoncamera_util_Allocator_allocateAndCopyCrop(
            env, nullptr, 100, 1, input, stride, -1) == nullptr);
    DngCreator invalidCreator;
    jfloatArray shortMap = env->NewFloatArray(4);
    for (int dimension : {2, INT32_MAX}) {
        Java_com_particlesdevs_photoncamera_processing_DngCreator_setGainMap(
                env, nullptr, reinterpret_cast<jlong>(&invalidCreator), shortMap,
                0, 0, 64, 48, dimension, dimension, 0, 0, 1, 1, true);
        assert(env->ExceptionCheck());
        env->ExceptionClear();
    }
    env->DeleteLocalRef(shortMap);
    assert(memoryCount == before);
    env->DeleteLocalRef(input);
    vm->DestroyJavaVM();
    std::cout << "Native crop, fp16 round-trip and DNG fixture generation passed\n";
}
