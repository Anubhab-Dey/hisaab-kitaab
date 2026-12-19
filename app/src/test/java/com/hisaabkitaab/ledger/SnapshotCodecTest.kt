package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.TxnKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class SnapshotCodecTest {
    private val snapshot = TxnSnapshot(
        kind = TxnKind.SPEND,
        onDate = LocalDate.of(2026, 12, 14),
        atTime = LocalTime.of(19, 30),
        title = "Mall \"shopping\" ✓",
        note = null,
        deletedAt = null,
        tagIds = listOf(3, 9),
        personIds = listOf(30),
        lines = listOf(
            LineSnapshot(101, 1, -5_000_00, -5_000_00, "INR", "1", null, emptyList()),
            LineSnapshot(102, 10, 3_000_00, 3_000_00, "INR", "1", "mine", listOf(3)),
            LineSnapshot(103, 30, 2_000_00, 2_000_00, "INR", "1", null, emptyList()),
        ),
    )

    @Test fun roundTripsExactly() {
        assertEquals(snapshot, SnapshotCodec.decode(SnapshotCodec.encode(snapshot)))
        val binnedUndo = snapshot.copy(deletedAt = 1_766_000_000_000, undoes = 42, atTime = null)
        assertEquals(binnedUndo, SnapshotCodec.decode(SnapshotCodec.encode(binnedUndo)))
    }

    @Test fun formatIsVersionedAndUsesStoredCodes() {
        val json = SnapshotCodec.encode(snapshot)
        assertTrue(json, json.startsWith("{\"v\":1,\"kind\":\"spend\",\"on_date\":\"2026-12-14\",\"at_time\":\"19:30\""))
    }

    @Test fun refusesANewerVersion() {
        val newer = SnapshotCodec.encode(snapshot).replace("\"v\":1", "\"v\":2")
        try {
            SnapshotCodec.decode(newer)
            throw AssertionError("should refuse")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("newer"))
        }
    }

    @Test fun draftKeepsOnlyLineIdsThatStillExist() {
        val draft = snapshot.toDraft(keepLineIds = setOf(101, 103))
        assertEquals(listOf(101L, null, 103L), draft.lines.map { it.id })
        assertEquals(setOf(3L, 9L), draft.tagIds)
        assertEquals(setOf(30L), draft.withPersonIds)
        assertEquals(setOf(3L), draft.lines[1].tagIds)
    }

    @Test fun revisionActionCodesArePinned() {
        assertEquals(
            listOf("created", "edited", "binned", "restored", "undone"),
            RevisionAction.entries.map { it.code },
        )
    }
}
