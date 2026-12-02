import ast
import hashlib
import importlib.util
import os
from pathlib import Path
import tempfile
import subprocess
import sys
import re
import unittest

spec = importlib.util.spec_from_file_location(
    "cleanup", Path(__file__).with_name("cleanup-verified-camera-media.py"))
cleanup = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cleanup)


class VerifiedMediaCleanupTest(unittest.TestCase):
    def test_replaces_only_duplicate_name_and_retains_receipt_readability(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = [Path(directory) / name for name in ("capture.mp4", "preserved")]
            payload = b"original exact video data"
            source.write_bytes(payload)
            target.write_bytes(payload)
            cleanup.replace_copy(source, target, hashlib.sha256(payload).hexdigest(),
                                 cleanup.identity(source), cleanup.identity(target))
            self.assertTrue(source.is_symlink())
            self.assertEqual(source.read_bytes(), payload)
            self.assertEqual(target.read_bytes(), payload)

    def test_content_mismatch_preserves_both_files(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = [Path(directory) / name for name in ("capture.mp4", "preserved")]
            source.write_bytes(b"capture")
            target.write_bytes(b"another")
            with self.assertRaises(AssertionError):
                cleanup.replace_copy(
                    source, target, hashlib.sha256(b"capture").hexdigest(),
                    cleanup.identity(source), cleanup.identity(target))
            self.assertFalse(source.is_symlink())
            self.assertEqual(source.read_bytes(), b"capture")
            self.assertEqual(target.read_bytes(), b"another")

    def test_changed_source_is_not_replaced(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = [Path(directory) / name for name in ("capture.mp4", "preserved")]
            source.write_bytes(b"capture")
            target.write_bytes(b"capture")
            before = cleanup.identity(source)
            source.write_bytes(b"new writer's data")
            with self.assertRaises(AssertionError):
                cleanup.replace_copy(
                    source, target, hashlib.sha256(b"capture").hexdigest(),
                    before, cleanup.identity(target))
            self.assertEqual(source.read_bytes(), b"new writer's data")
            self.assertFalse(source.is_symlink())

    def test_hard_link_keeps_independent_preserved_name(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = [Path(directory) / name for name in ("capture.mp4", "preserved")]
            target.write_bytes(b"capture")
            source.hardlink_to(target)
            cleanup.replace_copy(
                source, target, hashlib.sha256(b"capture").hexdigest(),
                cleanup.identity(source), cleanup.identity(target))
            self.assertTrue(source.is_symlink())
            self.assertEqual(target.read_bytes(), b"capture")
            self.assertEqual(target.stat().st_nlink, 1)

    def test_open_reader_blocks_replacement(self):
        with tempfile.TemporaryDirectory() as directory:
            source, target = [Path(directory) / name for name in ("capture.mp4", "preserved")]
            source.write_bytes(b"capture")
            target.write_bytes(b"capture")
            child = subprocess.Popen(
                [sys.executable, "-c",
                 "import sys; f=open(sys.argv[1],'rb'); print('ready',flush=True); sys.stdin.read()",
                 str(source)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
            try:
                self.assertEqual(child.stdout.readline().strip(), "ready")
                with self.assertRaises(cleanup.ArtifactBusy):
                    cleanup.replace_copy(
                        source, target, hashlib.sha256(b"capture").hexdigest(),
                        cleanup.identity(source), cleanup.identity(target))
                self.assertFalse(source.is_symlink())
                self.assertEqual(source.read_bytes(), b"capture")
            finally:
                child.communicate("", timeout=5)


class PhoneCleanupArtifactIsolationTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.evidence = Path(directory.name)

    def rejected(self, script, options, message, exit_code=1):
        source = Path(__file__).with_name(script)
        result = subprocess.run([sys.executable, "-B", str(source), *options],
                                capture_output=True, text=True, timeout=10,
                                env=dict(os.environ,
                                         PHOTON_CAMERA_EVIDENCE_ROOT=str(self.evidence)))
        self.assertEqual(result.returncode, exit_code, result.stderr)
        self.assertIn(message, result.stderr)

    def test_new_cleanup_cannot_reuse_historical_first_deletion_recovery(self):
        out = self.evidence
        overrides = [
            ("--baseline", "/home/blin/PhotonCamera-user-data/new-cleanup-not-created"),
            ("--plan", str(out / "new-cleanup-plan-not-created.json")),
            ("--journal", str(out / "new-cleanup-journal-not-created.json")),
        ]
        for flag, value in overrides:
            with self.subTest(flag=flag):
                self.rejected("cleanup-phone-test-videos471.py",
                              ["--apply", "--resume", flag, value],
                              "Historical recovery is inert provenance", exit_code=2)

    def test_cleanup_rejects_journal_alias_and_outside_session_plan(self):
        out = self.evidence
        plan = out / "new-cleanup-plan-not-created.json"
        for options in (["--plan", str(plan), "--journal", str(plan)],
                        ["--plan", "/tmp/outside-session-cleanup-plan.json"]):
            with self.subTest(options=options):
                self.rejected("cleanup-phone-test-videos471.py", options,
                              "Cleanup plan and journal must be distinct session artifacts")

    def test_reconciliation_cannot_overwrite_a_cleanup_plan_or_journal(self):
        out = self.evidence
        for name in ("camera-sdr471-phone-cleanup-plan.json",
                     "camera-sdr471-phone-cleanup-journal.json"):
            with self.subTest(name=name):
                self.rejected("reconcile-phone-cleanup472.py",
                              ["--receipt", str(out / name)],
                              "Cleanup receipt must not overwrite the plan or journal")


class PhoneCleanupOutputSelectionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = Path(__file__).with_name("cleanup-phone-test-videos471.py")
        tree = ast.parse(source.read_text())
        nodes = [
            node for node in tree.body
            if isinstance(node, (ast.Assign, ast.FunctionDef))
            and (not isinstance(node, ast.FunctionDef)
                 or node.name == "eligible_cleanup_output")
        ]
        selected = []
        for node in nodes:
            names = [target.id for target in node.targets
                     if isinstance(target, ast.Name)] if isinstance(node, ast.Assign) else []
            if "REMOVABLE_SUFFIXES" in names or isinstance(node, ast.FunctionDef):
                selected.append(node)
        namespace = {"Path": Path}
        exec(compile(ast.Module(body=selected, type_ignores=[]),
                     str(source), "exec"), namespace)
        cls.eligible = staticmethod(namespace["eligible_cleanup_output"])

    def test_admitted_apv_companions_are_eligible_only_when_shared(self):
        for suffix in (".mp4", ".mcraw", ".flac", ".json", ".gcsv"):
            with self.subTest(suffix=suffix):
                path = "DCIM/PhotonCamera/Raw/run/" + (
                    "RAW_AV_SYNC" + suffix if suffix == ".json" else "output" + suffix)
                self.assertTrue(self.eligible({"scope": "shared", "path": path}))
                self.assertFalse(self.eligible({"scope": "private", "path": path}))

    def test_unrelated_capture_suffixes_remain_excluded(self):
        for suffix in (".jpg", ".dng", ".zip", ".txt"):
            with self.subTest(suffix=suffix):
                self.assertFalse(self.eligible({
                    "scope": "shared",
                    "path": "DCIM/PhotonCamera/Raw/output" + suffix}))


class PhoneCleanupForegroundAdmissionTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        source = Path(__file__).with_name("cleanup-phone-test-videos471.py")
        tree = ast.parse(source.read_text())
        function = next(node for node in tree.body
                        if isinstance(node, ast.FunctionDef)
                        and node.name == "idle_foreground")
        namespace = {"re": re}
        exec(compile(ast.Module(body=[function], type_ignores=[]),
                     str(source), "exec"), namespace)
        cls.idle = staticmethod(namespace["idle_foreground"])

    def test_launcher_and_exact_notification_shade_are_safe_when_process_is_absent(self):
        self.assertTrue(self.idle(
            "mResumedActivity=ActivityRecord{1 u0 com.android.launcher3/.Launcher}", ""))
        self.assertTrue(self.idle(
            "", "mCurrentFocus=Window{fe44f59 u0 NotificationShade}"))
        self.assertTrue(self.idle(
            "mCurrentFocus=Window{fe44f59 u0 NotificationShade}", ""))

    def test_other_foreground_apps_and_unqualified_systemui_are_rejected(self):
        self.assertFalse(self.idle(
            "mResumedActivity=ActivityRecord{1 u0 com.example.other/.Activity}", ""))
        self.assertFalse(self.idle(
            "", "mCurrentFocus=Window{1 u0 com.android.systemui/.SomeOtherSurface}"))


if __name__ == "__main__":
    unittest.main()
