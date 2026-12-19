package com.hisaabkitaab.data.db

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import java.time.LocalDate

/** One transaction's net effect on one bucket, for running balances. */
data class BucketMovement(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "on_date") val onDate: LocalDate,
    @ColumnInfo(name = "at_time") val atTime: String?,
    val kind: TxnKind,
    val title: String?,
    val amount: Long,
)

data class BucketTotal(
    @ColumnInfo(name = "bucket_id") val bucketId: Long,
    val total: Long,
)

data class TxnPersonRow(
    @ColumnInfo(name = "txn_id") val txnId: Long,
    @ColumnInfo(name = "person_id") val personId: Long,
)

/**
 * Reads and writes for thread 2's money operations (history, bin, refunds, reconcile, archive,
 * merge, templates). Like [LedgerDao], the write functions are called only from the ledger
 * package, inside its write transactions.
 */
@Dao
interface OperationsDao {
    // --- Edit history ---------------------------------------------------------------------

    @Insert suspend fun insertRevision(revision: TxnRevision): Long

    @Query("SELECT * FROM txn_revision WHERE txn_id = :txnId ORDER BY id")
    suspend fun revisions(txnId: Long): List<TxnRevision>

    // --- Bin ------------------------------------------------------------------------------

    @Query("UPDATE txn SET deleted_at = :deletedAt, updated_at = :now WHERE id = :txnId")
    suspend fun setDeletedAt(txnId: Long, deletedAt: Long?, now: Long)

    @Query("SELECT id FROM txn WHERE deleted_at IS NOT NULL AND deleted_at <= :cutoff ORDER BY id")
    suspend fun binnedAtOrBefore(cutoff: Long): List<Long>

    @Query("DELETE FROM txn WHERE id IN (:ids)")
    suspend fun deleteTxns(ids: Collection<Long>)

    /** The bin, newest first, leaving out anything touching a private account. */
    @Query(
        """
        SELECT t.* FROM txn AS t WHERE t.deleted_at IS NOT NULL
          AND NOT EXISTS (
            SELECT 1 FROM line AS l JOIN account AS a ON a.bucket_id = l.bucket_id
            WHERE l.txn_id = t.id AND a.is_private = 1
          )
        ORDER BY t.deleted_at DESC, t.id DESC
        """,
    )
    suspend fun bin(): List<Txn>

    /** The whole bin. Only for use while the app is unlocked. */
    @Query("SELECT * FROM txn WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC, id DESC")
    suspend fun binUnlocked(): List<Txn>

    // --- Links (refunds) ------------------------------------------------------------------

    @Insert suspend fun insertLink(link: TxnLink): Long

    @Query("DELETE FROM txn_link WHERE from_txn_id = :fromId AND to_txn_id = :toId AND kind = :kind")
    suspend fun deleteLink(fromId: Long, toId: Long, kind: TxnLinkKind)

    @Query("SELECT * FROM txn_link WHERE from_txn_id = :txnId OR to_txn_id = :txnId ORDER BY id")
    suspend fun linksOf(txnId: Long): List<TxnLink>

    @Query("SELECT to_txn_id FROM txn_link WHERE from_txn_id = :refundId AND kind = 'refund_of'")
    suspend fun purchaseOf(refundId: Long): Long?

    /** Refunds of a purchase that are outside the bin. */
    @Query(
        """
        SELECT k.from_txn_id FROM txn_link AS k JOIN txn AS t ON t.id = k.from_txn_id
        WHERE k.to_txn_id = :purchaseId AND k.kind = 'refund_of' AND t.deleted_at IS NULL
        ORDER BY t.on_date, t.id
        """,
    )
    suspend fun liveRefundsOf(purchaseId: Long): List<Long>

    // --- Balances -------------------------------------------------------------------------

    @Query("SELECT id FROM txn WHERE kind = 'opening' AND deleted_at IS NULL AND id IN (SELECT txn_id FROM line WHERE bucket_id = :bucketId) ORDER BY id LIMIT 1")
    suspend fun openingTxnFor(bucketId: Long): Long?

    /** A bucket's balance at the end of [onDate], private accounts included. */
    @Query(
        """
        SELECT COALESCE(SUM(l.amount), 0) FROM live_line_all AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE l.bucket_id = :bucketId AND t.on_date <= :onDate
        """,
    )
    suspend fun balanceAsOf(bucketId: Long, onDate: LocalDate): Long

