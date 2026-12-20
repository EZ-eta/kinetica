#!/usr/bin/env python3
"""Read Kinetica DEV gesture exports locally. All ranks are one-based."""
import argparse
import json
import math
import xml.etree.ElementTree as ET
from pathlib import Path

FACTORS = ("frequency", "geometry", "bigram", "personal", "personalPair", "contact")
GATES = ("scoreBound", "noIdealPath", "overDtwBudget", "start", "pass", "bandHigh",
         "bandLow", "tooFew", "tooMany", "close", "refusedHandover")


# Code order from Alphabet in KineticaConstants.kt. A capture stores numeric key codes.
LETTERS = {
    "latin": "abcdefghijklmnopqrstuvwxyz'",
    "cyrillic": "абвгдежзийклмнопрстуфхцчшщъыьэюя",
    "ukrainian": "абвгдеєжзиіїйклмнопрстуфхцчшщьюя'",
    "hebrew": "אבגדהוזחטיךכלםמןנסעףפץצקרשת'",
    "arabic": "ءؤئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي",
}


def letter(layout, code):
    alphabet = LETTERS.get(layout.get("script", "latin"), "")
    return alphabet[code] if 0 <= code < len(alphabet) else f"#{code}"


def draw(capture, path):
    layout = capture["layout"]
    keys = layout["letterKeys"]
    contacts = sorted(capture["observed"]["contacts"], key=lambda c: c["segmentId"])
    samples = [p for c in contacts for p in c["samples"]]
    if not samples:
        raise ValueError("no contact samples to draw")
    left = min([k["leftKw"] for k in keys] + [p["xKw"] for p in samples])
    right = max([k["rightKw"] for k in keys] + [p["xKw"] for p in samples])
    top = min([k["topKw"] for k in keys] + [p["yKw"] for p in samples])
    bottom = max([k["bottomKw"] for k in keys] + [p["yKw"] for p in samples])
    scale = 900 / (right - left)
    timeline = 115 + (bottom - top) * scale
    height = math.ceil(timeline + 50 + len(contacts) * 34)
    root = ET.Element("svg", xmlns="http://www.w3.org/2000/svg", viewBox=f"0 0 1000 {height}",
                      width="1000", height=str(height), **{"font-family": "DejaVu Sans, sans-serif"})

    def add(tag, **attrs):
        return ET.SubElement(root, tag, {k.replace("_", "-"): str(v) for k, v in attrs.items()})

    def x(v):
        return round(50 + (v - left) * scale, 2)

    def y(v):
        return round(72 + (v - top) * scale, 2)

    add("title").text = "Contact paths and timing relative to first touch"
    add("rect", width=1000, height=height, fill="#f8fafc")
    add("text", x=50, y=42, font_size=23, fill="#19283b").text = "Recorded contacts"
    add("text", x=950, y=42, text_anchor="end", font_size=16, fill="#40556b").text = (
        "Ring = down     Dot = last sample     Numbers = segment IDs")
    for key in keys:
        a, b = x(key["leftKw"]), y(key["topKw"])
        w, h = x(key["rightKw"]) - a, y(key["bottomKw"]) - b
        add("rect", x=a, y=b, width=w, height=h, rx=9, fill="#fff", stroke="#cedae6")
        add("text", x=a+w/2, y=b+min(27, h*.4), font_size=21, text_anchor="middle",
            fill="#526477").text = letter(layout, key["code"])
    start = min(p["timeMs"] for p in samples)
    duration = max(1, max(p["timeMs"] for p in samples) - start)
    add("text", x=50, y=timeline, font_size=16, fill="#40556b").text = "Time from first touch"
    for i, c in enumerate(contacts):
        points = c["samples"]
        color = ("#0064b6", "#ae3f05", "#06745d", "#843397")[i % 4]
        coords = [(x(p["xKw"]), y(p["yKw"])) for p in points]
        add("polyline", points=" ".join(f"{a},{b}" for a, b in coords),
            stroke=color, stroke_width=5, stroke_linejoin="round", fill="none", opacity=.8)
        a, b = coords[0]
        add("circle", cx=a, cy=b, r=12, fill="none", stroke=color, stroke_width=3)
        add("circle", cx=coords[-1][0], cy=coords[-1][1], r=6, fill=color)
        add("text", x=a+12, y=b-12, font_size=16, fill=color).text = str(c["segmentId"])
        t0, t1 = points[0]["timeMs"] - start, points[-1]["timeMs"] - start
        row = timeline + 34 * (i + 1)
        add("text", x=50, y=row, font_size=16, fill=color).text = f"#{c['segmentId']}   {t0}–{t1} ms   {c['end']}"
        add("rect", x=330, y=row-12, width=620, height=12, rx=6, fill="#e0e7ef")
        add("rect", x=330+620*t0/duration, y=row-12, width=max(2, 620*(t1-t0)/duration),
            height=12, rx=6, fill=color)
    with path.open("xb") as output:
        ET.ElementTree(root).write(output, encoding="utf-8", xml_declaration=True)


