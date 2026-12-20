"""Run with python3 -m unittest discover -s tools."""
import json
import re
import tempfile
import unittest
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
