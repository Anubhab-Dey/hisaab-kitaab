package com.hisaabkitaab.lock

import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app works fully offline and must never be able to send anything: the installed app (its
 * merged manifest, libraries included) asks for no network permission at all.
 */
@RunWith(AndroidJUnit4::class)
class NoInternetTest {
    @Test fun theInstalledAppHasNoNetworkPermission() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS)
        val asked = info.requestedPermissions.orEmpty().toList()
        listOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE", "android.permission.ACCESS_WIFI_STATE").forEach {
            assertFalse("$it is requested: $asked", it in asked)
        }
    }
}
