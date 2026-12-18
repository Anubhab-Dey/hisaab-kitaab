package com.hisaabkitaab.data

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.flow.Flow

/**
 * Minimal placeholder schema so the build exercises Room end to end.
 * The real data model (accounts, transactions, people, splits...) replaces it
 * in the foundation phase; nothing is released yet, so no migration is needed.
 */
@Entity(tableName = "account")
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val openingBalancePaise: Long = 0,
)

@Dao
interface AccountDao {
    @Query("SELECT * FROM account ORDER BY name")
    fun observeAll(): Flow<List<Account>>

    @Insert
    suspend fun insert(account: Account): Long
}

@Database(entities = [Account::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context.applicationContext, "hisaab-kitaab.db")
                .setDriver(BundledSQLiteDriver())
                .build()
    }
}
