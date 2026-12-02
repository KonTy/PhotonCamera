# Third-party code / licence notice for the panorama work

No third-party source code was copied into `tools/panorama` or `docs/panorama`. Everything is original code written for this repo
(GPLv3, same as Photon), implementing published algorithms.

| Item | Use | Licence | Status |
|---|---|---|---|
| OpenCV 5.1.0 (`opencv-python-headless`) | Python reference/benchmark only (`panorama_core/stitch.py`, `bench.py`); called through its public API, nothing copied or vendored | Apache-2.0 (BSD-3-Clause up to 4.4.x) | Not shipped. If linked natively: pin >=4.5, ship OpenCV NOTICE/Apache-2.0 text |
| numpy, pytest | Test/benchmark tooling | BSD-3-Clause / MIT | Dev-only, not shipped |
| OpenPano | Read for algorithm comparison only | MIT | No code taken |
| Hugin / enblend / libpano13 / multiblend | Evaluated, not used | GPL-family (unverified) / multiblend: no licence reported | No code taken; NO-GO |
| Harris corners (1988), BRIEF (Calonder 2010), Hartley-Zisserman normalised DLT, RANSAC (Fischler-Bolles 1981), Burt-Adelson pyramid blend (1983), Brown-Lowe bundle adjustment (2007), Levenberg-Marquardt | Algorithms reimplemented in `FeatureMatcher`, `HomographyRansac`, `MultibandBlender`, `BundleAdjust` | Published methods, not code | Clean-room from the papers/textbook formulas |
| Google Photo Sphere XMP (GPano) | Field names written by `XmpGPano` | Public spec | Names recalled from the spec; verify against a viewer |

If the owner later vendors OpenCV or any other code, add a row here and in the app's licence screen.
