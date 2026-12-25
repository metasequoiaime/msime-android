/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

data class CharCounts(
    val chinese: Int = 0,
    val latin: Int = 0,
    val digit: Int = 0,
    val punctuation: Int = 0,
    val other: Int = 0
) {
    val total: Int
        get() = chinese + latin + digit + punctuation + other

    operator fun plus(that: CharCounts) = CharCounts(
        chinese + that.chinese,
        latin + that.latin,
        digit + that.digit,
        punctuation + that.punctuation,
        other + that.other
    )

    companion object {
        fun of(text: CharSequence): CharCounts {
            val counts = IntArray(CharClass.entries.size)
            var index = 0
            while (index < text.length) {
                val codePoint = Character.codePointAt(text, index)
                classOf(codePoint)?.let { counts[it.ordinal]++ }
                index += Character.charCount(codePoint)
            }
            return CharCounts(counts[0], counts[1], counts[2], counts[3], counts[4])
        }
    }
}

private enum class CharClass { CHINESE, LATIN, DIGIT, PUNCTUATION, OTHER }

private val CHINESE_RANGES = listOf(
    0x3007..0x3007,
    0x3400..0x4DBF,
    0x4E00..0x9FFF,
    0xF900..0xFAFF,
    0x20000..0x2FA1F,
    0x30000..0x323AF
)

private val PUNCTUATION_TYPES = setOf(
    Character.CONNECTOR_PUNCTUATION,
    Character.DASH_PUNCTUATION,
    Character.START_PUNCTUATION,
    Character.END_PUNCTUATION,
    Character.INITIAL_QUOTE_PUNCTUATION,
    Character.FINAL_QUOTE_PUNCTUATION,
    Character.OTHER_PUNCTUATION
).map { it.toInt() }.toSet()

private fun classOf(codePoint: Int): CharClass? = when {
    Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) -> null

    CHINESE_RANGES.any { codePoint in it } -> CharClass.CHINESE

    Character.isLetter(codePoint) &&
        Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.LATIN -> CharClass.LATIN

    Character.isDigit(codePoint) -> CharClass.DIGIT

    Character.getType(codePoint) in PUNCTUATION_TYPES -> CharClass.PUNCTUATION

    else -> CharClass.OTHER
}
