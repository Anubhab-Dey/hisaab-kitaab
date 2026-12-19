package com.hisaabkitaab.ledger

import androidx.room3.useReaderConnection
import com.hisaabkitaab.backup.Sha256
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.MergeKind
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.data.db.TxnLinkKind
import java.io.File

/** One broken rule, with the rows that break it. */
data class HealthProblem(val rule: String, val detail: String)

data class HealthReport(val problems: List<HealthProblem>) {
    val isHealthy: Boolean get() = problems.isEmpty()

    override fun toString(): String =
        if (isHealthy) "Healthy" else problems.joinToString("\n") { "${it.rule}: ${it.detail}" }
}

/**
 * Checks that the stored data still means what it should. Run by the tests, and later after
 * every upgrade, after every restore, and from a hidden screen in the app.
 *
 * Thread 1 covers the ledger core. Later threads add their rules here (receipt files in
 * thread 3, settlements in phase 2), never removing one.
 *
 * Given [receiptsDir], it also checks that every receipt row has its file (of the right size)
 * and every file in the folder has a row. Without it, receipt files are not looked at.
 */
class HealthCheck(private val db: AppDatabase, private val receiptsDir: File? = null) {
    private val dao = db.healthDao()

    suspend fun run(): HealthReport {
        val problems = mutableListOf<HealthProblem>()
        fun flag(rule: String, rows: List<Any>) {
            if (rows.isNotEmpty()) problems += HealthProblem(rule, rows.joinToString(limit = 20))
        }

        flag("Transactions whose lines do not add up to zero", dao.unbalancedTxns())
        flag("Transactions with fewer than two lines", dao.txnsWithFewerThanTwoLines())
        flag("Lines with a zero amount", dao.zeroLines())
        flag("Buckets without the right detail row", dao.bucketsWithWrongDetail())
        flag("Categories whose parents loop", dao.categoryCycles())
        flag("Sub-categories with another direction than their parent", dao.categoriesWithWrongDirection())
        flag("Lines whose currency fields disagree", dao.linesWithBadCurrency())

        val presentOnce = dao.systemRolesPresentOnce().toSet()
        flag(
            "Bookkeeping buckets missing or duplicated",
            SystemRole.entries.map { it.code }.filter { it !in presentOnce },
        )

        flag("Unknown bucket kinds", unknown<BucketKind>(dao.bucketKinds()))
        flag("Unknown account types", unknown<AccountType>(dao.accountTypes()))
        flag("Unknown category directions", unknown<CategoryDirection>(dao.categoryDirections()))
        flag("Unknown bookkeeping roles", unknown<SystemRole>(dao.systemRoles()))
        flag("Unknown transaction kinds", unknown<TxnKind>(dao.txnKinds() + dao.templateKinds()))
        flag("Unknown link kinds", unknown<TxnLinkKind>(dao.txnLinkKinds()))
        flag("Unknown merge kinds", unknown<MergeKind>(dao.mergeKinds()))
        flag("Unknown edit-history actions", unknown<RevisionAction>(dao.revisionActions()))
        flag("Refund links that do not start at one refund", dao.badRefundLinks())
        flag("Reconciliations whose adjustment is for another account", dao.badReconciliations())

        val attachments = dao.attachments()
        flag("Receipts with a malformed hash", attachments.filter { !Sha256.isValid(it.sha256) }.map { it.id })
        if (receiptsDir != null) {
            val files = receiptsDir.listFiles()?.associateBy { it.name }.orEmpty()
            flag("Receipts whose file is missing", attachments.filter { files[it.sha256]?.isFile != true }.map { it.id })
            flag(
                "Receipts whose file has the wrong size",
                attachments.filter { a -> files[a.sha256]?.let { it.isFile && it.length() != a.size } == true }.map { it.id },
            )
            val known = attachments.map { it.sha256 }.toSet()
            flag("Receipt files with no receipt row", files.keys.filter { it !in known }.sorted())
        }

        flag("Broken references (PRAGMA foreign_key_check)", pragmaRows("PRAGMA foreign_key_check"))
        val integrity = pragmaRows("PRAGMA integrity_check")
        if (integrity != listOf("ok")) flag("File damaged (PRAGMA integrity_check)", integrity)

        return HealthReport(problems)
    }

    private inline fun <reified E> unknown(values: List<String>): List<String>
        where E : Enum<E>, E : Coded {
        val known = enumValues<E>().map { it.code }.toSet()
        return values.filter { it !in known }.distinct()
    }

    /** Each result row of a PRAGMA, its columns joined with "|". */
    private suspend fun pragmaRows(sql: String): List<String> =
        db.useReaderConnection { connection ->
            connection.usePrepared(sql) { st ->
                buildList {
                    while (st.step()) {
                        add((0 until st.getColumnCount()).joinToString("|") { i -> if (st.isNull(i)) "" else st.getText(i) })
                    }
                }
            }
        }
}
