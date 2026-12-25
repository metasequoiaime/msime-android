package app.msime.android.data.statistics

import org.junit.Assert.assertEquals
import org.junit.Test

class ActiveTimeTest {
    private fun total(vararg seconds: Long): Long {
        var previous: Long? = null
        return seconds.sumOf { second ->
            activeMillis(previous, second * 1000).also { previous = second * 1000 }
        }
    }

    @Test
    fun theExamplesInTheSpecification() {
        assertEquals(9_000, total(0, 3, 9))
        assertEquals(10_000, total(0, 10))
        assertEquals(0, total(0, 11))
        assertEquals(7_000, total(0, 5, 60, 62))
    }
}
