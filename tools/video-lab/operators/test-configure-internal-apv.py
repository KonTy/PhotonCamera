import ast
import hashlib
import importlib.util
import json
from pathlib import Path
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET


SOURCE = Path(__file__).with_name("configure-internal-apv.py")
tree = ast.parse(SOURCE.read_text())
nodes = [
    node for node in tree.body
    if isinstance(node, (ast.FunctionDef, ast.Assign))
    and (not isinstance(node, ast.FunctionDef)
         or node.name in ("settings", "changed_per_lens_settings"))
]
selected = []
for node in nodes:
    names = [target.id for target in node.targets
             if isinstance(target, ast.Name)] if isinstance(node, ast.Assign) else []
    if isinstance(node, ast.FunctionDef) or "KEYS" in names:
        selected.append(node)
namespace = {
    "CONTAINER": "pref_rawvideo_container_key",
    "P210": "pref_rawvideo_apv_p210_input_key",
    "ET": ET,
    "json": json,
    "re": re,
}
exec(compile(ast.Module(body=selected, type_ignores=[]), str(SOURCE), "exec"), namespace)
restore = namespace["changed_per_lens_settings"]


def preferences(lenses):
    root = ET.Element("map")
    for name, values in lenses.items():
        node = ET.SubElement(root, "string", name=name)
        node.text = json.dumps(values, indent=2)
    ET.SubElement(root, "boolean", name="unrelated", value="true")
    return ET.tostring(root, encoding="utf-8")


class PerLensApvRestorationTest(unittest.TestCase):
    def test_only_apv_keys_are_restored_from_baseline(self):
        baseline = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "mcraw",
                "pref_focus": "auto",
            },
        })
        current = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "apv720",
                "pref_rawvideo_apv_p210_input_key": "1",
                "pref_focus": "manual",
            },
        })
        result = restore(current, baseline)
        root = ET.fromstring(result)
        values = {node.attrib["name"]: node.text for node in root
                  if node.tag == "string"}
        camera = json.loads(values["settings_for_camera_2"])
        self.assertEqual(camera["pref_rawvideo_container_key"], "mcraw")
        self.assertNotIn("pref_rawvideo_apv_p210_input_key", camera)
        self.assertEqual(camera["pref_focus"], "manual")
        self.assertEqual(root.find("boolean").attrib["value"], "true")

    def test_other_lenses_and_unrelated_preferences_are_preserved(self):
        baseline = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "mcraw",
            },
            "settings_for_camera_4": {
                "pref_rawvideo_container_key": "legacy",
                "pref_rawvideo_apv_p210_input_key": "0",
            },
        })
        current = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "apv720",
                "pref_new": "2",
            },
            "settings_for_camera_4": {
                "pref_rawvideo_container_key": "apv720",
                "pref_rawvideo_apv_p210_input_key": "1",
                "pref_new": "4",
            },
        })
        result = restore(current, baseline)
        root = ET.fromstring(result)
        values = {node.attrib["name"]: json.loads(node.text) for node in root
                  if node.tag == "string"}
        self.assertEqual(values["settings_for_camera_2"], {
            "pref_rawvideo_container_key": "mcraw",
            "pref_new": "2",
        })
        self.assertEqual(values["settings_for_camera_4"], {
            "pref_rawvideo_container_key": "legacy",
            "pref_rawvideo_apv_p210_input_key": "0",
            "pref_new": "4",
        })

    def test_changed_lens_inventory_rejects_restore(self):
        baseline = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "mcraw",
            },
            "settings_for_camera_4": {
                "pref_rawvideo_container_key": "mcraw",
            },
        })
        current = preferences({
            "settings_for_camera_2": {
                "pref_rawvideo_container_key": "apv720",
            },
        })
        with self.assertRaisesRegex(ValueError, "inventory differs"):
            restore(current, baseline)


if __name__ == "__main__":
    unittest.main()
