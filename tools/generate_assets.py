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

"""Generate Kinetica dictionary assets.

Produces, per language (--lang en|it|es|pl|cs|nl|de|fr|no|ro|pt|pt_pt|ru|he|ar|uk, default en):
  app/src/main/assets/dictionaries/<lang>_wordlist.txt   (word TAB freq)
  app/src/main/assets/dictionaries/<lang>_bigrams.txt    (w1 TAB w2 TAB freq)

With --tail (de, nl, no, pl, it), only:
  app/src/main/assets/dictionaries/<lang>_tail.txt       (#top TAB count, then word TAB freq)
  the FrequencyWords <lang>_full.txt rows past the bundled list, decoded as a second tier.

Primary sources (downloaded):
  - hermitdave/FrequencyWords <lang>_50k.txt (MIT) - unigram frequencies from
    OpenSubtitles 2018. Realistic conversational frequencies, which matter for
    swipe disambiguation ("their" vs "there" is decided mostly by frequency).
  - Bigrams (all languages): counted from the Tatoeba per-language sentence
    corpus (CC BY 2.0 FR, attribution "tatoeba.org"), which matches the
    conversational register of the OpenSubtitles unigrams. Peter Norvig's
    count_2w.txt is not used: it derives from the LDC-distributed Google Web
    Trillion Word Corpus and carries no explicit redistribution license.

Bigrams are filtered to the unigram vocabulary so every bigram endpoint
resolves to a trie word id at load time.

Accented languages drop the spellings with accents left off that the subtitle lists
carry as words, judged by Tatoeba's written use (clean_diacritics).

European Portuguese is read from the full list, and its pre-1990 spellings go to the
reformed ones the list also writes (reform_spelling).

Offline fallback (English only): /usr/share/dict/words with synthetic Zipf
frequencies. Zipf ranks are alphabetical-order-free (hash-shuffled) so the
fallback does not systematically favor early alphabet words.
"""

from __future__ import annotations

import argparse
import bz2
import collections
import hashlib
import itertools
import logging
import math
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path

LOG = logging.getLogger("generate_assets")

WORDLIST_URL_TMPL = (
    "https://raw.githubusercontent.com/hermitdave/FrequencyWords/"
    "master/content/2018/{lang}/{lang}_50k.txt"
)
# Ukrainian is read from the full list: the 50k one is a third Russian once cleaned,
# which leaves too few words (see clean_ukrainian).
# FrequencyWords folders by language code: pt is the Brazilian list (pt_br), and the
# plain pt folder is European Portuguese, Kinetica's pt_pt.
FREQUENCYWORDS_DIR = {"pt": "pt_br", "pt_pt": "pt"}
WORDLIST_FULL_URL_TMPL = (
    "https://raw.githubusercontent.com/hermitdave/FrequencyWords/"
    "master/content/2018/{lang}/{lang}_full.txt"
)
TATOEBA_SENTENCES_URL_TMPL = (
    "https://downloads.tatoeba.org/exports/per_language/{code}/"
    "{code}_sentences.tsv.bz2"
)

# Per-language word shape. The trie stores folded a-z + apostrophe; accented
# words survive as display forms, so the Italian pattern admits the accented
# vowels Italian orthography uses.
WORD_RE = {
    "en": re.compile(r"^[a-z]+(?:'[a-z]+)*$"),
    "it": re.compile(r"^[a-zàèéìíîòóùú]+(?:'[a-zàèéìíîòóùú]+)*$"),
    # Spanish orthography: acute vowels, diaeresis u (pingüino), ñ. No native
    # apostrophe use, but the shared shape keeps loan contractions loadable.
    "es": re.compile(r"^[a-záéíóúüñ]+(?:'[a-záéíóúüñ]+)*$"),
    # Polish orthography: ogonek vowels and the accented consonants used by
    # native words. The shared apostrophe shape keeps loan forms loadable.
    "pl": re.compile(r"^[a-ząćęłńóśźż]+(?:'[a-ząćęłńóśźż]+)*$"),
    # Czech orthography: acute vowels, caron consonants/vowels, and ring u.
    # The shared apostrophe shape keeps loan forms loadable.
    "cs": re.compile(r"^[a-záčďéěíňóřšťúůýž]+(?:'[a-záčďéěíňóřšťúůýž]+)*$"),
    # Dutch: diaeresis on vowels (beïnvloeden) and acutes on loans (café).
    # The leading-apostrophe clitics ('t, 's, 'n) are rejected by the shared
    # shape, so they never enter the trie, a known limitation.
    "nl": re.compile(r"^[a-zäëïöüáéíóúè]+(?:'[a-zäëïöüáéíóúè]+)*$"),
    # German: the three umlauts and eszett. Eszett folds to "ss", two letters,
    # so it is the one native character that cannot be popup-inserted mid-word.
    "de": re.compile(r"^[a-zäöüß]+(?:'[a-zäöüß]+)*$"),
    # French: the full accent set plus the œ ligature. Elision attaches the
    # apostrophe to the clitic (l', d', qu'), which the shared shape admits.
    "fr": re.compile(r"^[a-zàâäçéèêëîïôöùûüÿœæ]+(?:'[a-zàâäçéèêëîïôöùûüÿœæ]+)*$"),
    # Norwegian Bokmål: æ ø å are letters of the alphabet, not accents, and each
    # folds onto a-z. é appears in loans (idé).
    "no": re.compile(r"^[a-zæøåé]+(?:'[a-zæøåé]+)*$"),
    # Romanian orthography: breve a, the two circumflexes, and the comma-below
    # s and t. Legacy cedilla spellings (ş, ţ) are normalised to the
    # comma-below forms first (normalise), so only those reach the trie. No
    # native apostrophe use, but the shared shape keeps loan contractions
    # loadable.
    "ro": re.compile(r"^[a-zăâîșț]+(?:'[a-zăâîșț]+)*$"),
    # Brazilian Portuguese: acute, circumflex, grave and tilde vowels, cedilla c, and
    # the diaeresis u of older spellings (lingüiça). Its hyphenated rows go in on top
    # (HYPHEN_WORD_RE).
    "pt": re.compile(r"^[a-záâãàçéêíóôõúü]+(?:'[a-záâãàçéêíóôõúü]+)*$"),
    # European Portuguese: the same letters; the diaeresis went in 1945 there, but the
    # subtitles' Brazilian loans keep it. Its hyphenated rows go in on top (HYPHEN_WORD_RE).
    "pt_pt": re.compile(r"^[a-záâãàçéêíóôõúü]+(?:'[a-záâãàçéêíóôõúü]+)*$"),
    # Russian: the 33 letters, ё included (it folds onto е at load). No apostrophe;
    # hyphenated forms (кто-то) are left out, as the Latin lists leave theirs.
    "ru": re.compile(r"^[а-яё]+$"),
    # Hebrew: 22 letters and 5 final forms, written without vowel points. A geresh is
    # normalised to the ASCII apostrophe first (normalise), which the trie keeps.
    "he": re.compile(r"^[\u05D0-\u05EA]+(?:'[\u05D0-\u05EA]+)*$"),
    # Arabic: the letters from hamza to yeh, plus wasla; short vowels and tatweel are
    # stripped first (normalise), since text is written without them.
    "ar": re.compile(r"^[\u0621-\u063A\u0641-\u064A\u0671]+$"),
    # Ukrainian: 33 letters, ґ included (it folds onto г at load), and the apostrophe
    # inside a word (п'ять). No ы, э, ъ or ё, so most Russian stays out.
    "uk": re.compile(
        r"^[абвгґдеєжзиіїйклмнопрстуфхцчшщьюя]+(?:'[абвгґдеєжзиіїйклмнопрстуфхцчшщьюя]+)*$"
    ),
}

# Marks a script writes optionally, removed before a word is matched or counted.
ARABIC_MARKS_RE = re.compile(r"[\u0640\u064B-\u0652\u0670]")
# Ukrainian writes its apostrophe three ways, and marks stress with a combining acute.
UKRAINIAN_APOSTROPHES_RE = re.compile("[\u2019\u02BC\u2018`]")


def normalise(lang: str, word: str) -> str:
    """The spelling a word is stored under: marks stripped, geresh as apostrophe."""
    if lang == "ar":
        return ARABIC_MARKS_RE.sub("", word)
    if lang == "he":
        return word.replace("\u05F3", "'").replace("\u2019", "'")
    if lang == "uk":
        return UKRAINIAN_APOSTROPHES_RE.sub("'", word).replace("\u0301", "")
    if lang == "ro":
        # Legacy cedilla spellings of the comma-below letters: older fonts and
        # some keyboards still write ş/ţ, so OpenSubtitles mixes both. Count
        # them as one word under the modern spelling.
        return word.replace("ş", "ș").replace("ţ", "ț")
    return word
TATOEBA_LANG_CODE = {
    "en": "eng", "it": "ita", "es": "spa", "pl": "pol", "cs": "ces",
    "nl": "nld", "de": "deu", "fr": "fra",
    # Bokmål, not Nynorsk. The corpus is thin at 18k sentences against 90k for
    # Czech, so Norwegian ships a bigram table roughly a tenth the usual size.
    "no": "nob",
    "ro": "ron",
    # Tatoeba has one Portuguese, Brazilian and European sentences together.
    "pt": "por", "pt_pt": "por",
    "ru": "rus", "he": "heb", "ar": "ara", "uk": "ukr",
}

MAX_WORD_LEN = 20
MIN_WORDS = 30_000
# Bounds the vocabulary, not the row count: German's case pass gives 1 005
# words two display spellings each, so its asset is 50 293 rows for 49 288
# distinct words. Applied before that pass, because re-trimming after it would
# drop real words to make room for a second spelling of another.
MAX_WORDS = 50_000
MAX_BIGRAMS = 100_000
# Italian elision produces clitic prefixes (l', un', dell') that Tatoeba
# tokenization splits with the apostrophe attached; strip everything except
# letters and internal apostrophes.
TOKEN_STRIP_RE = re.compile(r"^[^\w']+|[^\w']+$")

# Common contractions, apostrophe-less spelling -> apostrophe spelling. The
# decoder inserts a dictionary apostrophe for free during trie descent
# (WordPredictor), so once the apostrophe form is a trie word, swiping or
# tapping the plain letters reaches it with no apostrophe key.
#
# FrequencyWords splits at the apostrophe and keeps the clitic as its own entry:
#
#     's 14291013   't 9628970   'm 4386306   're 4059719
#     'll 2913428   've 1991871  'd 1109205
#
# WORD_RE rejects a token starting with "'", so none of those reach the asset,
# and the contraction's mass stays on the stem ("don" 4158644 at rank 28,
# "didn" 1100643, "needn" 5234, none of them English words). The
# apostrophe-less spelling in the list ("dont" 9523, "heres" 163) counts only
# the misspelling, 2-3 orders of magnitude below the contraction.
# Straight apostrophe U+0027 only (AccentFolder folds U+2019 onto it at load).
# Forms whose stripped spelling is a word itself (ill, id, well, wed, were,
# hell, shell, shed) are priced by CLITIC_SPLIT below, never by that word's
# count. I-pronoun forms stay lowercase like the rest of the list (a capital
# "I" would fail Alphabet.encode; standalone-I casing is handled separately).
CONTRACTIONS = {
    "en": {
        "dont": "don't", "wont": "won't", "cant": "can't", "isnt": "isn't",
        "arent": "aren't", "wasnt": "wasn't", "werent": "weren't",
        "doesnt": "doesn't", "didnt": "didn't", "havent": "haven't",
        "hasnt": "hasn't", "hadnt": "hadn't", "wouldnt": "wouldn't",
        "couldnt": "couldn't", "shouldnt": "shouldn't", "mustnt": "mustn't",
        "neednt": "needn't", "aint": "ain't", "its": "it's", "thats": "that's",
        "whats": "what's", "hes": "he's", "shes": "she's", "whos": "who's",
        "theres": "there's", "heres": "here's", "wheres": "where's",
        "hows": "how's", "lets": "let's", "youre": "you're",
        "theyre": "they're", "weve": "we've", "youve": "you've",
        "theyve": "they've", "ive": "i've", "im": "i'm", "youll": "you'll",
        "theyll": "they'll", "youd": "you'd", "theyd": "they'd",
        # Priced by CLITIC_SPLIT: the key is a real word or absent.
        "ill": "i'll", "id": "i'd", "well": "we'll", "wed": "we'd",
        "were": "we're", "hell": "he'll", "hed": "he'd", "shell": "she'll",
        "shed": "she'd", "itll": "it'll", "itd": "it'd", "thatll": "that'll",
        "whatll": "what'll", "wholl": "who'll", "therell": "there'll",
        "whod": "who'd", "whatre": "what're", "shouldve": "should've",
        "wouldve": "would've", "couldve": "could've", "mustve": "must've",
        "mightve": "might've",
    },
}