    /** Same as [balanceAsOf], with private accounts' transactions left out. */
    @Query(
        """
        SELECT COALESCE(SUM(l.amount), 0) FROM live_line AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE l.bucket_id = :bucketId AND t.on_date <= :onDate
        """,
    )
    suspend fun balanceAsOfLocked(bucketId: Long, onDate: LocalDate): Long

    @Query(
        """
        SELECT t.id AS txn_id, t.on_date, t.at_time, t.kind, t.title, SUM(l.amount) AS amount
        FROM live_line_all AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE l.bucket_id = :bucketId AND t.on_date BETWEEN :from AND :to
        GROUP BY t.id
        ORDER BY t.on_date, t.at_time IS NOT NULL, t.at_time, t.id
        """,
    )
    suspend fun movements(bucketId: Long, from: LocalDate, to: LocalDate): List<BucketMovement>

    @Query(
        """
        SELECT t.id AS txn_id, t.on_date, t.at_time, t.kind, t.title, SUM(l.amount) AS amount
        FROM live_line AS l JOIN txn AS t ON t.id = l.txn_id
        WHERE l.bucket_id = :bucketId AND t.on_date BETWEEN :from AND :to
        GROUP BY t.id
        ORDER BY t.on_date, t.at_time IS NOT NULL, t.at_time, t.id
        """,
    )
    suspend fun movementsLocked(bucketId: Long, from: LocalDate, to: LocalDate): List<BucketMovement>

    /**
     * Each category's total over a date range. With [refundsOnPurchaseDate], a refund linked to
     * a purchase counts on the purchase's date instead of its own.
     */
    @Query(
        """
        SELECT l.bucket_id, SUM(l.amount) AS total
        FROM live_line_all AS l
        JOIN txn AS t ON t.id = l.txn_id
        JOIN category AS c ON c.bucket_id = l.bucket_id
        LEFT JOIN txn_link AS k ON k.from_txn_id = t.id AND k.kind = 'refund_of' AND t.kind = 'refund'
        LEFT JOIN txn AS p ON p.id = k.to_txn_id
        WHERE (CASE WHEN :refundsOnPurchaseDate AND p.id IS NOT NULL THEN p.on_date ELSE t.on_date END)
              BETWEEN :from AND :to
        GROUP BY l.bucket_id
        """,
    )
    suspend fun categoryTotals(from: LocalDate, to: LocalDate, refundsOnPurchaseDate: Boolean): List<BucketTotal>

    @Query(
        """
        SELECT l.bucket_id, SUM(l.amount) AS total
        FROM live_line AS l
        JOIN txn AS t ON t.id = l.txn_id
        JOIN category AS c ON c.bucket_id = l.bucket_id
        LEFT JOIN txn_link AS k ON k.from_txn_id = t.id AND k.kind = 'refund_of' AND t.kind = 'refund'
        LEFT JOIN txn AS p ON p.id = k.to_txn_id
        WHERE (CASE WHEN :refundsOnPurchaseDate AND p.id IS NOT NULL THEN p.on_date ELSE t.on_date END)
              BETWEEN :from AND :to
        GROUP BY l.bucket_id
        """,
    )
    suspend fun categoryTotalsLocked(from: LocalDate, to: LocalDate, refundsOnPurchaseDate: Boolean): List<BucketTotal>

    @Query("SELECT bucket_id, SUM(amount) AS total FROM live_line_all GROUP BY bucket_id")
    suspend fun allBalances(): List<BucketTotal>

    @Query("SELECT bucket_id, SUM(amount) AS total FROM live_line GROUP BY bucket_id")
    suspend fun allBalancesLocked(): List<BucketTotal>

    // --- Reconcile ------------------------------------------------------------------------

    @Insert suspend fun insertReconciliation(row: Reconciliation): Long

    @Query("SELECT * FROM reconciliation WHERE account_id = :accountId ORDER BY on_date DESC, id DESC")
    suspend fun reconciliations(accountId: Long): List<Reconciliation>

    // --- Archive, move, delete ------------------------------------------------------------

