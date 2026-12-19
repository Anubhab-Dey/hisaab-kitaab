package com.hisaabkitaab.backup

import androidx.room3.useReaderConnection
import com.hisaabkitaab.data.AppData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import java.io.File

/**
 * The figures a sample backup must bring back, written beside it as JSON when it is made and
 * checked by every later build after restoring it. Keys use bucket ids and names, which a
 * restore keeps.
 */
object SampleFacts {
    private val json = Json { prettyPrint = true }

    suspend fun read(data: AppData, receiptsDir: File): JsonObject {
        val db = data.db
        suspend fun rows(sql: String): List<List<String>> = db.useReaderConnection { c ->
            c.usePrepared(sql) { st ->
                buildList {
                    while (st.step()) add((0 until st.getColumnCount()).map { if (st.isNull(it)) "" else st.getText(it) })
                }
            }
        }
        val phase1Tables = listOf(
            "bucket", "account", "category", "person", "system", "txn", "line", "tag", "txn_tag", "line_tag",
            "txn_person", "txn_link", "txn_revision", "attachment", "txn_attachment", "template", "template_line",
            "template_tag", "reconciliation", "setting", "home_card", "merge_log",
        )
        return buildJsonObject {
            put("rows", buildJsonObject {
                phase1Tables.forEach { t -> put(t, rows("SELECT COUNT(*) FROM `$t`")[0][0].toLong()) }
            })
            put("binned", rows("SELECT COUNT(*) FROM txn WHERE deleted_at IS NOT NULL")[0][0].toLong())
            put("balances", buildJsonObject {
                rows(
                    """
                    SELECT b.id, b.kind, b.name, COALESCE((SELECT SUM(amount) FROM live_line_all AS l WHERE l.bucket_id = b.id), 0)
                    FROM bucket AS b ORDER BY b.id
                    """,
                ).forEach { (id, kind, name, total) -> put("$id $kind $name", total.toLong()) }
            })
            put("archived", buildJsonArray {
                rows("SELECT name FROM bucket WHERE archived_at IS NOT NULL ORDER BY id").forEach { add(it[0]) }
            })
            put("settings", buildJsonObject { rows("SELECT key, value FROM setting ORDER BY key").forEach { (k, v) -> put(k, v) } })
            put("home", buildJsonArray {
                rows("SELECT position, kind, enabled, config FROM home_card ORDER BY position").forEach { add(it.joinToString("|")) }
            })
            put("templates", buildJsonArray { rows("SELECT name FROM template ORDER BY id").forEach { add(it[0]) } })
            put("receipts", buildJsonObject {
                rows("SELECT sha256, size, file_name, mime FROM attachment ORDER BY id").forEach { (sha, size, name, mime) ->
                    val file = File(receiptsDir, sha)
                    put(sha, "$size $name $mime file=${if (file.isFile && Sha256.of(file) == sha) "ok" else "BAD"}")
                }
            })
            put("receiptLinks", buildJsonArray {
                rows("SELECT txn_id, attachment_id FROM txn_attachment ORDER BY 1, 2").forEach { add(it.joinToString("-")) }
            })
        }
    }

    fun encode(o: JsonObject): String = json.encodeToString(JsonObject.serializer(), o)

    fun decode(text: String): JsonObject = Json.parseToJsonElement(text) as JsonObject
}