# Corpus count of a clitic, split among the words it attaches to.
#
# FrequencyWords keeps each clitic whole ('ll 2913428), so it cannot say how
# much of it is "i'll". Where the stripped spelling is a word ("ill" 24763,
# "well" 2159909) the misspelling proxy reads that word, not a typo: "i'd"
# would come out at 16835 * 673 = 11.3M. Tatoeba writes the contraction whole,
# so its share of the clitic there, times the FrequencyWords total, is the
# count: i'll 17932 / 37602 * 2913428 = 1389383.
#
# Tatoeba eng sentences, lowercased, straight or curly apostrophe,
# \b([a-z]+)'(ll|d|re|ve)\b; forms seen 100 times or more, names left out.
# On the eight forms the proxy already prices the split runs 1.0x to 3.0x
# higher (you've 1.04, you'll 1.51, they'd 3.0), inside the 3x the proxy
# note below allows.
CLITIC_TOTALS = {"ll": 2913428, "d": 1109205, "re": 4059719, "ve": 1991871}
TATOEBA_CLITIC_TOTALS = {"ll": 37602, "d": 28168, "re": 40501, "ve": 38000}
CLITIC_SPLIT = {
    "i'll": 17932, "we'll": 4828, "he'll": 2753, "it'll": 2288,
    "she'll": 1405, "that'll": 669, "what'll": 404, "who'll": 330,
    "there'll": 124,
    "i'd": 11555, "he'd": 5243, "she'd": 2928, "we'd": 1062, "it'd": 273,
    "who'd": 124,
    "we're": 11341, "what're": 215,
    "should've": 3956, "would've": 1839, "could've": 1720, "must've": 856,
    "might've": 336,
}
# How much more often a contraction is written correctly than misspelled, so
# freq(X'y) = misspelling(Xy) * this, capped by the stem (see estimate below).
#
# Measured: for the 16 "n't" forms whose stem is not an English word ("don",
# "didn", "isn", ...) the stem carries the true count. Eleven of them also have
# their misspelling in the list, so each yields a ratio:
#
#   don't 437  isn't 719  aren't 596  wasn't 1010  doesn't 721  didn't 768
#   haven't 614  wouldn't 968  couldn't 758  shouldn't 701  ain't 391
#
# Geometric mean 673, 1-sigma spread x/div 1.34. Leave-one-out on those eleven:
# worst error 0.026 fw against a 0.43 fw defect, a 16x margin, so one constant
# is enough. fw is log-quantized (Trie.freqByteFor), so even a 3x error in the
# count is worth under 0.05 fw. Outside the calibration set the rule puts i'm
# at 4410169 against the source's 'm total of 4386306 (0.5%), and the
# 're/'ve/'ll/'d family sums all stay under their clitic totals.
CONTRACTION_PROXY_RATIO = 673

# Frequency for a contraction with neither a misspelling nor an exclusive stem
# to estimate from. Only reachable for a language with no CONTRACTION_ANALOGY
# entry; a floor, so the form is not dropped.
CONTRACTION_FALLBACK_FREQ = 200

# they've/they'll/they'd have no misspelling in the list and their stem
# ("they") is a real word, so neither input exists. Estimate from the same
# clitic's you-form, scaled by how often each pronoun is misspelled at all
# ("theyre" vs "youre"). Every number comes from the list itself.
#   form -> (sibling misspelling, this pronoun, sibling pronoun)
CONTRACTION_ANALOGY = {
    "theyve": ("youve", "theyre", "youre"),
    "theyll": ("youll", "theyre", "youre"),
    "theyd": ("youd", "theyre", "youre"),
}


# ---------------------------------------------------------------------------
# British spelling variants (en only)
# ---------------------------------------------------------------------------
# Both spellings of every US/UK pair are already in the FrequencyWords list,
# the US form 1.0x to 4.2x more frequent, so British spelling needs no new
# words and no new corpus, only a re-rank. The asset written here is the pair
# list; DictionaryLoader swaps the two counts when the setting is on, so the
# British form takes the American one's frequency. A swap, not a multiplier,
# because the ratios span 1.0x to 4.2x and no single constant serves both
# "realise" and "catalogue".
#
# Regular suffix families follow one rule each. Nothing in English ends
# -ize, -yze or -eled by accident, so these are safe to apply mechanically.
GB_SUFFIX_RULES = [
    ("ization", "isation"), ("izations", "isations"),
    ("ize", "ise"), ("izes", "ises"), ("ized", "ised"), ("izing", "ising"),
    ("izer", "iser"), ("izers", "isers"),
    ("yze", "yse"), ("yzes", "yses"), ("yzed", "ysed"), ("yzing", "ysing"),
    ("eled", "elled"), ("eling", "elling"), ("eler", "eller"),
    ("elers", "ellers"),
]
# Irregular families are a curated list of British stems, because the rules
# that would generate them are not safe: a bare -or -> -our produced "yor" ->
# "your", "hors" -> "hours" and "por" -> "pour" on this wordlist.
GB_STEMS = [
    "colour", "favour", "honour", "labour", "neighbour", "behaviour",
    "flavour", "humour", "rumour", "harbour", "armour", "vapour",
    "endeavour", "savour", "splendour", "candour", "odour", "valour",
    "tumour", "parlour", "saviour", "demeanour", "clamour",
    "centre", "theatre", "litre", "fibre", "sabre", "sombre", "calibre",
    "lustre", "spectre", "manoeuvre",
    "defence", "offence", "pretence",
    "dialogue", "catalogue", "monologue", "analogue",
    "aluminium", "grey", "plough", "sceptical", "mould", "smoulder",
    "jewellery", "woollen", "pyjamas", "axe", "moustache", "sulphur",
    "marvellous", "travelled", "jeweller",
]
GB_STEM_SUFFIXES = (
    "", "s", "ed", "ing", "ly", "less", "ful", "able", "ist", "ists",
    # Derivations a user would notice missing: favourite, neighbourhood,
    # behavioural, labourer.
    "ite", "ites", "al", "ally", "hood", "hoods", "er", "ers", "ous", "y",
)
# Pairs whose two forms differ by more than a suffix rule can express.
GB_IRREGULAR = [
    ("maneuver", "manoeuvre"), ("maneuvers", "manoeuvres"),
    ("maneuvered", "manoeuvred"), ("maneuvering", "manoeuvring"),
]
GB_STEM_ENDINGS = [
    ("our", "or"), ("re", "er"), ("ence", "ense"), ("ogue", "og"),
    ("ium", "um"), ("grey", "gray"), ("ough", "ow"), ("ould", "old"),
    ("llous", "lous"), ("lled", "led"), ("ller", "ler"),
    ("yjamas", "ajamas"), ("xe", "x"), ("oustache", "ustache"),
    ("phur", "fur"), ("llery", "lry"), ("llen", "len"), ("sceptical", "skeptical"),
]
# Pairs whose two spellings are different words in British usage, so a swap
# would replace one word with another.
GB_EXCLUDE = {
    # programme is a broadcast or a schedule, a program is software
    "program", "programme",
    # practice is the noun, practise the verb; likewise licence and license
    "practice", "practise", "licence", "license",
    # a meter measures, a metre is a length, in both dialects
    "meter", "metre", "meters", "metres",
    # a dependant is a person, dependent is the adjective
    "dependant", "dependent",
    # each of these has a second, unrelated sense in British English
    "tire", "tyre", "curb", "kerb", "story", "storey", "check", "cheque",
    "draft", "draught", "council", "counsel", "councillor", "counsellor",
}


def gb_variants(counts: dict[str, int]) -> list[tuple[str, str]]:
    """US -> UK spelling pairs where both forms are in the list.

    Only pairs whose US form is the more frequent are returned. Four of the
    158 candidates are already the other way round ("dialogue" 5 975 against
    "dialog" 399), and swapping those would demote the British spelling.
    """
    pairs: dict[str, str] = {}

    def add(us: str, gb: str) -> None:
        if us in GB_EXCLUDE or gb in GB_EXCLUDE or us == gb:
            return
        if us in pairs or us not in counts or gb not in counts:
            return
        if counts[us] <= counts[gb]:
            return
        pairs[us] = gb

    for us in list(counts):
        for a, b in GB_SUFFIX_RULES:
            if us.endswith(a):
                add(us, us[: -len(a)] + b)
                break
    for stem in GB_STEMS:
        us_stem = None
        for a, b in GB_STEM_ENDINGS:
            if stem.endswith(a):
                us_stem = stem[: -len(a)] + b
                break
        if us_stem is None:
            continue
        for suf in GB_STEM_SUFFIXES:
            add(us_stem + suf, stem + suf)
        # "humour" inflects as "humorous", dropping the u in both dialects
        if stem.endswith("our"):
            add(stem[:-3] + "orous", stem[:-3] + "ourous")
    for us, gb in GB_IRREGULAR:
        add(us, gb)
    return sorted(pairs.items())


def write_gb_variants(out_dir: Path, counts: dict[str, int]) -> Path:
    pairs = gb_variants(counts)
    path = out_dir / "en_gb_variants.txt"
    with path.open("w", encoding="utf-8") as fh:
        for us, gb in pairs:
            fh.write(f"{us}\t{gb}\n")
    LOG.info("wrote %s (%d pairs)", path, len(pairs))
    return path


def fetch(url: str, timeout: int = 120, binary: bool = False) -> str | bytes:
    LOG.info("downloading %s", url)
    with urllib.request.urlopen(url, timeout=timeout) as resp:
        data = resp.read()
    return data if binary else data.decode("utf-8", errors="replace")


def parse_unigrams(
    raw: str, word_re: re.Pattern[str], lang: str = "en", limit: int | None = MAX_WORDS
) -> list[tuple[str, int]]:
    """FrequencyWords format: 'word count' per line, already sorted by count. [limit] None reads all."""
    # normalise can merge two source spellings into one stored word (Romanian's
    # cedilla and comma-below s/t), so count by word first: duplicate rows would
    # reach the trie as the same key twice. sorted() is stable, so for a source
    # without collisions this returns the file's own order, as before.
    counts: dict[str, int] = {}
    for line in raw.splitlines():
        parts = line.strip().split()
        if len(parts) != 2:
            continue
        word, count = normalise(lang, parts[0].lower()), parts[1]
        if not count.isdigit():
            continue
        if len(word) > MAX_WORD_LEN or not word_re.match(word):
            continue
        counts[word] = counts.get(word, 0) + int(count)
    return sorted(counts.items(), key=lambda kv: -kv[1])[:limit]


def fallback_unigrams(dict_path: Path) -> list[tuple[str, int]]:
    """Synthetic Zipf frequencies over the system word list."""
    LOG.warning("using offline fallback %s with synthetic Zipf frequencies", dict_path)
    word_re = WORD_RE["en"]
    words = sorted(
        {
            w.lower()
            for w in dict_path.read_text().splitlines()
            if len(w) <= MAX_WORD_LEN and word_re.match(w.lower())
        }
    )
    # Stable pseudo-random rank so frequency is not correlated with alphabet order.
    ranked = sorted(words, key=lambda w: hashlib.md5(w.encode()).hexdigest())
    ranked = ranked[:MAX_WORDS]
    rows = [(w, max(1, int(1_000_000 / (rank + 1)))) for rank, w in enumerate(ranked)]
    LOG.info("fallback produced %d words", len(rows))
    return sorted(rows, key=lambda r: -r[1])


