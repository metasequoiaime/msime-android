/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.view.View
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class CandidatePageTest {
    private val harness = ServiceHarness()

    private val strip: CandidateView
        get() = harness.candidateStrip

    private fun refresh() = harness.refreshView()

    private fun pickFromTheSecondPage(spelling: String) {
        harness.type(spelling)
        strip.nextPage()
        assertEquals(1, strip.page)
        harness.keys.onCandidateSelected(strip.pageLength)
    }

    @Test
    fun theNextWordStartsAtItsFirstPage() {
        pickFromTheSecondPage("shi")
        harness.type("n")
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(0, strip.page)
    }

    @Test
    fun theSameLetterAgainStartsAtItsFirstPage() {
        pickFromTheSecondPage("s")
        harness.type("s")
        assertEquals(0, strip.page)
    }

    @Test
    fun typingOnAfterPagingShowsTheFirstPage() {
        harness.type("sh")
        strip.nextPage()
        harness.type("i")
        assertEquals(0, strip.page)
    }

    @Test
    fun whatIsLeftAfterAPartialPickStartsAtItsFirstPage() {
        pickFromTheSecondPage("nihao")
        assertEquals(true, harness.engine.composing())
        assertEquals(0, strip.page)
    }

    @Test
    fun redrawingTheSameSpellingKeepsThePage() {
        harness.type("shi")
        strip.nextPage()
        refresh()
        assertEquals(1, strip.page)
    }

    @Test
    fun swipingTheSpaceBarWhileComposingLeavesTheCandidatePageAlone() {
        harness.type("shi")
        strip.nextPage()

        harness.press(KeyAction.Space, KeyboardLayouts.ACTION_SWIPE_RIGHT)

        assertEquals(1, strip.page)
    }
}
