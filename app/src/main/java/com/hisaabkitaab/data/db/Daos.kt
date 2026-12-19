package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update

/** A bucket with the facts from its detail table that the ledger rules need. */
data class BucketFacts(
    val id: Long,
    val kind: BucketKind,
    @ColumnInfo(name = "archived_at") val archivedAt: Long?,
    @ColumnInfo(name = "account_type") val accountType: AccountType?,
    @ColumnInfo(name = "is_private") val isPrivate: Boolean?,
    val direction: CategoryDirection?,
    @ColumnInfo(name = "system_role") val systemRole: SystemRole?,
)

/**
 * Low-level reads and writes. Only the ledger package calls the write functions: screens go
 * through [com.hisaabkitaab.ledger.Ledger], which validates before it writes.
 */
@Dao
interface LedgerDao {
    // --- Buckets --------------------------------------------------------------------------

    @Insert suspend fun insertBucket(bucket: Bucket): Long
    @Insert suspend fun insertAccount(detail: AccountDetail)
    @Insert suspend fun insertCategory(detail: CategoryDetail)
    @Insert suspend fun insertPerson(detail: PersonDetail)

    @Query(
        """
        SELECT b.id, b.kind, b.archived_at, a.type AS account_type, a.is_private,
               c.direction, s.role AS system_role
        FROM bucket AS b
        LEFT JOIN account AS a ON a.bucket_id = b.id
        LEFT JOIN category AS c ON c.bucket_id = b.id
        LEFT JOIN system AS s ON s.bucket_id = b.id
        WHERE b.id IN (:ids)
        """,
    )
    suspend fun bucketFacts(ids: Collection<Long>): List<BucketFacts>

    @Query("SELECT * FROM bucket WHERE id = :id")
    suspend fun bucket(id: Long): Bucket?

    @Query("SELECT * FROM category WHERE bucket_id = :id")
    suspend fun category(id: Long): CategoryDetail?

    @Query("SELECT * FROM account WHERE bucket_id = :id")
    suspend fun account(id: Long): AccountDetail?

    @Query("SELECT bucket_id FROM system WHERE role = :role")
    suspend fun systemBucketId(role: SystemRole): Long?

    // --- Tags -----------------------------------------------------------------------------

    @Insert suspend fun insertTag(tag: Tag): Long

    /** Tag names compare without letter case (the column is COLLATE NOCASE). */
    @Query("SELECT * FROM tag WHERE name = :name")
    suspend fun tagByName(name: String): Tag?

    @Query("SELECT * FROM tag WHERE id IN (:ids)")
    suspend fun tags(ids: Collection<Long>): List<Tag>

    // --- Transactions ---------------------------------------------------------------------

    @Insert suspend fun insertTxn(txn: Txn): Long
    @Update suspend fun updateTxn(txn: Txn)

    @Query("SELECT * FROM txn WHERE id = :id")
    suspend fun txn(id: Long): Txn?

    @Insert suspend fun insertLine(line: Line): Long
    @Update suspend fun updateLine(line: Line)

    @Query("DELETE FROM line WHERE id IN (:ids)")
    suspend fun deleteLines(ids: Collection<Long>)

    @Query("SELECT * FROM line WHERE txn_id = :txnId ORDER BY position, id")
    suspend fun lines(txnId: Long): List<Line>

    @Insert suspend fun insertTxnTags(rows: List<TxnTag>)

    @Query("DELETE FROM txn_tag WHERE txn_id = :txnId")
    suspend fun clearTxnTags(txnId: Long)

    @Query("SELECT tag_id FROM txn_tag WHERE txn_id = :txnId ORDER BY tag_id")
    suspend fun txnTagIds(txnId: Long): List<Long>

    @Insert suspend fun insertLineTags(rows: List<LineTag>)

    @Query("DELETE FROM line_tag WHERE line_id = :lineId")
    suspend fun clearLineTags(lineId: Long)

    @Query("SELECT tag_id FROM line_tag WHERE line_id = :lineId ORDER BY tag_id")
    suspend fun lineTagIds(lineId: Long): List<Long>

    @Insert suspend fun insertTxnPeople(rows: List<TxnPerson>)

    @Query("DELETE FROM txn_person WHERE txn_id = :txnId")
    suspend fun clearTxnPeople(txnId: Long)

    @Query("SELECT person_id FROM txn_person WHERE txn_id = :txnId ORDER BY person_id")
    suspend fun txnPersonIds(txnId: Long): List<Long>

    // --- Reads through the live views -----------------------------------------------------

    /** Transactions outside the bin and away from private accounts. */
    @Query("SELECT * FROM live_txn ORDER BY on_date DESC, id DESC")
    suspend fun liveTxns(): List<Txn>

    /** Same, including private accounts. Only for use while the app is unlocked. */
    @Query("SELECT * FROM live_txn_all ORDER BY on_date DESC, id DESC")
    suspend fun liveTxnsUnlocked(): List<Txn>

    @Query("SELECT * FROM live_bucket ORDER BY kind, sort_order, name")
    suspend fun liveBuckets(): List<Bucket>

    /** Sum of a bucket's lines outside the bin: an account's balance, a person's dues. */
    @Query("SELECT COALESCE(SUM(amount), 0) FROM live_line_all WHERE bucket_id = :bucketId")
    suspend fun bucketTotal(bucketId: Long): Long