# ---------------------------------------------------------------------------
# German noun capitalization (de only)
# ---------------------------------------------------------------------------
# German capitalizes every noun, but FrequencyWords is entirely lowercased, so
# without this a German user shift-taps every noun. Tatoeba preserves case, so
# the information is in the corpus already downloaded for the bigrams.
#
# It ships as a display form on a lowercase trie key, the mechanism that turns
# "perche" into "perché": AccentFolder.fold case-folds, so "Haus" reaches the
# "haus" node and resurfaces with its capital at emit time. The trie and the
# swipe geometry are unchanged.
#
# Which positions count: sentence-initial tokens are skipped, since every
# German sentence starts with a capital. So is any token whose predecessor did
# not end in a letter: dialogue capitalizes after quotes, dashes and colons,
# and counting those made "nein", "hey", "na" and "hallo" look like nouns at
# ratios of 0.6 to 0.87 on this corpus.
CASE_MIN_SIGHTINGS = 5
# The distribution is strongly bimodal, so the threshold is not a judgement call:
# of 37 420 mid-sentence words, 11 823 sit below 0.1 and 10 776 at or above
# 0.9, with about 1 100 in between.
CASE_ALWAYS_UPPER = 0.9
CASE_ALWAYS_LOWER = 0.3
# Control sets: the three populations the thresholds must separate. The
# generator fails instead of writing an asset that gets them wrong.
CASE_CONTROL_LOWER = (
    "der", "die", "das", "und", "ist", "nicht", "haben", "sein", "werden",
    "können", "auch", "schon", "immer", "gut", "machen",
)
CASE_CONTROL_UPPER = (
    "haus", "zeit", "mann", "frau", "jahr", "tag", "welt", "geld",
    "kind", "arbeit", "hand", "auto", "wasser",
)
# Words that are both a noun and something else, so both spellings are real and
# both must ship: "Leben"/"leben" (life, to live), "Sie"/"sie" (formal you,
# she), "Morgen"/"morgen" (morning, tomorrow), "Weg"/"weg" (way, away),
# "Liebe"/"liebe" (love, I love). Every variant is offered as its own candidate
# by WordPredictor, so splitting the count by the observed ratio lets the
# suggestion list rank them the way the corpus does.
CASE_CONTROL_BOTH = ("leben", "sie", "morgen", "weg", "liebe")


def tatoeba_case_counts(
    compressed: bytes, vocab: set[str], word_re: re.Pattern[str]
) -> dict[str, tuple[int, int]]:
    """Per word, (capitalized, lowercase) counts in mid-clause position only."""
    cap: collections.Counter[str] = collections.Counter()
    low: collections.Counter[str] = collections.Counter()
    text = bz2.decompress(compressed).decode("utf-8", errors="replace")
    for line in text.splitlines():
        parts = line.split("\t", 2)
        if len(parts) != 3:
            continue
        raw = parts[2].split()
        for i in range(1, len(raw)):
            # Only mid-clause: a capital after punctuation is positional.
            prev = raw[i - 1]
            if not prev or not prev[-1].isalpha():
                continue
            stripped = TOKEN_STRIP_RE.sub("", raw[i])
            if not stripped:
                continue
            lower = stripped.lower()
            if lower not in vocab or not word_re.match(lower):
                continue
            if stripped[0].isupper():
                cap[lower] += 1
            else:
                low[lower] += 1
    return {w: (cap[w], low[w]) for w in set(cap) | set(low)}


def case_decision(counts: tuple[int, int]) -> str:
    """One of "upper", "lower" or "both" for a word's (cap, low) counts."""
    cap, low = counts
    seen = cap + low
    if seen < CASE_MIN_SIGHTINGS:
        return "lower"
    ratio = cap / seen
    if ratio >= CASE_ALWAYS_UPPER:
        return "upper"
    if ratio <= CASE_ALWAYS_LOWER:
        return "lower"
    return "both"


def check_case_controls(
    case_counts: dict[str, tuple[int, int]], vocab: set[str]
) -> list[str]:
    """Control-set violations; empty when the thresholds separated the three."""
    bad = []
    for w in CASE_CONTROL_LOWER:
        if w in vocab and case_decision(case_counts.get(w, (0, 0))) != "lower":
            bad.append(f"{w} is a function word but was capitalized")
    for w in CASE_CONTROL_UPPER:
        if w in vocab and case_decision(case_counts.get(w, (0, 0))) != "upper":
            bad.append(f"{w} is a noun but was not capitalized")
    for w in CASE_CONTROL_BOTH:
        if w in vocab and case_decision(case_counts.get(w, (0, 0))) != "both":
            bad.append(f"{w} has two real spellings but only one was kept")
    return bad


def apply_case_forms(
    unigrams: list[tuple[str, int]], case_counts: dict[str, tuple[int, int]]
) -> list[tuple[str, int]]:
    """Rewrite display spellings; the trie key and the total count are unchanged."""
    out: list[tuple[str, int]] = []
    for w, c in unigrams:
        counts = case_counts.get(w)
        decision = "lower" if counts is None else case_decision(counts)
        if decision == "lower":
            out.append((w, c))
            continue
        upper = w[0].upper() + w[1:]
        if decision == "upper":
            out.append((upper, c))
            continue
        cap, low = counts  # type: ignore[misc]
        ratio = cap / (cap + low)
        # Split the word's own frequency by the ratio the corpus shows, so
        # neither spelling is invented and their order is the corpus's.
        out.append((upper, max(1, round(c * ratio))))
        out.append((w, max(1, round(c * (1.0 - ratio)))))
    return out


# ---------------------------------------------------------------------------
# Ukrainian cleaning (uk only)
# ---------------------------------------------------------------------------
# FrequencyWords' Ukrainian comes from subtitles labelled Ukrainian, and many are
# Russian. The letter filter drops words with ы, э, ъ or ё (3 206 of the 50k list); a
# Russian word spelled with letters both languages share passes it. Measured on the
# full list against FrequencyWords' Russian and Tatoeba's 188 826 Ukrainian sentences:
# a word in both lists that Ukrainian text never uses is Russian or a transliterated
# name (`как`, `надо`, `понимаю`, `вечер`, `тайлер`), at every frequency band sampled.
# A word far commoner in Russian (ratio of relative frequencies 2 or more) that
# Ukrainian text uses only in passing is Russian too (`что` 5 sightings, `он` 113,
# against about 19 000 and 7 000 expected). Shared words in real Ukrainian use keep:
# `на`, `так`, `книга`, `задача`.
UK_RUSSIAN_RATIO = 2.0
UK_MIN_SHARE_OF_EXPECTED = 0.2
# FrequencyWords split every apostrophe word into its two halves (`п` 13 794, `ять`
# 972) and kept no apostrophe form. The words come back from Tatoeba, scaled to
# FrequencyWords counts by the median ratio of the words both carry; the halves that
# Ukrainian text only ever shows inside an apostrophe word are dropped.
UK_SCALE_MIN_SIGHTINGS = 5
# One-letter words. FrequencyWords keeps every split head and every Russian `и`, `с`.
UK_ONE_LETTER_WORDS = frozenset("авзійоуяжб")
# The list also carries mis-decoded subtitle text, high in the ranking (`кбй` 959,
# `пґп` 837, `еянбй` 867), which Ukrainian text never uses. Of the words Tatoeba never
# shows, one with no vowel, or with a letter pair Tatoeba's Ukrainian writes fewer than
# five times, is dropped. Five is the smallest floor that catches `еянбй` (its `бй` is
# seen 3 times); the words it costs are mostly foreign names (`хюррем`, `морґан`).
UK_VOWELS = frozenset("аеєиіїоуюя")
UK_MIN_PAIR_SIGHTINGS = 5

UK_CONTROL_KEEP = ("що", "це", "він", "на", "так", "я", "не", "все", "привіт", "дякую", "добре", "книга")
# The last three are not far commoner in Russian, so only Tatoeba's silence
# drops them.
UK_CONTROL_DROP = (
    "что", "как", "мне", "он", "нет", "только", "спасибо", "привет",
    "желание", "проверить", "обещаю",
)
UK_CONTROL_APOSTROPHE = ("п'ять", "м'ясо", "сім'я", "ім'я", "пам'ять", "комп'ютер")
UK_CONTROL_HALVES = ("п", "м", "ять", "ясо", "ютер", "комп")
UK_CONTROL_JUNK = ("кбй", "пґп", "еянбй", "мпх", "пєп")


def tatoeba_ukrainian(compressed: bytes, word_re: re.Pattern[str]) -> tuple[
    collections.Counter[str], set[str]
]:
    """Standalone word counts, and every half of an apostrophe word, over Tatoeba ukr."""
    tokens: collections.Counter[str] = collections.Counter()
    halves: set[str] = set()
    text = bz2.decompress(compressed).decode("utf-8", errors="replace")
    for line in text.splitlines():
        parts = line.split("\t", 2)
        if len(parts) != 3:
            continue
        for tok in parts[2].split():
            t = TOKEN_STRIP_RE.sub("", normalise("uk", tok.lower())).strip("'")
            if not t or not word_re.match(t):
                continue
            tokens[t] += 1
            if "'" in t:
                halves.update(t.split("'"))
    return tokens, halves


def parse_counts(raw: str, word_re: re.Pattern[str], lang: str) -> dict[str, int]:
    """A FrequencyWords list as a dict, uncapped: the cleaning runs before the cap."""
    out: dict[str, int] = {}
    for line in raw.splitlines():
        parts = line.strip().split()
        if len(parts) != 2 or not parts[1].isdigit():
            continue
        word = normalise(lang, parts[0].lower())
        if len(word) > MAX_WORD_LEN or not word_re.match(word):
            continue
        out[word] = out.get(word, 0) + int(parts[1])
    return out


