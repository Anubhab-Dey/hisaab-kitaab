package com.hisaabkitaab.ledger

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** Thread 7's writes: saving accounts and people with their opening balance, renaming, icons. No amount moves. */
@RunWith(AndroidJUnit4::class)
class BucketEditTest {
    private lateinit var f: LedgerFixture
    private val dec1 = LocalDate.of(2026, 12, 1)

    @Before fun setUp() = runBlocking { f = LedgerFixture().seedBuckets(); Unit }
    @After fun tearDown() = f.close()

    private suspend fun balance(id: Long) = LedgerQueries(f.db).balances(unlocked = true)[id] ?: 0L

    @Test fun aNewAccountAndItsOpeningBalanceSaveTogether() = runBlocking<Unit> {
        val id = f.ledger.saveAccount(AccountSave(name = " Axis ", type = AccountType.BANK, last4 = "1234", opening = OpeningChange(5000_00, dec1)))
        assertEquals("Axis", f.dao.bucket(id)!!.name)
        assertEquals("1234", f.dao.account(id)!!.last4)
        assertEquals(5000_00L, balance(id))
        assertEquals(-5000_00L, balance(f.opening)) // the opening bookkeeping bucket took the other side
        HealthCheck(f.db).run().let { assertTrue(it.toString(), it.isHealthy) }
    }

    @Test fun aRefusedOpeningLeavesNoAccountBehind() = runBlocking<Unit> {
        val before = f.count("bucket")
        assertFailsWith<LedgerException> {
            f.ledger.saveAccount(AccountSave(name = "Bad", type = AccountType.CARD, last4 = "12a4"))
        }
        assertEquals(before, f.count("bucket"))
    }

    @Test fun editingAnAccountKeepsEveryLineAndItsPrivacy() = runBlocking<Unit> {
        f.ledger.create(f.draft(TxnKind.SPEND, f.card to -300_00, f.food to 300_00))
        val lines = f.count("line")
        f.ledger.saveAccount(AccountSave(f.card, "HDFC Regalia", AccountType.CARD, inNetWorth = false, last4 = "9999", note = " main card "))
        val a = f.dao.account(f.card)!!
        assertEquals("HDFC Regalia", f.dao.bucket(f.card)!!.name)
        assertEquals(false, a.inNetWorth)
        assertEquals("9999", a.last4)
        assertEquals("main card", a.note)
        assertEquals(lines, f.count("line"))
        assertEquals(-300_00L, balance(f.card))
        f.ledger.saveAccount(AccountSave(f.secret, "Still private", AccountType.BANK))
        assertTrue(f.dao.account(f.secret)!!.isPrivate)
    }

    @Test fun theOpeningBalanceChangesInPlaceAndZeroRemovesIt() = runBlocking<Unit> {
        f.ledger.saveAccount(AccountSave(f.bank, "SBI savings", AccountType.BANK, opening = OpeningChange(1000_00, dec1)))
        f.ledger.saveAccount(AccountSave(f.bank, "SBI savings", AccountType.BANK, opening = OpeningChange(1500_00, dec1.plusDays(2))))
        assertEquals(1500_00L, balance(f.bank))
        assertEquals(1L, f.count("txn WHERE kind = 'opening' AND deleted_at IS NULL"))
        f.ledger.saveAccount(AccountSave(f.bank, "SBI savings", AccountType.BANK, opening = OpeningChange(0, dec1)))
        assertEquals(0L, balance(f.bank))
    }

    @Test fun aPersonSavesWithWhatWasOwedBeforeTheApp() = runBlocking<Unit> {
        val id = f.ledger.savePerson(PersonSave(name = "Riya", note = "school", opening = OpeningChange(-200_00, dec1)))
        assertEquals(-200_00L, balance(id))
        f.ledger.savePerson(PersonSave(id, "Riya S", null))
        assertEquals("Riya S", f.dao.bucket(id)!!.name)
        assertEquals(-200_00L, balance(id))
        assertFailsWith<LedgerException> { f.ledger.savePerson(PersonSave(f.bank, "Not a person")) }
        assertFailsWith<LedgerException> { f.ledger.saveAccount(AccountSave(f.kaushik, "Not an account", AccountType.CASH)) }
    }

    @Test fun aCategoryGetsANameIconAndColourButKeepsItsPlace() = runBlocking<Unit> {
        f.ledger.updateCategory(f.transport, "Cabs", "transport", "sky")
        val c = f.dao.category(f.transport)!!
        assertEquals("Cabs", f.dao.bucket(f.transport)!!.name)
        assertEquals("transport", c.icon)
        assertEquals("sky", c.colour)
        assertTrue(c.parentId != null)
        f.ledger.updateCategory(f.transport, "Cabs", " ", null)
        assertNull(f.dao.category(f.transport)!!.icon)
        assertFailsWith<LedgerException> { f.ledger.updateCategory(f.cash, "Not a category", null, null) }
        assertFailsWith<LedgerException> { f.ledger.updateCategory(f.food, "  ", null, null) }
    }

    @Test fun tagNamesStayUnique() = runBlocking<Unit> {
        val trip = f.ledger.createTag("Goa trip")
        val work = f.ledger.createTag("Work")
        f.ledger.renameTag(trip, "Goa 2026")
        assertEquals("Goa 2026", f.db.operationsDao().tag(trip)!!.name)
        f.ledger.renameTag(trip, "goa 2026") // its own name in other letters is fine
        assertFailsWith<LedgerException> { f.ledger.renameTag(work, "GOA 2026") }
    }
}
