/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import app.msime.android.R
import app.msime.android.data.dataExecutor
import app.msime.android.data.diagnostics.DiagnosticLog
import app.msime.android.data.diagnostics.diagnosticLog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.IOException

class DiagnosticLogActivity : AppCompatActivity() {
    private lateinit var log: DiagnosticLog

    private val exporter =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { target ->
            if (target != null) exportTo(target)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyToActivity(this)
        super.onCreate(savedInstanceState)
        val settings = SettingsStore(this)
        log = diagnosticLog(this) { false }
        val content = pageContent(getString(R.string.diagnostic_log_title))
        val card = Ui.card(this)
        val checked =
            settings.getBool(SettingKeys.GeneralDiagnosticLog.STORAGE, SettingKeys.GeneralDiagnosticLog.DEFAULT)
        inner(card).addView(
            Ui.switchRow(
                this,
                getString(R.string.diagnostic_log_title),
                getString(R.string.diagnostic_log_explanation),
                checked
            ) { settings.setBool(SettingKeys.GeneralDiagnosticLog.STORAGE, it) }
        )
        content.addView(card)
        val export = Ui.button(this, getString(R.string.diagnostic_log_export), false)
        export.setOnClickListener { exporter.launch("msime-diagnostic.log") }
        content.addView(export)
        val delete = Ui.button(this, getString(R.string.diagnostic_log_delete), true)
        delete.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.diagnostic_log_delete)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ -> log.delete() }
                .show()
        }
        content.addView(delete)
    }

    private fun exportTo(target: Uri) {
        dataExecutor.execute {
            val written = try {
                contentResolver.openOutputStream(target)?.use { log.export(it) } != null
            } catch (ignored: IOException) {
                false
            } catch (ignored: SecurityException) {
                false
            }
            val message = if (written) R.string.diagnostic_log_exported else R.string.diagnostic_log_export_failed
            runOnUiThread { Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show() }
        }
    }
}
