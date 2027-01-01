/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.engine

import app.msime.android.core.MsimeEngine
import java.io.File

private object NextWordsNative {
    @JvmStatic external fun nativeOpen(dictionary: String): Long

    @JvmStatic external fun nativeFree(words: Long)

    @JvmStatic external fun nativePrepare(session: Long, before: String): Long

    @JvmStatic external fun nativeRun(words: Long, job: Long)

    @JvmStatic external fun nativeFinish(session: Long, job: Long): Array<String>

    @JvmStatic external fun nativeJobFree(job: Long)
}

class NextWordsJob internal constructor(handle: Long) : AutoCloseable {
    internal var handle = handle
        private set

    override fun close() {
        NextWordsNative.nativeJobFree(handle)
        handle = 0
    }
}

class NextWordsFinder private constructor(handle: Long) : AutoCloseable {
    private val owned = NativeHandle(handle)

    fun run(job: NextWordsJob) = owned.use { NextWordsNative.nativeRun(it, job.handle) }

    override fun close() = owned.release(NextWordsNative::nativeFree)

    companion object {
        fun over(dictionary: File): NextWordsFinder {
            System.loadLibrary("msime")
            return NextWordsFinder(NextWordsNative.nativeOpen(dictionary.absolutePath))
        }
    }
}

fun MsimeEngine.prepareNextWords(before: String): NextWordsJob? = withHandle { session ->
    val job = NextWordsNative.nativePrepare(session, before)
    if (job != 0L) NextWordsJob(job) else null
}

fun MsimeEngine.finishNextWords(job: NextWordsJob): List<String> =
    withHandle { NextWordsNative.nativeFinish(it, job.handle) }.toList()
