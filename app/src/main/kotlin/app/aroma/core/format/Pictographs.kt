package app.aroma.core.format

/**
 * Strips emoji, as they hide the amount of "🌾 500 g Mehl" from scaling. Keycap digits stay, so "1️⃣" becomes "1".
 * The spaces around a removed emoji become one, or none where none belongs.
 */
fun String.withoutPictographs(): String =
    replace(Emoji) { emoji ->
        val before = getOrNull(emoji.range.first - 1)
        val after = getOrNull(emoji.range.last + 1)
        val ends = before == null || after == null || before.isWhitespace() || after.isWhitespace()
        if (ends || before in "([{" || after in ".,;:!?…)]}" || !Space.containsMatchIn(emoji.value)) "" else " "
    }

/** Pictures, their skin tones, flags and symbols such as "★" or "♡", which posts use as emoji too. */
private val Pictographs =
    words(
        """
        00A9 00AE 203C 2049 20E3 2122 2139 2194-2199 21A9-21AA 231A-231B 2328 2388 23CF 23E9-23F3 23F8-23FA 24C2 25AA-25AB
        25B6 25C0 25FB-25FE 2600-2605 2607-2612 2614-2685 2690-2705 2708-2712 2714 2716 271D 2721 2728 2733-2734 2744 2747
        274C 274E 2753-2755 2757 2763-2767 2795-2797 27A1 27B0 27BF 2934-2935 2B05-2B07 2B1B-2B1C 2B50 2B55 3030 303D 3297
        3299 FE0E-FE0F 1F000-1F0FF 1F10D-1F10F 1F12F 1F16C-1F171 1F17E-1F17F 1F18E 1F191-1F19A 1F1AD-1F1FF 1F201-1F20F
        1F21A 1F22F 1F232-1F23A 1F23C-1F23F 1F249-1F53D 1F546-1F64F 1F680-1F6FF 1F774-1F77F 1F7D5-1F7FF 1F80C-1F80F
        1F848-1F84F 1F85A-1F85F 1F888-1F88F 1F8AE-1F8FF 1F90C-1F93A 1F93C-1F945 1F947-1FAFF 1FC00-1FFFD E0020-E007F
        """,
    ).joinToString("") { range -> range.split('-').joinToString("-") { """\x{$it}""" } }

private val Space = Regex("""[\t\p{Zs}]""")

/** A joiner belongs to emoji only beside one, since Indic scripts join letters with it. */
private val Emoji = Regex("""(?<!$Space)$Space*\x{200D}?(?:[\x{A9}-\x{10FFFF}&&[$Pictographs]][\t\p{Zs}\x{200D}]*)++""")
