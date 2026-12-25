/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.diagnostics

import android.content.Context
import android.os.Build
import app.msime.android.data.dataExecutor
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.ZonedDateTime
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

private const val NETWORK_LINE_LIMIT = 300
private const val FAILURE_WAIT_SECONDS = 1L

class DiagnosticLog(
    private val directory: File,
    private val enabled: () -> Boolean,
    private val sensitive: () -> Boolean,
    private val environment: String,
    private val background: Executor,
    private val clock: () -> ZonedDateTime,
    private val maxBytes: Long = MAX_BYTES
) {
    private val current = File(directory, "diagnostic.log")
    private val previous = File(directory, "diagnostic.1.log")
    private var introduced = false

    fun record(
        event: DiagnosticEvent,
        durationMillis: Long? = null,
        count: Long? = null,
        errorCode: Int? = null,
        scheme: Int? = null
    ) {
        if (!accepts(event)) return
        val fields = listOf("duration_ms" to durationMillis, "count" to count, "error" to errorCode, "scheme" to scheme)
            .mapNotNull { (name, value) -> value?.let { " $name=$it" } }
        append(event.title() + fields.joinToString(""))
    }

    fun failure(event: DiagnosticEvent, error: Throwable) {
        if (!accepts(event)) return
        append(event.title() + "\n" + trace(error))
        awaitWrites()
    }

    fun network(line: String) {
        if (!enabled()) return
        val flattened = line.replace('\r', ' ').replace('\n', ' ').take(NETWORK_LINE_LIMIT)
        append("${DiagnosticModule.NET.name.lowercase()} request $flattened")
    }

    fun export(target: OutputStream) {
        for (file in listOf(previous, current)) {
            if (file.isFile) file.inputStream().use { it.copyTo(target) }
        }
    }

    fun delete() = background.execute {
        previous.delete()
        current.delete()
    }

    private fun awaitWrites() {
        val written = CountDownLatch(1)
        background.execute { written.countDown() }
        written.await(FAILURE_WAIT_SECONDS, TimeUnit.SECONDS)
    }

    private fun accepts(event: DiagnosticEvent): Boolean = enabled() && !(event.followsInput && sensitive())

    private fun DiagnosticEvent.title() = "${module.name.lowercase()} ${name.lowercase()}"

    private fun trace(error: Throwable): String {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        return generateSequence(error) { it.cause }
            .takeWhile { seen.add(it) }
            .mapIndexed { depth, cause ->
                val type = (if (depth == 0) "" else "caused by ") + cause.javaClass.name
                (listOf(type) + cause.stackTrace.map { "  at $it" }).joinToString("\n")
            }
            .joinToString("\n")
    }

    private fun append(body: String) {
        val stamp = clock().toOffsetDateTime().toString()
        background.execute {
            try {
                write(stamp, "$stamp $body\n".toByteArray())
            } catch (ignored: IOException) {
            }
        }
    }

    private fun write(stamp: String, line: ByteArray) {
        directory.mkdirs()
        val header = "$stamp $environment\n".toByteArray()
        if (current.length() + line.size > maxBytes) {
            previous.delete()
            current.renameTo(previous)
        }
        if (!introduced || !current.exists()) {
            current.appendBytes(header)
            introduced = true
        }
        current.appendBytes(line)
    }

    companion object {
        const val MAX_BYTES = 1L shl 20
    }
}

@Suppress("DEPRECATION")
fun diagnosticLog(context: Context, sensitive: () -> Boolean): DiagnosticLog {
    val application = context.applicationContext
    val settings = SettingsStore(application)
    val version = application.packageManager.getPackageInfo(application.packageName, 0).versionName
    return DiagnosticLog(
        File(application.noBackupFilesDir, "diagnostics"),
        {
            settings.getBool(SettingKeys.GeneralDiagnosticLog.STORAGE, SettingKeys.GeneralDiagnosticLog.DEFAULT)
        },
        sensitive,
        "app=$version sdk=${Build.VERSION.SDK_INT} android=${Build.VERSION.RELEASE} model=${Build.MODEL}",
        dataExecutor,
        { ZonedDateTime.now() }
    )
}
