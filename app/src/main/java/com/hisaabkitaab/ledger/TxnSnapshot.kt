package com.hisaabkitaab.ledger

import com.hisaabkitaab.data.db.Coded
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.data.db.codeOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.LocalTime

/** What happened to a transaction. Stored in txn_revision.action as the fixed [code]. */
enum class RevisionAction(override val code: String) : Coded {
    CREATED("created"),
    EDITED("edited"),
    BINNED("binned"),
    RESTORED("restored"),
    UNDONE("undone"),
}

/**
 * A transaction exactly as it stood after one change: its fields, lines, tags and people.
 * Saved as versioned JSON in txn_revision.snapshot; [undoes] is set on an [RevisionAction.UNDONE]
 * revision and names the revision it reversed.
 */
data class TxnSnapshot(
    val kind: TxnKind,
    val onDate: LocalDate,
    val atTime: LocalTime?,
    val title: String?,
    val note: String?,
    val deletedAt: Long?,
    val tagIds: List<Long>,
    val personIds: List<Long>,
    val lines: List<LineSnapshot>,
    val undoes: Long? = null,
) {
    /** The same state, ignoring which revision it undid. Used to compare states. */
    fun state(): TxnSnapshot = copy(undoes = null)

    /** A draft that recreates this state; [keepLineIds] holds the line ids that still exist. */
    fun toDraft(keepLineIds: Set<Long>): TxnDraft = TxnDraft(
        kind = kind,
        onDate = onDate,
        lines = lines.map {
            LineDraft(it.bucketId, it.amount, it.note, it.tagIds.toSet(), it.id.takeIf { id -> id in keepLineIds })
        },
        atTime = atTime,
        title = title,
        note = note,
        tagIds = tagIds.toSet(),
        withPersonIds = personIds.toSet(),
    )
}

data class LineSnapshot(
    val id: Long,
    val bucketId: Long,
    val amount: Long,
    val origAmount: Long,
    val origCurrency: String,
    val rate: String,
    val note: String?,
    val tagIds: List<Long>,
)

/**
 * Reads and writes [TxnSnapshot] JSON. The format carries a version number ("v"); a later
 * phase that adds fields writes a new version and keeps reading every older one.
 */
object SnapshotCodec {
    const val VERSION = 1

    private val json = Json { prettyPrint = false }

    fun encode(s: TxnSnapshot): String = json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("v", VERSION)
            put("kind", s.kind.code)
            put("on_date", s.onDate.toString())
            put("at_time", s.atTime?.toString())
            put("title", s.title)
            put("note", s.note)
            put("deleted_at", s.deletedAt)
            put("tags", ids(s.tagIds))
            put("people", ids(s.personIds))
            put(
                "lines",
                buildJsonArray {
                    s.lines.forEach { l ->
                        add(
                            buildJsonObject {
                                put("id", l.id)
                                put("bucket", l.bucketId)
                                put("amount", l.amount)
                                put("orig_amount", l.origAmount)
                                put("orig_currency", l.origCurrency)
                                put("rate", l.rate)
                                put("note", l.note)
                                put("tags", ids(l.tagIds))
                            },
                        )
                    }
                },
            )
            if (s.undoes != null) put("undoes", s.undoes)
        },
    )

    fun decode(text: String): TxnSnapshot {
        val o = json.parseToJsonElement(text).jsonObject
        val version = o.long("v")
        require(version in 1..VERSION) { "Edit history version $version is newer than this app" }
        return TxnSnapshot(
            kind = codeOf<TxnKind>(o.string("kind")!!) ?: error("Unknown kind \"${o.string("kind")}\" in edit history"),
            onDate = LocalDate.parse(o.string("on_date")),
            atTime = o.string("at_time")?.let(LocalTime::parse),
            title = o.string("title"),
            note = o.string("note"),
            deletedAt = o.longOrNull("deleted_at"),
            tagIds = o.ids("tags"),
            personIds = o.ids("people"),
            lines = o.getValue("lines").jsonArray.map { e ->
                val l = e.jsonObject
                LineSnapshot(
                    id = l.long("id"),
                    bucketId = l.long("bucket"),
                    amount = l.long("amount"),
                    origAmount = l.long("orig_amount"),
                    origCurrency = l.string("orig_currency")!!,
                    rate = l.string("rate")!!,
                    note = l.string("note"),
                    tagIds = l.ids("tags"),
                )
            },
            undoes = o.longOrNull("undoes"),
        )
    }

    private fun ids(values: List<Long>): JsonArray = JsonArray(values.map { JsonPrimitive(it) })

    private fun JsonObject.long(key: String): Long = getValue(key).jsonPrimitive.long
    private fun JsonObject.longOrNull(key: String): Long? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.longOrNull
    private fun JsonObject.string(key: String): String? =
        this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
    private fun JsonObject.ids(key: String): List<Long> =
        (this[key] as? JsonArray)?.map { (it as JsonElement).jsonPrimitive.long } ?: emptyList()
}
