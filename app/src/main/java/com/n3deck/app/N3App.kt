package com.n3deck.app

import android.app.Application

class N3App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
    }
}
