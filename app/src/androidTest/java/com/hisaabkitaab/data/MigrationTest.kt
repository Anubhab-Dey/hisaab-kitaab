package com.hisaabkitaab.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.room3.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every schema step, from the exported schema of the version before (app/schemas), checked by
 * Room against the exported schema of the version after: tables, columns, indices and the exact
 * text of every view. Data written in the old version must come through unchanged.
 */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule val helper = MigrationTestHelper(
        instrumentation,
        instrumentation.targetContext.getDatabasePath("migration-test.db"),
        BundledSQLiteDriver(),
        AppDatabase::class,
    )

    private fun SQLiteConnection.longs(sql: String): List<Long> = prepare(sql).use { st ->
        buildList { while (st.step()) add(st.getLong(0)) }
    }

    @Test fun from1To2KeepsEverythingAndPrivateAccountsStayHidden() = runBlocking {
        helper.createDatabase(1).apply {
            execSQL("INSERT INTO bucket (id, kind, name, sort_order, archived_at, created_at) VALUES (1, 'account', 'Bank', 0, NULL, 1)")
            execSQL("INSERT INTO account (bucket_id, type, is_private, in_net_worth, last4, note) VALUES (1, 'bank', 0, 1, NULL, NULL)")
            execSQL("INSERT INTO bucket (id, kind, name, sort_order, archived_at, created_at) VALUES (2, 'account', 'Locker', 0, NULL, 1)")
            execSQL("INSERT INTO account (bucket_id, type, is_private, in_net_worth, last4, note) VALUES (2, 'bank', 1, 1, NULL, NULL)")
            execSQL("INSERT INTO bucket (id, kind, name, sort_order, archived_at, created_at) VALUES (3, 'category', 'Food', 0, NULL, 1)")
            execSQL("INSERT INTO category (bucket_id, parent_id, direction, icon, colour) VALUES (3, NULL, 'spending', NULL, NULL)")
            for ((txn, account) in listOf(10L to 1L, 11L to 2L)) {
                execSQL("INSERT INTO txn (id, kind, on_date, created_at, updated_at) VALUES ($txn, 'spend', '2026-12-14', 1, 1)")
                execSQL("INSERT INTO line (txn_id, bucket_id, amount, orig_amount, orig_currency, rate, position) VALUES ($txn, $account, -5000, -5000, 'INR', '1', 0)")
                execSQL("INSERT INTO line (txn_id, bucket_id, amount, orig_amount, orig_currency, rate, position) VALUES ($txn, 3, 5000, 5000, 'INR', '1', 1)")
            }
            execSQL("INSERT INTO setting (key, value) VALUES ('theme', 'light')")
            close()
        }

        val c = helper.runMigrationsAndValidate(2, Migrations.ALL.toList())
        assertEquals(listOf(10L, 11L), c.longs("SELECT id FROM txn ORDER BY id"))
        assertEquals(4L, c.longs("SELECT COUNT(*) FROM line").single())
        assertEquals(1L, c.longs("SELECT COUNT(*) FROM setting WHERE key = 'theme' AND value = 'light'").single())
        // Hidden after the upgrade, as before it.
        assertEquals(0L, c.longs("SELECT COUNT(*) FROM private_shown").single())
        assertEquals(listOf(10L), c.longs("SELECT id FROM live_txn"))
        assertEquals(listOf(1L, 3L), c.longs("SELECT id FROM live_bucket ORDER BY id"))
        // The new switch shows them, in every view that hides them.
        c.execSQL("INSERT INTO private_shown (id) VALUES (1)")
        assertEquals(listOf(10L, 11L), c.longs("SELECT id FROM live_txn ORDER BY id"))
        assertEquals(4L, c.longs("SELECT COUNT(*) FROM live_line").single())
        assertEquals(listOf(1L, 2L, 3L), c.longs("SELECT id FROM live_bucket ORDER BY id"))
        c.close()
    }
}
