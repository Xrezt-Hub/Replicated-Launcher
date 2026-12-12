package com.replicated.launcher

import android.app.Application

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashStore.install(this)
    }
}
