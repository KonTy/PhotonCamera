#!/usr/bin/env python3
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
GRADLEW = ROOT / "gradlew"
VERSION = ROOT / "app" / "version.properties"
EXPECTED_ERROR = "rejects injected signing configuration"


class UnsignedVerificationGuardTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.version_hash = hashlib.sha256(VERSION.read_bytes()).hexdigest()

    @classmethod
    def tearDownClass(cls):
        actual = hashlib.sha256(VERSION.read_bytes()).hexdigest()
        if actual != cls.version_hash:
            raise AssertionError("version.properties changed during unsigned guard tests")

    def run_gradle(self, name, *arguments, environment=None):
        completed = subprocess.run(
            [str(GRADLEW), *arguments, "--dry-run", "--console=plain"],
            cwd=ROOT,
            env=environment,
            text=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            timeout=120,
            check=False,
        )
        self.assertNotEqual(completed.returncode, 0, name)
        self.assertIn(EXPECTED_ERROR, completed.stdout, completed.stdout)

    def test_command_project_property_is_rejected(self):
        self.run_gradle(
            "command project property",
            ":app:packageDebug",
            "-PcameraUnsignedVerification=true",
            "-Pandroid.injected.signing.store.file=/not-used",
        )

    def test_environment_project_property_is_rejected(self):
        environment = os.environ.copy()
        environment["ORG_GRADLE_PROJECT_android.injected.signing.store.file"] = "/not-used"
        self.run_gradle(
            "environment project property",
            ":app:packageDebug",
            "-PcameraUnsignedVerification=true",
            environment=environment,
        )

    def test_jvm_project_property_is_rejected(self):
        self.run_gradle(
            "JVM project property",
            "-Dorg.gradle.project.android.injected.signing.store.file=/not-used",
            ":app:packageDebug",
            "-PcameraUnsignedVerification=true",
        )

    def test_user_gradle_properties_project_property_is_rejected(self):
        with tempfile.TemporaryDirectory(prefix="photon-gradle-properties-") as directory:
            gradle_home = Path(directory)
            (gradle_home / "gradle.properties").write_text(
                "android.injected.signing.store.file=/not-used\n",
                encoding="utf-8",
            )
            system_home = Path.home() / ".gradle"
            (gradle_home / "caches").symlink_to(system_home / "caches", target_is_directory=True)
            (gradle_home / "wrapper").symlink_to(system_home / "wrapper", target_is_directory=True)
            environment = os.environ.copy()
            environment["GRADLE_USER_HOME"] = str(gradle_home)
            self.run_gradle(
                "user gradle.properties project property",
                ":app:packageDebug",
                "-PcameraUnsignedVerification=true",
                environment=environment,
            )

    def test_assembly_and_release_task_graphs_are_rejected(self):
        for task in (":app:assembleDebug", ":app:assembleRelease", ":app:packageRelease"):
            with self.subTest(task=task):
                completed = subprocess.run(
                    [
                        str(GRADLEW),
                        task,
                        "-PcameraUnsignedVerification=true",
                        "--dry-run",
                        "--console=plain",
                    ],
                    cwd=ROOT,
                    text=True,
                    stdout=subprocess.PIPE,
                    stderr=subprocess.STDOUT,
                    timeout=120,
                    check=False,
                )
                self.assertNotEqual(completed.returncode, 0)
                self.assertIn(
                    "allows only :app:packageDebug",
                    completed.stdout,
                    completed.stdout,
                )


if __name__ == "__main__":
    unittest.main()
