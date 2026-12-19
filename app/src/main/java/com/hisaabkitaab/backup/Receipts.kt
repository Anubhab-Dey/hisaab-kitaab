package com.hisaabkitaab.backup

import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.TxnAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.util.UUID

/**
 * Receipt photos and PDFs. Each file is stored once in the receipts folder under its SHA-256,
 * so the same photo attached to two transactions takes the space of one. A row in `attachment`
 * describes it; `txn_attachment` says which transactions use it.
 *
 * A receipt nobody uses is kept for a day (so a photo picked in the add sheet survives until the
 * transaction is saved), then [cleanUp] removes it. A binned transaction still uses its receipts,
 * so restoring it from the bin brings them back.
 *
 * Every change to the folder holds [lock], which backup and restore also hold, so a backup never
 * sees a half-added receipt.
 */
class Receipts internal constructor(
    private val db: () -> AppDatabase,
    private val dir: File,
    private val incoming: File,
    private val lock: Mutex,
    private val clock: Clock,
) {
    /**
     * Copies a receipt in and returns its row. If the same bytes are already stored, returns
     * that row (with its original name) and stores nothing new.
     */
    suspend fun add(source: InputStream, fileName: String, mime: String): Attachment {
        val cleanMime = mime.trim().lowercase()
        if (!cleanMime.startsWith("image/") && cleanMime != "application/pdf") {
            throw ReceiptException("A receipt must be a photo or a PDF")
        }
        val name = fileName.trim().substringAfterLast('/').ifEmpty { "receipt" }.take(200)

        val temp = withContext(Dispatchers.IO) {
            incoming.mkdirs()
            val temp = File(incoming, "receipt-${UUID.randomUUID()}")
            val hashed = try {
                temp.outputStream().use { Sha256.copy(source, it) }
            } catch (e: Exception) {
                temp.delete()
                throw e
            }
            if (hashed.size == 0L) {
                temp.delete()
                throw ReceiptException("The receipt file is empty")
            }
            temp to hashed
        }
        val (file, hashed) = temp

        return lock.withLock {
            withContext(Dispatchers.IO) {
                val database = db()
                val target = File(dir, hashed.sha256)
                // Content-addressed: a file already there with the right size is this receipt.
                if (target.isFile && target.length() == hashed.size) {
                    file.delete()
                } else {
                    dir.mkdirs()
                    target.delete()
                    if (!file.renameTo(target)) {
                        file.delete()
                        throw ReceiptException("Could not store the receipt")
                    }
                }
                database.withWriteTransaction {
                    val dao = database.receiptsDao()
                    dao.bySha(hashed.sha256) ?: Attachment(
                        sha256 = hashed.sha256,
                        fileName = name,
                        mime = cleanMime,
                        size = hashed.size,
                        addedAt = clock.millis(),
                    ).let { it.copy(id = dao.insert(it)) }
                }
            }
        }
    }

    /** Attaches a stored receipt to a transaction. Attaching twice changes nothing. */
    suspend fun attach(txnId: Long, attachmentId: Long) {
        val database = db()
        database.withWriteTransaction {
            val txn = database.ledgerDao().txn(txnId) ?: throw ReceiptException("Transaction $txnId does not exist")
            if (txn.deletedAt != null) throw ReceiptException("Transaction $txnId is in the bin")
            database.receiptsDao().byId(attachmentId) ?: throw ReceiptException("Receipt $attachmentId does not exist")
            database.receiptsDao().link(TxnAttachment(txnId, attachmentId))
        }
    }

    /** Takes a receipt off a transaction. The file stays until [cleanUp] finds nothing uses it. */
    suspend fun detach(txnId: Long, attachmentId: Long) {
        val database = db()
        database.withWriteTransaction { database.receiptsDao().unlink(txnId, attachmentId) }
    }

    suspend fun forTxn(txnId: Long): List<Attachment> = db().receiptsDao().forTxn(txnId)

    /** The stored file for a receipt. */
    fun file(attachment: Attachment): File = File(dir, attachment.sha256)

    /**
     * Removes receipts no transaction has used for a day, any file with no row, and copies left
     * half-done in the incoming folder. Run daily by the app shell, after emptying the bin.
     * Returns how many receipt rows were removed.
     */
    suspend fun cleanUp(): Int = lock.withLock {
        withContext(Dispatchers.IO) {
            val database = db()
            val cutoff = clock.millis() - KEEP_UNUSED_MILLIS
            val removed = database.withWriteTransaction {
                val dao = database.receiptsDao()
                val unused = dao.unusedSince(cutoff)
                unused.map { it.id }.chunked(CHUNK).forEach { dao.delete(it) }
                unused
            }
            removed.forEach { File(dir, it.sha256).delete() }

            val known = database.receiptsDao().all().map { it.sha256 }.toSet()
            dir.listFiles()?.filter { it.name !in known }?.forEach { it.deleteRecursively() }
            incoming.listFiles()?.filter { it.lastModified() <= cutoff }?.forEach { it.deleteRecursively() }
            removed.size
        }
    }

    companion object {
        const val KEEP_UNUSED_MILLIS = 24L * 60 * 60 * 1000
        private const val CHUNK = 500
    }
}
