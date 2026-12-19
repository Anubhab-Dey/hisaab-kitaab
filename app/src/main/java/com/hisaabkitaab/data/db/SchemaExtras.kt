package com.hisaabkitaab.data.db

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * The parts of the schema Room's annotations cannot express. Applied every time the database
 * opens, and written so applying them twice changes nothing.
 *
 * - Room has no CHECK constraints, so "a line is never zero" is a pair of triggers. They guard
 *   even a raw SQL write that bypasses the ledger writer.
 * - The bookkeeping buckets (Opening balances, Adjustments, Value changes) are seeded once.
 *
 * See docs/decisions/0002-triggers-instead-of-check.md.
 */
object SchemaExtras {
    const val ZERO_LINE_MESSAGE = "A line amount can never be zero"

    private val triggers = listOf(
        """
        CREATE TRIGGER IF NOT EXISTS line_amount_not_zero_insert
        BEFORE INSERT ON line WHEN NEW.amount = 0
        BEGIN SELECT RAISE(ABORT, '$ZERO_LINE_MESSAGE'); END
        """,
        """
        CREATE TRIGGER IF NOT EXISTS line_amount_not_zero_update
        BEFORE UPDATE OF amount ON line WHEN NEW.amount = 0
        BEGIN SELECT RAISE(ABORT, '$ZERO_LINE_MESSAGE'); END
        """,
    )

    fun apply(connection: SQLiteConnection, nowMillis: Long) {
        connection.execSQL("BEGIN IMMEDIATE TRANSACTION")
        try {
            triggers.forEach { connection.execSQL(it.trimIndent()) }
            seedSystemBuckets(connection, nowMillis)
            connection.execSQL("COMMIT TRANSACTION")
        } catch (e: Throwable) {
            connection.execSQL("ROLLBACK TRANSACTION")
            throw e
        }
    }

    private fun seedSystemBuckets(connection: SQLiteConnection, nowMillis: Long) {
        for (role in SystemRole.entries) {
            val exists = connection.prepare("SELECT 1 FROM system WHERE role = ?").use {
                it.bindText(1, role.code)
                it.step()
            }
            if (exists) continue
            connection.prepare(
                "INSERT INTO bucket (kind, name, sort_order, archived_at, created_at) " +
                    "VALUES (?, ?, 0, NULL, ?)",
            ).use {
                it.bindText(1, BucketKind.SYSTEM.code)
                it.bindText(2, role.defaultName)
                it.bindLong(3, nowMillis)
                it.step()
            }
            connection.prepare(
                "INSERT INTO system (bucket_id, role) VALUES (last_insert_rowid(), ?)",
            ).use {
                it.bindText(1, role.code)
                it.step()
            }
        }
    }
}
