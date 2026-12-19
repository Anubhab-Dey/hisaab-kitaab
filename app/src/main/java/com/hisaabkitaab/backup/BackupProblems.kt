package com.hisaabkitaab.backup

/**
 * Why a backup cannot be restored. Each has a plain message for the restore screen. A refused
 * restore never touches the data on the phone.
 */
sealed class RestoreProblem(val message: String) {
    /** Not a zip, no manifest, or a manifest that is not ours. */
    data object NotABackup : RestoreProblem("This file is not a Hisaab Kitaab backup.")

    /** Made by a newer app (newer format, newer database, or an encryption this app lacks). */
    data class MadeByNewerVersion(val appVersionName: String) : RestoreProblem(
        "This backup was made by a newer version of Hisaab Kitaab ($appVersionName). " +
            "Update the app, then restore it.",
    )

    /** A file is missing, extra, the wrong size, or its hash does not match. */
    data class Damaged(val detail: String) : RestoreProblem(
        "This backup is damaged and cannot be restored. $detail",
    )

    /** The database could not be brought up to this app's version. */
    data class CannotUpgrade(val detail: String) : RestoreProblem(
        "This backup could not be upgraded to this version of the app. $detail",
    )

    /** The upgraded data failed the health check. */
    data class Unhealthy(val report: String) : RestoreProblem(
        "The data in this backup failed its health check, so it was not restored.",
    )

    /** Counts or account balances differ from what the backup recorded when it was made. */
    data class TotalsDiffer(val detail: String) : RestoreProblem(
        "The balances in this backup do not match what it recorded when it was made. $detail",
    )

    /** Moving the files into place failed; the old data was put back. */
    data class CouldNotSwap(val detail: String) : RestoreProblem(
        "The restore could not finish, so your data was left as it was. $detail",
    )
}

class RestoreException(val problem: RestoreProblem, cause: Throwable? = null) :
    Exception(problem.message + ((problem as? RestoreProblem.Unhealthy)?.let { "\n" + it.report } ?: ""), cause)

/** Why a backup could not be written. Nothing is written in that case. */
class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** A receipt was refused (empty, not a photo or PDF, or the transaction is gone). */
class ReceiptException(message: String) : Exception(message)
