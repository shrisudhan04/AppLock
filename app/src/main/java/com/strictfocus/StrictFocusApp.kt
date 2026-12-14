package com.strictfocus

import android.app.Application

class StrictFocusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FocusClock.init(this)
        Plans.init(this)
        StrictLockManager.init(this)
        FocusTimer.init(this)
        FocusRounds.init(this)
    }
}
