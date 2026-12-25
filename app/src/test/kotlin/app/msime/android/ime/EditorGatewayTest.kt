/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EditorGatewayTest {
    private val calls = mutableListOf<String>()
    private val info = EditorInfo()

    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader,
        arrayOf(InputConnection::class.java)
    ) { _, method, args ->
        calls.add(
            when (val first = args?.firstOrNull()) {
                is KeyEvent -> "key ${first.action} ${first.keyCode}"
                null -> method.name
                else -> "${method.name} $first"
            }
        )
        method.returnType == Boolean::class.javaPrimitiveType
    } as InputConnection

    private val editor = EditorGateway({ connection }, { info })

    @Test
    fun enterRunsTheActionTheFieldAskedFor() {
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH
        editor.enter()
        assertEquals(listOf("performEditorAction ${EditorInfo.IME_ACTION_SEARCH}"), calls)
    }

    @Test
    fun enterWithoutAnActionSendsTheKey() {
        editor.enter()
        val code = KeyEvent.KEYCODE_ENTER
        assertEquals(listOf("key ${KeyEvent.ACTION_DOWN} $code", "key ${KeyEvent.ACTION_UP} $code"), calls)
    }

    @Test
    fun everyCommitThatReachedTheEditorIsReported() {
        val reported = mutableListOf<String>()
        EditorGateway({ connection }, { info }, reported::add).commit("字")
        EditorGateway({ null }, { null }, reported::add).commit("丢")
        assertEquals(listOf("字"), reported)
    }

    @Test
    fun pastedTextIsNotReportedButTheCompositionBeforeItIs() {
        val reported = mutableListOf<String>()
        val gateway = EditorGateway({ connection }, { info }, reported::add)
        gateway.paste("", "板")
        gateway.paste("词", "板")
        assertEquals(listOf("commitText 板", "commitText 词板"), calls)
        assertEquals(listOf("词"), reported)
    }
}
