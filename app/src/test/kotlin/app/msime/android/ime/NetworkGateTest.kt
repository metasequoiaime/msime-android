package app.msime.android.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import app.msime.android.net.NetFeature
import app.msime.android.net.NetRefusal
import app.msime.android.settings.NetworkConsent
import app.msime.android.testing.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Test

class NetworkGateTest {
    private val privacy = PrivacyGate()
    private val on = mutableSetOf<NetFeature>()
    private val consent = NetworkConsent(FakeContext()).apply {
        NetFeature.entries.forEach { accept(it.name, "server") }
    }
    private var destination = "server"
    private val gate = NetworkGate(privacy, consent, { destination }) { it in on }

    private fun refusals(test: Boolean = false) = NetFeature.entries.associateWith { gate.refusal(it, test) }

    private val inputFeatures = setOf(NetFeature.CLOUD, NetFeature.AI, NetFeature.TRANSLATION, NetFeature.VOICE)

    @Test
    fun everythingIsRefusedWhileSwitchedOff() {
        assertEquals(NetFeature.entries.associateWith { NetRefusal.SWITCHED_OFF }, refusals())
    }

    @Test
    fun switchingOneFeatureOnAllowsOnlyThatOne() {
        for (feature in NetFeature.entries) {
            on.clear()
            on += feature
            assertEquals(listOf(feature), refusals().filterValues { it == null }.keys.toList())
        }
    }

    @Test
    fun aSensitiveFieldRefusesWhatBelongsToTheFieldButNotSyncOrUpdates() {
        on += NetFeature.entries
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        for ((type, options) in listOf(
            password to 0,
            InputType.TYPE_CLASS_TEXT to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        )) {
            privacy.onEditor(type, options)
            assertEquals(
                NetFeature.entries.associateWith {
                    if (it in inputFeatures) NetRefusal.SENSITIVE_INPUT else null
                },
                refusals()
            )
        }
        privacy.onEditorFinished()
        assertEquals(NetFeature.entries.associateWith { null }, refusals())
    }

    @Test
    fun aSwitchThatIsOnWithoutAConfirmationCountsAsOff() {
        on += NetFeature.entries
        destination = "another server"

        assertEquals(NetFeature.entries.associateWith { NetRefusal.SWITCHED_OFF }, refusals())
    }

    @Test
    fun aConnectionTestIsAnExplicitActionAndIsAlwaysAllowed() {
        assertEquals(NetFeature.entries.associateWith { null }, refusals(test = true))
    }
}