def clean_ukrainian(
    ukrainian: dict[str, int],
    russian: dict[str, int],
    tokens: collections.Counter[str],
    halves: set[str],
) -> list[tuple[str, int]]:
    """The Ukrainian list with Russian, split halves and stray letters out, apostrophe words in."""
    uk_total = sum(ukrainian.values())
    ru_total = sum(russian.values())
    ratios = sorted(
        c / tokens[w]
        for w, c in ukrainian.items()
        if tokens[w] >= UK_SCALE_MIN_SIGHTINGS
    )
    scale = ratios[len(ratios) // 2]
    pairs: collections.Counter[str] = collections.Counter()
    for w, n in tokens.items():
        for a, b in zip(w, w[1:]):
            pairs[a + b] += n
    dropped = collections.Counter()
    kept: dict[str, int] = {}
    for w, c in ukrainian.items():
        if len(w) == 1 and w not in UK_ONE_LETTER_WORDS:
            dropped["one letter"] += 1
            continue
        if w in halves and tokens[w] == 0:
            dropped["apostrophe half"] += 1
            continue
        if tokens[w] == 0 and (
            not (set(w) & UK_VOWELS)
            or any(pairs[a + b] < UK_MIN_PAIR_SIGHTINGS for a, b in zip(w, w[1:]))
        ):
            dropped["mis-decoded"] += 1
            continue
        if w in russian:
            if tokens[w] == 0:
                dropped["russian, unused"] += 1
                continue
            ratio = (russian[w] / ru_total) / (c / uk_total)
            if ratio >= UK_RUSSIAN_RATIO and tokens[w] < UK_MIN_SHARE_OF_EXPECTED * c / scale:
                dropped["russian, rare"] += 1
                continue
        kept[w] = c
    # The full list does hold a few apostrophe words, typed with a backtick and seen once
    # (`ім`я` 1), so the larger of the two counts is kept.
    added = 0
    for w, n in tokens.items():
        scaled = max(1, round(n * scale))
        if "'" in w and scaled > kept.get(w, 0):
            kept[w] = scaled
            added += 1
    LOG.info(
        "ukrainian: %d of %d kept, scale %.2f, %s, %d apostrophe words added",
        len(kept), len(ukrainian), scale, dict(dropped), added,
    )
    rows = sorted(kept.items(), key=lambda r: -r[1])
    return rows[:MAX_WORDS]


def check_ukrainian_controls(rows: list[tuple[str, int]]) -> list[str]:
    """Control-set violations; empty when the cleaning did what it is for."""
    words = {w for w, _ in rows}
    bad = [f"{w} is Ukrainian but was dropped" for w in UK_CONTROL_KEEP if w not in words]
    bad += [f"{w} is Russian but was kept" for w in UK_CONTROL_DROP if w in words]
    bad += [f"{w} was not rebuilt" for w in UK_CONTROL_APOSTROPHE if w not in words]
    bad += [f"{w} is half a word but was kept" for w in UK_CONTROL_HALVES if w in words]
    bad += [f"{w} is mis-decoded text but was kept" for w in UK_CONTROL_JUNK if w in words]
    return bad


# ---------------------------------------------------------------------------
# Diacritics (it, pl, es, cs, fr, de, nl, no)
# ---------------------------------------------------------------------------
# Subtitle lists carry spellings with the accents left off, as words: Polish `sie`
# 87 050 beside `się`, Italian `perche` 489 341 against `perché` 417 508. Folded onto
# the accented word's trie node they are offered, and can lead. Subtitle counts cannot
# tell them from real pairs (`ze`/`że`, `e`/`è`), so written use decides: Tatoeba's
# sentences for the language, counted by exact spelling. Folding mirrors AccentFolder.
DIACRITIC_LANGS = ("it", "pl", "es", "cs", "fr", "de", "nl", "no", "ro", "pt", "pt_pt")
_FOLD = str.maketrans({
    ch: base
    for chars, base in (
        ("àáâäãåąæă", "a"), ("èéêëęě", "e"), ("ìíîï", "i"), ("òóôöõø", "o"), ("ùúûüů", "u"),
        ("çćč", "c"), ("ď", "d"), ("ñńň", "n"), ("ýÿ", "y"), ("ł", "l"), ("ř", "r"),
        ("śšșş", "s"), ("ťțţ", "t"), ("žźż", "z"),
    )
    for ch in chars
})


def fold_word(word: str) -> str:
    """The trie key: lowercase, accents folded, ß and œ as two letters, no hyphen."""
    return word.lower().replace("ß", "ss").replace("œ", "oe").replace("-", "").translate(_FOLD)


# A spelling Tatoeba writes at this share of its key or below is a typo of a sibling.
DIACRITIC_TYPO_RATE = 0.005
# The smallest share a real word of the pair holds: Czech `rada` (advice) is 1.9% beside
# `ráda`, so 3% keeps it, and 3% is the least that drops Polish `pojsc` (0 of 161).
DIACRITIC_REAL_SHARE = 0.03
DIACRITIC_ALPHA = 0.01
# Too few sightings to test: a plain spelling written at most once in a key seen this
# often is dropped too, unless subtitles carry it at twice the language's usual rate
# of left-off accents. That guard keeps Spanish `acuso` beside `acusó` (14.8x) and
# French `avise` beside `avisé`, and costs `envie`, `confie`.
DIACRITIC_TAIL_MIN_SIGHTINGS = 20
DIACRITIC_TAIL_RATIO = 2.0
# An accented spelling Tatoeba never writes, under 1% of its sibling, is a corrupt
# subtitle form (`moźe`, `będzię`, `píù`).
DIACRITIC_CORRUPT_SHARE = 0.01

DIACRITIC_CONTROL_KEEP = {
    "it": ("e", "da", "si", "ne", "la", "papa", "meta", "faro", "fini", "tento"),
    "pl": ("ze", "ja", "te", "maja", "piec", "pokaz", "racje", "role", "operacje"),
    "es": ("esta", "el", "tu", "si", "aun", "solo", "donde", "paso", "acuso", "curo"),
    "fr": ("a", "ou", "la", "du", "sur", "passe", "arrive", "amuses", "avise"),
    "cs": ("je", "se", "na", "byt", "rada", "tvar", "lez"),
    "de": ("schon", "musste", "wurde", "konnte", "dass", "spulen", "muhen"),
    "nl": ("een", "één", "ze"),
    "no": ("for", "vare", "bar", "sa", "do", "bade", "rad"),
    # The articulated forms (casa = casa + the) are plain spellings that are
    # words in their own right, as are par (I seem) beside păr (hair), var
    # (lime) beside văr (cousin), tine (pe tine, you) beside ține (holds),
    # pana (the feather) beside până (until) and pană (feather), sa (his/her)
    # beside să, and asta (this, colloquial) beside ăsta.
    "ro": ("casa", "fata", "masa", "seara", "par", "var", "tine", "pana", "sa", "asta"),
    "pt": ("e", "da", "esta", "por", "pais", "sabia", "secretaria"),
    "pt_pt": ("e", "da", "esta", "por", "pais", "sabia", "secretaria"),
}
DIACRITIC_CONTROL_DROP = {
    "it": ("perche", "piu", "gia", "cosi", "puo", "cioe", "percio", "tornero"),
    "pl": ("sie", "moze", "juz", "byc", "pojsc", "jesli", "wiec", "czesc", "diabla", "sprawdzic"),
    "es": ("tambien", "aqui", "asi", "dia", "estan", "capitan", "podriamos"),
    "fr": ("ca", "etait", "etre", "tres", "ete", "meme", "cherie", "espere"),
    "cs": ("neni", "ja", "ted", "dekuji", "proste"),
    "de": ("fur", "uber", "mussen", "konnen", "ausserdem"),
    "nl": ("ideeen", "italie"),
    "no": ("pa", "ma", "na", "fa", "ogsa", "forste"),
    "ro": ("si", "in", "maine", "fara", "cand", "atat", "sti", "baiat", "masina", "asa"),
    "pt": ("voce", "nao", "entao", "tambem", "ate", "ja", "sao", "mae"),
    "pt_pt": ("voce", "nao", "entao", "tambem", "ate", "ja", "sao", "mae"),
}


def _poisson_le(k: int, lam: float) -> float:
    """P(X <= k) for a Poisson mean, summed in log space so a large mean cannot underflow."""
    if k < 0:
        return 0.0
    if lam <= 0:
        return 1.0
    logs = [i * math.log(lam) - lam - math.lgamma(i + 1) for i in range(k + 1)]
    top = max(logs)
    return min(1.0, math.exp(top) * sum(math.exp(x - top) for x in logs))


def _is_typo(written: int, seen: int) -> bool:
    """Written count fits the typo rate and does not fit a real word's share."""
    fits_typo = written == 0 or 1.0 - _poisson_le(written - 1, DIACRITIC_TYPO_RATE * seen) >= DIACRITIC_ALPHA
    return fits_typo and _poisson_le(written, DIACRITIC_REAL_SHARE * seen) < DIACRITIC_ALPHA


def _italian_tense_pair(plain: str, spellings: set[str]) -> bool:
    """`tento`/`tentò`: present and past of one verb. Subtitles strip Italian accents half
    the time, so the ratio guard cannot see these; a future (`tornero`) has r before the o."""
    return (
        len(plain) > 2
        and plain[-1] == "o"
        and plain[-2] not in "aeiour"
        and plain[:-1] + "ò" in spellings
    )


def tatoeba_tokens(compressed: bytes, lang: str) -> collections.Counter[str]:
    """Every token of the language's Tatoeba sentences, lowercased, by exact spelling."""
    tokens: collections.Counter[str] = collections.Counter()
    text = bz2.decompress(compressed).decode("utf-8", errors="replace")
    for line in text.splitlines():
        parts = line.split("\t", 2)
        if len(parts) != 3:
            continue
        for tok in parts[2].split():
            t = TOKEN_STRIP_RE.sub("", normalise(lang, tok.lower()))
            if t:
                tokens[t] += 1
    return tokens


def _diacritic_verdicts(
    lang: str, rows: list[tuple[str, int]], tokens: collections.Counter[str]
) -> tuple[dict[str, str], list[tuple[str, str, float]], dict[str, str], list[float]]:
    """Plain spellings Tatoeba settles as typos, plain ones it saw too rarely to test, corrupt
    accented ones, and the settled typos' rates against their accented spellings."""
    groups: dict[str, dict[str, int]] = collections.defaultdict(dict)
    for w, c in rows:
        low = w.lower()
        groups[fold_word(w)][low] = groups[fold_word(w)].get(low, 0) + c
    plain_drops: dict[str, str] = {}
    other_drops: dict[str, str] = {}
    tail: list[tuple[str, str, float]] = []
    ratios: list[float] = []
    for key, spellings in groups.items():
        if len(spellings) < 2 or all(s == key for s in spellings):
            continue
        seen = sum(tokens[s] for s in spellings)
        best = max(spellings, key=lambda s: (tokens[s], spellings[s]))
        if tokens[best] == 0:
            continue
        for s, count in spellings.items():
            if s == best:
                continue
            if s == key:
                accented = sum(c for t, c in spellings.items() if t != key)
                if lang == "it" and _italian_tense_pair(s, set(spellings)):
                    continue
                if _is_typo(tokens[s], seen):
                    plain_drops[s] = best
                    ratios.append(count / accented)
                elif tokens[s] <= 1 and seen >= DIACRITIC_TAIL_MIN_SIGHTINGS:
                    tail.append((s, best, count / accented))
            elif tokens[s] == 0 and count < DIACRITIC_CORRUPT_SHARE * spellings[best]:
                other_drops[s] = best
    return plain_drops, tail, other_drops, ratios


def diacritic_usual_rate(
    lang: str, rows: list[tuple[str, int]], tokens: collections.Counter[str]
) -> float:
    """The language's usual rate of left-off accents, from the spellings Tatoeba settled."""
    return _median(_diacritic_verdicts(lang, rows, tokens)[3])


def _median(ratios: list[float]) -> float:
    return sorted(ratios)[len(ratios) // 2] if ratios else 0.0


def clean_diacritics(
    lang: str,
    rows: list[tuple[str, int]],
    tokens: collections.Counter[str],
    usual: float | None = None,
) -> tuple[list[tuple[str, int]], dict[str, str]]:
    """Rows with left-off-accent and corrupt spellings removed, and what each was moved to.

    A removed spelling's count goes to its key's most-written spelling, in place, so every
    other row keeps its text and position. [usual] pins the rate the tail rule compares
    against; None reads it off [rows].
    """
    plain_drops, tail, other_drops, ratios = _diacritic_verdicts(lang, rows, tokens)
    if usual is None:
        usual = _median(ratios)
    tail_drops = {s: b for s, b, r in tail if usual > 0 and r < DIACRITIC_TAIL_RATIO * usual}
    drops = {**plain_drops, **tail_drops, **other_drops}
    moved: dict[str, int] = collections.Counter()
    for w, c in rows:
        if w.lower() in drops:
            moved[drops[w.lower()]] += c
    # One display form per spelling takes the moved count: the most frequent, the first on a tie.
    receivers: dict[str, tuple[str, int]] = {}
    for w, c in rows:
        low = w.lower()
        if low in moved and (low not in receivers or c > receivers[low][1]):
            receivers[low] = (w, c)
    out: list[tuple[str, int]] = []
    credited: set[str] = set()
    for w, c in rows:
        low = w.lower()
        if low in drops:
            continue
        if low in receivers and receivers[low][0] == w and low not in credited:
            credited.add(low)
            c += moved[low]
        out.append((w, c))
    LOG.info(
        "%s diacritics: %d left-off spellings, %d by the tail rule (usual rate %.3f), %d corrupt, %d rows out",
        lang, len(plain_drops), len(tail_drops), usual, len(other_drops), len(rows) - len(out),
    )
    return out, drops


def check_diacritic_controls(lang: str, rows: list[tuple[str, int]]) -> list[str]:
    """Control-set violations; empty when the cleaning kept the real pairs and dropped the rest."""
    words = {w.lower() for w, _ in rows}
    bad = [f"{w} is a word but was dropped" for w in DIACRITIC_CONTROL_KEEP.get(lang, ()) if w not in words]
    bad += [f"{w} is a left-off accent but was kept" for w in DIACRITIC_CONTROL_DROP.get(lang, ()) if w in words]
    return bad


# ---------------------------------------------------------------------------
# Portuguese hyphenated words (pt_pt and pt)
# ---------------------------------------------------------------------------
# Portugal writes enclitic pronouns with a hyphen (`diz-me`, `fazê-lo`, `lembras-te`) and so do
# its compounds (`bem-vindo`, `segunda-feira`). They go in on top of the plain list, so no plain
# row leaves it. The hyphen is silent in the key, so `diz-me` is stroked as `dizme`. The full
# list holds 6 932 such rows at the list's last count (71) or more; the accent pass drops 11
# (`da-me`, `disses-te`).
# Brazil writes the same compounds and, in writing, the enclitics, but its full list was split at
# the hyphen: no row of 848 043 holds one. Those rows are Tatoeba's (tatoeba_hyphen_rows).
HYPHEN_LANGS = ("pt_pt", "pt")
HYPHEN_TATOEBA_LANGS = ("pt",)
_PT_HYPHEN_RE = re.compile(r"^[a-záâãàçéêíóôõúü]+(?:['-][a-záâãàçéêíóôõúü]+)*$")
HYPHEN_WORD_RE = {"pt_pt": _PT_HYPHEN_RE, "pt": _PT_HYPHEN_RE}
# A hyphenated row on a plain row's key under this share of it is the `disseste` typo class
# (`ouvis-te` 228 against `ouviste` 20 062) or too rare beside it to take a bar place; 70 of
# 186 such rows. `vi-a` (0.27 of `via`) and `lembras-te` (9.9x `lembraste`) stay.
HYPHEN_TWIN_SHARE = 0.2
# Crowding: of the list's 2 000 commonest words one loses its stroke lead with every row at 90
# or more (`prontos`), none at 110 or 150 (ListSizeProbe). 150 keeps a step of margin: 3 846
# rows, 91.9% of the hyphenated use; 325 of 379 sampled lead by stroke, all by taps.
# Brazil's counts are bounded by a piece's (`fazê-lo` 79, under the plain list's last count), so
# its floor is Tatoeba's use, HYPHEN_MIN_SEEN; a count of 1 would mark a slip row.
HYPHEN_MIN_COUNT = {"pt_pt": 150, "pt": 2}
# Brazil: of the list's 2 000 commonest words one loses its stroke lead with every word Tatoeba
# writes once (`celular`), none at 2 or more. 3 keeps a step of margin: 1 653 rows, 68% of the
# hyphenated use; 802 of 885 sampled lead by stroke, all by taps.
HYPHEN_MIN_SEEN = 3
HYPHEN_CONTROL_KEEP = {
    "pt_pt": ("diz-me", "dá-me", "lembras-te", "bem-vindo", "segunda-feira", "vi-a", "e-mail"),
    "pt": ("segunda-feira", "bem-vindo", "guarda-chuva", "diga-me", "fazê-lo", "e-mail"),
}
HYPHEN_CONTROL_DROP = {
    "pt_pt": ("disses-te", "da-me", "ouvis-te", "percebes-te"),
    "pt": ("fá-la", "conheci-a", "sê-lo"),
}


def tatoeba_hyphen_rows(
    lang: str, raw: str, plain: list[tuple[str, int]], tokens: collections.Counter[str]
) -> list[tuple[str, int]]:
    """Hyphenated words Tatoeba writes HYPHEN_MIN_SEEN times or more, counted on [plain]'s scale.

    Tatoeba's count times the median list / Tatoeba ratio of the common plain words, and never
    above the full list's ([raw]) count of the rarest piece: the source split the word, so each
    of its uses was counted there.
    """
    ratios = sorted(c / tokens[w] for w, c in plain[:5000] if tokens[w] >= 20)
    scale = ratios[len(ratios) // 2]
    pieces = dict(parse_unigrams(raw, WORD_RE[lang], lang, limit=None))
    LOG.info("%s hyphen rows: %.0f list uses a Tatoeba use, over %d words", lang, scale, len(ratios))
    return [
        (w, min(round(scale * n), *(pieces.get(p, 0) for p in w.split("-"))))
        for w, n in sorted(tokens.items(), key=lambda kv: (-kv[1], kv[0]))
        if "-" in w and n >= HYPHEN_MIN_SEEN and len(w) <= MAX_WORD_LEN and HYPHEN_WORD_RE[lang].match(w)
    ]


def hyphen_rows(
    lang: str, raw: str, plain: list[tuple[str, int]], tokens: collections.Counter[str]
) -> list[tuple[str, int]]:
    """The hyphenated rows for [plain] at HYPHEN_MIN_COUNT or more, cleaned: the full list's, or
    Tatoeba's where that list has none."""
    source = (
        tatoeba_hyphen_rows(lang, raw, plain, tokens)
        if lang in HYPHEN_TATOEBA_LANGS
        else parse_unigrams(raw, HYPHEN_WORD_RE[lang], lang, limit=None)
    )
    rows = [(w, c) for w, c in source if "-" in w and c >= HYPHEN_MIN_COUNT[lang]]
    out, _ = clean_diacritics(lang, plain + rows, tokens, usual=diacritic_usual_rate(lang, plain, tokens))
    keys: dict[str, int] = {}
    for w, c in plain:
        k = fold_word(w)
        keys[k] = max(keys.get(k, 0), c)
    kept = [
        (w, c) for w, c in out
        if "-" in w and not (fold_word(w) in keys and c < HYPHEN_TWIN_SHARE * keys[fold_word(w)])
    ]
    if lang not in HYPHEN_TATOEBA_LANGS:
        return kept
    # An estimate never takes a key from a word the list counted: `vê-la` stays behind `vela`,
    # `faça-o` behind `facão` (9 such keys).
    return [(w, min(c, keys[fold_word(w)] - 1) if fold_word(w) in keys else c) for w, c in kept]


def with_hyphen_rows(
    lang: str, raw: str, plain: list[tuple[str, int]], tokens: collections.Counter[str]
) -> tuple[list[tuple[str, int]], list[str]]:
    """[plain] with its hyphenated rows merged by count, plain rows first on a tie; control misses."""
    added = hyphen_rows(lang, raw, plain, tokens)
    # Merged, not sorted: the accent pass sums counts in place, so a committed list is not strictly
    # in order, and a sort would move its plain rows.
    rest = sorted(added, key=lambda r: -r[1])
    merged: list[tuple[str, int]] = []
    i = 0
    for row in plain:
        while i < len(rest) and rest[i][1] > row[1]:
            merged.append(rest[i])
            i += 1
        merged.append(row)
    merged += rest[i:]
    words = {w for w, _ in merged}
    bad = [f"{w} is a word but was left out" for w in HYPHEN_CONTROL_KEEP[lang] if w not in words]
    bad += [f"{w} is a typo but was kept" for w in HYPHEN_CONTROL_DROP[lang] if w in words]
    LOG.info("%s hyphen rows: %d added on %d", lang, len(added), len(plain))
    return merged, bad


def hyphen_existing(args: argparse.Namespace, lang: str) -> int:
    """Offline over the committed list: its plain rows as they are, the hyphenated rows on top."""
    path = args.out_dir / f"{lang}_wordlist.txt"
    plain = [(w, c) for w, c in read_wordlist(path) if "-" not in w]
    raw = (
        args.wordlist_file.read_text(encoding="utf-8")
        if args.wordlist_file
        else fetch(WORDLIST_FULL_URL_TMPL.format(lang=FREQUENCYWORDS_DIR.get(lang, lang)))
    )
    blob = (
        args.bigrams_file.read_bytes()
        if args.bigrams_file
        else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=TATOEBA_LANG_CODE[lang]), binary=True)
    )
    LOG.info("sources: wordlist sha256 %s, sentences sha256 %s",
             hashlib.sha256(raw.encode("utf-8")).hexdigest(), hashlib.sha256(blob).hexdigest())
    merged, bad = with_hyphen_rows(lang, raw, plain, tatoeba_tokens(blob, lang))
    if bad:
        for b in bad:
            LOG.error("hyphen control: %s", b)
        return 1
    if args.dry_run:
        return 0
    path.write_text("".join(f"{w}\t{c}\n" for w, c in merged), encoding="utf-8")
    LOG.info("wrote %s (%d rows)", path, len(merged))
    return 0


# ---------------------------------------------------------------------------
# European Portuguese spelling (pt_pt only)
# ---------------------------------------------------------------------------
# The 1990 agreement, in force in Portugal since 2015, drops a silent c or p before c, ç or t
# (acção to ação, óptimo to ótimo). The 2018 subtitles still write the old spelling 2 to 4
# times out of 5, so both reach the list, and a swipe for `ação` passes the c key's
# neighbourhood and reads `acção` first. An old spelling goes to the reformed one, counts
# summed, when the full list writes the reformed one too: never a spelling of our own.
# Kept: consonants Portugal pronounces (facto, contacto, carácter), a word the dropped letter
# would turn into another (pacto to pato, apto to ato), names and English. Each kept stem was
# read by hand against the list's pairs; the rewritten rows are listed by the generator's
# dry run.
PRE_REFORM_LANGS = ("pt_pt",)
# The reformed spelling's least count against the old one: under it a pair is a subtitle
# typo (`helicótero` 1 beside `helicóptero` 5 802, `intato` 6 beside `intacto` 971).
PRE_REFORM_MIN_SHARE = 0.03
PRE_REFORM_MIN_COUNT = 5
PRE_REFORM_VOWELS = "aeiouáâãàéêíóôõú"
PRE_REFORM_KEEP_WORDS = frozenset((
    "facto", "factos", "tacto", "artefacto", "artefactos", "estupefacto", "estupefacta",
    "act", "uct", "dept", "project", "electric", "benedict", "connecticut", "galactica", "ricci",
))
PRE_REFORM_KEEP_STEMS = (
    # Pronounced in Portugal, or kept by both spellings the agreement allows there.
    "contact", "impact", "intact", "compact", "invict", "convic", "ficç", "fricç", "sucç",
    "dicç", "carác", "caract", "secç", "subsecç", "sept", "sépt", "facç", "cact", "adapt", "abrupt",
    "corrup", "interrup", "erup", "egípc", "núpc", "bact", "intelect", "helicópt", "occip",
    "icter", "neptun", "expect", "veredict", "galáct", "intergaláct", "crípt",
    "opta", "opte", "opto", "optá", "optou", "optei", "opção", "opções",
    # Another word once the letter goes: pacto/pato, apto/ato, rapto/rato, captar/catar.
    "pact", "apt", "inapt", "rapt", "capt", "conect",
    # Names and English.
    "victor", "víctor", "victoria", "baptist", "becca", "rebecca", "gupta", "octav", "octáv",
    "cappucc",
)


PRE_REFORM_CONTROL_KEEP = ("facto", "contacto", "fato", "pacto", "apto", "carácter", "ação", "ótimo")
PRE_REFORM_CONTROL_DROP = ("acção", "óptimo", "actual", "director", "projecto", "exactamente")


def check_reform_controls(rows: list[tuple[str, int]]) -> list[str]:
    """Control-set violations; empty when the old spellings went and the kept words stayed."""
    words = {w for w, _ in rows}
    bad = [f"{w} is kept in Portugal but was moved" for w in PRE_REFORM_CONTROL_KEEP if w not in words]
    bad += [f"{w} is an old spelling but was kept" for w in PRE_REFORM_CONTROL_DROP if w in words]
    return bad


def _silent_positions(word: str) -> list[int]:
    """Where an old spelling may hold a silent c or p: after a vowel, before c (then e or i), ç or t."""
    return [
        i for i in range(1, len(word) - 1)
        if word[i] in "cp"
        and word[i - 1] in PRE_REFORM_VOWELS
        and (word[i + 1] in "çt" or (word[i + 1] == "c" and i + 2 < len(word) and word[i + 2] in "ei"))
    ]


def _pre_reform_kept(word: str) -> bool:
    return word in PRE_REFORM_KEEP_WORDS or word.startswith(PRE_REFORM_KEEP_STEMS)


def reform_pairs(rows: list[tuple[str, int]], cut: int = MAX_WORDS) -> dict[str, str]:
    """Old spelling to reformed spelling, for every row the list would ship that the full list
    writes both ways. Rows past the cut never ship, so they are read as evidence only; each
    row moved lets one more in, so the cut is widened until no new row comes in."""
    # The reformed spelling as written, else its key's commonest spelling: the accent pass has
    # folded a left-off `otimo` into `ótimo`, so `optimo` goes there.
    counts = dict(rows)
    by_key: dict[str, tuple[str, int]] = {}
    for w, c in rows:
        k = fold_word(w)
        if k not in by_key or c > by_key[k][1]:
            by_key[k] = (w, c)
    pairs: dict[str, str] = {}
    start = 0
    while start < min(cut, len(rows)):
        end = min(cut, len(rows))
        pairs.update(_reform_range(rows[start:end], counts, by_key))
        start, cut = end, MAX_WORDS + len(pairs)
    return pairs


def _reform_range(
    rows: list[tuple[str, int]], counts: dict[str, int], by_key: dict[str, tuple[str, int]]
) -> dict[str, str]:
    pairs: dict[str, str] = {}
    for w, c in rows:
        pos = _silent_positions(w)
        if not pos or _pre_reform_kept(w):
            continue
        best: tuple[str, int] | None = None
        for r in range(len(pos), 0, -1):
            for drop in itertools.combinations(pos, r):
                cand = "".join(ch for i, ch in enumerate(w) if i not in drop)
                found = (cand, counts[cand]) if cand in counts else by_key.get(fold_word(cand))
                if found and found[1] >= max(PRE_REFORM_MIN_COUNT, PRE_REFORM_MIN_SHARE * c) and (
                    best is None or found[1] > best[1]
                ):
                    best = found
            if best:
                break
        if best:
            pairs[w] = best[0]
    return pairs


def reform_spelling(rows: list[tuple[str, int]]) -> tuple[list[tuple[str, int]], dict[str, str]]:
    """Rows with each old spelling's count moved to its reformed spelling, re-sorted by count."""
    pairs = reform_pairs(rows)
    merged: dict[str, int] = {}
    for w, c in rows:
        key = pairs.get(w, w)
        merged[key] = merged.get(key, 0) + c
    LOG.info("pre-reform: %d old spellings moved to their reformed spelling", len(pairs))
    return sorted(merged.items(), key=lambda kv: -kv[1]), pairs


def reformed_unigrams(
    args: argparse.Namespace, lang: str, word_re: re.Pattern[str]
) -> tuple[list[tuple[str, int]], bytes]:
    """The full list, accents cleaned, old spellings moved, cut to MAX_WORDS; and the Tatoeba blob.

    The accent pass goes first so a corrupt sibling (`accão` beside `acção`) folds into the old
    spelling before it moves; run after, it would find `accão` alone on its key and keep it.
    """
    raw = (
        args.wordlist_file.read_text(encoding="utf-8")
        if args.wordlist_file
        else fetch(WORDLIST_FULL_URL_TMPL.format(lang=FREQUENCYWORDS_DIR.get(lang, lang)))
    )
    blob = (
        args.bigrams_file.read_bytes()
        if args.bigrams_file
        else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=TATOEBA_LANG_CODE[lang]), binary=True)
    )
    LOG.info("sources: wordlist sha256 %s, sentences sha256 %s",
             hashlib.sha256(raw.encode("utf-8")).hexdigest(), hashlib.sha256(blob).hexdigest())
    rows = parse_unigrams(raw, word_re, lang, limit=None)
    tokens = tatoeba_tokens(blob, lang)
    rows, _ = clean_diacritics(lang, rows, tokens, usual=diacritic_usual_rate(lang, rows[:MAX_WORDS], tokens))
    before = dict(rows)
    rows, pairs = reform_spelling(rows)
    if args.reform_report:
        args.reform_report.write_text(
            "".join(f"{w}\t{before[w]}\t{r}\t{before[r]}\n"
                    for w, r in sorted(pairs.items(), key=lambda kv: -before[kv[0]])),
            encoding="utf-8",
        )
    rows = rows[:MAX_WORDS]
    if lang in HYPHEN_LANGS:
        rows, bad = with_hyphen_rows(lang, raw, rows, tokens)
        for b in bad:
            LOG.error("hyphen control: %s", b)
        if bad:
            raise ValueError("hyphen controls failed")
    return rows, blob


