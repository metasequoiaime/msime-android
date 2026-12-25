package app.msime.android.services

import app.msime.android.net.FailureKind
import app.msime.android.net.FailureReason
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectionTextTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private fun text(status: Int?, code: String, reason: FailureReason) =
        ConnectionOutcome.Failed(FailureKind.REJECTED, status, code, reason).describe(context)

    @Test
    @Config(qualifiers = "zh-rCN")
    fun theTextNamesTheReasonTheStatusAndTheCode() {
        assertEquals(
            "密钥不对，或没有权限 · HTTP 401 · invalid_api_key",
            text(401, "invalid_api_key", FailureReason.KEY)
        )
        assertEquals("超时", text(null, "", FailureReason.TIMEOUT))
        assertEquals("回应看不懂", text(200, "", FailureReason.RESPONSE))
    }
}
