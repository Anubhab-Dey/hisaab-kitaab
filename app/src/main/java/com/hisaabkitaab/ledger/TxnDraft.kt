package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.TxnKind
import java.time.LocalDate
import java.time.LocalTime

/**
 * A transaction as a screen describes it, before the ledger checks and saves it.
 *
 * Amounts are INR paise: positive when money goes into the bucket, negative when it leaves.
 * Lines must add up to zero.
 */
data class TxnDraft(
    val kind: TxnKind,
    val onDate: LocalDate,
    val lines: List<LineDraft>,
    val atTime: LocalTime? = null,
    val title: String? = null,
    val note: String? = null,
    /** Tags on the whole transaction. */
    val tagIds: Set<Long> = emptySet(),
    /** People who were part of it even when no money is owed ("dinner with Kaushik"). */
    val withPersonIds: Set<Long> = emptySet(),
)

/**
 * One line of a [TxnDraft]. When editing, [id] names the existing line this one replaces, so
 * the line keeps its id (later phases tie settlements to line ids). A null [id] is a new line.
 */
data class LineDraft(
    val bucketId: Long,
    val amount: Long,
    val note: String? = null,
    val tagIds: Set<Long> = emptySet(),
    val id: Long? = null,
)
