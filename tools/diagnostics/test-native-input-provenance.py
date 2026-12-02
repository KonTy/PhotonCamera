import hashlib
import json
from pathlib import Path
import re
import unittest
import zipfile
from collections import Counter


REPOSITORY = Path(__file__).resolve().parents[2]
MANIFEST = REPOSITORY / "docs/evidence/camera-20261119-native-provenance.json"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def git_blob_sha1(path):
    data = path.read_bytes()
    header = f"blob {len(data)}\0".encode()
    return hashlib.sha1(header + data).hexdigest()


class NativeInputProvenanceTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.manifest = json.loads(MANIFEST.read_text())

    def test_repository_archive_inventory_is_exact_and_hash_bound(self):
        declared = self.manifest["repositoryArchives"]
        self.assertEqual(len(declared), 13)
        actual = sorted((REPOSITORY / "app/src/main/cpp").rglob("*.a"))
        self.assertEqual(
            sorted(REPOSITORY / row["path"] for row in declared), actual)
        for row in declared:
            with self.subTest(path=row["path"]):
                self.assertEqual(digest(REPOSITORY / row["path"]), row["sha256"])

    def test_cmake_pins_every_archive_hash_and_ndk_version_is_exact(self):
        gradle = (REPOSITORY / "app/build.gradle").read_text()
        cmake = (REPOSITORY / "app/src/main/cpp/CMakeLists.txt").read_text()
        self.assertIn(
            "ndkVersion '27.0.12077973'", gradle)
        for row in self.manifest["repositoryArchives"]:
            with self.subTest(path=row["path"]):
                self.assertIn(row["sha256"], cmake)
        for abi in ("arm64-v8a", "armeabi-v7a"):
            expected = self.manifest["consumer"]["arm64" if abi == "arm64-v8a"
                                               else abi]["openmpArchiveSha256"]
            self.assertIn(expected, cmake)

    def test_cmake_requires_exact_archive_hash_multiset(self):
        cmake = (REPOSITORY / "app/src/main/cpp/CMakeLists.txt").read_text()
        required = re.findall(
            r"require_native_file\s*\(\s*"
            r"(?:(?!require_native_file).)*?"
            r"\b([0-9a-f]{64})\b"
            r"(?=\s+\"[^\"]*\"\s*\))",
            cmake,
            re.DOTALL,
        )
        expected = [row["sha256"] for row in self.manifest["repositoryArchives"]]
        expected.extend(
            self.manifest["consumer"][abi]["openmpArchiveSha256"]
            for abi in ("arm64", "armeabi-v7a")
        )
        self.assertEqual(Counter(required), Counter(expected))

    def test_pinned_headers_remain_exact(self):
        for row in self.manifest["pinnedSourceHeaders"]:
            with self.subTest(path=row["path"]):
                self.assertEqual(digest(REPOSITORY / row["path"]), row["sha256"])

    def test_pinned_build_configuration_remains_exact(self):
        for path, expected in self.manifest["pinnedSourceFiles"].items():
            with self.subTest(path=path):
                self.assertEqual(digest(REPOSITORY / path), expected)

    def test_unresolved_producer_facts_are_not_success_shaped(self):
        self.assertEqual(self.manifest["status"],
                         "PARTIAL_SOURCE_HEADER_SNAPSHOT_VERIFIED_PROVENANCE")
        self.assertGreaterEqual(len(self.manifest["unresolved"]), 4)
        self.assertIn("HEADER SNAPSHOT BOUND", self.manifest["components"]["ncnn"][
            "sourceRevisionStatus"])
        self.assertIn("compiled glslang object provenance", self.manifest[
            "components"]["glslang"]["sourceRevisionStatus"])
        self.assertIn("PARTIAL", self.manifest["components"]["halide"][
            "sourceRevisionStatus"])

    def test_ncnn_non_generated_headers_match_exact_upstream_snapshot(self):
        verification = self.manifest["components"]["ncnn"]["headerVerification"]
        expected = verification["matchedHeaderBlobs"]
        generated = set(verification["generatedHeaders"])
        self.assertEqual(len(expected), 25)
        for abi in ("arm64-v8a", "armeabi-v7a"):
            directory = REPOSITORY / "app/src/main/cpp/ncnn" / abi / "include/ncnn"
            actual = {path.name for path in directory.glob("*.h")}
            self.assertEqual(actual - generated, set(expected))
            self.assertEqual(actual & generated, generated)
            for name, expected_hash in expected.items():
                with self.subTest(abi=abi, header=name):
                    self.assertEqual(git_blob_sha1(directory / name), expected_hash)

    def test_halide_runtime_headers_match_exact_upstream_snapshot(self):
        expected = self.manifest["components"]["halide"]["headerVerification"]
        directory = REPOSITORY / "app/src/main/cpp/halide/include"
        for name in ("HalideRuntime.h", "HalideBuffer.h"):
            with self.subTest(header=name):
                self.assertEqual(git_blob_sha1(directory / name), expected[name])

    def test_exact_component_licenses_are_packaged_in_source_assets(self):
        index = (REPOSITORY / "app/src/main/assets/third_party_native_notices.txt").read_text()
        for name in ("ncnn", "glslang", "halide"):
            component = self.manifest["components"][name]
            source = REPOSITORY / component["packagedLicenseSource"]
            with self.subTest(component=name):
                self.assertEqual(digest(source), component["licenseSha256"])
                self.assertIn(str(source.relative_to(
                    REPOSITORY / "app/src/main/assets")), index)

    def test_built_candidate_preserves_exact_component_license_assets(self):
        candidate = self.manifest["currentNativeBuild"]["noticePackaging"]
        apk = REPOSITORY / candidate["apk"]
        if not apk.exists():
            self.skipTest("off-device release candidate has not been built")
        self.assertEqual(digest(apk), candidate["sha256"])
        with zipfile.ZipFile(apk) as archive:
            for row in candidate["assets"]:
                with self.subTest(path=row["path"]):
                    data = archive.read(row["path"])
                    if "sha256" in row:
                        self.assertEqual(hashlib.sha256(data).hexdigest(), row["sha256"])


if __name__ == "__main__":
    unittest.main()
