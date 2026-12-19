package com.hisaabkitaab.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a backup holds, shown before restoring so the user can tell backups apart. */
data class BackupCounts(
    /** Transactions not in the bin, private ones included. */
    val transactions: Long,
    val accounts: Long,
    val people: Long,
    val receipts: Long,
)

/** One file inside the backup, with the hash and size it must have. */
data class BackupFile(val path: String, val sha256: String, val size: Long)

/**
 * The manifest.json at the front of every .hkbackup file. It is not encrypted and holds no
 * names or notes: only versions, counts, balances by account id, and file hashes.
 */
data class BackupManifest(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersionCode: Long,
    val appVersionName: String,
    /** Epoch milliseconds. */
    val createdAt: Long,
    /** "none" in phase 1. Phase 4 adds password-protected backups. */
    val encryption: String,
    val counts: BackupCounts,
    /** Every account's balance (bin left out, private accounts in), by bucket id. */
    val accountBalances: Map<Long, Long>,
    val files: List<BackupFile>,
) {
    /** The total of every account balance. */
    val accountsTotal: Long get() = accountBalances.values.sum()

    val database: BackupFile get() = files.single { it.path == BackupFormat.DATABASE }

    val receipts: List<BackupFile> get() = files.filter { it.path.startsWith(BackupFormat.RECEIPTS_DIR) }
}

/**
 * The .hkbackup file: a zip holding manifest.json (first), database.db (a VACUUM INTO copy) and
 * receipts/<sha256> for every receipt. See docs/decisions/0005.
 */
object BackupFormat {
    const val EXTENSION = "hkbackup"
    const val MIME = "application/octet-stream"
    const val FORMAT_ID = "hisaab-kitaab-backup"

    /** Bump only with a decision note; every older format must stay readable. */
    const val FORMAT_VERSION = 1
    const val ENCRYPTION_NONE = "none"

    const val MANIFEST = "manifest.json"
    const val DATABASE = "database.db"
    const val RECEIPTS_DIR = "receipts/"

    /** Manifests are small; anything bigger is not ours. */
    const val MAX_MANIFEST_BYTES = 4L * 1024 * 1024

    private val json = Json { prettyPrint = true }

    fun receiptPath(sha256: String) = RECEIPTS_DIR + sha256

    /** A file name like hisaab-kitaab-2026-12-19-1030.hkbackup, in the phone's time zone. */
    fun suggestedFileName(createdAt: Long, zone: ZoneId): String =
        "hisaab-kitaab-" +
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").format(Instant.ofEpochMilli(createdAt).atZone(zone)) +
            ".$EXTENSION"

    fun encode(m: BackupManifest): String = json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("format", FORMAT_ID)
            put("formatVersion", m.formatVersion)
            put("schemaVersion", m.schemaVersion)
            put("app", buildJsonObject {
                put("versionCode", m.appVersionCode)
                put("versionName", m.appVersionName)
            })
            put("createdAt", m.createdAt)
            put("encryption", m.encryption)
            put("counts", buildJsonObject {
                put("transactions", m.counts.transactions)
                put("accounts", m.counts.accounts)
                put("people", m.counts.people)
                put("receipts", m.counts.receipts)
            })
            put("balances", buildJsonObject {
                put("total", m.accountsTotal)
                put("accounts", buildJsonArray {
                    m.accountBalances.toSortedMap().forEach { (id, balance) ->
                        add(buildJsonObject { put("id", id); put("balance", balance) })
                    }
                })
            })
            put("files", buildJsonArray {
                m.files.forEach { f ->
                    add(buildJsonObject { put("path", f.path); put("sha256", f.sha256); put("size", f.size) })
                }
            })
        },
    )

    /**
     * Reads a manifest. Unknown keys are ignored, so a later phase can add one without breaking
     * older readers of the same format version.
     *
     * @throws RestoreException [RestoreProblem.NotABackup] if this is not a Hisaab Kitaab manifest.
     */
    fun decode(text: String): BackupManifest = try {
        val o = Json.parseToJsonElement(text).jsonObject
        if (o.string("format") != FORMAT_ID) throw IllegalArgumentException("Wrong format id")
        val app = o.getValue("app").jsonObject
        val counts = o.getValue("counts").jsonObject
        val balances = o.getValue("balances").jsonObject
        BackupManifest(
            formatVersion = o.getValue("formatVersion").jsonPrimitive.int,
            schemaVersion = o.getValue("schemaVersion").jsonPrimitive.int,
            appVersionCode = app.getValue("versionCode").jsonPrimitive.long,
            appVersionName = app.string("versionName"),
            createdAt = o.getValue("createdAt").jsonPrimitive.long,
            encryption = o.string("encryption"),
            counts = BackupCounts(
                transactions = counts.getValue("transactions").jsonPrimitive.long,
                accounts = counts.getValue("accounts").jsonPrimitive.long,
                people = counts.getValue("people").jsonPrimitive.long,
                receipts = counts.getValue("receipts").jsonPrimitive.long,
            ),
            accountBalances = balances.getValue("accounts").jsonArray.associate {
                val a = it.jsonObject
                a.getValue("id").jsonPrimitive.long to a.getValue("balance").jsonPrimitive.long
            },
            files = o.getValue("files").jsonArray.map {
                val f = it.jsonObject
                BackupFile(f.string("path"), f.string("sha256"), f.getValue("size").jsonPrimitive.long)
            },
        ).also { m ->
            // The written total is a convenience for people reading the file; it must agree.
            if (balances.getValue("total").jsonPrimitive.long != m.accountsTotal) {
                throw IllegalArgumentException("Balance total does not match")
            }
        }
    } catch (e: RestoreException) {
        throw e
    } catch (e: Exception) {
        throw RestoreException(RestoreProblem.NotABackup, e)
    }

    /**
     * Whether this app can read the backup at all. Returns the problem, or null if it can.
     * A newer format, a newer database schema or an encryption this version does not know all
     * mean the backup came from a newer app.
     */
    fun readable(m: BackupManifest, currentSchemaVersion: Int): RestoreProblem? = when {
        m.formatVersion > FORMAT_VERSION ||
            m.schemaVersion > currentSchemaVersion ||
            m.encryption != ENCRYPTION_NONE -> RestoreProblem.MadeByNewerVersion(m.appVersionName)
        m.formatVersion < 1 || m.schemaVersion < 1 -> RestoreProblem.NotABackup
        else -> fileListProblem(m.files)?.let { RestoreProblem.Damaged(it) }
    }

    /** The file list must be exactly one database plus receipts named by their own hash. */
    internal fun fileListProblem(files: List<BackupFile>): String? {
        if (files.count { it.path == DATABASE } != 1) return "The backup lists no database, or more than one"
        if (files.map { it.path }.toSet().size != files.size) return "The backup lists a file twice"
        for (f in files) {
            if (!Sha256.isValid(f.sha256)) return "A file in the backup has a malformed hash"
            if (f.size < 0) return "A file in the backup has a negative size"
            if (f.path == DATABASE) continue
            if (f.path != receiptPath(f.sha256)) return "Unexpected file in the backup: ${f.path.take(80)}"
        }
        return null
    }

    private fun JsonObject.string(key: String): String =
        (getValue(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw IllegalArgumentException("$key is not text")
}
