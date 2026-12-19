package com.hisaabkitaab.backup

import androidx.sqlite.SQLiteConnection

/**
 * Reads the figures a manifest records, straight from a database file opened on its own
 * connection (a backup copy, or a restored database before it goes live).
 */
internal object BackupStats {
    const val COUNT_TRANSACTIONS = "SELECT COUNT(*) FROM txn WHERE deleted_at IS NULL"
    const val COUNT_ACCOUNTS = "SELECT COUNT(*) FROM account"
    const val COUNT_PEOPLE = "SELECT COUNT(*) FROM person"
    const val COUNT_RECEIPTS = "SELECT COUNT(*) FROM attachment"

    fun counts(c: SQLiteConnection) = BackupCounts(
        transactions = long(c, COUNT_TRANSACTIONS),
        accounts = long(c, COUNT_ACCOUNTS),
        people = long(c, COUNT_PEOPLE),
        receipts = long(c, COUNT_RECEIPTS),
    )

    /** Each account's balance: lines of transactions not in the bin, private accounts included. */
    fun accountBalances(c: SQLiteConnection): Map<Long, Long> = c.prepare(
        """
        SELECT a.bucket_id,
               COALESCE((SELECT SUM(l.amount) FROM live_line_all AS l WHERE l.bucket_id = a.bucket_id), 0)
        FROM account AS a ORDER BY a.bucket_id
        """.trimIndent(),
    ).use { st ->
        buildMap { while (st.step()) put(st.getLong(0), st.getLong(1)) }
    }

    /** Every receipt's hash and size. */
    fun receipts(c: SQLiteConnection): List<Pair<String, Long>> =
        c.prepare("SELECT sha256, size FROM attachment ORDER BY id").use { st ->
            buildList { while (st.step()) add(st.getText(0) to st.getLong(1)) }
        }

    fun userVersion(c: SQLiteConnection): Int = long(c, "PRAGMA user_version").toInt()

    private fun long(c: SQLiteConnection, sql: String): Long = c.prepare(sql).use { st ->
        st.step()
        st.getLong(0)
    }
}
