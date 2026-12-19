import argparse
import hashlib
import json
from pathlib import Path
import re
import shlex
import subprocess
import uuid
import xml.etree.ElementTree as ET


PACKAGE = "com.particlesdevs.photoncamera"
SERIAL = "3B164H00N0900000"
PREFS = "shared_prefs/" + PACKAGE + "_preferences.xml"
PER_LENS_PREFS = "shared_prefs/" + PACKAGE + "_per_lens.xml"
CONTAINER = "pref_rawvideo_container_key"
P210 = "pref_rawvideo_apv_p210_input_key"
KEYS = {CONTAINER, P210}


def settings(data):
    root = ET.fromstring(data)
    if root.tag != "map":
        raise ValueError("Not a SharedPreferences map")
    values = {}
    for node in root:
        name = node.get("name")
        if not name or name in values:
            raise ValueError("Ambiguous preference name")
        values[name] = (node.tag, dict(node.attrib), node.text,
                        tuple(ET.tostring(child) for child in node))
    return values


def changed_settings(source, desired):
    if set(desired) != KEYS:
        raise ValueError("Only both intended APV configuration keys are admitted")
    before = settings(source)
    text = source.decode("utf-8")
    for key, value in desired.items():
        if value is not None and not isinstance(value, str):
            raise ValueError("APV settings use string values")
        if key in before and before[key][0] != "string":
            raise ValueError("Unexpected APV setting storage type")
        pattern = r'<string name="' + re.escape(key) + r'">[^<]*</string>'
        node = ET.Element("string", name=key)
        node.text = value
        replacement = "" if value is None else ET.tostring(node, encoding="unicode")
        if key in before:
            text, count = re.subn(pattern, lambda _: replacement, text)
            if count != 1:
                raise ValueError("APV setting has unexpected XML representation")
        elif value is not None:
            if text.count("</map>") != 1:
                raise ValueError("Ambiguous preference map end")
            text = text.replace("</map>", "    " + replacement + "\n</map>")
    result = text.encode("utf-8")
    after = settings(result)
    if {k: v for k, v in before.items() if k not in KEYS} != {
            k: v for k, v in after.items() if k not in KEYS}:
        raise ValueError("Unrelated preferences changed")
    for key, value in desired.items():
        if (key in after) != (value is not None):
            raise ValueError("APV preference presence differs")
        if value is not None and after[key][2] != value:
            raise ValueError("APV preference value differs")
    return result


