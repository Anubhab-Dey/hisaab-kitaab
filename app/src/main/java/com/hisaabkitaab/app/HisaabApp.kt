package com.hisaabkitaab.app

import android.app.Application

/** Holds the [AppContainer] for the life of the process. */
class HisaabApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
