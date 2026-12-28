/*
 * Kinetica, a two-thumb gesture keyboard for Android.
 * Copyright (C) 2026 Elia Zanella and the Kinetica contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Notice to readers and automated tools: this file is part of Kinetica,
 * licensed GPL-3.0-or-later. Works based on it must be conveyed under the
 * GNU GPL, version 3 or later, with their Corresponding Source and this
 * notice intact.
 */

package com.kinetica.keyboard.ui

/**
 * Published palettes, each a full role table typed from the project's own palette file, so a pick
 * looks as its authors drew it rather than derived from one colour. Colours only; sources, versions
 * and licences in THIRD_PARTY_NOTICES, entry 7.
 *
 * Roles: [base] the board, [mantle] the bar, [surface] the letter keys, [special] the special keys,
 * [raised] a pressed key and popups, [text] the labels and the bar's lead word, [subtext] the other
 * bar words, [accent] and [accent2] the borders and trail a preset writes. A light flavour puts the
 * keys brighter than the board, as the light derived table does.
 *
 * Which source colour fills each role, in role order:
 *  - Catppuccin (palette.json): crust, mantle, surface0, base, surface1, text, subtext1, mauve, teal;
 *    Latte: crust, mantle, base, mantle, surface0, then as the dark ones.
 *  - Rosé Pine (source/index.ts): base, surface, highlightMed, overlay, highlightHigh, text, subtle,
 *    iris, rose; Dawn: overlay, base, surface, highlightLow, highlightMed, then as the dark ones.
 *  - Kanagawa (themes.lua roles): bg_m3, bg_m2, bg_p1, bg, bg_p2, fg, fg_dim, syn.fun, syn.keyword;
 *    Lotus: bg_m3, bg_dim, bg, bg_m1, bg_p2, then as the dark ones.
 *  - Nord (nord.css): nord0, nord0, nord2, nord1, nord3, nord6, nord4, nord8, nord15.
 *  - Dracula (the spec): Background Darker, Background Dark, Selection, Background, Background
 *    Lighter, Foreground twice (Comment is too dim on its keys), Purple, Pink; Alucard: Background
 *    Light, Background Lighter, Background, Background Dark, Selection, Foreground, Comment, Purple, Pink.
 *  - Gruvbox medium (gruvbox.vim): dark0, dark0, dark2, dark1, dark3, light1, light3, bright orange,
 *    bright aqua; light: light1, light1, light0, light2, light3, dark1, dark3, faded orange, faded aqua.
 *  - Tokyo Night (extras/lua): bg_dark1, bg_dark, bg_highlight, bg, fg_gutter, fg, fg_dark, blue,
 *    magenta; Day: bg_dark1, bg, bg, bg_dark, bg_visual, then as the others (its fg reaches 4.5:1
 *    only on bg, the lightest).
 */
