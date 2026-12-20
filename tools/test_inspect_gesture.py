"""Run with python3 -m unittest discover -s tools."""
import json
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

import inspect_gesture as inspector


ROOT = Path(__file__).resolve().parents[1]
GOLDEN = ROOT / "app/src/test/resources/captures/kinetica-decode-capture-v1.json"


class InspectionTest(unittest.TestCase):
    def test_letter_codes_match_the_keyboard(self):
        constants = ROOT / "app/src/main/java/com/kinetica/keyboard/engine/KineticaConstants.kt"
        scripts = re.findall(r'Alphabet\("([^"]+)", "([^"]+)", hasApostrophe = (true|false)\)',
                             constants.read_text(encoding="utf-8"))
        self.assertEqual({name: chars + ("'" if apostrophe == "true" else "")
                          for name, chars, apostrophe in scripts}, inspector.LETTERS)

    def test_older_trajectory_and_matching_score_factors(self):
        data = inspector.read_capture(GOLDEN)
        self.assertIsNone(data.get("inspection"))
        data["observed"]["contacts"] = [{"segmentId": 5, "end": "up"}]
        row = dict.fromkeys(inspector.FACTORS, 1.0)
        row.update(word="a", geometry=.5, frequency=.25, score=.125)
        report = {"segmentIds": [5], "candidates": [row]}
        data["inspection"] = report
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "capture.json"

            def read():
                path.write_text(json.dumps(data), encoding="utf-8")
                return inspector.read_capture(path)

            self.assertEqual(data, read())
            row["score"] = .5
            with self.assertRaisesRegex(ValueError, "score"):
                read()
            report["segmentIds"] = [6]
            with self.assertRaisesRegex(ValueError, "different contacts"):
                read()

    def test_overlapping_contacts_keep_distinct_paths_and_times(self):
        data = inspector.read_capture(GOLDEN)
        data["observed"]["contacts"] = [
            {"segmentId": segment, "end": "up",
             "samples": [{"timeMs": t, "xKw": x, "yKw": .5} for t, x in [(start, .2), (end, .7)]]}
            for segment, start, end in [(9, 110, 140), (8, 100, 190)]
        ]
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "paths.svg"
            inspector.draw(data, path)
            diagram = ET.parse(path)
            self.assertEqual(2, len(diagram.findall(".//{*}polyline")))
            labels = list(diagram.getroot().itertext())
            self.assertIn("#8   0–90 ms   up", labels)
            self.assertIn("#9   10–40 ms   up", labels)
            with self.assertRaises(FileExistsError):
                inspector.draw(data, path)
