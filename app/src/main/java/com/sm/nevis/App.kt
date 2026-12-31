package com.sm.nevis

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.open(this)
        Ui.open(this)
        Models.adopt(this)
    }
}
