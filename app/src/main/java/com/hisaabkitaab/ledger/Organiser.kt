package com.hisaabkitaab.ledger

import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.BucketKind
import com.hisaabkitaab.data.db.CategoryDetail
import com.hisaabkitaab.data.db.LineTag
import com.hisaabkitaab.data.db.MergeKind
import com.hisaabkitaab.data.db.MergeLog
import com.hisaabkitaab.data.db.TemplateTag
import com.hisaabkitaab.data.db.TxnPerson
import com.hisaabkitaab.data.db.TxnTag
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.time.Clock

/**
 * Keeps categories, people and tags tidy without touching any amount: archive (hide) and bring
 * back, delete when never used, move a category under another, merge two into one, and split
 * some of one's history into another.
 *
 * Merges and splits are logged in merge_log with every row they moved, so they can be undone
 * exactly. Lines change bucket but never amount, so every transaction still balances and kind
 * rules still hold (a category only merges with one of the same direction).
 */
class Organiser(private val db: AppDatabase, private val clock: Clock = Clock.systemUTC()) {
    private val dao = db.ledgerDao()
    private val ops = db.operationsDao()

    // --- Archive (hide) -------------------------------------------------------------------

    /**
     * Hides a bucket from pickers; its history stays and still counts. Archiving a category
     * archives its sub-categories with it (at the same moment, so [unarchive] brings them back).
     */
    suspend fun archive(bucketId: Long): Unit = db.withWriteTransaction {
        val bucket = realBucket(bucketId)
        if (bucket.archivedAt != null) return@withWriteTransaction
        val ids = if (bucket.kind == BucketKind.CATEGORY) subtree(bucketId) else listOf(bucketId)
        val live = ops.buckets(ids).filter { it.archivedAt == null }.map { it.id }
        ops.setBucketsArchived(live, clock.millis())
    }

    /**
     * Brings a bucket back. For a category, also brings back the sub-categories archived with it
     * and any archived parents, so it is reachable again.
     */
    suspend fun unarchive(bucketId: Long): Unit = db.withWriteTransaction {
        val bucket = realBucket(bucketId)
        val at = bucket.archivedAt ?: return@withWriteTransaction
        val ids = mutableListOf(bucketId)
        if (bucket.kind == BucketKind.CATEGORY) {
            ids += ops.buckets(subtree(bucketId)).filter { it.archivedAt == at }.map { it.id }
            ids += ancestors(bucketId)
        }
        ops.setBucketsArchived(ids.distinct(), null)
    }

    suspend fun archiveTag(tagId: Long): Unit = db.withWriteTransaction {
        val tag = ops.tag(tagId) ?: refuse("Tag $tagId does not exist")
        if (tag.archivedAt == null) ops.setTagArchived(tagId, clock.millis())
    }

    suspend fun unarchiveTag(tagId: Long): Unit = db.withWriteTransaction {
        ops.tag(tagId) ?: refuse("Tag $tagId does not exist")
        ops.setTagArchived(tagId, null)
    }

    /** Deletes a bucket that nothing has ever used (a typo). Anything with history is archived instead. */
    suspend fun deleteUnused(bucketId: Long): Unit = db.withWriteTransaction {
        realBucket(bucketId)
        if (ops.bucketUses(bucketId) > 0) refuse("This is used, so it can only be archived")
        ops.deleteBucket(bucketId)
    }

    suspend fun deleteUnusedTag(tagId: Long): Unit = db.withWriteTransaction {
        ops.tag(tagId) ?: refuse("Tag $tagId does not exist")
        if (ops.tagUses(tagId) > 0) refuse("This tag is used, so it can only be archived")
        ops.deleteTag(tagId)
    }

    // --- Move -----------------------------------------------------------------------------

    /** Puts a category under [newParentId], or at the top level when null. */
    suspend fun moveCategory(categoryId: Long, newParentId: Long?): Unit = db.withWriteTransaction {
        val cat = dao.category(categoryId) ?: refuse("$categoryId is not a category")
        if (newParentId != null) {
            val parent = dao.category(newParentId) ?: refuse("$newParentId is not a category")
            if (newParentId in subtree(categoryId)) refuse("A category cannot go inside itself or its own sub-category")
            if (parent.direction != cat.direction) refuse("A sub-category must have its parent's direction")
            if (dao.bucket(newParentId)?.archivedAt != null) throw LedgerException(listOf(LedgerProblem.ArchivedBucket(newParentId)))
        }
        ops.setCategoryParent(listOf(categoryId), newParentId)
    }

    // --- Merge ----------------------------------------------------------------------------

