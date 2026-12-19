package com.hisaabkitaab.data.db

import androidx.room3.DatabaseView
import androidx.room3.Embedded

/*
 * Reads of live data go through these views, so no screen can forget the bin or private accounts.
 *
 * - live_txn / live_line / live_bucket: the default. Leave out the bin AND everything that
 *   touches a private account. A transaction with any line in a private account is hidden whole,
 *   so its category line cannot leak the amount.
 * - live_txn_all / live_line_all: leave out the bin only. Used only while the app is unlocked
 *   (thread 9), and by balances that must include private accounts. Buckets are never binned,
 *   so the unlocked list of buckets is the bucket table itself.
 *
 * The safe choice has the short name on purpose.
 */

@DatabaseView(
    viewName = "live_txn_all",
    value = "SELECT * FROM txn WHERE deleted_at IS NULL",
)
data class LiveTxnAll(@Embedded val txn: Txn)

@DatabaseView(
    viewName = "live_txn",
    value = """
        SELECT t.* FROM txn AS t
        WHERE t.deleted_at IS NULL
          AND NOT EXISTS (
            SELECT 1 FROM line AS l JOIN account AS a ON a.bucket_id = l.bucket_id
            WHERE l.txn_id = t.id AND a.is_private = 1
          )
    """,
)
data class LiveTxn(@Embedded val txn: Txn)

@DatabaseView(
    viewName = "live_line_all",
    value = """
        SELECT l.* FROM line AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE t.deleted_at IS NULL
    """,
)
data class LiveLineAll(@Embedded val line: Line)

@DatabaseView(
    viewName = "live_line",
    value = "SELECT l.* FROM line AS l WHERE l.txn_id IN (SELECT id FROM live_txn)",
)
data class LiveLine(@Embedded val line: Line)

@DatabaseView(
    viewName = "live_bucket",
    value = """
        SELECT b.* FROM bucket AS b
        WHERE NOT EXISTS (SELECT 1 FROM account AS a WHERE a.bucket_id = b.id AND a.is_private = 1)
    """,
)
data class LiveBucket(@Embedded val bucket: Bucket)