    /** Same as [bucketTotal] but private accounts' transactions count as absent. */
    @Query("SELECT COALESCE(SUM(amount), 0) FROM live_line WHERE bucket_id = :bucketId")
    suspend fun bucketTotalLocked(bucketId: Long): Long
}

/** One query per health rule. Each returns the ids (or values) that break the rule. */
@Dao
interface HealthDao {
    @Query("SELECT txn_id FROM line GROUP BY txn_id HAVING SUM(amount) <> 0")
    suspend fun unbalancedTxns(): List<Long>

    @Query(
        """
        SELECT t.id FROM txn AS t LEFT JOIN line AS l ON l.txn_id = t.id
        GROUP BY t.id HAVING COUNT(l.id) < 2
        """,
    )
    suspend fun txnsWithFewerThanTwoLines(): List<Long>

    @Query("SELECT id FROM line WHERE amount = 0")
    suspend fun zeroLines(): List<Long>

    /** Buckets missing their detail row, or with a detail row of another kind. */
    @Query(
        """
        SELECT b.id FROM bucket AS b
        WHERE (b.kind = 'account') <> EXISTS (SELECT 1 FROM account WHERE bucket_id = b.id)
           OR (b.kind = 'person') <> EXISTS (SELECT 1 FROM person WHERE bucket_id = b.id)
           OR (b.kind = 'category') <> EXISTS (SELECT 1 FROM category WHERE bucket_id = b.id)
           OR (b.kind = 'system') <> EXISTS (SELECT 1 FROM system WHERE bucket_id = b.id)
        """,
    )
    suspend fun bucketsWithWrongDetail(): List<Long>

    /** Categories whose parent chain loops back to themselves. */
    @Query(
        """
        WITH RECURSIVE walk(start, node, depth) AS (
            SELECT bucket_id, parent_id, 1 FROM category WHERE parent_id IS NOT NULL
            UNION ALL
            SELECT w.start, c.parent_id, w.depth + 1
            FROM walk AS w JOIN category AS c ON c.bucket_id = w.node
            WHERE c.parent_id IS NOT NULL AND w.depth < 10000
        )
        SELECT DISTINCT start FROM walk WHERE node = start
        """,
    )
    suspend fun categoryCycles(): List<Long>

    /** Sub-categories whose direction differs from their parent's. */
    @Query(
        """
        SELECT c.bucket_id FROM category AS c JOIN category AS p ON p.bucket_id = c.parent_id
        WHERE c.direction <> p.direction
        """,
    )
    suspend fun categoriesWithWrongDirection(): List<Long>

    /** INR lines must keep orig_amount = amount and rate "1"; all lines keep the same sign. */
    @Query(
        """
        SELECT id FROM line
        WHERE (orig_currency = 'INR' AND (orig_amount <> amount OR rate <> '1'))
           OR (orig_amount > 0) <> (amount > 0)
        """,
    )
    suspend fun linesWithBadCurrency(): List<Long>

    @Query("SELECT role FROM system GROUP BY role HAVING COUNT(*) = 1")
    suspend fun systemRolesPresentOnce(): List<String>

    @Query("SELECT DISTINCT kind FROM bucket")
    suspend fun bucketKinds(): List<String>

    @Query("SELECT DISTINCT type FROM account")
    suspend fun accountTypes(): List<String>

    @Query("SELECT DISTINCT direction FROM category")
    suspend fun categoryDirections(): List<String>

    @Query("SELECT DISTINCT role FROM system")
    suspend fun systemRoles(): List<String>

    @Query("SELECT DISTINCT kind FROM txn")
    suspend fun txnKinds(): List<String>

    @Query("SELECT DISTINCT kind FROM txn_link")
    suspend fun txnLinkKinds(): List<String>

    @Query("SELECT DISTINCT kind FROM merge_log")
    suspend fun mergeKinds(): List<String>

    @Query("SELECT DISTINCT kind FROM template")
    suspend fun templateKinds(): List<String>

    // --- Added in thread 2 ----------------------------------------------------------------

    @Query("SELECT DISTINCT action FROM txn_revision")
    suspend fun revisionActions(): List<String>

    /** refund_of links that start at something other than a refund, or a refund linked twice. */
    @Query(
        """
        SELECT k.from_txn_id FROM txn_link AS k JOIN txn AS t ON t.id = k.from_txn_id
        WHERE k.kind = 'refund_of'
        GROUP BY k.from_txn_id
        HAVING COUNT(*) > 1 OR MAX(t.kind <> 'refund')
        """,
    )
    suspend fun badRefundLinks(): List<Long>

    /** Reconciliations whose adjustment is not an adjustment of the same account. */
    @Query(
        """
        SELECT r.id FROM reconciliation AS r JOIN txn AS t ON t.id = r.adjust_txn_id
        WHERE t.kind <> 'adjustment'
           OR NOT EXISTS (SELECT 1 FROM line AS l WHERE l.txn_id = t.id AND l.bucket_id = r.account_id)
        """,
    )
    suspend fun badReconciliations(): List<Long>

    @Query("SELECT * FROM attachment ORDER BY id")
    suspend fun attachments(): List<Attachment>
}
