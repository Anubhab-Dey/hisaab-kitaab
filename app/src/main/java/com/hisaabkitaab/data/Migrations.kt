package com.hisaabkitaab.data

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Hand-written schema upgrades, one per version step. Each is tested on a phone (MigrationTest)
 * from the exported schema of the version before, and every sample backup is restored through
 * them. Room never wipes data instead; a failed upgrade stops with the data untouched.
 *
 * The SQL of a view must match what Room expects to the character (it compares the text), so the
 * view text here is copied from the exported schema (app/schemas/.../N.json) of the target version.
 */
object Migrations {
    /**
     * 1 -> 2 (thread 9, decision 0012): the `private_shown` switch, and the two views that hide
     * private accounts now show them while it has a row. No row is added, so they stay hidden.
     */
    val FROM_1_TO_2 = object : Migration(1, 2) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("CREATE TABLE IF NOT EXISTS `private_shown` (`id` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            connection.execSQL("DROP VIEW IF EXISTS `live_line`")
            connection.execSQL("DROP VIEW IF EXISTS `live_txn`")
            connection.execSQL("DROP VIEW IF EXISTS `live_bucket`")
            connection.execSQL(
                "CREATE VIEW `live_txn` AS SELECT t.* FROM txn AS t\n" +
                    "        WHERE t.deleted_at IS NULL\n" +
                    "          AND (\n" +
                    "            EXISTS (SELECT 1 FROM private_shown)\n" +
                    "            OR NOT EXISTS (\n" +
                    "              SELECT 1 FROM line AS l JOIN account AS a ON a.bucket_id = l.bucket_id\n" +
                    "              WHERE l.txn_id = t.id AND a.is_private = 1\n" +
                    "            )\n" +
                    "          )",
            )
            connection.execSQL(
                "CREATE VIEW `live_bucket` AS SELECT b.* FROM bucket AS b\n" +
                    "        WHERE EXISTS (SELECT 1 FROM private_shown)\n" +
                    "           OR NOT EXISTS (SELECT 1 FROM account AS a WHERE a.bucket_id = b.id AND a.is_private = 1)",
            )
            connection.execSQL(
                "CREATE VIEW `live_line` AS SELECT l.* FROM line AS l WHERE l.txn_id IN (SELECT id FROM live_txn)",
            )
        }
    }

    val ALL: Array<Migration> = arrayOf(FROM_1_TO_2)
}
