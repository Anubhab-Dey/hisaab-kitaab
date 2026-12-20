package com.hisaabkitaab.ledger

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.backup.DataFixture
import com.hisaabkitaab.backup.SampleData
import com.hisaabkitaab.home.AppHomeData
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.txns.TxnFilter
import com.hisaabkitaab.ui.txns.TXN_PAGE
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.OutputStream
import java.time.LocalDate

/**
 * The 10,000-transaction speed check (phase 1 plan, thread 10). Fills a real on-disk database with
 * 10,000 transactions the way the app writes them (plus edits, the bin, merges and receipts), then
 * times what each screen reads when it opens. Budgets are for the slow CI emulator, so a pass on
 * a phone is far quicker; they are there to catch a read that grows with the whole ledger.
 * Timings go to logcat under the tag "HkScale", which the Build workflow prints.
 */
@RunWith(AndroidJUnit4::class)
class ScaleTest {
    private lateinit var f: DataFixture
    private val today = LocalDate.of(2026, 12, 19)
    private val cal = CalendarPrefs()
    private val timings = mutableListOf<String>()

    @Before fun setUp() = runBlocking {
        f = DataFixture("scale").open()
        val ms = timed { SampleData.populate(f, seed = 10_000, transactions = 10_000) }
        note("fill 10,000 transactions", ms)
    }

    @After fun tearDown() {
        Log.i(TAG, timings.joinToString("\n"))
        f.close()
    }

    private inline fun timed(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    private fun note(what: String, ms: Long) { timings += "$what: $ms ms" }

    /** Runs [read] once to warm up (as a screen reopened would), then times the second run. */
    private suspend fun check(what: String, budgetMs: Long, read: suspend () -> Unit) {
        read()
        val start = System.nanoTime()
        read()
        val ms = (System.nanoTime() - start) / 1_000_000
        note(what, ms)
        assertTrue("$what took $ms ms (budget $budgetMs ms). All: $timings", ms <= budgetMs)
    }

    @Test fun everyScreenOpensQuicklyWithTenThousandTransactions() = runBlocking<Unit> {
        val db = { f.data.db }
        val dbs = f.data.database
        val manage = AppManageData(db, dbs, f.clock)
        val txns = AppTxnData(db, dbs, f.clock)
        val home = AppHomeData(db, dbs, manage)

        check("Home", 2_000) { home.overview(today, cal).first() }
        check("Transactions, first page", 2_000) { txns.list(TxnFilter(), cal, today, TXN_PAGE).first() }
        check("Search \"swiggy\"", 2_000) { txns.list(TxnFilter(text = "swiggy"), cal, today, TXN_PAGE).first() }
        check("Accounts", 2_000) { manage.accounts().first() }
        val busiest = manage.accounts().first().groups.flatMap { it.items }.first()
        check("Account page (${busiest.name})", 2_000) { manage.account(busiest.id, TXN_PAGE).first() }
        check("People", 2_000) { manage.people().first() }
        check("Balances", 1_000) { LedgerQueries(f.data.db).balances() }
        check("Health check", 10_000) { HealthCheck(f.data.db, f.paths.receipts).run() }
        check("Backup", 20_000) { f.data.backup(Discard) }
    }

    /** Counts nothing and keeps nothing: the backup is timed, not stored. */
    private object Discard : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private companion object {
        const val TAG = "HkScale"
    }
}
