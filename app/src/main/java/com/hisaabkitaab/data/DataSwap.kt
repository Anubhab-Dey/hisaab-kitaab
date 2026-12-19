package com.hisaabkitaab.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Moves a file or folder. Injected so tests can make a move fail or "crash" part-way. */
fun interface Mover {
    @Throws(IOException::class)
    fun move(from: File, to: File)

    companion object {
        /** A rename: one step on one file system, so a file is never half-moved. */
        val RENAME = Mover { from, to ->
            if (!from.renameTo(to)) throw IOException("Could not move ${from.name} to ${to.path}")
        }
    }
}

/**
 * Replaces the live database and receipts folder with new ones, in a way that a failure or a
 * killed app at any moment can be undone.
 *
 * 1. Write the [DataPaths.restoreMarker].
 * 2. Move the live files into [DataPaths.beforeRestore] (database companions first, main file
 *    last, then the receipts folder).
 * 3. Move the new files into place.
 * 4. Delete the marker. This is the moment the swap counts as done.
 *
 * If the marker is found at the next start ([recover]), or a move fails ([swapIn] catches it),
 * everything that reached before-restore is moved back. After a finished swap the old data stays
 * in before-restore, so the restore can be undone, until [dropBeforeCopy].
 *
 * The database must be closed while this runs.
 */
class DataSwap(private val paths: DataPaths, private val mover: Mover = Mover.RENAME) {
    private val before get() = paths.beforeRestore
    private val beforeReceipts get() = File(before, RECEIPTS)
    private fun beforeDb(suffix: String) = File(before, DATABASE + suffix)

    val hasBeforeCopy: Boolean get() = !paths.restoreMarker.exists() && beforeDb("").exists()

    /**
     * Swaps in [newDatabase] (and any companions beside it) and [newReceipts] (a folder, or
     * missing for none). On an I/O failure the old files are put back and the error rethrown.
     */
    @Throws(IOException::class)
    fun swapIn(newDatabase: File, newReceipts: File) {
        check(!paths.restoreMarker.exists()) { "A restore is already in progress" }
        if (!newDatabase.isFile) throw IOException("The new database is missing")
        before.deleteRecursively()
        if (!before.mkdirs()) throw IOException("Could not make ${before.path}")
        paths.receipts.parentFile?.mkdirs()
        paths.database.parentFile?.mkdirs()
        writeMarker()
        try {
            // Out. Companions before the main file, so a main file in before-restore always
            // means every companion is there too.
            for (suffix in DataPaths.DB_SUFFIXES.reversed()) {
                val live = File(paths.database.path + suffix)
                if (live.exists()) mover.move(live, beforeDb(suffix))
            }
            if (paths.receipts.exists()) {
                mover.move(paths.receipts, beforeReceipts)
            } else if (!beforeReceipts.mkdirs()) {
                throw IOException("Could not make ${beforeReceipts.path}")
            }
            // In.
            for (suffix in DataPaths.DB_SUFFIXES.reversed()) {
                val incoming = File(newDatabase.path + suffix)
                if (incoming.exists()) mover.move(incoming, File(paths.database.path + suffix))
            }
            if (newReceipts.exists()) {
                mover.move(newReceipts, paths.receipts)
            } else if (!paths.receipts.mkdirs()) {
                throw IOException("Could not make ${paths.receipts.path}")
            }
        } catch (e: IOException) {
            rollBack()
            throw e
        }
        if (!paths.restoreMarker.delete()) {
            rollBack()
            throw IOException("Could not finish the swap")
        }
    }

    /**
     * Run at every start, before the database opens. If a swap was cut off, puts the old files
     * back and returns true.
     */
    fun recover(): Boolean {
        if (!paths.restoreMarker.exists()) return false
        rollBack()
        return true
    }

    /**
     * Hands the before-restore copy over for an undo: moves it into [into] and returns the
     * database file and receipts folder there, ready for [swapIn].
     */
    @Throws(IOException::class)
    fun takeBeforeCopy(into: File): Pair<File, File> {
        check(hasBeforeCopy) { "There is no copy from before the last restore" }
        into.deleteRecursively()
        if (!into.mkdirs()) throw IOException("Could not make ${into.path}")
        for (suffix in DataPaths.DB_SUFFIXES) {
            val file = beforeDb(suffix)
            if (file.exists()) mover.move(file, File(into, DATABASE + suffix))
        }
        if (beforeReceipts.exists()) mover.move(beforeReceipts, File(into, RECEIPTS))
        before.deleteRecursively()
        return File(into, DATABASE) to File(into, RECEIPTS)
    }

    fun dropBeforeCopy() {
        if (!paths.restoreMarker.exists()) before.deleteRecursively()
    }

    /** Puts back whatever reached before-restore. Safe to run again if it is itself cut off. */
    private fun rollBack() {
        if (beforeDb("").exists()) {
            // The whole old database is in before-restore: anything live is the new one.
            paths.databaseFiles.forEach { it.delete() }
        }
        for (suffix in DataPaths.DB_SUFFIXES) {
            val saved = beforeDb(suffix)
            if (saved.exists()) {
                val live = File(paths.database.path + suffix)
                live.delete()
                mover.move(saved, live)
            }
        }
        if (beforeReceipts.exists()) {
            paths.receipts.deleteRecursively()
            mover.move(beforeReceipts, paths.receipts)
        }
        before.deleteRecursively()
        paths.restoreMarker.delete()
    }

    private fun writeMarker() {
        paths.restoreMarker.parentFile?.mkdirs()
        FileOutputStream(paths.restoreMarker).use {
            it.write("restore\n".toByteArray())
            it.fd.sync()
        }
    }

    private companion object {
        const val DATABASE = "database"
        const val RECEIPTS = "receipts"
    }
}
