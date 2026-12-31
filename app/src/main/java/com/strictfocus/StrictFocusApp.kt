package com.strictfocus

import android.app.Application

class StrictFocusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        FocusClock.init(this)
        Blend.init(this)
        Sentences.init(this)
        AppFont.init(this)
        PaymentPause.init(this)
        Extras.init(this)
        Plans.init(this)
        Sessions.init(this)
        ScreenTime.init(this)
        StrictLockManager.init(this)
        FocusTimer.init(this)
        FocusRounds.init(this)
        Flashcards.init(this)
        Speech.init(this)
        Habits.init(this)
    }
}
