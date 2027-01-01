"""Builds Aroma's font files from two variable fonts, with the fractions and the narrow space that they lack.

Literata is for titles, in one cut for large, one for middle and one for small sizes. Its lines are set so that capitals
stand in their middle.

Everything else is Mona Sans in four weights. Its figures of equal width have a foot under the 1 and a stroke through the
0. Here they are the usual figures, each in the middle of the same width. Its licence keeps the name Mona for the original,
so these files are called Aroma Sans.

The sources are the packages @fontsource-variable/literata 6.0.3 and @fontsource-variable/mona-sans 6.0.2 from npm, which
have the font in one file for each alphabet.

python3 -I build_fonts.py <folder "files" of Literata> <folder "files" of Mona Sans> <output dir>
"""
import os
import sys
import tempfile

from fontTools import merge
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables._g_l_y_f import Glyph, GlyphComponent
from fontTools.varLib import instancer

LITERATA, MONA, OUT = sys.argv[1:4]
ALPHABETS = ["latin", "latin-ext", "vietnamese", "extra"]

# The weight taken from the source, and the one Android asks for.
SANS = {"Regular": (400, 400), "Medium": (540, 500), "SemiBold": (640, 600), "Bold": (710, 700)}

# The size a cut is drawn for, and its weight.
TITLES = {"Display": (64, 610), "Title": (36, 620), "Text": (18, 630)}
SEMIBOLD = 600

DIGITS = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"]
FRACTIONS = {
    0x2153: (1, 3), 0x2154: (2, 3), 0x2155: (1, 5), 0x2156: (2, 5), 0x2157: (3, 5), 0x2158: (4, 5), 0x2159: (1, 6), 0x215A: (5, 6),
}
NARROW_SPACE = 0x202F
NARROW_SHARE = 0.8
ROUND_XY_TO_GRID, ARGS_ARE_XY = 0x4, 0x2


def composite(parts):
    glyph = Glyph()
    glyph.numberOfContours = -1
    glyph.components = []
    for name, x, y in parts:
        part = GlyphComponent()
        part.glyphName, part.x, part.y, part.flags = name, round(x), round(y), ROUND_XY_TO_GRID | ARGS_ARE_XY
        glyph.components.append(part)
    return glyph


def substitutes(font, feature):
    """What the font sets in place of the digits with this feature."""
    table = font["GSUB"].table
    for record in table.FeatureList.FeatureRecord:
        if record.FeatureTag != feature:
            continue
        for index in record.Feature.LookupListIndex:
            for part in table.LookupList.Lookup[index].SubTable:
                mapping = getattr(getattr(part, "ExtSubTable", part), "mapping", {})
                if "one" in mapping:
                    return mapping
    raise ValueError(f"no figures for {feature}")


def set_glyph(font, name, glyph, advance):
    glyf = font["glyf"]
    if name not in glyf.glyphs:
        order = font.getGlyphOrder() + [name]
        font.setGlyphOrder(order)
        glyf.glyphOrder = order
        font["maxp"].numGlyphs = len(order)
    glyf.glyphs[name] = glyph
    if glyph.numberOfContours:
        glyph.recalcBounds(glyf)
    font["hmtx"][name] = (round(advance), glyph.xMin if glyph.numberOfContours else 0)


def map_code(font, code, name):
    for table in font["cmap"].tables:
        if table.isUnicode():
            table.cmap[code] = name


def add_even_figures(font):
    hmtx, even = font["hmtx"], substitutes(font, "tnum")
    for digit in DIGITS:
        width = hmtx[even[digit]][0]
        set_glyph(font, even[digit], composite([(digit, (width - hmtx[digit][0]) / 2, 0)]), width)


def add_fractions(font):
    """Built like the ½ that the font has."""
    glyf, hmtx, cmap = font["glyf"], font["hmtx"], font.getBestCmap()
    over, under = substitutes(font, "numr"), substitutes(font, "dnom")
    _, slash, two = glyf[cmap[0xBD]].components
    before = slash.x - hmtx[over["one"]][0]
    for code, (numerator, denominator) in FRACTIONS.items():
        if code in cmap:
            continue
        first, second = over[DIGITS[numerator]], under[DIGITS[denominator]]
        at = hmtx[first][0] + before
        rest = at + two.x - slash.x
        name = f"uni{code:04X}"
        set_glyph(font, name, composite([(first, 0, 0), (cmap[0x2044], at, 0), (second, rest, 0)]), rest + hmtx[second][0])
        map_code(font, code, name)


def add_narrow_space(font):
    if NARROW_SPACE in font.getBestCmap():
        return
    space = Glyph()
    space.numberOfContours = 0
    set_glyph(font, "uni202F", space, font["hmtx"]["space"][0] * NARROW_SHARE)
    map_code(font, NARROW_SPACE, "uni202F")


def centre_capitals(font):
    """Ascent and descent keep their sum, so that the lines keep their height."""
    height = font["hhea"].ascent - font["hhea"].descent
    ascent = round((height + font["OS/2"].sCapHeight) / 2)
    font["hhea"].ascent = font["OS/2"].sTypoAscender = font["OS/2"].usWinAscent = ascent
    font["hhea"].descent = font["OS/2"].sTypoDescender = ascent - height
    font["OS/2"].usWinDescent = height - ascent


def rename(font, family, style, weight):
    plain = style in ("Regular", "Bold")
    names = {
        1: family if plain else f"{family} {style}",
        2: style if plain else "Regular",
        3: f"{family} {style} 1.0",
        4: f"{family} {style}",
        6: f"{family.replace(' ', '')}-{style}",
    }
    table = font["name"]
    for record in list(table.names):
        if record.nameID in (16, 17, 21, 22, 25):
            table.removeNames(nameID=record.nameID)
        elif record.nameID in names:
            record.string = names[record.nameID]
    font["OS/2"].usWeightClass = weight


def cut(source, axes):
    with tempfile.TemporaryDirectory() as folder:
        parts = []
        for alphabet in ALPHABETS:
            part = instancer.instantiateVariableFont(TTFont(f"{source}-{alphabet}-standard-normal.woff2"), axes)
            part.flavor = None
            parts.append(f"{folder}/{alphabet}.ttf")
            part.save(parts[-1])
        font = merge.Merger().merge(parts)
    for tag in ("STAT", "DSIG", "fvar", "avar", "HVAR", "MVAR", "VVAR", "gvar", "vhea", "vmtx"):
        if tag in font:
            del font[tag]
    font["post"].formatType = 3.0
    return font


def build_sans(style, source_weight, weight):
    font = cut(f"{MONA}/mona-sans", {"wght": source_weight, "wdth": 100})
    add_even_figures(font)
    add_fractions(font)
    add_narrow_space(font)
    rename(font, "Aroma Sans", style, weight)
    font.save(f"{OUT}/aroma_sans_{style.lower()}.ttf")


def build_title(style, size, weight):
    font = cut(f"{LITERATA}/literata", {"opsz": size, "wght": weight})
    add_fractions(font)
    add_narrow_space(font)
    centre_capitals(font)
    rename(font, "Literata", style, SEMIBOLD)
    font.save(f"{OUT}/literata_{style.lower()}.ttf")


os.makedirs(OUT, exist_ok=True)
for name, (heaviness, android) in SANS.items():
    build_sans(name, heaviness, android)
for name, (points, heaviness) in TITLES.items():
    build_title(name, points, heaviness)
