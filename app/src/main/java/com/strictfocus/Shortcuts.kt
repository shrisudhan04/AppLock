package com.strictfocus

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

/** What holding the app's icon offers: the first sessions of the Focus page, ready to start with a slide. */
object Shortcuts {
    const val SESSION = "open_session"

    fun publish(context: Context, sessions: List<Session>) {
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(context, sessions.take(4).mapIndexed { i, session ->
                val name = session.name.ifBlank { session.icon.label }
                ShortcutInfoCompat.Builder(context, "session_${session.id}")
                    .setShortLabel(name).setLongLabel("Start $name").setRank(i)
                    .setIcon(IconCompat.createWithResource(context, R.mipmap.icon))
                    .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(SESSION, session.id))
                    .build()
            })
        }
    }
}