def clean_existing(lang: str, out_dir: Path, blob: bytes, dry_run: bool) -> int:
    """Offline over the committed <lang>_wordlist.txt: the diacritics pass, rewritten in place."""
    path = out_dir / f"{lang}_wordlist.txt"
    rows = [
        (w, int(c))
        for w, c in (line.split("\t") for line in path.read_text(encoding="utf-8").splitlines())
    ]
    cleaned, drops = clean_diacritics(lang, rows, tatoeba_tokens(blob, lang))
    violations = check_diacritic_controls(lang, cleaned)
    if violations:
        for v in violations:
            LOG.error("diacritic control: %s", v)
        return 1
    if dry_run:
        for s, b in sorted(drops.items()):
            LOG.info("  %s -> %s", s, b)
        LOG.info("dry run: %s %d -> %d rows", path, len(rows), len(cleaned))
        return 0
    path.write_text("".join(f"{w}\t{c}\n" for w, c in cleaned), encoding="utf-8")
    LOG.info("cleaned %s: %d -> %d rows", path, len(rows), len(cleaned))
    return 0


def tatoeba_bigrams(
    compressed: bytes, vocab: set[str], word_re: re.Pattern[str], lang: str = "en"
) -> list[tuple[str, str, int]]:
    """Count adjacent in-vocabulary word pairs over Tatoeba sentences.

    Format: 'id<TAB>lang<TAB>sentence' per line, bz2-compressed.
    """
    counts: collections.Counter[tuple[str, str]] = collections.Counter()
    text = bz2.decompress(compressed).decode("utf-8", errors="replace")
    sentences = 0
    for line in text.splitlines():
        parts = line.split("\t", 2)
        if len(parts) != 3:
            continue
        sentences += 1
        tokens = [
            t
            for t in (
                TOKEN_STRIP_RE.sub("", normalise(lang, tok.lower()))
                for tok in parts[2].split()
            )
            if t and word_re.match(t) and t in vocab
        ]
        for w1, w2 in zip(tokens, tokens[1:]):
            counts[(w1, w2)] += 1
    LOG.info("tatoeba: %d sentences, %d distinct bigrams", sentences, len(counts))
    # Hapax pairs are mostly tokenization noise and would bloat the asset.
    rows = [(w1, w2, c) for (w1, w2), c in counts.items() if c >= 2]
    rows.sort(key=lambda r: -r[2])
    return rows[:MAX_BIGRAMS]


