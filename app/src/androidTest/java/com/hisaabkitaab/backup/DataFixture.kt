package com.hisaabkitaab.backup

import androidx.room3.executeSQL
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppData
import com.hisaabkitaab.data.AppVersion
import com.hisaabkitaab.data.DataPaths
import com.hisaabkitaab.ledger.HealthCheck
import com.hisaabkitaab.ledger.HealthReport
import com.hisaabkitaab.ledger.Ledger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** A clock the test moves by hand. */
class TestClock(var now: Instant = Instant.parse("2026-12-19T10:00:00Z")) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun advance(d: Duration) { now += d }
}

/**
 * A real on-disk AppData (database file + receipts folder) in its own folder, so tests can back
 * up, restore, swap and delete for real without touching each other or the app's own data.
 */
class DataFixture(name: String = "data") {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val root = File(context.filesDir, "test-$name-${UUID.randomUUID()}")
    val paths = DataPaths(
        database = File(root, "databases/hisaab-kitaab.db"),
        receipts = File(root, "files/receipts"),
        work = File(root, "files/work"),
    )
    val clock = TestClock()
    lateinit var data: AppData
    val ledger get() = Ledger(data.db, clock)

    suspend fun open(version: AppVersion = AppVersion(7, "0.3.0-test")): DataFixture {
        data = AppData.open(context, paths, clock, version)
        return this
    }

    fun close() {
        if (::data.isInitialized) data.close()
        root.deleteRecursively()
    }

    suspend fun health(): HealthReport = HealthCheck(data.db, paths.receipts).run()

    suspend fun backupBytes(): ByteArray = ByteArrayOutputStream().also { data.backup(it) }.toByteArray()

    suspend fun restoreBytes(bytes: ByteArray) = data.restore(data.openBackup(ByteArrayInputStream(bytes)))

    suspend fun rawSql(sql: String) = data.db.useWriterConnection { it.executeSQL(sql) }

    suspend fun addReceipt(bytes: ByteArray, name: String = "bill.jpg", mime: String = "image/jpeg") =
        data.receipts.add(ByteArrayInputStream(bytes), name, mime)

    /**
     * Every row of every table, in a fixed order, plus every receipt file's hash. Two databases
     * with the same dump hold the same data, ids included.
     */
    suspend fun dump(): String = buildString {
        val db = data.db
        val tables = db.useReaderConnection { c ->
            c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name") { st ->
                buildList { while (st.step()) add(st.getText(0)) }
            }
        }
        for (table in tables) {
            appendLine("# $table")
            db.useReaderConnection { c ->
                val columns = c.usePrepared("SELECT * FROM `$table` LIMIT 0") { it.getColumnCount() }
                val order = (1..columns).joinToString()
                c.usePrepared("SELECT * FROM `$table` ORDER BY $order") { st ->
                    while (st.step()) {
                        appendLine((0 until st.getColumnCount()).joinToString("|") { i -> if (st.isNull(i)) "∅" else st.getText(i) })
                    }
                }
            }
        }
        appendLine("# receipt files")
        paths.receipts.listFiles()?.sortedBy { it.name }?.forEach { appendLine("${it.name} ${Sha256.of(it)} ${it.length()}") }
    }
}

/** Bytes that look like a small photo, different for each [seed]. */
fun fakePhoto(seed: Int, size: Int = 3_000): ByteArray {
    val r = kotlin.random.Random(seed)
    return byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()) + ByteArray(size) { r.nextInt().toByte() }
}

fun fakePdf(seed: Int): ByteArray = "%PDF-1.4\n% receipt $seed\n".toByteArray() + fakePhoto(seed, 500)
