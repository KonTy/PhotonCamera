import ast
import argparse
import contextlib
import io
import itertools
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import tempfile
import sys
import time
from types import SimpleNamespace
import unittest
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from operators import operator_paths
from operators.operator_paths import (
    OWNERSHIP_FILE_ENV,
    RESERVATION_DEADLINE_ENV,
    OperatorOwnershipLost,
    OperatorRunOwnership,
    run_owned_subprocess,
)
from record import acknowledge_preview_warning
import record as record_operator


class OperatorOwnershipBoundaryTest(unittest.TestCase):
    def test_parent_and_descendant_share_fail_closed_marker(self):
        with tempfile.TemporaryDirectory() as directory:
            now = [1_000_000_000]
            marker = Path(directory) / "operator-revoked.json"
            admitted = {
                OWNERSHIP_FILE_ENV: str(marker),
                RESERVATION_DEADLINE_ENV: str(now[0] + 60_000_000_000),
            }
            with patch.dict(os.environ, admitted, clear=True):
                parent = OperatorRunOwnership.from_environment(
                    clock=lambda: now[0])
            child_environment = parent.export_environment({})
            with patch.dict(os.environ, child_environment, clear=True):
                descendant = OperatorRunOwnership.from_environment(
                    clock=lambda: now[0])
            self.assertEqual(parent.marker, descendant.marker)
            self.assertEqual(
                parent.reservation_deadline_ns,
                descendant.reservation_deadline_ns)

            device = Mock(return_value="ok")
            self.assertEqual(
                descendant.run_device("active probe", device, "serial"),
                "ok")
            parent.revoke("operator handback")

            with self.assertRaises(OperatorOwnershipLost):
                descendant.run_device("post-handback probe", device, "serial")
            device.assert_called_once_with("serial")
            self.assertEqual(parent.receipt()["payload"]["reason"],
                             "operator handback")

    def test_expiry_between_commands_blocks_parent_cleanup_and_descendant_adb(self):
        with tempfile.TemporaryDirectory() as directory:
            now = [100_000_000_000]
            ownership = OperatorRunOwnership(
                Path(directory) / "operator-revoked.json",
                now[0] + 10_000_000_000, lambda: now[0])
            inherited = ownership.export_environment({})
            device = Mock(return_value="ok")
            self.assertEqual(
                ownership.run_device("authorized probe", device), "ok")

            now[0] = ownership.reservation_deadline_ns + 1
            with patch.object(operator_paths.subprocess, "Popen") as popen:
                with self.assertRaisesRegex(
                        OperatorOwnershipLost, "reservation expired"):
                    run_owned_subprocess(
                        ownership, ["adb", "shell", "input", "keyevent", "KEYCODE_HOME"],
                        operation="parent Home cleanup", timeout=30)
                popen.assert_not_called()

            with patch.dict(os.environ, inherited, clear=True):
                descendant = OperatorRunOwnership.from_environment()
            with self.assertRaisesRegex(
                    OperatorOwnershipLost, "ownership lost|reservation expired"):
                descendant.run_device("descendant probe", device)
            device.assert_called_once_with()

            source = Path(__file__).with_name("camera-ui.py")
            search_path = [str(source.parent), *sys.path]
            with patch.dict(os.environ, inherited, clear=True), \
                    patch.object(sys, "path", search_path), \
                    patch.object(subprocess, "Popen") as popen, \
                    patch.object(operator_paths.signal, "signal"):
                with self.assertRaises(RuntimeError):
                    runpy.run_path(str(source), run_name="camera-ui-expired")
                popen.assert_not_called()

    def test_inherited_chain_rejects_missing_or_invalid_reservation_bound(self):
        with tempfile.TemporaryDirectory() as directory:
            marker = Path(directory) / "operator-revoked.json"
            for environment in (
                    {OWNERSHIP_FILE_ENV: str(marker)},
                    {RESERVATION_DEADLINE_ENV: "10"},
                    {OWNERSHIP_FILE_ENV: str(marker),
                     RESERVATION_DEADLINE_ENV: "not-a-deadline"}):
                with self.subTest(environment=environment), \
                        patch.dict(os.environ, environment, clear=True):
                    with self.assertRaises(OperatorOwnershipLost):
                        OperatorRunOwnership.from_environment()

    def test_device_entrypoints_without_complete_external_admission_dispatch_nothing(self):
        operators = Path(__file__).resolve().parent
        repository = Path(__file__).resolve().parents[3]
        with tempfile.TemporaryDirectory() as directory:
            marker = Path(directory) / "external-revocation.json"
            admissions = (
                {},
                {OWNERSHIP_FILE_ENV: str(marker)},
                {RESERVATION_DEADLINE_ENV: str(time.time_ns() + 60_000_000_000)},
                {OWNERSHIP_FILE_ENV: "relative-marker.json",
                 RESERVATION_DEADLINE_ENV: str(time.time_ns() + 60_000_000_000)},
            )
            entrypoints = (
                ("camera-ui.py", ["camera-ui"]),
                ("run-camera-basics-sdr-matrix.py",
                 ["matrix", "--version", "27286"]),
                ("run-camera-color-bitrate-boundaries.py",
                 ["batch", "--version", "27286"]),
                ("run-internal-apv-control.py",
                 ["apv", "--version", "27286", "--input", "p210"]),
            )
            for admission_index, admission in enumerate(admissions):
                for entry_index, (name, argv) in enumerate(entrypoints):
                    output = Path(directory) / (
                        f"entry-{admission_index}-{entry_index}")
                    arguments = list(argv)
                    if name != "camera-ui.py":
                        arguments += ["--output", str(output)]
                    search_path = [str(operators), *sys.path]
                    with self.subTest(entrypoint=name, admission=admission), \
                            patch.dict(os.environ, admission, clear=True), \
                            patch.object(sys, "path", search_path), \
                            patch.object(sys, "argv", arguments), \
                            patch.object(
                                operator_paths.subprocess, "Popen") as popen:
                        with self.assertRaisesRegex(
                                RuntimeError, "externally admitted|ownership"):
                            runpy.run_path(
                                str(operators / name), run_name="admission-offline")
                        popen.assert_not_called()

            for admission_index, admission in enumerate(admissions):
                output = Path(directory) / f"record-{admission_index}"
                argv = [
                    "record", "--adb", "/offline/adb", "--serial", "serial",
                    "--ui-helper", str(operators / "camera-ui.py"),
                    "--output", str(output), "--expected-hud", "hud",
                ]
                with self.subTest(entrypoint="record.py", admission=admission), \
                        patch.dict(os.environ, admission, clear=True), \
                        patch.object(sys, "argv", argv), \
                        patch.object(
                            record_operator, "run_owned_subprocess") as child, \
                        patch.object(
                            operator_paths.subprocess, "Popen") as popen:
                    with self.assertRaisesRegex(
                            RuntimeError, "externally admitted|ownership"):
                        record_operator.main()
                    child.assert_not_called()
                    popen.assert_not_called()

    def test_apv_foreign_client_preflight_never_launches_or_cleans_up(self):
        operators = Path(__file__).resolve().parent
        source = operators / "run-internal-apv-control.py"
        with tempfile.TemporaryDirectory() as directory:
            marker = Path(directory) / "admitted-revocation.json"
            admission = {
                OWNERSHIP_FILE_ENV: str(marker),
                RESERVATION_DEADLINE_ENV: str(
                    time.time_ns() + 60_000_000_000),
            }
            process = Mock(pid=1234, returncode=0)
            process.communicate.side_effect = [
                ("versionCode=27286 ", ""),
                ("Active Camera Clients:\n"
                 "  Foreground Camera Client: "
                 "com.example.foreign/camera\n", ""),
            ]

            argv = [
                "apv", "--version", "27286", "--input", "p210",
                "--output", str(Path(directory) / "capture"),
            ]
            with patch.dict(os.environ, admission), \
                    patch.object(sys, "argv", argv), \
                    patch.object(sys, "path",
                                 [str(operators), *sys.path]), \
                    patch.object(
                        operator_paths.subprocess, "Popen",
                        return_value=process) as popen, \
                    patch.object(operator_paths.signal, "signal"):
                with self.assertRaises(AssertionError):
                    runpy.run_path(
                        str(source), run_name="apv-foreign-client-offline")

            calls = [call.args[0] for call in popen.call_args_list]
            self.assertEqual(2, len(calls))
            self.assertTrue(any("dumpsys package" in argument
                                for argument in calls[0]))
            self.assertTrue(any("media.camera" in argument
                                for argument in calls[1]))
            joined = "\n".join(" ".join(command) for command in calls)
            self.assertNotIn("am start", joined)
            self.assertNotIn("KEYCODE_HOME", joined)
            self.assertNotIn("camera-ui.py", joined)
            self.assertNotIn("record.py", joined)
            self.assertFalse(marker.exists())

    def test_dispatched_completion_after_expiry_revokes_without_killing_new_cleanup(self):
        with tempfile.TemporaryDirectory() as directory:
            now = [1_000_000_000]
            ownership = OperatorRunOwnership(
                Path(directory) / "operator-revoked.json",
                now[0] + 10_000_000_000, lambda: now[0])
            process = Mock(pid=1234, returncode=0)

            def completed(*, timeout):
                self.assertLessEqual(timeout, 10)
                now[0] = ownership.reservation_deadline_ns + 1
                return b"receipt", b""

            process.communicate.side_effect = completed
            with patch.object(
                    operator_paths.subprocess, "Popen",
                    return_value=process) as popen, \
                    patch.object(operator_paths.os, "killpg") as kill:
                with self.assertRaisesRegex(
                        OperatorOwnershipLost,
                        "expired after an already-dispatched.*completed"):
                    run_owned_subprocess(
                        ownership, ["adb", "shell", "dumpsys"],
                        operation="probe", timeout=30)
                popen.assert_called_once()
                kill.assert_not_called()

            with patch.object(operator_paths.subprocess, "Popen") as cleanup:
                with self.assertRaises(OperatorOwnershipLost):
                    run_owned_subprocess(
                        ownership, ["adb", "shell", "input"],
                        operation="new cleanup", timeout=30)
                cleanup.assert_not_called()

    def test_authorized_cleanup_starts_while_reservation_remains(self):
        with tempfile.TemporaryDirectory() as directory:
            now = [1_000_000_000]
            ownership = OperatorRunOwnership(
                Path(directory) / "operator-revoked.json",
                now[0] + 60_000_000_000, lambda: now[0])
            process = Mock(pid=1234, returncode=0)
            process.communicate.return_value = (b"home", b"")
            with patch.object(
                    operator_paths.subprocess, "Popen",
                    return_value=process) as popen:
                completed = run_owned_subprocess(
                    ownership, ["adb", "shell", "input", "keyevent", "KEYCODE_HOME"],
                    operation="authorized Home cleanup", timeout=30)
            self.assertEqual(0, completed.returncode)
            popen.assert_called_once()
            self.assertTrue(ownership.active)

    def test_owned_timeout_revokes_before_terminating_descendants(self):
        with tempfile.TemporaryDirectory() as directory:
            clock = lambda: 100_000_000_000
            ownership = OperatorRunOwnership(
                Path(directory) / "operator-revoked.json",
                160_000_000_000, clock)
            process = Mock(pid=1234, returncode=1)
            process.poll.return_value = None
            process.communicate.side_effect = subprocess.TimeoutExpired(
                ["child"], 10)

            def terminated(_pid, _signal):
                self.assertTrue(ownership.marker.is_file())

            with patch.object(operator_paths.subprocess, "Popen",
                              return_value=process), \
                    patch.object(operator_paths.os, "killpg",
                                 side_effect=terminated) as kill:
                with self.assertRaises(subprocess.TimeoutExpired):
                    run_owned_subprocess(
                        ownership, ["child"], operation="matrix child",
                        timeout=10)
            kill.assert_called_once()
            self.assertFalse(ownership.receipt()["ownershipActive"])
            device = Mock()
            with self.assertRaises(OperatorOwnershipLost):
                ownership.run_device("probe after deadline", device)
            device.assert_not_called()

    def test_revoked_camera_ui_launches_no_adb_process(self):
        with tempfile.TemporaryDirectory() as directory:
            marker = Path(directory) / "operator-revoked.json"
            marker.write_text('{"revoked": true}')
            source = Path(__file__).with_name("camera-ui.py")
            search_path = [str(source.parent), *sys.path]
            with patch.dict(os.environ, {
                    OWNERSHIP_FILE_ENV: str(marker),
                    RESERVATION_DEADLINE_ENV: str(time.time_ns() + 60_000_000_000),
            }), \
                    patch.object(sys, "path", search_path), \
                    patch.object(subprocess, "Popen") as popen, \
                    patch.object(operator_paths.signal, "signal"):
                with self.assertRaisesRegex(
                        RuntimeError, "ownership lost before UI dump"):
                    runpy.run_path(str(source), run_name="camera-ui-offline")
            popen.assert_not_called()

    def test_revoked_record_preflight_launches_no_device_or_ui_process(self):
        with tempfile.TemporaryDirectory() as directory:
            marker = Path(directory) / "operator-revoked.json"
            marker.write_text('{"revoked": true}')
            output = Path(directory) / "capture"
            argv = [
                "record", "--adb", "/offline/adb", "--serial", "serial",
                "--ui-helper", str(Path(directory) / "camera-ui.py"),
                "--output", str(output), "--expected-hud", "hud",
            ]
            with patch.dict(os.environ, {
                    OWNERSHIP_FILE_ENV: str(marker),
                    RESERVATION_DEADLINE_ENV: str(time.time_ns() + 60_000_000_000),
            }), \
                    patch.object(sys, "argv", argv), \
                    patch.object(operator_paths.signal, "signal"), \
                    patch.object(record_operator,
                                 "run_owned_subprocess") as process:
                with self.assertRaisesRegex(
                        OperatorOwnershipLost,
                        "ownership lost before child environment export"):
                    record_operator.main()
            process.assert_not_called()

    def test_nested_matrix_timeout_is_rethrown_after_revocation(self):
        source = Path(__file__).with_name(
            "run-camera-color-bitrate-boundaries.py")
        matrix = next(
            node for node in ast.parse(source.read_text()).body
            if isinstance(node, ast.FunctionDef) and node.name == "matrix")
        with tempfile.TemporaryDirectory() as directory:
            clock = lambda: 100_000_000_000
            ownership = OperatorRunOwnership(
                Path(directory) / "operator-revoked.json",
                160_000_000_000, clock)
            process = Mock(pid=4321, returncode=1)
            process.poll.return_value = None
            process.communicate.side_effect = subprocess.TimeoutExpired(
                ["matrix"], 20)
            namespace = dict(
                SOURCE_DIRECTORY=Path(__file__).parent,
                args=SimpleNamespace(
                    version=1, continuous_endurance_seconds=None),
                env={}, ownership=ownership,
                run_owned_subprocess=run_owned_subprocess,
                subprocess=subprocess)
            exec(compile(
                ast.Module(body=[matrix], type_ignores=[]),
                str(source), "exec"), namespace)
            with patch.object(operator_paths.subprocess, "Popen",
                              return_value=process), \
                    patch.object(operator_paths.os, "killpg") as kill:
                with self.assertRaises(subprocess.TimeoutExpired):
                    namespace["matrix"](Path(directory) / "matrix", [])
            kill.assert_called_once()
            self.assertFalse(ownership.receipt()["ownershipActive"])

    def test_revoked_parent_finalization_issues_no_device_cleanup(self):
        source = Path(__file__).with_name(
            "run-camera-color-bitrate-boundaries.py")
        outer, = [
            node for node in ast.parse(source.read_text()).body
            if isinstance(node, ast.Try)]
        home, device, matrix, stabilization = (Mock(), Mock(), Mock(), Mock())
        report = {}
        ownership = Mock(active=False)
        ownership.receipt.return_value = {
            "ownershipActive": False, "marker": "/revoked"}
        namespace = dict(
            report=report, ownership=ownership,
            args=SimpleNamespace(output=Path("/unused")),
            home=home, device=device, matrix=matrix,
            stabilization=stabilization, save=Mock(), print=Mock(),
            package="example.camera", subprocess=subprocess,
            OperatorOwnershipLost=OperatorOwnershipLost)
        exec(compile(
            ast.Module(body=outer.finalbody, type_ignores=[]),
            str(source), "exec"), namespace)
        home.assert_not_called()
        device.assert_not_called()
        matrix.assert_not_called()
        stabilization.assert_not_called()
        self.assertTrue(report["restorationPending"])
        namespace["save"].assert_called_once()


