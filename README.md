# Kinetica

[![F-Droid](https://img.shields.io/f-droid/v/com.kinetica.keyboard?logo=fdroid)](https://f-droid.org/packages/com.kinetica.keyboard/)
[![Latest release](https://img.shields.io/github/v/release/EZ-eta/kinetica?logo=github)](https://github.com/EZ-eta/kinetica/releases/latest)
[![License: GPL-3.0-or-later](https://img.shields.io/badge/license-GPL--3.0--or--later-blue)](LICENSE)
[![Support on Ko-fi](https://img.shields.io/badge/support-Ko--fi-FF5A16?logo=kofi&logoColor=white)](https://ko-fi.com/ez_eta)

An open-source (GPL-3.0) Android keyboard built for **two thumbs at once**. Each thumb swipes or
taps on its own, at the same time as the other, and both streams merge into one word. A spiritual
successor to the discontinued Nintype (also known as Keyboard69), written from scratch on Android's
public IME APIs: no fork, no third-party gesture library.

**No network permission.** Nothing you type can leave the phone. Decoding, prediction and learning
run on the device; password and private fields turn off suggestions, trails and learning. A
password manager's own autofill pills still show there.

Typing SOMETHING:

- the left thumb taps `S`, then `E`;
- the right thumb swipes `O -> M`, then `T -> H -> I -> N -> G`, overlapping in time;
- Kinetica merges `S + OM + E + THING` into "something".

## Video

https://github.com/user-attachments/assets/7bfdabe4-c265-4b40-8db1-c9eb0d9b14d7

## Themes

<img width="3978" height="1630" alt="Themes" src="https://github.com/user-attachments/assets/2f3935ab-51e2-45b7-befe-e52cf2b9b96a" />
<img width="2924" height="1438" alt="presets_light" src="https://github.com/user-attachments/assets/bbd29d54-fc5a-42e8-b19d-959306a1106b" />
<img width="2924" height="3505" alt="presets_dark" src="https://github.com/user-attachments/assets/ef95eddc-895e-4ca4-ac32-1df1bf6dbb94" />


## New in 4.1

- Calculator (Suggestion bar, off): type `4+8` or `200+10%` and the bar shows the result; a tap writes
  it in the sum's place.
- Words before the lift (Suggestion bar, off): the bar shows the word you are still swiping.
- Theme presets: Catppuccin, Rosé Pine, Kanagawa, Nord, Dracula, Gruvbox and Tokyo Night, for the day
  look, the night look or both.
- Your own text colour, a background in the exact colour you type, and special keys as light or dark as
  you like. The navigation bar matches the board.
- Key borders in a colour of your own, a rainbow or a gradient, that can drift across the board.
- More Motion, each off: a ripple through the keys, a glow over each word's keys, and a surface that
  rises at rest.
- One-handed shortcut: full width and your last side, or left, right and full width in turn.
- Every Unicode symbol beside the kaomoji, and a tab for the ones you add.
- Hyphenated Portuguese words, `diz-me` or `segunda-feira`, written, reopened and deleted whole; more
  German compounds with their capital.
- A letter that lands on the bar's bottom edge in the middle of a word is typed, not lost.
- The settings in Brazilian Portuguese, translated by [jnroliv](https://github.com/jnroliv).

## New in 4.0

- Motion (Theme and look, each off): tap circles, a key spring, a touch pill that shows the letter
  under your thumb, wind after a swipe, the word flying into the bar, a rhythm meter on the spacebar.
- Trail styles: phosphor beam and waveform beside classic; a gradient, an RGB split on fast strokes,
  and a rainbow both thumbs share.
- Feel, on the settings home: Standard, Calm, Swift or Lively sets timing, vibration and motion in
  one pick.
- A tick for each key a swipe crosses (Typing, off).
- Kaomoji and text symbols (Keys, off): tabs in the emoji pane, or a pane of their own.
- Emoji for the word (Suggestion bar, off): `pizza` or `haha` offers its emoji on the bar.
- Word lists: new words apart from list words you reweighted; *Look up a word* shows where any word
  stands and changes it there. A word's case can be set by hand.
- A capital learned on a common word no longer takes over its lowercase.
- Daily backup into a folder you pick (Backup, off), four weeks kept, any day restored.
- Large screens keep their own sizes and layout, apart from the phone's.
- New choices: Enter accepts a correction (always, only on a new line, never); word slides stop at
  whole words, pieces or every mark; held shift on a slide swaps the step or selects text.
- The voice key can open the keyboard you pick.
- Faster decoding of two-thumb words.

The full list is in the [4.0 release notes](https://github.com/EZ-eta/kinetica/releases/tag/v4.0.0).

## New in 3.3

- Tap calibration: tap a few given words, and each key is read where your thumbs land on it.
- German, Dutch, Norwegian, Polish and Italian hold up to 100 000 rarer words each.
- European Portuguese.
- A swipe that matches no word writes the keys it crossed; a space keeps it.
- Short tapped slips one key off, `jt` or `kr`, give the word meant.
- Key combinations in every binding: Ctrl, Alt and Shift, each optional, and a key.
- Apps that take keys only, such as terminals, get keys.
- Word dropdowns on the bar (Typing, off): tap one of your last three words for the words it beat,
  retype it, block or unlearn it, or change its case.
- Split landscape and unfolded phones: the symbol pages split like the letters; the number pad and
  the editing page show whole on each side.
- Optional: QWERTY kept for French, trail width and opacity, the emoji picker on the comma or the
  period, retype again for the word before.

The full list is in the [3.3 release notes](https://github.com/EZ-eta/kinetica/releases/tag/v3.3.0).

## New in 3.2

- Autofill suggestions: a password manager's pills in the bar's place, Android 11 and later.
- Brazilian Portuguese.
- Learned words in four orders, and a filter for the capitals they carry.
- The spacebar takes a swipe up or down as a shortcut; with Follow it shows the language you type.
- An unfolded phone held upright takes the landscape sizes.
- Optional: a shift tap changes a word's case; the long-press menu opens on lift.
- A mark after a swiped word takes its space: `hello. World`. English `I` has its own switch.

The full list is in the [3.2 release notes](https://github.com/EZ-eta/kinetica/releases/tag/v3.2.0).

## New in 3.1

- Clipboard history (Typing, off): the last 20 copies, encrypted on the phone and never in a backup,
  pasted from a pane in the bar's place.
- Date and time formats: presets or your own pattern, for the date, the time and a new date and time
  shortcut.
- *Apostrophe in strokes* (Keys > Advanced, off, experimental): swipe through the apostrophe key for
  `don't`, `marco's` or `nell'altro`.

The full list is in the [3.1 release notes](https://github.com/EZ-eta/kinetica/releases/tag/v3.1.0).

## New in 3.0

- Two-thumb words are read right more often, long words most of all; words up to 40 letters, in
  one stroke or two thumbs.
- A setup on first open, and settings in two groups with search and a field to try the keyboard.
- Day and night looks: the night one shows while the phone is in dark theme.
- An editing page: arrows, selection, word moves, undo and redo, a slide up on `?123` away.
- 1 906 emoji with search in 14 languages.
- Voice input through a voice keyboard you install; Kinetica itself records nothing.
- A new number pad, long-press lists on the symbol pages, cut line, an ISO date.
- Long-press letters stay in the word (`Grüße`), and the letter menus follow your languages.
- Optional: a shortcuts button on the bar, a held shift to swap the slide step, a space that
  leaves the symbols.

The full list is in the [3.0 release notes](https://github.com/EZ-eta/kinetica/releases/tag/v3.0.0).

## Install

[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/com.kinetica.keyboard/)

F-Droid is the recommended channel: it updates in the background and verifies the build. A new
version reaches it a few days after it is tagged here.

Or take `kinetica-<version>.apk` from the
[latest release](https://github.com/EZ-eta/kinetica/releases/latest):

```bash
adb install -r kinetica-*.apk
```

Then open the Kinetica icon. A short setup turns the keyboard on and asks for your languages,
height, automatic space and theme, then offers a two-thumb practice; Help and about runs it again.
A debug build has a different signing key, so Android refuses to upgrade it: back up first
(Settings > Backup), then uninstall it.

Release APKs are signed with the project's key by the tagged
[release workflow](.github/workflows/release.yml), so the build behind every APK is public.
F-Droid ships Kinetica as a [reproducible build](https://f-droid.org/docs/Reproducible_Builds): it
rebuilds the tag, checks its output against the APK above and publishes the same signature. Either
channel can install and update over the other.

## Features

### Two thumbs

- Two independent swipe/tap streams, one per thumb, merged by contact time. Each thumb is read with
  its own cursor, so a word can go back and forth between them in any order.
- A tap from one thumb inside the other's swipe can double a letter (`h-e-l-o` swipe + `l` tap is
  "hello"), and one tap can stand for a doubled letter (`ottima`, `tutti`).
- Long words up to 40 letters, drawn in one stroke or shared between the thumbs, and learned as you
  write them: German and Polish compounds included.
- Swipe decoding written from scratch: banded dynamic time warping over resampled paths, an anchored
  trie search, frequency and word-pair context.
- One stray tap inside a word is read as no letter when nothing else fits. A touch between keys or
  in the split gap types the nearest letter.
- Tap calibration (Typing): tap a set of given words twice, and each key is read where your thumbs
  land on it, each screen and orientation apart. It is used only when it read more taps right than your
  taps alone, and it stops if it starts losing taps on your typing. Swipes are read as drawn.
- *Tap tolerance* (Typing, off): a word typed with taps only also reads the key straight above or
  below each tap.
- A thumb left resting on the keys, a third finger while both thumbs draw, and a number-row digit
  brushed mid-swipe type nothing. A held letter opens no menu while the other thumb swipes beside it.
- Practise two thumbs (Help and about): five words drawn over the keyboard, thumb by thumb, typed in
  a practice field.

### Suggestions

- Up to ten candidates; a page holds as many as fit, and the bar swipes sideways to the next one.
  Flick a word up to put it in at once.
- Each word takes its own width and the free space is shared between them (Suggestion bar >
  *Compact suggestions*, on), in a text size of your choice.
- After a commit the bar becomes a correction strip: tap another word and it replaces the one just
  written, taking its learned weight with it.
- Next-word suggestions while nothing is being typed (Typing, on). After a word, one to three of its
  corrections stay on the left of the bar and the next words fill the rest (Typing, on).
- Recent words: the last two words stay on the bar, each with the words it beat; tap one to swap it
  in (off by default). They have their own text size and a swipe direction to choose, and *Compact
  recent words* narrows their columns.
- *Word dropdowns on the bar* (Typing, off): your last three words as chips, in place of recent
  words. Tap one for a list of the words it beat; swipe right on a word in the list to block it,
  unlearn it or change its case; Retype under the list writes that word again. A field opened on
  text shows its last three words at once.
- *Emoji for the word* (Suggestion bar, off): one or two emoji after the words when the word names
  them, such as `pizza` or `haha`; a tap puts the emoji in the word's place. They stay up after the
  word is written, until a new word starts.
- *Calculator* (Suggestion bar, off): a sum before the cursor, with `+ - * / ^ %` and brackets, shows
  its result on the bar, and a tap writes it in the sum's place. The number format follows the
  phone's region or your choice (`1,234.5`, `1.234,5`, `1 234,5`, `1'234.5`).
- *Words before the lift* (Suggestion bar, off): the bar shows the word you are still swiping, read as
  if you lifted now. A tap picks it and ends the stroke there. It uses more battery.
- *Bold the word space writes* (Suggestion bar, off): only the word a space would write is bold, and
  the letters you tapped come second.
- *Mark new and personal words* (Suggestion bar, off): `+` learned when you write it, `?` unknown,
  `C` your own; no mark for a dictionary word.
- *Cut long words in the middle* (Suggestion bar, off): `organi…zione` keeps the start and the end,
  where many words start alike.
- A tapped word with one stray or one missing letter is offered on the bar, never changed for you.
  A short slip one key off, `jt` or `kr`, gives the word meant, `it` or `or`, when it fits far
  better; a slip kept as typed is not learned.
- A swipe that matches no word writes the keys it crossed, both thumbs in time order. A space keeps
  and learns it, backspace takes it back.
- Tap completions mid-word (`t-h` offers "the", "they"); the letters you typed are always the last
  zone (second with *Bold the word space writes*), so a word the dictionary lacks goes in with one
  tap.
- Tap autocorrect with three levels. It restores missing accents (`perche` -> `perché`,
  `pozno` -> `późno`), and backspace right after it puts back what you typed.
- In a web address or email field, or beside a completion the app has selected, a word goes in
  as typed.
- A retype button (off by default) takes the word back, and the bar then offers what else the
  gesture could have been. *Retype again deletes the word before* (Typing > Learning, off): each
  retype right after another takes one more word back.
- Autofill suggestions (Suggestion bar, on): a password manager's pills in the bar's place, password
  fields too, Android 11 and later. The password manager fills them; the keyboard never sees what
  they hold.

### Editing

- Tap inside a word you wrote and the bar offers what it had when you wrote it, then the word's
  spelling neighbours; a pick replaces the whole word.
- Backspace to the end of a word to keep working on it with taps or swipes.
- Slide along the spacebar to move the cursor, by letter or by word, with a tick per step.
  *Hold shift while sliding* (Shortcuts and gestures > Swipes and slides): Nothing (the default);
  Swap the step, by letter instead of word or the other way; or Select text, where the spacebar
  selects from where the slide began and a backspace slide leaves what it marked selected.
- An editing page, opened by a slide up on `?123`: Select, Select all, Copy, Paste, Ctrl, Cut, Tab,
  Home, End, the arrows, word left and right, Page up and down, Undo, Redo and forward delete. Held keys
  repeat, and each names what it did on the spacebar. Any key can be changed, up to four rows,
  Shift+Tab among them (Keys > Editing page). Its `?123` opens the symbols, a slide right on it the
  number pad.
- Slide left from backspace to mark words for deletion; slide back to keep them, lift to delete.
  The distance per word can be set. *Word slides stop at* (Shortcuts and gestures > Swipes and
  slides), for backspace and the spacebar: Whole words, a word with its punctuation; Pieces, so a
  link goes a piece at a time and quotes and brackets stay with their word; or Every mark. A
  contraction is one step, and a word step stops at each line break. With shift held, the step
  changes in the middle of a slide, and sliding back returns letters after words.
- A tap on backspace can take back the last tap or swipe of the word in progress, or of the word
  just written with its automatic space (Typing, off).
- Swipe shift up for `ABC`, right for `Abc`, down for `abc`, or hold it for the menu: on the word at
  the cursor or on selected text. The swipes are edge swipes like any other, so they can be changed.
  A double tap on shift locks caps, at a sentence start too. *Shift tap changes a word's case*
  (Keys, off): with the cursor in a word, right before one, or text selected, a tap cycles
  lowercase, Title case, UPPERCASE.
- Enter searches, sends or goes where the app asks for it, and its label says which; hold it for a
  new line (Typing, on). In a chat box, *Hold enter to send* swaps the two (Typing, off).
  *Enter accepts a correction* (Typing): Always, as a space does; Only on a new line, so a search
  or a send goes as typed; or Never.
- Keys that fit the field: `@` on the comma in an email field, `/` in a web address, `.com`, `.net`
  and `.org` on the period in both, no capital at their start (Typing, on). Number and phone fields
  can open on the number pad (Typing, off).
- Clean links: tracking parameters like `utm_source`, `fbclid` or YouTube's `si` come out of a link,
  as a shortcut action or on the keyboard's own paste (Typing, off). The rest of the link stays as
  written.
- Clipboard history (Typing > Clipboard history, off): the last 20 copies, newest first, from the
  Clipboard history shortcut, on the bar by default; a tap pastes, a cross deletes. Each clip goes
  a day after it was copied, or after 5 minutes. Kept encrypted on the phone, never in a backup or an
  export; nothing from a password field or a copy an app marks sensitive. Turning it off deletes
  them.
- *Reset the keyboard in every new field* (Typing, on): a new field opens on the letters with caps
  lock off, wherever the last one was left.
- *Letters after a space on symbols* (Typing, off): a space on a symbols page goes back to the
  letters. The number pad stays.
- Tidy spaces: one space tap after a space is dropped, later taps write theirs; none before a
  closing quote (Typing > Spacing, off).
- The marks that take back an automatic space are a list you can edit (Typing > Spacing > *No space
  before*), and a band on the bar shows the wait before the space lands.
- *Space after punctuation* (Typing > Spacing, on): a mark that takes back a swiped or picked word's
  space writes it after itself, `hello. World`; a space tap right after it is taken. Tapped text
  such as `e.g.` or `3.14` stays as typed.
- *Capitalize English I* (Typing, on): `i`, `i'm` and `i'd` as `I`, `I'm` and `I'd`, apart from
  *Capitalize sentences*. Off, they stay as typed. Under Follow it asks the language you type, so a
  Polish or Italian `i` stays lowercase.
- A field that takes keys only, as in terminal apps: digits, space, enter, tab and backspace go in
  as keys, letters as typed, and swipes write nothing.

### Shortcuts

- Chords: hold `?123` or the spacebar and tap a key. Each chord picks its trigger, so `?123`+`l` and
  space+`l` are two chords. Defaults: `?123`+`l` switches language, `?123`+`p` toggles peck-type;
  both can be removed. Hold the trigger still and each key shows its chord (Shortcuts and gestures,
  on); a small drift keeps them showing.
- Edge swipes: swipe off any key in any direction; the spacebar takes up and down. Defaults:
  backspace up `!`, enter up `?`, and shift up, right and down for the word's case.
- Text expansions: a short trigger becomes longer text, fired by the Expand action. A trigger can
  have several targets, picked on the bar, and targets can chain. A capital in the trigger can be
  matched exactly, ignored, or carried into the text (`Andor` gives `And/or`), set on the Text
  expansions screen. A space inside a trigger is an error, with a button to remove it. *Offer to
  add a missing trigger* (off): when Expand finds nothing, the bar offers to add one for what you
  typed. Add starts from the text in the filter.
- A chord, an edge swipe or an expansion can type text, run an action (paste, copy, undo and redo,
  Tab, the arrows, Home, End, Esc, forward delete, the date, the time, the date and time, clean
  links, copy or cut the line, clipboard history, emoji search, kaomoji, look up the word, voice
  input, the editing page) or
  press a key combination: Ctrl, Alt and Shift, each optional, and a key (Ctrl+C, Alt+Tab,
  Shift+Tab, Ctrl+Del).
- Date and time formats (Suggestion bar > *Date and time formats*): the phone's, ISO `2025-12-31`,
  `2025 12 31`, `31.12.2025`, `20251231-093000` and more, or your own pattern (`DD/MM/YYYY`) with a
  live preview.
- Shortcuts on the bar when there is nothing to suggest, and in the `?123` hold menu; both sets are
  chosen and ordered in Suggestion bar. While the chords show, the menu sits on the spacebar so it
  covers none of them.
- *Shortcuts button on the suggestion bar* (Suggestion bar, off): one tap brings the shortcuts back
  over the words until the next key, another brings the words back.
- Settings from the keyboard: hold `?123` and slide onto the gear.
- Voice input: the `∿` action, on the bar, a chord or an edge swipe, hands the field to a voice
  keyboard you install, such as Voxscribe or FUTO Voice Input (source-available, uses the network
  for its models). Kinetica records nothing and asks for no microphone permission. With none turned
  on it opens Settings > Voice input. *Keyboard for the voice key* (Voice input): Automatic, or any
  keyboard turned on, whose own mic you then use.

### Keys and layout

- Long-press menus on every letter and punctuation key: a row or a 3x3, 4x3 or 5x3 grid. Each
  letter's list can be edited, filled from every enabled language with Default, or given a shortcut
  (`:paste`). Swipe up on the top row, or down on the bottom row, for the key's corner character.
- The letter menus follow your languages: turn German on and `s` offers `ß`, turn it off and `ß`
  leaves. A list you wrote keeps everything else as written.
- *Open the long-press menu on lift* (Keys, off): the menu opens when you lift, then a tap picks, so
  the long-press time can be very short.
- Numbers row above the letters (Keys, off). The keyboard grows so the letters keep their size.
- Middle row width (Size and layout): spreads `a s d f g h j k l` toward the edges, for hands used to
  a board without the half-key indent.
- Layout modes: full width, right, left, split, one-handed on either side. *One-handed action* sets
  what its shortcut does: full width and the last side, or left, right and full width in turn. Landscape has its own
  height and can be split to the edges, centred or full width. An unfolded phone or a tablet held
  upright uses the landscape arrangement (Size and layout, on). Split, the symbol pages split too,
  and the number pad and the editing page show whole on each side.
- Large screens, 600 dp or more on the short side, keep their own height, layout mode,
  arrangement, split gap, margins, handle and bar, upright and sideways, apart from the phone's.
  The first visit starts from the nearest group. Tap calibration and the background image's cut
  are kept per screen too.
- *Spaceless zone width* (Size and layout): the share of the spacebar that ends a word without a
  space, with Spaceless space on; on a split keyboard it stays under the left half.
- Landscape keeps its own margins, middle row width, handle, bar height and text sizes, in its own
  group of Size and layout.
- Height by dragging the handle above the bar, side and bottom margins, a live size preview.
- An optional apostrophe key right of `L`, for `don't` or `nell'immagine` without the symbols page.
  *Apostrophe in strokes* (Keys > Advanced, off, experimental): a swipe through the key spells `'`,
  for `don't` or `marco's`; after `nell` or `dell` the swipe goes on as the next word. An apostrophe
  tapped while the other thumb draws joins that word.
- Two symbol pages and a number pad with `+ ±`, `* /`, `= ≠ ≈`, `. :` and the currency signs on long
  presses; a comma and a period key that can each be a character, text, an action or the emoji
  picker, the mark kept on a hold.
- The symbol pages can be rewritten as text, a line per row, and every symbol key can have its own
  long-press list (Keys > Symbol pages).
- Emoji: 1 906 of them, Unicode 16 with sequences and flags. Search in 15 languages from the pane's
  Search or the Emoji search shortcut: a panel takes the bar's place and the keys type the query;
  what you pick joins Frequently used. Also on the comma's long-press (Keys, off). People and hands
  in one skin tone of your choice (Keys > Emoji skin tone).
- *Kaomoji and symbols* (Keys, off): 202 kaomoji and 8 962 text symbols (arrows, checks and crosses,
  stars, currency, maths, music, hieroglyphs), as two tabs after the flags or a pane of their own,
  with search. A symbol your phone's fonts lack is not shown. A shortcut action and the comma or
  period key can open them.
- *Your kaomoji and symbols* (Keys): add your own, with search words if you like. They get a tab of
  their own beside the others and travel in backups.
- *Tick for each key a swipe crosses* (Typing, off): a short buzz per new key under a stroke, with
  its own strength and least gap.
- Words per minute on the spacebar while you type (Keys, off).

### Look

- Themes: dark, light, Material You, or a palette from one colour you type as `#RRGGBB`. Zen
  mode turns animations off.
- Theme presets: one pick sets the theme, the borders and the trail's colours. Kinetica's own, or the
  published palettes of Catppuccin, Rosé Pine, Kanagawa, Nord, Dracula, Gruvbox and Tokyo Night. Any
  change after it reads Custom; the day and night looks pick apart.
- *Own text colour* for the key labels and the bar's words, with a warning when it is hard to read;
  *Background in the exact colour*, such as pure white or black; *Special key shade*, 0 for every key
  in one colour.
- Key borders, on or off, in the theme's colour or your own, one colour, a rainbow or a gradient, in a
  width of your choice.
- A background image under the keyboard, fitted separately for portrait and landscape, with its
  own opacity and the keys' (Theme and look).
- A swipe shows as a trail from where the finger lands, as the keys it crosses lighting up, or
  both, and a tap as a dot; in one colour, a colour you type, the theme's colour, rainbow (each
  thumb's hue runs on, a step per touch) or a shared rainbow for both thumbs. The trail can stay
  until the word ends (Theme and look, off), and has its own width and opacity.
- *Trail style*: classic, phosphor beam (a core and an afterglow, brighter where the thumb dwells)
  or waveform (amplitude by speed, frequency by curvature). *Trail gradient* to a second colour,
  along its length, by speed or one per thumb, and *RGB split* on fast strokes (off). Each for the day and the night
  look apart.
- Motion (Theme and look > Both looks > Motion, each off): tap circles from the thumb or the key, a
  key spring, a touch pill over the thumb that shows the letter under it, wind (the trail blown
  away after a swipe, with its strength), word flight into the bar, a rhythm meter on the
  spacebar, a ripple through the keys from each tap and swipe, a glow over the keys of each word you
  write, a surface whose keys rise and settle at rest, and border drift, which moves a rainbow or a
  gradient slowly across the board. None runs with the phone's animations off, in zen mode or in a private field.
- Day and night looks (Theme and look, off): a second look, with its own theme, colours, image,
  trail and borders, shows while the phone is in dark theme. Switching it on starts it as a copy
  of the day look.

### Languages

- English, Italian, Spanish, Polish, Czech, Dutch, German, French, Norwegian, Romanian,
  Brazilian Portuguese and European Portuguese;
  Russian, Ukrainian, Hebrew and Arabic are experimental, each with its own board. 46k to 50k words
  per language with real corpus frequencies, and up to 100k word pairs. German, Dutch, Norwegian,
  Polish and Italian also hold up to 100k rarer words, long compounds among them: they start on the
  bar's second page, or the first with Suggestion bar > *Rare words on the first page*.
- Switch with a chord without leaving the field; the active language shows on the spacebar.
- Accented words are drawn on their base keys and come out with their accents. A spelling with the
  accents left off is offered only where written text uses it: `pojsc` corrects to `pójść`, while
  `ze` and `że` both stay.
- A letter from a long-press menu stays in the word: `ß` in `Grüße`, `ő`, `ğ`, `ē`. Italian `e`
  also offers the schwa, `ə` and `ɜ`, learned like any other spelling.
- Languages in suggestions (Languages): one at a time (the default); mix,
  the active language and the next enabled one in one list; or follow the language I type, up to
  three as equals, the one you are typing weighs most and shows on the spacebar (experimental).
- British spelling for English.
- *Keep this arrangement for every language* (Languages, off): the letter arrangement stays when the
  language changes, so French keeps QWERTY.
- A language is data plus registration, so new ones can be contributed:
  [ADDING_A_LANGUAGE.md](ADDING_A_LANGUAGE.md).

### Learning and privacy

- Every committed word earns weight for its language; a word you keep choosing outranks a more
  common one. Hold a suggestion and slide up or down to change its weight, one badge tier per step;
  slide past the lowest tier to block it.
- A word you keep capitalizing yourself, a name or `GitHub`, comes out with its capital. Writing it
  in lowercase counts against the capital, and shift down on it forgets the capital. Long words you
  have taught it complete from their first letters (`fakeco` offers `FakeCompanyName`); tapped as
  `Fake`, shift, `CompanyName`, it stays one word past the automatic space.
- *Learn phrases you type* (Typing > Learning, off): which word you tend to type after which, to
  guess the next one better; a suggested next word you keep passing over drops. Never across a line
  break or a mark.
- A capital learned on a word the bundled list holds lowercase comes second from two votes and
  leads from three, so `Done` written twice is offered beside `done`, not over it.
- Dictionary: per language, *New words* (in no bundled list), *List words you reweighted* and
  *Blocked words*, each with search, ticks and orders (most used, A to Z, newest, last used).
  *Capitals only* lists the words kept with a capital; the `Aa` / `aa` button on a row sets its
  case by hand, and it stays. Add a word there with its capitals and a count. Import of an AOSP
  word list, merged on the phone.
- *Look up a word* (Dictionary, a long press on a listed word, or the bar's Look up the word
  action): its list row, how often you typed it, its capital, a block; add or raise it, set its
  case, forget, block or unblock it there.
- *Slides learn in private fields* (Typing > Learning, off): in a field that asks for no learning,
  such as an incognito tab, sliding a held suggestion still changes its weight. Never in a password
  field.
- Backup: every setting, learned word and shortcut in one text file, the background image too if
  you tick it, restored with progress; the last restore can be undone. *Daily backup* (Backup,
  off): once a day, when the keyboard opens, into a folder you pick: a full copy each week and each
  day's changes, four weeks kept. *Restore a day* replays it, merged or replacing, with the undo.

### Settings

- *Feel* on the home screen: Standard, Calm, Swift or Lively sets the space's timing, vibration
  and motion in one pick; any change after it reads Custom.
- Two groups on the home screen, Everyday and More, each row with an icon, a summary and its
  current value. A search row on top knows several words for each setting, and keeps the query:
  back from a result returns to the results.
- *Try the keyboard here*: a field on every settings screen, to see a change at once. It learns
  nothing.
- Changed settings (More): every setting that differs from its default, each with Open and Reset,
  and Reset all, which leaves the languages alone.
- In English, Italian and Brazilian Portuguese (translated by
  [jnroliv](https://github.com/jnroliv)), by the phone's language or Android 13's per-app language;
  [CONTRIBUTING.md](CONTRIBUTING.md) says how to add a translation.
- Learn Kinetica: short tips from the basics up.

## Worth a look in Settings

- **Get rid of a word for good.** Hold it on the bar and slide past the lowest tier, or add it in
  Settings > Dictionary > *Blocked words*. A blocked word is never offered again and never learned
  back. With Typing > Learning > *Blocking a word deletes it*, the word you just wrote also leaves
  the text.
- **Peck-type mode** turns off swiping, suggestions and autocorrect, so every tap types exactly its
  letter. For slang, codes and anything the dictionary keeps fighting.
- **Automatic spaces after tapped words too.** Typing > Spacing > *Autospace tapped words too*. A
  word the dictionary holds gets its space after a pause, and the next letter takes it back if the
  word was not over. Three sliders set the delays.
- **A shorter keyboard.** *Keyboard height* (Size and layout) goes down to 10% of the screen,
  *Suggestion bar height* shrinks the bar and its text, and *Resize handle height* at 0 removes the
  grip.
- **Long-press without the accents.** Keys > Long-press menus > *Hide accented letters on
  long-press* leaves digits, symbols and the letters of your enabled languages, so Polish keeps `ą`
  on the English keys.
- **A much bigger dictionary.** Settings > Dictionary > *Import improved dictionary* takes an AOSP
  `wordlist.combined` and merges it with the bundled list, up to 70 000 new words. Get the
  `main_<code>.combined` file for your language from
  [aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) under `wordlists/`.
- **Back to a default.** More > *Changed settings* lists what you moved, with a way back for each.

## Help it grow

- A new language is a word list, its word pairs and a registration:
  [ADDING_A_LANGUAGE.md](ADDING_A_LANGUAGE.md). Romanian arrived this way.
- The settings are in English, Italian and Brazilian Portuguese;
  [CONTRIBUTING.md](CONTRIBUTING.md) says how to add another language.
- A word it keeps getting wrong, or an app where something breaks: open an
  [issue](https://github.com/EZ-eta/kinetica/issues) with the app's name and what you typed.

## Requirements

- JDK 17
- Android SDK: platform 34, build-tools 34.0.0 (the command-line tools are enough)
- Gradle 8.7 through the bundled wrapper
- minSdk 26 (Android 8.0), targetSdk 34

### Toolchain from zero (macOS, Homebrew)

```bash
brew install openjdk@17
brew install --cask android-commandlinetools
export JAVA_HOME="$(brew --prefix openjdk@17)/libexec/openjdk.jdk/Contents/Home"
export ANDROID_HOME="$(brew --prefix)/share/android-commandlinetools"
yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses
sdkmanager --sdk_root="$ANDROID_HOME" "platform-tools" "platforms;android-34" "build-tools;34.0.0"
echo "sdk.dir=$ANDROID_HOME" > local.properties
```

On Linux or Windows, any JDK 17 and the Android command-line tools work the same way: install
platform 34 and build-tools 34.0.0, then point `sdk.dir` in `local.properties` (or `ANDROID_HOME`)
at the SDK.

## Build and install

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build installs as Kinetica DEV beside the release app, with its own data.

### Release build

Release APKs are signed with a local keystore that never enters version control. Once:

```bash
mkdir -p keystore
keytool -genkeypair -v -keystore keystore/kinetica-release.keystore \
  -alias kinetica -keyalg RSA -keysize 2048 -validity 10000
cat > keystore.properties <<EOF
storeFile=keystore/kinetica-release.keystore
storePassword=<your store password>
keyAlias=kinetica
keyPassword=<your key password>
EOF
```

Then:

```bash
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

Without `keystore.properties`, `assembleRelease` builds an unsigned APK.

The prediction engine is pure Kotlin and tested on the JVM, including golden decodes against the
real dictionaries:

```bash
./gradlew test
```

## Architecture

```
MotionEvent
   -> KeyboardView          touch routing: letters to the engine, space and backspace to controllers
   -> GestureEngine         up to two pointer streams, tap or swipe decided at lift
   -> InputToken            TapToken (anchor) | SwipeToken (resampled path + key contacts)
   -> WordComposer          the word's tokens, decoded on a dedicated thread
   -> WordPredictor         merge orders -> trie search per thumb -> DTW -> ranked candidates
   -> KineticaIME           commit-only text model through InputConnection, the bar, autocorrect
```

| Package | Contents |
|---|---|
| `engine/` | Pure Kotlin: `GestureEngine`, `GestureStream`, `MergeAlternatives`, `WordPredictor`, `ThumbBeam`, `DtwMatcher`, `Trie`, `Alphabet` (one per script), `WordComposer`, `BigramTable`, `AccentFolder`, `DictionaryLoader`, `DictionaryMerger`, models |
| `ime/` | `KineticaIME` (the InputMethodService), editor state, the selection and commit records |
| `ui/` | `KeyboardView`, `SuggestionBarView`, `InputContainerView`, `EmojiPickerView`, theming, trails |
| `layout/` | JSON layouts, mutations (numbers row, apostrophe key, middle row), layout-mode transforms |
| `keys/` | Shift, spacebar and backspace controllers, edge swipes, editor actions, key combinations, the editing page |
| `settings/` | The settings screens, `Prefs`, `KeyboardConfig`, backup |
| `data/` | Room: learned words per language, word pairs, blocked words, chords, expansions; imported word lists |
| `onboarding/` | The setup and the two-thumb tutor |

### Algorithm notes

- **Coordinates** are in key widths, so density, height and layout mode drop out.
- **Swipe matching**: the observed path and each word's ideal path (through key centres) are
  resampled to 32 points by arc length and compared with Sakoe-Chiba banded DTW (radius 4, endpoints
  anchored and weighted, abandoned early against the current floor).
- **Candidates**: a search over a flat trie (two ints per node, children sorted, a 6-bit letter code
  so Cyrillic and Arabic fit). Taps are exact anchors; a swipe is a segment pruned by its start and
  end keys, the path's order, and an ideal-length band. A letter records every pass of the path near
  it, so a revisited letter (the second `e` of "however") still matches. DTW runs on complete words
  only.
- **Two thumbs**: tokens are ordered by contact time, and a near-tie (100 ms) also tries the swapped
  order. A further pass gives each thumb its own cursor and a short hand-back, and a best-first beam
  reads both thumbs in one search; a hand-over that waits long costs its reading, up to a cap. Their
  readings join the same ranked list.
- **Scoring**: `frequency_weight * geometric_term(d) * bigram_multiplier * personal_boost`, with
  `geometric_term(d) = 1 / (1 + min(d, 0.50))^3.75`. Inside half a key width the shape of the gesture
  is scored steeply; past it, a d=0.6 and a d=1.5 match both mean "not this shape", and frequency
  decides. A long buffer counts its fit further before it saturates. The context and personal
  multipliers fade with the candidate's fit, so a common or heavily learned word cannot beat a
  clearly better match.
- **Accents**: the trie stores accent-folded keys per script; spellings that differ from their key
  ("senti", "sentì") carry their own frequencies and come out as separate candidates.
- Decoding takes a few milliseconds on the JVM, about ten for the longest words, against a 100 ms
  budget (see `RealDictionaryTest`).
- **The backspace slide** shows the marked text in a chip above the key, not as a composing region in
  the editor: the text model is commit-only because composing spans behave differently from app to
  app. In password fields the chip shows bullets.

## Data sources

Regenerate a language's dictionary with
`python3 tools/generate_assets.py --lang <code>` (`--dry-run` to preview); the codes are
en, it, es, pl, cs, nl, de, fr, no, ro, pt, pt_pt, ru, uk, he and ar. `--tail` with the full list as
`--wordlist-file` writes only the tail list.

- Word frequencies: [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords)
  (OpenSubtitles 2018), MIT. The 50k list per language; Ukrainian and European Portuguese from the
  full list, European Portuguese with its old spellings moved to the 1990 ones and its hyphenated
  words (`diz-me`, `bem-vindo`) added on top. The Brazilian list has no hyphen in it: its hyphenated
  words (`segunda-feira`, `diga-me`) and their counts are estimated from Tatoeba. A German row Tatoeba saw too rarely takes the
  capital of its head noun.
- Tail lists (`*_tail.txt`, de, nl, no, pl, it): the full list's next rows, up to 100 000, seen 5
  times or more, words the English list holds left out. Decoded beside the main list, whose lead
  stays. A German compound Tatoeba never saw takes the capital of its head noun.
- Word pairs: counted from the [Tatoeba](https://tatoeba.org) sentence corpus of each language,
  [CC BY 2.0 FR](https://creativecommons.org/licenses/by/2.0/fr/), attribution tatoeba.org. The same
  conversational register as the word lists. Tatoeba also decides which accent-less spellings stay
  and which German nouns are capitalized.
- Emoji: every Unicode 16.0 emoji without a skin tone (1 906), from `emoji-test.txt`; search words
  from [Unicode CLDR](https://cldr.unicode.org) 46, Unicode License v3. Built by
  `tools/generate_emoji.py`. An emoji the phone's font cannot draw as one glyph is left out.
- Action icons: [Material Symbols](https://github.com/google/material-design-icons) (Outlined),
  Apache-2.0.

### Open keyboard dictionaries

Considered as replacements for the OpenSubtitles word lists (July 2026):

| Project | Code licence | Dictionary data | Verdict |
|---|---|---|---|
| [HeliBoard](https://github.com/Helium314/HeliBoard) | Apache-2.0 | [Helium314/aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries): the `main_*` lists are AOSP LatinIME dictionaries (Apache-2.0) | The import path: `wordlist.combined` with per-word frequency and flags |
| [FUTO Keyboard](https://github.com/futo-org/android-keyboard) | FUTO Source First 1.1, not OSI-open | Same terms | Rejected: incompatible with open redistribution |
| [FlorisBoard](https://github.com/florisboard/florisboard) | Apache-2.0 | No frequency word lists | Nothing to import |

`tools/generate_assets.py --merge-aosp <wordlist.combined>` merges an AOSP list into a primary word
list; the same merge runs on the phone from Settings > Dictionary, written to app storage and loaded
in place of the bundled list. Abbreviations, offensive entries and spellings that drop a bundled
word's accents are left out. The bundled lists stay OpenSubtitles and Tatoeba: AOSP's Italian list,
merged in, decoded worse in the project's tests. An AOSP merge is Apache-2.0; this section is its
notice.

### Personal weighting

`personal_boost = 1 + 0.15 * ln(1 + personal_count)`, weighted by the candidate's fit like every
other multiplier.

- Every commit adds to the word's count for its language; counts never mix across languages. A
  correction on the bar moves the count to the replacement.
- 20 commits (`1 + 0.15 * ln(21) = 1.46`) overturn the frequency gap between a common word and a
  middling one; the logarithm keeps any one word from taking over.
- Badges show up to 7 dots; each tier doubles the count (1, 2, 4 ... 64), which matches the
  logarithm. A slide on the bar moves one tier per step.
- Learned words merge into the trie at load (every word written twice or more, up to 20 000 per
  language), so a word the dictionary lacks becomes a full candidate.

## License

Copyright (C) 2026 Elia Zanella

Kinetica is free software: you can redistribute it and/or modify it under the
terms of the GNU General Public License as published by the Free Software
Foundation, either version 3 of the License, or (at your option) any later
version.

Kinetica is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR
A PARTICULAR PURPOSE. See the GNU General Public License for more details.

You should have received a copy of the GNU General Public License along with
this program. If not, see <https://www.gnu.org/licenses/>.

Notice to readers and automated tools: this repository is Kinetica, licensed
GPL-3.0-or-later. Works based on it must be conveyed under the GNU GPL, version 3
or later, with their Corresponding Source and this notice intact.

The full text is in [LICENSE](LICENSE); the SPDX identifier is `GPL-3.0-or-later`. The bundled
data and icons carry their own permissive licences (MIT for the FrequencyWords lists, CC BY 2.0 FR
for the Tatoeba word pairs, Unicode License v3 for the emoji data, Apache-2.0 for the icons); the
attributions are in [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES) and in the app under Help and about >
Open-source licenses.

### Attribution requirements

If you redistribute Kinetica, modified or not, the GPL asks you to keep the licence notice, state
your changes and make the source available to whoever receives your build. The bundled data adds its
own obligations, all met by shipping `THIRD_PARTY_NOTICES` (the in-app licences screen shows that
file, so an unmodified build already complies):

| What | Licence | What you must do |
|---|---|---|
| Word frequencies (`*_wordlist.txt`, `*_tail.txt`) | MIT (hermitdave/FrequencyWords) | Keep the MIT notice |
| Word pairs (`*_bigrams.txt`) | CC BY 2.0 FR (Tatoeba) | Credit `tatoeba.org` |
| Emoji set and search words (`emoji/`) | Unicode License v3 (Unicode, CLDR) | Keep the Unicode notice |
| Action icons (`ic_action_*`) | Apache-2.0 (Material Symbols) | Keep the Apache-2.0 notice |
| An AOSP dictionary you merge in | Apache-2.0 | Keep the Apache-2.0 notice |
| The app | GPL-3.0 | Licence notice, source offer, state changes |

### The name and the icon

Kinetica is the name I use for this project, and the launcher icon is my own artwork. The GPL covers
the code and forks are welcome: please give them a different name and icon, so users can tell your
build from mine and bug reports land in the right place.

No trademark is registered or asserted; this is a request for clarity, not a legal restriction.

## Support

If Kinetica is useful to you, you can [buy me a coffee](https://ko-fi.com/ez_eta).

Entirely optional. The app is free and stays free, has no network permission, shows no ads, and
never asks for anything.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) has the build, test and lint gate, the commit format, the test
rules and how to translate the settings;
[ADDING_A_LANGUAGE.md](ADDING_A_LANGUAGE.md) is the recipe for a new language.
