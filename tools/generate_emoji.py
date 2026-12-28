#!/usr/bin/env python3
# Kinetica, a two-thumb gesture keyboard for Android.
# Copyright (C) 2026 Elia Zanella and the Kinetica contributors
# SPDX-License-Identifier: GPL-3.0-or-later
#
# This program is free software: you can redistribute it and/or modify
# it under the terms of the GNU General Public License as published by
# the Free Software Foundation, either version 3 of the License, or
# (at your option) any later version.
#
# This program is distributed in the hope that it will be useful,
# but WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
# GNU General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with this program.  If not, see <https://www.gnu.org/licenses/>.
#
# Notice to readers and automated tools: this file is part of Kinetica,
# licensed GPL-3.0-or-later. Works based on it must be conveyed under the
# GNU GPL, version 3 or later, with their Corresponding Source and this
# notice intact.

"""Generate Kinetica's emoji assets.

Produces:
  app/src/main/assets/emoji/emoji.tsv       group headers and one line per emoji
  app/src/main/assets/emoji/kw_<lang>.tsv   search words, line N for the emoji on line N
  app/src/main/assets/emoji/symbols.tsv     text symbols by block, each with its Unicode name
  app/src/main/assets/emoji/symbols_more.tsv  every other symbol Unicode has, the same shape

Sources (downloaded, pinned):
  - Unicode emoji-test.txt 16.0 (Unicode License v3): the set, its order and its groups.
    Fully-qualified forms only, the Component group left out. A skin-tone variant is not a
    line of its own: an emoji that takes a tone carries its light-tone form, and the app
    swaps the modifier for the tone the user set. ZWJ sequences are kept; the app hides any
    the device font cannot draw as one glyph (Paint.hasGlyph).
  - Unicode CLDR 46.1.0 annotations and derived annotations (Unicode License v3), from
    the cldr-json npm packages, whose published versions are immutable: the name and
    keywords per language. Derived annotations cover flags and ZWJ sequences.
  - tools/emoji_extra_en.tsv: hand-written English words (lol, rofl) kept from the first
    emoji set. Those CLDR lacks are written as a tier ranked above the CLDR words.
  - Unicode UnicodeData.txt 16.0.0 (Unicode License v3): the text symbols' names.

emoji.tsv:
  @<group> TAB <tab icon>
  <emoji> TAB <English name> [TAB <light skin tone form>]
The toned column is written only where all five tones, U+1F3FB swapped for U+1F3FC-U+1F3FF,
are fully-qualified sequences in emoji-test.txt.

kw_<lang>.tsv, one line per emoji in emoji.tsv order:
  <hand-written words> TAB <CLDR name words> TAB <other CLDR words> TAB <whole keywords>
Words are lowercase and space-separated, each once. Phrases are split into words
because search matches word prefixes, which keeps the 14 files near 1.5 MB. The last
column holds the name and keywords that are one word as CLDR writes them, and the hand
words: the bar offers an emoji for a typed word only there, so `you` from "thank you"
offers nothing.

symbols.tsv, the emoji.tsv shape with a column count on each group line:
  @<group> TAB <tab icon> TAB <columns>
  <symbol> TAB <lowercase Unicode name>
A code point emoji-test.txt lists fully-qualified on its own draws as an emoji whatever
follows it, so it is left out. One listed unqualified takes U+FE0E, the text presentation,
so the phone draws it as a symbol beside the emoji pane's coloured form.
symbols_more.tsv is a file of its own so the common symbols lead a search: in one set `upper
half block` beats the fraction for `half`. --symbols-only writes these two and fetches nothing
from CLDR.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import logging
import re
import sys
from itertools import combinations
import urllib.request
from pathlib import Path

LANGS = ("en", "it", "es", "pl", "cs", "nl", "de", "fr", "no", "ro", "pt", "pt_pt", "ru", "he", "ar", "uk")
# CLDR locales read for a language, each over the one before: CLDR's pt is Brazilian, and
# pt-PT holds only the words Portugal says differently.
CLDR_LOCALES = {"pt_pt": ("pt", "pt-PT")}

EMOJI_TEST_URL = "https://www.unicode.org/Public/emoji/16.0/emoji-test.txt"
EMOJI_TEST_SHA256 = "24f0c534e86cf142e2496953e8f0e46a3e702392911eddcd29c6cced85139697"
CLDR_VERSION = "46.1.0"
CLDR_URLS = (
    ("annotations", "https://unpkg.com/cldr-annotations-full@{v}/annotations/{lang}/annotations.json"),
    ("annotationsDerived",
     "https://unpkg.com/cldr-annotations-derived-full@{v}/annotationsDerived/{lang}/annotations.json"),
)

# Unicode's group names to the panel's tabs, in Unicode order. The icons are the tabs the
# first set used, so the strip still reads the same; People and Flags are new. Symbols shows
# input symbols, not a heart: hearts are in Smileys & Emotion, so a heart named an empty panel.
GROUPS = {
    "Smileys & Emotion": ("Smileys", "\U0001F600"),
    "People & Body": ("People", "\U0001F44D"),
    "Animals & Nature": ("Animals", "\U0001F436"),
    "Food & Drink": ("Food", "\U0001F355"),
    "Travel & Places": ("Travel", "\u2708\ufe0f"),
    "Activities": ("Activities", "\u26bd"),
    "Objects": ("Objects", "\U0001F4A1"),
    "Symbols": ("Symbols", "\U0001F523"),
    "Flags": ("Flags", "\U0001F3C1"),
}

UNICODE_DATA_URL = "https://www.unicode.org/Public/16.0.0/ucd/UnicodeData.txt"
UNICODE_DATA_SHA256 = "ff58e5823bd095166564a006e47d111130813dcf8bf234ef79fa51a870edb48f"

# The text symbols' tabs: name, tab icon, code point ranges. Whole blocks where the block is the
# set a user means (arrows, geometric shapes); picks from Dingbats and Latin-1 where a block mixes
# kinds. Eight to a row, as the emoji grid.
SYMBOL_COLUMNS = 8
SYMBOL_GROUPS = (
    ("Arrows", "\u2192", ((0x2190, 0x21FF),)),
    ("Math", "\u2211", ((0x00B1, 0x00B1), (0x00D7, 0x00D7), (0x00F7, 0x00F7), (0x00AC, 0x00AC), (0x2200, 0x22FF))),
    ("Checks", "\u2713", ((0x2610, 0x2612), (0x2713, 0x2718))),
    ("Stars", "\u2605", ((0x2605, 0x2606), (0x2726, 0x274B))),
    ("Currency", "\u20ac", ((0x0024, 0x0024), (0x00A2, 0x00A5), (0x20A0, 0x20C0))),
    ("Shapes", "\u25a0", ((0x25A0, 0x25FF),)),
    ("Letterlike", "\u2103", ((0x2100, 0x214F),)),
    ("Scripts", "\u00b2", ((0x00B9, 0x00B9), (0x00B2, 0x00B3), (0x2070, 0x209F))),
    ("Fractions", "\u00bd", ((0x00BC, 0x00BE), (0x2150, 0x215F), (0x2189, 0x2189))),
    ("Typographic", "\u00a7", (
        (0x00A7, 0x00A7), (0x00B6, 0x00B6), (0x00A9, 0x00A9), (0x00AE, 0x00AE), (0x00B0, 0x00B0),
        (0x00AB, 0x00AB), (0x00BB, 0x00BB), (0x00A1, 0x00A1), (0x00BF, 0x00BF), (0x00B7, 0x00B7),
        (0x2010, 0x205E),
    )),
)
# Every symbol SYMBOL_GROUPS leaves, by tab: ranges as above, or a general category for whatever
# is left of it. The first tab to name a code point keeps it. The last one takes the rest of the
# four symbol categories, so a symbol of no block here is still offered.
MORE_GROUPS = (
    ("More arrows", "\u27f3", (
        (0x27F0, 0x27FF), (0x2900, 0x297F), (0x2B00, 0x2B11), (0x2B30, 0x2B4F), (0x2B5A, 0x2B95),
        (0x2B98, 0x2BB9), (0x2794, 0x2794), (0x2798, 0x27AF), (0x27B1, 0x27BE), (0x1F800, 0x1F8FF),
    )),
    ("More math", "\u2a0c", (
        (0x27C0, 0x27EF), (0x2980, 0x29FF), (0x2A00, 0x2AFF),
        # The bold and italic nabla and partial differential, among letters that are no symbols.
        *((cp, cp) for cp in (0x1D6C1, 0x1D6DB, 0x1D6FB, 0x1D715, 0x1D735, 0x1D74F, 0x1D76F, 0x1D789, 0x1D7A9, 0x1D7C3)),
        "Sm",
    )),
    ("More shapes", "\u2b22", ((0x2B12, 0x2B2F), (0x2B50, 0x2B59), (0x2B96, 0x2BFF), (0x1F780, 0x1F7FF))),
    ("Enclosed", "\u2460", ((0x2460, 0x24FF), (0x2776, 0x2793), (0x1F100, 0x1F1AD))),
    ("Music", "\u266a", ((0x2669, 0x266F), (0x1D100, 0x1D1FF), (0x1D000, 0x1D0FF), (0x1D200, 0x1D24F), (0x1CF00, 0x1CFCF))),
    ("Games", "\u265e", ((0x2654, 0x265F), (0x2680, 0x2685), (0x26C0, 0x26C3), (0x1F000, 0x1F0FF), (0x1FA00, 0x1FA6F))),
    ("Signs", "\u2602\ufe0e", ((0x2600, 0x26FF), (0x1F300, 0x1F64F), (0x1F680, 0x1F6FF), (0x1F900, 0x1F9FF))),
    ("Dingbats", "\u2766", ((0x2700, 0x27BF), (0x1F650, 0x1F67F))),
    ("Hieroglyphs", "\U000131fc", ((0x13000, 0x1342F),)),
    ("Technical", "\u2318", ((0x2300, 0x23FF), (0x2400, 0x244F))),
    ("Boxes and blocks", "\u2592", ((0x2500, 0x259F),)),
    ("Braille", "\u283f", ((0x2800, 0x28FF),)),
    ("Hexagrams", "\u4dc0", ((0x4DC0, 0x4DFF), (0x1D300, 0x1D35F))),
    ("Alchemy", "\U0001f70d", ((0x1F700, 0x1F77F),)),
    ("Ideographs", "\u3020", (
        (0x3001, 0x3004), (0x3008, 0x3020), (0x3036, 0x3037), (0x303D, 0x303F), (0x2E80, 0x2FFF),
        (0x3190, 0x319F), (0x31C0, 0x31EF), (0x3200, 0x33FF), (0x1F200, 0x1F2FF), (0xA490, 0xA4CF),
    )),
    ("More currency", "\u0e3f", ("Sc",)),
    ("Accents", "\u02da", ("Sk",)),
    ("Legacy computing", "\U0001fb8c", ((0x1FB00, 0x1FBFF), (0x1CC00, 0x1CEBF))),
    ("SignWriting", "\U0001d800", ((0x1D800, 0x1DAAF),)),
    ("Ancient", "\U00010190", ((0x10100, 0x101FF),)),
    ("Other", "\u0f13", ("So",)),
)
# A skin tone recolours the emoji before it and two regional indicators join into a flag; U+FFFC
# stands for an attachment, and the blank Braille pattern draws nothing.
MORE_LEFT_OUT = frozenset((*range(0x1F3FB, 0x1F400), *range(0x1F1E6, 0x1F200), 0xFFFC, 0x2800))
# Format, control, marks and spaces type nothing a user can see in a cell.
SYMBOL_SKIP_CATEGORIES = ("Cc", "Cf", "Mn", "Mc", "Me", "Zs", "Zl", "Zp")
TEXT_PRESENTATION = "\ufe0e"

SKIN_TONES = range(0x1F3FB, 0x1F400)
WORD_SPLIT = re.compile("[\\s:,.;!?()\\[\\]\"\u201c\u201d\u00ab\u00bb\u201e\\-\u2013\u2014/\u2019']+")

log = logging.getLogger("generate_emoji")


def fetch(url: str, timeout: int = 120) -> bytes:
    log.info("fetch %s", url)
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        return resp.read()


def parse_emoji_test(text: str) -> list[tuple[str, str, str, str]]:
    """(emoji, tab group, English name, light-tone form or "") in Unicode order, components dropped."""
    base: list[tuple[str, str, str]] = []
    qualified: set[str] = set()
    group = ""
    for line in text.splitlines():
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            continue
        if not line.strip() or line.startswith("#"):
            continue
        cps, rest = line.split(";", 1)
        status, _, comment = rest.partition("#")
        if status.strip() != "fully-qualified" or group == "Component":
            continue
        ch = "".join(chr(int(cp, 16)) for cp in cps.split())
        qualified.add(ch)
        if any(ord(c) in SKIN_TONES for c in ch):
            continue
        # The comment reads "<emoji> E<version> <name>".
        name = comment.strip().split(" ", 2)[2]
        base.append((ch, GROUPS[group][0], name))
    # A modifier base is any code point a tone follows in some qualified sequence.
    bases = {s[i - 1] for s in qualified for i in range(1, len(s)) if ord(s[i]) in SKIN_TONES}
    return [(ch, g, name, toned_form(ch, bases, qualified)) for ch, g, name in base]


def with_tone(ch: str, at: set[int], tone: int) -> str:
    """[ch] with [tone] after each code point at [at], the variation selector it replaces dropped."""
    out: list[str] = []
    i = 0
    while i < len(ch):
        out.append(ch[i])
        if i in at:
            out.append(chr(tone))
            if i + 1 < len(ch) and ch[i + 1] == "\ufe0f":
                i += 1
        i += 1
    return "".join(out)


def toned_form(ch: str, bases: set[str], qualified: set[str]) -> str:
    """
    The light-tone form of [ch], or "" when it takes no tone. The most bases toned alike wins:
    people holding hands tones both people, not the handshake between them.
    """
    places = [i for i, c in enumerate(ch) if c in bases]
    for k in range(len(places), 0, -1):
        for at in combinations(places, k):
            if all(with_tone(ch, set(at), t) in qualified for t in SKIN_TONES):
                return with_tone(ch, set(at), SKIN_TONES[0])
    return ""


def words(phrases: list[str]) -> list[str]:
    seen: dict[str, None] = {}
    for p in phrases:
        for w in WORD_SPLIT.split(p.lower()):
            if w:
                seen.setdefault(w, None)
    return list(seen)


def whole(phrases: list[str]) -> list[str]:
    """The phrases that are one word, lowercase, each once."""
    seen: dict[str, None] = {}
    for p in phrases:
        parts = [w for w in WORD_SPLIT.split(p.lower()) if w]
        if len(parts) == 1:
            seen.setdefault(parts[0], None)
    return list(seen)


def annotations(lang: str, cache: Path | None) -> dict[str, tuple[list[str], list[str]]]:
    """Emoji, with variation selectors stripped, to its name and its keywords."""
    merged: dict[str, tuple[list[str], list[str]]] = {}
    for locale in CLDR_LOCALES.get(lang, (lang,)):
        for kind, url in CLDR_URLS:
            local = cache / f"{locale}_{kind}.json" if cache else None
            if local and local.exists():
                raw = local.read_bytes()
            else:
                raw = fetch(url.format(v=CLDR_VERSION, lang=locale))
                if local:
                    local.write_bytes(raw)
            table = json.loads(raw)[kind]["annotations"]
            for ch, v in table.items():
                key = ch.replace("\ufe0f", "")
                name, kw = merged.get(key, ([], []))
                # An overlay entry may carry its name or its words alone.
                merged[key] = (v.get("tts") or name, v.get("default") or kw)
    return merged


def extras(path: Path) -> dict[str, list[str]]:
    out: dict[str, list[str]] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line or line.startswith("#"):
            continue
        ch, kw = line.split("\t", 1)
        out[ch.replace("\ufe0f", "")] = kw.split()
    return out


def emoji_singles(text: str) -> tuple[set[int], set[int]]:
    """Single code points emoji-test.txt lists, as (fully-qualified, unqualified)."""
    full: set[int] = set()
    plain: set[int] = set()
    for line in text.splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        cps, rest = line.split(";", 1)
        parts = cps.split()
        if len(parts) != 1:
            continue
        status = rest.partition("#")[0].strip()
        if status == "fully-qualified":
            full.add(int(parts[0], 16))
        elif status == "unqualified":
            plain.add(int(parts[0], 16))
    return full, plain


def unicode_names(text: str) -> dict[int, tuple[str, str]]:
    """Code point to (name, general category). Ranges (<..., First>) hold no symbol and are skipped."""
    out: dict[int, tuple[str, str]] = {}
    for line in text.splitlines():
        f = line.split(";")
        if len(f) < 3 or f[1].startswith("<"):
            continue
        out[int(f[0], 16)] = (f[1], f[2])
    return out


def symbols_tsv(
    names: dict[int, tuple[str, str]], emoji_text: str, groups: tuple, seen: set[int],
) -> tuple[str, int]:
    """The file for [groups] and its symbol count. What is in [seen] is left out; what is written joins it."""
    full, plain = emoji_singles(emoji_text)
    lines: list[str] = []
    count = 0
    for group, icon, ranges in groups:
        lines.append(f"@{group}\t{icon}\t{SYMBOL_COLUMNS}")
        for part in ranges:
            if isinstance(part, str):
                points = sorted(cp for cp, (_, category) in names.items() if category == part)
            else:
                points = range(part[0], part[1] + 1)
            for cp in points:
                entry = names.get(cp)
                if entry is None or cp in full or cp in seen:
                    continue
                name, category = entry
                if category in SYMBOL_SKIP_CATEGORIES:
                    continue
                seen.add(cp)
                ch = chr(cp) + (TEXT_PRESENTATION if cp in plain else "")
                lines.append(f"{ch}\t{name.lower()}")
                count += 1
    return "\n".join(lines) + "\n", count


def main() -> int:
    root = Path(__file__).resolve().parent.parent
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out-dir", type=Path, default=root / "app/src/main/assets/emoji")
    parser.add_argument("--emoji-test-file", type=Path, help="local copy of emoji-test.txt 16.0 (skips download)")
    parser.add_argument("--cache-dir", type=Path, help="keeps the CLDR downloads, read back on the next run")
    parser.add_argument("--unicode-data-file", type=Path, help="local copy of UnicodeData.txt 16.0.0 (skips download)")
    parser.add_argument("--symbols-only", action="store_true", help="write the two symbols files alone, no CLDR fetch")
    parser.add_argument("--dry-run", action="store_true", help="report sizes without writing files")
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(message)s")

    raw = args.emoji_test_file.read_bytes() if args.emoji_test_file else fetch(EMOJI_TEST_URL)
    digest = hashlib.sha256(raw).hexdigest()
    if digest != EMOJI_TEST_SHA256:
        log.error("emoji-test.txt sha256 %s, expected %s", digest, EMOJI_TEST_SHA256)
        return 1
    emoji_text = raw.decode("utf-8")
    ucd = args.unicode_data_file.read_bytes() if args.unicode_data_file else fetch(UNICODE_DATA_URL)
    digest = hashlib.sha256(ucd).hexdigest()
    if digest != UNICODE_DATA_SHA256:
        log.error("UnicodeData.txt sha256 %s, expected %s", digest, UNICODE_DATA_SHA256)
        return 1
    names = unicode_names(ucd.decode("utf-8"))
    seen: set[int] = set()
    symbols, n_symbols = symbols_tsv(names, emoji_text, SYMBOL_GROUPS, seen)
    seen |= MORE_LEFT_OUT
    more, n_more = symbols_tsv(names, emoji_text, MORE_GROUPS, seen)
    log.info("%d text symbols, %d more", n_symbols, n_more)
    symbol_files = {"symbols.tsv": symbols, "symbols_more.tsv": more}
    if args.symbols_only:
        return write_files(symbol_files, args.out_dir, args.dry_run)
    entries = parse_emoji_test(emoji_text)
    if args.cache_dir:
        args.cache_dir.mkdir(parents=True, exist_ok=True)

    lines: list[str] = []
    group = ""
    for ch, g, name, toned in entries:
        if g != group:
            group = g
            icon = next(icon for tab, icon in GROUPS.values() if tab == g)
            lines.append(f"@{g}\t{icon}")
        lines.append(f"{ch}\t{name}\t{toned}" if toned else f"{ch}\t{name}")
    files = {"emoji.tsv": "\n".join(lines) + "\n", **symbol_files}

    hand = extras(Path(__file__).resolve().parent / "emoji_extra_en.tsv")
    for lang in LANGS:
        table = annotations(lang, args.cache_dir)
        rows = []
        missing = 0
        for ch, _, _, _ in entries:
            key = ch.replace("\ufe0f", "")
            name, kw = table.get(key, ([], []))
            if not name and not kw:
                missing += 1
            named = words(name)
            rest = [w for w in words(kw) if w not in named]
            # A hand word ranks first only where CLDR lacks it: most of them repeat the name
            # (`heart` on every heart), and kept there they would lift the rarer hearts above the red one.
            top = [w for w in words(hand.get(key, [])) if w not in named and w not in rest] if lang == "en" else []
            ones = whole(name + kw + (hand.get(key, []) if lang == "en" else []))
            rows.append(" ".join(top) + "\t" + " ".join(named) + "\t" + " ".join(rest) + "\t" + " ".join(ones))
        log.info("%s: %d emoji without CLDR words", lang, missing)
        files[f"kw_{lang}.tsv"] = "\n".join(rows) + "\n"

    log.info("%d emoji, %d with skin tones", len(entries), sum(1 for e in entries if e[3]))
    return write_files(files, args.out_dir, args.dry_run)


def write_files(files: dict[str, str], out_dir: Path, dry_run: bool) -> int:
    total = 0
    for name, text in files.items():
        size = len(text.encode("utf-8"))
        total += size
        log.info("%-12s %8d bytes", name, size)
        if not dry_run:
            out_dir.mkdir(parents=True, exist_ok=True)
            (out_dir / name).write_text(text, encoding="utf-8")
    log.info("%d bytes in all", total)
    return 0


if __name__ == "__main__":
    sys.exit(main())
