#!/usr/bin/env python3
"""Read-only javap audit of the feature's public SDK member inventory, not Android compilation."""
from pathlib import Path
import argparse
import hashlib
import json
import re
import subprocess
import sys

sys.dont_write_bytecode = True
import host_backend

parser = argparse.ArgumentParser()
parser.add_argument("--sdk-jar", type=Path, required=True)
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
root = Path(__file__).resolve().parents[2]
product = root / "app/src/main/java/com/particlesdevs/photoncamera"
requirements = {
    "android.hardware.camera2.CameraMetadata": [],
    "android.hardware.camera2.CaptureRequest": ["get"],
    "android.hardware.camera2.CaptureRequest$Builder": ["get", "set", "build", "addTarget", "removeTarget"],
    "android.hardware.camera2.CaptureResult": ["get", "getRequest", "getFrameNumber"],
    "android.hardware.camera2.CameraCharacteristics": ["get"],
    "android.hardware.camera2.CameraDevice": ["getId", "createCaptureRequest"],
    "android.hardware.camera2.CameraCaptureSession": ["getDevice", "setRepeatingRequest", "setRepeatingBurst", "setSingleRepeatingRequest"],
    "android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession": ["createHighSpeedRequestList"],
    "android.hardware.camera2.params.Face": ["getBounds", "getId", "getScore", "getLeftEyePosition", "getRightEyePosition"],
    "android.hardware.camera2.params.MeteringRectangle": ["equals"],
    "android.graphics.Rect": ["width", "height", "contains", "equals"],
    "android.graphics.Point": [],
    "android.graphics.SurfaceTexture": ["getTransformMatrix", "getTimestamp"],
    "android.opengl.Matrix": ["setRotateM"],
    "android.opengl.GLES20": ["glUniformMatrix4fv", "glUniform1i", "glDrawArrays"],
    "android.view.View": ["getParent", "getLocationInWindow", "getWidth", "getHeight", "getWindowToken",
                          "getRotation", "getRotationX", "getRotationY", "getScaleX", "getScaleY",
                          "isAttachedToWindow", "post", "postDelayed", "removeCallbacks"],
    "android.view.ViewParent": ["getParent"],
    "android.view.Surface": [],
    "android.os.Handler": ["postDelayed"],
    "android.os.SystemClock": ["elapsedRealtimeNanos"],
    "android.os.Build$VERSION": [],
    "android.os.Build$VERSION_CODES": [],
    "android.app.Activity": ["runOnUiThread"],
    "android.content.Context": ["getString"],
    "android.widget.Toast": ["makeText", "show"],
}
outputs, methods, fields = {}, {}, {}
for owner, required in requirements.items():
    result = subprocess.run(["javap", "-classpath", str(args.sdk_jar), "-public", owner],
                            capture_output=True, text=True, timeout=30, check=True)
    outputs[owner] = result.stdout
    methods[owner] = set(re.findall(r"\b([\w$]+)\(", result.stdout))
    fields[owner] = set(re.findall(r"\b(\w+);", result.stdout))
    assert set(required) <= methods[owner], (owner, set(required) - methods[owner])
assert "getTargets" not in methods["android.hardware.camera2.CaptureRequest"]
assert "public android.hardware.camera2.params.Face(" not in outputs["android.hardware.camera2.params.Face"]
assert re.search(r"public .*MeteringRectangle\(int, int, int, int, int\);",
                 outputs["android.hardware.camera2.params.MeteringRectangle"])
assert {"left", "top", "right", "bottom"} <= fields["android.graphics.Rect"]
assert {"x", "y"} <= fields["android.graphics.Point"]
assert "SDK_INT" in fields["android.os.Build$VERSION"]

texts = {
    n: (product / n).read_text() for n in [
        "capture/CaptureController.java", "capture/SubjectAutoFocus.java", "capture/PreviewRequestProvenance.java",
        "control/TouchFocus.java", "control/Swipe.java", "ui/camera/views/viewfinder/MainRenderer.java",
        "ui/camera/views/viewfinder/GLPreview.java",
    ]
}
for name, text in texts.items():
    assert ".getTargets(" not in text, name
key_checks = {}
for short in ["CaptureRequest", "CaptureResult", "CameraCharacteristics", "CameraMetadata"]:
    owner = "android.hardware.camera2." + short
    keys = set()
    for text in texts.values():
        keys.update(re.findall(r"\b" + short + r"\.([A-Z][A-Z_0-9]+)\b", text))
    available = fields[owner] | fields["android.hardware.camera2.CameraMetadata"]
    assert keys <= available, (owner, keys - available)
    key_checks[owner] = sorted(keys)