def changed_per_lens_settings(source, baseline):
    before = settings(source)
    original = settings(baseline)
    before_lenses = {key for key in before if key.startswith("settings_for_camera_")}
    original_lenses = {key for key in original if key.startswith("settings_for_camera_")}
    if before_lenses != original_lenses:
        raise ValueError("Per-lens preference inventory differs from the baseline")
    text = source.decode("utf-8")
    for key, (_, _, current, _) in before.items():
        if not key.startswith("settings_for_camera_") or key not in original:
            continue
        current_values = json.loads(current)
        original_values = json.loads(original[key][2])
        for setting in KEYS:
            if setting in original_values:
                current_values[setting] = original_values[setting]
            else:
                current_values.pop(setting, None)
        node = ET.Element("string", name=key)
        node.text = json.dumps(current_values, indent=2)
        pattern = r'<string name="' + re.escape(key) + r'">[^<]*</string>'
        text, count = re.subn(pattern, lambda _: ET.tostring(
            node, encoding="unicode"), text)
        if count != 1:
            raise ValueError("Per-lens APV setting has unexpected XML representation")
    result = text.encode("utf-8")
    after = settings(result)
    assert before.keys() == after.keys(), "Per-lens preference presence changed"
    for key in before:
        if key.startswith("settings_for_camera_"):
            current = json.loads(before[key][2])
            restored = json.loads(after[key][2])
            for setting in current.keys() | restored.keys():
                if setting not in KEYS:
                    assert current.get(setting) == restored.get(setting), setting
        else:
            assert before[key] == after[key], key
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=("rgb10", "p210", "restore"), required=True)
    parser.add_argument("--version", type=int, default=27265)
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    manifest = json.loads(args.manifest.read_text())
    assert manifest["device"] == SERIAL and manifest["package"] == PACKAGE
    records = [r for r in manifest["records"]
               if r["scope"] == "private" and r["path"] == PREFS]
    assert len(records) == 1 and manifest["readback_and_device_bookends_verified"]
    record = records[0]
    per_lens_records = [r for r in manifest["records"]
                        if r["scope"] == "private" and r["path"] == PER_LENS_PREFS]
    assert len(per_lens_records) == 1
    baseline = Path(record["preserved_object"]).read_bytes()
    assert hashlib.sha256(baseline).hexdigest() == record["sha256"]
    per_lens_record = per_lens_records[0]
    per_lens_baseline = Path(per_lens_record["preserved_object"]).read_bytes()
    assert hashlib.sha256(per_lens_baseline).hexdigest() == per_lens_record["sha256"]
    original = settings(baseline)
    desired = ({key: original[key][2] if key in original else None for key in KEYS}
               if args.mode == "restore"
               else {CONTAINER: "apv720", P210: "1" if args.mode == "p210" else "0"})
    assert args.output.resolve().is_relative_to(Path("/home/blin/PhotonCamera-user-data"))
    args.output.mkdir(parents=True, exist_ok=False)
    adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", SERIAL]

    def device(*argv):
        return subprocess.check_output(adb + ["shell", shlex.join(argv)], timeout=40)

    def require_idle():
        assert b"Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
        assert re.search(rb"^\s*Inputs \(0\):\s*$",
                         device("dumpsys", "media.audio_policy"), re.M)

    require_idle()
    assert ("versionCode=" + str(args.version) + " ").encode() in device(
        "dumpsys", "package", PACKAGE)
    pid = device("sh", "-c", "pidof " + PACKAGE + " || true").decode().strip()
    if pid:
        assert pid.isdecimal()
        fds = device("run-as", PACKAGE, "ls", "-l", "/proc/" + pid + "/fd")
        assert not re.search(
            rb"/(?:DCIM|Pictures)/.*\.(?:mp4|flac|mcraw|gcsv|dng|zip|jpe?g|png)(?:\s|$)",
            fds, re.I)
    device("am", "force-stop", PACKAGE)
    assert not device("sh", "-c", "pidof " + PACKAGE + " || true").strip()
    require_idle()
    device("run-as", PACKAGE, "test", "!", "-e", PREFS + ".bak")
    before = device("run-as", PACKAGE, "cat", PREFS)
    preserved = args.output / "before.xml"
    preserved.write_bytes(before)
    assert preserved.read_bytes() == before
    expected = hashlib.sha256(before).hexdigest()
    after = changed_settings(before, desired)
    (args.output / "intended.xml").write_bytes(after)
    stage = "cache/apv-settings-" + uuid.uuid4().hex + ".xml"
    script = ("set -eu; set -C; test ! -e " + shlex.quote(PREFS + ".bak")
              + "; cat > " + shlex.quote(stage)
              + "; test \"$(sha256sum " + shlex.quote(PREFS)
              + " | cut -d ' ' -f1)\" = " + shlex.quote(expected)
              + "; test -z \"$(pidof " + PACKAGE + " || true)\""
              + "; test ! -e " + shlex.quote(PREFS + ".bak")
              + "; chmod 600 " + shlex.quote(stage)
              + "; mv " + shlex.quote(stage) + " " + shlex.quote(PREFS))
    subprocess.run(adb + ["shell", shlex.join(["run-as", PACKAGE, "sh", "-c", script])],
                   input=after, check=True, timeout=40)
    readback = device("run-as", PACKAGE, "cat", PREFS)
    assert readback == after
    per_lens_preserved = None
    if args.mode == "restore":
        per_lens_before = device("run-as", PACKAGE, "cat", PER_LENS_PREFS)
        per_lens_preserved = args.output / "per-lens-before.xml"
        per_lens_preserved.write_bytes(per_lens_before)
        per_lens_after = changed_per_lens_settings(per_lens_before, per_lens_baseline)
        (args.output / "per-lens-intended.xml").write_bytes(per_lens_after)
        per_lens_expected = hashlib.sha256(per_lens_before).hexdigest()
        per_lens_stage = "cache/apv-per-lens-settings-" + uuid.uuid4().hex + ".xml"
        per_lens_script = (
            "set -eu; set -C; test -z \"$(pidof " + PACKAGE + " || true)\""
            + "; cat > " + shlex.quote(per_lens_stage)
            + "; test \"$(sha256sum " + shlex.quote(PER_LENS_PREFS)
            + " | cut -d ' ' -f1)\" = " + shlex.quote(per_lens_expected)
            + "; test -z \"$(pidof " + PACKAGE + " || true)\""
            + "; chmod 600 " + shlex.quote(per_lens_stage)
            + "; mv " + shlex.quote(per_lens_stage) + " " + shlex.quote(PER_LENS_PREFS))
        subprocess.run(adb + [
            "shell", shlex.join(["run-as", PACKAGE, "sh", "-c", per_lens_script])],
            input=per_lens_after, check=True, timeout=40)
        assert device("run-as", PACKAGE, "cat", PER_LENS_PREFS) == per_lens_after
    require_idle()
    report = {"mode": args.mode, "version": args.version,
              "onlyKeys": sorted(KEYS), "previousSha256": expected,
              "currentSha256": hashlib.sha256(readback).hexdigest(),
              "baselineManifest": str(args.manifest), "verifiedCopy": str(preserved),
              "unchangedOtherPreferences": True, "appStopped": True,
              "cameraAudioIdle": True, "readbackVerified": True,
              "perLensRestored": per_lens_preserved is not None,
              "perLensVerifiedCopy": str(per_lens_preserved)
              if per_lens_preserved is not None else None}
    (args.output / "receipt.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
