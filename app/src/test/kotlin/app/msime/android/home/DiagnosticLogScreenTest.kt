package app.msime.android.home

import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.data.dataExecutor
import app.msime.android.data.diagnostics.DiagnosticEvent
import app.msime.android.data.diagnostics.diagnosticLog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticLogScreenTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val settings by lazy { SettingsStore(context) }
    private val files get() = File(context.noBackupFilesDir, "diagnostics").listFiles().orEmpty().toList()

    private fun settle() {
        val done = CountDownLatch(1)
        dataExecutor.execute { done.countDown() }
        check(done.await(10, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun open() = Robolectric.buildActivity(DiagnosticLogActivity::class.java).setup().get()

    private fun views(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun DiagnosticLogActivity.views() = views(findViewById(android.R.id.content))

    private fun DiagnosticLogActivity.click(label: String) =
        views().filterIsInstance<TextView>().first { it.text.toString() == label }.performClick()

    @Test
    fun theSwitchWritesTheSettingAndStartsTheLog() {
        val screen = open()
        screen.views().filterIsInstance<CompoundButton>().first().toggle()
        settle()
        assertTrue(settings.getBool(SettingKeys.GeneralDiagnosticLog.STORAGE, false))
        diagnosticLog(context) { false }.record(DiagnosticEvent.SERVICE_STARTED)
        settle()
        assertEquals(1, files.size)
        assertTrue("service_started" in files.single().readText())
    }

    @Test
    fun deletingAsksFirst() {
        settings.setBool(SettingKeys.GeneralDiagnosticLog.STORAGE, true)
        diagnosticLog(context) { false }.record(DiagnosticEvent.SERVICE_STARTED)
        settle()
        val screen = open()
        screen.click("删除日志")
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals(emptyList<File>(), files)
    }

    @Test
    fun exportingAsksTheSystemForAFile() {
        val screen = open()
        screen.click("导出日志")
        shadowOf(Looper.getMainLooper()).idle()
        val asked = shadowOf(screen).nextStartedActivityForResult.intent
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.action)
    }
}