    @Query("UPDATE bucket SET archived_at = :at WHERE id IN (:ids)")
    suspend fun setBucketsArchived(ids: Collection<Long>, at: Long?)

    @Query("UPDATE tag SET archived_at = :at WHERE id = :id")
    suspend fun setTagArchived(id: Long, at: Long?)

    @Query("SELECT * FROM category")
    suspend fun allCategories(): List<CategoryDetail>

    @Query("SELECT * FROM bucket WHERE id IN (:ids)")
    suspend fun buckets(ids: Collection<Long>): List<Bucket>

    @Query("SELECT * FROM tag WHERE id = :id")
    suspend fun tag(id: Long): Tag?

    // --- Names and details (thread 7). Only the ledger writer calls these. ------------------

    @Query("UPDATE bucket SET name = :name WHERE id = :id")
    suspend fun renameBucket(id: Long, name: String)

    @Query("UPDATE account SET type = :type, in_net_worth = :inNetWorth, last4 = :last4, note = :note WHERE bucket_id = :id")
    suspend fun updateAccount(id: Long, type: AccountType, inNetWorth: Boolean, last4: String?, note: String?)

    @Query("UPDATE account SET is_private = :isPrivate WHERE bucket_id = :id")
    suspend fun setAccountPrivate(id: Long, isPrivate: Boolean)

    /** Whether a PIN is set (the app lock's salted hash; see com.hisaabkitaab.lock.LockCodec). */
    @Query("SELECT EXISTS (SELECT 1 FROM setting WHERE key = 'lock_pin' AND value <> '')")
    suspend fun hasPin(): Boolean

    @Query("UPDATE category SET icon = :icon, colour = :colour WHERE bucket_id = :id")
    suspend fun updateCategoryLook(id: Long, icon: String?, colour: String?)

    @Query("UPDATE person SET note = :note WHERE bucket_id = :id")
    suspend fun updatePersonNote(id: Long, note: String?)

    @Query("UPDATE tag SET name = :name WHERE id = :id")
    suspend fun renameTag(id: Long, name: String)

    @Query("UPDATE category SET parent_id = :parentId WHERE bucket_id IN (:ids)")
    suspend fun setCategoryParent(ids: Collection<Long>, parentId: Long?)

    @Query(
        """
        SELECT (SELECT COUNT(*) FROM line WHERE bucket_id = :id)
             + (SELECT COUNT(*) FROM template_line WHERE bucket_id = :id)
             + (SELECT COUNT(*) FROM category WHERE parent_id = :id)
             + (SELECT COUNT(*) FROM txn_person WHERE person_id = :id)
             + (SELECT COUNT(*) FROM reconciliation WHERE account_id = :id)
             + (SELECT COUNT(*) FROM merge_log WHERE kind <> 'tag' AND (from_id = :id OR into_id = :id))
        """,
    )
    suspend fun bucketUses(id: Long): Long

    @Query("DELETE FROM bucket WHERE id = :id")
    suspend fun deleteBucket(id: Long)

    @Query(
        """
        SELECT (SELECT COUNT(*) FROM txn_tag WHERE tag_id = :id)
             + (SELECT COUNT(*) FROM line_tag WHERE tag_id = :id)
             + (SELECT COUNT(*) FROM template_tag WHERE tag_id = :id)
             + (SELECT COUNT(*) FROM merge_log WHERE kind = 'tag' AND (from_id = :id OR into_id = :id))
        """,
    )
    suspend fun tagUses(id: Long): Long

    @Query("DELETE FROM tag WHERE id = :id")
    suspend fun deleteTag(id: Long)

    // --- Merge and split ------------------------------------------------------------------

    @Insert suspend fun insertMergeLog(row: MergeLog): Long

    @Query("SELECT * FROM merge_log WHERE id = :id")
    suspend fun mergeLog(id: Long): MergeLog?

    @Query("SELECT * FROM merge_log ORDER BY id DESC")
    suspend fun mergeLogs(): List<MergeLog>

    @Query("DELETE FROM merge_log WHERE id = :id")
    suspend fun deleteMergeLog(id: Long)

    @Query("SELECT id FROM line WHERE bucket_id = :bucketId ORDER BY id")
    suspend fun lineIdsInBucket(bucketId: Long): List<Long>

