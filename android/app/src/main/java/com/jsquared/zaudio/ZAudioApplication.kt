package com.jsquared.zaudio

import android.app.Application
import com.jsquared.zaudio.platform.diagnostics.Diagnostics

class ZAudioApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Diagnostics.install(this)
        container = AppContainer(this)
    }
}
