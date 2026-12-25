/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data

import java.util.concurrent.Executor
import java.util.concurrent.Executors

val dataExecutor: Executor by lazy {
    Executors.newSingleThreadExecutor { task -> Thread(task, "msime-data").apply { isDaemon = true } }
}