    @Query("SELECT id FROM line WHERE bucket_id = :bucketId AND id IN (:ids) ORDER BY id")
    suspend fun lineIdsStillIn(bucketId: Long, ids: Collection<Long>): List<Long>

    @Query("UPDATE line SET bucket_id = :to WHERE id IN (:ids)")
    suspend fun moveLines(ids: Collection<Long>, to: Long)

    @Query("SELECT id FROM template_line WHERE bucket_id = :bucketId ORDER BY id")
    suspend fun templateLineIdsInBucket(bucketId: Long): List<Long>

    @Query("SELECT id FROM template_line WHERE bucket_id = :bucketId AND id IN (:ids) ORDER BY id")
    suspend fun templateLineIdsStillIn(bucketId: Long, ids: Collection<Long>): List<Long>

    @Query("UPDATE template_line SET bucket_id = :to WHERE id IN (:ids)")
    suspend fun moveTemplateLines(ids: Collection<Long>, to: Long)

    @Query("SELECT bucket_id FROM category WHERE parent_id = :parentId ORDER BY bucket_id")
    suspend fun childCategories(parentId: Long): List<Long>

    @Query("SELECT txn_id FROM txn_person WHERE person_id = :personId ORDER BY txn_id")
    suspend fun txnIdsWithPerson(personId: Long): List<Long>

    @Insert suspend fun insertTxnPeople(rows: List<TxnPerson>)

    @Query("DELETE FROM txn_person WHERE person_id = :personId AND txn_id IN (:txnIds)")
    suspend fun deleteTxnPeople(personId: Long, txnIds: Collection<Long>)

    @Query("SELECT txn_id FROM txn_tag WHERE tag_id = :tagId ORDER BY txn_id")
    suspend fun txnIdsWithTag(tagId: Long): List<Long>

    @Query("SELECT line_id FROM line_tag WHERE tag_id = :tagId ORDER BY line_id")
    suspend fun lineIdsWithTag(tagId: Long): List<Long>

    @Query("SELECT template_id FROM template_tag WHERE tag_id = :tagId ORDER BY template_id")
    suspend fun templateIdsWithTag(tagId: Long): List<Long>

    @Insert suspend fun insertTxnTags(rows: List<TxnTag>)
    @Insert suspend fun insertLineTags(rows: List<LineTag>)
    @Insert suspend fun insertTemplateTags(rows: List<TemplateTag>)

    @Query("DELETE FROM txn_tag WHERE tag_id = :tagId AND txn_id IN (:ids)")
    suspend fun deleteTxnTags(tagId: Long, ids: Collection<Long>)

    @Query("DELETE FROM line_tag WHERE tag_id = :tagId AND line_id IN (:ids)")
    suspend fun deleteLineTags(tagId: Long, ids: Collection<Long>)

    @Query("DELETE FROM template_tag WHERE tag_id = :tagId AND template_id IN (:ids)")
    suspend fun deleteTemplateTags(tagId: Long, ids: Collection<Long>)

    @Query("SELECT id FROM line WHERE txn_id IN (:txnIds)")
    suspend fun lineIdsOfTxns(txnIds: Collection<Long>): List<Long>

    // --- Templates ------------------------------------------------------------------------

    @Insert suspend fun insertTemplate(template: Template): Long
    @Update suspend fun updateTemplate(template: Template)
    @Insert suspend fun insertTemplateLines(rows: List<TemplateLine>)

    @Query("SELECT * FROM template WHERE id = :id")
    suspend fun template(id: Long): Template?

    @Query("SELECT * FROM template ORDER BY position, name, id")
    suspend fun templates(): List<Template>

    @Query("SELECT * FROM template_line WHERE template_id = :templateId ORDER BY position, id")
    suspend fun templateLines(templateId: Long): List<TemplateLine>

    @Query("SELECT tag_id FROM template_tag WHERE template_id = :templateId ORDER BY tag_id")
    suspend fun templateTagIds(templateId: Long): List<Long>

    @Query("DELETE FROM template_line WHERE template_id = :templateId")
    suspend fun clearTemplateLines(templateId: Long)

    @Query("DELETE FROM template_tag WHERE template_id = :templateId")
    suspend fun clearTemplateTags(templateId: Long)

    @Query("DELETE FROM template WHERE id = :id")
    suspend fun deleteTemplate(id: Long)
}
