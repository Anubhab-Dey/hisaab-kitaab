package com.hisaabkitaab

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.Account
import com.hisaabkitaab.data.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a real Android emulator: checks Room and the bundled SQLite work on device. */
@RunWith(AndroidJUnit4::class)
class AppDatabaseTest {
    private lateinit var db: AppDatabase

    @Before fun open() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder<AppDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
    }

    @After fun close() = db.close()

    @Test fun insertedAccountsComeBackSortedByName() = runTest {
        val dao = db.accountDao()
        dao.insert(Account(name = "Savings", openingBalancePaise = 50_000_00))
        dao.insert(Account(name = "Cash"))

        val accounts = dao.observeAll().first()

        assertEquals(listOf("Cash", "Savings"), accounts.map { it.name })
        assertEquals(50_000_00L, accounts.last().openingBalancePaise)
    }
}