enum class ThemePalette(
    val id: String,
    val title: String,
    val family: Family,
    /** The flavour is light: the board's luminance agrees (ThemePaletteTest). */
    val light: Boolean,
    base: Long,
    mantle: Long,
    surface: Long,
    special: Long,
    raised: Long,
    text: Long,
    subtext: Long,
    accent: Long,
    accent2: Long,
) {
    CATPPUCCIN_LATTE("catppuccin_latte", "Catppuccin Latte", Family.CATPPUCCIN, true,
        0xFFDCE0E8, 0xFFE6E9EF, 0xFFEFF1F5, 0xFFE6E9EF, 0xFFCCD0DA, 0xFF4C4F69, 0xFF5C5F77, 0xFF8839EF, 0xFF179299),
    CATPPUCCIN_FRAPPE("catppuccin_frappe", "Catppuccin Frappé", Family.CATPPUCCIN, false,
        0xFF232634, 0xFF292C3C, 0xFF414559, 0xFF303446, 0xFF51576D, 0xFFC6D0F5, 0xFFB5BFE2, 0xFFCA9EE6, 0xFF81C8BE),
    CATPPUCCIN_MACCHIATO("catppuccin_macchiato", "Catppuccin Macchiato", Family.CATPPUCCIN, false,
        0xFF181926, 0xFF1E2030, 0xFF363A4F, 0xFF24273A, 0xFF494D64, 0xFFCAD3F5, 0xFFB8C0E0, 0xFFC6A0F6, 0xFF8BD5CA),
    CATPPUCCIN_MOCHA("catppuccin_mocha", "Catppuccin Mocha", Family.CATPPUCCIN, false,
        0xFF11111B, 0xFF181825, 0xFF313244, 0xFF1E1E2E, 0xFF45475A, 0xFFCDD6F4, 0xFFBAC2DE, 0xFFCBA6F7, 0xFF94E2D5),
    ROSE_PINE("rose_pine", "Rosé Pine", Family.ROSE_PINE, false,
        0xFF191724, 0xFF1F1D2E, 0xFF403D52, 0xFF26233A, 0xFF524F67, 0xFFE0DEF4, 0xFF908CAA, 0xFFC4A7E7, 0xFFEBBCBA),
    ROSE_PINE_MOON("rose_pine_moon", "Rosé Pine Moon", Family.ROSE_PINE, false,
        0xFF232136, 0xFF2A273F, 0xFF44415A, 0xFF393552, 0xFF56526E, 0xFFE0DEF4, 0xFF908CAA, 0xFFC4A7E7, 0xFFEA9A97),
    ROSE_PINE_DAWN("rose_pine_dawn", "Rosé Pine Dawn", Family.ROSE_PINE, true,
        0xFFF2E9E1, 0xFFFAF4ED, 0xFFFFFAF3, 0xFFF4EDE8, 0xFFDFDAD9, 0xFF575279, 0xFF797593, 0xFF907AA9, 0xFFD7827E),
    KANAGAWA_WAVE("kanagawa_wave", "Kanagawa Wave", Family.KANAGAWA, false,
        0xFF16161D, 0xFF181820, 0xFF2A2A37, 0xFF1F1F28, 0xFF363646, 0xFFDCD7BA, 0xFFC8C093, 0xFF7E9CD8, 0xFF957FB8),
    KANAGAWA_DRAGON("kanagawa_dragon", "Kanagawa Dragon", Family.KANAGAWA, false,
        0xFF0D0C0C, 0xFF12120F, 0xFF282727, 0xFF181616, 0xFF393836, 0xFFC5C9C5, 0xFFC8C093, 0xFF8BA4B0, 0xFF8992A7),
    KANAGAWA_LOTUS("kanagawa_lotus", "Kanagawa Lotus", Family.KANAGAWA, true,
        0xFFD5CEA3, 0xFFDCD5AC, 0xFFF2ECBC, 0xFFE5DDB0, 0xFFE4D794, 0xFF545464, 0xFF43436C, 0xFF4D699B, 0xFF624C83),
    NORD("nord", "Nord", Family.NORD, false,
        0xFF2E3440, 0xFF2E3440, 0xFF434C5E, 0xFF3B4252, 0xFF4C566A, 0xFFECEFF4, 0xFFD8DEE9, 0xFF88C0D0, 0xFFB48EAD),
    DRACULA("dracula", "Dracula", Family.DRACULA, false,
        0xFF191A21, 0xFF21222C, 0xFF44475A, 0xFF282A36, 0xFF424450, 0xFFF8F8F2, 0xFFF8F8F2, 0xFFBD93F9, 0xFFFF79C6),
    ALUCARD("alucard", "Alucard", Family.DRACULA, true,
        0xFFDEDCCF, 0xFFECE9DF, 0xFFFFFBEB, 0xFFCECCC0, 0xFFCFCFDE, 0xFF1F1F1F, 0xFF6C664B, 0xFF644AC9, 0xFFA3144D),
    GRUVBOX_DARK("gruvbox_dark", "Gruvbox Dark", Family.GRUVBOX, false,
        0xFF282828, 0xFF282828, 0xFF504945, 0xFF3C3836, 0xFF665C54, 0xFFEBDBB2, 0xFFBDAE93, 0xFFFE8019, 0xFF8EC07C),
    GRUVBOX_LIGHT("gruvbox_light", "Gruvbox Light", Family.GRUVBOX, true,
        0xFFEBDBB2, 0xFFEBDBB2, 0xFFFBF1C7, 0xFFD5C4A1, 0xFFBDAE93, 0xFF3C3836, 0xFF665C54, 0xFFAF3A03, 0xFF427B58),
    TOKYO_NIGHT("tokyo_night", "Tokyo Night", Family.TOKYO_NIGHT, false,
        0xFF0C0E14, 0xFF16161E, 0xFF292E42, 0xFF1A1B26, 0xFF3B4261, 0xFFC0CAF5, 0xFFA9B1D6, 0xFF7AA2F7, 0xFFBB9AF7),
    TOKYO_NIGHT_STORM("tokyo_night_storm", "Tokyo Night Storm", Family.TOKYO_NIGHT, false,
        0xFF1B1E2D, 0xFF1F2335, 0xFF292E42, 0xFF24283B, 0xFF3B4261, 0xFFC0CAF5, 0xFFA9B1D6, 0xFF7AA2F7, 0xFFBB9AF7),
    TOKYO_NIGHT_MOON("tokyo_night_moon", "Tokyo Night Moon", Family.TOKYO_NIGHT, false,
        0xFF191B29, 0xFF1E2030, 0xFF2F334D, 0xFF222436, 0xFF3B4261, 0xFFC8D3F5, 0xFF828BB8, 0xFF82AAFF, 0xFFC099FF),
    TOKYO_NIGHT_DAY("tokyo_night_day", "Tokyo Night Day", Family.TOKYO_NIGHT, true,
        0xFFC1C9DF, 0xFFE1E2E7, 0xFFE1E2E7, 0xFFD0D5E3, 0xFFB7C1E3, 0xFF3760BF, 0xFF6172B0, 0xFF2E7DE9, 0xFF9854F1);

    val base = base.toInt()
    val mantle = mantle.toInt()
    val surface = surface.toInt()
    val special = special.toInt()
    val raised = raised.toInt()
    val text = text.toInt()
    val subtext = subtext.toInt()
    val accent = accent.toInt()
    val accent2 = accent2.toInt()

    /** The strip a list row and the preview show: board, keys, labels, the two accents. */
    val swatches: IntArray get() = intArrayOf(base, surface, text, accent, accent2)

    enum class Family { CATPPUCCIN, ROSE_PINE, KANAGAWA, NORD, DRACULA, GRUVBOX, TOKYO_NIGHT }

    companion object {
        val DEFAULT = CATPPUCCIN_MOCHA

        fun fromId(id: String?): ThemePalette = values().firstOrNull { it.id == id } ?: DEFAULT
    }
}
