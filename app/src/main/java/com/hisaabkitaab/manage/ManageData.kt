package com.hisaabkitaab.manage

import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.entry.ChoiceKind
import com.hisaabkitaab.entry.EntryChoices
import com.hisaabkitaab.ledger.AccountSave
import com.hisaabkitaab.ledger.Ledger
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.ledger.Organiser
import com.hisaabkitaab.ledger.PersonSave
import com.hisaabkitaab.ledger.ReconcileResult
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import com.hisaabkitaab.txns.AppTxnData
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapLatest
import java.time.Clock
import java.time.LocalDate

/**
 * What the Accounts, Categories and tags, and People screens read and change. The app's
 * implementation is [AppManageData]; the shell's own tests run without one.
 *
 * Every change goes through the ledger writer ([Ledger]) or the organiser ([Organiser]); no
 * screen writes to the database. Merges and splits return a log id, so the screen can offer Undo.
 */
interface ManageData {
    fun accounts(): Flow<AccountsOverview>
    fun account(id: Long, limit: Int): Flow<AccountPage?>
    fun people(): Flow<PeopleOverview>
    fun person(id: Long, limit: Int): Flow<PersonPage?>
    fun categories(today: LocalDate, calendar: CalendarPrefs): Flow<CategoriesOverview>
    fun category(id: Long, today: LocalDate, calendar: CalendarPrefs): Flow<CategoryPage?>
    fun tag(id: Long): Flow<TagPage?>

    /** A category's own lines, or a tag's transactions, to choose some to move. */
    fun categoryLines(id: Long): Flow<List<PickRow>>
    fun tagTxns(id: Long): Flow<List<PickRow>>

    suspend fun choices(): EntryChoices

    /** What the app thinks the account held at the end of [onDate], for the balance check. */
    suspend fun balanceAsOf(accountId: Long, onDate: LocalDate): Long

    suspend fun saveAccount(save: AccountSave): Long
    suspend fun savePerson(save: PersonSave): Long
    suspend fun reconcile(accountId: Long, onDate: LocalDate, realBalance: Long): ReconcileResult

    suspend fun createCategory(name: String, direction: CategoryDirection, parentId: Long?, icon: String?, colour: String?): Long
    suspend fun updateCategory(id: Long, name: String, icon: String?, colour: String?)
    suspend fun moveCategory(id: Long, parentId: Long?)
    suspend fun createTag(name: String): Long
    suspend fun renameTag(id: Long, name: String)

    suspend fun archive(bucketId: Long)
    suspend fun unarchive(bucketId: Long)
    suspend fun archiveTag(tagId: Long)
    suspend fun unarchiveTag(tagId: Long)
    suspend fun deleteUnused(bucketId: Long)
    suspend fun deleteUnusedTag(tagId: Long)

    /** Each returns the log id that [undoMerge] takes. */
    suspend fun merge(fromId: Long, intoId: Long): Long
    suspend fun mergeTags(fromId: Long, intoId: Long): Long
    suspend fun splitCategory(fromId: Long, lineIds: Collection<Long>, intoId: Long): Long
    suspend fun splitTag(fromId: Long, txnIds: Collection<Long>, intoId: Long): Long
    suspend fun undoMerge(logId: Long)
}

