package com.hisaabkitaab.txns

import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.HistoryEntry
import com.hisaabkitaab.ledger.LineSnapshot
import com.hisaabkitaab.ledger.RevisionAction
import com.hisaabkitaab.ledger.TxnSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class TxnHistoryTest {
    private val names = mapOf(1L to "HDFC", 2L to "Food", 3L to "Travel", 4L to "Kaushik")
    private val tags = mapOf(9L to "Goa trip")
    private val words = HistoryWords({ names[it] ?: "?" }, { tags[it] ?: "?" }, { "₹" + it / 100 })

    private fun snap(
        amount: Long = 500_00, category: Long = 2, date: LocalDate = LocalDate.of(2026, 12, 3),
        title: String? = null, note: String? = null, tags: List<Long> = emptyList(), people: List<Long> = emptyList(),
        deletedAt: Long? = null, kind: TxnKind = TxnKind.SPEND,
    ) = TxnSnapshot(
        kind, date, null, title, note, deletedAt, tags, people,
        listOf(
            LineSnapshot(1, 1, -amount, -amount, "INR", "1", null, emptyList()),
            LineSnapshot(2, category, amount, amount, "INR", "1", null, emptyList()),
        ),
    )

    @Test fun describesEachChangeInPlainWords() {
        val before = snap()
        val after = snap(amount = 650_00, date = LocalDate.of(2026, 12, 4), title = "Lunch", tags = listOf(9), people = listOf(4))
        assertEquals(
            listOf(
                "Date: 3 Dec 2026 → 4 Dec 2026",
                "Title added: Lunch",
                "Amount: ₹500 → ₹650",
                "Tag: added Goa trip",
                "With: added Kaushik",
            ),
            words.changes(before, after),
        )
    }

    @Test fun movingToAnotherCategoryNamesBoth() {
        assertEquals(listOf("Travel added (₹500)", "Food taken off"), words.changes(snap(), snap(category = 3)).sorted().reversed())
        assertEquals(listOf("Note: a → b"), words.changes(snap(note = "a"), snap(note = "b")))
        assertEquals(listOf("Title removed"), words.changes(snap(title = "x"), snap()))
        assertEquals(listOf("Kind: Spent → Refund"), words.changes(snap(), snap(kind = TxnKind.REFUND)))
    }

    @Test fun historyIsNewestFirstWithTitles() {
        val entries = listOf(
            HistoryEntry(1, 10, RevisionAction.CREATED, snap()),
            HistoryEntry(2, 20, RevisionAction.EDITED, snap(amount = 600_00)),
            HistoryEntry(3, 30, RevisionAction.BINNED, snap(amount = 600_00, deletedAt = 30)),
            HistoryEntry(4, 40, RevisionAction.RESTORED, snap(amount = 600_00)),
            HistoryEntry(5, 50, RevisionAction.UNDONE, snap(amount = 600_00, deletedAt = 30)),
            HistoryEntry(6, 60, null, snap(amount = 600_00, deletedAt = 30)),
        )
        val lines = words.describe(entries.shuffled())
        assertEquals(listOf(6L, 5L, 4L, 3L, 2L, 1L), lines.map { it.revisionId })
        assertEquals(
            listOf("Changed", "Undid a change", "Brought back from the bin", "Moved to the bin", "Changed", "Added"),
            lines.map { it.title },
        )
        assertEquals(listOf("Amount: ₹500 → ₹600"), lines[4].changes)
        assertEquals(emptyList<String>(), lines[5].changes)
        assertEquals(emptyList<String>(), lines[2].changes) // the bin is told by the title alone
    }
}