def parse_aosp_combined(path: Path, max_primary_count: int) -> list[tuple[str, int]]:
    """Words from an AOSP LatinIME wordlist.combined file (HeliBoard mirror).

    The format stores log-quantized frequencies f in 0..255. They are mapped
    back onto the primary list's raw-count scale via count = M^(f/255), the
    inverse of the quantizer, so merged words rank sensibly against
    OpenSubtitles counts. Abbreviations and possibly-offensive entries are
    skipped (they would surface in suggestions with no way to filter later).
    """
    rows: list[tuple[str, int]] = []
    word_re_any = re.compile(r"\bword=([^,]+),f=(\d+)")
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line.startswith("word="):
            continue
        if "abbreviation" in line or "possibly_offensive=true" in line:
            continue
        m = word_re_any.match(line)
        if not m:
            continue
        word = m.group(1).lower()
        f = int(m.group(2))
        count = max(1, int(max_primary_count ** (f / 255.0)))
        rows.append((word, count))
    return rows


def contraction_freq(misspelled: str, contracted: str, freq: dict[str, int]) -> int:
    """Estimated corpus count of a contraction: min(misspelling * R, stem).

    The min covers three cases. Where the stem is not an English word the
    proxy overshoots and the min returns the stem, the exact answer ("don't"
    4158644, "needn't" 5234). Where the stem is a real word it caps the
    estimate ("won't" 571621). Where the misspelling is absent the stem is all
    there is.

    Accepted: "can't" lands ~3x high (the 't residual says ~1.1M) and
    "it's"/"let's" take their whole stem, so the 's family over-allocates
    against the 14291013 available. All three are within 0.05 fw, inside twice
    the proxy's validated error.
    """
    stem = contracted.split("'")[0]
    if contracted in CLITIC_SPLIT:
        clitic = contracted.split("'")[1]
        share = CLITIC_SPLIT[contracted] / TATOEBA_CLITIC_TOTALS[clitic]
        return int(share * CLITIC_TOTALS[clitic])
    proxy: float | None = None
    if misspelled in freq:
        proxy = freq[misspelled] * CONTRACTION_PROXY_RATIO
    elif misspelled in CONTRACTION_ANALOGY:
        sibling, mine, theirs = CONTRACTION_ANALOGY[misspelled]
        if sibling in freq and mine in freq and theirs in freq:
            proxy = freq[sibling] * CONTRACTION_PROXY_RATIO * freq[mine] / freq[theirs]
    ceiling = freq.get(stem)
    if proxy is not None and ceiling is not None:
        return int(min(proxy, ceiling))
    if proxy is not None:
        return int(proxy)
    return ceiling if ceiling is not None else CONTRACTION_FALLBACK_FREQ


def augment_contractions(
    rows: list[tuple[str, int]], lang: str, refresh: bool = False
) -> list[tuple[str, int]]:
    """Add apostrophe contraction forms, re-sorted by descending frequency.

    Each form's frequency is estimated by [contraction_freq] from rows already
    in the MIT FrequencyWords list, so no new corpus or licence is involved. An
    apostrophe form already present is left untouched unless [refresh], which
    recomputes it in place so a re-run corrects a stale value.
    """
    mapping = CONTRACTIONS.get(lang)
    if not mapping:
        return rows
    freq = {w: c for w, c in rows}
    # Estimate every form against the original counts, so a refreshed form can
    # never feed another form's estimate (order-independent, re-runnable).
    added: list[tuple[str, int]] = []
    refreshed: dict[str, int] = {}
    for misspelled, contracted in mapping.items():
        value = contraction_freq(misspelled, contracted, freq)
        if contracted not in freq:
            added.append((contracted, value))
        elif refresh and freq[contracted] != value:
            refreshed[contracted] = value
    if not added and not refreshed:
        return rows
    LOG.info(
        "%s: added %d contraction forms, refreshed %d", lang, len(added), len(refreshed)
    )
    rows = [(w, refreshed.get(w, c)) for w, c in rows]
    return sorted(rows + added, key=lambda r: -r[1])


