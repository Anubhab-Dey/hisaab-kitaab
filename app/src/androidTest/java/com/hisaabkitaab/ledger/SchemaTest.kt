package com.hisaabkitaab.ledger

import androidx.room3.testing.MigrationTestHelper
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.SystemRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The committed schema file (app/schemas/.../1.json) is the contract for every future upgrade.
 * These tests prove the app opens a database built from that file, and that the per-open setup
 * (foreign keys, triggers, bookkeeping buckets) is applied once and only once.
 *
 * Every later schema version adds a test here: build version N-1 from its schema file with
 * sample rows, upgrade, and check the rows survived with the same meaning.
 */
@RunWith(AndroidJUnit4::class)
class SchemaTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val file = context.getDatabasePath("schema-test.db")

    @get:Rule val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = file,
        driver = BundledSQLiteDriver(),
        databaseClass = AppDatabase::class,
    )

    @Test fun appOpensADatabaseBuiltFromTheExportedSchema() = runTest {
        context.deleteDatabase(file.absolutePath)
        helper.createDatabase(1).close()

        val db = AppDatabase.build(context, name = file.absolutePath)
        try {
            val report = HealthCheck(db).run()
            assertTrue(report.toString(), report.isHealthy)
        } finally {
            db.close()
        }
    }

    @Test fun setupOnOpenIsAppliedOnceAndForeignKeysAreOnForEveryConnection() = runTest {
        context.deleteDatabase(file.absolutePath)
        repeat(3) {
            val db = AppDatabase.build(context, name = file.absolutePath)
            try {
                val systemRows = db.useReaderConnection { c ->
                    c.usePrepared("SELECT role FROM system ORDER BY role") { st ->
                        buildList { while (st.step()) add(st.getText(0)) }
                    }
                }
                assertEquals(SystemRole.entries.map { it.code }.sorted(), systemRows)

                val triggers = db.useReaderConnection { c ->
                    c.usePrepared("SELECT name FROM sqlite_master WHERE type = 'trigger' ORDER BY name") { st ->
                        buildList { while (st.step()) add(st.getText(0)) }
                    }
                }
                assertEquals(listOf("line_amount_not_zero_insert", "line_amount_not_zero_update"), triggers)

                val pragma = "PRAGMA foreign_keys"
                assertEquals(1L, db.useReaderConnection { c -> c.usePrepared(pragma) { it.step(); it.getLong(0) } })
                assertEquals(1L, db.useWriterConnection { c -> c.usePrepared(pragma) { it.step(); it.getLong(0) } })
            } finally {
                db.close()
            }
        }
        context.deleteDatabase(file.absolutePath)
    }
}
