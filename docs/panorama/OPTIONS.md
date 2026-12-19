# Panorama stitching: open-source options

Photon is GPLv3 (`LICENSE`). "License-safe" here means: can be linked into the APK
and redistributed without proprietary obligations or GPL-version conflicts. Proprietary
SDKs (Google Photo Sphere/OEM libs, Panono, etc.) are excluded.

Verification: licenses/sizes below were read from upstream on 2026-11-21 (GitHub API / LICENSE
file / release asset headers). Items marked *(unverified)* come from upstream docs or memory and
could not be machine-checked from here.

| Option | Upstream license (verified) | Size / footprint | Full-res capable | ARM / NDK | Verdict |
|---|---|---|---|---|---|
| **OpenCV stitching** (`opencv_stitching`, `cv::detail` pipeline) | **Apache-2.0** (`opencv/opencv` GitHub API; Apache-2.0 since 4.5.0). Latest 5.1.0. SIFT is free since 4.4 (patent expired) | Full Android SDK zip 4.10.0 = 306 MB (all ABIs, debug+tools). A static, module-trimmed build (`core imgproc features2d calib3d flann stitching`, arm64-v8a) is far smaller, but **not measured here** | Yes: registration on downscaled copies, compose at full res via `cv::detail` (this repo's prototype tiles it) | Official Android SDK/NDK builds, arm64-v8a + armeabi-v7a (matches `abiFilters` in `app/build.gradle`); NEON/IPP-free paths fine | **Recommended** |
| **OpenPano** (`ppwwyyxx/OpenPano`) | **MIT** (GitHub API + LICENSE). Last push 2023-10 (dormant) | ~9 MB repo, C++ only, tiny deps (Eigen, libjpeg) | Works on large images but is research-grade: no tiling, memory heavy, no wave correction/gain-block ev comp | Plain C++11, portable, but no Android build, no NEON, no cancel hooks | Useful as reference / fallback; not production |
| **Hugin + Enblend/Enfuse + libpano13** | Hugin: GPL-2.0-or-later *(unverified: upstream is Mercurial/SourceForge, no GitHub license API)*; enblend GPL-2.0-or-later *(unverified)*; libpano13 GPL-2.0 *(unverified)* | Large dependency stack (wxWidgets, Boost, vigra, lcms, tiff, …) | Excellent quality, multiresolution, true full-res | No maintained Android port; desktop-oriented CLI | **Do not embed.** GPL-2.0-*only* components would conflict with GPLv3; even GPL-2.0+ ones drag a big toolchain. Only usable as an *offline benchmark/reference* on a desktop |
| Android app libs (e.g. `acodexm/Panorama360`, `PrasoonDhaneshwar/PanoramaStitching-Android-OpenCV`, `DJI-Mobile-SDK-Tutorials/Android-PanoramaDemo`) | **No license declared** per GitHub API (acodexm, Prasoon, DJI demo all returned empty) → all-rights-reserved by default; some wrap OpenCV | small | Mostly low-res wrappers over `Stitcher` | Demo quality | **Exclude** (no license). Their only value is showing the `Stitcher` JNI shape, which we can write ourselves |
| `danopdev/MergePhotos` | MIT (GitHub API) | small | Android app, OpenCV-based merge | yes | Not a stitcher for panoramas; ignore |

## Recommendation

Use **OpenCV (Apache-2.0)** compiled into a small, static NDK library with only the modules above,
driving the lower-level `cv::detail` pipeline (not the high-level `cv::Stitcher`) so Photon controls
cancel, progress, memory and full-resolution tiling. Apache-2.0 is one-way compatible into GPLv3; ship
OpenCV's `LICENSE`/NOTICE in the app's open-source licenses screen.

Why `detail` instead of `cv::Stitcher`:
* `Stitcher::stitch` is a single blocking call: no per-stage progress, no cancel, composes the whole
  canvas at once (a 360° at 12 MP ≈ 30k × 3k px × 3 bytes ≈ 270 MB + blender pyramids → OOM on phones).
* `detail` lets registration run at ~0.6 MP, seams at ~0.1 MP and composition at full-res strip-by-strip.

Known OpenCV pitfalls (reproduced while writing the prototype)
* `BestOf2NearestMatcher` sets pair confidence to **0 when `inliers/(8+0.3*matches) > 3`** ("too close
  images"). Very dense-feature, near-pure-translation pairs (30% overlap of a textured scene) can trip it
  and the frame gets dropped by `leaveBiggestComponent`. Cap features (~1500 SIFT) and/or keep a
  fallback that retries with a lower cap.
* RANSAC uses the global RNG: call `cv::setRNGSeed(0)` for reproducible results.
* SIFT/ORB features: use SIFT (robust to exposure differences); ORB is the low-power fallback.
* Build size: disable `highgui, videoio, dnn, ml, objdetect, photo`, build with `-DBUILD_SHARED_LIBS=OFF`,
  `-DCV_TRACE=OFF`, `-fvisibility=hidden`, link-time GC. Measure the resulting `.so` before committing to a budget.
* Photon has **no OpenCV dependency today** (`app/src/main/cpp/CMakeLists.txt`); adding it is the largest
  integration cost and is an owner decision.

## Pure-Kotlin/Java fallback (no OpenCV)

If APK size is vetoed: phase 1 can do **cylindrical, translation-only stitching** using the gyro
rotation vector as the registration prior (Photon already has `Gyro` with rotation-vector yaw/pitch/roll) +
a normalised-cross-correlation refinement along the overlap strip, with Photon's own OpenGL blend. Lower quality
(no parallax/roll recovery) but no new native dependency. Not prototyped here.

## Go / no-go for offline, full-resolution, on-device use

| Candidate | Decision | Reason |
|---|---|---|
| OpenCV `detail` stitching (Apache-2.0) | **GO** | Permissive, NDK builds exist, tiled full-res compose proven in `tools/panorama` |
| OpenPano (MIT) | **NO-GO for shipping**, GO as reference | No tiling/cancel, memory heavy, dormant, no Android build |
| Hugin / enblend / libpano13 (GPL) | **NO-GO** | No Android port; heavy desktop stack; GPL-2.0-only parts clash with GPLv3 (licenses unverified via API) |
| multiblend (davidhorman/multiblend) | **NO-GO** | GitHub API reports no license (verified); desktop CLI, no Android port. Idea reference only (multiband + seam on huge images) |
| Unlicensed Android demo repos | **NO-GO** | No license = no redistribution rights |
| Proprietary SDKs / OEM Photo Sphere libs | **NO-GO** | Excluded by scope; cloud/closed |

Note on OpenCV license history: BSD-3-Clause up to 4.4.x, Apache-2.0 from 4.5.0 (current 5.1.0 verified Apache-2.0). Either is
compatible with GPLv3 distribution; pin to ≥4.5 and ship the NOTICE.
