package com.hisaabkitaab.settings

import androidx.room3.withWriteTransaction
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.Setting
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map

/**
 * Reads and writes [AppSettings] in the database's `setting` table.
 *
 * Takes the database as a flow because restore and "delete everything" replace the open
 * database: [settings] then switches to the new one by itself, so a restored backup's theme and
 * number style apply at once.
 *
 * Settings are not money, so they do not go through the ledger writer; this is their one writer.
 */
class SettingsStore(private val database: StateFlow<AppDatabase>) {

    @OptIn(ExperimentalCoroutinesApi::class)
    val settings: Flow<AppSettings> = database
        .flatMapLatest { it.settingsDao().observeAll() }
        .map { rows -> SettingsCodec.decode(rows.associate { it.key to it.value }) }
        .distinctUntilChanged()

    suspend fun current(): AppSettings =
        SettingsCodec.decode(database.value.settingsDao().all().associate { it.key to it.value })

    suspend fun setTheme(value: ThemeChoice) = put(listOf(SettingsCodec.theme(value)))

    suspend fun setNumberStyle(value: NumberStyle) = put(listOf(SettingsCodec.numberStyle(value)))

    suspend fun setCalendar(value: CalendarPrefs) = put(SettingsCodec.calendar(value))

    private suspend fun put(rows: List<Pair<String, String>>) {
        val db = database.value
        db.withWriteTransaction { db.settingsDao().put(rows.map { (k, v) -> Setting(k, v) }) }
    }
}
