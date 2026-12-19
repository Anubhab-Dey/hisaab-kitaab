package com.hisaabkitaab.txns

import com.hisaabkitaab.ledger.HistoryEntry
import com.hisaabkitaab.ledger.RevisionAction
import com.hisaabkitaab.ledger.TxnSnapshot
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One entry of the edit history as the detail screen shows it. */
data class HistoryLine(val revisionId: Long, val at: Long, val title: String, val changes: List<String>)

/**
 * Turns stored revisions into plain sentences: what happened and, for edits and undos, what
 * changed from the state before. Pure, so every wording is tested on the JVM.
 */
class HistoryWords(
    private val bucketName: (Long) -> String,
    private val tagName: (Long) -> String,
    private val money: (Long) -> String,
) {
    /** Newest first. */
    fun describe(entries: List<HistoryEntry>): List<HistoryLine> {
        val sorted = entries.sortedBy { it.revisionId }
        return sorted.mapIndexed { i, e ->
            val before = sorted.getOrNull(i - 1)?.snapshot
            HistoryLine(e.revisionId, e.at, title(e.action), if (before == null) emptyList() else changes(before, e.snapshot))
        }.reversed()
    }

    fun title(action: RevisionAction?): String = when (action) {
        RevisionAction.CREATED -> "Added"
        RevisionAction.EDITED -> "Changed"
        RevisionAction.BINNED -> "Moved to the bin"
        RevisionAction.RESTORED -> "Brought back from the bin"
        RevisionAction.UNDONE -> "Undid a change"
        null -> "Changed"
    }

    /** What differs between two states, one sentence per change. Bin state is told by the title. */
    fun changes(before: TxnSnapshot, after: TxnSnapshot): List<String> {
        val out = mutableListOf<String>()
        if (before.kind != after.kind) out += "Kind: ${kindLabel(before.kind)} → ${kindLabel(after.kind)}"
        if (before.onDate != after.onDate) out += "Date: ${DAY.format(before.onDate)} → ${DAY.format(after.onDate)}"
        if (before.atTime != after.atTime) {
            out += "Time: ${before.atTime?.format(TIME) ?: "none"} → ${after.atTime?.format(TIME) ?: "none"}"
        }
        text("Title", before.title, after.title)?.let { out += it }
        text("Note", before.note, after.note)?.let { out += it }
        val sizeBefore = size(before)
        val sizeAfter = size(after)
        if (sizeBefore != sizeAfter) out += "Amount: ${money(sizeBefore)} → ${money(sizeAfter)}"

        val was = perBucket(before)
        val now = perBucket(after)
        for (id in (was.keys + now.keys).distinct()) {
            val a = was[id]
            val b = now[id]
            when {
                a == null && b != null -> out += "${bucketName(id)} added (${money(kotlin.math.abs(b))})"
                a != null && b == null -> out += "${bucketName(id)} taken off"
                a != null && b != null && a != b && sizeBefore == sizeAfter ->
                    out += "${bucketName(id)}: ${money(kotlin.math.abs(a))} → ${money(kotlin.math.abs(b))}"
            }
        }
        listChange("Tag", tags(before), tags(after), tagName)?.let { out += it }
        listChange("With", before.personIds.toSet(), after.personIds.toSet(), bucketName)?.let { out += it }
        return out
    }

    private fun text(label: String, a: String?, b: String?): String? = when {
        a == b -> null
        a == null -> "$label added: $b"
        b == null -> "$label removed"
        else -> "$label: $a → $b"
    }

    private fun listChange(label: String, a: Set<Long>, b: Set<Long>, name: (Long) -> String): String? {
        val added = (b - a).map(name).sorted()
        val removed = (a - b).map(name).sorted()
        if (added.isEmpty() && removed.isEmpty()) return null
        val parts = mutableListOf<String>()
        if (added.isNotEmpty()) parts += "added " + added.joinToString(", ")
        if (removed.isNotEmpty()) parts += "removed " + removed.joinToString(", ")
        return "$label: " + parts.joinToString("; ")
    }

    private fun size(s: TxnSnapshot) = s.lines.filter { it.amount > 0 }.sumOf { it.amount }

    /** Net amount per bucket, keeping the order the lines are in. */
    private fun perBucket(s: TxnSnapshot): Map<Long, Long> {
        val out = linkedMapOf<Long, Long>()
        s.lines.forEach { out[it.bucketId] = (out[it.bucketId] ?: 0L) + it.amount }
        return out
    }

    private fun tags(s: TxnSnapshot): Set<Long> = (s.tagIds + s.lines.flatMap { it.tagIds }).toSet()

    private companion object {
        val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
        val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    }
}
