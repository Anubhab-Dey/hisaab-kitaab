package com.hisaabkitaab.ledger

import androidx.room3.executeSQL
import androidx.room3.useWriterConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.Money
import com.hisaabkitaab.data.db.TxnKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class HealthCheckTest {
    private lateinit var f: LedgerFixture
    private lateinit var health: HealthCheck

    @Before fun open() = runTest {
        f = LedgerFixture().seedBuckets()
        health = HealthCheck(f.db)
    }

    @After fun close() = f.close()

    @Test fun freshDatabaseIsHealthy() = runTest {
        val report = health.run()
        assertTrue(report.toString(), report.isHealthy)
    }

    @Test fun randomDataWrittenThroughTheLedgerIsAlwaysHealthy() = runTest {
        val random = Random(20261219)
        val ids = mutableListOf<Long>()
        repeat(400) { ids += f.ledger.create(randomDraft(random)) }

        // Edit some, keeping a few line ids and replacing the rest.
        repeat(60) {
            val id = ids.random(random)
            val fresh = randomDraft(random)
            val old = f.dao.lines(id)
            val lines = fresh.lines.mapIndexed { i, l -> if (i < old.size && random.nextBoolean()) l.copy(id = old[i].id) else l }
            f.ledger.update(id, fresh.copy(lines = lines))
        }
        // Bin a few.
        ids.shuffled(random).take(25).forEach { f.rawSql("UPDATE txn SET deleted_at = 1 WHERE id = $it") }

        // Random broken drafts are refused and change nothing.
        val linesBefore = f.count("line")
        repeat(100) {
            val good = randomDraft(random)
            val bad = good.copy(lines = good.lines.mapIndexed { i, l -> if (i == 0) l.copy(amount = l.amount + 1) else l })
            assertFailsWith<LedgerException> { f.ledger.create(bad) }
        }
        assertEquals(linesBefore, f.count("line"))

        val report = health.run()
        assertTrue(report.toString(), report.isHealthy)

        // Every rupee is somewhere: all bucket totals together come to zero.
        val all = with(f) {
            listOf(card, bank, cash, secret, shopping, food, transport, salary, shantanu, kaushik, opening, adjustment)
        }
        assertEquals(0L, Money.sum(all.map { f.dao.bucketTotal(it) }))
    }

    @Test fun unbalancedOrLonelyLinesAreFound() = runTest {
        with(f) {
            rawSql("INSERT INTO txn (id, kind, on_date, created_at, updated_at) VALUES (900, 'spend', '2026-12-01', 0, 0)")
            rawSql(
                "INSERT INTO line (txn_id, bucket_id, amount, orig_amount, orig_currency, rate, position) " +
                    "VALUES (900, $food, 100, 100, 'INR', '1', 0)",
            )
        }
        val rules = health.run().problems.map { it.rule }
        assertTrue(rules.toString(), "Transactions whose lines do not add up to zero" in rules)
        assertTrue(rules.toString(), "Transactions with fewer than two lines" in rules)
    }

    @Test fun unknownWordsAndDamagedFieldsAreFound() = runTest {
        with(f) {
            ledger.create(draft(TxnKind.SPEND, card to -100, food to 100))
            rawSql("UPDATE txn SET kind = 'mystery'")
            rawSql("UPDATE line SET rate = '2' WHERE bucket_id = $card")
            rawSql("UPDATE category SET parent_id = bucket_id WHERE bucket_id = $food")
            rawSql("DELETE FROM system WHERE role = 'adjustment'")
        }
        val rules = health.run().problems.map { it.rule }
        for (expected in listOf(
            "Unknown transaction kinds",
            "Lines whose currency fields disagree",
            "Categories whose parents loop",
            "Bookkeeping buckets missing or duplicated",
            "Buckets without the right detail row",
        )) {
            assertTrue("$expected not in $rules", expected in rules)
        }
    }

    @Test fun brokenReferencesAreFound() = runTest {
        // A broken reference can only exist if foreign keys were off when it was written.
        f.db.useWriterConnection { c ->
            c.executeSQL("PRAGMA foreign_keys = OFF")
            c.executeSQL("INSERT INTO person (bucket_id) VALUES (777777)")
            c.executeSQL("PRAGMA foreign_keys = ON")
        }
        val rules = health.run().problems.map { it.rule }
        assertTrue(rules.toString(), "Broken references (PRAGMA foreign_key_check)" in rules)
    }

    /** A random but valid transaction of any phase 1 kind. */
    private fun randomDraft(random: Random): TxnDraft = with(f) {
        val amount = random.nextLong(1_00, 50_000_00) // at least ₹1, so no split part rounds to zero
        val accounts = listOf(card, bank, cash, secret)
        val spendCats = listOf(shopping, food, transport)
        val people = listOf(shantanu, kaushik)
        val kind = TxnKind.entries.random(random)
        val lines: List<Pair<Long, Long>> = when (kind) {
            TxnKind.SPEND -> {
                val payer = (accounts + people).random(random)
                val extra = (spendCats + people).shuffled(random).take(random.nextInt(0, 3))
                val takers = (listOf(spendCats.random(random)) + extra).distinct().filter { it != payer }
                val parts = Money.allocate(amount, takers.map { random.nextLong(1, 10) })
                listOf(payer to -amount) + takers.zip(parts).filter { it.second != 0L }
            }
            TxnKind.INCOME -> listOf(accounts.random(random) to amount, salary to -amount)
            TxnKind.TRANSFER -> accounts.shuffled(random).take(2).let { listOf(it[0] to -amount, it[1] to amount) }
            TxnKind.REPAYMENT -> listOf(people.random(random) to -amount, accounts.random(random) to amount)
            TxnKind.REFUND -> listOf(accounts.random(random) to amount, spendCats.random(random) to -amount)
            TxnKind.OPENING -> listOf(accounts.random(random) to amount, opening to -amount)
            TxnKind.ADJUSTMENT -> listOf(accounts.random(random) to -amount, adjustment to amount)
        }
        TxnDraft(
            kind = kind,
            onDate = LocalDate.of(2026, 1, 1).plusDays(random.nextLong(0, 365)),
            lines = lines.map { (bucket, paise) -> LineDraft(bucket, paise) },
            withPersonIds = if (random.nextInt(5) == 0) setOf(people.random(random)) else emptySet(),
        )
    }
}
