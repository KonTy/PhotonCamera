cmake_minimum_required(VERSION 3.6)

project(dngCreator)

set(CMAKE_CXX_STANDARD 14)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

add_link_options("-Wl,-z,max-page-size=16384")

set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS
        "${CMAKE_CURRENT_SOURCE_DIR}/../../../version.properties")
file(READ ${CMAKE_CURRENT_SOURCE_DIR}/../../../version.properties ver)
string(REGEX MATCH "VERSION_BUILD=([0-9]*)" _ ${ver})
set(VERSION_BUILD ${CMAKE_MATCH_1})
string(REGEX MATCH "VERSION_NAME=([0-9,.]*)" _ ${ver})
set(VERSION_NAME ${CMAKE_MATCH_1})

function(require_native_file path expected_sha256 display_name)
    if(NOT EXISTS "${path}")
        message(FATAL_ERROR
                "Missing native input ${display_name}. Restore the pinned source; configuration never downloads dependencies.")
    endif()
    file(SHA256 "${path}" actual_sha256)
    if(NOT "${actual_sha256}" STREQUAL "${expected_sha256}")
        message(FATAL_ERROR
                "Native input ${display_name} has SHA256 ${actual_sha256}; expected ${expected_sha256}.")
    endif()
endfunction()

function(require_native_header filename expected_sha256)
    require_native_file(
            "${CMAKE_CURRENT_SOURCE_DIR}/deps/${filename}"
            "${expected_sha256}"
            "header ${filename}")
endfunction()

# https://github.com/ParticlesDevs/tinydng/blob/d900fe53bf27fe84379e0f6b56ed105ff2c66b3c/tiny_dng_writer.h
require_native_header(tiny_dng_writer.h
        0c68ee68914b949eaf194a20d83505d4debee9272d991e68e538e25611f289cc)
# https://github.com/ParticlesDevs/technicallyflac/blob/68f95c983413de3ee245538e1c17b75e201d721b/technicallyflac.h
require_native_header(technicallyflac.h
        7877dfd21152cd383812a860e18feab667ac8543c55a6b80118b9c1a5f654449)
# https://github.com/libarchive/libarchive/blob/9a57df90fc8dfb8640c02a81effc36fb40e355d5/libarchive/archive.h
require_native_header(archive.h
        ea01da96b4c5e3a0e7b07e70c5b1ea8cb73bb14075056a008dbb92cba31209a5)
# https://github.com/libarchive/libarchive/blob/89928859324fe2dd2108a9426bbe482dda564595/libarchive/archive_entry.h
require_native_header(archive_entry.h
        a8d2e0f18bf9b2ebd9eace883616e481cd5c6ea4f437b23640f90a3331b4506f)

include_directories(${CMAKE_CURRENT_SOURCE_DIR}/deps)

set(SRC_DIR ${CMAKE_CURRENT_SOURCE_DIR})

find_program(PYTHON3_EXECUTABLE python3)

