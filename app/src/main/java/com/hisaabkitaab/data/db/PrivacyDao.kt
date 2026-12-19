package com.hisaabkitaab.data.db

import androidx.room3.Dao
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/**
 * The switch that shows or hides private accounts everywhere (the `private_shown` table, which
 * the live views read), and the facts the app lock needs about private accounts. Only
 * [com.hisaabkitaab.lock.DbPrivacyGate] uses this.
 */
@Dao
interface PrivacyDao {
    @Query("INSERT OR REPLACE INTO private_shown (id) VALUES (1)")
    suspend fun show()

    @Query("DELETE FROM private_shown")
    suspend fun hide()

    @Query("SELECT EXISTS (SELECT 1 FROM private_shown)")
    fun observeShown(): Flow<Boolean>

    @Query("SELECT EXISTS (SELECT 1 FROM private_shown)")
    suspend fun isShown(): Boolean

    /** Private accounts, archived ones included, whether shown or not. */
    @Query("SELECT COUNT(*) FROM account WHERE is_private = 1")
    suspend fun privateAccountCount(): Int
}
