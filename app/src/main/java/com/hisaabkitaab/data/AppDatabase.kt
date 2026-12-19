package com.hisaabkitaab.data

import android.content.Context
import androidx.room3.ColumnTypeConverters
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.hisaabkitaab.data.db.AccountDetail
import com.hisaabkitaab.data.db.Attachment
import com.hisaabkitaab.data.db.Bucket
import com.hisaabkitaab.data.db.CategoryDetail
import com.hisaabkitaab.data.db.Converters
import com.hisaabkitaab.data.db.EntryDao
import com.hisaabkitaab.data.db.TxnListDao
import com.hisaabkitaab.data.db.HealthDao
import com.hisaabkitaab.data.db.HomeCard
import com.hisaabkitaab.data.db.LedgerDao
import com.hisaabkitaab.data.db.HomeDao
import com.hisaabkitaab.data.db.ManageDao
import com.hisaabkitaab.data.db.Line
import com.hisaabkitaab.data.db.LineTag
import com.hisaabkitaab.data.db.LiveBucket
import com.hisaabkitaab.data.db.LiveLine
import com.hisaabkitaab.data.db.LiveLineAll
import com.hisaabkitaab.data.db.LiveTxn
import com.hisaabkitaab.data.db.LiveTxnAll
import com.hisaabkitaab.data.db.MergeLog
import com.hisaabkitaab.data.db.OperationsDao
import com.hisaabkitaab.data.db.PersonDetail
import com.hisaabkitaab.data.db.PrivacyDao
import com.hisaabkitaab.data.db.PrivateShown
import com.hisaabkitaab.data.db.ReceiptsDao
import com.hisaabkitaab.data.db.Reconciliation
import com.hisaabkitaab.data.db.SchemaExtras
import com.hisaabkitaab.data.db.Setting
import com.hisaabkitaab.data.db.SettingsDao
import com.hisaabkitaab.data.db.SystemDetail
import com.hisaabkitaab.data.db.Tag
import com.hisaabkitaab.data.db.Template
import com.hisaabkitaab.data.db.TemplateLine
import com.hisaabkitaab.data.db.TemplateTag
import com.hisaabkitaab.data.db.Txn
import com.hisaabkitaab.data.db.TxnAttachment
import com.hisaabkitaab.data.db.TxnLink
import com.hisaabkitaab.data.db.TxnPerson
import com.hisaabkitaab.data.db.TxnRevision
import com.hisaabkitaab.data.db.TxnTag
import java.time.Clock

/**
 * The whole app's data: one SQLite file. Schema version 1 is the phase 1 data model; version 2
 * adds the `private_shown` switch for private accounts (thread 9, decision 0012).
 *
 * Until the v1.0 release no real data exists, so version 1 may still change. From v1.0 on,
 * every change bumps the version and ships a hand-written, tested migration. The app never uses
 * Room's "wipe and recreate" fallback: a failed upgrade stops and leaves the data untouched.
 */
@Database(
    version = AppDatabase.SCHEMA_VERSION,
    exportSchema = true,
    entities = [
        Bucket::class, AccountDetail::class, CategoryDetail::class, PersonDetail::class,
        SystemDetail::class, Txn::class, Line::class, Tag::class, TxnTag::class, LineTag::class,
        TxnPerson::class, TxnLink::class, TxnRevision::class, Attachment::class,
        TxnAttachment::class, Template::class, TemplateLine::class, TemplateTag::class,
        Reconciliation::class, Setting::class, HomeCard::class, MergeLog::class, PrivateShown::class,
    ],
    views = [LiveTxnAll::class, LiveTxn::class, LiveLineAll::class, LiveLine::class, LiveBucket::class],
)
@ColumnTypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun ledgerDao(): LedgerDao
    abstract fun healthDao(): HealthDao
    abstract fun operationsDao(): OperationsDao
    abstract fun receiptsDao(): ReceiptsDao
    abstract fun settingsDao(): SettingsDao
    abstract fun entryDao(): EntryDao
    abstract fun txnListDao(): TxnListDao
    abstract fun manageDao(): ManageDao
    abstract fun homeDao(): HomeDao
    abstract fun privacyDao(): PrivacyDao

    companion object {
        const val FILE_NAME = "hisaab-kitaab.db"

        /** The schema version this app writes. A backup with a higher one is refused. */
        const val SCHEMA_VERSION = 2

        fun build(
            context: Context,
            clock: Clock = Clock.systemUTC(),
            name: String = FILE_NAME,
        ): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context.applicationContext, name)
                .configure(clock)
                .build()

        /** A throwaway database in memory, for tests. */
        fun inMemory(context: Context, clock: Clock = Clock.systemUTC()): AppDatabase =
            Room.inMemoryDatabaseBuilder<AppDatabase>(context.applicationContext)
                .configure(clock)
                .build()

        private fun RoomDatabase.Builder<AppDatabase>.configure(clock: Clock) =
            setDriver(BundledSQLiteDriver())
                .addMigrations(*Migrations.ALL)
                .addCallback(
                    object : RoomDatabase.Callback() {
                        override suspend fun onOpen(connection: SQLiteConnection) {
                            SchemaExtras.apply(connection, clock.millis())
                        }
                    },
                )
    }
}
