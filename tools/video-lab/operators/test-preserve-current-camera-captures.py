import ast
import errno
import hashlib
import os
from pathlib import Path
import shutil
import tempfile
import unittest


SOURCE = Path(__file__).with_name("preserve-current-camera-captures.py")
tree = ast.parse(SOURCE.read_text())
functions = [
    node for node in tree.body
    if isinstance(node, ast.FunctionDef)
    and node.name in ("hash_file", "materialize_capture_object")
]
namespace = {
    "errno": errno,
    "hashlib": hashlib,
    "os": os,
    "Path": Path,
    "shutil": shutil,
    "tempfile": tempfile,
}
exec(compile(ast.Module(body=functions, type_ignores=[]), str(SOURCE), "exec"), namespace)
materialize = namespace["materialize_capture_object"]


class CaptureObjectMaterializationTest(unittest.TestCase):
    def test_same_filesystem_uses_a_hard_link_and_preserves_original(self):
        with tempfile.TemporaryDirectory() as directory:
            original = Path(directory) / "capture.mp4"
            target = Path(directory) / "objects" / "digest"
            target.parent.mkdir()
            original.write_bytes(b"capture")
            digest = hashlib.sha256(original.read_bytes()).hexdigest()

            self.assertEqual(materialize(original, target, digest), "hard-link")
            self.assertEqual(os.stat(original).st_ino, os.stat(target).st_ino)
            self.assertEqual(original.read_bytes(), b"capture")

    def test_cross_filesystem_uses_an_atomic_verified_copy(self):
        with tempfile.TemporaryDirectory() as directory:
            original = Path(directory) / "capture.mp4"
            target = Path(directory) / "objects" / "digest"
            target.parent.mkdir()
            original.write_bytes(b"capture")
            digest = hashlib.sha256(original.read_bytes()).hexdigest()
            real_link = os.link

            def linker(source, destination):
                if Path(source) == original:
                    raise OSError(errno.EXDEV, "cross-device link")
                real_link(source, destination)

            self.assertEqual(materialize(original, target, digest, linker), "verified-copy")
            self.assertNotEqual(os.stat(original).st_ino, os.stat(target).st_ino)
            self.assertEqual(target.read_bytes(), b"capture")
            self.assertEqual(list(target.parent.glob(target.name + ".copying-*")), [])

    def test_hash_mismatch_removes_pending_copy_without_creating_target(self):
        with tempfile.TemporaryDirectory() as directory:
            original = Path(directory) / "capture.mp4"
            target = Path(directory) / "objects" / "digest"
            target.parent.mkdir()
            original.write_bytes(b"capture")
            real_link = os.link

            def linker(source, destination):
                if Path(source) == original:
                    raise OSError(errno.EXDEV, "cross-device link")
                real_link(source, destination)

            with self.assertRaisesRegex(AssertionError, "Copied capture changed"):
                materialize(original, target, "0" * 64, linker)
            self.assertFalse(target.exists())
            self.assertEqual(list(target.parent.glob(target.name + ".copying-*")), [])


if __name__ == "__main__":
    unittest.main()