def read_capture(path):
    with path.open(encoding="utf-8") as source:
        capture = json.load(source)
    if capture["format"] != "kinetica-decode-capture" or capture["version"] != 1:
        raise ValueError("expected a Kinetica version 1 capture")
    contacts = capture["observed"]["contacts"]
    report = capture.get("inspection")
    if report is not None:
        ids = [c["segmentId"] for c in contacts if c["end"] == "up"]
        if not ids or report["segmentIds"] != ids:
            raise ValueError("ranking and gesture identify different contacts")
        for row in report["candidates"]:
            product = math.prod(row[f] for f in FACTORS)
            if not math.isfinite(product) or not math.isclose(product, row["score"], rel_tol=2e-6, abs_tol=1e-35):
                raise ValueError(f"score does not match the factors for {row['word']!r}")
    return capture


def compare(rows, first, second):
    if not (1 <= first <= len(rows) and 1 <= second <= len(rows)):
        raise ValueError("choose two ranks present in this list")
    a, b = rows[first - 1], rows[second - 1]
    print(f"\n{first} {a['word']!r} versus {second} {b['word']!r}")
    print(f"{'factor':16} {'first':>12} {'second':>12} {'first/second':>14}")
    for key in (*FACTORS, "score", "languageWeight"):
        x, y = a[key], b[key]
        ratio = f"{x / y:.6g}" if y else "undefined"
        print(f"{key:16} {x:12.6g} {y:12.6g} {ratio:>14}")
    print("Language weight is separate from the dictionary score.")


def inspect(capture, args):
    observed = capture["observed"]
    label = (capture.get("label") or {}).get("intendedWord")
    print(f"Build {capture['engineBuildId']!r}   Intended {label!r}")
    print(f"{len(capture['events'])} events, {len(observed['tokens'])} tokens")
    origin = min((e["timeMs"] for e in capture["events"]), default=0)
    for c in sorted(observed["contacts"], key=lambda row: row["segmentId"]):
        points = c["samples"]
        print(f"Segment {c['segmentId']}   pointer {c['pointerId']}   lane {c['lane']}   "
              f"{points[0]['timeMs'] - origin}–{points[-1]['timeMs'] - origin} ms   "
              f"{len(points)} samples   {c['end']}")
    for token in observed["tokens"]:
        codes = [token["code"]] if token["kind"] == "tap" else [k["code"] for k in token["keyContacts"]]
        keys = " ".join(letter(capture["layout"], code) for code in codes)
        print(f"{token['startMs'] - origin}–{token['endMs'] - origin} ms  "
              f"{token['stream']} {token['kind']}  {keys}")
    if args.events:
        for e in capture["events"]:
            print(f"{e['timeMs'] - origin:6} ms  pointer {e['pointerId']:2}  {e['action']:8} "
                  f"{e['xKw']:8.4f} {e['yKw']:8.4f} kw")
    report = capture.get("inspection")
    if report is None:
        if args.compare or args.search:
            raise ValueError("this capture contains no composer result")
        print("Trajectory only. No composer result was recorded.")
        return
    print(f"Generation {report['generation']}   merge {report['mergeReason']!r}   "
          f"tentative {report['tentative']!r}   tail joined {report['tailJoined']}")
    print("Composer order before editor filtering")
    if not report["candidates"]:
        print("No candidates returned.")
    for rank, row in enumerate(report["candidates"], 1):
        tier = "tail" if row["tail"] else "list"
        print(f"{rank:3}  {row['word']!r:20} {row['language']:6} {tier:5} {row['source']:12} "
              f"score {row['score']:.7g}   distance {row['distance']:.5g}")
    if args.compare:
        compare(report["candidates"], *args.compare)
    for title, key in (("Durations", "durationsNs"), ("Active passes", "activePassNs")):
        print(title, " ".join(f"{k}={v/1e6:.3f}ms" for k, v in report[key].items()))
    if args.search:
        print(f"Active dictionary {report['activeLanguage']!r}, {report['orders']} merge orders")
        for number, s in enumerate(report["searches"], 1):
            mode = " ".join(k for k in ("streaming", "fuzzy", "rescue") if s[k]) or "exact"
            gates = " ".join(f"{k}={s[k]}" for k in GATES if s[k])
            print(f"{number:3} {mode}   attempts {s['attempts']}   offered {s['offered']}   "
                  f"cap {s['cap']}   stops {s['budgetStops']}   first stop {s['firstStopPrefix']!r}   {gates}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("capture", type=Path)
    parser.add_argument("--svg", type=Path, help="save a new local contact path and timing diagram")
    parser.add_argument("--events", action="store_true", help="show normalized inputs in call order")
    parser.add_argument("--search", action="store_true", help="show active traversal budgets and rejected branches")
    parser.add_argument("--compare", nargs=2, type=int, metavar=("FIRST", "SECOND"), help="compare two ranks")
    args = parser.parse_args()
    try:
        capture = read_capture(args.capture)
        inspect(capture, args)
        if args.svg:
            draw(capture, args.svg)
    except (OSError, KeyError, TypeError, IndexError, AttributeError, ValueError, ArithmeticError) as error:
        parser.error(f"cannot inspect {args.capture}: {error}")


if __name__ == "__main__":
    main()
