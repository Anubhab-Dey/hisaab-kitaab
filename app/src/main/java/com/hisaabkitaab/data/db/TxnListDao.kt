package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query
import java.time.LocalDate

/** One line of a listed transaction, with what the row needs to draw it: names, icons, colours. */
data class ListLineRow(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    val kind: TxnKind,
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    val title: String?,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    @ColumnInfo(name = "line_id") val lineId: Long,
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val amount: Long,
    val note: String?,
    @ColumnInfo(name = "bucket_name") val bucketName: String,
    @ColumnInfo(name = "bucket_kind") val bucketKind: BucketKind,
    val direction: CategoryDirection?,
    val icon: String?,
    val colour: String?,
    @ColumnInfo(name = "account_type") val accountType: AccountType?,
)

/** A name tied to a transaction: a "with" person or a tag. */
data class TxnNameRow(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    val id: Long,
    val name: String,
)

/** A tag on one line. */
data class LineTagRow(
    @ColumnInfo(name = "line_id") val lineId: Long,
    val id: Long,
    val name: String,
)

/**
 * Reads for the Transactions list, search, the detail screen and the bin. Read-only: every write
 * goes through the ledger. Which transactions to show is decided by the ledger's search (which
 * reads the live views); these queries only fill in the rows for ids it already chose, so they
 * read the tables directly and work for binned transactions too.
 */
@Dao
interface TxnListDao {
    @Query(
        """
        SELECT t.id AS txn_id, t.kind, t.on_date, t.title, t.deleted_at, l.id AS line_id, l.bucket_id, l.amount,
               l.note, b.name AS bucket_name, b.kind AS bucket_kind, c.direction, c.icon, c.colour,
               a.type AS account_type
        FROM txn AS t
        JOIN line AS l ON l.txn_id = t.id
        JOIN bucket AS b ON b.id = l.bucket_id
        LEFT JOIN category AS c ON c.bucket_id = b.id
        LEFT JOIN account AS a ON a.bucket_id = b.id
        WHERE t.id IN (:ids)
        ORDER BY t.id, l.position, l.id
        """,
    )
    suspend fun linesOf(ids: List<Long>): List<ListLineRow>

    @Query(
        """
        SELECT tp.txn_id, b.id, b.name FROM txn_person AS tp JOIN bucket AS b ON b.id = tp.person_id
        WHERE tp.txn_id IN (:ids) ORDER BY b.name COLLATE NOCASE, b.id
        """,
    )
    suspend fun withPeopleOf(ids: List<Long>): List<TxnNameRow>

    @Query(
        """
        SELECT tt.txn_id, g.id, g.name FROM txn_tag AS tt JOIN tag AS g ON g.id = tt.tag_id
        WHERE tt.txn_id IN (:ids) ORDER BY g.name COLLATE NOCASE, g.id
        """,
    )
    suspend fun tagsOf(ids: List<Long>): List<TxnNameRow>

    @Query(
        """
        SELECT lt.line_id, g.id, g.name FROM line_tag AS lt JOIN tag AS g ON g.id = lt.tag_id
        JOIN line AS l ON l.id = lt.line_id
        WHERE l.txn_id = :txnId ORDER BY g.name COLLATE NOCASE, g.id
        """,
    )
    suspend fun lineTagsOf(txnId: Long): List<LineTagRow>

    @Query("SELECT * FROM txn WHERE id = :id")
    suspend fun txn(id: Long): Txn?

    /** Names of buckets and tags, archived ones included, for describing old revisions. */
    @Query("SELECT id, name FROM bucket")
    suspend fun bucketNames(): List<IdName>

    @Query("SELECT id, name FROM tag")
    suspend fun tagNames(): List<IdName>

    /** Whether a transaction touches a private account while private accounts are hidden. */
    @Query(
        """
        SELECT NOT EXISTS (SELECT 1 FROM private_shown)
           AND EXISTS (SELECT 1 FROM line AS l JOIN account AS a ON a.bucket_id = l.bucket_id
                       WHERE l.txn_id = :txnId AND a.is_private = 1)
        """,
    )
    suspend fun hiddenAsPrivate(txnId: Long): Boolean
}

data class IdName(val id: Long, val name: String)
