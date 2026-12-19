package com.hisaabkitaab.backup

import com.hisaabkitaab.data.Money
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.SystemRole
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.Organiser
import com.hisaabkitaab.ledger.Templates
import com.hisaabkitaab.ledger.TxnDraft
import java.time.Duration
import java.time.LocalDate
import kotlin.random.Random

/**
 * Realistic data covering every phase 1 situation, written the way the app writes it: accounts
 * of several types (one private, one archived), nested categories, people, tags, a few hundred
 * random transactions, edits with history, the bin, a refund linked to its purchase, opening
 * balances, a reconcile, a template, merges, settings, the Home layout and receipts (one shared
 * by two transactions, one on a binned transaction, a PDF).
 *
 * The same [seed] always gives the same data, given the same starting clock.
 */
object SampleData {
    suspend fun populate(f: DataFixture, seed: Int, transactions: Int) {
        val random = Random(seed)
        val ledger = f.ledger
        val organiser = Organiser(f.data.db, f.clock)
        val dao = f.data.db.ledgerDao()
        fun tick() = f.clock.advance(Duration.ofMinutes(7))

        val card = ledger.createAccount("HDFC Regalia", AccountType.CARD, last4 = "4242")
        val bank = ledger.createAccount("SBI savings", AccountType.BANK, note = "Salary account")
        val cash = ledger.createAccount("Cash", AccountType.CASH)
        val wallet = ledger.createAccount("Paytm", AccountType.WALLET)
        val secret = ledger.createAccount("Private FD", AccountType.DEPOSIT, isPrivate = true)
        val old = ledger.createAccount("Old ICICI card", AccountType.CARD, inNetWorth = false)
        val shopping = ledger.createCategory("Shopping", CategoryDirection.SPENDING, icon = "bag", colour = "#7FD1AE")
        val food = ledger.createCategory("Food", CategoryDirection.SPENDING)
        val groceries = ledger.createCategory("Groceries", CategoryDirection.SPENDING, parentId = food)
        val eatingOut = ledger.createCategory("Eating out", CategoryDirection.SPENDING, parentId = food)
        val transport = ledger.createCategory("Transport", CategoryDirection.SPENDING)
        val cab = ledger.createCategory("Cab", CategoryDirection.SPENDING, parentId = transport)
        val salary = ledger.createCategory("Salary", CategoryDirection.INCOME)
        val interest = ledger.createCategory("Interest", CategoryDirection.INCOME)
        val shantanu = ledger.createPerson("Shantanu")
        val kaushik = ledger.createPerson("Kaushik", note = "Flatmate")
        val riya = ledger.createPerson("Riya")
        val riyaDuplicate = ledger.createPerson("Riya S")
        val trip = ledger.createTag("Goa trip", colour = "#F5A623")
        val work = ledger.createTag("Work")
        val office = ledger.createTag("Office")
        val opening = dao.systemBucketId(SystemRole.OPENING)!!
        val adjustment = dao.systemBucketId(SystemRole.ADJUSTMENT)!!

        val accounts = listOf(card, bank, cash, wallet, secret)
        val spending = listOf(shopping, groceries, eatingOut, cab, food)
        val people = listOf(shantanu, kaushik, riya, riyaDuplicate)
        val tags = listOf(trip, work, office)
        val start = LocalDate.of(2026, 4, 1)

        ledger.setOpeningBalance(bank, 85_000_00, start)
        ledger.setOpeningBalance(cash, 4_500_00, start)
        ledger.setOpeningBalance(secret, 2_00_000_00, start)
        ledger.setOpeningBalance(kaushik, 1_200_00, start) // he owed me from before
        ledger.setOpeningBalance(old, -3_250_00, start)

        val ids = mutableListOf<Long>()
        repeat(transactions) {
            tick()
            val amount = random.nextLong(10_00, 25_000_00)
            val kind = listOf(TxnKind.SPEND, TxnKind.SPEND, TxnKind.SPEND, TxnKind.INCOME, TxnKind.TRANSFER, TxnKind.REPAYMENT, TxnKind.REFUND)
                .random(random)
            val lines: List<Pair<Long, Long>> = when (kind) {
                TxnKind.SPEND -> {
                    val payer = (accounts + people).random(random)
                    val extra = (spending + people).shuffled(random).take(random.nextInt(0, 3))
                    val takers = (listOf(spending.random(random)) + extra).distinct().filter { it != payer }
                    val parts = Money.allocate(amount, takers.map { random.nextLong(1, 10) })
                    listOf(payer to -amount) + takers.zip(parts).filter { it.second != 0L }
                }
                TxnKind.INCOME -> listOf(listOf(bank, secret).random(random) to amount, listOf(salary, interest).random(random) to -amount)
                TxnKind.TRANSFER -> accounts.shuffled(random).take(2).let { listOf(it[0] to -amount, it[1] to amount) }
                TxnKind.REPAYMENT -> listOf(people.random(random) to -amount, accounts.random(random) to amount)
                else -> listOf(accounts.random(random) to amount, spending.random(random) to -amount)
            }
            ids += ledger.create(
                TxnDraft(
                    kind = kind,
                    onDate = start.plusDays(random.nextLong(0, 260)),
                    lines = lines.map { (b, p) -> LineDraft(b, p, note = if (random.nextInt(9) == 0) "split ₹ note" else null) },
                    title = listOf(null, "Amazon", "Swiggy – dinner", "Uber", "Rent \"Dec\"", "DMart").random(random),
                    note = if (random.nextInt(6) == 0) "Paid with ✓ UPI" else null,
                    tagIds = if (random.nextInt(4) == 0) setOf(tags.random(random)) else emptySet(),
                    withPersonIds = if (random.nextInt(8) == 0) setOf(people.random(random)) else emptySet(),
                ),
            )
        }

        // Edits (each keeps history), and an undo.
        ids.shuffled(random).take(transactions / 10).forEach { id ->
            tick()
            val d = ledger.draftOf(id)
            ledger.update(id, d.copy(note = "edited", title = (d.title ?: "") + " (fixed)"))
        }
        tick()
        ledger.undoLast(ids.first { ledger.history(it).size > 1 })

        // A purchase, a partial refund linked to it, and a receipt on each.
        tick()
        val purchase = ledger.create(
            TxnDraft(TxnKind.SPEND, LocalDate.of(2026, 11, 20), listOf(LineDraft(card, -4_999_00), LineDraft(shopping, 4_999_00)), title = "Shoes"),
        )
        tick()
        val refund = ledger.createRefund(
            purchase,
            TxnDraft(TxnKind.REFUND, LocalDate.of(2026, 11, 28), listOf(LineDraft(card, 1_500_00), LineDraft(shopping, -1_500_00)), title = "Shoes refund"),
        )

        // A dinner split three ways with Riya and Kaushik, with them as "with" people.
        tick()
        val parts = Money.splitEqually(3_000_00, 3)
        val dinner = ledger.create(
            TxnDraft(
                TxnKind.SPEND, LocalDate.of(2026, 12, 5),
                listOf(LineDraft(card, -3_000_00), LineDraft(eatingOut, parts[0]), LineDraft(riya, parts[1]), LineDraft(kaushik, parts[2])),
                title = "Dinner", tagIds = setOf(trip), withPersonIds = setOf(riya, kaushik),
            ),
        )

        // A receipt on a transaction that then goes to the bin (it keeps the receipt there).
        tick()
        val withReceipt = ids.last()
        f.data.receipts.attach(withReceipt, f.addReceipt(fakePhoto(seed + 1), "binned.jpg").id)

        // The bin: some binned (at least two), one of them restored.
        val toBin = (ids.dropLast(1).shuffled(random).take(maxOf(1, transactions / 15)) + withReceipt).distinct()
        toBin.forEach { tick(); ledger.moveToBin(it) }
        tick()
        ledger.restore(toBin.first())

        // Reconcile the bank account, a template, merges and an archive.
        tick()
        ledger.reconcile(bank, LocalDate.of(2026, 12, 15), dao.bucketTotal(bank) + 1_23_45)
        tick()
        Templates(f.data.db, ledger).save(
            "Monthly rent",
            TxnDraft(TxnKind.SPEND, LocalDate.of(2026, 12, 1), listOf(LineDraft(bank, -25_000_00), LineDraft(shopping, 25_000_00)), tagIds = setOf(work)),
        )
        tick()
        organiser.mergeTags(office, work)
        tick()
        organiser.mergeBuckets(riyaDuplicate, riya)
        tick()
        organiser.archive(old)

        // Settings and the Home layout live in the database.
        f.rawSql(
            "INSERT INTO setting (key, value) VALUES ('theme', 'dark'), ('number_style', 'indian'), " +
                "('week_start', 'monday'), ('month_start_day', '25'), ('year_start_month', '4')",
        )
        f.rawSql(
            "INSERT INTO home_card (position, kind, enabled, config) VALUES (0, 'this_month', 1, NULL), " +
                "(1, 'accounts', 1, '{\"v\":1}'), (2, 'people', 0, NULL)",
        )

        // Receipts: one photo on the purchase and the refund (stored once), a PDF on the dinner,
        // and the same photo added twice.
        tick()
        val photo = f.addReceipt(fakePhoto(seed), "IMG_2041.jpg")
        f.data.receipts.attach(purchase, photo.id)
        f.data.receipts.attach(refund, photo.id)
        val pdf = f.addReceipt(fakePdf(seed), "bill.pdf", "application/pdf")
        f.data.receipts.attach(dinner, pdf.id)
        val again = f.addReceipt(fakePhoto(seed), "copy of IMG_2041.jpg")
        check(again.id == photo.id)
    }
}