# ---------------------------------------------------------------------------
# ncnn (prebuilt static lib under ncnn/<ABI>/)
#
# Both ML networks (FlowNet + KernelNet) are compiled into ONE shared library
# (libncnnMl.so) that
# links ncnn statically. The FlowNet model requires three custom layers
# (FlownetUpsample / FlownetCorrLookup / FlownetCorrFused) compiled from source
# and registered at runtime via Net::register_custom_layer().
#
# arm64-v8a: ncnn built with Vulkan → GPU inference, glslang .a linked.
# armeabi-v7a: ncnn built without Vulkan → CPU-only, no glslang needed.
# ---------------------------------------------------------------------------
set(NCNN_ABI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/ncnn/${ANDROID_ABI}")
set(NCNN_INC_DIR "${NCNN_ABI_DIR}/include/ncnn")
set(NCNN_LIB_DIR "${NCNN_ABI_DIR}/lib")

if(ANDROID_ABI STREQUAL "arm64-v8a")
    require_native_file("${NCNN_LIB_DIR}/libncnn.a"
            dbd181a2616944ed59523ad67e457a1584aad4c6272a5e075175407c19f2a341
            "arm64 ncnn")
    require_native_file("${NCNN_LIB_DIR}/libglslang.a"
            d5cf7d8f46bde57358bd9aedd737136d60f0445ccd7a5380ac6bac71b811fa27
            "arm64 glslang")
    require_native_file("${NCNN_LIB_DIR}/libMachineIndependent.a"
            ff93753ce70c69ca7fc44ac1f72adc5c7ec19c30af04c73cc353d9445395518e
            "arm64 glslang MachineIndependent")
    require_native_file("${NCNN_LIB_DIR}/libGenericCodeGen.a"
            ff93753ce70c69ca7fc44ac1f72adc5c7ec19c30af04c73cc353d9445395518e
            "arm64 glslang GenericCodeGen")
    require_native_file("${NCNN_LIB_DIR}/libglslang-default-resource-limits.a"
            fe13e96e516a7f30a1c60d93664eef63da95d0e71801a467374db207bff3ab1f
            "arm64 glslang resource limits")
    require_native_file("${NCNN_LIB_DIR}/libOSDependent.a"
            6347c04e21950ef05bc240a0125a868774ab69053249f3059d474b4edbf97deb
            "arm64 glslang OSDependent")
    require_native_file("${NCNN_LIB_DIR}/libSPIRV.a"
            7aaa4e7f4ccb7ce2111d1bbd26706e24b4ded9e8f0c829d90bb827bffbabc356
            "arm64 glslang SPIRV")
elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
    require_native_file("${NCNN_LIB_DIR}/libncnn.a"
            437470f6f036275b62c1927785b72576c85f0f73eb705fab024de966eacf4230
            "armeabi-v7a ncnn")
endif()

if(EXISTS "${NCNN_LIB_DIR}/libncnn.a")
    # --- generate shader headers from .comp files (configure-time) ---
    set(SHADER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/vulkan/shader")
    set(GEN_SCRIPT "${CMAKE_CURRENT_SOURCE_DIR}/flownet/gen_shader_header.py")
    set(GEN_OUT_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
    file(MAKE_DIRECTORY "${GEN_OUT_DIR}")

    set(VULKAN_LAYER_SRCS "")
    set(VULKAN_LIBS "")
    set(NCNN_VULKAN OFF)

    if(EXISTS "${NCNN_LIB_DIR}/libSPIRV.a")
        set(NCNN_VULKAN ON)
        # Vulkan layer sources — only compiled when glslang is present
        set(VULKAN_LAYER_SRCS
            "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/vulkan/flownetupsample_vulkan.cpp"
            "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/vulkan/flownetcorrlookup_vulkan.cpp"
            "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/vulkan/flownetcorrfused_vulkan.cpp"
        )
        set(VULKAN_LIBS
            "${NCNN_LIB_DIR}/libglslang.a"
            "${NCNN_LIB_DIR}/libMachineIndependent.a"
            "${NCNN_LIB_DIR}/libGenericCodeGen.a"
            "${NCNN_LIB_DIR}/libglslang-default-resource-limits.a"
            "${NCNN_LIB_DIR}/libOSDependent.a"
            "${NCNN_LIB_DIR}/libSPIRV.a"
        )
        # Generate shader headers (only needed for Vulkan path)
        foreach(shader flownetcorrfused flownetcorrlookup flownetupsample)
            set(out "${GEN_OUT_DIR}/${shader}_comp.h")
            execute_process(
                COMMAND "${PYTHON3_EXECUTABLE}" "${GEN_SCRIPT}"
                        "${SHADER_DIR}/${shader}.comp" "${shader}_comp_data"
                OUTPUT_FILE "${out}"
                RESULT_VARIABLE gen_result
            )
            if(NOT gen_result EQUAL 0)
                message(WARNING "Failed to generate ${shader}_comp.h")
            endif()
        endforeach()
    endif()

    add_library(ncnnMl SHARED
        ${SRC_DIR}/ncnnMl.cpp
        ${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/flownetupsample.cpp
        ${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/flownetcorrlookup.cpp
        ${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/flownetcorrfused.cpp
        ${VULKAN_LAYER_SRCS}
    )

    target_include_directories(ncnnMl PRIVATE
        "${NCNN_INC_DIR}"
        "${GEN_OUT_DIR}"
        "${CMAKE_CURRENT_SOURCE_DIR}/flownet"
        "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer"
        "${CMAKE_CURRENT_SOURCE_DIR}/flownet/layer/vulkan"
    )

    # OpenMP: compile with -fopenmp so the default CPU impls of the custom
    # FlowNet layers (which use `#pragma omp parallel for num_threads(opt.num_threads)`)
    # actually parallelize. Statically link NDK's libomp.a so there is no
    # runtime libomp.so dependency and no runtime CPU/topology probing picks the
    # thread count — ncnnMl sets opt.num_threads explicitly.
    target_compile_options(ncnnMl PRIVATE
        -fno-rtti -fno-exceptions
        -fopenmp
    )

    execute_process(
        COMMAND "${CMAKE_CXX_COMPILER}" -print-resource-dir
        OUTPUT_VARIABLE NCNN_CLANG_RESOURCE_DIR
        OUTPUT_STRIP_TRAILING_WHITESPACE
    )
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        set(NCNN_OMP_ARCH "aarch64")
    elseif(ANDROID_ABI STREQUAL "armeabi-v7a")
        set(NCNN_OMP_ARCH "arm")
    else()
        set(NCNN_OMP_ARCH "")
    endif()

    if(NCNN_OMP_ARCH AND EXISTS "${NCNN_CLANG_RESOURCE_DIR}/lib/linux/${NCNN_OMP_ARCH}/libomp.a")
        set(NCNN_OMP_LIB "${NCNN_CLANG_RESOURCE_DIR}/lib/linux/${NCNN_OMP_ARCH}/libomp.a")
        if(ANDROID_ABI STREQUAL "arm64-v8a")
            require_native_file("${NCNN_OMP_LIB}"
                    4507579479e625983afe59d93b6f44d168aaac11359250ba4cd8fc808ca5e8ed
                    "arm64 OpenMP runtime")
        else()
            require_native_file("${NCNN_OMP_LIB}"
                    2a6063707458b833354b8f5e46641c91bea2499abe9bb8d8320f39fe92667e62
                    "armeabi-v7a OpenMP runtime")
        endif()
    else()
        set(NCNN_OMP_LIB "")
        message(WARNING "OpenMP static library (libomp.a) not found for ${ANDROID_ABI}")
    endif()

    target_link_libraries(ncnnMl PRIVATE
        "${NCNN_LIB_DIR}/libncnn.a"
        ${VULKAN_LIBS}
        ${NCNN_OMP_LIB}
        android
        log
    )

    set_target_properties(ncnnMl PROPERTIES
        CXX_STANDARD 17
        CXX_STANDARD_REQUIRED ON
        CXX_EXTENSIONS OFF
    )

    message(STATUS "ncnn enabled for ${ANDROID_ABI} (Vulkan: ${NCNN_VULKAN})")
else()
    message(WARNING "ncnn prebuilt not found for ${ANDROID_ABI}; NcnnML disabled")
    # Generate stub JNI functions so the library loads without ncnn.
    file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/ncnnMl_stub.cpp"
        "#include <jni.h>\n"
        "extern \"C\" {\n"
        "JNIEXPORT jboolean JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_NcnnMl_nativeEnsureInit(JNIEnv*, jclass) { return JNI_TRUE; }\n"
        "JNIEXPORT jlong JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_FlowNetNcnnProcessor_nativeCreate(JNIEnv*, jclass, jobject, jstring) { return 0; }\n"
        "JNIEXPORT jboolean JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_FlowNetNcnnProcessor_nativeRun(JNIEnv*, jclass, jlong, jobject, jobject, jint, jint, jobject) { return JNI_FALSE; }\n"
        "JNIEXPORT void JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_FlowNetNcnnProcessor_nativeDestroy(JNIEnv*, jclass, jlong) {}\n"
        "JNIEXPORT jlong JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_KernelNetNcnnProcessor_nativeCreate(JNIEnv*, jclass, jobject, jstring) { return 0; }\n"
        "JNIEXPORT jboolean JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_KernelNetNcnnProcessor_nativeRun(JNIEnv*, jclass, jlong, jobject, jint, jint, jfloat, jobject) { return JNI_FALSE; }\n"
        "JNIEXPORT void JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_KernelNetNcnnProcessor_nativeDestroy(JNIEnv*, jclass, jlong) {}\n"
        "JNIEXPORT jlong JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_AiDenoiseNcnn_nativeCreate(JNIEnv*, jclass, jobject, jstring, jboolean) { return 0; }\n"
        "JNIEXPORT jint JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_AiDenoiseNcnn_nativeBackend(JNIEnv*, jclass, jlong) { return 0; }\n"
        "JNIEXPORT jboolean JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_AiDenoiseNcnn_nativeRun(JNIEnv*, jclass, jlong, jobject, jobject, jint) { return JNI_FALSE; }\n"
        "JNIEXPORT void JNICALL\n"
        "Java_com_particlesdevs_photoncamera_processing_ml_AiDenoiseNcnn_nativeDestroy(JNIEnv*, jclass, jlong) {}\n"
        "}\n"
    )
    add_library(ncnnMl SHARED
        "${CMAKE_CURRENT_BINARY_DIR}/ncnnMl_stub.cpp"
    )
    target_link_libraries(ncnnMl PRIVATE
        log
    )
endif()

add_library(${CMAKE_PROJECT_NAME} SHARED
    ${SRC_DIR}/dngCreator.cpp
)
add_library(allocator SHARED
    ${SRC_DIR}/allocator.cpp
    ${SRC_DIR}/rawF16.cpp
)
add_library(flacRecorder SHARED
    ${SRC_DIR}/flacRecorder.cpp
)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(OPENCV_PANORAMA_DIR
            "${CMAKE_CURRENT_SOURCE_DIR}/opencv/arm64-v8a")
    require_native_file("${OPENCV_PANORAMA_DIR}/OPENCV_MANIFEST.txt"
            5781bae9e39b6497dc70aa3d06c71e91d3f44a09f3671dca7c37518b7b115fcb
            "OpenCV panorama package manifest")
    set(OPENCV_REQUIRED_ARCHIVES
            "libopencv_stitching.a:d8757eaad4d476e7ebd66ab299341438376ba2823461b0371e5b506409c05573"
            "libopencv_imgcodecs.a:b9e0c17924952084456eac8125c811dccf6d15296ee7171695f57e79eb159f98"
            "libopencv_calib3d.a:e25fad8856b35a543e7b75c287796add95fb7f11834fd6e41f5cde0d9cb4deab"
            "libopencv_features2d.a:d42bc92165a865acc970fa2e7e1ceab46cb2a7e117b8d8df74f6776ff5e2a776"
            "libopencv_flann.a:602e23c9e00b1cd2261c90bd2163a5d4d1ec30189d8e3792036f179353b50603"
            "libopencv_imgproc.a:2abd447563de5962574ae22d76871f1ca406bc7df7f6675af956b5631940a441"
            "libopencv_core.a:0405b02c5db396331552605b992b38580317bcffd8ed417ca18c8061abc73223"
            "liblibjpeg-turbo.a:ce812d799d48b2253ebe25057b9bfe8d0b90ca10ebf35f61c36f9989bac6c007"
            "libcpufeatures.a:8f2eeb856c92cde0d8cccd4287de82c19eb17e01400ec1b05a0ddf1b218c1689"
            "libtegra_hal.a:601cb5447b74108cfc67378669f4df82f588ee6217d6c73df844d7399f612191")
    foreach(opencv_archive IN LISTS OPENCV_REQUIRED_ARCHIVES)
        string(REPLACE ":" ";" opencv_archive_parts "${opencv_archive}")
        list(GET opencv_archive_parts 0 opencv_archive_name)
        list(GET opencv_archive_parts 1 opencv_archive_sha256)
        require_native_file("${OPENCV_PANORAMA_DIR}/lib/${opencv_archive_name}"
                "${opencv_archive_sha256}" "OpenCV ${opencv_archive_name}")
    endforeach()
    require_native_file("${OPENCV_PANORAMA_DIR}/include/opencv2/opencv.hpp"
            37df4ccc15f8a6ed06e2099910c63e486841ddbd5bc2d303405bc34f8fd44b66
            "OpenCV root header")
    add_library(photonPanorama SHARED "${SRC_DIR}/panorama.cpp" "${SRC_DIR}/panorama_core.cpp")
    target_include_directories(photonPanorama PRIVATE "${OPENCV_PANORAMA_DIR}/include")
    target_compile_options(photonPanorama PRIVATE -fexceptions -frtti)
    target_link_libraries(photonPanorama PRIVATE
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_stitching.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_imgcodecs.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_calib3d.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_features2d.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_flann.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_imgproc.a"
            "${OPENCV_PANORAMA_DIR}/lib/libopencv_core.a"
            "${OPENCV_PANORAMA_DIR}/lib/libcpufeatures.a"
            "${OPENCV_PANORAMA_DIR}/lib/libtegra_hal.a"
            "${OPENCV_PANORAMA_DIR}/lib/liblibjpeg-turbo.a"
            android log z dl m atomic)
    set_target_properties(photonPanorama PROPERTIES
            CXX_STANDARD 14
            CXX_STANDARD_REQUIRED ON
            CXX_EXTENSIONS OFF)
else()
    add_library(photonPanorama SHARED "${SRC_DIR}/panorama_stub.cpp")
    target_link_libraries(photonPanorama PRIVATE log)
endif()

# --- MediaCinemaRAW (.mcraw) lossless raw-video encoder ---------------------
# Sources are globbed: dropping additional .cpp/.h files into
# src/main/cpp/mediacinemaraw/{,src} adds them to the build automatically.
# The test/ subdirectory is intentionally outside the glob.
file(GLOB MCRAW_SOURCES
        "${SRC_DIR}/mediacinemaraw/*.cpp"
        "${SRC_DIR}/mediacinemaraw/src/*.cpp"
)
add_library(mcraw SHARED ${MCRAW_SOURCES})
target_include_directories(mcraw PRIVATE "${SRC_DIR}/mediacinemaraw/include")
# Always optimize the encoder, including debug Gradle builds: unoptimized
# debug code multiplies the per-frame encode time several times over and
# starves the RAW video pipeline.
target_compile_options(mcraw PRIVATE -O3)
target_link_libraries(mcraw PRIVATE
        log
)
add_library(
        camera2native SHARED ${SRC_DIR}/native-engine.cpp
)

target_compile_definitions(${CMAKE_PROJECT_NAME} PRIVATE
        VERSION_BUILD="${VERSION_BUILD}"
        VERSION_NAME="${VERSION_NAME}"
)

target_link_libraries(${CMAKE_PROJECT_NAME} PRIVATE
        log
        dl
)

target_link_libraries(allocator PRIVATE
        log
        jnigraphics
)

target_link_libraries(flacRecorder PRIVATE
        log
)

target_link_libraries(
        camera2native
        log
)

# --- Halide CPU burst alignment (arm64-v8a only) ----------------------------
# Prebuilt kernels from the halide-align project (stage 1: base pyramid once
# per burst; stage 2: per-frame tile matching; optional level-0 flow
# refinement - alignflow_base gprod precompute + alignflow_f16 per-frame
# Gauss-Newton refinement, linked in and toggled at runtime via
# nSetRefineEnabled in align_jni.cpp)
# + the Halide arm64 runtime, wrapped for Java by align_jni.cpp.
# armeabi-v7a builds skip this library; HalideAlignment.java falls back to
# the GL pyramid path when it is absent.
if (${ANDROID_ABI} STREQUAL "arm64-v8a"
        AND EXISTS ${SRC_DIR}/halide/arm64-v8a/libhalide_runtime_android.a)
    require_native_file("${SRC_DIR}/halide/arm64-v8a/alignburst_base_f16.a"
            e63b4277e7512c49b1359c0637e6ebb4b175e3723a40556ce2f8f4e0967bca5e
            "Halide burst base")
    require_native_file("${SRC_DIR}/halide/arm64-v8a/alignburst_f16.a"
            a4ccb59eec26bc89f2c0d2589e482c9652c586682a58e0760c4413d3b09297fc
            "Halide burst")
    require_native_file("${SRC_DIR}/halide/arm64-v8a/alignflow_base.a"
            da6e31dad04960fb4e8d74540c4ef3dc63f32966c5f623c04340eb2e09e59130
            "Halide flow base")
    require_native_file("${SRC_DIR}/halide/arm64-v8a/alignflow_f16.a"
            ffe509641229dd9c308b204300ab34faadbfbdd2d6134e1ac1cb74641a7c037d
            "Halide flow")
    require_native_file("${SRC_DIR}/halide/arm64-v8a/libhalide_runtime_android.a"
            dc375f7e1ecca66df0a14ce6fa93a383da49fd1c86a3043a09a05d8ab227a5c0
            "Halide Android runtime")
    add_library(halidealign SHARED ${SRC_DIR}/halide/align_jni.cpp)
    target_include_directories(halidealign PRIVATE
            ${SRC_DIR}/halide/include
            ${SRC_DIR}/halide/arm64-v8a)
    set_target_properties(halidealign PROPERTIES CXX_STANDARD 17)
    add_library(alignburst_base_f16 STATIC IMPORTED)
    set_target_properties(alignburst_base_f16 PROPERTIES
            IMPORTED_LOCATION ${SRC_DIR}/halide/arm64-v8a/alignburst_base_f16.a)
    add_library(alignburst_f16 STATIC IMPORTED)
    set_target_properties(alignburst_f16 PROPERTIES
            IMPORTED_LOCATION ${SRC_DIR}/halide/arm64-v8a/alignburst_f16.a)
    add_library(alignflow_base STATIC IMPORTED)
    set_target_properties(alignflow_base PROPERTIES
            IMPORTED_LOCATION ${SRC_DIR}/halide/arm64-v8a/alignflow_base.a)
    add_library(alignflow_f16 STATIC IMPORTED)
    set_target_properties(alignflow_f16 PROPERTIES
            IMPORTED_LOCATION ${SRC_DIR}/halide/arm64-v8a/alignflow_f16.a)
    add_library(halide_runtime_android STATIC IMPORTED)
    set_target_properties(halide_runtime_android PROPERTIES
            IMPORTED_LOCATION ${SRC_DIR}/halide/arm64-v8a/libhalide_runtime_android.a)
    target_link_libraries(halidealign PRIVATE
            alignburst_base_f16
            alignburst_f16
            alignflow_base
            alignflow_f16
            halide_runtime_android
            log
            dl)
endif()
