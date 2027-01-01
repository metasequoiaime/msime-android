/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import app.msime.android.core.MsimeInputService
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RegisteredFeaturesTest {
    @Test
    fun everyKeyboardFeatureIsRegistered() =
        assertEquals(emptySet<String>(), declaring("KeyboardFeature") - registered({ featureRegistry }, "features"))

    @Test
    fun everyKeyboardPanelIsRegistered() =
        assertEquals(emptySet<String>(), declaring("KeyboardPanel") - registered({ panelHost }, "registered"))

    @Test
    fun featuresAreAskedInTheOrderTheyWereRegistered() = assertEquals(
        listOf(
            "ServiceRecords",
            "ConsentHint",
            "ClipOffer",
            "ClearRecovery",
            "EngineConfigurator",
            "WubiTableHint",
            "OnlineSuggestions",
            "NextWords",
            "InputController",
            "GridKeyboard",
            "SingleCharacterToggle",
            "QuickModes",
            "FieldKeypad",
            "NumberPage",
            "JapaneseSupport",
            "VoiceHost",
            "TranslationFeature",
            "TranslateBox",
            "ClipboardLockFollower",
            "EnglishPhrasesFeature",
            "LanguageModelFeature",
            "NeuralFeature"
        ),
        inOrder({ featureRegistry }, "features")
    )

    @Test
    fun panelsAreListedInTheOrderTheyWereRegistered() = assertEquals(
        listOf("HandwritingFeature", "UnifiedPanelController", "PanelSearch", "ClipboardController"),
        inOrder({ panelHost }, "registered")
    )

    @Test
    fun everyKeyboardExtensionIsListedForTheServiceLoader() {
        val listed = File("src/main/resources/META-INF/services/app.msime.android.ime.KeyboardExtension")
            .readLines()
            .map { it.substringAfterLast('.') }
            .toSet()
        assertEquals(emptySet<String>(), declaring("KeyboardExtension") - listed)
    }

    private fun registered(owner: MsimeInputService.() -> Any, list: String): Set<String> = inOrder(owner, list).toSet()

    private fun inOrder(owner: MsimeInputService.() -> Any, list: String): List<String> {
        val holder = ServiceHarness().service.owner()
        return (member(holder.javaClass, holder, list) as List<*>).map { it!!.javaClass.simpleName }
    }

    private fun member(type: Class<*>, target: Any, name: String): Any =
        type.getDeclaredField(name).also { it.isAccessible = true }.get(target)!!

    private fun declaring(supertype: String): Set<String> {
        val found = File("src/main/java")
            .walk()
            .filter { it.extension == "kt" }
            .flatMap { classesExtending(it.readText(), supertype) }
            .toSet()
        check(found.isNotEmpty()) { "no class declares $supertype" }
        return found
    }

    private fun classesExtending(source: String, supertype: String): Sequence<String> {
        val named = Regex("\\b$supertype\\b(?!\\.)")
        return Regex("(?<!:)\\bclass (\\w+)").findAll(source)
            .filter { named.containsMatchIn(supertypes(source, it.range.last + 1)) }
            .map { it.groupValues[1] }
    }

    private fun supertypes(source: String, from: Int): String {
        var depth = 0
        var colon = -1
        for (at in from until source.length) {
            when (source[at]) {
                '(', '<' -> depth++
                ')' -> depth--
                '>' -> if (source[at - 1] != '-') depth--
                ':' -> if (depth == 0 && colon < 0) colon = at
                '{' -> if (depth == 0) return if (colon < 0) "" else source.substring(colon, at)
                '\n' -> if (depth == 0 && source.startsWith("\n\n", at)) return ""
            }
        }
        return ""
    }
}