# Fixture-only host* factories/state are not SDK APIs. Ordinary public method names must exist.
fixture_checks = {}
for path, text in host_backend.STUBS.items():
    if not path.startswith("android/") or path.endswith(("Build.java", "Handler.java", "CameraAccessException.java")):
        continue
    owner = path[:-5].replace("/", ".")
    if owner not in methods:
        continue
    declared = set(re.findall(r"\bpublic\s+(?:static\s+|final\s+|abstract\s+)*[\w.<>\[\]]+\s+(\w+)\(", text))
    declared = {m for m in declared if not m.startswith("host")}
    available = methods[owner] | methods["android.view.View"] if owner == "android.view.View" else methods[owner]
    assert declared <= available, (owner, declared - available)
    fixture_checks[owner] = sorted(declared)
for short, keys in [("CaptureRequest", host_backend.REQUEST_KEYS), ("CaptureResult", host_backend.RESULT_KEYS),
                    ("CameraCharacteristics", host_backend.CHARACTERISTIC_KEYS)]:
    owner = "android.hardware.camera2." + short
    assert set(keys) <= fields[owner]
request_fixture = Path(__file__).with_name("host_backend.py").read_text()
assert "getTargets(" not in request_fixture

adapter = texts["capture/SubjectAutoFocus.java"]
assert "int platformApiLevel() { return Build.VERSION.SDK_INT; }" in adapter
assert adapter.index("if (platformApiLevel() < 31)") < adapter.index(
    "c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)")
crop = adapter[adapter.index("static TappedSubjectTracker.Box qualifiedCrop"):]
assert crop.index("Build.VERSION.SDK_INT < 31") < crop.index("result.get(")
controller = texts["capture/CaptureController.java"]
assert controller.count("mPreviewRequestBuilder.addTarget(") == 1
assert controller.count("mPreviewRequestBuilder.removeTarget(") == 1
assert controller.count("mPreviewRequestBuilder.build()") == 2
assert controller.count("mCaptureSession.capture(mPreviewRequestBuilder.build(), mCaptureCallback,") == 1
assert controller.count("mPreviewInputRequest = buildPreviewRequest();") == 2
assert "mPreviewProvenance.begin(mPreviewRequestBuilder)" in controller
assert "if (qualification == null && !mHighSpeedRecording)" in controller
assert "mPreviewProvenance.submitted(mCaptureSession" in controller
args.output.mkdir(parents=True, exist_ok=False)
for owner, output in outputs.items():
    (args.output / (owner + ".javap.txt")).write_text(output)
pins = {p.name: hashlib.sha256(p.read_bytes()).hexdigest() for p in sorted(args.output.iterdir())}
(args.output / "receipt.json").write_text(json.dumps({
    "status": "PASS_READ_ONLY_ANDROID36_PUBLIC_MEMBER_AND_SOURCE_GUARD_AUDIT",
    "sdk_jar": str(args.sdk_jar), "sdk_sha256": hashlib.sha256(args.sdk_jar.read_bytes()).hexdigest(),
    "public_member_inventory": requirements, "key_inventory": key_checks, "fixture_methods_checked": fixture_checks,
    "javap_pins": pins, "hidden_getTargets_absent": True, "public_Face_constructor_absent": True,
    "audited_source_sha256": {name: hashlib.sha256(text.encode()).hexdigest() for name, text in texts.items()},
    "audit_tool_sha256": hashlib.sha256(Path(__file__).read_bytes()).hexdigest(),
    "host_backend_sha256": hashlib.sha256(Path(__file__).with_name("host_backend.py").read_bytes()).hexdigest(),
    "minimum_feature_api_guard": 31,
    "limitations": [
        "Member availability/constructor signature inventory against Android36, not whole-controller Android typing or overload analysis.",
        "Source guard ordering and synthetic API26 checks do not execute an older Android verifier or prove device support.",
        "Source-owned provenance covers current audited target mutators; it is not HAL target introspection.",
        "No Android/native build, device action or SDK mutation.",
    ],
}, indent=2) + "\n")
print("PASS read-only Android36 public SDK audit classes=" + str(len(requirements))
      + " hidden-target-inspection=absent feature-min-api=31 Android_build=false")
