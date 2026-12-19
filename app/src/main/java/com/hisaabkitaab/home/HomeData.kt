package com.hisaabkitaab.home

import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.PeriodKind
import com.hisaabkitaab.money.Periods
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import java.time.LocalDate

/**
 * Reads and writes the Home layout in the `home_card` table. Takes the database as a flow, like
 * [com.hisaabkitaab.settings.SettingsStore], so a restored backup's layout shows at once.
 *
 * The layout is not money, so it does not go through the ledger writer; this is its one writer.
 */
class HomeLayoutStore(private val database: Flow<AppDatabase>, private val db: () -> AppDatabase) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val layout: Flow<HomeLayout> = database
        .flatMapLatest { it.homeDao().observeAll() }
        .map { HomeLayout.fromRows(it) }
        .distinctUntilChanged()

    suspend fun current(): HomeLayout = HomeLayout.fromRows(db().homeDao().all())

    /** Stores [layout] whole, replacing the rows that were there, in one write. */
    suspend fun save(layout: HomeLayout) {
        val d = db()
        d.withWriteTransaction {
            d.homeDao().deleteAll()
            d.homeDao().insert(layout.toRows())
        }
    }
}

/** What Home reads and changes. The app's implementation is [AppHomeData]. */
interface HomeData {
    fun overview(today: LocalDate, calendar: CalendarPrefs): Flow<HomeOverview>
    fun layout(): Flow<HomeLayout>
    suspend fun saveLayout(layout: HomeLayout)
}

/**
 * Home from whichever database is open now: the layout, this month's sums, and the accounts
 * and people as their own screens read them (so Home and those screens never disagree).
 */
class AppHomeData(
    private val db: () -> AppDatabase,
    private val databases: Flow<AppDatabase>,
    private val manage: ManageData,
) : HomeData {
    private val store = HomeLayoutStore(databases, db)

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun month(today: LocalDate, calendar: CalendarPrefs): Flow<MonthSummary> =
        databases.flatMapLatest { d ->
            d.invalidationTracker.createFlow(*TABLES).mapLatest {
                val period = Periods.containing(today, PeriodKind.MONTH, calendar)
                val totals = LedgerQueries(d).categoryTotals(period)
                val categories = AppEntryData({ d }, databases, null).choices().buckets
                MonthSummary.of(period, totals, categories)
            }
        }

    override fun overview(today: LocalDate, calendar: CalendarPrefs): Flow<HomeOverview> =
        combine(store.layout, month(today, calendar), manage.accounts(), manage.people()) { layout, month, accounts, people ->
            HomeOverview(layout, month, accounts, people)
        }

    override fun layout(): Flow<HomeLayout> = store.layout

    override suspend fun saveLayout(layout: HomeLayout) = store.save(layout)

    companion object {
        /** Tables whose changes can change the month's sums. */
        val TABLES = arrayOf("txn", "line", "bucket", "account", "category", "txn_link", "private_shown")
    }
}