    /**
     * Merges category or person [fromId] into [intoId]: every line, template line, "with" mark
     * and sub-category moves across, and [fromId] is archived. Returns the merge log id for
     * [undo].
     */
    suspend fun mergeBuckets(fromId: Long, intoId: Long): Long = db.withWriteTransaction {
        if (fromId == intoId) refuse("Cannot merge something into itself")
        val from = realBucket(fromId)
        val into = realBucket(intoId)
        if (from.kind != into.kind) refuse("Only two categories or two people can be merged")
        if (into.archivedAt != null) throw LedgerException(listOf(LedgerProblem.ArchivedBucket(intoId)))
        val kind = when (from.kind) {
            BucketKind.CATEGORY -> {
                if (dao.category(fromId)!!.direction != dao.category(intoId)!!.direction) {
                    refuse("A spending category and an income category cannot be merged")
                }
                if (intoId in subtree(fromId)) refuse("A category cannot be merged into its own sub-category")
                MergeKind.CATEGORY
            }
            BucketKind.PERSON -> MergeKind.PERSON
            else -> refuse("Only categories, people and tags can be merged")
        }

        val lines = ops.lineIdsInBucket(fromId)
        lines.chunked(CHUNK).forEach { ops.moveLines(it, intoId) }
        val templateLines = ops.templateLineIdsInBucket(fromId)
        templateLines.chunked(CHUNK).forEach { ops.moveTemplateLines(it, intoId) }
        val children = if (kind == MergeKind.CATEGORY) ops.childCategories(fromId) else emptyList()
        if (children.isNotEmpty()) ops.setCategoryParent(children, intoId)

        var people = Moved()
        if (kind == MergeKind.PERSON) {
            val txns = ops.txnIdsWithPerson(fromId)
            val already = ops.txnIdsWithPerson(intoId).toSet()
            people = Moved(txns.filter { it !in already }, txns.filter { it in already })
            if (txns.isNotEmpty()) ops.deleteTxnPeople(fromId, txns)
            if (people.moved.isNotEmpty()) ops.insertTxnPeople(people.moved.map { TxnPerson(it, intoId) })
        }
        val archived = from.archivedAt == null
        if (archived) ops.setBucketsArchived(listOf(fromId), clock.millis())

        log(
            kind, fromId, intoId,
            buildJsonObject {
                put("v", LOG_VERSION)
                put("action", "merge")
                put("archived", archived)
                put("lines", ids(lines))
                put("template_lines", ids(templateLines))
                put("children", ids(children))
                put("txn_people", people.json())
            },
        )
    }

    /** Merges tag [fromId] into [intoId] on transactions, lines and templates; archives [fromId]. */
    suspend fun mergeTags(fromId: Long, intoId: Long): Long = db.withWriteTransaction {
        if (fromId == intoId) refuse("Cannot merge a tag into itself")
        val from = ops.tag(fromId) ?: refuse("Tag $fromId does not exist")
        val into = ops.tag(intoId) ?: refuse("Tag $intoId does not exist")
        if (into.archivedAt != null) throw LedgerException(listOf(LedgerProblem.ArchivedTag(intoId)))
        val txnTags = moveTxnTags(fromId, intoId, ops.txnIdsWithTag(fromId))
        val lineTags = moveLineTags(fromId, intoId, ops.lineIdsWithTag(fromId))
        val templateTags = moveTemplateTags(fromId, intoId, ops.templateIdsWithTag(fromId))
        val archived = from.archivedAt == null
        if (archived) ops.setTagArchived(fromId, clock.millis())
        log(
            MergeKind.TAG, fromId, intoId,
            buildJsonObject {
                put("v", LOG_VERSION)
                put("action", "merge")
                put("archived", archived)
                put("txn_tags", txnTags.json())
                put("line_tags", lineTags.json())
                put("template_tags", templateTags.json())
            },
        )
    }

    // --- Split ----------------------------------------------------------------------------

    /**
     * Moves some of a category's lines ([lineIds]) to another category of the same direction,
     * e.g. splitting "Food" into "Groceries" and "Eating out". Returns the log id for [undo].
     */
    suspend fun splitCategory(fromId: Long, lineIds: Collection<Long>, intoId: Long): Long = db.withWriteTransaction {
        if (fromId == intoId) refuse("Pick a different category to move into")
        val from = dao.category(fromId) ?: refuse("$fromId is not a category")
        val into = dao.category(intoId) ?: refuse("$intoId is not a category")
        if (from.direction != into.direction) refuse("A spending category and an income category cannot share lines")
        if (dao.bucket(intoId)?.archivedAt != null) throw LedgerException(listOf(LedgerProblem.ArchivedBucket(intoId)))
        val wanted = lineIds.distinct()
        val present = wanted.chunked(CHUNK).flatMap { ops.lineIdsStillIn(fromId, it) }
        if (present.size != wanted.size) refuse("Some of those lines are not in this category")
        present.chunked(CHUNK).forEach { ops.moveLines(it, intoId) }
        log(
            MergeKind.CATEGORY, fromId, intoId,
            buildJsonObject {
                put("v", LOG_VERSION)
                put("action", "split")
                put("archived", false)
                put("lines", ids(present))
            },
        )
    }

