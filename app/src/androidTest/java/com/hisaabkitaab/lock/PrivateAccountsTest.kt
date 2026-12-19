package com.hisaabkitaab.lock

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.AccountSave
import com.hisaabkitaab.ledger.LedgerException
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.ledger.LedgerQueries
import com.hisaabkitaab.ledger.SearchQuery
import com.hisaabkitaab.ledger.assertFailsWith
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.txns.AppTxnData
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Private accounts (thread 9, decision 0012): hidden from lists, search, totals and detail until
 * shown, back again when hidden; hidden again whenever the database opens; never private without a PIN.
 */
@RunWith(AndroidJUnit4::class)
class PrivateAccountsTest {
    private lateinit var f: LedgerFixture
    private lateinit var backend: DbLockBackend

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        backend = DbLockBackend(MutableStateFlow(f.db))
    }

    @After fun close() = f.close()

    @Test fun hiddenEverywhereUntilShownAndHiddenAgainAfter() = runTest {
        with(f) {
            val open = ledger.create(draft(TxnKind.SPEND, card to -100_00, food to 100_00))
            val secretSpend = ledger.create(draft(TxnKind.SPEND, secret to -70_00, food to 70_00))
            val binned = ledger.create(draft(TxnKind.SPEND, secret to -5_00, food to 5_00))
            ledger.moveToBin(binned)
            val q = LedgerQueries(db)
            val manage = AppManageData({ db }, flowOf(db), clock)

            assertFalse(backend.privateShown.first())
            assertEquals(listOf(open), q.search(SearchQuery()).map { it.txn.id })
            assertTrue(q.search(SearchQuery(includeBin = true)).none { it.txn.id == binned })
            assertEquals(100_00L, q.balances()[food])
            assertFalse(manage.accounts().first().groups.flatMap { it.items }.any { it.id == secret })
            assertNull(AppTxnData.readDetail(db, secretSpend, clock))

            backend.showPrivate()
            assertTrue(backend.privateShown.first())
            assertEquals(setOf(open, secretSpend), q.search(SearchQuery()).map { it.txn.id }.toSet())
            assertTrue(q.search(SearchQuery(includeBin = true)).any { it.txn.id == binned })
            assertEquals(170_00L, q.balances()[food])
            val locker = manage.accounts().first().groups.flatMap { it.items }.single { it.id == secret }
            assertTrue(locker.isPrivate)
            assertEquals("Bank · private", locker.subtitle)
            assertNotNull(AppTxnData.readDetail(db, secretSpend, clock))

            backend.hidePrivate()
            assertEquals(listOf(open), q.search(SearchQuery()).map { it.txn.id })
            assertEquals(100_00L, q.balances()[food])
        }
    }

    /** The lists on screen follow the switch by themselves, without being asked again. */
    @Test fun openListsFollowTheSwitch() = runBlocking {
        val manage = AppManageData({ f.db }, flowOf(f.db), f.clock)
        val seen = Channel<List<String>>(Channel.UNLIMITED)
        val watching = launch { manage.accounts().collect { o -> seen.send(o.groups.flatMap { it.items }.map { it.name }) } }
        withTimeout(5_000) {
            assertFalse("Private savings" in seen.receive())
            backend.showPrivate()
            while ("Private savings" !in seen.receive()) Unit
            backend.hidePrivate()
            while ("Private savings" in seen.receive()) Unit
        }
        watching.cancel()
    }

    @Test fun everyOpenOfTheDatabaseStartsHidden() = runTest {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(ctx.cacheDir, "private-reopen.db").also { it.delete() }
        var db = AppDatabase.build(ctx, f.clock, name = file.absolutePath)
        db.privacyDao().show()
        assertTrue(db.privacyDao().isShown())
        db.close()
        db = AppDatabase.build(ctx, f.clock, name = file.absolutePath)
        assertFalse(db.privacyDao().isShown())
        db.close()
        ctx.deleteDatabase(file.absolutePath)
    }

    @Test fun anAccountCanBeMadePrivateOnlyWithAPin() = runTest {
        val save = AccountSave(id = f.bank, name = "SBI savings", type = AccountType.BANK, isPrivate = true)
        val e = assertFailsWith<LedgerException> { f.ledger.saveAccount(save) }
        assertTrue(e.message!!.contains("Set a PIN"))
        assertEquals(1, backend.privateAccountCount()) // only the fixture's own

        backend.setPinHash(PinHash.create("4821", rounds = 1_000), firstTime = true)
        f.ledger.saveAccount(save)
        assertEquals(2, backend.privateAccountCount())
        // Saving other details leaves privacy alone.
        f.ledger.saveAccount(save.copy(name = "SBI", isPrivate = null))
        assertEquals(2, backend.privateAccountCount())
        f.ledger.saveAccount(save.copy(isPrivate = false))
        assertEquals(1, backend.privateAccountCount())
        val created = f.ledger.saveAccount(AccountSave(name = "Locker", type = AccountType.BANK, isPrivate = true))
        assertTrue(created > 0)
        assertEquals(2, backend.privateAccountCount())
    }

    @Test fun thePinStaysWhileAnyAccountIsPrivate() = runTest {
        backend.setPinHash(PinHash.create("4821", rounds = 1_000), firstTime = true)
        assertTrue(backend.current().locksApp)
        assertFalse(backend.removePinIfNoPrivate())
        assertTrue(backend.current().hasPin)
        f.ledger.saveAccount(AccountSave(id = f.secret, name = "Private savings", type = AccountType.BANK, isPrivate = false))
        assertTrue(backend.removePinIfNoPrivate())
        assertFalse(backend.current().hasPin)
    }
}
