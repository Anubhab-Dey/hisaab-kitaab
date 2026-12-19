package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.Converters
import com.hisaabkitaab.data.db.MergeKind
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.data.db.TxnLinkKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

/**
 * Pins every word the database stores. If this test has to change, stored data would change
 * meaning: that needs a migration and a note in docs/decisions/, never just an edit here.
 * Adding a new value is fine (add it to the expected list).
 */
class StoredCodesTest {
    private fun codes(values: Array<out Coded>) = values.map { it.code }

    @Test fun bucketKinds() =
        assertEquals(listOf("account", "person", "category", "system"), codes(BucketKind.entries.toTypedArray()))

    @Test fun accountTypes() = assertEquals(
        listOf("bank", "cash", "card", "wallet", "loan", "investment", "deposit"),
        codes(AccountType.entries.toTypedArray()),
    )

    @Test fun categoryDirections() =
        assertEquals(listOf("spending", "income"), codes(CategoryDirection.entries.toTypedArray()))

    @Test fun systemRoles() =
        assertEquals(listOf("opening", "adjustment", "value_change"), codes(SystemRole.entries.toTypedArray()))

    @Test fun txnKinds() = assertEquals(
        listOf("spend", "income", "transfer", "repayment", "refund", "opening", "adjustment"),
        codes(TxnKind.entries.toTypedArray()),
    )

    @Test fun linkKinds() = assertEquals(listOf("refund_of", "related"), codes(TxnLinkKind.entries.toTypedArray()))

    @Test fun mergeKinds() = assertEquals(listOf("category", "tag", "person"), codes(MergeKind.entries.toTypedArray()))

    @Test fun converterRoundTrips() {
        for (k in TxnKind.entries) assertEquals(k, Converters.textToTxnKind(Converters.txnKindToText(k)))
        for (k in AccountType.entries) assertEquals(k, Converters.textToAccountType(Converters.accountTypeToText(k)))
        assertEquals("2026-12-14", Converters.dateToText(LocalDate.of(2026, 12, 14)))
        assertEquals(LocalDate.of(2024, 2, 29), Converters.textToDate("2024-02-29"))
        assertEquals("09:05", Converters.timeToText(LocalTime.of(9, 5, 59)))
        assertEquals(LocalTime.of(23, 59), Converters.textToTime("23:59"))
        assertNull(Converters.dateToText(null))
        assertNull(Converters.textToTime(null))
    }

    @Test fun unknownStoredWordIsAClearError() {
        val e = assertThrows(IllegalStateException::class.java) { Converters.textToTxnKind("instalment") }
        assertEquals(true, e.message!!.contains("instalment"))
    }
}
