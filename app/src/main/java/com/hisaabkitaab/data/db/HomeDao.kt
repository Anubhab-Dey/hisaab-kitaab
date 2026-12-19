package com.hisaabkitaab.data.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** The `home_card` rows. Only [com.hisaabkitaab.home.HomeLayoutStore] uses this. */
@Dao
interface HomeDao {
    @Query("SELECT * FROM home_card ORDER BY position, id")
    fun observeAll(): Flow<List<HomeCard>>

    @Query("SELECT * FROM home_card ORDER BY position, id")
    suspend fun all(): List<HomeCard>

    @Query("DELETE FROM home_card")
    suspend fun deleteAll()

    @Insert
    suspend fun insert(rows: List<HomeCard>)
}
