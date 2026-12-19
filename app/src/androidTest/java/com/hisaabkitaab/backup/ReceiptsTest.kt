package com.hisaabkitaab.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.data.db.AccountType
import com.hisaabkitaab.data.db.CategoryDirection
import com.hisaabkitaab.data.db.TxnKind
import com.hisaabkitaab.ledger.HealthCheck
import com.hisaabkitaab.ledger.LineDraft
import com.hisaabkitaab.ledger.TxnDraft
import com.hisaabkitaab.ledger.assertFailsWith
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class ReceiptsTest {
    private lateinit var f: DataFixture
    private var txn1 = 0L
    private var txn2 = 0L

    @Before fun open() = runTest {
        f = DataFixture().open()
        val card = f.ledger.createAccount("Card", AccountType.CARD)
        val food = f.ledger.createCategory("Food", CategoryDirection.SPENDING)
        fun spend(amount: Long) = TxnDraft(TxnKind.SPEND, LocalDate.of(2026, 12, 18), listOf(LineDraft(card, -amount), LineDraft(food, amount)))
        txn1 = f.ledger.create(spend(500_00))
        txn2 = f.ledger.create(spend(900_00))
    }

    @After fun close() = f.close()

    private val receipts get() = f.data.receipts

    private fun files() = f.paths.receipts.listFiles().orEmpty().map { it.name }.sorted()

    @Test fun theSamePhotoIsStoredOnce() = runTest {
        val a = f.addReceipt(fakePhoto(1), "IMG_1.jpg")
        val again = f.addReceipt(fakePhoto(1), "IMG_1 copy.jpg", "image/png")
        val b = f.addReceipt(fakePdf(2), "bill.pdf", "application/pdf")
        assertEquals(a, again) // same row, first name kept
        assertEquals(Sha256.of(fakePhoto(1)), a.sha256)
        assertEquals(fakePhoto(1).size.toLong(), a.size)
        assertEquals("image/jpeg", a.mime)
        assertEquals(listOf(a.sha256, b.sha256).sorted(), files())
        assertTrue(receipts.file(a).readBytes().contentEquals(fakePhoto(1)))
        assertTrue(f.paths.incoming.listFiles().isNullOrEmpty())
    }

    @Test fun attachToManyTransactionsAndDetach() = runTest {
        val a = f.addReceipt(fakePhoto(1))
        val b = f.addReceipt(fakePhoto(2))
        receipts.attach(txn1, a.id)
        receipts.attach(txn1, a.id) // twice changes nothing
        receipts.attach(txn1, b.id)
        receipts.attach(txn2, a.id)
        assertEquals(listOf(a, b), receipts.forTxn(txn1))
        assertEquals(listOf(a), receipts.forTxn(txn2))
        receipts.detach(txn1, a.id)
        assertEquals(listOf(b), receipts.forTxn(txn1))
        assertTrue(f.health().isHealthy)
    }

    @Test fun refusesWhatIsNotAReceipt() = runTest {
        assertFailsWith<ReceiptException> { f.addReceipt(ByteArray(0)) }
        assertFailsWith<ReceiptException> { f.addReceipt(fakePhoto(1), "notes.txt", "text/plain") }
        val a = f.addReceipt(fakePhoto(1))
        assertFailsWith<ReceiptException> { receipts.attach(99_999, a.id) }
        assertFailsWith<ReceiptException> { receipts.attach(txn1, 99_999) }
        f.ledger.moveToBin(txn2)
        assertFailsWith<ReceiptException> { receipts.attach(txn2, a.id) }
        assertEquals(listOf(a.sha256), files())
    }

    @Test fun cleanUpRemovesOnlyWhatNothingUsesAfterADay() = runTest {
        val used = f.addReceipt(fakePhoto(1))
        val onBinned = f.addReceipt(fakePhoto(2))
        val unused = f.addReceipt(fakePhoto(3))
        receipts.attach(txn1, used.id)
        receipts.attach(txn2, onBinned.id)
        f.ledger.moveToBin(txn2)
        File(f.paths.receipts, "0".repeat(64)).writeBytes(byteArrayOf(1, 2, 3)) // a file with no row

        assertEquals(0, receipts.cleanUp()) // the unused one is less than a day old
        assertEquals(listOf(used, onBinned, unused).map { it.sha256 }.sorted(), files())

        f.clock.advance(Duration.ofHours(25))
        assertEquals(1, receipts.cleanUp())
        assertEquals(listOf(used, onBinned).map { it.sha256 }.sorted(), files())

        // Deleted for good from the bin: its receipt goes at the next clean-up.
        f.ledger.deleteForever(txn2)
        assertEquals(1, receipts.cleanUp())
        assertEquals(listOf(used.sha256), files())
        assertEquals(listOf(used), f.data.db.receiptsDao().all())
        assertTrue(f.health().isHealthy)
    }

    @Test fun healthCheckFindsMissingWrongSizeAndStrayFiles() = runTest {
        val a = f.addReceipt(fakePhoto(1))
        val b = f.addReceipt(fakePhoto(2))
        assertTrue(f.health().isHealthy)
        assertTrue(HealthCheck(f.data.db).run().isHealthy) // without the folder, files are not checked

        receipts.file(a).delete()
        receipts.file(b).appendBytes(byteArrayOf(0))
        File(f.paths.receipts, "stray.jpg").writeBytes(byteArrayOf(1))
        val rules = f.health().problems.map { it.rule }
        assertEquals(
            listOf("Receipts whose file is missing", "Receipts whose file has the wrong size", "Receipt files with no receipt row"),
            rules,
        )
    }
}
