/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class PreeditCaretTest {
    private fun stops(raw: String, split: String, full: String, label: String) =
        (0..raw.length).map { caretInLabel(raw, it, split, full, label) }

    @Test
    fun quanpinStandsAfterEachLetterAndSkipsSyllableGaps() {
        assertEquals(listOf(0, 1, 2, 4, 5, 6), stops("nihao", "ni hao", "ni hao", "ni'hao"))
    }

    @Test
    fun aTypedCutIsAPlaceOfItsOwn() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), stops("xi'an", "xi'an", "xi'an", "xi'an"))
    }

    @Test
    fun lettersWithoutGapsAreCountedOneByOne() {
        assertEquals(listOf(0, 1, 2, 3, 4, 5), stops("nihao", "ni hao", "ni hao", "nihao"))
        assertEquals(listOf(0, 1, 2, 3, 4, 5, 6), stops("iphone", "iphone", "iphone", "iPhone"))
    }

    @Test
    fun shuangpinSpelledOutStandsAfterTheInitialInsideASyllable() {
        assertEquals(listOf(0, 1, 2, 4, 7), stops("nihh", "ni hh", "ni hang", "ni'hang"))
    }

    @Test
    fun aTwoLetterInitialCountsAsOneKey() {
        assertEquals(listOf(0, 2, 5, 7, 9), stops("vsgo", "vs go", "zhong guo", "zhong'guo"))
    }

    @Test
    fun codesAfterASyllableKeepTheirOwnPlaces() {
        assertEquals(
            listOf(0, 2, 3, 5, 7, 9, 10, 11),
            stops("ujiujmj", "uj iu jmj", "shi jiu jmj", "shi'jiu'jmj")
        )
    }

    @Test
    fun spelledOutWithoutGapsFollowsTheSameLetters() {
        assertEquals(listOf(0, 2, 5, 6, 8), stops("vsgo", "vs go", "zhong guo", "zhongguo"))
    }

    @Test
    fun readingsThatDoNotMatchStayInsideTheLabel() {
        assertEquals(listOf(0, 1, 2, 3, 3), stops("abcd", "ab cd", "xyz", "xyz"))
    }
}
