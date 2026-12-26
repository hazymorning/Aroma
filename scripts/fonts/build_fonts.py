"""Builds Aroma's font files from variable fonts: the cuts the app uses, Latin letters only, with the spaces, hyphens
and fractions the fonts lack. The fractions are small figures of a heavier cut, so their strokes match the text's.

The sources are InstrumentSans[wdth,wght].ttf from https://github.com/Instrument/instrument-sans, and
Newsreader[opsz,wght].ttf and Newsreader-Italic[opsz,wght].ttf from https://github.com/productiontype/Newsreader.

python3 -I build_fonts.py <source dir> <output dir>
"""
import sys

from fontTools import subset
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables import ttProgram
from fontTools.ttLib.tables._g_l_y_f import Glyph, GlyphComponent, GlyphCoordinates
from fontTools.varLib import instancer

SRC, OUT = sys.argv[1], sys.argv[2]

UNICODES = (
    list(range(0x20, 0x7F)) + list(range(0xA0, 0x180)) +
    [0x192, 0x2C6, 0x2DA, 0x2DC, 0x2009, 0x200A, 0x200B, 0x2060, 0x202F, 0x2044, 0x20AC, 0x2122, 0x2212, 0x2190, 0x2192, 0x2197]
    + list(range(0x2010, 0x2016)) + list(range(0x2018, 0x201F)) + [0x2020, 0x2021, 0x2022, 0x2026, 0x2030, 0x2032, 0x2033, 0x2039, 0x203A]
    + list(range(0x2150, 0x215F))
)

FRACTIONS = {
    0xBD: (1, 2), 0xBC: (1, 4), 0xBE: (3, 4), 0x2153: (1, 3), 0x2154: (2, 3), 0x2155: (1, 5), 0x2156: (2, 5),
    0x2157: (3, 5), 0x2158: (4, 5), 0x2159: (1, 6), 0x215A: (5, 6), 0x215B: (1, 8), 0x215C: (3, 8), 0x215D: (5, 8), 0x215E: (7, 8),
}
DIGITS = ["zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine"]
ROUND_XY_TO_GRID = 0x4


def add_glyph(font, name, glyph, advance, lsb=None):
    glyf = font["glyf"]
    order = font.getGlyphOrder()
    if name not in glyf.glyphs:
        order.append(name)
        font.setGlyphOrder(order)
    glyf.glyphs[name] = glyph
    glyph.recalcBounds(glyf)
    font["hmtx"].metrics[name] = (advance, glyph.xMin if lsb is None else lsb)


def map_code(font, code, name):
    for table in font["cmap"].tables:
        if table.isUnicode():
            table.cmap[code] = name


def composite(components):
    glyph = Glyph()
    glyph.numberOfContours = -1
    glyph.components = []
    for name, x, y in components:
        c = GlyphComponent()
        c.glyphName, c.x, c.y, c.flags = name, int(round(x)), int(round(y)), ROUND_XY_TO_GRID
        glyph.components.append(c)
    return glyph


def add_spaces(font, narrow_share):
    hmtx, cmap = font["hmtx"], font.getBestCmap()
    narrow = int(round(hmtx[cmap[0x20]][0] * narrow_share))
    for code, name, width in [(0x202F, "uni202F", narrow), (0x2009, "uni2009", narrow), (0x200B, "uni200B", 0), (0x2060, "uni2060", 0)]:
        if code not in cmap:
            add_glyph(font, name, TTGlyphPen(None).glyph(), width, 0)
            map_code(font, code, name)
    hyphen = cmap[0x2D]
    for code, name in [(0x2010, "uni2010"), (0x2011, "uni2011"), (0xAD, "uni00AD")]:
        if code not in cmap:
            add_glyph(font, name, composite([(hyphen, 0, 0)]), *hmtx[hyphen])
            map_code(font, code, name)


