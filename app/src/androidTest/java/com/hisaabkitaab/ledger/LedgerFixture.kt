package com.hisaabkitaab.ledger

import androidx.room3.useWriterConnection
import androidx.room3.executeSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.TxnKind
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A fresh in-memory database with a fixed clock and a small set of real-looking buckets. */
class LedgerFixture {
    val clock: Clock = Clock.fixed(Instant.parse("2026-12-19T10:00:00Z"), ZoneOffset.UTC)
    val db: AppDatabase = AppDatabase.inMemory(
        InstrumentationRegistry.getInstrumentation().targetContext,
        clock,
    )
    val ledger = Ledger(db, clock)
    val dao = db.ledgerDao()

    var card = 0L; var bank = 0L; var cash = 0L; var secret = 0L
    var shopping = 0L; var food = 0L; var transport = 0L; var salary = 0L
    var shantanu = 0L; var kaushik = 0L
    var opening = 0L; var adjustment = 0L

    suspend fun seedBuckets(): LedgerFixture {
        card = ledger.createAccount("HDFC card", AccountType.CARD, last4 = "4242")
        bank = ledger.createAccount("SBI savings", AccountType.BANK)
        cash = ledger.createAccount("Cash", AccountType.CASH)
        secret = ledger.createAccount("Private savings", AccountType.BANK, isPrivate = true)
        shopping = ledger.createCategory("Shopping", CategoryDirection.SPENDING)
        food = ledger.createCategory("Food", CategoryDirection.SPENDING)
        transport = ledger.createCategory("Cab", CategoryDirection.SPENDING, parentId = ledger.createCategory("Transport", CategoryDirection.SPENDING))
        salary = ledger.createCategory("Salary", CategoryDirection.INCOME)
        shantanu = ledger.createPerson("Shantanu")
        kaushik = ledger.createPerson("Kaushik")
        opening = dao.systemBucketId(SystemRole.OPENING)!!
        adjustment = dao.systemBucketId(SystemRole.ADJUSTMENT)!!
        return this
    }

    fun draft(kind: TxnKind, vararg lines: Pair<Long, Long>, day: Int = 14) = TxnDraft(
        kind = kind,
        onDate = LocalDate.of(2026, 12, day),
        lines = lines.map { (bucket, amount) -> LineDraft(bucket, amount) },
    )

    /** Runs SQL directly, bypassing the ledger, to simulate damage or old data. */
    suspend fun rawSql(sql: String) = db.useWriterConnection { it.executeSQL(sql) }

    suspend fun count(table: String): Long = db.useWriterConnection { c ->
        c.usePrepared("SELECT COUNT(*) FROM $table") { st -> st.step(); st.getLong(0) }
    }

    fun close() = db.close()
}

/** Like assertThrows, for suspending code. Returns the exception for further checks. */
suspend inline fun <reified T : Throwable> assertFailsWith(block: suspend () -> Unit): T {
    try {
        block()
    } catch (e: Throwable) {
        if (e is T) return e
        throw AssertionError("Expected ${T::class.simpleName} but got $e", e)
    }
    throw AssertionError("Expected ${T::class.simpleName} but nothing was thrown")
}
