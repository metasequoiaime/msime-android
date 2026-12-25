package app.msime.android.settings

import app.msime.android.testing.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConsentTest {
    private val context = FakeContext()
    private val consent = NetworkConsent(context)

    @Test
    fun aNoticeIsOwedUntilAcceptedAndAgainForANewDestination() {
        assertTrue(consent.needsNotice("ai", "deepseek"))
        consent.accept("ai", "deepseek")
        assertFalse(NetworkConsent(context).needsNotice("ai", "deepseek"))
        assertTrue(consent.needsNotice("ai", "openai"))
        assertTrue(consent.needsNotice("cloud", "deepseek"))
        consent.accept("ai", "openai")
        assertFalse(consent.needsNotice("ai", "openai"))
        assertTrue(consent.needsNotice("ai", "deepseek"))
    }

    @Test
    fun consentStaysOutOfTheSettingsFile() {
        consent.accept("cloud", "google")
        assertEquals(emptyMap<String, Any>(), context.preferences("msime_settings").values)
    }
}
