package com.hisaabkitaab.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** The `setting` key/value rows. Only [com.hisaabkitaab.settings.SettingsStore] uses this. */
@Dao
interface SettingsDao {
    @Query("SELECT * FROM setting")
    fun observeAll(): Flow<List<Setting>>

    @Query("SELECT * FROM setting")
    suspend fun all(): List<Setting>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(rows: List<Setting>)
}
