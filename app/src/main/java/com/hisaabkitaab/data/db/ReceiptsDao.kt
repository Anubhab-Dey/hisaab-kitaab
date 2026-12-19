package com.hisaabkitaab.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

/** Receipt rows and their links to transactions. Only [com.hisaabkitaab.backup.Receipts] writes. */
@Dao
interface ReceiptsDao {
    @Insert suspend fun insert(attachment: Attachment): Long

    @Query("SELECT * FROM attachment WHERE sha256 = :sha256")
    suspend fun bySha(sha256: String): Attachment?

    @Query("SELECT * FROM attachment WHERE id = :id")
    suspend fun byId(id: Long): Attachment?

    @Query("SELECT * FROM attachment ORDER BY id")
    suspend fun all(): List<Attachment>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(row: TxnAttachment)

    @Query("DELETE FROM txn_attachment WHERE txn_id = :txnId AND attachment_id = :attachmentId")
    suspend fun unlink(txnId: Long, attachmentId: Long)

    @Query(
        """
        SELECT a.* FROM attachment AS a JOIN txn_attachment AS ta ON ta.attachment_id = a.id
        WHERE ta.txn_id = :txnId ORDER BY a.added_at, a.id
        """,
    )
    suspend fun forTxn(txnId: Long): List<Attachment>

    /** Receipts no transaction uses (binned ones count as using), added at or before [cutoff]. */
    @Query(
        """
        SELECT * FROM attachment
        WHERE added_at <= :cutoff AND id NOT IN (SELECT attachment_id FROM txn_attachment)
        ORDER BY id
        """,
    )
    suspend fun unusedSince(cutoff: Long): List<Attachment>

    @Query("DELETE FROM attachment WHERE id IN (:ids)")
    suspend fun delete(ids: Collection<Long>)
}