def augment_existing(lang: str, out_dir: Path, dry_run: bool, refresh: bool) -> int:
    """Offline: load the committed <lang>_wordlist.txt, add contraction forms,
    rewrite it. No download and no bigram regeneration.

    With [refresh] this is also the item-18 repair path. It runs offline
    because every input the estimator needs (stems, misspellings) is in the
    committed asset, so the diff is only the contraction rows and measurements
    taken against the asset stay valid.
    """
    path = out_dir / f"{lang}_wordlist.txt"
    if not path.exists():
        LOG.error("wordlist not found: %s", path)
        return 1
    rows: list[tuple[str, int]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        if len(parts) != 2 or not parts[1].isdigit():
            continue
        rows.append((parts[0], int(parts[1])))
    before = dict(rows)
    rows = augment_contractions(rows, lang, refresh=refresh)
    if dry_run:
        for word, count in sorted(rows, key=lambda r: -r[1]):
            if "'" in word and before.get(word) != count:
                LOG.info("  %-11s %10s -> %10d", word, before.get(word, "-"), count)
        LOG.info("dry run: %s %d -> %d rows", path, len(before), len(rows))
        return 0
    path.write_text("".join(f"{w}\t{c}\n" for w, c in rows), encoding="utf-8")
    LOG.info("augmented %s: %d -> %d rows", path, len(before), len(rows))
    return 0


# ---------------------------------------------------------------------------
# Short rows a slip writes (en, it)
# ---------------------------------------------------------------------------
# Subtitle lists keep two- and three-letter rows one key off a far commoner word: `kr` 231
# beside `or`, `thr` 274 beside `the`, `jt` beside `it`. A tapped slip then spells a list word
# and is written as typed. These rows are set to count 1: still words, written as typed when
# nothing close leads, but a word one key off outscores them. The list is by hand: every row
# whose neighbour is 1 000 or 3 000 times as frequent (en 148 to 434 rows) also rewrote kept
# words, Italian `ke` among them.
SHORT_JUNK_ROWS = {"en": ("kr", "thr", "jt"), "it": ("jt",)}
SHORT_JUNK_LANGS = tuple(SHORT_JUNK_ROWS)
SHORT_JUNK_LETTERS = (2, 3)
# A listed row must have a neighbour (one letter moved to an adjacent key, or two letters
# swapped) this many times as frequent, as a share of its own list, in either list. The listed
# rows read 5 488 (`kr`, `or`) to 83 072 (`thr`, `the`); `lf` against `of` reads 488.
SHORT_JUNK_RATIO = 1000.0
# Same row 1.0, the row above or below 1.118 (half-key stagger), two keys away 2.0.
SHORT_JUNK_KEY_REACH = 1.25
_QWERTY_ROWS = ("qwertyuiop", "asdfghjkl", "zxcvbnm")
_QWERTY_POS = {
    ch: (x + (0.0, 0.5, 1.5)[r], float(r)) for r, row in enumerate(_QWERTY_ROWS) for x, ch in enumerate(row)
}
_QWERTY_NEAR = {
    a: tuple(b for b in _QWERTY_POS if b != a and math.dist(_QWERTY_POS[a], _QWERTY_POS[b]) <= SHORT_JUNK_KEY_REACH)
    for a in _QWERTY_POS
}


def read_wordlist(path: Path) -> list[tuple[str, int]]:
    return [
        (w, int(c))
        for w, c in (line.split("\t") for line in path.read_text(encoding="utf-8").splitlines() if line)
    ]


def slip_ratio(word: str, lang: str, lists: dict[str, list[tuple[str, int]]]) -> tuple[float, str]:
    """[word]'s commonest neighbour in any list, as a share over [word]'s share of [lang]'s list."""
    shares: dict[str, dict[str, float]] = {}
    for code, rows in lists.items():
        total = sum(c for _, c in rows)
        table: dict[str, float] = collections.defaultdict(float)
        for w, c in rows:
            table[fold_word(w)] += c / total
        shares[code] = table
    key = fold_word(word)
    share = shares[lang].get(key, 0.0)
    if share == 0.0:
        return 0.0, ""
    near = {key[:i] + b + key[i + 1:] for i, a in enumerate(key) for b in _QWERTY_NEAR.get(a, ())}
    near |= {key[:i] + key[i + 1] + key[i] + key[i + 2:] for i in range(len(key) - 1)}
    near.discard(key)
    best = (0.0, "")
    for code, table in shares.items():
        for n in near:
            if table.get(n, 0.0) / share > best[0]:
                best = (table[n] / share, n if code == lang else f"{n}:{code}")
    return best


def short_junk(lang: str, out_dir: Path, dry_run: bool) -> int:
    """Offline over the committed list: the slip rows set to count 1, in place.

    Every other row keeps its line and count, so the pass can run again with no change.
    """
    if lang not in SHORT_JUNK_ROWS:
        LOG.error("%s has no short-row pass", lang)
        return 1
    lists = {code: read_wordlist(out_dir / f"{code}_wordlist.txt") for code in SHORT_JUNK_LANGS}
    rows = lists[lang]
    counts = dict(rows)
    bad = []
    for w in SHORT_JUNK_ROWS[lang]:
        ratio, near = slip_ratio(w, lang, lists)
        if len(w) not in SHORT_JUNK_LETTERS or w not in counts:
            bad.append(f"{w} is not a short row of the list")
        elif counts[w] > 1 and ratio < SHORT_JUNK_RATIO:
            bad.append(f"{w} is {ratio:.0f}x under {near}, not a slip row")
        else:
            LOG.info("  %-4s %8d  %9.0fx  %s", w, counts[w], ratio, near)
    if bad:
        for v in bad:
            LOG.error("short-row check: %s", v)
        return 1
    rewritten = [(w, 1 if w in SHORT_JUNK_ROWS[lang] else c) for w, c in rows]
    LOG.info("%s: %d slip rows set to count 1", lang, sum(1 for a, b in zip(rows, rewritten) if a != b))
    if dry_run:
        return 0
    path = out_dir / f"{lang}_wordlist.txt"
    path.write_text("".join(f"{w}\t{c}\n" for w, c in rewritten), encoding="utf-8")
    LOG.info("rewrote %s", path)
    return 0

# ---------------------------------------------------------------------------
# Tail lists (de, nl, no, pl, it)
# ---------------------------------------------------------------------------
# The rows past the bundled list, decoded as a second tier beside it: the list's lead stays
# and the tail's words join the rest of the bar. Merged into the list, the same rows lost
# Italian labelled rows at every size; as a tier none was lost. Compounds are most of what
# the 50 000-row German list misses (`Steuerreform`, `Fernsehauftritt`).
TAIL_LANGS = ("de", "nl", "no", "pl", "it")
# A setting reload with three languages at 200 000 rows each peaked at 96.6 MB, over the
# 85 MB bound; 100 000 tail rows fit.
TAIL_ROWS = 100_000
# Below 5 subtitle sightings a row is mostly names and typos.
TAIL_MIN_COUNT = 5
# The diacritics pass's usual rate falls past the list (0.002 at 300 000 rows) and German
# `ausserdem` is kept; the tail is cleaned at the rate the bundled list was.
TAIL_RATE_ROWS = MAX_WORDS
TAIL_TOP_LINE = "#top"

# German compounds Tatoeba saw fewer than CASE_MIN_SIGHTINGS times take a capital from
# their head: a list noun of 4 letters or more the list writes mostly with a capital, after
# a prefix that is itself a list word (or one with a linking s, es, n, en, e, er), with no
# adjective or adverb ending; or a noun suffix. Held out on the 5 718 tail rows Tatoeba
# settles: 1 268 capitalized, 1 251 right (98.7%). Lowercase is wrong on all 2 966 nouns.
COMPOUND_MIN_HEAD = 4
COMPOUND_MIN_PREFIX = 3
COMPOUND_NOUN_SUFFIXES = ("keit", "heit", "ung", "schaft", "tät", "ismus", "tion")
COMPOUND_LINKS = ("s", "es", "n", "en", "e", "er")
COMPOUND_ADJECTIVE_ENDINGS = (
    "isch", "ig", "lich", "haft", "end", "bar", "sam", "los", "voll", "reich", "arm", "frei",
    "est", "st", "en", "ern", "eln", "weise", "fach", "falls", "mal",
)
COMPOUND_INFLECTIONS = ("", "e", "en", "er", "es", "em", "n", "s")
COMPOUND_CONTROL_UPPER = ("vollständigkeit", "fernsehauftritt", "steuerreform")


# The bundled list's own unsettled rows are commoner than the tail's, so verb and adjective
# forms outnumber compounds there: the head rule alone is 96.96% right held out on the 2 964
# list rows Tatoeba settles (`entdecke`, `universelle`, `verletzt`). A row one inflection
# from a word Tatoeba settles lowercase, or whose infinitive it settles lowercase, keeps its
# case: 98.85% (2 833 of 2 866), and 199 of 200 unsettled hits read right by eye.
COMPOUND_GUARD_INFLECTIONS = ("e", "er", "es", "en", "em", "n", "t", "et", "st", "s")
COMPOUND_GUARD_MIN_STEM = 4
# Lowercase rows of the bundled list the head rule must capitalize, and verb forms it must leave.
COMPOUND_LIST_CONTROL_UPPER = (
    "steuerung", "abrechnung", "vertretung", "ausstattung", "markierung", "partnerschaft",
    "durchsuchung", "körperteile",
)
COMPOUND_LIST_CONTROL_LOWER = ("überrede", "probier", "universelle", "verletzt")


class CompoundCapitals:
    """The head rule over the bundled German list's nouns and words.

    With [case_counts], nouns are only the capitals Tatoeba settles, so the rule reads the same
    before and after the list is folded, and the inflection guard is on.
    """

    def __init__(
        self,
        shipped: list[tuple[str, int]],
        case_counts: dict[str, tuple[int, int]] | None = None,
    ) -> None:
        count = dict(shipped)
        self.words = {w.lower() for w, _ in shipped}
        settled = None if case_counts is None else {
            w: case_decision(c) for w, c in case_counts.items() if sum(c) >= CASE_MIN_SIGHTINGS
        }
        self.nouns = {
            w.lower()
            for w, c in shipped
            if w[:1].isupper() and c >= count.get(w.lower(), 0)
            and (settled is None or settled.get(w.lower()) in ("upper", "both"))
        }
        self.lower = set() if settled is None else {w for w, d in settled.items() if d == "lower"}

    def inflected(self, word: str) -> bool:
        """A form of a word Tatoeba settles lowercase: `schwache`, `verletzt`, `überrede`."""
        if not self.lower:
            return False
        if word + "en" in self.lower or word + "n" in self.lower:
            return True
        for i in COMPOUND_GUARD_INFLECTIONS:
            stem = word[: -len(i)]
            if not word.endswith(i) or len(stem) < COMPOUND_GUARD_MIN_STEM:
                continue
            if stem in self.lower or stem + "en" in self.lower or stem + "n" in self.lower:
                return True
        return False

    @staticmethod
    def adjective(word: str) -> bool:
        return any(
            word.endswith(e + i)
            for e in COMPOUND_ADJECTIVE_ENDINGS
            for i in COMPOUND_INFLECTIONS
            if len(e + i) >= 2
        )

    def prefix_ok(self, prefix: str) -> bool:
        if prefix in self.words or prefix + "en" in self.words or prefix + "n" in self.words:
            return True
        return any(
            prefix.endswith(link)
            and prefix[: -len(link)] in self.words
            and len(prefix) - len(link) >= COMPOUND_MIN_PREFIX
            for link in COMPOUND_LINKS
        )

    def capital(self, word: str) -> bool:
        if self.inflected(word):
            return False
        if self.adjective(word):
            return word.endswith(COMPOUND_NOUN_SUFFIXES)
        if any(
            word.endswith(s) and len(word) - len(s) >= COMPOUND_MIN_PREFIX
            for s in COMPOUND_NOUN_SUFFIXES
        ):
            return True
        return any(
            word[k:] in self.nouns and self.prefix_ok(word[:k])
            for k in range(COMPOUND_MIN_PREFIX, len(word) - COMPOUND_MIN_HEAD + 1)
        )


def apply_compound_capitals(
    rows: list[tuple[str, int]],
    case_counts: dict[str, tuple[int, int]],
    rule: CompoundCapitals,
) -> list[tuple[str, int]]:
    """A lowercase row Tatoeba could not settle takes the head rule's capital; the rest as is."""
    out = []
    for w, c in rows:
        if w == w.lower() and sum(case_counts.get(w, (0, 0))) < CASE_MIN_SIGHTINGS and rule.capital(w):
            w = w[0].upper() + w[1:]
        out.append((w, c))
    return out


def compound_price(
    rows: list[tuple[str, int]], case_counts: dict[str, tuple[int, int]], rule: CompoundCapitals
) -> tuple[int, int, list[str]]:
    """Held out: the rule on list rows Tatoeba settles upper or lower, as if it had not.

    Returns (capitalized, right, the settled-lowercase rows it would capitalize).
    """
    vocab = {w.lower() for w, _ in rows}
    right = 0
    wrong: list[str] = []
    for w, c in case_counts.items():
        if w not in vocab or sum(c) < CASE_MIN_SIGHTINGS:
            continue
        d = case_decision(c)
        if d == "both" or not rule.capital(w):
            continue
        if d == "upper":
            right += 1
        else:
            wrong.append(w)
    return right + len(wrong), right, sorted(wrong)


def compound_existing(out_dir: Path, blob: bytes, dry_run: bool) -> int:
    """Offline over the committed de list: lowercase rows Tatoeba cannot settle take the head rule's
    capital, in place. Keys, counts and order are unchanged; a second run changes nothing."""
    path = out_dir / "de_wordlist.txt"
    rows = read_wordlist(path)
    vocab = {w.lower() for w, _ in rows}
    case_counts = tatoeba_case_counts(blob, vocab, WORD_RE["de"])
    rule = CompoundCapitals(rows, case_counts)
    held, right, wrong = compound_price(rows, case_counts, rule)
    LOG.info("compound held out: %d capitalized, %d right (%.2f%%)", held, right, 100.0 * right / max(1, held))
    LOG.info("compound held out wrong: %s", " ".join(wrong))
    out = apply_compound_capitals(rows, case_counts, rule)
    changed = [w for (w, _), (v, _) in zip(rows, out) if w != v]
    written = {w for w, _ in out}
    bad = [w for w in COMPOUND_LIST_CONTROL_UPPER if w[0].upper() + w[1:] not in written]
    bad += [w for w in COMPOUND_LIST_CONTROL_LOWER if w in vocab and w not in written]
    if bad:
        LOG.error("compound control: %s", ", ".join(bad))
        return 1
    LOG.info("compound: %d rows capitalized in place", len(changed))
    if dry_run:
        return 0
    path.write_text("".join(f"{w}\t{c}\n" for w, c in out), encoding="utf-8")
    LOG.info("wrote %s", path)
    return 0


def select_tail(
    rows: list[tuple[str, int]], left_out: set[str]
) -> list[tuple[str, int]]:
    """The first TAIL_ROWS rows at TAIL_MIN_COUNT or more whose key [left_out] lacks.

    The case pass splits counts, so rows are not sorted past it: a low row is skipped, never
    a stop. Both spellings of a German tail key (Wort, wort) are kept.
    """
    out: list[tuple[str, int]] = []
    for w, c in rows:
        if len(out) >= TAIL_ROWS:
            break
        if c >= TAIL_MIN_COUNT and fold_word(w) not in left_out:
            out.append((w, c))
    return out


def write_tail(args: argparse.Namespace, lang: str, word_re: re.Pattern[str]) -> int:
    """<lang>_tail.txt: the full list's rows past the bundled list, after the list's own passes.

    Leaves out the bundled list's keys and the English list's (subtitles carry English). The
    first line holds the bundled list's top count, so the tail's frequencies scale against it.
    """
    if lang not in TAIL_LANGS:
        LOG.error("%s ships no tail", lang)
        return 1
    shipped = read_wordlist(args.out_dir / f"{lang}_wordlist.txt")
    english = read_wordlist(args.out_dir / "en_wordlist.txt")
    raw = (
        args.wordlist_file.read_text(encoding="utf-8")
        if args.wordlist_file
        else fetch(WORDLIST_FULL_URL_TMPL.format(lang=FREQUENCYWORDS_DIR.get(lang, lang)))
    )
    blob = (
        args.bigrams_file.read_bytes()
        if args.bigrams_file
        else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=TATOEBA_LANG_CODE[lang]), binary=True)
    )
    LOG.info("sources: wordlist sha256 %s, sentences sha256 %s",
             hashlib.sha256(raw.encode("utf-8")).hexdigest(), hashlib.sha256(blob).hexdigest())
    rows = parse_unigrams(raw, word_re, lang, limit=None)
    head = rows[:TAIL_RATE_ROWS]
    if lang == "de":
        vocab = {w for w, _ in rows}
        case_counts = tatoeba_case_counts(blob, vocab, word_re)
        violations = check_case_controls(case_counts, vocab)
        if violations:
            for v in violations:
                LOG.error("case control: %s", v)
            return 1
        head = apply_case_forms(head, case_counts)
        rows = apply_compound_capitals(apply_case_forms(rows, case_counts), case_counts, CompoundCapitals(shipped))
        written = {w for w, _ in rows}
        missed = [w for w in COMPOUND_CONTROL_UPPER if w[0].upper() + w[1:] not in written]
        if missed:
            LOG.error("compound control: %s not capitalized", ", ".join(missed))
            return 1
    tokens = tatoeba_tokens(blob, lang)
    usual = diacritic_usual_rate(lang, head, tokens)
    rows, _ = clean_diacritics(lang, rows, tokens, usual=usual)
    violations = check_diacritic_controls(lang, rows)
    if violations:
        for v in violations:
            LOG.error("diacritic control: %s", v)
        return 1
    shipped_keys = {fold_word(w) for w, _ in shipped}
    english_keys = {fold_word(w) for w, _ in english} - shipped_keys
    tail = select_tail(rows, shipped_keys | english_keys)
    top = max(c for _, c in shipped)
    LOG.info(
        "%s tail: %d rows, counts %d to %d, top %d; %d capitalized",
        lang, len(tail), tail[0][1] if tail else 0, tail[-1][1] if tail else 0, top,
        sum(1 for w, _ in tail if w[:1].isupper()),
    )
    if args.dry_run:
        return 0
    path = args.out_dir / f"{lang}_tail.txt"
    path.write_text(
        f"{TAIL_TOP_LINE}\t{top}\n" + "".join(f"{w}\t{c}\n" for w, c in tail), encoding="utf-8"
    )
    LOG.info("wrote %s", path)
    return 0


