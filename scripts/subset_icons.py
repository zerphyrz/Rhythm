#!/usr/bin/env python3
"""Cut Material Symbols down to the icons the app uses.

    pip install fonttools
    python3 scripts/subset_icons.py MaterialSymbolsOutlined[FILL,GRAD,opsz,wght].ttf

Get the full font from https://github.com/google/material-design-icons (variablefont/). Every string
in the Kotlin sources that is also an icon name is kept, so names chosen at run time are covered too.
Writes the variable font, a fixed filled one for phones that cannot vary a font, and icon_names.txt,
which a unit test compares with the sources. Run it again after using a new icon.
"""
import re
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

ROOT = Path(__file__).resolve().parent.parent
FONTS = ROOT / "app/src/main/res/font"
NAMES = ROOT / "app/src/test/resources/icon_names.txt"


def ligatures(font):
    """Icon name -> (glyph names spelling it, resulting glyph)."""
    letters = {glyph: chr(code) for code, glyph in font.getBestCmap().items() if code < 0x80}
    found = {}
    for lookup in font["GSUB"].table.LookupList.Lookup:
        for table in lookup.SubTable:
            table = getattr(table, "ExtSubTable", table)
            for first, ligs in getattr(table, "ligatures", {}).items():
                for lig in ligs:
                    spelled = [first, *lig.Component]
                    if all(g in letters for g in spelled):
                        found["".join(letters[g] for g in spelled)] = lig.LigGlyph
    return found


def main(source):
    code = "\n".join(p.read_text() for p in (ROOT / "app/src/main/java").rglob("*.kt"))
    words = set(re.findall(r'"([a-z0-9_]+)"', code))
    font = TTFont(source)
    icons = ligatures(font)
    wanted = sorted(words & icons.keys())

    def cut(font):
        options = subset.Options(layout_features=["*"], notdef_outline=True, glyph_names=False)
        cutter = subset.Subsetter(options)
        cutter.populate(text="abcdefghijklmnopqrstuvwxyz0123456789_ ", glyphs=[icons[n] for n in wanted])
        keep = set(wanted)
        letters = {g: chr(c) for c, g in font.getBestCmap().items() if c < 0x80}
        for lookup in font["GSUB"].table.LookupList.Lookup:
            for table in lookup.SubTable:
                table = getattr(table, "ExtSubTable", table)
                if hasattr(table, "ligatures"):
                    table.ligatures = {
                        first: kept
                        for first, ligs in table.ligatures.items()
                        if (kept := [l for l in ligs if "".join(letters.get(g, "?") for g in [first, *l.Component]) in keep])
                    }
        cutter.subset(font)
        return font

    cut(font).save(FONTS / "material_symbols_outlined.ttf")
    filled = instancer.instantiateVariableFont(TTFont(source), {"FILL": 1, "GRAD": 0, "opsz": 24, "wght": 400})
    cut(filled).save(FONTS / "material_symbols_filled.ttf")
    NAMES.parent.mkdir(parents=True, exist_ok=True)
    NAMES.write_text("\n".join(wanted) + "\n")
    print(len(wanted), "icons")


main(sys.argv[1])
