package app.msime.android.data.diagnostics

import java.io.ByteArrayOutputStream
import java.io.File
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var enabled = true
    private var sensitive = false
    private val directory by lazy { File(folder.root, "diagnostics") }
    private val log by lazy { newLog(directory) }

    private fun newLog(at: File, limit: Long = DiagnosticLog.MAX_BYTES) = DiagnosticLog(
        at,
        { enabled },
        { sensitive },
        "app=0.1.0 sdk=34 model=Test",
        Executor { it.run() },
        { ZonedDateTime.of(2026, 3, 31, 9, 0, 0, 0, ZoneOffset.ofHours(8)) },
        limit
    )

    private fun exported(source: DiagnosticLog = log) = ByteArrayOutputStream()
        .also { source.export(it) }
        .toString("UTF-8")

    @Test
    fun switchedOffNothingIsCreated() {
        enabled = false
        log.record(DiagnosticEvent.SERVICE_STARTED)
        log.failure(DiagnosticEvent.DICTIONARY_FAILED, IllegalStateException("x"))
        log.network("feature=cloud")
        assertFalse(directory.exists())
        assertEquals("", exported())
    }

    @Test
    fun failuresKeepTypesAndStacksButNoMessages() {
        val secret = "nihao-marker"
        val cause = IllegalArgumentException(secret)
        log.failure(DiagnosticEvent.DICTIONARY_FAILED, IllegalStateException(secret, cause))
        val text = exported()
        assertFalse(text, secret in text)
        assertTrue(text, "java.lang.IllegalStateException" in text)
        assertTrue(text, "caused by java.lang.IllegalArgumentException" in text)
        assertTrue(text, "DiagnosticLogTest" in text)
    }

    @Test
    fun sensitiveFieldsDropEventsThatFollowInput() {
        sensitive = true
        log.record(DiagnosticEvent.INPUT_STARTED)
        log.failure(DiagnosticEvent.INPUT_STARTED, IllegalStateException())
        assertFalse(directory.exists())
        log.record(DiagnosticEvent.SERVICE_STARTED)
        assertTrue("service_started" in exported())
    }

    @Test
    fun oneMebibyteRollsIntoThePreviousFileAndOnlyTwoRemain() {
        val small = newLog(directory, 200)
        repeat(30) { small.record(DiagnosticEvent.SERVICE_STARTED, count = it.toLong()) }
        val files = directory.listFiles()!!.toList()
        assertEquals(2, files.size)
        assertTrue(files.all { it.length() <= 200 })
        val text = exported(small)
        assertTrue("count=29" in text)
        assertFalse("count=0\n" in text)
        val counts = Regex("count=(\\d+)").findAll(text).map { it.groupValues[1].toInt() }.toList()
        assertEquals(counts.sorted(), counts)
        assertTrue(files.all { "model=Test" in it.readText() })
    }

    @Test
    fun aFailedWriteIsSilent() {
        val blocked = folder.newFile("taken")
        val broken = newLog(blocked)
        broken.record(DiagnosticEvent.SERVICE_STARTED)
        broken.delete()
        assertEquals("", exported(broken))
    }

    @Test
    fun aFailureIsOnDiskWhenTheCallReturns() {
        val background = Executors.newSingleThreadExecutor()
        background.execute { Thread.sleep(200) }
        val slow = DiagnosticLog(directory, { true }, { false }, "model=Test", background, { ZonedDateTime.now() })
        slow.failure(DiagnosticEvent.DICTIONARY_FAILED, IllegalStateException())
        assertTrue("dictionary_failed" in exported(slow))
        background.shutdown()
    }
}