def ukrainian_unigrams(
    args: argparse.Namespace, word_re: re.Pattern[str]
) -> tuple[list[tuple[str, int]], bytes]:
    """The cleaned Ukrainian list, and the Tatoeba blob it was cleaned against."""
    raw = (
        args.wordlist_file.read_text(encoding="utf-8")
        if args.wordlist_file
        else fetch(WORDLIST_FULL_URL_TMPL.format(lang="uk"))
    )
    raw_ru = (
        args.russian_file.read_text(encoding="utf-8")
        if args.russian_file
        else fetch(WORDLIST_FULL_URL_TMPL.format(lang="ru"))
    )
    blob = (
        args.bigrams_file.read_bytes()
        if args.bigrams_file
        else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code="ukr"), binary=True)
    )
    tokens, halves = tatoeba_ukrainian(blob, word_re)
    rows = clean_ukrainian(
        parse_counts(raw, word_re, "uk"),
        parse_counts(raw_ru, WORD_RE["ru"], "ru"),
        tokens,
        halves,
    )
    return rows, blob


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--lang",
        choices=("en", "it", "es", "pl", "cs", "nl", "de", "fr", "no", "ro", "pt", "pt_pt", "ru", "he", "ar", "uk"),
        default="en",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=Path(__file__).resolve().parent.parent
        / "app/src/main/assets/dictionaries",
    )
    parser.add_argument(
        "--wordlist-file",
        type=Path,
        help="local copy of the FrequencyWords <lang>_50k.txt, <lang>_full.txt for pt_pt and "
        "uk (skips download)",
    )
    parser.add_argument(
        "--bigrams-file",
        type=Path,
        help="local copy of the Tatoeba <code>_sentences.tsv.bz2 (skips download)",
    )
    parser.add_argument(
        "--russian-file",
        type=Path,
        help="uk only: local copy of the FrequencyWords ru_full.txt the Russian "
        "cleaning compares against (skips download)",
    )
    parser.add_argument(
        "--reform-report",
        type=Path,
        help="pt_pt only: write every old spelling moved, its count, the reformed spelling "
        "and its count, one per line",
    )
    parser.add_argument(
        "--merge-aosp",
        type=Path,
        help="AOSP wordlist.combined file (e.g. from the Apache-2.0 "
        "AOSP-derived main_* lists mirrored in Helium314/aosp-dictionaries); "
        "words absent from the primary list are merged in",
    )
    parser.add_argument(
        "--augment-existing",
        action="store_true",
        help="offline: add contraction forms to the committed <lang>_wordlist.txt "
        "and rewrite it (no download, no bigram regeneration)",
    )
    parser.add_argument(
        "--refresh-contractions",
        action="store_true",
        help="recompute contraction frequencies already in the list instead of "
        "leaving them untouched (the frequency-estimate repair)",
    )
    parser.add_argument(
        "--clean-diacritics",
        action="store_true",
        help="offline over the committed <lang>_wordlist.txt: drop spellings with "
        "accents left off, judged by Tatoeba's written use (--bigrams-file or a download)",
    )
    parser.add_argument(
        "--short-junk",
        action="store_true",
        help="offline over the committed en or it list: the two- and three-letter rows one key "
        "off a far commoner word (SHORT_JUNK_ROWS) set to count 1, in place",
    )
    parser.add_argument(
        "--hyphen-rows",
        action="store_true",
        help="offline over the committed pt_pt or pt list: its plain rows kept, the hyphenated rows "
        "of --wordlist-file <lang>_full.txt (pt: of Tatoeba) added on top (--bigrams-file or a download)",
    )
    parser.add_argument(
        "--compound-capitals",
        action="store_true",
        help="offline over the committed de list: lowercase rows Tatoeba cannot settle take the "
        "head rule's capital, in place (--bigrams-file or a download)",
    )
    parser.add_argument(
        "--tail",
        action="store_true",
        help="only <lang>_tail.txt (de, nl, no, pl, it): the --wordlist-file <lang>_full.txt rows "
        "past the committed list, read with --bigrams-file or a download",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="report what would be written without writing files",
    )
    args = parser.parse_args()
    logging.basicConfig(level=logging.INFO, format="%(levelname)s %(message)s")
    lang = args.lang
    word_re = WORD_RE[lang]

    if args.short_junk:
        return short_junk(lang, args.out_dir, args.dry_run)

    if args.tail:
        return write_tail(args, lang, word_re)

    if args.hyphen_rows:
        if lang not in HYPHEN_LANGS:
            LOG.error("%s writes no hyphenated list rows", lang)
            return 1
        return hyphen_existing(args, lang)

    if args.compound_capitals:
        if lang != "de":
            LOG.error("only de has compound capitals")
            return 1
        blob = (
            args.bigrams_file.read_bytes()
            if args.bigrams_file
            else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=TATOEBA_LANG_CODE[lang]), binary=True)
        )
        LOG.info("sources: sentences sha256 %s", hashlib.sha256(blob).hexdigest())
        return compound_existing(args.out_dir, blob, args.dry_run)

    if args.augment_existing:
        return augment_existing(
            lang, args.out_dir, args.dry_run, args.refresh_contractions
        )

    if args.clean_diacritics:
        if lang not in DIACRITIC_LANGS:
            LOG.error("%s has no diacritics pass", lang)
            return 1
        blob = (
            args.bigrams_file.read_bytes()
            if args.bigrams_file
            else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=TATOEBA_LANG_CODE[lang]), binary=True)
        )
        return clean_existing(lang, args.out_dir, blob, args.dry_run)

    blob: bytes | None = None
    try:
        if lang == "uk":
            unigrams, blob = ukrainian_unigrams(args, word_re)
            violations = check_ukrainian_controls(unigrams)
            if violations:
                for v in violations:
                    LOG.error("ukrainian control: %s", v)
                return 1
        elif lang in PRE_REFORM_LANGS:
            unigrams, blob = reformed_unigrams(args, lang, word_re)
            violations = check_reform_controls(unigrams)
            if violations:
                for v in violations:
                    LOG.error("pre-reform control: %s", v)
                return 1
        else:
            raw_unigrams = (
                args.wordlist_file.read_text(encoding="utf-8")
                if args.wordlist_file
                else fetch(WORDLIST_URL_TMPL.format(lang=FREQUENCYWORDS_DIR.get(lang, lang)))
            )
            unigrams = parse_unigrams(raw_unigrams, word_re, lang)
        if len(unigrams) < MIN_WORDS:
            raise ValueError(f"only {len(unigrams)} usable words from primary source")
    except (urllib.error.URLError, ValueError, OSError) as exc:
        if lang != "en":
            LOG.error("wordlist unavailable for %s (%s); no fallback exists", lang, exc)
            return 1
        LOG.warning("primary wordlist unavailable (%s)", exc)
        unigrams = fallback_unigrams(Path("/usr/share/dict/words"))

    if args.merge_aosp:
        primary = {w for w, _ in unigrams}
        primary_lower = {w.lower() for w in primary}
        primary_keys = {fold_word(w) for w in primary}
        max_count = max(c for _, c in unigrams)
        # AOSP's Italian list holds `perche` and `cosi`: a plain spelling of a key the primary
        # holds only with accents is the pseudo-word clean_diacritics removes.
        merged = [
            (w, c)
            for w, c in parse_aosp_combined(args.merge_aosp, max_count)
            if w not in primary
            and len(w) <= MAX_WORD_LEN
            and word_re.match(w)
            and not (fold_word(w) == w and w not in primary_lower and w in primary_keys)
        ]
        LOG.info("aosp merge: %d new words from %s", len(merged), args.merge_aosp)
        unigrams = sorted(unigrams + merged, key=lambda r: -r[1])

    unigrams = augment_contractions(unigrams, lang, refresh=args.refresh_contractions)

    vocab = {w for w, _ in unigrams}
    try:
        code = TATOEBA_LANG_CODE[lang]
        if blob is None:
            blob = (
                args.bigrams_file.read_bytes()
                if args.bigrams_file
                else fetch(TATOEBA_SENTENCES_URL_TMPL.format(code=code), binary=True)
            )
        bigrams = tatoeba_bigrams(blob, vocab, word_re, lang)
        # Same corpus, same download: German noun capitalization comes off the
        # case Tatoeba preserves and FrequencyWords threw away.
        if lang == "de":
            case_counts = tatoeba_case_counts(blob, vocab, word_re)
            violations = check_case_controls(case_counts, vocab)
            if violations:
                for v in violations:
                    LOG.error("case control: %s", v)
                LOG.error("case thresholds did not separate the control sets")
                return 1
            decisions = collections.Counter(
                case_decision(c) for c in case_counts.values()
            )
            LOG.info(
                "case: %d capitalized, %d two-spelling, %d lowercase",
                decisions["upper"], decisions["both"], decisions["lower"],
            )
            unigrams = apply_case_forms(unigrams, case_counts)
            unigrams = apply_compound_capitals(
                unigrams, case_counts, CompoundCapitals(unigrams, case_counts)
            )
        if lang in DIACRITIC_LANGS:
            unigrams, _ = clean_diacritics(lang, unigrams, tatoeba_tokens(blob, lang))
            violations = check_diacritic_controls(lang, unigrams)
            if violations:
                for v in violations:
                    LOG.error("diacritic control: %s", v)
                return 1
        if lang in HYPHEN_TATOEBA_LANGS:
            # The rarest piece is read off the full list: `fazê` is in no 50k one.
            full = fetch(WORDLIST_FULL_URL_TMPL.format(lang=FREQUENCYWORDS_DIR.get(lang, lang)))
            unigrams, bad = with_hyphen_rows(lang, full, unigrams, tatoeba_tokens(blob, lang))
            if bad:
                for b in bad:
                    LOG.error("hyphen control: %s", b)
                return 1
    except (urllib.error.URLError, OSError) as exc:
        LOG.warning("bigram source unavailable (%s); writing empty bigram table", exc)
        bigrams = []

    LOG.info("unigrams: %d (min required %d)", len(unigrams), MIN_WORDS)
    LOG.info("bigrams:  %d", len(bigrams))
    if len(unigrams) < MIN_WORDS:
        LOG.error("wordlist below required minimum")
        return 1
    # The slip rows go in at count 1, in place, as `--short-junk` writes them.
    slips = set(SHORT_JUNK_ROWS.get(lang, ()))
    unigrams = [(w, 1 if w in slips else c) for w, c in unigrams]

    if args.dry_run:
        LOG.info("dry run: would write to %s", args.out_dir)
        return 0

    args.out_dir.mkdir(parents=True, exist_ok=True)
    wordlist_path = args.out_dir / f"{lang}_wordlist.txt"
    bigrams_path = args.out_dir / f"{lang}_bigrams.txt"
    wordlist_path.write_text(
        "".join(f"{w}\t{c}\n" for w, c in unigrams), encoding="utf-8"
    )
    # English also carries the US -> UK spelling pair list, derived from the
    # wordlist that was just written, so the two can never drift apart.
    if lang == "en":
        write_gb_variants(args.out_dir, dict(unigrams))
    bigrams_path.write_text(
        "".join(f"{a}\t{b}\t{c}\n" for a, b, c in bigrams), encoding="utf-8"
    )
    LOG.info("wrote %s (%d rows)", wordlist_path, len(unigrams))
    LOG.info("wrote %s (%d rows)", bigrams_path, len(bigrams))
    return 0


if __name__ == "__main__":
    sys.exit(main())
