#!/usr/bin/env python3
"""Bounded scalar JVM checks. No Gradle, Android build, SDK mutation, or native execution."""
from pathlib import Path
import subprocess
import tempfile
import sys
import xml.etree.ElementTree as ET
sys.dont_write_bytecode = True
import host_backend

ROOT = Path(__file__).resolve().parents[2]
PRODUCT = ROOT / "app/src/main/java/com/particlesdevs/photoncamera"
HERE = Path(__file__).resolve().parent

with tempfile.TemporaryDirectory(prefix="subject-af-jvm-") as temporary:
    out = Path(temporary)
    stubs, methods = host_backend.emit(out / "stubs", PRODUCT)
    files = [PRODUCT / "control/TappedSubjectTracker.java", PRODUCT / "control/SubjectFrameMapping.java",
             HERE / "SubjectGeometryChecks.java", HERE / "SubjectAdapterChecks.java",
             PRODUCT / "capture/SubjectAutoFocus.java", PRODUCT / "capture/DiagnosticWriteScope.java",
             PRODUCT / "capture/PreviewRequestProvenance.java", *stubs]
    subprocess.run(["javac", "-Xlint:all", "-d", str(out), *map(str, files)], check=True, timeout=30)
    subprocess.run(["java", "-ea", "-cp", str(out),
                    "com.particlesdevs.photoncamera.control.SubjectGeometryChecks"], check=True, timeout=30)
    subprocess.run(["java", "-ea", "-cp", str(out),
                    "com.particlesdevs.photoncamera.capture.SubjectAdapterChecks"], check=True, timeout=30)
    subprocess.run(["java", "-ea", "-Dhost.android.api=26", "-cp", str(out),
                    "com.particlesdevs.photoncamera.capture.SubjectAdapterChecks"], check=True, timeout=30)
    print("Exact controller method bodies executed: " + ", ".join(methods))
    parse = [PRODUCT / name for name in [
        "capture/CaptureController.java", "capture/SubjectAutoFocus.java", "capture/PreviewRequestProvenance.java",
        "control/TouchFocus.java", "control/Swipe.java", "control/TappedSubjectTracker.java",
        "control/SubjectFrameMapping.java", "settings/PreferenceKeys.java",
        "ui/camera/views/viewfinder/MainRenderer.java", "ui/camera/views/viewfinder/GLPreview.java"]]
    parse += sorted((ROOT / "app/src/test/java/com/particlesdevs/photoncamera").glob("**/*Subject*Test.java"))
    parse += sorted(HERE.glob("*.java"))
    subprocess.run(["javac", "-d", str(out), str(HERE / "JavaSyntaxChecks.java")], check=True, timeout=30)
    subprocess.run(["java", "-cp", str(out), "JavaSyntaxChecks", *map(str, parse)], check=True, timeout=30)
    for path in ["values/strings.xml", "xml/preferences.xml"]:
        ET.parse(ROOT / "app/src/main/res" / path)
    print("PASS XML parse-only resources=2 Android_resource_linking=false")
