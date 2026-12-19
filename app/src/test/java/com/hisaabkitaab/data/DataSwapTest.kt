package com.hisaabkitaab.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * The file swap behind restore. Each test stops the swap at every possible move, either with an
 * I/O error (rolled back at once) or as if the app were killed (rolled back at the next start),
 * and checks the old data always comes back whole.
 */
class DataSwapTest {
    private val root = Files.createTempDirectory("swap").toFile()
    private val paths = DataPaths(
        database = File(root, "databases/hisaab-kitaab.db"),
        receipts = File(root, "files/receipts"),
        work = File(root, "files/work"),
    )

    @After fun clean() {
        root.deleteRecursively()
    }

    /** Old live data: a database with a WAL file, and two receipts. */
    private fun writeOld() {
        paths.database.parentFile!!.mkdirs()
        paths.database.writeText("old-db")
        File(paths.database.path + "-wal").writeText("old-wal")
        paths.receipts.mkdirs()
        File(paths.receipts, "a").writeText("old-a")
        File(paths.receipts, "b").writeText("old-b")
    }

    /** New data ready to swap in: a database (no companions) and one receipt. */
    private fun writeNew(): Pair<File, File> {
        val dir = File(paths.staging, "new").apply { mkdirs() }
        val db = File(dir, "ready.db").apply { writeText("new-db") }
        val receipts = File(dir, "receipts").apply { mkdirs() }
        File(receipts, "c").writeText("new-c")
        return db to receipts
    }

    /** Every file under the live places, path to content. */
    private fun live(): Map<String, String> {
        val out = sortedMapOf<String, String>()
        paths.databaseFiles.filter { it.exists() }.forEach { out[it.name] = it.readText() }
        paths.receipts.listFiles()?.forEach { out["receipts/" + it.name] = it.readText() }
        return out
    }

    private val old = mapOf("hisaab-kitaab.db" to "old-db", "hisaab-kitaab.db-wal" to "old-wal", "receipts/a" to "old-a", "receipts/b" to "old-b")
    private val new = mapOf("hisaab-kitaab.db" to "new-db", "receipts/c" to "new-c")

    @Test fun swapReplacesTheDataAndKeepsTheOldCopyUntilDropped() {
        writeOld()
        val (db, receipts) = writeNew()
        val swap = DataSwap(paths)
        swap.swapIn(db, receipts)
        assertEquals(new, live())
        assertFalse(paths.restoreMarker.exists())
        assertTrue(swap.hasBeforeCopy)
        assertFalse(swap.recover()) // a finished swap is not rolled back at the next start

        // Undo: the kept copy goes back in, and the restored data becomes the kept copy.
        val (oldDb, oldReceipts) = swap.takeBeforeCopy(File(paths.staging, "undo"))
        swap.swapIn(oldDb, oldReceipts)
        assertEquals(old, live())
        assertTrue(swap.hasBeforeCopy)
        swap.dropBeforeCopy()
        assertFalse(swap.hasBeforeCopy)
        assertFalse(paths.beforeRestore.exists())
    }

    @Test fun noReceiptsFolderOnEitherSideIsFine() {
        writeOld()
        paths.receipts.deleteRecursively()
        val (db, receipts) = writeNew()
        receipts.deleteRecursively()
        DataSwap(paths).swapIn(db, receipts)
        assertEquals(mapOf("hisaab-kitaab.db" to "new-db"), live())
        assertTrue(paths.receipts.isDirectory)
    }

    @Test fun anIoErrorAtAnyMovePutsTheOldDataBack() {
        for (failAt in 0 until 12) {
            root.deleteRecursively()
            writeOld()
            val (db, receipts) = writeNew()
            var moves = 0
            val swap = DataSwap(paths) { from, to ->
                if (moves++ == failAt) throw IOException("disk full")
                Mover.RENAME.move(from, to)
            }
            try {
                swap.swapIn(db, receipts)
                assertTrue("Swap finished although move $failAt failed", moves <= failAt)
                assertEquals(new, live())
            } catch (e: IOException) {
                assertEquals("Move $failAt", old, live())
                assertFalse(paths.restoreMarker.exists())
                assertFalse(DataSwap(paths).hasBeforeCopy)
            }
        }
    }

    @Test fun beingKilledAtAnyMoveIsRolledBackAtTheNextStart() {
        var finished = 0
        for (killAt in 0 until 12) {
            root.deleteRecursively()
            writeOld()
            val (db, receipts) = writeNew()
            var moves = 0
            val swap = DataSwap(paths) { from, to ->
                if (moves++ == killAt) throw Killed()
                Mover.RENAME.move(from, to)
            }
            try {
                swap.swapIn(db, receipts)
                finished++
                assertEquals(new, live())
                continue
            } catch (_: Killed) {
            }
            assertTrue(paths.restoreMarker.exists())
            // Next start.
            assertTrue(DataSwap(paths).recover())
            assertEquals("Killed at move $killAt", old, live())
            assertFalse(paths.restoreMarker.exists())
            assertFalse(DataSwap(paths).recover())
        }
        assertTrue("Every kill point was reached before the swap could finish", finished > 0)
    }

    @Test fun aRollBackThatIsItselfKilledCanRunAgain() {
        for (killAt in 0 until 8) {
            root.deleteRecursively()
            writeOld()
            val (db, receipts) = writeNew()
            var moves = 0
            try {
                DataSwap(paths) { from, to ->
                    if (moves++ == 4) throw Killed() // after everything old is out
                    Mover.RENAME.move(from, to)
                }.swapIn(db, receipts)
                fail("Expected the swap to be killed")
            } catch (_: Killed) {
            }
            var recoveryMoves = 0
            try {
                DataSwap(paths) { from, to ->
                    if (recoveryMoves++ == killAt) throw Killed()
                    Mover.RENAME.move(from, to)
                }.recover()
            } catch (_: Killed) {
            }
            DataSwap(paths).recover()
            assertEquals("Recovery killed at move $killAt", old, live())
        }
    }

    private class Killed : RuntimeException("killed")
}