def add_fractions(font, heavy, scale, cap):
    glyf, hglyf, hhmtx, hcmap = font["glyf"], heavy["glyf"], heavy["hmtx"], heavy.getBestCmap()
    small = [name + ".small" for name in DIGITS]
    for digit, name in enumerate(small):
        source = hcmap[0x30 + digit]
        coords, ends, flags = hglyf[source].getCoordinates(hglyf)
        glyph = Glyph()
        glyph.numberOfContours = len(ends)
        glyph.coordinates = GlyphCoordinates([(x * scale, y * scale) for x, y in coords])
        glyph.coordinates.toInt()
        glyph.endPtsOfContours = list(ends)
        glyph.flags = bytearray(flags)
        glyph.program = ttProgram.Program()
        glyph.program.fromBytecode(b"")
        add_glyph(font, name, glyph, int(round(hhmtx[source][0] * scale)))
    run, stem = cap * 0.5, cap * 0.095
    pen = TTGlyphPen(None)
    pen.moveTo((0, 0))
    pen.lineTo((stem, 0))
    pen.lineTo((run + stem, cap))
    pen.lineTo((run, cap))
    pen.closePath()
    add_glyph(font, "fraction", pen.glyph(), int(round(run * 0.55 + stem)), 0)
    map_code(font, 0x2044, "fraction")
    lift = cap - cap * scale
    gap, margin = cap * 0.03, cap * 0.04
    for code, (numerator, denominator) in FRACTIONS.items():
        n, d = small[numerator], small[denominator]
        x_slash = margin + glyf[n].xMax + gap - run * (lift / cap)
        d_left = x_slash + run * scale + stem + gap - glyf[d].xMin
        advance = d_left + glyf[d].xMax + margin
        name = f"frac{numerator}{denominator}"
        add_glyph(font, name, composite([(n, margin, lift), ("fraction", x_slash, 0), (d, d_left, 0)]), int(round(advance)), int(round(margin)))
        map_code(font, code, name)


def finish(font, path, family, style, full):
    name = font["name"]
    for record in list(name.names):
        if record.nameID in (1, 2, 3, 4, 6, 16, 17, 21, 22, 25):
            name.removeNames(nameID=record.nameID)
    for name_id, text in [(1, family), (2, style), (4, full), (6, full.replace(" ", "")), (3, full + "; Aroma")]:
        name.setName(text, name_id, 3, 1, 0x409)
    if "STAT" in font:
        del font["STAT"]
    options = subset.Options()
    options.layout_features = ["*"]
    options.name_IDs = ["*"]
    options.notdef_outline = True
    options.glyph_names = False
    options.hinting = False
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=UNICODES)
    subsetter.subset(font)
    font.save(path)


def sans(weight, out, family, full):
    variable = TTFont(f"{SRC}/InstrumentSans[wdth,wght].ttf")
    font = instancer.instantiateVariableFont(variable, {"wdth": 100, "wght": weight})
    heavy = instancer.instantiateVariableFont(variable, {"wdth": 100, "wght": weight + 160})
    add_spaces(font, 0.6)
    add_fractions(font, heavy, 0.58, font["OS/2"].sCapHeight)
    finish(font, f"{OUT}/{out}", family, "Regular", full)


def serif(source, opsz, weight, out, label, style="Regular"):
    font = instancer.instantiateVariableFont(TTFont(f"{SRC}/{source}"), {"opsz": opsz, "wght": weight})
    add_spaces(font, 0.55)
    family = f"Newsreader {label}"
    finish(font, f"{OUT}/{out}", family, style, family if style == "Regular" else f"{family} {style}")


sans(400, "instrument_sans_regular.ttf", "Instrument Sans", "Instrument Sans Regular")
sans(500, "instrument_sans_medium.ttf", "Instrument Sans Medium", "Instrument Sans Medium")
serif("Newsreader[opsz,wght].ttf", 34, 400, "newsreader_display.ttf", "Display")
serif("Newsreader[opsz,wght].ttf", 22, 400, "newsreader_subhead.ttf", "Subhead")
serif("Newsreader[opsz,wght].ttf", 22, 600, "newsreader_subhead_semibold.ttf", "Subhead SemiBold")
serif("Newsreader[opsz,wght].ttf", 17, 400, "newsreader_text.ttf", "Text")
serif("Newsreader-Italic[opsz,wght].ttf", 17, 400, "newsreader_text_italic.ttf", "Text", "Italic")
