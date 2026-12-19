import subprocess
import xml.etree.ElementTree as ET
import sys
import re

from operator_paths import OperatorRunOwnership, run_owned_subprocess

ADB = ["adb", "-s", "3B164H00N0900000"]
PATH = "/data/local/tmp/photon-camera-ui-418c2fba.xml"
ownership = OperatorRunOwnership.from_environment().install_cancellation_handlers()
try:
    run_owned_subprocess(
        ownership, ADB + ["shell", "uiautomator", "dump", PATH],
        operation="UI dump", timeout=30, check=True, stdout=subprocess.DEVNULL)
    root = ET.fromstring(run_owned_subprocess(
        ownership, ADB + ["exec-out", "cat", PATH],
        operation="UI dump readback", timeout=30, check=True,
        stdout=subprocess.PIPE).stdout)
    if len(sys.argv) == 3:
        key, value = sys.argv[1:]
        assert key in ("resource-id", "text", "content-desc")
        nodes = [n for n in root.iter("node") if n.attrib.get(key) == value
                 and n.attrib.get("enabled") == "true" and n.attrib.get("clickable") == "true"]
        assert len(nodes) == 1, f"Expected one enabled clickable match: {key}={value}, got {len(nodes)}"
        bounds = [int(x) for x in re.findall(r"\d+", nodes[0].attrib["bounds"])]
        x, y = (bounds[0] + bounds[2]) // 2, (bounds[1] + bounds[3]) // 2
        print(f"Tapping {key}={value} at {x},{y}")
        run_owned_subprocess(
            ownership, ADB + ["shell", "input", "tap", str(x), str(y)],
            operation="UI tap", timeout=30, check=True)
        sys.exit(0)
    for node in root.iter("node"):
        a = node.attrib
        if a.get("resource-id") or a.get("text") or a.get("content-desc") or a.get("clickable") == "true":
            print({k: a.get(k, "") for k in ("resource-id", "text", "content-desc",
                                            "clickable", "selected", "checked", "enabled", "bounds")})
finally:
    if ownership.active:
        run_owned_subprocess(
            ownership, ADB + ["shell", "rm", "-f", PATH],
            operation="UI dump cleanup", timeout=30, check=True)
