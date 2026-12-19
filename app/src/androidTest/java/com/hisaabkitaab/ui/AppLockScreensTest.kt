package com.hisaabkitaab.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hisaabkitaab.entry.AppEntryData
import com.hisaabkitaab.ledger.LedgerFixture
import com.hisaabkitaab.lock.DbLockBackend
import com.hisaabkitaab.lock.LockController
import com.hisaabkitaab.lock.MemoryDeviceLockPrefs
import com.hisaabkitaab.manage.AppManageData
import com.hisaabkitaab.settings.AppSettings
import com.hisaabkitaab.txns.AppTxnData
import com.hisaabkitaab.ui.lock.AppLockScreen
import com.hisaabkitaab.ui.lock.LocalLock
import com.hisaabkitaab.ui.lock.LockScreen
import com.hisaabkitaab.ui.shell.AppShell
import com.hisaabkitaab.ui.theme.HisaabKitaabTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The lock screen, App lock settings, and private accounts vanishing and returning (thread 9). */
@RunWith(AndroidJUnit4::class)
class AppLockScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var f: LedgerFixture
    private lateinit var lock: LockController
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var up = 0L

    @Before fun setUp() = runBlocking {
        f = LedgerFixture().seedBuckets()
        lock = LockController(DbLockBackend(MutableStateFlow(f.db)), MemoryDeviceLockPrefs(), scope, f.clock, uptime = { up })
        lock.start()
    }

    /**
     * The in-memory database is not closed here: the screens are still on and reading it until the
     * rule ends the activity, and closing it under them failed a run on API 29 ("connection is
     * closed" in ManageDao.opening). ManageScreensTest leaves it open for the same reason.
     */
    @After fun tearDown() {
        scope.cancel()
    }

    /** Every screen here reads the database or the lock settings first, so wait for what is clicked next. */
    private fun waitFor(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isEmpty() }

    private fun typePin(pin: String, done: String = "OK") {
        waitFor(done)
        pin.forEach { compose.onNodeWithText(it.toString()).performClick() }
        compose.onNodeWithText(done).performClick()
    }

    private fun showShell() = compose.setContent {
        HisaabKitaabTheme(dark = true, amountFormat = AppSettings().amountFormat) {
            CompositionLocalProvider(LocalLock provides lock) {
                AppShell(
                    settings = AppSettings(), onThemeChange = {}, versionName = "test", showDesignPreview = false,
                    entryData = AppEntryData({ f.db }, flowOf(f.db), receiptStore = null, clock = f.clock),
                    txnData = AppTxnData({ f.db }, flowOf(f.db), f.clock),
                    manageData = AppManageData({ f.db }, flowOf(f.db), f.clock),
                )
            }
        }
    }

    private fun openAccounts() {
        compose.onNodeWithText("More").performClick()
        compose.onNodeWithText("Accounts").performScrollTo().performClick()
        waitFor("SBI savings")
    }

    @Test fun theLockScreenTakesOnlyTheRightPin() {
        runBlocking { lock.setPin("4821") }
        val reopened = LockController(DbLockBackend(MutableStateFlow(f.db)), MemoryDeviceLockPrefs(), scope, f.clock, uptime = { up })
        runBlocking { reopened.start() }
        assertEquals(true, reopened.appLocked.value)
        compose.setContent {
            HisaabKitaabTheme(dark = true, amountFormat = AppSettings().amountFormat) {
                val locked by reopened.appLocked.collectAsState()
                if (locked == true) LockScreen(reopened, biometric = null) else Text("Inside the app")
            }
        }
        waitFor("Hisaab Kitaab is locked")
        typePin("1111")
        waitFor("Wrong PIN")
        typePin("4821")
        waitFor("Inside the app")
    }

    @Test fun setAPinFromAppLock() {
        compose.setContent {
            HisaabKitaabTheme(dark = true, amountFormat = AppSettings().amountFormat) {
                CompositionLocalProvider(LocalLock provides lock) { AppLockScreen(onBack = {}) }
            }
        }
        waitFor("Set a PIN") // the screen shows once the lock settings are read
        compose.onNodeWithText("Set a PIN").performClick()
        typePin("4821", done = "Next")
        waitFor("Type it again")
        typePin("4821")
        waitFor("Lock when the app opens")
        assertTrue(runBlocking { lock.settings.first().locksApp })
    }

    @Test fun aPrivateAccountVanishesAndReturns() {
        runBlocking { lock.setPin("4821") }
        showShell()
        openAccounts()
        assertTrue(compose.onAllNodes(hasText("Private savings")).fetchSemanticsNodes().isEmpty())
        // The eye shows once the lock settings say a PIN is set.
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Show private accounts")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Show private accounts").performClick()
        typePin("4821")
        waitFor("Private savings")
        waitFor("Private accounts are showing")
        compose.onNodeWithText("Hide").performClick()
        waitGone("Private savings")
        waitGone("Private accounts are showing")
    }

    @Test fun makeAnAccountPrivateFromItsEditPage() {
        runBlocking { lock.setPin("4821") }
        showShell()
        openAccounts()
        compose.onNodeWithText("SBI savings").performScrollTo().performClick()
        // The pencil appears once the account page has read its data (API 35 run 50521332408 clicked before that).
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Edit account")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Edit account").performClick()
        // The form shows once the account is read, and the Private row knows a PIN is set once the lock settings are.
        waitFor("Hidden from Home, lists and totals")
        compose.onNodeWithText("Private").performScrollTo().performClick()
        typePin("4821") // private accounts are hidden, so making one private asks first and shows them
        waitFor("Private accounts are showing")
        compose.onNodeWithText("Save changes").performScrollTo().performClick()
        waitFor("Changes saved")
        assertEquals(2, runBlocking { f.db.privacyDao().privateAccountCount() })
        compose.onNodeWithText("Hide").performClick()
        waitGone("Private accounts are showing")
        waitFor("This account is gone")
    }
}
