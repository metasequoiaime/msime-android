/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

private const val DATABASE = "statistics.db"

class StatisticsStore(context: Context) {
    private val context = context.applicationContext

    fun add(increment: Increment, retention: Retention): Boolean {
        val written = transaction { write(it, increment) }
        if (written) transaction { purgeOncePerDay(it, increment.date, retention) }
        return written
    }

    fun carryOver(chars: Long, keyPresses: Long): Boolean = transaction { insertCarriedOver(it, chars, keyPresses) }

    fun replace(snapshot: Snapshot): Boolean = transaction { database ->
        for (table in listOf("day", "hour", "carried_over")) database.delete(table, null, null)
        for (day in snapshot.days) {
            database.execSQL(
                "INSERT INTO day (date, chinese, latin, digit, punctuation, other, active_ms, key_presses, " +
                    "first_choices, selections) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf<Any>(
                    day.date.toString(),
                    day.chars.chinese,
                    day.chars.latin,
                    day.chars.digit,
                    day.chars.punctuation,
                    day.chars.other,
                    day.activeMillis,
                    day.keyPresses,
                    day.firstChoices,
                    day.selections
                )
            )
        }
        for (hour in snapshot.hours) {
            database.execSQL(
                "INSERT INTO hour (date, hour, chars, active_ms) VALUES (?, ?, ?, ?)",
                arrayOf<Any>(hour.date.toString(), hour.hour, hour.chars, hour.activeMillis)
            )
        }
        snapshot.carriedOver?.let { insertCarriedOver(database, it.chars, it.keyPresses) }
    }

    fun clear(): Boolean {
        if (!exists()) return true
        return transaction { database ->
            for (table in listOf("day", "hour", "carried_over")) database.delete(table, null, null)
        }
    }

    fun read(): Snapshot {
        if (!exists()) return Snapshot()
        return open { Snapshot(days(it), hours(it), carriedOver(it)) } ?: Snapshot()
    }

    private fun exists(): Boolean = context.getDatabasePath(DATABASE).exists()

    private fun <T> open(use: (SQLiteDatabase) -> T): T? = try {
        Schema(context).use { use(it.writableDatabase) }
    } catch (ignored: SQLiteException) {
        null
    }

    private fun transaction(change: (SQLiteDatabase) -> Unit): Boolean = open { database ->
        database.beginTransaction()
        try {
            change(database)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        true
    } ?: false

    private fun write(database: SQLiteDatabase, increment: Increment) {
        val date = increment.date.toString()
        val chars = increment.chars
        database.execSQL("INSERT OR IGNORE INTO day (date) VALUES (?)", arrayOf<Any>(date))
        database.execSQL(
            "UPDATE day SET chinese = chinese + ?, latin = latin + ?, digit = digit + ?, " +
                "punctuation = punctuation + ?, other = other + ?, active_ms = active_ms + ?, " +
                "key_presses = key_presses + ?, first_choices = first_choices + ?, " +
                "selections = selections + ? WHERE date = ?",
            arrayOf<Any>(
                chars.chinese,
                chars.latin,
                chars.digit,
                chars.punctuation,
                chars.other,
                increment.activeMillis,
                increment.keys,
                increment.firstChoices,
                increment.selections,
                date
            )
        )
        if (chars.total == 0 && increment.activeMillis == 0L) return
        database.execSQL(
            "INSERT OR IGNORE INTO hour (date, hour) VALUES (?, ?)",
            arrayOf<Any>(date, increment.hour)
        )
        database.execSQL(
            "UPDATE hour SET chars = chars + ?, active_ms = active_ms + ? WHERE date = ? AND hour = ?",
            arrayOf<Any>(chars.total, increment.activeMillis, date, increment.hour)
        )
    }

    private fun insertCarriedOver(database: SQLiteDatabase, chars: Long, keyPresses: Long) {
        database.execSQL(
            "INSERT OR REPLACE INTO carried_over (id, chars, key_presses) VALUES (1, ?, ?)",
            arrayOf<Any>(chars, keyPresses)
        )
    }

    private fun purgeOncePerDay(database: SQLiteDatabase, today: LocalDate, retention: Retention) {
        val last = rows(database, "SELECT date FROM cleanup") { it.getString(0) }.firstOrNull()
        if (last == today.toString()) return
        retention.firstKept(today)?.let {
            database.delete("hour", "date < ?", arrayOf(it.toString()))
            database.delete("day", "date < ?", arrayOf(it.toString()))
        }
        database.execSQL("INSERT OR REPLACE INTO cleanup (id, date) VALUES (1, ?)", arrayOf<Any>(today.toString()))
    }

    private fun days(database: SQLiteDatabase) = rows(
        database,
        "SELECT date, chinese, latin, digit, punctuation, other, active_ms, key_presses, first_choices, " +
            "selections FROM day ORDER BY date"
    ) {
        DayStats(
            LocalDate.parse(it.getString(0)),
            CharCounts(it.getInt(1), it.getInt(2), it.getInt(3), it.getInt(4), it.getInt(5)),
            it.getLong(6),
            it.getLong(7),
            it.getLong(8),
            it.getLong(9)
        )
    }

    private fun hours(database: SQLiteDatabase) =
        rows(database, "SELECT date, hour, chars, active_ms FROM hour ORDER BY date, hour") {
            HourStats(LocalDate.parse(it.getString(0)), it.getInt(1), it.getLong(2), it.getLong(3))
        }

    private fun carriedOver(database: SQLiteDatabase) = rows(database, "SELECT chars, key_presses FROM carried_over") {
        CarriedOver(it.getLong(0), it.getLong(1))
    }.firstOrNull()

    private fun <T> rows(database: SQLiteDatabase, query: String, row: (Cursor) -> T): List<T> =
        database.rawQuery(query, null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(row(cursor)) }
        }

    private class Schema(context: Context) : SQLiteOpenHelper(context, DATABASE, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            val counters = listOf(
                "chinese", "latin", "digit", "punctuation", "other",
                "active_ms", "key_presses", "first_choices", "selections"
            ).joinToString { "$it INTEGER NOT NULL DEFAULT 0" }
            db.execSQL("CREATE TABLE day (date TEXT PRIMARY KEY, $counters)")
            db.execSQL(
                "CREATE TABLE hour (date TEXT, hour INTEGER, chars INTEGER NOT NULL DEFAULT 0, " +
                    "active_ms INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (date, hour))"
            )
            db.execSQL("CREATE TABLE carried_over (id INTEGER PRIMARY KEY, chars INTEGER, key_presses INTEGER)")
            db.execSQL("CREATE TABLE cleanup (id INTEGER PRIMARY KEY, date TEXT)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
