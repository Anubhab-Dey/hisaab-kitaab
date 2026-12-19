package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** A bucket with what the add sheet's pickers show: type, direction, parent, icon, colour. */
data class BucketRow(
    val id: Long,
    val kind: BucketKind,
    val name: String,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "account_type") val accountType: AccountType?,
    val direction: CategoryDirection?,
    @ColumnInfo(name = "parent_id") val parentId: Long?,
    val icon: String?,
    val colour: String?,
)

/** One line of a recent transaction, with its bucket's name, for lists and pickers. */
data class RecentLineRow(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    val kind: TxnKind,
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    val title: String?,
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val amount: Long,
    @ColumnInfo(name = "bucket_name") val bucketName: String,
    @ColumnInfo(name = "bucket_kind") val bucketKind: BucketKind,
    val direction: CategoryDirection?,
)

/**
 * Reads for the add and edit sheet and the plain recent list. Read-only: every write still goes
 * through the ledger. All reads go through the live views, so the bin and private accounts never
 * show up in a picker or a suggestion.
 */
@Dao
interface EntryDao {
    /** Every bucket a picker might show or a saved transaction might name, archived ones included. */
    @Query(
        """
        SELECT b.id, b.kind, b.name, b.archived_at, b.sort_order, a.type AS account_type,
               c.direction, c.parent_id, c.icon, c.colour
        FROM live_bucket AS b
        LEFT JOIN account AS a ON a.bucket_id = b.id
        LEFT JOIN category AS c ON c.bucket_id = b.id
        WHERE b.kind <> 'system'
        """,
    )
    suspend fun bucketRows(): List<BucketRow>

    @Query("SELECT * FROM tag")
    suspend fun allTags(): List<Tag>

    /**
     * The account used most recently (by when it was entered) on the money side of a [kind]
     * transaction: [outgoing] for money leaving it. Archived accounts are skipped.
     */
    @Query(
        """
        SELECT l.bucket_id FROM live_line AS l
        JOIN live_txn AS t ON t.id = l.txn_id
        JOIN bucket AS b ON b.id = l.bucket_id
        WHERE t.kind = :kind AND b.kind = 'account' AND b.archived_at IS NULL AND (l.amount < 0) = :outgoing
        ORDER BY t.created_at DESC, t.id DESC, l.position
        LIMIT 1
        """,
    )
    suspend fun lastAccount(kind: TxnKind, outgoing: Boolean): Long?

    /** Categories of one direction, most recently used first. */
    @Query(
        """
        SELECT l.bucket_id FROM live_line AS l
        JOIN live_txn AS t ON t.id = l.txn_id
        JOIN category AS c ON c.bucket_id = l.bucket_id
        JOIN bucket AS b ON b.id = l.bucket_id
        WHERE c.direction = :direction AND b.archived_at IS NULL
        GROUP BY l.bucket_id
        ORDER BY MAX(t.created_at) DESC, MAX(t.id) DESC
        LIMIT :limit
        """,
    )
    suspend fun recentCategories(direction: CategoryDirection, limit: Int): List<Long>

    /** The lines of the newest [limit] transactions (by date, then entry), kept up to date. */
    @Query(
        """
        SELECT t.id AS txn_id, t.kind, t.on_date, t.title, l.bucket_id, l.amount,
               b.name AS bucket_name, b.kind AS bucket_kind, c.direction
        FROM live_txn AS t
        JOIN line AS l ON l.txn_id = t.id
        JOIN bucket AS b ON b.id = l.bucket_id
        LEFT JOIN category AS c ON c.bucket_id = b.id
        WHERE t.id IN (SELECT id FROM live_txn ORDER BY on_date DESC, id DESC LIMIT :limit)
        ORDER BY t.on_date DESC, t.id DESC, l.position, l.id
        """,
    )
    fun recentLines(limit: Int): Flow<List<RecentLineRow>>

    /** Same as [recentLines] for one kind, read once (for "refund of" and "copy" pickers). */
    @Query(
        """
        SELECT t.id AS txn_id, t.kind, t.on_date, t.title, l.bucket_id, l.amount,
               b.name AS bucket_name, b.kind AS bucket_kind, c.direction
        FROM live_txn AS t
        JOIN line AS l ON l.txn_id = t.id
        JOIN bucket AS b ON b.id = l.bucket_id
        LEFT JOIN category AS c ON c.bucket_id = b.id
        WHERE t.id IN (SELECT id FROM live_txn WHERE kind IN (:kinds) ORDER BY on_date DESC, id DESC LIMIT :limit)
        ORDER BY t.on_date DESC, t.id DESC, l.position, l.id
        """,
    )
    suspend fun recentLinesOfKinds(kinds: List<String>, limit: Int): List<RecentLineRow>
}
