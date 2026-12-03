# Panorama prototype (offline)

Reference implementation + tests for Photon's planned Panorama mode. See `docs/panorama/`.

    python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
    .venv/bin/python -m pytest -q

* `panorama_core/guidance.py` – overlap/yaw math, attitude from rotation-vector quaternion, shoot/hold hints
* `panorama_core/session.py` – capture/stitch state machine, weighted monotonic progress, cooperative cancel
* `panorama_core/stitch.py` – OpenCV `detail` pipeline, tiled full-resolution compose, progressive preview

JVM tests (no Android/JUnit needed; JDK 17): `./run_java_tests.sh`. Java sources in `java/` use the package
`com.particlesdevs.photoncamera.processing.panorama` so they can be copied verbatim into `app/src/main/java/...`.
Benchmark: `PYTHONPATH=. python bench.py --mp 12 --frames 4 --tile-rows 512` (env `FEATS` = SIFT cap).
