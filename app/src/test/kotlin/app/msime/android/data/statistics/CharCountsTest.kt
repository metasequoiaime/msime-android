package app.msime.android.data.statistics

import org.junit.Assert.assertEquals
import org.junit.Test

class CharCountsTest {
    private fun counts(text: String) = CharCounts.of(text).let {
        listOf(it.chinese, it.latin, it.digit, it.punctuation, it.other)
    }

    @Test
    fun theExamplesInTheSpecification() {
        assertEquals(listOf(2, 0, 0, 1, 0), counts("你好，"))
        assertEquals(listOf(2, 1, 1, 0, 0), counts("T恤 2件"))
        assertEquals(listOf(0, 0, 0, 2, 0), counts("（）"))
        assertEquals(listOf(0, 0, 0, 0, 3), counts("😀かな"))
    }
}
