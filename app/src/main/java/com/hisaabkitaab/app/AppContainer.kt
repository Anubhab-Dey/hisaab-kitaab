package com.hisaabkitaab.app

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.core.content.edit
import com.hisaabkitaab.backup.AppDataCare
import com.hisaabkitaab.backup.DataCare
import com.hisaabkitaab.data.AppData
import com.hisaabkitaab.home.AppHomeData
import com.hisaabkitaab.home.HomeData
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.entry.EntryData
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.txns.TxnData
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.manage.ManageData
import com.hisaabkitaab.settings.SettingsStore
import com.hisaabkitaab.lock.DbLockBackend
import com.hisaabkitaab.lock.LockController
import com.hisaabkitaab.lock.SharedDeviceLockPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The app's long-lived parts, made once the data has opened. */
class AppServices(
    val data: AppData,
    val settings: SettingsStore,
    val upkeep: DailyUpkeep,
    /** App lock and private accounts. */
    val lock: LockController,
) {
    /** What the add and edit sheet reads and saves, always from the database open now. */
    val entries: EntryData = AppEntryData({ data.db }, data.database, data.receipts)

    /** What the Transactions list, search, detail and bin read and change. */
    val txns: TxnData = AppTxnData({ data.db }, data.database)

    /** What the Accounts, Categories and tags, and People screens read and change. */
    val manage: ManageData = AppManageData({ data.db }, data.database)

    /** What Home and Customise Home read and change. */
    val home: HomeData = AppHomeData({ data.db }, data.database, manage)

    /** Back up, restore and delete everything. */
    val care: DataCare = AppDataCare(data)
}

/** Whether the app's data is open yet. */
sealed interface StartState {
    data object Opening : StartState
    data class Ready(val services: AppServices) : StartState
    data class Failed(val message: String) : StartState
}

/**
 * Opens the user's data once per process, off the main thread, and hands the parts to the
 * screens. [AppData.open] rolls back a restore that was cut off before anything reads the data.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<StartState>(StartState.Opening)
    val state: StateFlow<StartState> = _state.asStateFlow()

    private val startLock = Mutex()
    private var confirmed = false
    private val upkeepLock = Mutex()

    init {
        scope.launch {
            _state.value = try {
                val data = AppData.open(appContext)
                val upkeep = DailyUpkeep(data, PrefsUpkeepClockStore(appContext))
                val lock = LockController(
                    backend = DbLockBackend(data.database),
                    prefs = SharedDeviceLockPrefs(appContext),
                    scope = scope,
                    uptime = SystemClock::elapsedRealtime,
                )
                lock.start() // before any screen shows, so a locked app never flashes its data
                // A restore or delete everything opens a new database: the lock follows it.
                scope.launch { data.database.drop(1).collect { lock.onDataReplaced() } }
                StartState.Ready(AppServices(data, SettingsStore(data.database), upkeep, lock))
            } catch (e: Exception) {
                StartState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /**
     * Called once the first screen has drawn: the start went well, so the copy of the data kept
     * from before the last restore can go ([AppData.confirmStarted]). Only once per process.
     */
    suspend fun confirmStarted(services: AppServices) = startLock.withLock {
        if (confirmed) return@withLock
        services.data.confirmStarted()
        confirmed = true
    }

    /**
     * Runs the daily upkeep in the background if it is due. Safe to call often (every time the
     * app comes to the front); runs never overlap, and a failure only waits for the next try.
     */
    fun runUpkeepIfDue() {
        val services = (state.value as? StartState.Ready)?.services ?: return
        scope.launch {
            if (!upkeepLock.tryLock()) return@launch
            try {
                services.upkeep.runIfDue()
            } catch (e: Exception) {
                Log.w("HisaabKitaab", "Daily upkeep did not finish; it will try again next time", e)
            } finally {
                upkeepLock.unlock()
            }
        }
    }
}

private class PrefsUpkeepClockStore(context: Context) : UpkeepClockStore {
    private val prefs = context.getSharedPreferences("device", Context.MODE_PRIVATE)

    override fun lastRunMillis(): Long? =
        if (prefs.contains(KEY)) prefs.getLong(KEY, 0L) else null

    override fun setLastRunMillis(millis: Long) {
        prefs.edit { putLong(KEY, millis) }
    }

    private companion object {
        const val KEY = "upkeep_last_run"
    }
}
