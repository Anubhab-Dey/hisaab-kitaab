package com.hisaabkitaab.manage

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.ledger.OpeningChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BucketFormsTest {
    private val today = LocalDate.of(2026, 12, 19)

    @Test fun openingAmountIsSignedByWhichWayItGoes() {
        assertEquals(0L, OpeningInput(date = today).signed)
        assertEquals(1500_00L, OpeningInput("1500", date = today).signed)
        assertEquals(-1500_50L, OpeningInput("1500.50", owed = true, date = today).signed)
        assertEquals(570_00L, OpeningInput("450+120", date = today).signed)
        // Half-finished sums read as far as they go, as in the add sheet.
        assertEquals(450_00L, OpeningInput("450+", date = today).signed)
    }

    @Test fun aNewCardStartsAsOwedUntilAnAmountIsTyped() {
        val f = AccountForm.forNew(today).withType(AccountType.CARD)
        assertTrue(f.opening.owed)
        val typed = f.copy(opening = f.opening.copy(text = "100", owed = false)).withType(AccountType.LOAN)
        assertEquals(false, typed.opening.owed) // what the person chose stays
    }

    @Test fun problemsAreNamedAndBlockSaving() {
        val f = AccountForm.forNew(today).copy(last4 = "12")
        assertEquals(listOf(BucketFormProblem.NO_NAME, BucketFormProblem.BAD_LAST4), f.problems())
        assertNull(f.toSave())
        // Cash has no card number, so stray digits do not matter and are not saved.
        val cash = f.copy(name = "Cash", type = AccountType.CASH)
        assertEquals(emptyList<BucketFormProblem>(), cash.problems())
        assertNull(cash.toSave()!!.last4)
    }

    @Test fun aNewAccountSavesItsOpeningOnlyWhenThereIsOne() {
        val none = AccountForm.forNew(today).copy(name = " SBI ").toSave()!!
        assertEquals("SBI", none.name)
        assertNull(none.opening)
        val some = AccountForm.forNew(today).copy(name = "SBI", opening = OpeningInput("2000", date = today)).toSave()!!
        assertEquals(OpeningChange(2000_00, today), some.opening)
    }

    @Test fun anEditTouchesTheOpeningOnlyWhenItOrItsDayChanged() {
        val item = AccountItem(7, "HDFC", AccountType.CARD, last4 = "4242")
        val info = OpeningInfo(-3000_00, LocalDate.of(2026, 12, 1))
        val form = AccountForm.of(item, info, today)
        assertEquals("3000", form.opening.text)
        assertTrue(form.opening.owed)
        assertNull(form.copy(name = "HDFC Regalia").toSave()!!.opening)
        assertEquals(OpeningChange(-3500_00, info.onDate), form.copy(opening = form.opening.copy(text = "3500")).toSave()!!.opening)
        assertEquals(OpeningChange(-3000_00, today), form.copy(opening = form.opening.copy(date = today)).toSave()!!.opening)
        // Clearing it removes it.
        assertEquals(OpeningChange(0, info.onDate), form.copy(opening = form.opening.copy(text = "")).toSave()!!.opening)
    }

    @Test fun formsSurviveBeingWrittenAsText() {
        val a = AccountForm(7, "HDFC", AccountType.CARD, "4242", "note", false, OpeningInput("12+3", true, today), -10, LocalDate.of(2026, 1, 2))
        assertEquals(a, AccountForm.decode(a.encode()))
        val p = PersonForm(3, "Kaushik", "college", OpeningInput("50", false, today), 0, null)
        assertEquals(p, PersonForm.decode(p.encode()))
        assertNull(AccountForm.decode("not json"))
        assertNull(PersonForm.decode(""))
    }

    @Test fun aPersonsOpeningIsPositiveWhenTheyOweYou() {
        val f = PersonForm.forNew(today, "Kaushik").copy(opening = OpeningInput("200", owed = false, date = today))
        assertEquals(200_00L, f.toSave()!!.opening!!.amount)
        val mine = f.copy(opening = f.opening.copy(owed = true))
        assertEquals(-200_00L, mine.toSave()!!.opening!!.amount)
        assertEquals(listOf(BucketFormProblem.NO_NAME), PersonForm.forNew(today).problems())
    }

    /** Privacy is sent only when it changed, so saving other details never touches it (thread 9). */
    @Test fun privacyIsSavedOnlyWhenItChangedAndSurvivesSaving() {
        val item = AccountItem(5, "Locker", AccountType.BANK, isPrivate = true)
        val f = AccountForm.of(item, null, today)
        assertNull(f.toSave()!!.isPrivate)
        assertEquals(false, f.copy(isPrivate = false).toSave()!!.isPrivate)
        assertEquals(f, AccountForm.decode(f.encode()))
        assertNull(AccountForm.forNew(today).copy(name = "Axis").toSave()!!.isPrivate)
        assertEquals(true, AccountForm.forNew(today).copy(name = "Axis", isPrivate = true).toSave()!!.isPrivate)
    }
}
