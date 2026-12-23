package com.strictfocus

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log

/** Invisible, and gone at once: the app behind it comes to the front again and looks anew (see PaymentPause). */
class AgainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    companion object {
        fun show(context: Context) {
            runCatching {
                context.startActivity(
                    Intent(context, AgainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                )
            }.onFailure { Log.w("StrictFocus", "Could not come in front for a moment", it) }
        }
    }
}
