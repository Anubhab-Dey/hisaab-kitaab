package com.hisaabkitaab.lock

import android.content.Context
import androidx.core.content.edit
import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.Setting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/** Where the lock keeps what must travel with the data: its settings and the private switch. */
interface LockBackend {
    val settings: Flow<LockSettings>
    suspend fun current(): LockSettings
    suspend fun setPinHash(hash: String, firstTime: Boolean)
    /** Removes the PIN unless an account is private (nothing could show it again). False if refused. */
    suspend fun removePinIfNoPrivate(): Boolean
    suspend fun setLockOnOpen(value: Boolean)
    suspend fun setDelay(value: LockDelay)

    val privateShown: Flow<Boolean>
    suspend fun showPrivate()
    suspend fun hidePrivate()
    suspend fun privateAccountCount(): Int
}

/**
 * [LockBackend] on the open database. Takes the database as a flow, because restore and delete
 * everything replace it; the private switch then reads the new one (hidden, since every open
 * empties it).
 */
class DbLockBackend(private val database: StateFlow<AppDatabase>) : LockBackend {
    private val db get() = database.value

    @OptIn(ExperimentalCoroutinesApi::class)
    override val settings: Flow<LockSettings> = database
        .flatMapLatest { it.settingsDao().observeAll() }
        .map { rows -> LockCodec.decode(rows.associate { it.key to it.value }) }
        .distinctUntilChanged()

    override suspend fun current(): LockSettings =
        LockCodec.decode(db.settingsDao().all().associate { it.key to it.value })

    override suspend fun setPinHash(hash: String, firstTime: Boolean) {
        val rows = buildList {
            add(LockCodec.Keys.PIN to hash)
            // A first PIN turns the lock on; the user can turn it off and keep the PIN for private accounts.
            if (firstTime) add(LockCodec.onOpen(true))
        }
        put(rows)
    }

    override suspend fun removePinIfNoPrivate(): Boolean {
        val d = db
        return d.withWriteTransaction {
            if (d.privacyDao().privateAccountCount() > 0) return@withWriteTransaction false
            d.settingsDao().put(listOf(Setting(LockCodec.Keys.PIN, "")))
            true
        }
    }

    override suspend fun setLockOnOpen(value: Boolean) = put(listOf(LockCodec.onOpen(value)))
    override suspend fun setDelay(value: LockDelay) = put(listOf(LockCodec.delay(value)))

    @OptIn(ExperimentalCoroutinesApi::class)
    override val privateShown: Flow<Boolean> = database.flatMapLatest { it.privacyDao().observeShown() }.distinctUntilChanged()

    override suspend fun showPrivate() = db.privacyDao().show()
    override suspend fun hidePrivate() = db.privacyDao().hide()
    override suspend fun privateAccountCount(): Int = db.privacyDao().privateAccountCount()

    private suspend fun put(rows: List<Pair<String, String>>) {
        val d = db
        d.withWriteTransaction { d.settingsDao().put(rows.map { (k, v) -> Setting(k, v) }) }
    }
}

/**
 * What the lock keeps on this phone only, never in a backup: whether fingerprint unlock is on
 * (Android cannot move fingerprint keys between phones) and the wrong-PIN count and wait.
 */
interface DeviceLockPrefs {
    var fingerprint: Boolean
    var failures: Int
    var waitUntilMillis: Long

    fun clear() {
        fingerprint = false
        failures = 0
        waitUntilMillis = 0
    }
}

class SharedDeviceLockPrefs(context: Context) : DeviceLockPrefs {
    private val prefs = context.getSharedPreferences("app_lock", Context.MODE_PRIVATE)

    override var fingerprint: Boolean
        get() = prefs.getBoolean("fingerprint", false)
        set(value) = prefs.edit { putBoolean("fingerprint", value) }
    override var failures: Int
        get() = prefs.getInt("failures", 0)
        set(value) = prefs.edit { putInt("failures", value) }
    override var waitUntilMillis: Long
        get() = prefs.getLong("wait_until", 0)
        set(value) = prefs.edit { putLong("wait_until", value) }
}

class MemoryDeviceLockPrefs : DeviceLockPrefs {
    override var fingerprint = false
    override var failures = 0
    override var waitUntilMillis = 0L
}
