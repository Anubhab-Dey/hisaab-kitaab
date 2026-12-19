package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query
import java.time.LocalDate

/** An account with its details, for the Accounts screens. */
data class AccountRow(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val type: AccountType,
    @ColumnInfo(name = "in_net_worth") val inNetWorth: Boolean,
    val last4: String?,
    val note: String?,
    @ColumnInfo(name = "is_private") val isPrivate: Boolean,
)

/** A person with their note, for the People tab. */
data class PersonRow(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "sort_order") val sortOrder: Int,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    val note: String?,
)

/** The opening balance line of a bucket: its day and amount. */
data class OpeningRow(
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    val amount: Long,
)

/** A line of a category, for choosing some of them to move elsewhere. */
data class CategoryLineRow(
    @ColumnInfo(name = "line_id") val lineId: Long,
    @ColumnInfo(name = "txn_id") val txnId: Long,
    val amount: Long,
)

/**
 * Reads for the Accounts, Categories and tags, and People screens (thread 7). Read-only: every
 * write goes through the ledger or the organiser. Reads go through the live views, so the bin
 * stays out, and private accounts too unless they are shown, as in every other list.
 */
@Dao
interface ManageDao {
    @Query(
        """
        SELECT b.id, b.name, b.sort_order, b.archived_at, b.created_at,
               a.type, a.in_net_worth, a.last4, a.note, a.is_private
        FROM live_bucket AS b JOIN account AS a ON a.bucket_id = b.id
        """,
    )
    suspend fun accounts(): List<AccountRow>

    @Query(
        """
        SELECT b.id, b.name, b.sort_order, b.archived_at, p.note
        FROM live_bucket AS b JOIN person AS p ON p.bucket_id = b.id
        """,
    )
    suspend fun people(): List<PersonRow>

    /** How many live transactions touch each bucket. */
    @Query("SELECT bucket_id, COUNT(DISTINCT txn_id) AS total FROM live_line GROUP BY bucket_id")
    suspend fun txnCounts(): List<BucketTotal>

    /** How many live transactions have each person marked "with" (with or without money). */
    @Query(
        """
        SELECT person_id AS bucket_id, COUNT(*) AS total FROM txn_person
        WHERE txn_id IN (SELECT id FROM live_txn) GROUP BY person_id
        """,
    )
    suspend fun withCounts(): List<BucketTotal>

    /** How many live transactions carry each tag, on the transaction or on one of its lines. */
    @Query(
        """
        SELECT tag_id AS bucket_id, COUNT(DISTINCT txn_id) AS total FROM (
            SELECT tag_id, txn_id FROM txn_tag
            UNION ALL
            SELECT lt.tag_id, l.txn_id FROM line_tag AS lt JOIN line AS l ON l.id = lt.line_id
        ) WHERE txn_id IN (SELECT id FROM live_txn) GROUP BY tag_id
        """,
    )
    suspend fun tagCounts(): List<BucketTotal>

    @Query(
        """
        SELECT t.on_date, l.amount FROM line AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE t.kind = 'opening' AND t.deleted_at IS NULL AND l.bucket_id = :bucketId
        ORDER BY t.id LIMIT 1
        """,
    )
    suspend fun opening(bucketId: Long): OpeningRow?

    /** A category's own live lines (not its sub-categories'), newest first. */
    @Query(
        """
        SELECT l.id AS line_id, l.txn_id, l.amount FROM live_line AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE l.bucket_id = :categoryId
        ORDER BY t.on_date DESC, t.id DESC, l.position
        """,
    )
    suspend fun categoryLines(categoryId: Long): List<CategoryLineRow>

    /** Live transactions carrying a tag (on the transaction or a line), newest first. */
    @Query(
        """
        SELECT t.id FROM live_txn AS t
        WHERE t.id IN (SELECT txn_id FROM txn_tag WHERE tag_id = :tagId)
           OR t.id IN (SELECT l.txn_id FROM line_tag AS lt JOIN line AS l ON l.id = lt.line_id WHERE lt.tag_id = :tagId)
        ORDER BY t.on_date DESC, t.id DESC
        """,
    )
    suspend fun tagTxns(tagId: Long): List<Long>
}