/** The screens' data from whichever database is open now (a restore replaces it). */
class AppManageData(
    private val db: () -> AppDatabase,
    private val databases: Flow<AppDatabase>,
    private val clock: Clock = Clock.systemUTC(),
) : ManageData {
    private fun ledger() = Ledger(db(), clock)
    private fun organiser() = Organiser(db(), clock)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> watch(read: suspend (AppDatabase) -> T): Flow<T> =
        databases.flatMapLatest { d -> d.invalidationTracker.createFlow(*TABLES).mapLatest { read(d) } }

    // --- Reads ------------------------------------------------------------------------------

    override fun accounts(): Flow<AccountsOverview> = watch { d -> AccountsOverview.of(accountItems(d)) }

    override fun account(id: Long, limit: Int): Flow<AccountPage?> = watch { d ->
        val item = accountItems(d).firstOrNull { it.id == id } ?: return@watch null
        val (history, more) = history(d, id, limit)
        AccountPage(
            item = item,
            opening = opening(d, id),
            history = history,
            hasMore = more,
            lastCheck = d.operationsDao().reconciliations(id).firstOrNull(),
            canDelete = d.operationsDao().bucketUses(id) == 0L,
        )
    }

    override fun people(): Flow<PeopleOverview> = watch { d -> PeopleOverview.of(personItems(d)) }

    override fun person(id: Long, limit: Int): Flow<PersonPage?> = watch { d ->
        val item = personItems(d).firstOrNull { it.id == id } ?: return@watch null
        val (history, more) = history(d, id, limit)
        PersonPage(item, opening(d, id), history, more, d.operationsDao().bucketUses(id) == 0L)
    }

    override fun categories(today: LocalDate, calendar: CalendarPrefs): Flow<CategoriesOverview> = watch { d ->
        val choices = choicesOf(d)
        val totals = monthTotals(d, today, calendar)
        val counts = d.manageDao().tagCounts().associate { it.bucketId to it.total.toInt() }
        val tags = choices.tags.sortedBy { it.name.lowercase() }.map { TagItem(it, counts[it.id] ?: 0) }
        CategoriesOverview(
            spending = CategoryTree.flatten(choices.buckets, CategoryDirection.SPENDING, totals),
            income = CategoryTree.flatten(choices.buckets, CategoryDirection.INCOME, totals),
            archived = CategoryTree.flatten(choices.buckets, CategoryDirection.SPENDING, totals, archived = true) +
                CategoryTree.flatten(choices.buckets, CategoryDirection.INCOME, totals, archived = true),
            tags = tags.filter { !it.archived },
            archivedTags = tags.filter { it.archived },
        )
    }

    override fun category(id: Long, today: LocalDate, calendar: CalendarPrefs): Flow<CategoryPage?> = watch { d ->
        val choices = choicesOf(d)
        val me = choices[id]?.takeIf { it.kind == ChoiceKind.SPENDING || it.kind == ChoiceKind.INCOME } ?: return@watch null
        val direction = if (me.kind == ChoiceKind.INCOME) CategoryDirection.INCOME else CategoryDirection.SPENDING
        val sign = if (direction == CategoryDirection.INCOME) -1 else 1
        val sub = CategoryTree.subtree(choices.buckets, id)
        val counts = d.manageDao().txnCounts().associate { it.bucketId to it.total }
        CategoryPage(
            choice = me,
            direction = direction,
            label = choices.label(id),
            parent = me.parentId?.let { choices[it] },
            children = choices.buckets.filter { it.parentId == id }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() })),
            monthTotal = (monthTotals(d, today, calendar)[id] ?: 0L) * sign,
            // Transactions on it or anything under it. One transaction on two sub-categories counts twice; rare.
            txnCount = sub.sumOf { counts[it] ?: 0L }.toInt(),
            canDelete = d.operationsDao().bucketUses(id) == 0L,
        )
    }

    override fun tag(id: Long): Flow<TagPage?> = watch { d ->
        val tag = d.operationsDao().tag(id) ?: return@watch null
        val count = d.manageDao().tagCounts().firstOrNull { it.bucketId == id }?.total?.toInt() ?: 0
        TagPage(TagItem(tag, count), d.operationsDao().tagUses(id) == 0L)
    }

    override fun categoryLines(id: Long): Flow<List<PickRow>> = watch { d ->
        val lines = d.manageDao().categoryLines(id)
        val rows = AppTxnData.rows(d, lines.map { it.txnId }.distinct()).associateBy { it.id }
        lines.mapNotNull { l -> rows[l.txnId]?.let { PickRow(l.lineId, it, l.amount) } }
    }

    override fun tagTxns(id: Long): Flow<List<PickRow>> = watch { d ->
        AppTxnData.rows(d, d.manageDao().tagTxns(id)).map { PickRow(it.id, it, it.summary.size) }
    }

    override suspend fun choices(): EntryChoices = choicesOf(db())

    override suspend fun balanceAsOf(accountId: Long, onDate: LocalDate): Long =
        LedgerQueries(db()).balanceAsOf(accountId, onDate)

    // --- Writes -----------------------------------------------------------------------------

    override suspend fun saveAccount(save: AccountSave): Long = ledger().saveAccount(save)
    override suspend fun savePerson(save: PersonSave): Long = ledger().savePerson(save)
    override suspend fun reconcile(accountId: Long, onDate: LocalDate, realBalance: Long): ReconcileResult =
        ledger().reconcile(accountId, onDate, realBalance)

    override suspend fun createCategory(name: String, direction: CategoryDirection, parentId: Long?, icon: String?, colour: String?): Long =
        ledger().createCategory(name, direction, parentId, icon, colour)
    override suspend fun updateCategory(id: Long, name: String, icon: String?, colour: String?) =
        ledger().updateCategory(id, name, icon, colour)
    override suspend fun moveCategory(id: Long, parentId: Long?) = organiser().moveCategory(id, parentId)
    override suspend fun createTag(name: String): Long = ledger().createTag(name)
    override suspend fun renameTag(id: Long, name: String) = ledger().renameTag(id, name)

    override suspend fun archive(bucketId: Long) = organiser().archive(bucketId)
    override suspend fun unarchive(bucketId: Long) = organiser().unarchive(bucketId)
    override suspend fun archiveTag(tagId: Long) = organiser().archiveTag(tagId)
    override suspend fun unarchiveTag(tagId: Long) = organiser().unarchiveTag(tagId)
    override suspend fun deleteUnused(bucketId: Long) = organiser().deleteUnused(bucketId)
    override suspend fun deleteUnusedTag(tagId: Long) = organiser().deleteUnusedTag(tagId)

    override suspend fun merge(fromId: Long, intoId: Long): Long = organiser().mergeBuckets(fromId, intoId)
    override suspend fun mergeTags(fromId: Long, intoId: Long): Long = organiser().mergeTags(fromId, intoId)
    override suspend fun splitCategory(fromId: Long, lineIds: Collection<Long>, intoId: Long): Long =
        organiser().splitCategory(fromId, lineIds, intoId)
    override suspend fun splitTag(fromId: Long, txnIds: Collection<Long>, intoId: Long): Long =
        organiser().splitTag(fromId, txnIds, intoId)
    override suspend fun undoMerge(logId: Long) = organiser().undo(logId)

    // --- Helpers ----------------------------------------------------------------------------

    private suspend fun choicesOf(d: AppDatabase): EntryChoices = AppEntryData({ d }, databases, null, clock).choices()

    private suspend fun accountItems(d: AppDatabase): List<AccountItem> {
        val balances = LedgerQueries(d).balances()
        val counts = d.manageDao().txnCounts().associate { it.bucketId to it.total.toInt() }
        return d.manageDao().accounts().map { r ->
            AccountItem(
                id = r.id, name = r.name, type = r.type, inNetWorth = r.inNetWorth, last4 = r.last4, note = r.note,
                archived = r.archivedAt != null, balance = balances[r.id] ?: 0L, txnCount = counts[r.id] ?: 0,
                sortOrder = r.sortOrder, createdAt = r.createdAt, isPrivate = r.isPrivate,
            )
        }
    }

    private suspend fun personItems(d: AppDatabase): List<PersonItem> {
        val balances = LedgerQueries(d).balances()
        val money = d.manageDao().txnCounts().associate { it.bucketId to it.total.toInt() }
        val with = d.manageDao().withCounts().associate { it.bucketId to it.total.toInt() }
        return d.manageDao().people().map { r ->
            PersonItem(
                id = r.id, name = r.name, note = r.note, archived = r.archivedAt != null,
                balance = balances[r.id] ?: 0L,
                // A transaction can have both a line and a "with" mark; counting the larger is close enough for a row.
                txnCount = maxOf(money[r.id] ?: 0, with[r.id] ?: 0),
                sortOrder = r.sortOrder,
            )
        }
    }

    private suspend fun opening(d: AppDatabase, id: Long): OpeningInfo? =
        d.manageDao().opening(id)?.let { OpeningInfo(it.amount, it.onDate) }

    private suspend fun history(d: AppDatabase, bucketId: Long, limit: Int): Pair<List<HistoryRow>, Boolean> {
        val running = LedgerQueries(d).runningBalance(bucketId)
        val newest = running.rows.asReversed().take(limit).map { it.movement.txnId }
        val rows = AppTxnData.rows(d, newest).associateBy { it.id }
        return historyOf(running, rows, limit)
    }

    private suspend fun monthTotals(d: AppDatabase, today: LocalDate, calendar: CalendarPrefs): Map<Long, Long> =
        LedgerQueries(d).categoryTotals(Periods.containing(today, PeriodKind.MONTH, calendar), rollUp = true)

    companion object {
        /** Tables whose changes can change a list or a page here. */
        val TABLES = arrayOf(
            "txn", "line", "bucket", "account", "category", "person", "tag", "txn_tag", "line_tag", "txn_person",
            "reconciliation", "merge_log", "template_line", "private_shown",
        )
    }
}

