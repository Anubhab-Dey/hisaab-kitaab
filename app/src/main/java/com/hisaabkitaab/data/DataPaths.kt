package com.hisaabkitaab.data

import android.content.Context
import java.io.File

/**
 * Where the app keeps its data on the phone. Everything lives in the app's private storage, on
 * one file system, so moving a file or folder between these places is a single rename.
 *
 * - [database]: the SQLite file (with its -wal, -shm and -journal companions beside it).
 * - [receipts]: one file per receipt photo or PDF, named by its SHA-256.
 * - [work]: scratch space for backup, restore and incoming receipts, plus the safety copy kept
 *   after a restore. Nothing in it is needed to read the user's data.
 */
data class DataPaths(val database: File, val receipts: File, val work: File) {
    /** The database file and the companions SQLite may keep beside it. Main file first. */
    val databaseFiles: List<File> get() = DB_SUFFIXES.map { File(database.path + it) }

    /** The data as it was before the last restore, kept until the next successful start. */
    val beforeRestore: File get() = File(work, "before-restore")

    /** Present only while a restore is swapping files. Found at start, it means roll back. */
    val restoreMarker: File get() = File(work, "restore-in-progress")

    /** Backups being read or written. Emptied at every start. */
    val staging: File get() = File(work, "staging")

    /** Receipts being copied in, before their hash is known. */
    val incoming: File get() = File(work, "incoming")

    companion object {
        /** Main file first; the rest are SQLite's companions, which travel with it. */
        val DB_SUFFIXES = listOf("", "-wal", "-shm", "-journal")

        fun forApp(context: Context): DataPaths = DataPaths(
            database = context.getDatabasePath(AppDatabase.FILE_NAME),
            receipts = File(context.filesDir, "receipts"),
            work = File(context.filesDir, "data-work"),
        )
    }
}
