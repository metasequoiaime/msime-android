/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.SurroundingText
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class EditorCursorReadTest {
    private var wholeReads = 0

    private fun editorAnswering(around: SurroundingText?) = EditorGateway(
        {
            object : BaseInputConnection(View(RuntimeEnvironment.getApplication()), true) {
                override fun getSurroundingText(before: Int, after: Int, flags: Int) = around

                override fun getExtractedText(request: ExtractedTextRequest, flags: Int): ExtractedText {
                    wholeReads++
                    return ExtractedText().also {
                        it.startOffset = 100
                        it.selectionStart = 9
                        it.selectionEnd = 7
                    }
                }
            }
        },
        { null }
    )

    @Test
    @Config(sdk = [34])
    fun theCursorComesFromASmallReadWhenTheEditorSaysWhereItIs() {
        assertEquals(43, editorAnswering(SurroundingText("", 3, 3, 40)).cursor())
        assertEquals(0, wholeReads)
    }

    @Test
    @Config(sdk = [34])
    fun anEditorThatDoesNotSayWhereTheWindowStartsIsReadInFull() {
        assertEquals(107, editorAnswering(SurroundingText("", 0, 0, -1)).cursor())
        assertEquals(107, editorAnswering(null).cursor())
        assertEquals(2, wholeReads)
    }

    @Test
    @Config(sdk = [29])
    fun anOlderSystemKeepsTheFullRead() {
        assertEquals(107, editorAnswering(null).cursor())
        assertEquals(1, wholeReads)
    }
}
