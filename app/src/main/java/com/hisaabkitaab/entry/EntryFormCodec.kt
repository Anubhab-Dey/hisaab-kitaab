package com.hisaabkitaab.entry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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

/**
 * The form as text, so a half-filled sheet survives the phone rotating or Android closing the
 * app in the background. Never stored in the database or a backup. Text that cannot be read
 * gives null, and the sheet starts fresh.
 */
object EntryFormCodec {
    fun encode(form: EntryForm): String = buildJsonObject {
        put("mode", form.mode.name)
        put("date", form.date.toString())
        put("amount", form.amountText)
        put("from", parts(form.from))
        put("to", parts(form.to))
        put("time", form.atTime?.toString())
        put("title", form.title)
        put("note", form.note)
        put("tags", ids(form.tagIds))
        put("with", ids(form.withPersonIds))
        put("refund", form.refund)
        put("refundOf", form.refundOf)
        put("payBack", form.payBack)
        put("receipts", ids(form.attachmentIds))
        put("txnId", form.txnId)
    }.toString()

    fun decode(text: String): EntryForm? = try {
        val o = Json.parseToJsonElement(text).jsonObject
        EntryForm(
            mode = EntryMode.valueOf(o.str("mode")!!),
            date = LocalDate.parse(o.str("date")!!),
            amountText = o.str("amount").orEmpty(),
            from = readParts(o["from"]!!),
            to = readParts(o["to"]!!),
            atTime = o.str("time")?.let(LocalTime::parse),
            title = o.str("title").orEmpty(),
            note = o.str("note").orEmpty(),
            tagIds = readIds(o["tags"]).toSet(),
            withPersonIds = readIds(o["with"]).toSet(),
            refund = o["refund"]?.jsonPrimitive?.booleanOrNull ?: false,
            refundOf = o.long("refundOf"),
            payBack = o["payBack"]?.jsonPrimitive?.booleanOrNull ?: false,
            attachmentIds = readIds(o["receipts"]),
            txnId = o.long("txnId"),
        )
    } catch (_: Exception) {
        null
    }

    private fun parts(parts: List<Part>) = buildJsonArray {
        parts.forEach { p ->
            add(
                buildJsonObject {
                    put("bucket", p.bucketId)
                    put("amount", p.amountText)
                    put("note", p.note)
                    put("tags", ids(p.tagIds))
                    put("line", p.lineId)
                },
            )
        }
    }

    private fun readParts(e: JsonElement): List<Part> = e.jsonArray.map {
        val o = it.jsonObject
        Part(
            bucketId = o.long("bucket"),
            amountText = o.str("amount").orEmpty(),
            note = o.str("note"),
            tagIds = readIds(o["tags"]).toSet(),
            lineId = o.long("line"),
        )
    }.ifEmpty { listOf(Part()) }

    private fun ids(ids: Collection<Long>) = JsonArray(ids.map { JsonPrimitive(it) })

    private fun readIds(e: JsonElement?): List<Long> = (e as? JsonArray)?.map { it.jsonPrimitive.long }.orEmpty()

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
}
