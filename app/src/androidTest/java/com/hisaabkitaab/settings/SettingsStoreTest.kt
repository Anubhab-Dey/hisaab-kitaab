package com.hisaabkitaab.settings

import androidx.room3.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hisaabkitaab.data.AppDatabase
import com.hisaabkitaab.data.db.Setting
import com.hisaabkitaab.money.CalendarPrefs
import com.hisaabkitaab.money.NumberStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.time.DayOfWeek
import java.time.Month

@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val first = AppDatabase.inMemory(context)
    private val second = AppDatabase.inMemory(context)
    private val database = MutableStateFlow(first)
    private val store = SettingsStore(database)

    @After fun close() {
        first.close()
        second.close()
    }

    private suspend fun rows(db: AppDatabase): Map<String, String> = db.useReaderConnection { c ->
        c.usePrepared("SELECT key, value FROM setting") { st ->
            buildMap { while (st.step()) put(st.getText(0), st.getText(1)) }
        }
    }

    @Test fun freshDatabaseGivesDefaults() = runBlocking {
        assertEquals(AppSettings(), store.settings.first())
        assertEquals(AppSettings(), store.current())
    }

    @Test fun writesAreStoredAsFixedWordsAndSeen() = runBlocking {
        store.setTheme(ThemeChoice.LIGHT)
        store.setNumberStyle(NumberStyle.INTERNATIONAL)
        store.setCalendar(CalendarPrefs(DayOfWeek.SUNDAY, 25, Month.JANUARY))
        val expected = AppSettings(ThemeChoice.LIGHT, NumberStyle.INTERNATIONAL, CalendarPrefs(DayOfWeek.SUNDAY, 25, Month.JANUARY))
        assertEquals(expected, withTimeout(5_000) { store.settings.first { it == expected } })
        assertEquals(SettingsCodec.encode(expected), rows(first))
    }

    @Test fun changingOneSettingKeepsTheOthersAndUnknownKeys() = runBlocking {
        first.settingsDao().put(listOf(Setting("from_a_newer_app", "kept")))
        store.setTheme(ThemeChoice.FOLLOW_PHONE)
        store.setTheme(ThemeChoice.LIGHT)
        assertEquals(mapOf("from_a_newer_app" to "kept", "theme" to "light"), rows(first))
    }

    /** Restore swaps the database; the settings must follow the new one without a restart. */
    @Test fun followsTheDatabaseWhenItIsReplaced() = runBlocking {
        store.setTheme(ThemeChoice.LIGHT)
        second.settingsDao().put(listOf(Setting("theme", "follow_phone"), Setting("number_style", "international")))
        database.value = second
        val seen = withTimeout(5_000) { store.settings.first { it.theme == ThemeChoice.FOLLOW_PHONE } }
        assertEquals(NumberStyle.INTERNATIONAL, seen.numberStyle)
        store.setTheme(ThemeChoice.DARK)
        assertEquals("dark", rows(second)["theme"])
        assertEquals("light", rows(first)["theme"])
    }
}