class WarningObservationTest(unittest.TestCase):
    def test_fn_warning_is_retained_and_acknowledged_once_before_observing_controls(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        function = next(node for node in tree.body
                        if isinstance(node, ast.FunctionDef) and node.name == "ui")
        warning = [{"resource-id": "com.particlesdevs.photoncamera:id/eight_k_preview_warning_hide",
                    "checked": "false"},
                   {"resource-id": "android:id/button1", "enabled": "true", "text": "OK"}]
        controls = [{"text": "Fn"}]
        with tempfile.TemporaryDirectory() as directory:
            namespace = {"subprocess": Mock(), "OUT": Path(directory), "ENV": {},
                         "args": SimpleNamespace(output=Path(directory)), "ui_sequence": 0,
                         "ast": ast, "PACKAGE": "com.particlesdevs.photoncamera", "tap": Mock(),
                         "acknowledge_preview_warning": acknowledge_preview_warning,
                         "ownership": Mock(active=True),
                         "run_owned_subprocess": Mock()}
            exec(compile(ast.Module(body=[function], type_ignores=[]), str(source), "exec"), namespace)
            namespace["run_owned_subprocess"].side_effect = [
                SimpleNamespace(stdout="\n".join(map(repr, rows)).encode())
                for rows in (warning, controls)]
            self.assertEqual(namespace["ui"](), controls)
            namespace["tap"].assert_called_once_with(warning[1])
            self.assertIn("eight_k_preview_warning_hide",
                          (Path(directory) / "ui-000.txt").read_text())
            self.assertIn("Fn", (Path(directory) / "ui-001.txt").read_text())
            namespace["run_owned_subprocess"].return_value = SimpleNamespace(
                stdout="\n".join(map(repr, warning)).encode())
            namespace["run_owned_subprocess"].side_effect = None
            with self.assertRaisesRegex(RuntimeError, "remained"):
                namespace["ui"]()
            self.assertEqual(namespace["tap"].call_count, 2)

class WarningPersistenceTest(unittest.TestCase):
    def namespace(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        functions = [node for node in ast.parse(source.read_text()).body
                     if isinstance(node, ast.FunctionDef)
                     and node.name in ("verify_preview_warning_persistence", "unique")]
        package = "com.particlesdevs.photoncamera"
        def dialog(checked):
            return [{"resource-id": package + ":id/eight_k_preview_warning_hide",
                     "checked": checked, "clickable": "true", "enabled": "true"},
                    {"text": "OK", "clickable": "true", "enabled": "true"},
                    {"text": "8K recording without live preview"},
                    {"text": "This mode pauses the preview while recording. Preview resumes after you stop. "
                             "The video keeps the selected resolution and color mode."}]
        namespace = {"PACKAGE": package, "re": re, "time": Mock(),
                     "ui": Mock(side_effect=[dialog("false"), dialog("true"), [], [],
                                             dialog("false"),
                                             [{"resource-id": package + ":id/shutter_button"}]]),
                     "warning_hidden_setting": Mock(side_effect=[False, True, True, False]),
                     "tap": Mock(), "choose": Mock(), "ensure_camera_ui": Mock(),
                     "lens": Mock(), "verify_failed_rates_absent": Mock(return_value=["30 fps"]),
                     "select_lab_preset": Mock(),
                     "acknowledge_preview_warning": Mock(return_value=True),
                     "report": {}, "save": Mock(), "ADB": ["adb", "-s", "serial"],
                     "subprocess": Mock(), "ownership": Mock(active=True),
                     "run_owned_subprocess": Mock()}
        namespace["run_owned_subprocess"].return_value = SimpleNamespace(
            returncode=1, stdout="", stderr="")
        pids = iter(("100", "101"))
        def device(*args):
            if args == ("pidof", package):
                return next(pids)
            if args == ("dumpsys", "media.camera"):
                return "Active Camera Clients:\n[]"
            if args == ("dumpsys", "media.audio_policy"):
                return "Inputs (0):\n"
            return ""
        namespace["device"] = Mock(side_effect=device)
        exec(compile(ast.Module(body=functions, type_ignores=[]), str(source), "exec"), namespace)
        return namespace, dialog

    def test_checkbox_resume_and_settings_reset_restore_original_suppression(self):
        namespace, _ = self.namespace()
        result = namespace["verify_preview_warning_persistence"]("HLG10")
        self.assertTrue(result["suppressedAcrossHomeResume"])
        self.assertTrue(result["coldProcessRestartTested"])
        self.assertNotEqual(result["beforeProcess"], result["afterProcess"])
        self.assertEqual([call.args for call in namespace["warning_hidden_setting"].call_args_list],
                         [(None,), (None,), (False,), (False,)])
        self.assertEqual([call.args for call in namespace["choose"].call_args_list],
                         [("Color", "HDR10 PQ"), ("Color", "HLG10")] * 2
                         + [("Frame rate", "30 fps"), ("Bit rate", "50 Mbit/s"),
                            ("Resolution", "7680x4320")])
        namespace["select_lab_preset"].assert_called_once_with(30, restoring=True)
        namespace["lens"].assert_called_once_with("3x")
        self.assertTrue(namespace["report"]["previewWarningSuppressionRestored"])

    def test_initial_suppression_is_not_overwritten_to_force_a_test(self):
        namespace, _ = self.namespace()
        namespace["warning_hidden_setting"] = Mock(return_value=True)
        with self.assertRaisesRegex(AssertionError, "already enabled"):
            namespace["verify_preview_warning_persistence"]("HLG10")
        namespace["choose"].assert_not_called()
        namespace["warning_hidden_setting"].assert_called_once_with(None)

    def test_completed_warning_evidence_survives_an_independent_sdr_observer_failure(self):
        namespace, _ = self.namespace()
        namespace["verify_failed_rates_absent"].side_effect = [
            ["24 fps", "30 fps", "240 fps"], RuntimeError("SDR observer failed")]
        evidence = {}
        with self.assertRaisesRegex(RuntimeError, "SDR observer failed"):
            namespace["verify_preview_warning_persistence"]("HLG10", evidence)
        self.assertTrue(evidence["coldProcessRestartTested"])
        self.assertTrue(evidence["settingsRestoresWarning"])
        self.assertNotIn("threeXSdr60Absent", evidence)
        self.assertFalse(evidence["recordingStartedByTrial"])
        self.assertTrue(namespace["report"]["previewWarningSuppressionRestored"])

    def test_background_process_that_cannot_retire_is_not_force_stopped(self):
        namespace, _ = self.namespace()
        namespace["run_owned_subprocess"].return_value = SimpleNamespace(
            returncode=0, stdout="100", stderr="")
        with self.assertRaisesRegex(RuntimeError, "no forced stop"):
            namespace["verify_preview_warning_persistence"]("HLG10")
        self.assertEqual(namespace["run_owned_subprocess"].call_count, 20)
        self.assertFalse(any("force-stop" in call.args
                             for call in namespace["device"].call_args_list))

    def test_observer_failure_unchecks_owned_dialog_and_restores_without_hiding_error(self):
        namespace, dialog = self.namespace()
        namespace["ui"] = Mock(side_effect=[dialog("false"), dialog("true"),
                                            RuntimeError("observer failed"),
                                            dialog("true"), dialog("false")])
        namespace["warning_hidden_setting"] = Mock(side_effect=[False, False])
        with self.assertRaisesRegex(RuntimeError, "observer failed"):
            namespace["verify_preview_warning_persistence"]("HLG10")
        self.assertTrue(namespace["report"]["previewWarningSuppressionRestored"])
        self.assertEqual(namespace["warning_hidden_setting"].call_args.args, (False,))

    def test_parent_restoration_uses_original_boolean_not_a_forced_false_default(self):
        source = Path(__file__).with_name("run-camera-color-bitrate-boundaries.py")
        function = next(node for node in ast.parse(source.read_text()).body
                        if isinstance(node, ast.FunctionDef) and node.name == "warning_restoration_options")
        namespace = {"Path": Path, "json": json}
        exec(compile(ast.Module(body=[function], type_ignores=[]), str(source), "exec"), namespace)
        self.assertEqual(namespace["warning_restoration_options"](
            {"previewWarningUiOnly": True, "cases": [{}]}), ["--restore-only"])
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "matrix.json"
            report = {"previewWarningUiOnly": True, "cases": [{"matrix": str(path)}]}
            for original in (True, False):
                path.write_text(json.dumps({"previewWarningSuppressionBefore": original}))
                self.assertEqual(namespace["warning_restoration_options"](report),
                                 ["--restore-only", "--restore-preview-warning-hidden",
                                  "true" if original else "false"])
            path.write_text('{"previewWarningSuppressionBefore": "false"}')
            with self.assertRaises(AssertionError):
                namespace["warning_restoration_options"](report)


class FnLossVisibilityTest(unittest.TestCase):
    def test_candidate_geometry_is_selected_after_its_dependent_bitrate_and_rate(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test) == "args.lab_preset_trial or args.slow_motion_trial"]
        selected = {"resolution": "7680x4320", "fps": "30 fps", "bitrate": 50}
        def choose(field, value):
            candidate = dict(selected)
            if field == "Resolution":
                candidate["resolution"] = value
            elif field == "Frame rate":
                candidate["fps"] = value
            elif field == "Bit rate":
                candidate["bitrate"] = int(value.split()[0])
            assert not (candidate["resolution"] == "1920x1080"
                        and candidate["fps"] == "30 fps" and candidate["bitrate"] == 200), \
                "Actual1080p30 admission disables200M; measured50fps is needed first"
            if candidate["resolution"] == "7680x4320":
                assert not (candidate["bitrate"] == 200 and candidate["fps"] == "30 fps"), \
                    "Known failed8K30/200M choice is hidden"
                assert not (candidate["bitrate"] == 50 and candidate["fps"] == "50 fps"), \
                    "Known failed8K50/50M choice is hidden"
            selected.update(candidate)
        namespace = dict(
            args=SimpleNamespace(lab_preset_trial=False, slow_motion_trial=False,
                                 recorder_only_current=False, verified_fn=True, format="hevc",
                                 verified_record_only_hdr=False, bitrate_mbps=200),
            label="3x", resolution="7680x4320", fps=50,
            color="Main10 SDR (input precision unknown)",
            lens=Mock(), ui=Mock(return_value=[]), choose=choose, close=Mock())
        exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
        self.assertEqual(selected, {"resolution": "7680x4320", "fps": "50 fps", "bitrate": 200})

    def test_two_hundred_thirty_and_sixty_failures_are_observed_only_on_new_exact_route(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_fn and args.version >= 27288")]
        for version, label, resolution, bitrate, color, expected in (
                (27288, "3x", "7680x4320", 200, "Main10 SDR (input precision unknown)", True),
                (27287, "3x", "7680x4320", 200, "Main10 SDR (input precision unknown)", False),
                (27288, "1x", "7680x4320", 200, "Main10 SDR (input precision unknown)", False),
                (27288, "3x", "3840x2160", 200, "Main10 SDR (input precision unknown)", False),
                (27288, "3x", "7680x4320", 100, "Main10 SDR (input precision unknown)", False),
                (27288, "3x", "7680x4320", 200, "SDR 8-bit", False)):
            observe = Mock(return_value=["24 fps", "50 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_fn=True, version=version,
                                                  bitrate_mbps=bitrate),
                             label=label, resolution=resolution, color=color, case={},
                             verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            if expected:
                observe.assert_called_once_with(("30 fps", "60 fps"))
                self.assertIn("failedThreeXSdr10EightK30And60AbsentFromWholeFnRow", namespace["case"])
            elif version < 27287 or label != "3x" or resolution != "7680x4320" or bitrate != 200 \
                    or color != "Main10 SDR (input precision unknown)":
                observe.assert_not_called()
            else:
                observe.assert_called_once_with(("60 fps",))

    def test_candidate_bitrate_is_selected_before_rate_with_bitrate_specific_exclusion(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test) == "args.lab_preset_trial or args.slow_motion_trial"]
        selected = {"bitrate": 50}
        calls = []
        def choose(field, value):
            calls.append((field, value))
            if field == "Bit rate":
                selected["bitrate"] = int(value.split()[0])
            if field == "Frame rate" and value == "60 fps" and selected["bitrate"] == 50:
                raise AssertionError("Known failed50M60fps choice remains hidden")
        namespace = dict(
            args=SimpleNamespace(lab_preset_trial=False, slow_motion_trial=False,
                                 recorder_only_current=False, verified_fn=True, format="hevc",
                                 verified_record_only_hdr=False, bitrate_mbps=100),
            label="3x", resolution="7680x4320", fps=60,
            color="Main10 SDR (input precision unknown)",
            lens=Mock(), ui=Mock(return_value=[]), choose=choose, close=Mock())
        exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
        self.assertLess(calls.index(("Bit rate", "100 Mbit/s")), calls.index(("Frame rate", "60 fps")))

    def test_two_hundred_sdr10_failure_row_is_verified_only_on_the_new_exact_route(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_fn and args.version >= 27287")]
        for version, label, resolution, bitrate, color, expected in (
                (27287, "3x", "7680x4320", 200, "Main10 SDR (input precision unknown)", True),
                (27286, "3x", "7680x4320", 200, "Main10 SDR (input precision unknown)", False),
                (27287, "1x", "7680x4320", 200, "Main10 SDR (input precision unknown)", False),
                (27287, "3x", "3840x2160", 200, "Main10 SDR (input precision unknown)", False),
                (27287, "3x", "7680x4320", 100, "Main10 SDR (input precision unknown)", False),
                (27287, "3x", "7680x4320", 200, "SDR 8-bit", False)):
            observe = Mock(return_value=["24 fps", "30 fps", "50 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_fn=True, version=version,
                                                  bitrate_mbps=bitrate),
                             label=label, resolution=resolution, color=color, case={},
                             verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            if expected:
                observe.assert_called_once_with(("60 fps",))
                self.assertEqual(namespace["case"]["failedThreeXSdr10EightK60AbsentFromWholeFnRow"],
                                 ["24 fps", "30 fps", "50 fps", "240 fps"])
            else:
                observe.assert_not_called()

    def test_sdr8_and_sdr10_failure_rows_remain_exact_after_sdr8_fifty_exclusions(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_fn and args.version >= 27286")]
        for label, color in itertools.product(("1x", "3x"),
                                             ("SDR 8-bit", "Main10 SDR (input precision unknown)")):
            observe = Mock(return_value=["24 fps", "30 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_fn=True, version=27286,
                                                  bitrate_mbps=50),
                             label=label, resolution="7680x4320", color=color, case={},
                             verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            observe.assert_called_once_with(("50 fps", "60 fps")
                                            if label == "3x" else ("50 fps",))
            self.assertIn("failedSdrEightKRatesAbsentFromWholeFnRow", namespace["case"])

    def test_new_sdr10_rows_hide_main50_and_three_x50_60_without_excluding_other_lenses(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_fn and args.version >= 27285")]
        for label in ("1x", "0.6x", "3x", "9.8x"):
            observe = Mock(return_value=["24 fps", "30 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_fn=True, version=27285,
                                                  bitrate_mbps=50),
                             label=label, resolution="7680x4320",
                             color="Main10 SDR (input precision unknown)", case={},
                             verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            if label in ("1x", "3x"):
                observe.assert_called_once_with(("50 fps", "60 fps")
                                                if label == "3x" else ("50 fps",))
                self.assertIn("failedSdr10EightKRatesAbsentFromWholeFnRow", namespace["case"])
            else:
                observe.assert_not_called()

    def test_sdr10_failure_observer_is_limited_to_exact_three_x_eight_k_fifty_megabit_route(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_fn and args.version >= 27284")]
        for version, label, resolution, bitrate, color, expected in (
                (27284, "3x", "7680x4320", 50, "Main10 SDR (input precision unknown)", True),
                (27283, "3x", "7680x4320", 50, "Main10 SDR (input precision unknown)", False),
                (27284, "1x", "7680x4320", 50, "Main10 SDR (input precision unknown)", False),
                (27284, "3x", "3840x2160", 50, "Main10 SDR (input precision unknown)", False),
                (27284, "3x", "7680x4320", 100, "Main10 SDR (input precision unknown)", False),
                (27284, "3x", "7680x4320", 50, "HLG10", False)):
            observe = Mock(return_value=["24 fps", "30 fps", "50 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_fn=True, version=version,
                                                  bitrate_mbps=bitrate),
                             label=label, resolution=resolution, color=color, case={},
                             verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            if expected:
                observe.assert_called_once_with(("60 fps",))
                self.assertIn("failedThreeXSdr10EightK60AbsentFromWholeFnRow",
                              namespace["case"])
            else:
                observe.assert_not_called()

    def test_hdr_rows_keep_passing50_and_exclude_failed60_on_each_exact_lens(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test).startswith(
                       "args.verified_record_only_hdr and args.version >= 27283")]
        for label, bitrate in itertools.product(("1x", "0.6x", "3x", "9.8x"), (50, 200)):
            observe = Mock(return_value=["24 fps", "30 fps", "240 fps"])
            namespace = dict(args=SimpleNamespace(verified_record_only_hdr=True, version=27288,
                                                  bitrate_mbps=bitrate),
                             label=label, case={}, verify_failed_rates_absent=observe, save=Mock())
            exec(compile(ast.Module(body=[branch], type_ignores=[]), str(source), "exec"), namespace)
            if bitrate == 50:
                observe.assert_called_once_with(("50 fps", "60 fps")
                                                if label in ("1x", "3x") else ("60 fps",))
                self.assertIn("failed8kHdrRatesAbsentFromWholeFnRow", namespace["case"])
            else:
                observe.assert_not_called()
                self.assertEqual(namespace["case"], {})

    def verify(self, pages):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        function = next(node for node in tree.body if isinstance(node, ast.FunctionDef)
                        and node.name == "verify_failed_rates_absent")
        tile = {"content-desc": "Frame rate: 30 fps"}
        namespace = {"re": re, "ui": Mock(side_effect=[[tile]] + [
            [{"text": label if label == "Auto" else label + " fps"}
             for label in page] for page in pages]),
            "tap": Mock(), "unique": Mock(), "scroll_fps_choices": Mock(), "close": Mock()}
        exec(compile(ast.Module(body=[function], type_ignores=[]), str(source), "exec"), namespace)
        return namespace

    def test_visibility_checks_both_ends_without_changing_selected_mode(self):
        pages = [("24", "25", "30"), ("90", "100", "120"), ("240",),
                 ("240",), ("100", "120"), ("25", "30"), ("24", "25")]
        namespace = self.verify(pages)
        seen = namespace["verify_failed_rates_absent"]()
        self.assertNotIn("50 fps", seen)
        self.assertNotIn("60 fps", seen)
        self.assertIn("24 fps", seen)
        self.assertIn("240 fps", seen)
        self.assertEqual(namespace["tap"].call_count, 1)
        self.assertEqual([call.args[1] for call in namespace["scroll_fps_choices"].call_args_list],
                         [True] * 3 + [False] * 3)
        namespace["close"].assert_called_once()

    def test_missing_end_or_offscreen_failed_choice_cannot_pass(self):
        for pages in ([("24", "30")] * 7,
                      [("24", "30")] * 6 + [("240", "60")]):
            with self.subTest(pages=pages), self.assertRaises(AssertionError):
                self.verify(pages)["verify_failed_rates_absent"]()

    def test_sdr_exclusion_covers_normal_and_lab_rows_without_hiding_fifty(self):
        for pages in ([("Auto", "24", "30")] * 7,
                      [("24", "25", "30", "50", "240")] * 7):
            namespace = self.verify(pages)
            seen = namespace["verify_failed_rates_absent"](("60 fps",), None)
            self.assertNotIn("60 fps", seen)
            self.assertIn("30 fps", seen)


class FpsViewportTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        names = {"Unsupported", "unique", "scroll_fps_choices", "choose"}
        definitions = [node for node in tree.body
                       if isinstance(node, (ast.FunctionDef, ast.ClassDef))
                       and node.name in names]
        self.namespace = {"re": re}
        exec(compile(ast.Module(body=definitions, type_ignores=[]),
                     str(source), "exec"), self.namespace)
        self.namespace.update(ui=Mock(), tap=Mock(), device=Mock())
        self.tile = self.row("Frame rate", "[100,200][400,300]")
        self.tile["content-desc"] = "Frame rate: 30 fps"
        self.visible = [self.row("30 fps", "[100,100][200,200]"),
                        self.row("50 fps", "[200,100][300,200]"),
                        self.row("240 fps", "[300,100][400,200]")]
        self.target = self.row("25 fps", "[200,100][300,200]")

    @staticmethod
    def row(text, bounds):
        return {"text": text, "bounds": bounds, "clickable": "true", "enabled": "true"}

    def choose(self, menus, value="25 fps"):
        self.namespace["ui"].side_effect = [[self.tile]] + menus
        self.namespace["choose"]("Frame rate", value)

    def test_selects_offscreen_fps_after_scrolling_only_the_option_row(self):
        self.choose([self.visible, [self.target]])
        self.namespace["device"].assert_called_once_with(
            "input", "swipe", "340", "150", "160", "150", "450")
        self.assertEqual(self.namespace["tap"].call_args.args, (self.target,))

    def test_visible_fps_does_not_scroll(self):
        self.choose([self.visible], "50 fps")
        self.namespace["device"].assert_not_called()
        self.assertEqual(self.namespace["tap"].call_args.args, (self.visible[1],))

    def test_disabled_scrolled_target_is_not_tapped(self):
        self.target["enabled"] = "false"
        with self.assertRaises(self.namespace["Unsupported"]):
            self.choose([self.visible, [self.target]])
        self.namespace["tap"].assert_called_once_with(self.tile)

    def test_missing_target_fails_after_bounded_scrolls(self):
        with self.assertRaises(AssertionError):
            self.choose([self.visible] * 4)
        self.assertEqual(self.namespace["device"].call_count, 3)
        self.namespace["tap"].assert_called_once_with(self.tile)

    def test_ambiguous_option_rows_cannot_generate_a_gesture(self):
        self.visible[1]["bounds"] = "[200,300][300,400]"
        with self.assertRaises(AssertionError):
            self.choose([self.visible])
        self.namespace["device"].assert_not_called()


class RecorderOnlyHdrTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        definitions = [node for node in tree.body if isinstance(node, ast.FunctionDef)
                       and node.name in ("set_lab_recorder_only_hdr", "set_settings_switch")]
        self.namespace = {"re": re, "PACKAGE": "example.camera"}
        exec(compile(ast.Module(body=definitions, type_ignores=[]),
                     str(source), "exec"), self.namespace)
        self.title = {"bounds": "[10,10][180,40]", "clickable": "false",
                      "text": "Experimental recorder-only HDR (preview freezes)"}
        self.parent = {"bounds": "[0,0][300,80]", "clickable": "true", "enabled": "true"}
        self.widget = {"bounds": "[220,10][290,60]", "clickable": "false",
                       "enabled": "true", "checked": "false",
                       "resource-id": "example.camera:id/switchWidget"}
        self.namespace.update(settings_label=Mock(return_value=self.title),
                              ui=Mock(), tap=Mock(), scroll_rows=Mock())

    def rows(self, checked="false"):
        return [self.title, self.parent, dict(self.widget, checked=checked)]

    def test_toggles_only_owned_switch_and_verifies_readback(self):
        self.namespace["ui"].side_effect = [self.rows(), self.rows("true")]
        self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["tap"].assert_called_once_with(self.parent)

    def test_already_selected_switch_is_not_toggled_off(self):
        self.namespace["ui"].return_value = self.rows("true")
        self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["tap"].assert_not_called()

    def test_generalized_capture_caption_selects_the_same_owned_switch(self):
        self.title["text"] = "Experimental recorder-only capture (preview freezes)"
        self.namespace["ui"].side_effect = [self.rows(), self.rows("true")]
        self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["tap"].assert_called_once_with(self.parent)

    def test_conflicting_old_and_new_captions_are_not_silently_selected(self):
        duplicate = dict(self.title, text="Experimental recorder-only capture (preview freezes)")
        self.namespace["ui"].return_value = self.rows() + [duplicate]
        with self.assertRaises(AssertionError):
            self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["tap"].assert_not_called()

    def test_reads_original_stabilization_without_mutating_it(self):
        self.title["text"] = "Optical stabilization (OIS)"
        self.namespace["ui"].return_value = self.rows("true")
        self.assertTrue(self.namespace["set_settings_switch"](self.title["text"], None))
        self.namespace["tap"].assert_not_called()

    def test_stabilization_off_control_uses_its_own_switch_and_retains_original_value(self):
        self.title["text"] = "Optical stabilization (OIS)"
        self.namespace["ui"].side_effect = [self.rows("true"), self.rows("false")]
        self.assertTrue(self.namespace["set_settings_switch"](self.title["text"], False))
        self.namespace["tap"].assert_called_once_with(self.parent)

    def test_unchanged_readback_fails_instead_of_claiming_recorder_only(self):
        self.namespace["ui"].return_value = self.rows()
        with self.assertRaises(AssertionError):
            self.namespace["set_lab_recorder_only_hdr"](True)

    def test_ambiguous_switch_is_not_touched(self):
        self.namespace["ui"].return_value = self.rows() + [self.widget]
        with self.assertRaises(AssertionError):
            self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["tap"].assert_not_called()

    def test_clipped_title_scrolls_until_its_own_switch_is_visible(self):
        clipped = [
            dict(self.title, bounds="[196,3056][1174,3084]"),
            dict(self.parent, bounds="[0,3028][1440,3084]"),
        ]
        self.namespace["ui"].side_effect = [
            clipped, self.rows(), self.rows("true")]
        self.namespace["set_lab_recorder_only_hdr"](True)
        self.namespace["scroll_rows"].assert_called_once_with(
            clipped, "recycler_view", True)
        self.namespace["tap"].assert_called_once_with(self.parent)

    def test_inaccessible_switch_fails_after_bounded_scrolls_without_tapping(self):
        self.namespace["ui"].return_value = [self.title, self.parent]
        with self.assertRaisesRegex(RuntimeError, "bounded viewport"):
            self.namespace["set_lab_recorder_only_hdr"](True)
        self.assertEqual(self.namespace["scroll_rows"].call_count, 6)
        self.namespace["tap"].assert_not_called()


class CameraUiRecoveryTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        definition, = [node for node in tree.body if isinstance(node, ast.FunctionDef)
                       and node.name == "ensure_camera_ui"]
        self.namespace = {"PACKAGE": "example.camera", "ui": Mock(), "device": Mock()}
        exec(compile(ast.Module(body=[definition], type_ignores=[]),
                     str(source), "exec"), self.namespace)

    def test_retires_owned_settings_before_camera_operation(self):
        self.namespace["ui"].side_effect = [
            [{"resource-id": "example.camera:id/settings_toolbar"}],
            [{"resource-id": "example.camera:id/shutter_button"}]]
        self.namespace["ensure_camera_ui"]()
        self.namespace["device"].assert_called_once_with("input", "keyevent", "KEYCODE_BACK")

    def test_foreign_ui_is_not_dismissed(self):
        self.namespace["ui"].return_value = [{"resource-id": "another.app:id/button"}]
        with self.assertRaises(RuntimeError):
            self.namespace["ensure_camera_ui"]()
        self.namespace["device"].assert_not_called()


class EncoderOnlyPresetTest(unittest.TestCase):
    def test_appended_preset_is_found_by_bounded_forward_scroll_after_backward_search(self):
        for regular in (False, True):
            with self.subTest(regular=regular):
                self.assert_bounded_preset(regular)

    def assert_bounded_preset(self, regular):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        definition, = [node for node in ast.parse(source.read_text()).body
                       if isinstance(node, ast.FunctionDef) and node.name == "select_lab_preset"]
        caption = ("Slow-motion " + ("regular-session " if regular else "")
                   + "recorder-only trial: 720p240 / AVC / silent 30fps playback"
                   " (preview freezes)")
        button = {"resource-id": "example.camera:id/settings_button"}
        dialog = {"text": "Some other preset"}
        target = {"text": caption, "bounds": "[0,100][400,200]", "enabled": "true"}
        namespace = dict(
            re=re, PACKAGE="example.camera", device=Mock(), tap=Mock(),
            unique=Mock(return_value=button), scroll_rows=Mock(),
            settings_label=Mock(return_value={"bounds": "[0,0][400,80]"}),
            args=SimpleNamespace(bitrate_mbps=15, lab_color="sdr8", lab_record_only_hdr=False),
            ui=Mock(side_effect=[[button], [], [dialog]] + [[dialog]] * 6
                    + [[target], [{"text": caption}],
                       [{"resource-id": "example.camera:id/capture_fn_button"}]]))
        exec(compile(ast.Module(body=[definition], type_ignores=[]),
                     str(source), "exec"), namespace)
        namespace["select_lab_preset"](240, resolution="1280x720", slow_motion=True,
                                       recorder_only=True, regular_session=regular)
        self.assertEqual([call.args[2] for call in namespace["scroll_rows"].call_args_list],
                         [False] * 6 + [True])
        namespace["device"].assert_any_call("input", "tap", "200", "150")

    def test_encoder_only_preset_cannot_be_used_as_an_ordinary_or_restore_route(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        definition, = [node for node in ast.parse(source.read_text()).body
                       if isinstance(node, ast.FunctionDef) and node.name == "select_lab_preset"]
        namespace = {"ui": Mock()}
        exec(compile(ast.Module(body=[definition], type_ignores=[]),
                     str(source), "exec"), namespace)
        for options in ({}, {"slow_motion": True, "restoring": True}):
            with self.assertRaises(AssertionError):
                namespace["select_lab_preset"](240, recorder_only=True, **options)
        namespace["ui"].assert_not_called()


class CaptureReceiptRetentionTest(unittest.TestCase):
    def test_regular_receipt_scope_is_not_mislabeled_as_chs_or_rate_qualified(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        block, = [node for node in ast.parse(source.read_text()).body
                  if isinstance(node, ast.If) and ast.unparse(node.test) == "args.lab_preset_trial"
                  and isinstance(node.body[0], ast.Assign)
                  and ast.unparse(node.body[0].targets[0]) == "report['scope']"]
        for regular, mode in ((False, "CHS240"), (True, "REGULAR240")):
            report = {}
            namespace = dict(report=report, args=SimpleNamespace(
                lab_preset_trial=False, slow_motion_trial=True,
                slow_motion_regular_session=regular, verified_fn=False))
            exec(compile(ast.Module(body=[block], type_ignores=[]), str(source), "exec"), namespace)
            self.assertIn(mode, report["scope"])
            self.assertIn("SENSOR_RATE_NOT_ASSUMED", report["scope"])

    def test_regular_route_rejects_chs_or_untyped_encoder_only_evidence(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        block, = [node for node in ast.walk(ast.parse(source.read_text()))
                  if isinstance(node, ast.If)
                  and ast.unparse(node.test) == "args.slow_motion_recorder_only"]
        for kind, expected in ((" type=CHS", False), ("", False), (" type=REGULAR", True)):
            with self.subTest(kind=kind), tempfile.TemporaryDirectory() as directory:
                path = Path(directory)
                (path / "logcat.txt").write_text(
                    "slow-motion encoder-only session outputs=1" + kind
                    + "\n;preview_during_record=false;record_only_capture=true")
                case = {}
                namespace = dict(args=SimpleNamespace(slow_motion_recorder_only=True,
                                                     slow_motion_regular_session=True),
                                 capture_dir=path, case=case, save=Mock())
                compiled = compile(ast.Module(body=[block], type_ignores=[]), str(source), "exec")
                if expected:
                    exec(compiled, namespace)
                else:
                    with self.assertRaisesRegex(AssertionError, "regular slow-motion graph"):
                        exec(compiled, namespace)
                self.assertEqual(case["configurationRegularSlowMotion"], expected)
                self.assertTrue(case["configurationEncoderOnly"])

    def test_encoder_only_receipt_requires_both_owned_graph_and_preview_off_evidence(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        block, = [node for node in ast.walk(ast.parse(source.read_text()))
                  if isinstance(node, ast.If)
                  and ast.unparse(node.test) == "args.slow_motion_recorder_only"]
        graph = "slow-motion encoder-only session outputs=1"
        flags = ";preview_during_record=false;record_only_capture=true"
        for log, expected in ((graph + "\n" + flags, True), (graph, False),
                              (flags, False), (graph + "\n;record_only_hdr=true", False)):
            with self.subTest(log=log), tempfile.TemporaryDirectory() as directory:
                path = Path(directory)
                (path / "logcat.txt").write_text(log)
                case = {}
                namespace = dict(args=SimpleNamespace(slow_motion_recorder_only=True,
                                                     slow_motion_regular_session=False),
                                 capture_dir=path, case=case, save=Mock())
                compiled = compile(ast.Module(body=[block], type_ignores=[]), str(source), "exec")
                if expected:
                    exec(compiled, namespace)
                else:
                    with self.assertRaisesRegex(AssertionError, "encoder-only graph"):
                        exec(compiled, namespace)
                self.assertEqual(case["configurationEncoderOnly"], expected)
                namespace["save"].assert_called_once()

    def test_failed_capture_keeps_original_output_receipt_before_raising(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        for node in ast.walk(tree):
            body = getattr(node, "body", None)
            if not isinstance(body, list):
                continue
            starts = [i for i, item in enumerate(body) if isinstance(item, ast.Assign)
                      and any(ast.unparse(target) == "case['captureExit']" for target in item.targets)]
            if starts:
                start, = starts
                end, = [i for i in range(start, len(body)) if isinstance(body[i], ast.Assign)
                        and any(isinstance(target, ast.Name) and target.id == "camera_id"
                                for target in body[i].targets)]
                block = ast.Module(body=body[start:end], type_ignores=[])
                break
        else:
            self.fail("Capture result boundary missing")
        original = {"result": "INCOMPLETE", "newOutputs": [{"bytes": 0, "sha256": "retained"}]}
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / "capture.json").write_text(json.dumps(original))
            case = {}
            save = Mock()
            namespace = dict(json=json, capture_dir=path, case=case, save=save,
                             args=SimpleNamespace(slow_motion_stabilization_off=False,
                                                  slow_motion_recorder_only=False,
                                                  slow_motion_regular_session=False),
                             capture=SimpleNamespace(returncode=1), name="failed-HDR")
            with self.assertRaisesRegex(RuntimeError, "actual capture failure"):
                exec(compile(block, str(source), "exec"), namespace)
            self.assertEqual(original, case["capture"])
            self.assertEqual("CAPTURE_FAILED", case["result"])
            save.assert_called_once()


class ColorRateRosterTest(unittest.TestCase):
    def test_endurance_options_reach_child_and_owned_recorder_without_changing_the_case(self):
        scope = self.roster([
            "--version", "27286", "--verified-8k-main10-fps", "60", "--colors", "sdr10",
            "--verified-8k-bitrate-mbps", "200", "--sustained-8k", "--sample-resources",
            "--color-cell", "1x", "sdr10", "--continuous-endurance-seconds", "61"])
        parent = Path(__file__).with_name("run-camera-color-bitrate-boundaries.py")
        tree = ast.parse(parent.read_text())
        route = next(node for node in ast.walk(tree) if isinstance(node, ast.Assign)
                     and ast.unparse(node.targets[0]) == "route"
                     and isinstance(node.value, ast.IfExp))
        invoke = next(node for node in ast.walk(tree) if isinstance(node, ast.Assign)
                      and ast.unparse(node.targets[0]) == "code"
                      and isinstance(node.value, ast.Call) and ast.unparse(node.value.func) == "matrix")
        scope.update(case=scope["cases"][0], target=Path("/unused/case"), matrix=Mock(return_value=0))
        exec(compile(ast.Module(body=[route, invoke], type_ignores=[]), str(parent), "exec"), scope)
        options = scope["matrix"].call_args.args[1]
        child = parent.with_name("run-camera-basics-sdr-matrix.py")
        nodes = ast.parse(child.read_text()).body
        start = next(i for i, node in enumerate(nodes) if isinstance(node, ast.Assign)
                     and ast.unparse(node.targets[0]) == "parser")
        end = next(i for i, node in enumerate(nodes) if isinstance(node, ast.Expr)
                   and isinstance(node.value, ast.Call)
                   and ast.unparse(node.value.func) == "args.output.mkdir")
        namespace = dict(argparse=argparse, Path=Path)
        with patch("sys.argv", ["matrix", "--version", "27286", "--output", "/unused"] + options):
            exec(compile(ast.Module(body=nodes[start:end], type_ignores=[]),
                         str(child), "exec"), namespace)
        self.assertEqual(namespace["args"].case, [["1x", "7680x4320", "60"]])
        self.assertTrue(namespace["args"].endurance_until_limit)
        self.assertTrue(namespace["args"].sample_resources)
        capture = next(node for node in ast.walk(ast.Module(body=nodes, type_ignores=[]))
                       if isinstance(node, ast.Call)
                       and ast.unparse(node.func) == "run_owned_subprocess"
                       and any(isinstance(value, ast.Constant)
                               and value.value == "tools/video-lab/record.py" for value in ast.walk(node)))
        owned = Mock()
        namespace.update(
            subprocess=Mock(), ADB=["adb", "-s", "serial"], ENV={},
            OUT=Path("/observer"), capture_dir=Path("/capture"),
            hud="actual verified HUD", ownership=Mock(active=True),
            run_owned_subprocess=owned)
        exec(compile(ast.fix_missing_locations(
                         ast.Module(body=[ast.Expr(value=capture)], type_ignores=[])),
                     str(child), "exec"), namespace)
        command = owned.call_args.args[1]
        self.assertIn("--endurance-until-limit", command)
        self.assertIn("--sample-resources", command)
        self.assertEqual(command[command.index("--seconds") + 1], "61")
        self.assertGreater(namespace["capture_timeout"], 61 + 3600 + 1800)

    def test_continuous_endurance_keeps_one_demonstrated_extreme_and_an_explicit_cap(self):
        options = ["--version", "27286", "--verified-8k-main10-fps", "60",
                   "--colors", "sdr10", "--verified-8k-bitrate-mbps", "200",
                   "--sustained-8k", "--sample-resources", "--color-cell", "1x", "sdr10",
                   "--continuous-endurance-seconds", "3600"]
        scope = self.roster(options)
        self.assertEqual(scope["seconds"], 3600)
        self.assertEqual(len(scope["cases"]), 1)
        self.assertEqual(scope["cases"][0],
                         dict(lens="1x", color="sdr10", requestedBitrateMbps=200,
                              resolution="7680x4320", requestedFps=60, status="PENDING"))
        for extra in (
                ["--continuous-endurance-seconds", "60"],
                ["--continuous-endurance-seconds", "3601"],
                ["--version", "27285"],
                ["--verified-8k-bitrate-mbps", "50"],
                ["--verified-8k-main10-fps", "50"]):
            with self.subTest(extra=extra), self.assertRaises(SystemExit):
                self.roster(options + extra)
        for lens in ("3x", "0.6x"):
            with self.subTest(lens=lens), self.assertRaises(SystemExit):
                self.roster(options + ["--color-cell", lens, "sdr10"])
        for omitted in ("--sample-resources", "--sustained-8k"):
            with self.subTest(omitted=omitted), self.assertRaises(SystemExit):
                self.roster([option for option in options if option != omitted])

    def test_baseline_record_count_matches_verified_manifest_after_authorized_cleanup(self):
        source = Path(__file__).with_name("run-camera-color-bitrate-boundaries.py")
        nodes = ast.parse(source.read_text()).body
        start = next(i for i, node in enumerate(nodes)
                     if isinstance(node, ast.Assert)
                     and ast.unparse(node.test).startswith("baseline['version'] =="))
        end = next(i for i, node in enumerate(nodes[start:], start)
                   if isinstance(node, ast.Assign)
                   and isinstance(node.targets[0], ast.Name) and node.targets[0].id == "bitrates")
        block = compile(ast.Module(body=nodes[start:end], type_ignores=[]), str(source), "exec")
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "manifest.json"
            manifest = dict(readback_and_device_bookends_verified=True, device="serial",
                            package="camera", records=[{}, {}])
            path.write_text(json.dumps(manifest))
            baseline = dict(version=27286, dataRecords=2, independentReadback=True,
                            previousMediaUnchanged=True, homeCameraAudioIdle=True, manifest=str(path))
            namespace = dict(baseline=baseline, args=SimpleNamespace(version=27286),
                             json=json, Path=Path, adb=["adb", "-s", "serial"], package="camera")
            exec(block, namespace)
            for key, value in (("dataRecords", 0), ("dataRecords", 3), ("version", 27285)):
                with self.subTest(key=key, value=value), self.assertRaises(AssertionError):
                    exec(block, dict(namespace, baseline=dict(baseline, **{key: value})))

    def test_main10_endpoint_retry_is_bounded_to_explicit_three_x_cell(self):
        scope = self.roster(["--verified-8k-main10-fps", "60", "--colors", "sdr10",
                             "--verified-8k-bitrate-mbps", "200", "--sustained-8k",
                             "--sample-resources", "--color-cell", "3x", "sdr10"])
        self.assertEqual(len(scope["cases"]), 1)
        self.assertEqual(scope["cases"][0]["lens"], "3x")
        self.assertEqual(scope["cases"][0]["requestedBitrateMbps"], 200)
        self.assertEqual(scope["seconds"], 60)

    def test_fn_bitrate_endpoint_preserves_route_and_rejects_scope_expansion(self):
        scope = self.roster(["--verified-8k60", "--colors", "sdr8", "--sustained-8k",
                             "--verified-8k-bitrate-mbps", "200", "--sample-resources"])
        self.assertFalse(scope["lab_trial"])
        self.assertEqual({(c["lens"], c["requestedFps"], c["requestedBitrateMbps"])
                          for c in scope["cases"]},
                         {(lens, 60, 200) for lens in ("1x", "0.6x", "9.8x")})
        for options in (
                ["--sample-resources"],
                ["--verified-8k-bitrate-mbps", "200"],
                ["--lab-8k-fps", "60", "--verified-8k-bitrate-mbps", "200"],
                ["--verified-8k50-hdr", "--version", "27286", "--verified-record-only-hdr",
                 "--colors", "hlg10", "--verified-8k-bitrate-mbps", "200"]):
            with self.subTest(options=options), self.assertRaises(SystemExit):
                self.roster(options)

    def test_sdr8_thirty_fifty_fn_routes_keep_all_rear_lenses_and_exact_sustained_request(self):
        for fps in (30, 50):
            scope = self.roster(["--verified-8k-sdr8-fps", str(fps), "--colors", "sdr8",
                                 "--sustained-8k"])
            self.assertFalse(scope["lab_trial"])
            self.assertEqual(scope["seconds"], 60)
            self.assertEqual({(c["lens"], c["color"], c["requestedFps"],
                               c["resolution"], c["requestedBitrateMbps"])
                              for c in scope["cases"]},
                             {(lens, "sdr8", fps, "7680x4320", 50)
                              for lens in ("1x", "0.6x", "3x", "9.8x")})
        for options in (
                ["--verified-8k-sdr8-fps", "60", "--colors", "sdr8"],
                ["--verified-8k-sdr8-fps", "50", "--colors", "sdr10"],
                ["--verified-8k-sdr8-fps", "50", "--verified-8k60", "--colors", "sdr8"]):
            with self.assertRaises(SystemExit):
                self.roster(options)

    def roster(self, options):
        source = Path(__file__).with_name("run-camera-color-bitrate-boundaries.py")
        tree = ast.parse(source.read_text())
        first = next(i for i, node in enumerate(tree.body)
                     if isinstance(node, ast.Assign) and isinstance(node.targets[0], ast.Name)
                     and node.targets[0].id == "parser")
        last = next(i for i, node in enumerate(tree.body)
                    if isinstance(node, ast.Expr) and isinstance(node.value, ast.Call)
                    and ast.unparse(node.value.func) == "args.output.mkdir")
        assignments = {"eight_k", "bitrates", "lenses", "seconds", "cases"}
        body = tree.body[first:last] + [
            node for node in tree.body if isinstance(node, ast.Assign)
            and isinstance(node.targets[0], ast.Name)
            and node.targets[0].id in assignments]
        namespace = dict(argparse=argparse, itertools=itertools, Path=Path)
        with patch("sys.argv", ["operator", "--output", "/unused"] + options):
            with contextlib.redirect_stderr(io.StringIO()):
                exec(compile(ast.Module(body=body, type_ignores=[]),
                             str(source), "exec"), namespace)
        return namespace

    def test_exact_unadvertised_color_roster_covers_all_seventy_two_cells(self):
        cells = set()
        for fps, resolution in itertools.product(
                (25, 50), ("1280x720", "1920x1080", "3840x2160")):
            scope = self.roster(["--lab-fps", str(fps), "--lab-resolution", resolution])
            self.assertTrue(scope["lab_trial"])
            self.assertEqual(len(scope["cases"]), 12)
            for case in scope["cases"]:
                self.assertEqual(case["requestedBitrateMbps"], 50)
                self.assertEqual(case["requestedFps"], fps)
                self.assertEqual(case["resolution"], resolution)
                cells.add((case["lens"], case["color"], resolution, fps))
        self.assertEqual(len(cells), 72)

    def test_recorder_only_four_k_hdr_bitrate_alternative_keeps_exact_request(self):
        for bitrate in (50, 200):
            scope = self.roster([
                "--lab-fps", "60", "--lab-resolution", "3840x2160",
                "--lab-bitrate-mbps", str(bitrate), "--lab-record-only-hdr",
                "--colors", "hlg10", "hdr10"])
            self.assertTrue(scope["args"].lab_record_only_hdr)
            self.assertEqual(len(scope["cases"]), 8)
            self.assertEqual({c["requestedBitrateMbps"] for c in scope["cases"]}, {bitrate})

    def test_normal_fn_color_roster_keeps_all_seventy_two_exact_cells_without_lab_trial(self):
        cells = set()
        for fps, resolution in itertools.product(
                (25, 50), ("1280x720", "1920x1080", "3840x2160")):
            scope = self.roster(["--verified-color-fps", str(fps),
                                 "--verified-color-resolution", resolution])
            self.assertFalse(scope["lab_trial"])
            self.assertEqual(len(scope["cases"]), 12)
            for case in scope["cases"]:
                self.assertEqual(case["requestedBitrateMbps"], 50)
                self.assertEqual(case["requestedFps"], fps)
                self.assertEqual(case["resolution"], resolution)
                cells.add((case["lens"], case["color"], resolution, fps))
        self.assertEqual(len(cells), 72)

    def test_normal_fn_color_arguments_cannot_be_ambiguous_or_become_forced_trials(self):
        base = ["--verified-color-fps", "25", "--verified-color-resolution", "1920x1080"]
        for options in (
                ["--verified-color-fps", "25"],
                ["--verified-color-resolution", "1920x1080"],
                ["--verified-color-fps", "240", "--verified-color-resolution", "1280x720"],
                base + ["--lab-fps", "25", "--lab-resolution", "1920x1080"],
                base + ["--lab-bitrate-mbps", "200"],
                base + ["--lab-record-only-hdr"],
                base + ["--colors", "sdr8"]):
            with self.subTest(options=options), self.assertRaises(SystemExit):
                self.roster(options)

    def test_deferred_color_remainder_keeps_only_the_six_unattempted_cells(self):
        remaining = [("3x", "hlg10"), ("9.8x", "hlg10")] + [
            (lens, "hdr10") for lens in ("1x", "0.6x", "3x", "9.8x")]
        options = ["--lab-fps", "25", "--lab-resolution", "1920x1080"]
        for lens, color in remaining:
            options += ["--color-cell", lens, color]
        scope = self.roster(options)
        self.assertEqual(len(scope["cases"]), 6)
        self.assertEqual({(case["lens"], case["color"]) for case in scope["cases"]},
                         set(remaining))
        self.assertEqual({(case["resolution"], case["requestedFps"], case["requestedBitrateMbps"])
                          for case in scope["cases"]}, {("1920x1080", 25, 50)})

    def test_color_subsets_cannot_expand_to_slow_motion_or_ambiguous_cells(self):
        base = ["--lab-fps", "25", "--lab-resolution", "1920x1080"]
        for options in (
                ["--color-cell", "1x", "hlg10"],
                ["--slow-motion-resolution", "1280x720", "--colors", "sdr8",
                 "--color-cell", "1x", "sdr8"],
                base + ["--color-cell", "1x", "hlg10", "--color-cell", "1x", "hlg10"],
                base + ["--color-cell", "front", "hlg10"],
                base + ["--colors", "sdr10", "--color-cell", "1x", "hlg10"]):
            with self.subTest(options=options), self.assertRaises(SystemExit):
                self.roster(options)

    def test_ambiguous_or_unsupported_trials_fail_before_device_access(self):
        for options in (
                ["--lab-fps", "25"],
                ["--lab-resolution", "1920x1080"],
                ["--lab-bitrate-mbps", "200"],
                ["--lab-fps", "60", "--lab-resolution", "1280x720"],
                ["--lab-fps", "560", "--lab-resolution", "1280x720", "--colors", "sdr10"],
                ["--lab-fps", "50", "--lab-resolution", "3840x2160",
                 "--lab-record-only-hdr", "--colors", "sdr10"]):
            with self.subTest(options=options), self.assertRaises(SystemExit) as failure:
                self.roster(options)
            self.assertEqual(failure.exception.code, 2)

    def test_existing_eight_k_trial_roster_remains_unchanged(self):
        scope = self.roster(["--lab-8k-fps", "50", "--colors", "sdr10"])
        self.assertEqual(len(scope["cases"]), 4)
        self.assertEqual(
            {(c["resolution"], c["requestedFps"], c["requestedBitrateMbps"], c["color"])
             for c in scope["cases"]}, {("7680x4320", 50, 50, "sdr10")})

    def test_sustained_eight_k_keeps_exact_route_and_only_extends_duration(self):
        for fps in (30, 50, 60):
            base = ["--lab-8k-fps", str(fps), "--lab-record-only-hdr",
                    "--colors", "hlg10", "hdr10"]
            short = self.roster(base)
            sustained = self.roster(base + ["--sustained-8k"])
            self.assertEqual(short["seconds"], 3)
            self.assertEqual(sustained["seconds"], 60)
            self.assertEqual(sustained["cases"], short["cases"])
            self.assertEqual(len(sustained["cases"]), 8)

    def test_sustained_eight_k_cannot_expand_lower_or_high_speed_scope(self):
        for options in ([], ["--endurance"],
                        ["--lab-fps", "60", "--lab-resolution", "3840x2160"],
                        ["--slow-motion-resolution", "1280x720", "--colors", "sdr8"]):
            with self.subTest(options=options), self.assertRaises(SystemExit):
                self.roster(options + ["--sustained-8k"])

    def test_sustained_hdr50_fn_roster_is_only_four_measured_routes(self):
        base = ["--version", "27282", "--verified-8k50-hdr",
                "--verified-record-only-hdr", "--colors", "hlg10", "hdr10"]
        scope = self.roster(base + ["--sustained-8k"])
        self.assertFalse(scope["lab_trial"])
        self.assertEqual(scope["seconds"], 60)
        self.assertEqual({(c["lens"], c["color"], c["requestedFps"],
                           c["resolution"], c["requestedBitrateMbps"])
                          for c in scope["cases"]},
                         {(lens, color, 50, "7680x4320", 50)
                          for lens in ("0.6x", "9.8x") for color in ("hlg10", "hdr10")})
        for extra in (["--color-cell", "3x", "hlg10"], ["--version", "27281"],
                      ["--colors", "sdr10"]):
            with self.subTest(extra=extra), self.assertRaises(SystemExit):
                self.roster(base + extra)

    def test_exact_eight_k_subset_does_not_replay_other_lenses_or_colors(self):
        scope = self.roster(["--verified-8k30-colors", "--verified-record-only-hdr",
                             "--colors", "hlg10", "--sustained-8k",
                             "--color-cell", "1x", "hlg10"])
        self.assertEqual(len(scope["cases"]), 1)
        self.assertEqual(scope["seconds"], 60)
        self.assertEqual(scope["cases"][0],
                         {"lens": "1x", "color": "hlg10", "requestedBitrateMbps": 50,
                          "resolution": "7680x4320", "requestedFps": 30, "status": "PENDING"})

    def test_warning_only_ui_route_requires_reset_support_and_one_exact_cell(self):
        options = ["--version", "27281", "--verified-8k30-colors",
                   "--verified-record-only-hdr", "--colors", "hlg10",
                   "--color-cell", "1x", "hlg10", "--preview-warning-ui-only"]
        self.assertEqual(len(self.roster(options)["cases"]), 1)
        for extra in (["--sustained-8k"], ["--version", "27280"],
                      ["--color-cell", "3x", "hlg10"]):
            with self.subTest(extra=extra), self.assertRaises(SystemExit):
                self.roster(options + extra)

    def test_silent_slow_motion_roster_is_exact240_on_all_four_rear_lenses(self):
        for resolution in ("1280x720", "1920x1080"):
            scope = self.roster(["--slow-motion-resolution", resolution, "--colors", "sdr8"])
            self.assertFalse(scope["lab_trial"])
            self.assertEqual(len(scope["cases"]), 4)
            self.assertEqual({(c["resolution"], c["requestedFps"], c["requestedBitrateMbps"])
                              for c in scope["cases"]}, {(resolution, 240, 15)})
            self.assertEqual({c["lens"] for c in scope["cases"]}, {"1x", "0.6x", "3x", "9.8x"})
        with self.assertRaises(SystemExit):
            self.roster(["--slow-motion-resolution", "1280x720", "--colors", "sdr10"])

    def test_stabilization_control_cannot_expand_or_change_the_slow_motion_roster(self):
        scope = self.roster(["--slow-motion-resolution", "1280x720",
                             "--colors", "sdr8", "--stabilization-off"])
        self.assertTrue(scope["args"].stabilization_off)
        self.assertEqual(len(scope["cases"]), 4)
        self.assertEqual({(c["resolution"], c["requestedFps"]) for c in scope["cases"]},
                         {("1280x720", 240)})
        with self.assertRaises(SystemExit):
            self.roster(["--stabilization-off"])

    def test_encoder_only_flag_keeps_exact_rear240_roster_and_requires_slow_motion(self):
        scope = self.roster(["--slow-motion-resolution", "1280x720", "--colors", "sdr8",
                             "--slow-motion-recorder-only", "--stabilization-off"])
        self.assertTrue(scope["args"].slow_motion_recorder_only)
        self.assertEqual({(case["lens"], case["resolution"], case["requestedFps"])
                          for case in scope["cases"]},
                         {(lens, "1280x720", 240) for lens in ("1x", "0.6x", "3x", "9.8x")})
        with self.assertRaises(SystemExit):
            self.roster(["--slow-motion-recorder-only"])

    def test_regular_slow_motion_keeps_four_rear240_cases_and_requires_encoder_only(self):
        for resolution in ("1280x720", "1920x1080"):
            scope = self.roster(["--slow-motion-resolution", resolution, "--colors", "sdr8",
                                 "--slow-motion-recorder-only", "--slow-motion-regular-session"])
            self.assertTrue(scope["args"].slow_motion_regular_session)
            self.assertEqual({(case["lens"], case["resolution"], case["requestedFps"])
                              for case in scope["cases"]},
                             {(lens, resolution, 240) for lens in ("1x", "0.6x", "3x", "9.8x")})
        for options in ([], ["--slow-motion-resolution", "1280x720", "--colors", "sdr8"]):
            with self.assertRaises(SystemExit):
                self.roster(["--slow-motion-regular-session"] + options)

    def test_slow_motion_remainder_keeps_only_the_exact_unattempted_rear_lenses(self):
        base = ["--slow-motion-resolution", "1280x720", "--colors", "sdr8",
                "--stabilization-off"]
        scope = self.roster(base + ["--slow-motion-lens", "3x", "--slow-motion-lens", "9.8x"])
        self.assertEqual([case["lens"] for case in scope["cases"]], ["3x", "9.8x"])
        for options in (["--slow-motion-lens", "3x"],
                        base + ["--slow-motion-lens", "3x", "--slow-motion-lens", "3x"]):
            with self.assertRaises(SystemExit):
                self.roster(options)

    def test_higher_rate_main10_fn_roster_keeps_color_and_all_rear_lenses(self):
        for fps in (50, 60):
            scope = self.roster(["--verified-8k-main10-fps", str(fps), "--colors", "sdr10"])
            self.assertFalse(scope["lab_trial"])
            self.assertEqual(len(scope["cases"]), 4)
            self.assertEqual(
                {(c["resolution"], c["requestedFps"], c["color"]) for c in scope["cases"]},
                {("7680x4320", fps, "sdr10")})

    def test_explicit_forced_240_and_560_roster_retains_all_twenty_four_targets(self):
        targets = set()
        for fps, resolution in itertools.product(
                (240, 560), ("1280x720", "1920x1080", "3840x2160")):
            scope = self.roster([
                "--lab-fps", str(fps), "--lab-resolution", resolution, "--colors", "sdr8"])
            self.assertTrue(scope["lab_trial"])
            self.assertEqual(len(scope["cases"]), 4)
            for case in scope["cases"]:
                self.assertEqual(case["requestedFps"], fps)
                self.assertEqual(case["resolution"], resolution)
                self.assertEqual(case["color"], "sdr8")
                targets.add((case["lens"], resolution, fps))
        self.assertEqual(len(targets), 24)


class SlowMotionTrialArgumentsTest(unittest.TestCase):
    def parse(self, *options):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        tree = ast.parse(source.read_text())
        first = next(i for i, node in enumerate(tree.body)
                     if isinstance(node, ast.Assign) and isinstance(node.targets[0], ast.Name)
                     and node.targets[0].id == "parser")
        last = next(i for i, node in enumerate(tree.body)
                    if isinstance(node, ast.Expr) and isinstance(node.value, ast.Call)
                    and ast.unparse(node.value.func) == "args.output.mkdir")
        namespace = dict(argparse=argparse, itertools=itertools, Path=Path)
        with patch("sys.argv", ["operator", "--output", "/unused"] + list(options)):
            with contextlib.redirect_stderr(io.StringIO()):
                exec(compile(ast.Module(body=tree.body[first:last], type_ignores=[]),
                             str(source), "exec"), namespace)
        return namespace["args"]

    def test_recorder_only_fn50_cannot_expand_past_measured_lenses_bitrate_or_version(self):
        base = ["--verified-fn", "--verified-record-only-hdr", "--color-matrix",
                "--color", "hlg10", "--version", "27282", "--bitrate-mbps", "50"]
        for lens in ("0.6x", "9.8x"):
            self.assertTrue(self.parse(*base, "--case", lens, "7680x4320", "50").verified_fn)
        for lens, extra in (("1x", []), ("3x", []),
                            ("0.6x", ["--version", "27281"]),
                            ("9.8x", ["--bitrate-mbps", "100"])):
            with self.subTest(lens=lens, extra=extra), self.assertRaises(SystemExit):
                self.parse(*base, "--case", lens, "7680x4320", "50", *extra)

    def test_explicit_slow_motion_keeps_exact240_and_avc_at_both_bounded_sizes(self):
        for resolution in ("1280x720", "1920x1080"):
            args = self.parse("--slow-motion-trial", "--format", "avc",
                              "--bitrate-mbps", "15", "--case", "1x", resolution, "240")
            self.assertTrue(args.slow_motion_trial)
            self.assertFalse(args.lab_preset_trial)
            self.assertEqual(args.case, [["1x", resolution, "240"]])

    def test_per_lens_controls_are_explicit_and_cannot_affect_ordinary_routes(self):
        args = self.parse("--slow-motion-trial", "--slow-motion-stabilization-off",
                          "--format", "avc", "--bitrate-mbps", "15",
                          "--case", "0.6x", "1280x720", "240")
        self.assertTrue(args.slow_motion_stabilization_off)
        with self.assertRaises(SystemExit):
            self.parse("--slow-motion-stabilization-off")

    def test_encoder_only_capture_requires_the_existing_explicit_avc_slow_route(self):
        args = self.parse("--slow-motion-trial", "--slow-motion-recorder-only",
                          "--format", "avc", "--bitrate-mbps", "15",
                          "--case", "1x", "1280x720", "240")
        self.assertTrue(args.slow_motion_recorder_only)
        for options in ([], ["--lab-preset-trial"], ["--restore-only"]):
            with self.assertRaises(SystemExit):
                self.parse("--slow-motion-recorder-only", *options)

    def test_regular_session_requires_both_explicit_slow_motion_and_encoder_only(self):
        base = ["--slow-motion-trial", "--format", "avc", "--bitrate-mbps", "15",
                "--case", "1x", "1280x720", "240"]
        args = self.parse(*base, "--slow-motion-recorder-only", "--slow-motion-regular-session")
        self.assertTrue(args.slow_motion_regular_session)
        for options in ([], base, ["--slow-motion-recorder-only"]):
            with self.assertRaises(SystemExit):
                self.parse(*options, "--slow-motion-regular-session")

    def test_ungated_rates_and_ambiguous_audio_or_codec_routes_cannot_reach_the_device(self):
        base = ["--slow-motion-trial", "--format", "avc", "--bitrate-mbps", "15"]
        for resolution, fps in (("1280x720", "480"), ("1920x1080", "520"),
                                ("1280x720", "560"), ("3840x2160", "240")):
            with self.assertRaises(SystemExit):
                self.parse(*base, "--case", "1x", resolution, fps)
        for extra in (["--format", "hevc"], ["--lab-preset-trial"], ["--color-matrix"]):
            with self.assertRaises(SystemExit):
                self.parse(*base, "--case", "1x", "1280x720", "240", *extra)


class StabilizationRestorationTest(unittest.TestCase):
    def restore(self, original):
        source = Path(__file__).with_name("run-camera-color-bitrate-boundaries.py")
        tree = ast.parse(source.read_text())
        outer, = [node for node in tree.body
                  if isinstance(node, ast.Try)]
        helper = next(node for node in tree.body if isinstance(node, ast.FunctionDef)
                      and node.name == "warning_restoration_options")
        report = {} if original is None else {"stabilizationBefore": original}
        namespace = dict(
            report=report, args=SimpleNamespace(output=Path("/unused")),
            home=Mock(), device=Mock(), matrix=Mock(return_value=1),
            stabilization=Mock(side_effect=[None, original]), save=Mock(), print=Mock(),
            package="example.camera", ownership=Mock(active=True),
            subprocess=subprocess, OperatorOwnershipLost=OperatorOwnershipLost)
        block = compile(ast.Module(body=[helper] + outer.finalbody, type_ignores=[]), str(source), "exec")
        with self.assertRaisesRegex(AssertionError, "Normal all-rear settings restoration failed"):
            exec(block, namespace)
        return namespace

    def test_normal_restoration_failure_still_restores_exact_original_stabilization(self):
        original = {"eis": False, "ois": True}
        namespace = self.restore(original)
        calls = namespace["stabilization"].call_args_list
        self.assertEqual(len(calls), 2)
        self.assertEqual(calls[0].kwargs, original)
        self.assertEqual(calls[1].kwargs, {})
        self.assertTrue(namespace["report"]["originalStabilizationRestored"])
        self.assertTrue(namespace["report"]["homeCameraAudioIdle"])
        namespace["save"].assert_called_once()

    def test_no_journal_never_invents_original_values(self):
        namespace = self.restore(None)
        namespace["stabilization"].assert_not_called()
        self.assertTrue(namespace["report"]["homeCameraAudioIdle"])

class PerLensEisTest(unittest.TestCase):
    def setUp(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        definitions = [node for node in ast.parse(source.read_text()).body
                       if isinstance(node, ast.FunctionDef)
                       and node.name in ("eis_state", "restore_slow_motion_stabilization")]
        self.namespace = dict(close=Mock(), tap=Mock(), unique=Mock(), ui=Mock(),
                              choose=Mock(), ensure_camera_ui=Mock(), lens=Mock(), report={},
                              device=Mock(), print=Mock(), PACKAGE="example.camera",
                              ownership=Mock(active=True))
        exec(compile(ast.Module(body=definitions, type_ignores=[]), str(source), "exec"),
             self.namespace)

    def rows(self, enabled):
        return [{"content-desc": "Stabilization: EIS " + ("on" if enabled else "off")}]

    def test_read_does_not_change_the_selected_lens_setting(self):
        self.namespace["ui"].side_effect = [[], self.rows(False)]
        self.assertFalse(self.namespace["eis_state"]())
        self.namespace["choose"].assert_not_called()

    def test_off_is_applied_and_verified_after_each_lens_selection(self):
        self.namespace["ui"].side_effect = [[], self.rows(True), [], self.rows(False)]
        self.assertTrue(self.namespace["eis_state"](False))
        self.namespace["choose"].assert_called_once_with("Stabilization", "EIS off")
        self.namespace["ui"].side_effect = [[], self.rows(True), [], self.rows(True)]
        with self.assertRaisesRegex(AssertionError, "readback failed"):
            self.namespace["eis_state"](False)

    def test_restoration_selects_the_journaled_lens_and_keeps_original_off(self):
        self.namespace["report"] = {"stabilizationBefore": {"lens": "3x", "eis": False}}
        self.namespace["eis_state"] = Mock(side_effect=[True, False])
        self.namespace["restore_slow_motion_stabilization"]()
        self.namespace["lens"].assert_called_once_with("3x")
        self.assertEqual([call.args for call in self.namespace["eis_state"].call_args_list],
                         [(False,), ()])
        self.assertTrue(self.namespace["report"]["originalStabilizationRestored"])

    def test_restoration_returns_from_home_before_accessing_owned_camera_controls(self):
        events = []
        self.namespace["report"] = {"stabilizationBefore": {"lens": "0.6x", "eis": True}}
        self.namespace["device"].side_effect = lambda *args: events.append(args) or ""
        self.namespace["ensure_camera_ui"].side_effect = lambda: events.append(("owned-ui",))
        self.namespace["eis_state"] = Mock(side_effect=[False, True])
        self.namespace["restore_slow_motion_stabilization"]()
        self.assertEqual(events, [
            ("input", "keyevent", "KEYCODE_WAKEUP"),
            ("am", "start", "-W", "-n", "example.camera/.ui.SplashActivity"),
            ("owned-ui",)])


class VerifiedColorEntryTest(unittest.TestCase):
    def test_measured_color_is_selected_before_its_dependent_frame_rate(self):
        source = Path(__file__).with_name("run-camera-basics-sdr-matrix.py")
        branch, = [node for node in ast.walk(ast.parse(source.read_text()))
                   if isinstance(node, ast.If)
                   and ast.unparse(node.test) == "not args.recorder_only_current"]
        start = next(i for i, node in enumerate(branch.body)
                     if isinstance(node, ast.If)
                     and ast.unparse(node.test) ==
                     "not args.verified_fn or args.verified_record_only_hdr")
        block = compile(ast.Module(body=branch.body[start:], type_ignores=[]),
                        str(source), "exec")
        for verified in (True, False):
            choose = Mock()
            namespace = dict(args=SimpleNamespace(verified_fn=verified, bitrate_mbps=50,
                                                  verified_record_only_hdr=False),
                             resolution="7680x4320", fps=60,
                             color="Main10 SDR (input precision unknown)",
                             choose=choose, close=Mock())
            exec(block, namespace)
            fields = [call.args[0] for call in choose.call_args_list]
            self.assertEqual(fields,
                             ["Color", "Bit rate", "Resolution", "Frame rate"] if verified
                             else ["Resolution", "Frame rate", "Color", "Bit rate"])


if __name__ == "__main__":
    unittest.main()
