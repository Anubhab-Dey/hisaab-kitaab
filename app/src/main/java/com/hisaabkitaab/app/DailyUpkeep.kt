package com.hisaabkitaab.app

import com.hisaabkitaab.data.AppData
import com.hisaabkitaab.ledger.Ledger
import java.time.Clock

/** Where the time of the last upkeep run is kept. On the phone only: it is not user data. */
interface UpkeepClockStore {
    fun lastRunMillis(): Long?
    fun setLastRunMillis(millis: Long)
}

/** What one upkeep run did. */
data class UpkeepResult(val binnedTxnsDeleted: Int, val unusedReceiptsDeleted: Int)

/**
 * Housekeeping that should happen about once a day: deletes transactions that have sat in the
 * bin for over 30 days ([Ledger.emptyBin]) and receipt files no transaction has used for a while
 * ([com.hisaabkitaab.backup.Receipts.cleanUp]).
 *
 * It runs when the app comes to the front, at most once a day, rather than as a background job:
 * the app is offline and asks for no permissions, and nothing here is urgent. If the app is not
 * opened for a month, the bin simply waits; nothing in it shows anywhere but the bin screen.
 */
class DailyUpkeep(
    private val data: AppData,
    private val store: UpkeepClockStore,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Runs the upkeep if a day has passed since the last run. Returns null when not due. */
    suspend fun runIfDue(): UpkeepResult? {
        if (!isDue(store.lastRunMillis(), clock.millis())) return null
        val result = run()
        store.setLastRunMillis(clock.millis())
        return result
    }

    suspend fun run(): UpkeepResult {
        // A fresh Ledger each time: restore swaps the database under AppData.
        val binned = Ledger(data.db, clock).emptyBin()
        val receipts = data.receipts.cleanUp()
        return UpkeepResult(binned, receipts)
    }

    companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000

        /**
         * Due when it never ran, when a day has passed, or when the last run looks like it was in
         * the future (the phone's clock was moved back), so a wrong clock cannot stop it for good.
         */
        fun isDue(lastRun: Long?, now: Long): Boolean =
            lastRun == null || lastRun > now || now - lastRun >= DAY_MILLIS
    }
}