    /** Moves tag [fromId] to [intoId] on the given transactions and their lines. */
    suspend fun splitTag(fromId: Long, txnIds: Collection<Long>, intoId: Long): Long = db.withWriteTransaction {
        if (fromId == intoId) refuse("Pick a different tag to move into")
        ops.tag(fromId) ?: refuse("Tag $fromId does not exist")
        val into = ops.tag(intoId) ?: refuse("Tag $intoId does not exist")
        if (into.archivedAt != null) throw LedgerException(listOf(LedgerProblem.ArchivedTag(intoId)))
        val txns = txnIds.toSet()
        val txnTags = moveTxnTags(fromId, intoId, ops.txnIdsWithTag(fromId).filter { it in txns })
        val lineSet = txns.toList().chunked(CHUNK).flatMap { ops.lineIdsOfTxns(it) }.toSet()
        val lineTags = moveLineTags(fromId, intoId, ops.lineIdsWithTag(fromId).filter { it in lineSet })
        log(
            MergeKind.TAG, fromId, intoId,
            buildJsonObject {
                put("v", LOG_VERSION)
                put("action", "split")
                put("archived", false)
                put("txn_tags", txnTags.json())
                put("line_tags", lineTags.json())
            },
        )
    }

    // --- Undo -----------------------------------------------------------------------------

    /**
     * Reverses a merge or split. Rows moved by it go back, as long as they are still where it
     * put them (a line edited or deleted since is left as it is now). The log entry is removed.
     */
    suspend fun undo(mergeLogId: Long): Unit = db.withWriteTransaction {
        val entry = ops.mergeLog(mergeLogId) ?: refuse("Nothing to undo: merge $mergeLogId is not in the log")
        val o = Json.parseToJsonElement(entry.moved).jsonObject
        val version = o.getValue("v").jsonPrimitive.long
        if (version > LOG_VERSION) refuse("This merge was made by a newer app")
        val from = entry.fromId
        val into = entry.intoId

        when (entry.kind) {
            MergeKind.CATEGORY, MergeKind.PERSON -> {
                if (o.getValue("archived").jsonPrimitive.boolean) ops.setBucketsArchived(listOf(from), null)
                val lines = o.idList("lines").chunked(CHUNK).flatMap { ops.lineIdsStillIn(into, it) }
                lines.chunked(CHUNK).forEach { ops.moveLines(it, from) }
                val tl = o.idList("template_lines").chunked(CHUNK).flatMap { ops.templateLineIdsStillIn(into, it) }
                tl.chunked(CHUNK).forEach { ops.moveTemplateLines(it, from) }
                val children = o.idList("children")
                if (children.isNotEmpty()) {
                    val stillThere = ops.allCategories().filter { it.bucketId in children && it.parentId == into }
                    if (stillThere.isNotEmpty()) ops.setCategoryParent(stillThere.map { it.bucketId }, from)
                }
                o.moved("txn_people")?.let { m ->
                    val withInto = ops.txnIdsWithPerson(into).toSet()
                    val withFrom = ops.txnIdsWithPerson(from).toSet()
                    val back = m.moved.filter { it in withInto }
                    if (back.isNotEmpty()) ops.deleteTxnPeople(into, back)
                    val add = (back + m.dropped).filter { it !in withFrom }.distinct()
                    if (add.isNotEmpty()) ops.insertTxnPeople(add.map { TxnPerson(it, from) })
                }
            }
            MergeKind.TAG -> {
                if (o.getValue("archived").jsonPrimitive.boolean) ops.setTagArchived(from, null)
                o.moved("txn_tags")?.let { m ->
                    restoreTags(m, ops.txnIdsWithTag(into), ops.txnIdsWithTag(from),
                        delete = { ops.deleteTxnTags(into, it) }, insert = { ops.insertTxnTags(it.map { id -> TxnTag(id, from) }) })
                }
                o.moved("line_tags")?.let { m ->
                    restoreTags(m, ops.lineIdsWithTag(into), ops.lineIdsWithTag(from),
                        delete = { ops.deleteLineTags(into, it) }, insert = { ops.insertLineTags(it.map { id -> LineTag(id, from) }) })
                }
                o.moved("template_tags")?.let { m ->
                    restoreTags(m, ops.templateIdsWithTag(into), ops.templateIdsWithTag(from),
                        delete = { ops.deleteTemplateTags(into, it) }, insert = { ops.insertTemplateTags(it.map { id -> TemplateTag(id, from) }) })
                }
            }
        }
        ops.deleteMergeLog(mergeLogId)
    }

    /** Merges and splits that can still be undone, newest first. */
    suspend fun log(): List<MergeLog> = ops.mergeLogs()

    // --- Helpers --------------------------------------------------------------------------

    /** Rows of a link table: [moved] went from one owner to another, [dropped] were removed because the target already had one. */
    private data class Moved(val moved: List<Long> = emptyList(), val dropped: List<Long> = emptyList()) {
        fun json() = buildJsonObject {
            put("moved", ids(moved))
            put("dropped", ids(dropped))
        }
    }

    private suspend fun moveTxnTags(from: Long, into: Long, txns: List<Long>): Moved {
        val already = ops.txnIdsWithTag(into).toSet()
        val m = Moved(txns.filter { it !in already }, txns.filter { it in already })
        txns.chunked(CHUNK).forEach { ops.deleteTxnTags(from, it) }
        if (m.moved.isNotEmpty()) ops.insertTxnTags(m.moved.map { TxnTag(it, into) })
        return m
    }

    private suspend fun moveLineTags(from: Long, into: Long, lines: List<Long>): Moved {
        val already = ops.lineIdsWithTag(into).toSet()
        val m = Moved(lines.filter { it !in already }, lines.filter { it in already })
        lines.chunked(CHUNK).forEach { ops.deleteLineTags(from, it) }
        if (m.moved.isNotEmpty()) ops.insertLineTags(m.moved.map { LineTag(it, into) })
        return m
    }

    private suspend fun moveTemplateTags(from: Long, into: Long, templates: List<Long>): Moved {
        val already = ops.templateIdsWithTag(into).toSet()
        val m = Moved(templates.filter { it !in already }, templates.filter { it in already })
        templates.chunked(CHUNK).forEach { ops.deleteTemplateTags(from, it) }
        if (m.moved.isNotEmpty()) ops.insertTemplateTags(m.moved.map { TemplateTag(it, into) })
        return m
    }

    /** Puts tag rows back: moved rows leave the target (if still there) and return; dropped rows return. */
    private suspend fun restoreTags(
        m: Moved,
        withInto: List<Long>,
        withFrom: List<Long>,
        delete: suspend (List<Long>) -> Unit,
        insert: suspend (List<Long>) -> Unit,
    ) {
        val intoSet = withInto.toSet()
        val fromSet = withFrom.toSet()
        val back = m.moved.filter { it in intoSet }
        back.chunked(CHUNK).forEach { delete(it) }
        val add = (back + m.dropped).filter { it !in fromSet }.distinct()
        if (add.isNotEmpty()) insert(add)
    }

    private suspend fun log(kind: MergeKind, from: Long, into: Long, moved: JsonObject): Long =
        ops.insertMergeLog(MergeLog(kind = kind, fromId = from, intoId = into, at = clock.millis(), moved = moved.toString()))

    /** A category and every category under it, at any depth. */
    private suspend fun subtree(categoryId: Long): List<Long> {
        val children = ops.allCategories().groupBy({ it.parentId }, CategoryDetail::bucketId)
        val out = mutableListOf<Long>()
        val queue = ArrayDeque(listOf(categoryId))
        while (queue.isNotEmpty()) {
            val id = queue.removeFirst()
            if (id in out) continue
            out += id
            queue += children[id].orEmpty()
        }
        return out
    }

    private suspend fun ancestors(categoryId: Long): List<Long> {
        val parents = ops.allCategories().associate { it.bucketId to it.parentId }
        val out = mutableListOf<Long>()
        var p = parents[categoryId]
        while (p != null && p !in out) {
            out += p
            p = parents[p]
        }
        return out
    }

    /** A bucket the user can organise: not a bookkeeping bucket. */
    private suspend fun realBucket(bucketId: Long) = (dao.bucket(bucketId) ?: refuse("Bucket $bucketId does not exist")).also {
        if (it.kind == BucketKind.SYSTEM) refuse("Bookkeeping buckets cannot be changed")
    }

    private fun JsonObject.idList(key: String): List<Long> = (this[key] as? JsonArray)?.map { it.jsonPrimitive.long }.orEmpty()

    private fun JsonObject.moved(key: String): Moved? =
        (this[key] as? JsonObject)?.let { Moved(it.idList("moved"), it.idList("dropped")) }

    companion object {
        const val LOG_VERSION = 1
        private const val CHUNK = 500

        private fun ids(values: List<Long>) = JsonArray(values.map { JsonPrimitive(it) })

        private fun refuse(message: String): Nothing = throw LedgerException(listOf(LedgerProblem.Invalid(message)))
    }
}
